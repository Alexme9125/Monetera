package com.monetera.mnera.forge.client;

import com.monetera.mnera.village.VillageIds;
import com.monetera.mnera.forge.client.MneraUiWidgets.ButtonTheme;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.gui.CooperationHubMenu;
import com.monetera.mnera.forge.network.C2SHubActionPacket;
import com.monetera.mnera.forge.network.MneraForgeNetwork;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.BasketPanel;
import com.monetera.mnera.village.HubLayout;
import com.monetera.mnera.village.HubPages;
import com.monetera.mnera.village.MarketBoard;
import com.monetera.mnera.village.ProjectPicker;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Forge bespoke Gilded Bronze &amp; Deep Ledger screen for {@code mnera:cooperation_hub}
 * matching {@code gui/cooperation_hub.png} (332x236 in a 512x512 atlas): Orders, spacious 16x4
 * Warehouse view, Macro Economy + CPI Chart, and Growth / Aid / Industry / Settings.
 */
public class CooperationHubScreen extends ForgeContainerScreen<CooperationHubMenu> {

    private static final ResourceLocation TEXTURE = MneraIds.id("textures/gui/cooperation_hub.png");
    private static final int TEX_SIZE = MneraUiWidgets.HUB_TEX_SIZE;
    private HubLayout layout = HubLayout.ORIGINAL;
    private static final int MAX_AID_ROWS = 3;
    private static final int WH_PAGE_SIZE = HubLayout.STORAGE_PAGE_SIZE;

    @Nullable
    private S2CHubSyncPacket sync;

    private int activeTab = 0; // 0=Orders, 1=Warehouse, 2=Economy, 3=Growth(Expansion/Aid/Industry/Settings)
    private int growthSubTab = 0; // 0=Expansion, 1=Aid, 2=Industry, 3=Settings
    private boolean useBankMode = true;
    private boolean showBuyOrders = false; // false=Village Sells, true=Village Buys
    private int orderQtyPreset = 0; // 0=1x, 1=8x, 2=Max
    private int orderPage = 0;
    private final ProjectPicker picker = new ProjectPicker();
    private final BasketPanel basket = new BasketPanel(false);
    private MneraUiWidgets.CompactButton basketBtn;
    private MneraUiWidgets.CompactButton groupBtn;
    private MneraUiWidgets.CompactButton pickBtn;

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
    private final MneraUiWidgets.CompactButton[] orderActionBtns = new MneraUiWidgets.CompactButton[HubLayout.MAX_ROWS];
    private final MneraUiWidgets.CompactButton[] orderAutoBtns = new MneraUiWidgets.CompactButton[HubLayout.MAX_ROWS];

    // Warehouse controls
    private MneraUiWidgets.CompactButton zoneToggleBtn;
    private EditBox searchBox;
    private MneraUiWidgets.CompactButton whPrevBtn;
    private MneraUiWidgets.CompactButton whNextBtn;
    private MneraUiWidgets.CompactButton whDepositBtn;

    // Tab 3 sub-tab switcher (Expansion / Aid / Industry / Settings)
    private final MneraUiWidgets.CompactButton[] growthTabs = new MneraUiWidgets.CompactButton[4];
    private final ForgeIndustryWidgets industry = new ForgeIndustryWidgets(false);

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

    // Tab 3.3: Settings controls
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
        int first = orderPage * layout.rows();
        layout = HubLayout.fit(width, height);
        imageWidth = layout.width();
        imageHeight = layout.height();
        orderPage = first / layout.rows();
        menu.layout(layout);
        basket.layout(11, 51, layout.bodyWidth(), layout.bottom() - 51);
        industry.layout(11, 68, layout.bodyWidth(), layout.bodyHeight());
        super.init();

