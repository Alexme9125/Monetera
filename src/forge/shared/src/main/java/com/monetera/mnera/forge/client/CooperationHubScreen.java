package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.client.MneraUiWidgets.ButtonTheme;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.gui.CooperationHubMenu;
import com.monetera.mnera.forge.network.C2SHubActionPacket;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Forge bespoke Gilded Bronze &amp; Deep Ledger screen for {@code mnera:cooperation_hub}
 * matching {@code gui/cooperation_hub.png} (332x236 in a 512x512 atlas): Orders, spacious 16x4
 * Warehouse view, Macro Economy + CPI Chart, and Growth / Aid / Settings.
 */
public class CooperationHubScreen extends ForgeContainerScreen<CooperationHubMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/cooperation_hub.png");
    private static final int TEX_SIZE = MneraUiWidgets.HUB_TEX_SIZE;
    private static final int ORDERS_PER_PAGE = 3;
    private static final int MAX_AID_ROWS = 3;
    private static final int WH_COLS = 16;
    private static final int WH_ROWS = 4;
    private static final int WH_GRID_X = 22;
    private static final int WH_GRID_Y = 69;
    private static final int WH_ROW_STEP = 19;

    @Nullable
    private S2CHubSyncPacket sync;

    private int activeTab = 0; // 0=Orders, 1=Warehouse, 2=Economy, 3=Growth(Expansion/Aid/Settings)
    private int growthSubTab = 0; // 0=Expansion, 1=Aid, 2=Settings
    private boolean useBankMode = true;
    private boolean showBuyOrders = false; // false=Village Sells, true=Village Buys
    private int orderQtyPreset = 0; // 0=1x, 1=8x, 2=Max
    private int orderPage = 0;

    private boolean warehouseOutbound = false;
    private int warehousePage = 0;
    private boolean confirmTerminate = false;

    private int selectedWorkplaceIdx = 0;
    private boolean aidLargeSize = false;

    private final MneraUiWidgets.CompactButton[] tabBtns = new MneraUiWidgets.CompactButton[4];

    // Orders controls
    private MneraUiWidgets.CompactButton payModeBtn;
    private MneraUiWidgets.CompactButton sideFilterBtn;
    private MneraUiWidgets.CompactButton qtyPresetBtn;
    private MneraUiWidgets.CompactButton orderPrevBtn;
    private MneraUiWidgets.CompactButton orderNextBtn;
    private final MneraUiWidgets.CompactButton[] orderActionBtns = new MneraUiWidgets.CompactButton[ORDERS_PER_PAGE];
    private final MneraUiWidgets.CompactButton[] orderAutoBtns = new MneraUiWidgets.CompactButton[ORDERS_PER_PAGE];

    // Warehouse controls
    private MneraUiWidgets.CompactButton zoneToggleBtn;
    private EditBox searchBox;
    private MneraUiWidgets.CompactButton whPrevBtn;
    private MneraUiWidgets.CompactButton whNextBtn;
    private MneraUiWidgets.CompactButton whDepositBtn;

    // Tab 3 sub-tab switcher (Expansion / Aid / Settings)
    private MneraUiWidgets.CompactButton subExpBtn;
    private MneraUiWidgets.CompactButton subAidBtn;
    private MneraUiWidgets.CompactButton subSetBtn;

    // Tab 3.0: Expansion & Upgrade controls
    private MneraUiWidgets.CompactButton upgradeBtn;
    private MneraUiWidgets.CompactButton expDeliverBtn;
    private MneraUiWidgets.CompactButton expAutoBtn;
    private MneraUiWidgets.CompactButton expPauseBtn;

    // Tab 3.1: Aid Construction controls
    private MneraUiWidgets.CompactButton aidProfPrevBtn;
    private MneraUiWidgets.CompactButton aidProfNextBtn;
    private MneraUiWidgets.CompactButton aidSizeBtn;
    private MneraUiWidgets.CompactButton aidPayModeBtn;
    private MneraUiWidgets.CompactButton aidStartBtn;
    private final MneraUiWidgets.CompactButton[] aidCancelBtns = new MneraUiWidgets.CompactButton[MAX_AID_ROWS];

    // Tab 3.2: Settings controls
    private EditBox renameBox;
    private MneraUiWidgets.CompactButton renameSaveBtn;
    private MneraUiWidgets.CompactButton relocateBtn;
    private MneraUiWidgets.CompactButton terminateBtn;

    public CooperationHubScreen(CooperationHubMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 332;
        this.imageHeight = 236;
        this.inventoryLabelX = 10;
        this.inventoryLabelY = 143;
    }

    @Override
    protected void init() {
        super.init();

        // Top 4 tabs seated cleanly inside tab rail (8,4,316,16), aligned with separators x=87,166,245
        String[] tabKeys = {
                "gui.mnera.hub.tab.orders",
                "gui.mnera.hub.tab.warehouse",
                "gui.mnera.hub.tab.economy",
                "gui.mnera.hub.tab.growth"
        };
        int[] tabXs = {9, 88, 167, 246};
        int[] tabWs = {78, 78, 78, 77};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + tabXs[i], topPos + 5, tabWs[i], 14,
                    Component.translatable(tabKeys[i]),
                    btn -> switchTab(idx),
                    ButtonTheme.HUB_TAB
            ));
        }

        // --- Tab 0: Orders controls (toolbar y=51..65) ---
        payModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 11, topPos + 51, 56, 14, Component.translatable("gui.mnera.hub.bank_short"),
                btn -> {
                    useBankMode = !useBankMode;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        sideFilterBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 70, topPos + 51, 86, 14, Component.translatable("gui.mnera.hub.sell_orders"),
                btn -> {
                    showBuyOrders = !showBuyOrders;
                    orderPage = 0;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        qtyPresetBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 159, topPos + 51, 60, 14, Component.translatable("gui.mnera.hub.qty_preset", 1),
                btn -> {
                    orderQtyPreset = (orderQtyPreset + 1) % 3;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        orderPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 284, topPos + 51, 16, 14, Component.translatable("gui.mnera.prev"),
                btn -> {
                    orderPage = Math.max(0, orderPage - 1);
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        orderNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 303, topPos + 51, 16, 14, Component.translatable("gui.mnera.next"),
                btn -> {
                    orderPage++;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        for (int i = 0; i < ORDERS_PER_PAGE; i++) {
            final int row = i;
            int ry = topPos + 72 + i * 26;
            orderActionBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 244, ry, 72, 15, Component.translatable("gui.mnera.hub.buy"),
                    btn -> executeOrderRow(row),
                    ButtonTheme.HUB_PRIMARY
            ));
            orderAutoBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 294, ry, 22, 15, Component.translatable("gui.mnera.hub.btn.auto_tiny.off"),
                    btn -> toggleOrderAutoRow(row),
                    ButtonTheme.HUB_ACTION
            ));
        }

        // --- Tab 1: Warehouse controls (toolbar y=51..65) ---
        zoneToggleBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 11, topPos + 51, 70, 14, Component.translatable("gui.mnera.hub.zone.inbound"),
                btn -> {
                    warehouseOutbound = !warehouseOutbound;
                    warehousePage = 0;
                    sendWarehouseView();
                },
                ButtonTheme.HUB_ACTION
        ));
        searchBox = new EditBox(font, leftPos + 84, topPos + 51, 118, 14, Component.translatable("gui.mnera.hub.search_placeholder"));
        searchBox.setMaxLength(32);
        searchBox.setResponder(s -> {
            warehousePage = 0;
            sendWarehouseView();
        });
        addRenderableWidget(searchBox);
        whDepositBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 205, topPos + 51, 44, 14, Component.translatable("gui.mnera.hub.btn.put"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.WAREHOUSE_DEPOSIT_HELD
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        whPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 253, topPos + 51, 16, 14, Component.translatable("gui.mnera.prev"),
                btn -> {
                    warehousePage = Math.max(0, warehousePage - 1);
                    sendWarehouseView();
                },
                ButtonTheme.HUB_ACTION
        ));
        whNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 303, topPos + 51, 16, 14, Component.translatable("gui.mnera.next"),
                btn -> {
                    if (sync != null && warehousePage + 1 < sync.totalPages) {
                        warehousePage++;
                        sendWarehouseView();
                    }
                },
                ButtonTheme.HUB_ACTION
        ));

        // --- Tab 3: Sub-tabs (Expansion / Aid / Settings) at y=51..65 ---
        subExpBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 11, topPos + 51, 100, 14, Component.translatable("gui.mnera.hub.tab.expansion"),
                btn -> switchGrowthSubTab(0),
                ButtonTheme.HUB_SUBTAB
        ));
        subAidBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 115, topPos + 51, 101, 14, Component.translatable("gui.mnera.hub.tab.aid"),
                btn -> switchGrowthSubTab(1),
                ButtonTheme.HUB_SUBTAB
        ));
        subSetBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 220, topPos + 51, 100, 14, Component.translatable("gui.mnera.hub.tab.settings"),
                btn -> switchGrowthSubTab(2),
                ButtonTheme.HUB_SUBTAB
        ));

        // --- Tab 3.0: Expansion & Upgrade controls ---
        upgradeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 15, topPos + 89, 144, 14, Component.translatable("gui.mnera.hub.upgrade_btn"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.UPGRADE_VILLAGE
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        expDeliverBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 15, topPos + 130, 48, 13, Component.translatable("gui.mnera.hub.deliver"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.DELIVER_EXPANSION
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        expAutoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 65, topPos + 130, 46, 13, Component.translatable("gui.mnera.hub.auto_short.off"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.TOGGLE_EXPANSION_AUTO
                )),
                ButtonTheme.HUB_ACTION
        ));
        expPauseBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 113, topPos + 130, 46, 13, Component.translatable("gui.mnera.hub.pause_btn"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.TOGGLE_EXPANSION_PAUSE
                )),
                ButtonTheme.HUB_ACTION
        ));

        // --- Tab 3.1: Aid Construction controls ---
        aidProfPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 15, topPos + 72, 16, 16, Component.translatable("gui.mnera.prev"),
                btn -> stepWorkplace(-1),
                ButtonTheme.HUB_ACTION
        ));
        aidProfNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 143, topPos + 72, 16, 16, Component.translatable("gui.mnera.next"),
                btn -> stepWorkplace(1),
                ButtonTheme.HUB_ACTION
        ));
        aidSizeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 15, topPos + 92, 82, 14, Component.translatable("gui.mnera.aid.size.small"),
                btn -> {
                    aidLargeSize = !aidLargeSize;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        aidPayModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 101, topPos + 92, 58, 14, Component.translatable("gui.mnera.hub.bank_short"),
                btn -> {
                    useBankMode = !useBankMode;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        aidStartBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 15, topPos + 129, 144, 14, Component.translatable("gui.mnera.aid.start_btn"),
                btn -> sendStartAid(),
                ButtonTheme.HUB_PRIMARY
        ));
        for (int i = 0; i < MAX_AID_ROWS; i++) {
            final int row = i;
            aidCancelBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 274, topPos + 93 + i * 17, 42, 14, Component.translatable("gui.mnera.aid.cancel_btn"),
                    btn -> sendCancelAid(row),
                    ButtonTheme.HUB_DANGER
            ));
        }

        // --- Tab 3.2: Settings controls ---
        renameBox = new EditBox(font, leftPos + 16, topPos + 84, 210, 15, Component.translatable("gui.mnera.hub.rename_placeholder"));
        renameBox.setMaxLength(32);
        addRenderableWidget(renameBox);
        renameSaveBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 230, topPos + 84, 84, 15, Component.translatable("gui.mnera.save"),
                btn -> MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                        menu.getHubPos(), C2SHubActionPacket.Action.RENAME_VILLAGE, 0, 0, false, renameBox.getValue()
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        relocateBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 16, topPos + 105, 298, 15, Component.translatable("gui.mnera.hub.relocate"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.RELOCATE_HUB
                )),
                ButtonTheme.HUB_ACTION
        ));
        terminateBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + 16, topPos + 124, 298, 15, Component.translatable("gui.mnera.hub.terminate"),
                btn -> {
                    if (!confirmTerminate) {
                        confirmTerminate = true;
                        refreshWidgetVisibility();
                    } else {
                        confirmTerminate = false;
                        MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                                menu.getHubPos(), C2SHubActionPacket.Action.TERMINATE_PARTNERSHIP
                        ));
                    }
                },
                ButtonTheme.HUB_DANGER
        ));

        refreshWidgetVisibility();
        if (menu.getLatestSync() != null) {
            onSync(menu.getLatestSync());
        }
        MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(menu.getHubPos(), C2SHubActionPacket.Action.REQUEST_SYNC));
    }

    private int ticksSinceSync = 0;
    private Component activeFeedbackComponent = Component.empty();
    private String activeFeedback = "";
    private int feedbackTtlTicks = 0;

    public void onSync(S2CHubSyncPacket pkt) {
        this.sync = pkt;
        this.ticksSinceSync = 0;
        if (!pkt.feedback.isEmpty()) {
            this.activeFeedbackComponent = pkt.feedbackComponent;
            this.activeFeedback = pkt.feedback;
            this.feedbackTtlTicks = 100;
        }
        this.menu.setLatestSync(pkt);
        this.warehouseOutbound = pkt.outboundZone;
        this.warehousePage = pkt.pageIndex;
        if (renameBox != null && !renameBox.isFocused() && renameBox.getValue().isEmpty()) {
            renameBox.setValue(pkt.villageName);
        }
        refreshWidgetVisibility();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (feedbackTtlTicks > 0) {
            feedbackTtlTicks--;
            if (feedbackTtlTicks == 0) {
                activeFeedbackComponent = Component.empty();
                activeFeedback = "";
            }
        }
        if (sync != null) {
            ticksSinceSync++;
            if (ticksSinceSync % 40 == 0) {
                MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.REQUEST_SYNC
                ));
            }
        }
    }

    private long liveRefreshRemaining() {
        return sync == null ? 0L : Math.max(0L, sync.refreshRemainingTicks - ticksSinceSync);
    }

    private void switchTab(int tab) {
        this.activeTab = tab;
        this.confirmTerminate = false;
        refreshWidgetVisibility();
        if (tab == 1) {
            sendWarehouseView();
        }
    }

    private void switchGrowthSubTab(int sub) {
        this.growthSubTab = sub;
        this.confirmTerminate = false;
        refreshWidgetVisibility();
    }

    private void stepWorkplace(int delta) {
        if (sync == null || sync.availableWorkplaces.isEmpty()) {
            return;
        }
        int n = sync.availableWorkplaces.size();
        selectedWorkplaceIdx = ((selectedWorkplaceIdx + delta) % n + n) % n;
        refreshWidgetVisibility();
    }

    @Nullable
    private S2CHubSyncPacket.WorkplaceDto currentWorkplace() {
        if (sync == null || sync.availableWorkplaces.isEmpty()) {
            return null;
        }
        int idx = Math.max(0, Math.min(selectedWorkplaceIdx, sync.availableWorkplaces.size() - 1));
        selectedWorkplaceIdx = idx;
        return sync.availableWorkplaces.get(idx);
    }

    private void sendStartAid() {
        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        if (wp == null) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                menu.getHubPos(),
                C2SHubActionPacket.Action.START_AID,
                aidLargeSize ? 1 : 0,
                0,
                useBankMode,
                wp.professionId()
        ));
    }

    private void sendCancelAid(int row) {
        if (sync == null || row < 0 || row >= sync.aidProjects.size()) {
            return;
        }
        S2CHubSyncPacket.AidProjectDto aid = sync.aidProjects.get(row);
        if (!aid.canCancel()) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                menu.getHubPos(),
                C2SHubActionPacket.Action.CANCEL_AID,
                0,
                0,
                false,
                aid.projectId()
        ));
    }

    private void sendWarehouseView() {
        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                menu.getHubPos(),
                C2SHubActionPacket.Action.SET_WAREHOUSE_VIEW,
                warehousePage,
                0,
                warehouseOutbound,
                searchBox == null ? "" : searchBox.getValue()
        ));
    }

    private List<S2CHubSyncPacket.OrderDto> filteredOrders() {
        List<S2CHubSyncPacket.OrderDto> out = new ArrayList<>();
        if (sync == null) {
            return out;
        }
        for (S2CHubSyncPacket.OrderDto o : sync.orders) {
            if (o.isVillageBuy() == showBuyOrders && o.remainingQty() > 0) {
                out.add(o);
            }
        }
        return out;
    }

    private void executeOrderRow(int row) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int idx = orderPage * ORDERS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        S2CHubSyncPacket.OrderDto order = list.get(idx);
        int qty = switch (orderQtyPreset) {
            case 0 -> 1;
            case 1 -> Math.min(8, order.remainingQty());
            default -> order.remainingQty();
        };
        C2SHubActionPacket.Action act = order.isVillageBuy()
                ? C2SHubActionPacket.Action.SELL_TO_VILLAGE
                : C2SHubActionPacket.Action.BUY_FROM_VILLAGE;
        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                menu.getHubPos(), act, qty, 0, useBankMode, order.orderId()
        ));
    }

    private void toggleOrderAutoRow(int row) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int idx = orderPage * ORDERS_PER_PAGE + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                menu.getHubPos(), C2SHubActionPacket.Action.TOGGLE_ORDER_AUTO, 0, 0, false, list.get(idx).orderId()
        ));
    }

    private void refreshWidgetVisibility() {
        for (int i = 0; i < 4; i++) {
            tabBtns[i].setHighlighted(i == activeTab);
        }

        // Tab 0: Orders
        boolean t0 = activeTab == 0;
        List<S2CHubSyncPacket.OrderDto> orders = filteredOrders();
        int maxOrderPage = Math.max(0, (orders.size() - 1) / ORDERS_PER_PAGE);
        orderPage = Math.min(orderPage, maxOrderPage);

        payModeBtn.visible = t0;
        payModeBtn.setMessage(Component.translatable(useBankMode ? "gui.mnera.hub.bank_short" : "gui.mnera.hub.cash_short"));
        payModeBtn.setHighlighted(useBankMode);
        payModeBtn.setAccentColor(useBankMode ? 0xFF21527D : 0xFF7D531B);

        sideFilterBtn.visible = t0;
        sideFilterBtn.setMessage(Component.translatable(showBuyOrders ? "gui.mnera.hub.buy_orders" : "gui.mnera.hub.sell_orders"));
        sideFilterBtn.setHighlighted(true);
        sideFilterBtn.setAccentColor(showBuyOrders ? 0xFF8C5318 : 0xFF1F4F80);

        qtyPresetBtn.visible = t0;
        qtyPresetBtn.setMessage(switch (orderQtyPreset) {
            case 0 -> Component.translatable("gui.mnera.hub.qty_preset", 1);
            case 1 -> Component.translatable("gui.mnera.hub.qty_preset", 8);
            default -> Component.translatable("gui.mnera.hub.qty_preset", Component.translatable("gui.mnera.hub.qty_all"));
        });

        orderPrevBtn.visible = t0;
        orderNextBtn.visible = t0;
        orderPrevBtn.active = orderPage > 0;
        orderNextBtn.active = orderPage < maxOrderPage;

        for (int i = 0; i < ORDERS_PER_PAGE; i++) {
            int idx = orderPage * ORDERS_PER_PAGE + i;
            boolean has = t0 && idx < orders.size();
            boolean isBuy = has && orders.get(idx).isVillageBuy();
            orderActionBtns[i].visible = has;
            orderAutoBtns[i].visible = isBuy;
            if (has) {
                S2CHubSyncPacket.OrderDto o = orders.get(idx);
                // Expand Buy CTA when Auto button is absent (Sell orders); keep live QA hit point (270, 79) covered!
                ForgeUiCompat.setX(orderActionBtns[i], leftPos + 244);
                orderActionBtns[i].setWidth(isBuy ? 48 : 72);
                orderActionBtns[i].setMessage(Component.translatable(
                        isBuy ? "gui.mnera.hub.deliver" : "gui.mnera.hub.buy"
                ));
                orderActionBtns[i].setAccentColor(isBuy ? 0xFF945817 : 0xFF1F6340);

                if (isBuy) {
                    orderAutoBtns[i].setHighlighted(o.autoFulfill());
                    if (o.autoFulfill()) {
                        orderAutoBtns[i].setAccentColor(0xFF1F6E42);
                    } else {
                        orderAutoBtns[i].clearAccentColor();
                    }
                    orderAutoBtns[i].setMessage(Component.translatable(
                            o.autoFulfill() ? "gui.mnera.hub.btn.auto_tiny.on" : "gui.mnera.hub.btn.auto_tiny.off"
                    ));
                }
            }
        }

        // Tab 1: Warehouse
        boolean t1 = activeTab == 1;
        zoneToggleBtn.visible = t1;
        zoneToggleBtn.setMessage(Component.translatable(
                warehouseOutbound ? "gui.mnera.hub.zone.outbound" : "gui.mnera.hub.zone.inbound"
        ));
        zoneToggleBtn.setHighlighted(true);
        zoneToggleBtn.setAccentColor(warehouseOutbound ? 0xFF945518 : 0xFF1F4F80);
        searchBox.visible = t1;
        whPrevBtn.visible = t1;
        whNextBtn.visible = t1;
        whPrevBtn.active = warehousePage > 0;
        whNextBtn.active = sync != null && warehousePage + 1 < sync.totalPages;
        whDepositBtn.visible = t1 && !warehouseOutbound;

        // Tab 3 sub-tabs (0=Expansion, 1=Aid, 2=Settings)
        boolean t3 = activeTab == 3;
        boolean t3Exp = t3 && growthSubTab == 0;
        boolean t3Aid = t3 && growthSubTab == 1;
        boolean t3Set = t3 && growthSubTab == 2;
        boolean canManage = sync != null && sync.canManage;

        subExpBtn.visible = t3;
        subExpBtn.setHighlighted(t3Exp);
        subAidBtn.visible = t3;
        subAidBtn.setHighlighted(t3Aid);
        subSetBtn.visible = t3;
        subSetBtn.setHighlighted(t3Set);

        // Tab 3.0: Expansion
        upgradeBtn.visible = t3Exp;
        upgradeBtn.active = sync != null && sync.canUpgrade;
        expDeliverBtn.visible = t3Exp;
        expAutoBtn.visible = t3Exp && sync != null && sync.hasExpansion;
        if (sync != null && sync.hasExpansion) {
            expAutoBtn.setHighlighted(sync.expAutoFulfill);
            if (sync.expAutoFulfill) {
                expAutoBtn.setAccentColor(0xFF1F6B40);
            } else {
                expAutoBtn.clearAccentColor();
            }
            expAutoBtn.setMessage(Component.translatable(
                    sync.expAutoFulfill ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off"
            ));
        }
        expPauseBtn.visible = t3Exp;
        if (sync != null) {
            expPauseBtn.setHighlighted(sync.expansionPaused);
            if (sync.expansionPaused) {
                expPauseBtn.setAccentColor(0xFF8C5318);
            } else {
                expPauseBtn.clearAccentColor();
            }
            expPauseBtn.setMessage(Component.translatable(
                    sync.expansionPaused ? "gui.mnera.hub.resume_btn" : "gui.mnera.hub.pause_btn"
            ));
        }

        // Tab 3.1: Aid Construction
        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        boolean hasWps = sync != null && !sync.availableWorkplaces.isEmpty();
        aidProfPrevBtn.visible = t3Aid;
        aidProfPrevBtn.active = hasWps && sync.availableWorkplaces.size() > 1;
        aidProfNextBtn.visible = t3Aid;
        aidProfNextBtn.active = hasWps && sync.availableWorkplaces.size() > 1;
        aidSizeBtn.visible = t3Aid;
        if (wp != null) {
            if (aidLargeSize) {
                aidSizeBtn.setMessage(wp.largeUnlocked()
                        ? Component.translatable("gui.mnera.aid.size.large")
                        : Component.translatable("gui.mnera.aid.size.large_locked", wp.minLevelLarge()));
            } else {
                aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small"));
            }
            aidSizeBtn.setHighlighted(aidLargeSize && wp.largeUnlocked());
        } else {
            aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small"));
            aidSizeBtn.setHighlighted(false);
        }
        aidPayModeBtn.visible = t3Aid;
        aidPayModeBtn.setMessage(Component.translatable(useBankMode ? "gui.mnera.hub.bank_short" : "gui.mnera.hub.cash_short"));
        aidPayModeBtn.setHighlighted(useBankMode);
        aidPayModeBtn.setAccentColor(useBankMode ? 0xFF21527D : 0xFF7D531B);

        boolean sizeUnlocked = wp != null && (aidLargeSize ? wp.largeUnlocked() : wp.smallUnlocked());
        boolean queueOpen = sync != null && sync.aidProjects.size() < sync.maxQueuedAid;
        aidStartBtn.visible = t3Aid;
        aidStartBtn.active = t3Aid && wp != null && sizeUnlocked && !wp.aidLimitReached() && queueOpen && !sync.depopulatedPaused;

        for (int i = 0; i < MAX_AID_ROWS; i++) {
            boolean showCancel = t3Aid && sync != null && i < sync.aidProjects.size()
                    && sync.aidProjects.get(i).canCancel();
            aidCancelBtns[i].visible = showCancel;
            aidCancelBtns[i].active = showCancel;
        }

        // Tab 3.2: Settings
        renameBox.visible = t3Set;
        renameSaveBtn.visible = t3Set;
        renameSaveBtn.active = canManage;
        relocateBtn.visible = t3Set;
        relocateBtn.active = canManage;
        terminateBtn.visible = t3Set;
        terminateBtn.active = canManage;
        terminateBtn.setHighlighted(confirmTerminate);
        terminateBtn.setMessage(Component.translatable(
                confirmTerminate ? "gui.mnera.hub.terminate_confirm" : "gui.mnera.hub.terminate"
        ));
    }

    @Override
    protected void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight, TEX_SIZE, TEX_SIZE);

        // Banner LCD left emblem: Mayor Crown (212,248,16x16)
        g.blit(TEXTURE, leftPos + 13, topPos + 25, MneraUiWidgets.HUB_MAYOR_CROWN_U, MneraUiWidgets.HUB_BADGE_V, 16, 16, TEX_SIZE, TEX_SIZE);

        if (sync == null) {
            return;
        }

        // Banner LCD: Biome 10x10 emblem (biomeU, 266)
        int biomeU = MneraUiWidgets.hubBiomeU(sync.biomeStyleId);
        g.blit(TEXTURE, leftPos + 196, topPos + 23, biomeU, MneraUiWidgets.HUB_BIOME_V, 10, 10, TEX_SIZE, TEX_SIZE);

        // Banner LCD: Weekly Calendar 12x12 icon (232, 248)
        g.blit(TEXTURE, leftPos + 178, topPos + 33, MneraUiWidgets.HUB_CALENDAR_U, MneraUiWidgets.HUB_BADGE_V, 12, 12, TEX_SIZE, TEX_SIZE);

        // Banner LCD: Right status icon cluster (Season 12x12, CPI arrow 10x10, Chunk-Loader 16x16)
        int seasonU = MneraUiWidgets.hubSeasonU(sync.seasonKey);
        if (seasonU >= 0) {
            g.blit(TEXTURE, leftPos + 274, topPos + 27, seasonU, MneraUiWidgets.HUB_SEASON_V, 12, 12, TEX_SIZE, TEX_SIZE);
        }
        int cpiU = sync.cpi > 1.08
                ? MneraUiWidgets.HUB_CPI_UP_U
                : (sync.cpi < 0.92 ? MneraUiWidgets.HUB_CPI_DOWN_U : MneraUiWidgets.HUB_CPI_STABLE_U);
        g.blit(TEXTURE, leftPos + 289, topPos + 28, cpiU, MneraUiWidgets.HUB_CPI_V, 10, 10, TEX_SIZE, TEX_SIZE);

        if (sync.chunkLoaderActive) {
            g.blit(TEXTURE, leftPos + 303, topPos + 25, MneraUiWidgets.HUB_CHUNK_LOADER_U, MneraUiWidgets.HUB_BADGE_V, 16, 16, TEX_SIZE, TEX_SIZE);
        } else {
            // Subtle dim socket showing chunk loader slot inactive
            g.fill(leftPos + 304, topPos + 26, leftPos + 318, topPos + 40, 0xFF1A2433);
            g.fill(leftPos + 305, topPos + 27, leftPos + 317, topPos + 39, 0xFF0E1621);
        }

        // Viewport tab-specific chrome (drawn beneath buttons & labels!)
        switch (activeTab) {
            case 0 -> renderOrdersChrome(g);
            case 1 -> renderWarehouseChrome(g);
            case 2 -> renderEconomyChrome(g);
            case 3 -> renderGrowthChrome(g);
        }
    }

    private void renderOrdersChrome(ForgeUiGraphics g) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int start = orderPage * ORDERS_PER_PAGE;
        for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardX = leftPos + 11;
            int cardY = topPos + 68 + i * 26;
            int cardW = 309;
            int cardH = 24;

            int borderCol = o.isVillageBuy() ? 0xFF3E3524 : 0xFF233952;
            int bgCol = (i % 2 == 0) ? 0xFF162232 : 0xFF131E2D;
            int accentCol = o.isVillageBuy() ? 0xFFF0A43A : 0xFF3B96FF;

            g.fill(cardX, cardY, cardX + cardW, cardY + cardH, borderCol);
            g.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + cardH - 1, bgCol);
            g.fill(cardX, cardY, cardX + 2, cardY + cardH, accentCol);

            // Inline 2px bottom progress bar along card bottom
            int barX = cardX + 2;
            int barW = cardW - 3;
            int barY = cardY + cardH - 2;
            g.fill(barX, barY, barX + barW, barY + 2, 0xFF0B121C);
            if (o.totalQty() > 0 && o.fulfilledQty() > 0) {
                int fillW = Math.min(barW, Math.max(2, (barW * o.fulfilledQty()) / o.totalQty()));
                g.fill(barX, barY, barX + fillW, barY + 2, accentCol);
            }

            // Order specialty/seasonal tag chip backdrops + 8x8 gem sprites (spacious 46px chips!)
            boolean hasBiome = o.biomeSpecialty();
            boolean hasSeason = o.seasonalBonus();
            if (hasBiome && hasSeason) {
                drawOrderTagChipBg(g, leftPos + 144, cardY + 2, 46, true, o.isVillageBuy());
                drawOrderTagChipBg(g, leftPos + 193, cardY + 2, 46, false, o.isVillageBuy());
                g.blit(TEXTURE, leftPos + 145, cardY + 3, MneraUiWidgets.HUB_TAG_BIOME_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
                g.blit(TEXTURE, leftPos + 194, cardY + 3, MneraUiWidgets.HUB_TAG_SEASON_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
            } else if (hasBiome) {
                drawOrderTagChipBg(g, leftPos + 185, cardY + 2, 54, true, o.isVillageBuy());
                g.blit(TEXTURE, leftPos + 186, cardY + 3, MneraUiWidgets.HUB_TAG_BIOME_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
            } else if (hasSeason) {
                drawOrderTagChipBg(g, leftPos + 185, cardY + 2, 54, false, o.isVillageBuy());
                g.blit(TEXTURE, leftPos + 186, cardY + 3, MneraUiWidgets.HUB_TAG_SEASON_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
            }
        }
    }

    private void drawOrderTagChipBg(ForgeUiGraphics g, int x, int y, int w, boolean biomeTag, boolean isBuy) {
        int border = biomeTag
                ? (isBuy ? 0xFFB88028 : 0xFF2D8C54)
                : (isBuy ? 0xFFC47A24 : 0xFF2A8EA8);
        int fillCol = biomeTag
                ? (isBuy ? 0xFF2E2212 : 0xFF132A1E)
                : (isBuy ? 0xFF302014 : 0xFF122833);
        g.fill(x, y, x + w, y + 10, border);
        g.fill(x + 1, y + 1, x + w - 1, y + 9, fillCol);
    }

    private void renderWarehouseChrome(ForgeUiGraphics g) {
        int slotU = warehouseOutbound ? MneraUiWidgets.HUB_SLOT_OUTBOUND_U : MneraUiWidgets.HUB_SLOT_INBOUND_U;
        for (int r = 0; r < WH_ROWS; r++) {
            for (int c = 0; c < WH_COLS; c++) {
                g.blit(TEXTURE, leftPos + WH_GRID_X + c * 18, topPos + WH_GRID_Y + r * WH_ROW_STEP,
                        slotU, MneraUiWidgets.HUB_SLOT_V, 18, 18, TEX_SIZE, TEX_SIZE);
            }
        }
    }

    private void renderEconomyChrome(ForgeUiGraphics g) {
        // Left dark ledger KPI card (11,51,152x94)
        int cx = leftPos + 11;
        int cy = topPos + 51;
        g.fill(cx, cy, cx + 152, cy + 94, 0xFF3A3122);
        g.fill(cx + 1, cy + 1, cx + 151, cy + 93, 0xFF141F2E);
        g.fill(cx + 3, cy + 15, cx + 149, cy + 16, 0xFF25354A);
        g.fill(cx + 3, cy + 40, cx + 149, cy + 41, 0xFF25354A);
        g.fill(cx + 3, cy + 65, cx + 149, cy + 66, 0xFF25354A);
    }

    private void renderGrowthChrome(ForgeUiGraphics g) {
        if (growthSubTab == 0) {
            // Two ledger cards: Left Upgrade/Expansion (11,68,152x77), Right Telemetry (167,68,153x77)
            g.fill(leftPos + 11, topPos + 68, leftPos + 163, topPos + 145, 0xFF3A3122);
            g.fill(leftPos + 12, topPos + 69, leftPos + 162, topPos + 144, 0xFF141F2E);
            g.fill(leftPos + 14, topPos + 105, leftPos + 160, topPos + 106, 0xFF26374C);

            g.fill(leftPos + 167, topPos + 68, leftPos + 320, topPos + 145, 0xFF3A3122);
            g.fill(leftPos + 168, topPos + 69, leftPos + 319, topPos + 144, 0xFF141F2E);
            g.fill(leftPos + 170, topPos + 116, leftPos + 317, topPos + 117, 0xFF26374C);

            // Render biome 10x10 emblem inside right telemetry card
            int biomeU = MneraUiWidgets.hubBiomeU(sync.biomeStyleId);
            g.blit(TEXTURE, leftPos + 171, topPos + 83, biomeU, MneraUiWidgets.HUB_BIOME_V, 10, 10, TEX_SIZE, TEX_SIZE);
        } else if (growthSubTab == 1) {
            // Left Aid Picker card (11,68,152x77), Right Aid Queue card (167,68,153x77)
            g.fill(leftPos + 11, topPos + 68, leftPos + 163, topPos + 145, 0xFF3A3122);
            g.fill(leftPos + 12, topPos + 69, leftPos + 162, topPos + 144, 0xFF141F2E);

            g.fill(leftPos + 167, topPos + 68, leftPos + 320, topPos + 145, 0xFF3A3122);
            g.fill(leftPos + 168, topPos + 69, leftPos + 319, topPos + 144, 0xFF141F2E);
        } else {
            // Settings full-width card (11,68,309x77)
            g.fill(leftPos + 11, topPos + 68, leftPos + 320, topPos + 145, 0xFF3A3122);
            g.fill(leftPos + 12, topPos + 69, leftPos + 319, topPos + 144, 0xFF141F2E);
        }
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        if (sync == null) {
            return;
        }

        // --- Banner LCD (8,21,316x25 -> interior 11..322, 22..44) ---
        MneraUiWidgets.drawPillBadge(
                g, font, 32, 23, 28, 10,
                0xFF3C2B0D, 0xFFE0B038,
                "Lv." + sync.level, 0xFFE87A
        );
        MneraUiWidgets.drawFittedStringScaled(
                g, font, sync.villageName, 63, 25, 130, 0.95F, 0.65F, 0xFFF4D4, true
        );
        String biomeName = Component.translatable("biome.mnera." + sync.biomeStyleId).getString();
        MneraUiWidgets.drawFittedStringScaled(
                g, font, biomeName, 208, 25, 62, 0.90F, 0.62F,
                MneraUiWidgets.biomeTextColor(sync.biomeStyleId), false
        );

        String popFunds = Component.translatable("gui.mnera.hub.population", sync.population).getString()
                + " · " + MneraUiWidgets.compactIc(sync.villageBalance) + " UC";
        MneraUiWidgets.drawFittedStringScaled(
                g, font, popFunds, 32, 35, 144, 0.90F, 0.62F, 0x9EE8D8, false
        );
        String countdown = MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining());
        MneraUiWidgets.drawFittedStringScaled(
                g, font, countdown, 192, 35, 50, 0.90F, 0.60F, 0xFFE27A, false
        );
        String unempShort = sync.unemploymentPct + "%" + (sync.employmentBonusActive ? "\u2605" : "");
        MneraUiWidgets.drawRightFittedString(
                g, font, unempShort, 270, 35, 26, 0.85F, 0.60F,
                sync.employmentBonusActive ? 0x66FF99 : 0xFFCC66
        );

        // --- Status LCD (183,176,140x53 -> interior 185..321, 179..227) ---
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.status.bank", MneraUiWidgets.compactIc(sync.activeBankBalance)).getString(),
                187, 181, 132, 0.92F, 0.68F, 0x6EF29E, false);
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.status.inbound", sync.inboundUsed).getString(),
                187, 190, 132, 0.92F, 0.68F, 0x7CC2FF, false);
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.status.outbound", sync.outboundUsed).getString(),
                187, 199, 132, 0.92F, 0.68F, 0xFFBD6B, false);
        g.fill(185, 208, 321, 209, 0xFF28384D);

        if (!activeFeedback.isEmpty()) {
            List<FormattedCharSequence> fbLines = font.split(activeFeedbackComponent, 180);
            if (fbLines.size() <= 1) {
                MneraUiWidgets.drawFittedStringScaled(g, font, activeFeedback, 187, 212, 132, 0.85F, 0.56F, 0xFFE27A, false);
            } else {
                g.pushPose();
                g.translate(187.0F, 210.0F, 0.0F);
                g.scale(0.68F, 0.68F, 1.0F);
                for (int i = 0; i < Math.min(2, fbLines.size()); i++) {
                    g.drawString(font, fbLines.get(i), 0, i * 11, 0xFFE27A, false);
                }
                g.popPose();
            }
        } else {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable(sync.chunkLoaderActive ? "gui.mnera.hub.status.cl_on" : "gui.mnera.hub.status.cl_off").getString(),
                    187, 212, 132, 0.90F, 0.68F, sync.chunkLoaderActive ? 0x66FF99 : 0x889EB3, false);
        }

        // --- Viewport content (8,48,316x101) ---
        switch (activeTab) {
            case 0 -> renderOrdersLabels(g);
            case 1 -> renderWarehouseLabels(g);
            case 2 -> renderEconomyTab(g);
            case 3 -> renderGrowthLabels(g);
        }
    }

    private void renderOrdersLabels(ForgeUiGraphics g) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int maxPage = Math.max(1, (list.size() + ORDERS_PER_PAGE - 1) / ORDERS_PER_PAGE);
        String pageStr = (orderPage + 1) + " / " + maxPage;
        MneraUiWidgets.drawCenteredFittedString(g, font, pageStr, 222, 54, 58, 0.90F, 0.65F, 0xC8D8E8);

        if (list.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    g, font,
                    Component.translatable(sync.depopulatedPaused
                            ? "gui.mnera.hub.paused_depopulated"
                            : "gui.mnera.hub.no_orders").getString(),
                    16, 98, 300, 0.95F, 0.68F, 0xFFAA66
            );
            return;
        }
        int start = orderPage * ORDERS_PER_PAGE;
        for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardY = 68 + i * 26;
            String itemName = MneraIds.localizedItemName(o.itemId(), o.enchantSpec());

            boolean hasBiome = o.biomeSpecialty();
            boolean hasSeason = o.seasonalBonus();
            int nameMaxW = (hasBiome && hasSeason) ? 105 : ((hasBiome || hasSeason) ? 145 : 200);
            int nameCol = hasSeason ? 0xFFF08A : (hasBiome ? 0xD8FFE6 : 0xEEF4FA);
            MneraUiWidgets.drawFittedStringScaled(g, font, itemName, 35, cardY + 3, nameMaxW, 0.95F, 0.65F, nameCol, false);

            // Render crisp tag label next to 8x8 gem sprite
            if (hasBiome && hasSeason) {
                String bTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.biome_buy" : "gui.mnera.order.tag.biome_sell").getString();
                String sTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.season_buy" : "gui.mnera.order.tag.season_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, bTag, 155, cardY + 3, 34, 0.78F, 0.56F,
                        o.isVillageBuy() ? 0xFFD270 : 0x82F2A8, false);
                MneraUiWidgets.drawFittedStringScaled(g, font, sTag, 204, cardY + 3, 34, 0.78F, 0.56F,
                        o.isVillageBuy() ? 0xFFCC70 : 0x80ECFF, false);
            } else if (hasBiome) {
                String bTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.biome_buy" : "gui.mnera.order.tag.biome_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, bTag, 196, cardY + 3, 42, 0.82F, 0.58F,
                        o.isVillageBuy() ? 0xFFD270 : 0x82F2A8, false);
            } else if (hasSeason) {
                String sTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.season_buy" : "gui.mnera.order.tag.season_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, sTag, 196, cardY + 3, 42, 0.82F, 0.58F,
                        o.isVillageBuy() ? 0xFFCC70 : 0x80ECFF, false);
            }

            // Line 2: Progress & unit price
            String qtyStr = Component.translatable("gui.mnera.hub.order_progress", o.fulfilledQty(), o.totalQty()).getString();
            MneraUiWidgets.drawFittedStringScaled(g, font, qtyStr, 35, cardY + 13, 120, 0.85F, 0.62F, 0xAAD8F2, false);
            String priceStr = Component.translatable("gui.mnera.hub.unit_price", o.unitPrice()).getString();
            MneraUiWidgets.drawRightFittedString(g, font, priceStr, 239, cardY + 13, 80, 0.85F, 0.62F, 0x6EF29E);
        }
    }

    private void renderWarehouseLabels(ForgeUiGraphics g) {
        String pg = (warehousePage + 1) + "/" + Math.max(1, sync.totalPages);
        MneraUiWidgets.drawCenteredFittedString(g, font, pg, 270, 54, 32, 0.90F, 0.65F, 0xDDEEFF);
    }

    private void renderEconomyTab(ForgeUiGraphics g) {
        int col = sync.cpi > 1.08 ? 0xFF7A5A : (sync.cpi < 0.92 ? 0x5AE2FF : 0x66F298);
        String regimeKey = switch (sync.inflationState) {
            case "DEFLATION" -> "gui.mnera.economy.deflation";
            case "STABLE" -> "gui.mnera.economy.stable";
            default -> "gui.mnera.economy.inflation";
        };
        String cpiHead = Component.translatable("gui.mnera.hub.status.cpi", String.format(Locale.ROOT, "%.2f", sync.cpi)).getString()
                + " · " + Component.translatable(regimeKey).getString();
        MneraUiWidgets.drawFittedStringScaled(g, font, cpiHead, 15, 55, 144, 0.92F, 0.62F, col, false);

        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.economy.money_short", MneraUiWidgets.compactIc(sync.moneySupply)).getString(),
                15, 70, 144, 0.90F, 0.62F, 0xFFE07A, false);
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.economy.goods_short", MneraUiWidgets.compactIc(Math.round(sync.goodsCirculation))).getString(),
                15, 81, 144, 0.90F, 0.62F, 0x82EED2, false);

        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.economy.season", Component.translatable("season.mnera." + sync.seasonKey)).getString(),
                15, 95, 144, 0.90F, 0.62F, 0xAAD8F2, false);
        int clampedTier = Math.max(0, Math.min(5, sync.playerTierLevel));
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("tier.mnera." + clampedTier).getString(),
                15, 106, 144, 0.85F, 0.60F, 0xD2DAE4, false);

        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.unemployment", sync.unemploymentPct, sync.unemployedCount, sync.workforceCount).getString(),
                15, 120, 144, 0.85F, 0.58F, sync.employmentBonusActive ? 0x66F298 : 0xFFCC66, false);
        String bonusLine = sync.employmentBonusActive
                ? Component.translatable("gui.mnera.hub.unemployment_bonus", sync.qtyBonusPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", sync.lowUnempThresholdPct).getString();
        MneraUiWidgets.drawFittedStringScaled(g, font, bonusLine,
                15, 132, 144, 0.80F, 0.54F, sync.employmentBonusActive ? 0x66FF99 : 0x8CA0B5, false);

        MneraUiWidgets.drawCpiLineChart(g, font, 167, 51, 153, 94, sync.cpiHistory, false);
    }

    private void renderGrowthLabels(ForgeUiGraphics g) {
        switch (growthSubTab) {
            case 0 -> renderExpansionSubTab(g);
            case 1 -> renderAidSubTab(g);
            case 2 -> renderSettingsSubTab(g);
        }
    }

    private void renderExpansionSubTab(ForgeUiGraphics g) {
        // Left card: Upgrade (y=71..103) + Expansion (y=107..143)
        if (sync.level >= 10) {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.hub.max_level").getString(), 15, 74, 144, 0.90F, 0.65F, 0x66F298, false);
        } else {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.hub.upgrade_cost", sync.nextSinkCost).getString(),
                    15, 71, 144, 0.88F, 0.62F, 0xFFE070, false);
            String req = Component.translatable(
                    "gui.mnera.hub.upgrade_req",
                    sync.population + "/" + sync.nextMinPop,
                    MneraUiWidgets.compactIc(sync.cumulativeVolume) + "/" + MneraUiWidgets.compactIc(sync.nextMinVol),
                    MneraUiWidgets.compactIc(sync.villageBalance) + "/" + MneraUiWidgets.compactIc(sync.nextMinBal)
            ).getString();
            MneraUiWidgets.drawFittedStringScaled(g, font, req, 15, 80, 144, 0.82F, 0.56F, 0xAAD8F2, false);
        }

        if (sync.hasJob) {
            int pct = sync.jobTotal > 0 ? (sync.jobPlaced * 100) / sync.jobTotal : 0;
            String msg = Component.translatable(
                    "gui.mnera.expansion.building",
                    Component.translatable("project.mnera." + sync.jobProjectKey),
                    pct
            ).getString();
            MneraUiWidgets.drawFittedStringScaled(g, font, msg, 15, 112, 144, 0.88F, 0.62F, 0x66F298, false);
        } else if (sync.hasExpansion) {
            String proj = Component.translatable(
                    "gui.mnera.expansion.project",
                    Component.translatable("project.mnera." + sync.expProjectKey)
            ).getString();
            MneraUiWidgets.drawFittedStringScaled(g, font, proj, 15, 108, 144, 0.85F, 0.60F, 0xFFE07A, false);
            renderMaterialLines(g, sync.expMaterials, 15, 116, 123, 144);
        } else {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.expansion.none").getString(), 15, 113, 144, 0.88F, 0.62F, 0x99AEBF, false);
        }

        // Right telemetry card (167..320, y=68..145)
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.trade_volume", MneraUiWidgets.compactIc(sync.cumulativeVolume)).getString(),
                171, 72, 144, 0.88F, 0.62F, 0xAAD8F2, false);
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("biome.mnera." + sync.biomeStyleId).getString(),
                184, 84, 131, 0.90F, 0.64F, MneraUiWidgets.biomeTextColor(sync.biomeStyleId), false);
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.unemployment", sync.unemploymentPct, sync.unemployedCount, sync.workforceCount).getString(),
                171, 96, 144, 0.84F, 0.58F, sync.employmentBonusActive ? 0x66F298 : 0xFFCC66, false);
        String empDetail = sync.employmentBonusActive
                ? Component.translatable("gui.mnera.hub.unemployment_bonus", sync.qtyBonusPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", sync.lowUnempThresholdPct).getString();
        MneraUiWidgets.drawFittedStringScaled(g, font, empDetail,
                171, 106, 144, 0.78F, 0.54F, sync.employmentBonusActive ? 0x66FF99 : 0x8CA0B5, false);

        if (!sync.nearbyTreraStations.isEmpty()) {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.terminal.trera_nearby", sync.nearbyTreraStations.size()).getString(),
                    171, 120, 144, 0.85F, 0.60F, 0x5CEEFF, false);
            for (int i = 0; i < Math.min(2, sync.nearbyTreraStations.size()); i++) {
                String label = TreraSoftBridge.formatStationLabel(sync.nearbyTreraStations.get(i));
                MneraUiWidgets.drawFittedStringScaled(g, font, label, 171, 129 + i * 8, 144, 0.78F, 0.54F, 0xAAD8F2, false);
            }
        } else if (sync.hasExpansion) {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.expansion.budget", sync.expBudget).getString(),
                    171, 120, 144, 0.86F, 0.60F, 0x82EED2, false);
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.hub.refresh_label",
                            MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining())).getString(),
                    171, 131, 144, 0.86F, 0.60F, 0xFFE27A, false);
        } else {
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.hub.refresh_label",
                            MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining())).getString(),
                    171, 122, 144, 0.88F, 0.62F, 0xFFE27A, false);
        }
    }

    private void renderMaterialLines(
            ForgeUiGraphics g, List<S2CHubSyncPacket.MatDto> mats, int x, int y1, int y2, int maxW
    ) {
        int matCount = mats.size();
        int splitIdx = matCount <= 2 ? matCount : (matCount + 1) / 2;
        StringBuilder line1 = new StringBuilder();
        StringBuilder line2 = new StringBuilder();
        boolean line1AllMet = true;
        boolean line2AllMet = true;
        for (int i = 0; i < matCount; i++) {
            S2CHubSyncPacket.MatDto m = mats.get(i);
            boolean met = m.delivered() >= m.required();
            StringBuilder dst = i < splitIdx ? line1 : line2;
            if (i < splitIdx) {
                line1AllMet &= met;
            } else {
                line2AllMet &= met;
            }
            if (dst.length() > 0) {
                dst.append(' ');
            }
            dst.append(MneraIds.localizedItemName(m.itemId(), null))
                    .append(':')
                    .append(m.delivered())
                    .append('/')
                    .append(m.required());
        }
        if (line1.length() > 0) {
            MneraUiWidgets.drawFittedStringScaled(
                    g, font, line1.toString(), x, y1, maxW, 0.78F, 0.54F,
                    line1AllMet ? 0x66FF99 : 0xFFCC66, false
            );
        }
        if (line2.length() > 0) {
            MneraUiWidgets.drawFittedStringScaled(
                    g, font, line2.toString(), x, y2, maxW, 0.78F, 0.54F,
                    line2AllMet ? 0x66FF99 : 0xFFCC66, false
            );
        }
    }

    private void renderAidSubTab(ForgeUiGraphics g) {
        // Left card: Profession picker, live CPI quote & gather speed
        S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
        if (wp != null) {
            String profName = MneraUiWidgets.localizedProfessionName(
                    wp.professionId(), wp.archetypeName(), wp.displayNameFallback()
            );
            MneraUiWidgets.drawFittedStringScaled(g, font, profName, 53, 76, 88, 0.90F, 0.64F, 0xFFE888, false);
            long cost = aidLargeSize ? wp.costLargeUc() : wp.costSmallUc();
            boolean unlocked = aidLargeSize ? wp.largeUnlocked() : wp.smallUnlocked();
            MneraUiWidgets.drawFittedStringScaled(g, font,
                    Component.translatable("gui.mnera.aid.cost", cost).getString(),
                    15, 109, 144, 0.88F, 0.62F, unlocked ? 0x66F298 : 0xFF8866, false);
        }
        String gatherLine = Component.translatable(
                "gui.mnera.aid.gather_rate",
                String.format(Locale.ROOT, "%.2f", sync.gatherSpeedMult),
                sync.unemployedCount
        ).getString();
        MneraUiWidgets.drawFittedStringScaled(g, font, gatherLine, 15, 118, 144, 0.82F, 0.58F, 0x82EED2, false);

        // Right card: Queue header, low-unemployment bonus & up to 3 aid rows
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.aid.queue_header", sync.aidProjects.size(), sync.maxQueuedAid).getString(),
                171, 71, 145, 0.88F, 0.62F, 0x5CEEFF, false);
        String bonusText = sync.employmentBonusActive
                ? Component.translatable("gui.mnera.aid.bonus_active", sync.qtyBonusPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", sync.lowUnempThresholdPct).getString();
        MneraUiWidgets.drawFittedStringScaled(g, font, bonusText,
                171, 81, 145, 0.78F, 0.54F, sync.employmentBonusActive ? 0x66F298 : 0x8CA0B5, false);

        if (sync.aidProjects.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(g, font,
                    Component.translatable("gui.mnera.aid.queue_empty").getString(),
                    171, 108, 145, 0.88F, 0.64F, 0x889EB3);
            return;
        }
        int rows = Math.min(MAX_AID_ROWS, sync.aidProjects.size());
        for (int i = 0; i < rows; i++) {
            S2CHubSyncPacket.AidProjectDto aid = sync.aidProjects.get(i);
            int ry = 92 + i * 17;
            int rowW = aid.canCancel() ? 100 : 145;
            g.fill(171, ry, 171 + rowW, ry + 16, 0xFF0E1722);
            int fillW = Math.max(0, Math.min(rowW - 2, ((rowW - 2) * aid.progressPct()) / 100));
            int barCol = "BUILDING".equals(aid.statusName())
                    ? 0xFF44DD77
                    : ("NO_SITE".equals(aid.statusName()) ? 0xFFEE6644 : 0xFF44AADD);
            if (fillW > 0) {
                g.fill(172, ry + 14, 172 + fillW, ry + 16, barCol);
            }
            String profName = MneraUiWidgets.localizedProfessionName(
                    aid.professionId(), aid.archetypeName(), aid.displayNameFallback()
            );
            String titleLine = profName + (aid.large() ? " [L]" : " [S]");
            MneraUiWidgets.drawFittedStringScaled(g, font, titleLine, 173, ry + 1, rowW - 4, 0.80F, 0.56F, 0xFFE888, false);
            String statusLine = MneraUiWidgets.formatAidStatus(aid);
            int stCol = "NO_SITE".equals(aid.statusName()) ? 0xFF9966 : 0xAAD8F2;
            MneraUiWidgets.drawFittedStringScaled(g, font, statusLine, 173, ry + 8, rowW - 4, 0.74F, 0.52F, stCol, false);
        }
    }

    private void renderSettingsSubTab(ForgeUiGraphics g) {
        MneraUiWidgets.drawFittedStringScaled(g, font,
                Component.translatable("gui.mnera.hub.rename_placeholder").getString(),
                16, 73, 298, 0.90F, 0.65F, 0xAAD8F2, false);
    }

    @Override
    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {

        ItemStack hoveredCustom = ItemStack.EMPTY;
        List<Component> hoveredTips = null;
        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;

        if (sync != null && activeTab == 0) {
            List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
            int start = orderPage * ORDERS_PER_PAGE;
            for (int i = 0; i < ORDERS_PER_PAGE && start + i < list.size(); i++) {
                S2CHubSyncPacket.OrderDto o = list.get(start + i);
                ItemStack icon = MneraIds.createStack(o.itemId(), 1, "", o.enchantSpec());
                int ix = leftPos + 15;
                int iy = topPos + 72 + i * 26;
                if (!icon.isEmpty()) {
                    g.renderItem(icon, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        if (o.isVillageBuy() && o.optionalTag() != null && !o.optionalTag().isEmpty()) {
                            List<Component> lines = new ArrayList<>(itemTooltipLines(icon));
                            lines.add(Component.translatable("gui.mnera.order.tooltip.accepts_tag", o.optionalTag())
                                    .withStyle(ChatFormatting.GOLD));
                            hoveredTips = lines;
                        } else {
                            hoveredCustom = icon;
                        }
                    }
                }
                int cardY = 68 + i * 26;
                if (hoveredTips == null && relY >= cardY + 1 && relY <= cardY + 22) {
                    boolean hasBiome = o.biomeSpecialty();
                    boolean hasSeason = o.seasonalBonus();
                    if (hasBiome && hasSeason) {
                        if (relX >= 144 && relX <= 190 && relY <= cardY + 12) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.biome_buy"
                                    : "gui.mnera.order.tooltip.biome_sell").withStyle(ChatFormatting.GREEN));
                        } else if (relX >= 193 && relX <= 239 && relY <= cardY + 12) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.season_buy"
                                    : "gui.mnera.order.tooltip.season_sell").withStyle(ChatFormatting.AQUA));
                        }
                    } else if (hasBiome && relX >= 185 && relX <= 239 && relY <= cardY + 12) {
                        hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                ? "gui.mnera.order.tooltip.biome_buy"
                                : "gui.mnera.order.tooltip.biome_sell").withStyle(ChatFormatting.GREEN));
                    } else if (hasSeason && relX >= 185 && relX <= 239 && relY <= cardY + 12) {
                        hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                ? "gui.mnera.order.tooltip.season_buy"
                                : "gui.mnera.order.tooltip.season_sell").withStyle(ChatFormatting.AQUA));
                    } else if (o.isVillageBuy() && relX >= 294 && relX <= 316) {
                        hoveredTips = List.of(Component.translatable(o.autoFulfill()
                                ? "gui.mnera.hub.auto_fulfill.on"
                                : "gui.mnera.hub.auto_fulfill.off").withStyle(
                                o.autoFulfill() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
                    }
                }
            }
        } else if (sync != null && activeTab == 1) {
            for (int i = 0; i < sync.warehouseSlots.size() && i < WH_ROWS * WH_COLS; i++) {
                S2CHubSyncPacket.SlotDto s = sync.warehouseSlots.get(i);
                if (s.count() <= 0 || s.itemId().isEmpty()) {
                    continue;
                }
                int col = i % WH_COLS;
                int row = i / WH_COLS;
                int ix = leftPos + WH_GRID_X + col * 18 + 1;
                int iy = topPos + WH_GRID_Y + row * WH_ROW_STEP + 1;
                ItemStack stack = MneraIds.createStack(s.itemId(), s.count(), s.nbtJson(), null);
                if (!stack.isEmpty()) {
                    g.renderItem(stack, ix, iy);
                    g.renderItemDecorations(font, stack, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        hoveredCustom = stack;
                    }
                }
            }
        } else if (sync != null && activeTab == 3 && growthSubTab == 1) {
            S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
            if (wp != null) {
                ItemStack wsIcon = MneraIds.createBlockOrItemIcon(wp.workstationBlockId());
                int ix = leftPos + 34;
                int iy = topPos + 72;
                if (!wsIcon.isEmpty()) {
                    g.renderItem(wsIcon, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        hoveredCustom = wsIcon;
                    }
                }
                if (hoveredCustom.isEmpty() && wp.aidLimitReached()
                        && relX >= 15 && relX < 159 && relY >= 129 && relY < 143) {
                    hoveredTips = List.of(Component.translatable(
                            "status.mnera.aid.profession_limit",
                            WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION
                    ).withStyle(ChatFormatting.RED));
                }
            }
            if (hoveredTips == null) {
                int rows = Math.min(MAX_AID_ROWS, sync.aidProjects.size());
                for (int i = 0; i < rows; i++) {
                    S2CHubSyncPacket.AidProjectDto aid = sync.aidProjects.get(i);
                    int ry = 92 + i * 17;
                    int maxHoverX = aid.canCancel() ? 271 : 316;
                    if (relX >= 171 && relX <= maxHoverX && relY >= ry && relY <= ry + 16) {
                        hoveredTips = MneraUiWidgets.buildAidMaterialsTooltip(aid);
                        break;
                    }
                }
            }
        }

        // Banner LCD hover tooltips
        if (sync != null && hoveredCustom.isEmpty() && hoveredTips == null && relY >= 21 && relY <= 45) {
            if (relX >= 195 && relX <= 270 && relY <= 33) {
                hoveredTips = List.of(Component.translatable(
                        "gui.mnera.hub.biome_tooltip",
                        Component.translatable("biome.mnera." + sync.biomeStyleId)
                ).withStyle(ChatFormatting.GOLD));
            } else if (relX >= 177 && relX <= 242 && relY >= 33) {
                hoveredTips = List.of(Component.translatable(
                        "gui.mnera.hub.refresh_tooltip",
                        MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining())
                ).withStyle(ChatFormatting.YELLOW));
            } else if (relX >= 243 && relX <= 272 && relY >= 33) {
                List<Component> empTips = new ArrayList<>();
                empTips.add(Component.translatable(
                        "gui.mnera.hub.unemployment", sync.unemploymentPct, sync.unemployedCount, sync.workforceCount
                ).withStyle(sync.employmentBonusActive ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
                empTips.add(sync.employmentBonusActive
                        ? Component.translatable("gui.mnera.aid.bonus_active", sync.qtyBonusPct)
                                .withStyle(ChatFormatting.AQUA)
                        : Component.translatable("gui.mnera.aid.bonus_inactive", sync.lowUnempThresholdPct)
                                .withStyle(ChatFormatting.GRAY));
                hoveredTips = empTips;
            } else if (relX >= 273 && relX <= 287 && MneraUiWidgets.hubSeasonU(sync.seasonKey) >= 0) {
                hoveredTips = List.of(Component.translatable(
                        "gui.mnera.hub.season_tooltip",
                        Component.translatable("season.mnera." + sync.seasonKey)
                ).withStyle(ChatFormatting.AQUA));
            } else if (relX >= 288 && relX <= 301) {
                String regimeKey = switch (sync.inflationState) {
                    case "DEFLATION" -> "gui.mnera.economy.deflation";
                    case "STABLE" -> "gui.mnera.economy.stable";
                    default -> "gui.mnera.economy.inflation";
                };
                hoveredTips = List.of(
                        Component.translatable("gui.mnera.economy.cpi", String.format(Locale.ROOT, "%.2f", sync.cpi))
                                .withStyle(ChatFormatting.GOLD),
                        Component.translatable(regimeKey).withStyle(ChatFormatting.GRAY)
                );
            } else if (relX >= 302 && relX <= 320) {
                hoveredTips = List.of(Component.translatable(
                        sync.chunkLoaderActive ? "gui.mnera.hub.chunk_loader.active" : "gui.mnera.hub.chunk_loader.inactive"
                ).withStyle(sync.chunkLoaderActive ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            }
        }

        if (!hoveredCustom.isEmpty()) {
            g.renderItemTooltip(font, hoveredCustom, mouseX, mouseY);
        } else if (hoveredTips != null && !hoveredTips.isEmpty()) {
            g.renderComponentTooltip(font, hoveredTips, mouseX, mouseY);
        } else if (sync != null && !activeFeedback.isEmpty()
                && relX >= 183 && relX <= 323 && relY >= 208 && relY <= 229) {
            g.renderFormattedTooltip(font, font.split(activeFeedbackComponent, 220), mouseX, mouseY);
        } else {
            renderSlotTooltip(g, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (sync != null && activeTab == 1) {
            int relX = (int) mouseX - (leftPos + WH_GRID_X);
            int relY = (int) mouseY - (topPos + WH_GRID_Y);
            if (relX >= 0 && relY >= 0 && relX < WH_COLS * 18 && relY < WH_ROWS * WH_ROW_STEP) {
                int col = relX / 18;
                int row = relY / WH_ROW_STEP;
                if (relY - row * WH_ROW_STEP < 18) {
                    int idx = row * WH_COLS + col;
                    if (idx < sync.warehouseSlots.size()) {
                        int absSlot = sync.warehouseSlots.get(idx).absSlot();
                        MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                                menu.getHubPos(),
                                C2SHubActionPacket.Action.WAREHOUSE_SLOT_CLICK,
                                absSlot,
                                0,
                                button == 1,
                                ""
                        ));
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (searchBox.visible && searchBox.isFocused()) {
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (renameBox.visible && renameBox.isFocused()) {
            renameBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