        // Four tabs split the available rail with one-pixel separators.
        String[] tabKeys = {
                "gui.mnera.hub.tab.orders",
                "gui.mnera.hub.tab.warehouse",
                "gui.mnera.hub.tab.economy",
                "gui.mnera.hub.tab.growth"
        };
        int tabRail = imageWidth - 17;
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + 9 + i * tabRail / 4, topPos + 5,
                    (i + 1) * tabRail / 4 - i * tabRail / 4 - 1, 14,
                    Component.translatable(tabKeys[i]),
                    btn -> switchTab(idx),
                    ButtonTheme.HUB_TAB
            ));
        }

        // --- Tab 0: Orders controls (toolbar y=51..65) ---
        payModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(11), topPos + 51, layout.span(11, 39), 14, Component.translatable("gui.mnera.hub.bank_short"),
                btn -> {
                    useBankMode = !useBankMode;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        sideFilterBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(53), topPos + 51, layout.span(53, 44), 14, Component.translatable("gui.mnera.hub.sell_orders"),
                btn -> {
                    picker.reset();
                    showBuyOrders = !showBuyOrders;
                    orderPage = 0;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        qtyPresetBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(100), topPos + 51, layout.span(100, 44), 14, Component.translatable("gui.mnera.hub.qty_preset", 1),
                btn -> {
                    orderQtyPreset = (orderQtyPreset + 1) % 3;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        groupBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(147), topPos + 51, layout.span(147, 53), 14, Component.translatable(picker.groupKey()),
                btn -> {
                    picker.switchGroup();
                    orderPage = 0;
                    refreshWidgetVisibility();
                }, ButtonTheme.HUB_ACTION
        ));
        pickBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(202), topPos + 51, layout.span(202, 24), 14, Component.translatable(picker.pickerKey()),
                btn -> {
                    picker.togglePicker();
                    orderPage = 0;
                    refreshWidgetVisibility();
                }, ButtonTheme.HUB_ACTION
        ));
        basketBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(228), topPos + 51, layout.span(228, 25), 14, Component.translatable("gui.mnera.basket.open"),
                btn -> {
                    picker.reset();
                    basket.open();
                    refreshWidgetVisibility();
                }, ButtonTheme.HUB_PRIMARY
        ));
        orderPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(284), topPos + 51, layout.span(284, 16), 14, Component.translatable("gui.mnera.prev"),
                btn -> {
                    orderPage = Math.max(0, orderPage - 1);
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        orderNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(303), topPos + 51, layout.span(303, 16), 14, Component.translatable("gui.mnera.next"),
                btn -> {
                    orderPage++;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        for (int i = 0; i < layout.rows(); i++) {
            final int row = i;
            int ry = topPos + layout.rowContentY(i);
            orderActionBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + layout.actionX(), ry, layout.actionWidth(), 15, Component.translatable("gui.mnera.hub.buy"),
                    btn -> executeOrderRow(row),
                    ButtonTheme.HUB_PRIMARY
            ));
            orderAutoBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + layout.actionX() + layout.actionWidth() - 22, ry, 22, 15, Component.translatable("gui.mnera.hub.btn.auto_tiny.off"),
                    btn -> toggleOrderAutoRow(row),
                    ButtonTheme.HUB_ACTION
            ));
        }

        // --- Tab 1: Warehouse controls (toolbar y=51..65) ---
        zoneToggleBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(11), topPos + 51, layout.span(11, 70), 14, Component.translatable("gui.mnera.hub.zone.inbound"),
                btn -> {
                    warehouseOutbound = !warehouseOutbound;
                    warehousePage = 0;
                    sendWarehouseView();
                },
                ButtonTheme.HUB_ACTION
        ));
        searchBox = new EditBox(font, leftPos + layout.x(84), topPos + 51, layout.span(84, 118), 14, Component.translatable("gui.mnera.hub.search_placeholder"));
        searchBox.setMaxLength(32);
        searchBox.setResponder(s -> {
            warehousePage = 0;
            sendWarehouseView();
        });
        addRenderableWidget(searchBox);
        whDepositBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(205), topPos + 51, layout.span(205, 44), 14, Component.translatable("gui.mnera.hub.btn.put"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.WAREHOUSE_DEPOSIT_HELD
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        whPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(253), topPos + 51, layout.span(253, 16), 14, Component.translatable("gui.mnera.prev"),
                btn -> {
                    warehousePage = Math.max(0, warehousePage - 1);
                    sendWarehouseView();
                },
                ButtonTheme.HUB_ACTION
        ));
        whNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(303), topPos + 51, layout.span(303, 16), 14, Component.translatable("gui.mnera.next"),
                btn -> {
                    if (sync != null && warehousePage + 1 < sync.totalPages) {
                        warehousePage++;
                        sendWarehouseView();
                    }
                },
                ButtonTheme.HUB_ACTION
        ));

        // --- Tab 3: Sub-tabs (Expansion / Aid / Industry / Settings) at y=51..65 ---
        String[] growthKeys = {"gui.mnera.hub.tab.expansion", "gui.mnera.hub.tab.aid",
                "gui.mnera.industry.tab", "gui.mnera.hub.tab.settings"};
        for (int i = 0; i < growthTabs.length; i++) {
            int index = i;
            growthTabs[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + layout.x(11 + i * 51), topPos + 51, layout.span(11 + i * 51, 48), 14, Component.translatable(growthKeys[i]),
                    btn -> switchGrowthSubTab(index), ButtonTheme.HUB_SUBTAB));
        }
        industry.init(leftPos, topPos, font, this::addRenderableWidget, request ->
                MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                        menu.getHubPos(), C2SHubActionPacket.Action.SET_INDUSTRY, 0, 0, false, request)));

        // --- Tab 3.0: Expansion & Upgrade controls ---
        upgradeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(216), topPos + 51, layout.span(216, 104), 14, Component.translatable("gui.mnera.hub.upgrade_btn"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.UPGRADE_VILLAGE
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        expDeliverBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(11), topPos + layout.bottom() - 15, layout.span(11, 114), 15, Component.translatable("gui.mnera.hub.deliver"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.DELIVER_EXPANSION
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        expAutoBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(129), topPos + layout.bottom() - 15, layout.span(129, 90), 15, Component.translatable("gui.mnera.hub.auto_short.off"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.TOGGLE_EXPANSION_AUTO
                )),
                ButtonTheme.HUB_ACTION
        ));
        expPauseBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(223), topPos + layout.bottom() - 15, layout.span(223, 97), 15, Component.translatable("gui.mnera.hub.pause_btn"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.TOGGLE_EXPANSION_PAUSE
                )),
                ButtonTheme.HUB_ACTION
        ));

        // --- Tab 3.1: Aid Construction controls ---
        aidProfPrevBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(11), topPos + 68, layout.span(11, 16), 16, Component.translatable("gui.mnera.prev"),
                btn -> stepWorkplace(-1),
                ButtonTheme.HUB_ACTION
        ));
        aidProfNextBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(149), topPos + 68, layout.span(149, 16), 16, Component.translatable("gui.mnera.next"),
                btn -> stepWorkplace(1),
                ButtonTheme.HUB_ACTION
        ));
        aidSizeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(168), topPos + 68, layout.span(168, 86), 16, Component.translatable("gui.mnera.aid.size.small"),
                btn -> {
                    aidLargeSize = !aidLargeSize;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        aidPayModeBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(216), topPos + 51, layout.span(216, 104), 14, Component.translatable("gui.mnera.hub.bank_short"),
                btn -> {
                    useBankMode = !useBankMode;
                    refreshWidgetVisibility();
                },
                ButtonTheme.HUB_ACTION
        ));
        aidStartBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(257), topPos + 68, layout.span(257, 63), 16, Component.translatable("gui.mnera.aid.start_btn"),
                btn -> sendStartAid(),
                ButtonTheme.HUB_PRIMARY
        ));
        for (int i = 0; i < MAX_AID_ROWS; i++) {
            final int row = i;
            aidCancelBtns[i] = addRenderableWidget(new MneraUiWidgets.CompactButton(
                    leftPos + layout.x(262), topPos + layout.cancelY(i), layout.span(262, 56), layout.cancelHeight(), Component.translatable("gui.mnera.aid.cancel_btn"),
                    btn -> sendCancelAid(row),
                    ButtonTheme.HUB_DANGER
            ));
        }

        // --- Tab 3.3: Settings controls ---
        renameBox = new EditBox(font, leftPos + layout.x(11), topPos + 71, layout.span(11, 186), 15, Component.translatable("gui.mnera.hub.rename_placeholder"));
        renameBox.setMaxLength(32);
        addRenderableWidget(renameBox);
        renameSaveBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(201), topPos + 71, layout.span(201, 119), 15, Component.translatable("gui.mnera.save"),
                btn -> MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                        menu.getHubPos(), C2SHubActionPacket.Action.RENAME_VILLAGE, 0, 0, false, renameBox.getValue()
                )),
                ButtonTheme.HUB_PRIMARY
        ));
        relocateBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(11), topPos + layout.bottom() - 15, layout.span(11, 150), 15, Component.translatable("gui.mnera.hub.relocate"),
                btn -> MneraForgeNetwork.sendToServer(C2SHubActionPacket.simple(
                        menu.getHubPos(), C2SHubActionPacket.Action.RELOCATE_HUB
                )),
                ButtonTheme.HUB_ACTION
        ));
        terminateBtn = addRenderableWidget(new MneraUiWidgets.CompactButton(
                leftPos + layout.x(169), topPos + layout.bottom() - 15, layout.span(169, 151), 15, Component.translatable("gui.mnera.hub.terminate"),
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
        industry.reset();
        basket.close();
        this.activeTab = tab;
        this.confirmTerminate = false;
        refreshWidgetVisibility();
        if (tab == 1) {
            sendWarehouseView();
        }
    }

    private void switchGrowthSubTab(int sub) {
        industry.reset();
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
        picker.sync(sync.projects);
        if (picker.picking()) {
            return picker.rows(showBuyOrders).stream().map(S2CHubSyncPacket.OrderDto::preview).toList();
        }
        for (S2CHubSyncPacket.OrderDto o : sync.orders) {
            if (!picker.visible(o.orderId())) continue;
            if (o.isVillageBuy() == showBuyOrders && o.remainingQty() > 0) {
                out.add(o);
            }
        }
        return out;
    }

    private void executeOrderRow(int row) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int idx = orderPage * layout.rows() + row;
        if (idx < 0 || idx >= list.size()) {
            return;
        }
        S2CHubSyncPacket.OrderDto order = list.get(idx);
        if (picker.picking()) {
            String request = picker.click(order.orderId());
            if (request != null) {
                MneraForgeNetwork.sendToServer(new C2SHubActionPacket(
                        menu.getHubPos(), C2SHubActionPacket.Action.SELECT_PROJECT, 0, 0, false, request));
            }
            refreshWidgetVisibility();
            return;
        }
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
        int idx = orderPage * layout.rows() + row;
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
        ForgeBasketDisplay.sync(basket, sync, true);
        boolean t0 = activeTab == 0 && !basket.active();
        basketBtn.visible = t0 && sync != null;
        List<S2CHubSyncPacket.OrderDto> orders = filteredOrders();
        int maxOrderPage = Math.max(0, (orders.size() - 1) / layout.rows());
        orderPage = Math.min(orderPage, maxOrderPage);

        payModeBtn.visible = t0 && !picker.picking();
        payModeBtn.setMessage(Component.translatable(useBankMode ? "gui.mnera.hub.bank_short" : "gui.mnera.hub.cash_short"));
        payModeBtn.setHighlighted(useBankMode);
        payModeBtn.setAccentColor(useBankMode ? 0xFF21527D : 0xFF7D531B);

        sideFilterBtn.visible = t0;
        sideFilterBtn.setMessage(Component.translatable(showBuyOrders ? "gui.mnera.hub.buy_orders" : "gui.mnera.hub.sell_orders"));
        sideFilterBtn.setHighlighted(true);
        sideFilterBtn.setAccentColor(showBuyOrders ? 0xFF8C5318 : 0xFF1F4F80);

        qtyPresetBtn.visible = t0 && !picker.picking();
        qtyPresetBtn.setMessage(switch (orderQtyPreset) {
            case 0 -> Component.translatable("gui.mnera.hub.qty_preset", 1);
            case 1 -> Component.translatable("gui.mnera.hub.qty_preset", 8);
            default -> Component.translatable("gui.mnera.hub.qty_preset", Component.translatable("gui.mnera.hub.qty_all"));
        });

        groupBtn.visible = t0;
        groupBtn.setMessage(Component.translatable(picker.groupKey()));
        pickBtn.visible = t0;
        pickBtn.setMessage(Component.translatable(picker.pickerKey()));
        pickBtn.setHighlighted(picker.picking());
        orderPrevBtn.visible = t0;
        orderNextBtn.visible = t0;
        orderPrevBtn.active = orderPage > 0;
        orderNextBtn.active = orderPage < maxOrderPage;

        for (int i = 0; i < layout.rows(); i++) {
            int idx = orderPage * layout.rows() + i;
            boolean has = t0 && idx < orders.size();
            boolean isBuy = has && orders.get(idx).isVillageBuy();
            orderActionBtns[i].visible = has;
            orderAutoBtns[i].visible = isBuy && !picker.picking();
            if (has) {
                S2CHubSyncPacket.OrderDto o = orders.get(idx);
                if (picker.picking()) {
                    ForgeUiCompat.setX(orderActionBtns[i], leftPos + layout.actionX());
                    orderActionBtns[i].setWidth(layout.actionWidth());
                    orderActionBtns[i].setMessage(Component.translatable(picker.buttonKey(o.orderId())));
                    orderActionBtns[i].active = picker.enabled(o.orderId());
                    orderActionBtns[i].setAccentColor(0xFF1F684D);
                    continue;
                }
                orderActionBtns[i].active = true;
                // The automation switch takes the last 22 pixels of a buy row.
                ForgeUiCompat.setX(orderActionBtns[i], leftPos + layout.actionX());
                orderActionBtns[i].setWidth(layout.actionWidth() - (isBuy ? 24 : 0));
                orderActionBtns[i].setMessage(Component.translatable(
                        isBuy ? "gui.mnera.hub.deliver" : "gui.mnera.hub.buy"
                ));
                if (isBuy && sync.villageBalance < o.unitPrice()) {
                    orderActionBtns[i].active = false;
                    orderActionBtns[i].setMessage(Component.translatable("gui.mnera.projects.paused"));
                }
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

        // Tab 3 sub-tabs (0=Expansion, 1=Aid, 2=Industry, 3=Settings)
        boolean t3 = activeTab == 3;
        boolean t3Exp = t3 && growthSubTab == 0;
        boolean t3Aid = t3 && growthSubTab == 1;
        boolean t3Set = t3 && growthSubTab == 3;
        boolean canManage = sync != null && sync.canManage;

        for (int i = 0; i < growthTabs.length; i++) {
            growthTabs[i].visible = t3;
            growthTabs[i].setHighlighted(growthSubTab == i);
        }
        industry.refresh(sync, t3 && growthSubTab == 2);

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
            aidSizeBtn.setMessage(!aidLargeSize && !wp.smallUnlocked()
                    ? Component.translatable("gui.mnera.aid.size.small_locked", wp.minLevelSmall())
                    : aidLargeSize && !wp.largeUnlocked()
                    ? Component.translatable("gui.mnera.aid.size.large_locked", wp.minLevelLarge())
                    : MneraUiWidgets.aidSize(wp.professionId(), aidLargeSize));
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

        // Tab 3.3: Settings
        renameBox.visible = t3Set;
        if (!t3Set) ForgeUiCompat.setEditBoxFocused(renameBox, false);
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
        layout.paintFrame((x, y, u, v, w, h) -> g.blit(TEXTURE, leftPos + x, topPos + y, u, v, w, h, TEX_SIZE, TEX_SIZE));
        g.fill(leftPos + 9, topPos + 5, leftPos + imageWidth - 9, topPos + 19, 0xFF704928);
        int dx = imageWidth - 332;

        // Banner LCD left emblem: Mayor Crown (212,248,16x16)
        g.blit(TEXTURE, leftPos + 13, topPos + 25, MneraUiWidgets.HUB_MAYOR_CROWN_U, MneraUiWidgets.HUB_BADGE_V, 16, 16, TEX_SIZE, TEX_SIZE);

        if (sync == null) {
            return;
        }

        // Banner LCD: Biome 10x10 emblem (biomeU, 266)
        int biomeU = MneraUiWidgets.hubBiomeU(sync.biomeStyleId);
        g.blit(TEXTURE, leftPos + dx + 196, topPos + 23, biomeU, MneraUiWidgets.HUB_BIOME_V, 10, 10, TEX_SIZE, TEX_SIZE);

        // Banner LCD: Weekly Calendar 12x12 icon (232, 248)
        g.blit(TEXTURE, leftPos + dx + 178, topPos + 33, MneraUiWidgets.HUB_CALENDAR_U, MneraUiWidgets.HUB_BADGE_V, 12, 12, TEX_SIZE, TEX_SIZE);

        // Banner LCD: Right status icon cluster (Season 12x12, CPI arrow 10x10, Chunk-Loader 16x16)
        int seasonU = MneraUiWidgets.hubSeasonU(sync.seasonKey);
        if (seasonU >= 0) {
            g.blit(TEXTURE, leftPos + dx + 274, topPos + 27, seasonU, MneraUiWidgets.HUB_SEASON_V, 12, 12, TEX_SIZE, TEX_SIZE);
        }
        int cpiU = sync.cpi > 1.08
                ? MneraUiWidgets.HUB_CPI_UP_U
                : (sync.cpi < 0.92 ? MneraUiWidgets.HUB_CPI_DOWN_U : MneraUiWidgets.HUB_CPI_STABLE_U);
        g.blit(TEXTURE, leftPos + dx + 289, topPos + 28, cpiU, MneraUiWidgets.HUB_CPI_V, 10, 10, TEX_SIZE, TEX_SIZE);

        if (sync.chunkLoaderActive) {
            g.blit(TEXTURE, leftPos + dx + 303, topPos + 25, MneraUiWidgets.HUB_CHUNK_LOADER_U, MneraUiWidgets.HUB_BADGE_V, 16, 16, TEX_SIZE, TEX_SIZE);
        } else {
            // Subtle dim socket showing chunk loader slot inactive
            g.fill(leftPos + dx + 304, topPos + 26, leftPos + dx + 318, topPos + 40, 0xFF1A2433);
            g.fill(leftPos + dx + 305, topPos + 27, leftPos + dx + 317, topPos + 39, 0xFF0E1621);
        }

        // Viewport tab-specific chrome (drawn beneath buttons & labels!)
        switch (activeTab) {
            case 0 -> {
                if (basket.active()) basket.draw(new ForgeBasketDisplay(g, font, leftPos, topPos),
                        mouseX - leftPos, mouseY - topPos);
                else renderOrdersChrome(g);
            }
            case 1 -> renderWarehouseChrome(g);
            case 2 -> MarketBoard.draw(new ForgeBasketDisplay(g, font, leftPos, topPos), sync.marketBoard,
                    11, 51, layout.bodyWidth(), layout.bottom() - 51, false, mouseX - leftPos, mouseY - topPos);
            case 3 -> renderGrowthChrome(g);
        }
    }

    private void renderOrdersChrome(ForgeUiGraphics g) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int start = orderPage * layout.rows();
        for (int i = 0; i < layout.rows() && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardX = leftPos + 11;
            int cardY = topPos + layout.rowY(i);
            int cardW = layout.bodyWidth();
            int cardH = layout.rowHeight(i);
            int chipY = topPos + layout.rowContentY(i) - 2;
            int chipX = leftPos + layout.actionX() - 244;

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
                int fillW = Math.min(barW, Math.max(2, (int) ((long) barW * o.fulfilledQty() / o.totalQty())));
                g.fill(barX, barY, barX + fillW, barY + 2, accentCol);
            }

            // Order specialty/seasonal tag chip backdrops + 8x8 gem sprites (spacious 46px chips!)
            boolean hasBiome = o.biomeSpecialty();
            boolean hasSeason = o.seasonalBonus();
            if (hasBiome && hasSeason) {
                drawOrderTagChipBg(g, chipX + 144, chipY, 46, true, o.isVillageBuy());
                drawOrderTagChipBg(g, chipX + 193, chipY, 46, false, o.isVillageBuy());
                g.blit(TEXTURE, chipX + 145, chipY + 1, MneraUiWidgets.HUB_TAG_BIOME_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
                g.blit(TEXTURE, chipX + 194, chipY + 1, MneraUiWidgets.HUB_TAG_SEASON_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
            } else if (hasBiome) {
                drawOrderTagChipBg(g, chipX + 185, chipY, 54, true, o.isVillageBuy());
                g.blit(TEXTURE, chipX + 186, chipY + 1, MneraUiWidgets.HUB_TAG_BIOME_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
            } else if (hasSeason) {
                drawOrderTagChipBg(g, chipX + 185, chipY, 54, false, o.isVillageBuy());
                g.blit(TEXTURE, chipX + 186, chipY + 1, MneraUiWidgets.HUB_TAG_SEASON_U, MneraUiWidgets.HUB_TAG_V, 8, 8, TEX_SIZE, TEX_SIZE);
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
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (int i = 0; i < WH_PAGE_SIZE; i++) {
            g.blit(TEXTURE, leftPos + layout.stockX(i), topPos + layout.stockY(i),
                    slotU, MneraUiWidgets.HUB_SLOT_V, 18, 18, TEX_SIZE, TEX_SIZE);
            if (i < sync.warehouseSlots.size()) {
                var sl = sync.warehouseSlots.get(i);
                if (sl.count() > 0 && !sl.itemId().isEmpty()) totals.merge(sl.itemId(), sl.count(), Integer::sum);
            }
        }
        new HubPages(layout, new ForgeBasketDisplay(g, font, leftPos, topPos))
                .warehouse(totals, sync.inboundUsed, sync.outboundUsed);
    }

    private void renderGrowthChrome(ForgeUiGraphics g) {
        var pages = new HubPages(layout, new ForgeBasketDisplay(g, font, leftPos, topPos));
        if (growthSubTab == 0) {
            var goals = new HubPages.Goals(sync.level, sync.population, sync.cumulativeVolume, sync.villageBalance,
                    sync.nextMinPop, sync.nextMinVol, sync.nextMinBal, sync.nextSinkCost);
            String details = Component.translatable(sync.expansionPaused ? "gui.mnera.expansion.pause.on"
                    : "gui.mnera.expansion.pause.off").getString();
            int pct = -1;
            String heading = Component.translatable("gui.mnera.expansion.none").getString();
            if (sync.hasJob) {
                pct = sync.jobTotal > 0 ? (int) (100L * sync.jobPlaced / sync.jobTotal) : 0;
                heading = Component.translatable("gui.mnera.expansion.building",
                        Component.translatable(VillageIds.projectLabel(sync.jobProjectKey)), pct).getString();
            } else if (sync.hasExpansion) {
                heading = Component.translatable("gui.mnera.expansion.project",
                        Component.translatable(VillageIds.projectLabel(sync.expProjectKey))).getString()
                        + "  " + sync.expBudget + " UC";
                details += "   " + Component.translatable(sync.expAutoFulfill
                        ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off").getString();
            }
            pages.growth(goals, heading, pct, details, sync.expMaterials.stream()
                    .map(m -> new HubPages.Material(m.itemId(), m.delivered(), m.required())).toList());
        } else if (growthSubTab == 1) {
            var wp = currentWorkplace();
            pages.aid(wp == null ? "" : wp.professionId(), aidLargeSize,
                    wp == null ? "" : wp.workstationBlockId(), wp == null ? "" : MneraUiWidgets.localizedProfessionName(
                            wp.professionId(), wp.archetypeName(), wp.displayNameFallback()),
                    wp == null ? 0 : aidLargeSize ? wp.costLargeUc() : wp.costSmallUc(),
                    wp != null && (aidLargeSize ? wp.largeUnlocked() : wp.smallUnlocked()),
                    sync.gatherSpeedMult, sync.unemployedCount, sync.employmentBonusActive, sync.qtyBonusPct,
                    sync.lowUnempThresholdPct, sync.aidProjects.size(), sync.maxQueuedAid);
            for (int i = 0; i < Math.min(MAX_AID_ROWS, sync.aidProjects.size()); i++) {
                var aid = sync.aidProjects.get(i);
                String name = MneraUiWidgets.localizedProfessionName(
                        aid.professionId(), aid.archetypeName(), aid.displayNameFallback());
                pages.aidRow(i, name + (aid.large() ? " [L]" : " [S]"), MneraUiWidgets.formatAidStatus(aid),
                        aid.progressPct(), "NO_SITE".equals(aid.statusName()) || "BLOCKED".equals(aid.statusName()),
                        aid.paidIc());
            }
        } else if (growthSubTab == 2) {
            industry.background(g);
        } else {
            String nearby = sync.nearbyTreraStations.isEmpty() ? Component.translatable("gui.mnera.terminal.no_trera").getString()
                    : TreraSoftBridge.formatStationLabel(sync.nearbyTreraStations.get(0))
                            + (sync.nearbyTreraStations.size() > 1 ? " (+" + (sync.nearbyTreraStations.size() - 1) + ")" : "");
            pages.settings(Component.translatable("gui.mnera.hub.wide.name").getString() + "   " + sync.villageName,
                    Component.translatable("gui.mnera.terminal.trera_nearby", nearby).getString(),
                    sync.canManage ? "" : Component.translatable("status.mnera.hub.not_owner").getString());
        }
    }

    @Override
    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        if (sync == null) {
            return;
        }

        int dx = imageWidth - 332;
        MneraUiWidgets.drawPillBadge(
                g, font, 32, 23, 28, 10,
                0xFF3C2B0D, 0xFFE0B038,
                "Lv." + sync.level, 0xFFE87A
        );
        MneraUiWidgets.drawFittedStringScaled(
                g, font, sync.villageName, 63, 25, dx + 130, 0.95F, 0.65F, 0xFFF4D4, true
        );
        String biomeName = Component.translatable("biome.mnera." + sync.biomeStyleId).getString();
        MneraUiWidgets.drawFittedStringScaled(
                g, font, biomeName, dx + 208, 25, 62, 0.90F, 0.62F,
                MneraUiWidgets.biomeTextColor(sync.biomeStyleId), false
        );

        String popFunds = Component.translatable("gui.mnera.hub.population", sync.population).getString()
                + " · " + MneraUiWidgets.compactIc(sync.villageBalance) + " UC";
        MneraUiWidgets.drawFittedStringScaled(
                g, font, popFunds, 32, 35, dx + 144, 0.90F, 0.62F, 0x9EE8D8, false
        );
        String countdown = MneraUiWidgets.formatRefreshCountdown(liveRefreshRemaining());
        MneraUiWidgets.drawFittedStringScaled(
                g, font, countdown, dx + 192, 35, 50, 0.90F, 0.60F, 0xFFE27A, false
        );
        String unempShort = sync.unemploymentPct + "%" + (sync.employmentBonusActive ? "\u2605" : "");
        MneraUiWidgets.drawRightFittedString(
                g, font, unempShort, dx + 270, 35, 26, 0.85F, 0.60F,
                sync.employmentBonusActive ? 0x66FF99 : 0xFFCC66
        );

        new HubPages(layout, new ForgeBasketDisplay(g, font, 0, 0)).accounts(
                MneraUiWidgets.compactIc(sync.activeBankBalance), sync.inboundUsed, sync.outboundUsed,
                sync.cpi, sync.chunkLoaderActive, MneraUiWidgets.compactIc(sync.cumulativeVolume), countdown, activeFeedback);
        switch (activeTab) {
            case 0 -> {
                if (!basket.active()) renderOrdersLabels(g);
            }
            case 1 -> renderWarehouseLabels(g);
            case 3 -> {
                if (growthSubTab == 2) industry.labels(g, font);
            }
        }
    }

    private void renderOrdersLabels(ForgeUiGraphics g) {
        List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
        int maxPage = Math.max(1, (list.size() + layout.rows() - 1) / layout.rows());
        if (picker.picking()) {
            MneraUiWidgets.drawFittedStringScaled(g, font, Component.translatable(
                    picker.hintKey(), picker.hintArgs(showBuyOrders)).getString(),
                    layout.x(98), 54, layout.span(98, 47), 0.78F, 0.48F, 0xFFE27A, false);
            MneraUiWidgets.drawFittedStringScaled(g, font, Component.translatable(
                    "gui.mnera.projects.bank").getString(), 11, 54, layout.span(11, 39), 0.76F, 0.5F, 0xA6C4DB, false);
        }
        String pageStr = (orderPage + 1) + "/" + maxPage;
        MneraUiWidgets.drawCenteredFittedString(g, font, pageStr, layout.x(254), 54, layout.span(254, 29), 0.82F, 0.54F, 0xC8D8E8);

        if (list.isEmpty()) {
            MneraUiWidgets.drawCenteredFittedString(
                    g, font,
                    Component.translatable(sync.depopulatedPaused
                            ? "gui.mnera.hub.paused_depopulated"
                            : "gui.mnera.hub.no_orders").getString(),
                    11, 64 + layout.bodyHeight() / 2, layout.bodyWidth(), 0.95F, 0.68F, 0xFFAA66
            );
            return;
        }
        int start = orderPage * layout.rows();
        for (int i = 0; i < layout.rows() && start + i < list.size(); i++) {
            S2CHubSyncPacket.OrderDto o = list.get(start + i);
            int cardY = layout.rowContentY(i) - 4;
            int dx = layout.actionX() - 244;
            String itemName = MneraIds.localizedItemName(o.itemId(), o.enchantSpec());

            boolean hasBiome = o.biomeSpecialty();
            boolean hasSeason = o.seasonalBonus();
            int nameMaxW = dx + ((hasBiome && hasSeason) ? 105 : ((hasBiome || hasSeason) ? 145 : 200));
            int nameCol = hasSeason ? 0xFFF08A : (hasBiome ? 0xD8FFE6 : 0xEEF4FA);
            MneraUiWidgets.drawFittedStringScaled(g, font, itemName, 35, cardY + 3, nameMaxW, 0.95F, 0.65F, nameCol, false);

            // Render crisp tag label next to 8x8 gem sprite
            if (hasBiome && hasSeason) {
                String bTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.biome_buy" : "gui.mnera.order.tag.biome_sell").getString();
                String sTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.season_buy" : "gui.mnera.order.tag.season_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, bTag, dx + 155, cardY + 3, 34, 0.78F, 0.56F,
                        o.isVillageBuy() ? 0xFFD270 : 0x82F2A8, false);
                MneraUiWidgets.drawFittedStringScaled(g, font, sTag, dx + 204, cardY + 3, 34, 0.78F, 0.56F,
                        o.isVillageBuy() ? 0xFFCC70 : 0x80ECFF, false);
            } else if (hasBiome) {
                String bTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.biome_buy" : "gui.mnera.order.tag.biome_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, bTag, dx + 196, cardY + 3, 42, 0.82F, 0.58F,
                        o.isVillageBuy() ? 0xFFD270 : 0x82F2A8, false);
            } else if (hasSeason) {
                String sTag = Component.translatable(o.isVillageBuy()
                        ? "gui.mnera.order.tag.season_buy" : "gui.mnera.order.tag.season_sell").getString();
                MneraUiWidgets.drawFittedStringScaled(g, font, sTag, dx + 196, cardY + 3, 42, 0.82F, 0.58F,
                        o.isVillageBuy() ? 0xFFCC70 : 0x80ECFF, false);
            }

            // Line 2: Progress & unit price
            String qtyStr = picker.picking()
                    ? Component.translatable("gui.mnera.projects.batch", o.totalQty()).getString()
                    : Component.translatable("gui.mnera.hub.order_progress", o.fulfilledQty(), o.totalQty()).getString();
            MneraUiWidgets.drawFittedStringScaled(g, font, qtyStr, 35, cardY + 12, 100, 0.85F, 0.62F, 0xAAD8F2, false);
            String priceStr = Component.translatable("gui.mnera.hub.unit_price", o.unitPrice()).getString();
            if (dx >= 75 && !picker.picking() && o.remainingQty() > 0 && o.unitPrice() > 0
                    && o.remainingQty() <= Long.MAX_VALUE / o.unitPrice()) {
                priceStr += "   " + Component.translatable("gui.mnera.hub.wide.order_total",
                        MneraUiWidgets.compactIc(o.remainingQty() * o.unitPrice())).getString();
            }
            MneraUiWidgets.drawRightFittedString(g, font, priceStr, dx + 239, cardY + 12, dx + 99, 0.85F, 0.62F, 0x6EF29E);
        }
    }

    private void renderWarehouseLabels(ForgeUiGraphics g) {
        String pg = (warehousePage + 1) + "/" + Math.max(1, sync.totalPages);
        MneraUiWidgets.drawCenteredFittedString(g, font, pg, layout.x(270), 54, layout.span(270, 32), 0.90F, 0.65F, 0xDDEEFF);
    }

    @Override
    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {

        ItemStack hoveredCustom = ItemStack.EMPTY;
        List<Component> hoveredTips = null;
        int relX = mouseX - leftPos;
        int relY = mouseY - topPos;

        if (activeTab == 0 && basket.active() && !basket.tooltip().isEmpty()) {
            hoveredTips = basket.tooltip().stream().<Component>map(Component::literal).toList();
        }

        if (sync != null && activeTab == 0 && !basket.active()) {
            List<S2CHubSyncPacket.OrderDto> list = filteredOrders();
            int start = orderPage * layout.rows();
            for (int i = 0; i < layout.rows() && start + i < list.size(); i++) {
                S2CHubSyncPacket.OrderDto o = list.get(start + i);
                ItemStack icon = MneraIds.createStack(o.itemId(), 1, "", o.enchantSpec());
                int ix = leftPos + 15;
                int iy = topPos + layout.rowContentY(i);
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
                int cardY = layout.rowContentY(i) - 4;
                int chipX = relX - (layout.actionX() - 244);
                if (hoveredTips == null && relY >= cardY + 1 && relY <= cardY + 22) {
                    boolean hasBiome = o.biomeSpecialty();
                    boolean hasSeason = o.seasonalBonus();
                    if (hasBiome && hasSeason) {
                        if (chipX >= 144 && chipX <= 190 && relY <= cardY + 12) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.biome_buy"
                                    : "gui.mnera.order.tooltip.biome_sell").withStyle(ChatFormatting.GREEN));
                        } else if (chipX >= 193 && chipX <= 239 && relY <= cardY + 12) {
                            hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                    ? "gui.mnera.order.tooltip.season_buy"
                                    : "gui.mnera.order.tooltip.season_sell").withStyle(ChatFormatting.AQUA));
                        }
                    } else if (hasBiome && chipX >= 185 && chipX <= 239 && relY <= cardY + 12) {
                        hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                ? "gui.mnera.order.tooltip.biome_buy"
                                : "gui.mnera.order.tooltip.biome_sell").withStyle(ChatFormatting.GREEN));
                    } else if (hasSeason && chipX >= 185 && chipX <= 239 && relY <= cardY + 12) {
                        hoveredTips = List.of(Component.translatable(o.isVillageBuy()
                                ? "gui.mnera.order.tooltip.season_buy"
                                : "gui.mnera.order.tooltip.season_sell").withStyle(ChatFormatting.AQUA));
                    }
                    if (!picker.picking() && o.isVillageBuy() && relX >= imageWidth - 38 && relX < imageWidth - 16
                            && relY >= cardY + 4 && relY < cardY + 19) {
                        hoveredTips = List.of(Component.translatable(o.autoFulfill()
                                ? "gui.mnera.hub.auto_fulfill.on"
                                : "gui.mnera.hub.auto_fulfill.off").withStyle(
                                o.autoFulfill() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
                    }
                }
            }
        } else if (sync != null && activeTab == 1) {
            for (int i = 0; i < sync.warehouseSlots.size() && i < WH_PAGE_SIZE; i++) {
                S2CHubSyncPacket.SlotDto s = sync.warehouseSlots.get(i);
                if (s.count() <= 0 || s.itemId().isEmpty()) {
                    continue;
                }
                int ix = leftPos + layout.stockX(i) + 1;
                int iy = topPos + layout.stockY(i) + 1;
                ItemStack stack = MneraIds.createStack(s.itemId(), s.count(), s.nbtJson(), null);
                if (!stack.isEmpty()) {
                    g.renderItem(stack, ix, iy);
                    g.renderItemDecorations(font, stack, ix, iy);
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        hoveredCustom = stack;
                    }
                }
            }
        } else if (sync != null && activeTab == 3 && growthSubTab == 0 && !sync.hasJob) {
            for (int i = 0; i < sync.expMaterials.size(); i++) {
                var cell = HubPages.material(layout, i, sync.expMaterials.size());
                if (relX >= cell.x() && relX < cell.x() + 16 && relY >= cell.y() && relY < cell.y() + 16) {
                    var material = sync.expMaterials.get(i);
                    hoveredTips = List.of(Component.literal(MneraIds.localizedItemName(material.itemId(), null)),
                            Component.translatable("gui.mnera.hub.order_progress", material.delivered(), material.required()));
                    break;
                }
            }
        } else if (sync != null && activeTab == 3 && growthSubTab == 2) {
            hoveredCustom = industry.overlay(g, mouseX, mouseY);
        } else if (sync != null && activeTab == 3 && growthSubTab == 1) {
            S2CHubSyncPacket.WorkplaceDto wp = currentWorkplace();
            if (wp != null) {
                ItemStack wsIcon = MneraIds.createBlockOrItemIcon(wp.workstationBlockId());
                int ix = leftPos + layout.x(29) + 2;
                int iy = topPos + 68;
                if (!wsIcon.isEmpty()) {
                    if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                        hoveredCustom = wsIcon;
                    }
                }
                if (hoveredCustom.isEmpty() && wp.aidLimitReached()
                        && relX >= layout.x(257) && relX < layout.x(320) && relY >= 68 && relY < 84) {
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
                    int ry = layout.aidY(i);
                    int maxHoverX = layout.x(aid.canCancel() ? 262 : 320);
                    if (relX >= 11 && relX < maxHoverX && relY >= ry && relY < ry + layout.aidHeight(i)) {
                        hoveredTips = MneraUiWidgets.buildAidMaterialsTooltip(aid);
                        break;
                    }
                }
            }
        }

        // Banner LCD hover tooltips
        if (sync != null && hoveredCustom.isEmpty() && hoveredTips == null && relY >= 21 && relY <= 45) {
            relX -= imageWidth - 332;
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
                && relX >= 183 && relX <= imageWidth - 9 && relY >= imageHeight - 28 && relY <= imageHeight - 7) {
            g.renderFormattedTooltip(font, font.split(activeFeedbackComponent, 220), mouseX, mouseY);
        } else {
            renderSlotTooltip(g, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (activeTab == 0 && button == 0 && basket.contains(mouseX - leftPos, mouseY - topPos)) {
            String request = basket.click(mouseX - leftPos, mouseY - topPos, hasShiftDown());
            if (request != null) {
                MneraForgeNetwork.sendToServer(new C2SHubActionPacket(menu.getHubPos(),
                        C2SHubActionPacket.Action.SETTLE_BASKET, 0, 0, true, request));
            }
            refreshWidgetVisibility();
            return true;
        }
        if (sync != null && activeTab == 1) {
            int idx = layout.stockIndex(mouseX - leftPos, mouseY - topPos);
            if (idx >= 0 && idx < sync.warehouseSlots.size()) {
                int absSlot = sync.warehouseSlots.get(idx).absSlot();
                MneraForgeNetwork.sendToServer(new C2SHubActionPacket(menu.getHubPos(),
                        C2SHubActionPacket.Action.WAREHOUSE_SLOT_CLICK, absSlot, 0, button == 1, ""));
                return true;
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
        if (industry.keyPressed(keyCode, scanCode, modifiers)) return true;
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
