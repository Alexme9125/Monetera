package com.monetera.mnera.client;

import com.monetera.mnera.village.VillageIds;
import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.BasketPanel;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.HubLayout;
import com.monetera.mnera.village.HubPages;
import com.monetera.mnera.village.IndustryPanel;
import com.monetera.mnera.village.MarketBoard;
import com.monetera.mnera.village.ProjectPicker;
import com.monetera.mnera.village.SupplyCycleClock;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Bespoke "Gilded Bronze &amp; Deep Ledger" 4-tab GUI screen for the Village Cooperation Hub
 * ({@code gui/cooperation_hub.png}, 332x236 in a 512x512 atlas). Preserves the gilded-bronze
 * architectural theme with spacious non-cramped tabs, cards, warehouse grid, and status display.
 */
public final class CooperationHubScreen extends MneraScreenBase<CooperationHubMenu> {

    private static final String GUI_TEX = MneraTheme.HUB_TEX;
    private static final int TEX_SIZE = MneraTheme.HUB_TEX_SIZE;
    private HubLayout layout = HubLayout.ORIGINAL;
    private static final int WH_PAGE_SIZE = HubLayout.STORAGE_PAGE_SIZE;

    private static final int[] QTY_PRESETS = {1, 16, 64, 9999};

    private int activeTab = 0;       // 0=Orders, 1=Warehouse, 2=Economy, 3=Growth/Settings
    private int orderFilter = 0;     // 0=All, 1=Sell, 2=Buy
    private int orderPage = 0;
    private final ProjectPicker picker = new ProjectPicker();
    private final BasketPanel basket = new BasketPanel(false);
    private final IndustryPanel industry = new IndustryPanel();
    private EditBox reserveInput;
    private final Map<IndustryPanel.Action, StyledButton> industryButtons =
            new java.util.EnumMap<>(IndustryPanel.Action.class);
    private int qtyPresetIdx = 1;    // default 16
    private boolean cashMode = false;

    private String whZone = "INBOUND";
    private int whPage = 0;
    private String whSearch = "";

    private int growthSubTab = 0;    // 0=Expansion, 1=Aid Construction, 2=Settings & Logistics, 3=Industry
    private boolean terminateArmed = false;
    private int aidProfIdx = 0;
    private boolean aidLarge = false;
    private int lastSeenSyncRevision = -1;
    private int ticksSinceSync = 0;

    private EditBox searchInput;
    private EditBox renameInput;
    private StyledButton payModeBtn;
    private StyledButton whZoneBtn;
    private StyledButton expAutoBtn;
    private StyledButton expPauseBtn;
    private StyledButton aidCashBtn;
    private StyledButton aidSizeBtn;
    private StyledButton aidStartBtn;

    // Dynamic hitboxes computed during paint for crisp hover tooltips
    private int bannerBiomeX = 200;
    private int bannerBiomeW = 70;
    private final List<TagTipRect> orderTagTips = new ArrayList<>();

    private record TagTipRect(int x, int y, int w, int h, String tooltipKey) {
        boolean contains(int px, int py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    public CooperationHubScreen(CooperationHubMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, HubLayout.MAX_WIDTH, HubLayout.MAX_HEIGHT);
    }

    @Override
    protected boolean drawDefaultLabels() {
        return false;
    }

    @Override
    protected void init() {
        int first = orderPage * layout.rows();
        layout = HubLayout.fit(width, height);
        orderPage = first / layout.rows();
        menu.layout(layout);
        basket.layout(11, 51, layout.bodyWidth(), layout.bottom() - 51);
        industry.layout(false, 11, 68, layout.bodyWidth(), layout.bodyHeight());
        super.init();
        leftPos = (width - layout.width()) / 2;
        topPos = (height - layout.height()) / 2;
        lastSeenSyncRevision = menu.syncRevision();
        ticksSinceSync = 0;
        rebuildControls();
        requestSync();
    }

    // 1.21.1 supplies this five-argument hit-test hook. Newer screens use a different event API.
    protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        return x < left || x >= left + layout.width() || y < top || y >= top + layout.height();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        int rev = menu.syncRevision();
        if (rev != lastSeenSyncRevision) {
            lastSeenSyncRevision = rev;
            ticksSinceSync = 0;
        } else {
            ticksSinceSync++;
            if (ticksSinceSync % 40 == 0) {
                requestSync();
            }
        }
    }

    private long liveRefreshRemaining(Map<String, Object> snap) {
        int rev = menu.syncRevision();
        if (rev != lastSeenSyncRevision) {
            lastSeenSyncRevision = rev;
            ticksSinceSync = 0;
        }
        long base = JsonLite.getLong(snap, "refreshRemainingTicks", SupplyCycleClock.TICKS_PER_WEEK);
        return Math.max(0L, base - ticksSinceSync);
    }

    private void rebuildControls() {
        industryButtons.clear();
        reserveInput = null;
        industry.reset();
        clearWidgets();
        clearEditBoxes();
        searchInput = null;
        renameInput = null;
        payModeBtn = null;
        whZoneBtn = null;
        expAutoBtn = null;
        expPauseBtn = null;
        aidCashBtn = null;
        aidSizeBtn = null;
        aidStartBtn = null;
        terminateArmed = false;

        // Top rail follows the frame width, keeping a one-pixel separator.
        // Indices 0..3 stay visible & active at all times for live QA button index compatibility.
        String[] tabKeys = {
                "gui.mnera.hub.tab.orders",
                "gui.mnera.hub.tab.warehouse",
                "gui.mnera.hub.tab.economy",
                "gui.mnera.hub.tab.growth"
        };
        int tabRail = layout.width() - 17;
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            addStyledButton(
                    leftPos + 9 + i * tabRail / 4, topPos + 5,
                    (i + 1) * tabRail / 4 - i * tabRail / 4 - 1, 14,
                    Component.translatable(tabKeys[i]),
                    MneraTheme.ButtonStyle.HUB_TAB,
                    b -> {
                        basket.close();
                        activeTab = tabIdx;
                        rebuildControls();
                        requestSync();
                    }
            ).setSelected(activeTab == tabIdx);
        }

        if (activeTab == 0) {
            if (basket.active()) return;
            // Orders spacious toolbar inside viewport top (11..320, y=51)
            addStyledButton(
                    leftPos + layout.x(11), topPos + 51, layout.span(11, 39), 14,
                    orderFilterComponent(),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        picker.reset();
                        orderFilter = picker.picking() ? (orderFilter == 2 ? 1 : 2) : (orderFilter + 1) % 3;
                        orderPage = 0;
                        b.setMessage(orderFilterComponent());
                    }
            );

            if (!picker.picking()) {
                payModeBtn = addStyledButton(
                        leftPos + layout.x(53), topPos + 51, layout.span(53, 39), 14,
                        payModeShortComponent(),
                        cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> {
                            cashMode = !cashMode;
                            b.setMessage(payModeShortComponent());
                            payModeBtn.setStyle(cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY);
                        }
                );

                addStyledButton(
                        leftPos + layout.x(95), topPos + 51, layout.span(95, 49), 14,
                        qtyPresetComponent(),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> {
                            qtyPresetIdx = (qtyPresetIdx + 1) % QTY_PRESETS.length;
                            b.setMessage(qtyPresetComponent());
                        }
                );
            }
            addStyledButton(leftPos + layout.x(147), topPos + 51, layout.span(147, 53), 14, Component.translatable(picker.groupKey()),
                    MneraTheme.ButtonStyle.HUB_ACTION, b -> {
                        picker.switchGroup();
                        orderPage = 0;
                        rebuildControls();
                    });
            addStyledButton(leftPos + layout.x(202), topPos + 51, layout.span(202, 24), 14, Component.translatable(picker.pickerKey()),
                    MneraTheme.ButtonStyle.HUB_ACTION, b -> {
                        picker.togglePicker();
                        if (picker.picking() && orderFilter == 0) orderFilter = 2;
                        orderPage = 0;
                        rebuildControls();
                    });

            addStyledButton(leftPos + layout.x(228), topPos + 51, layout.span(228, 25), 14, Component.translatable("gui.mnera.basket.open"),
                    MneraTheme.ButtonStyle.HUB_PRIMARY, b -> {
                        picker.reset();
                        basket.open();
                        rebuildControls();
                    });
            addStyledButton(
                    leftPos + layout.x(284), topPos + 51, layout.span(284, 16), 14,
                    Component.translatable("gui.mnera.prev"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> orderPage = Math.max(0, orderPage - 1)
            );

            addStyledButton(
                    leftPos + layout.x(303), topPos + 51, layout.span(303, 16), 14,
                    Component.translatable("gui.mnera.next"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        int maxPage = Math.max(0, (filteredOrders().size() - 1) / layout.rows());
                        orderPage = Math.min(maxPage, orderPage + 1);
                    }
            );

        } else if (activeTab == 1) {
            // Warehouse toolbar (11..320, y=51)
            boolean isOut = "OUTBOUND".equals(whZone);
            whZoneBtn = addStyledButton(
                    leftPos + layout.x(11), topPos + 51, layout.span(11, 70), 14,
                    Component.translatable(isOut ? "gui.mnera.hub.zone.outbound" : "gui.mnera.hub.zone.inbound"),
                    isOut ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY,
                    b -> {
                        whZone = "OUTBOUND".equals(whZone) ? "INBOUND" : "OUTBOUND";
                        whPage = 0;
                        boolean out = "OUTBOUND".equals(whZone);
                        b.setMessage(Component.translatable(
                                out ? "gui.mnera.hub.zone.outbound" : "gui.mnera.hub.zone.inbound"
                        ));
                        whZoneBtn.setStyle(out ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY);
                        requestSync();
                    }
            );

            searchInput = addTrackedEditBox(new EditBox(
                    font, leftPos + layout.x(84), topPos + 51, layout.span(84, 118), 14,
                    Component.translatable("gui.mnera.hub.search_placeholder")
            ));
            searchInput.setMaxLength(32);
            searchInput.setValue(whSearch);
            searchInput.setResponder(txt -> {
                whSearch = txt == null ? "" : txt.trim();
                whPage = 0;
                requestSync();
            });
            addRenderableWidget(searchInput);

            addStyledButton(
                    leftPos + layout.x(205), topPos + 51, layout.span(205, 44), 14,
                    Component.translatable("gui.mnera.hub.btn.put"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> sendAction("WAREHOUSE_DEPOSIT_INV", viewArgs())
            );

            addStyledButton(
                    leftPos + layout.x(253), topPos + 51, layout.span(253, 16), 14,
                    Component.translatable("gui.mnera.prev"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        if (whPage > 0) {
                            whPage--;
                            requestSync();
                        }
                    }
            );

            addStyledButton(
                    leftPos + layout.x(303), topPos + 51, layout.span(303, 16), 14,
                    Component.translatable("gui.mnera.next"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        int total = Math.max(1, JsonLite.getInt(menu.snapshot(), "whTotalPages", 1));
                        if (whPage + 1 < total) {
                            whPage++;
                            requestSync();
                        }
                    }
            );

        } else if (activeTab == 3) {
            // Expansion, public works, employment and settings
            addStyledButton(
                    leftPos + layout.x(11), topPos + 51, layout.span(11, 54), 14,
                    Component.translatable("gui.mnera.hub.tab.expansion"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 0;
                        rebuildControls();
                    }
            ).setSelected(growthSubTab == 0);

            addStyledButton(
                    leftPos + layout.x(67), topPos + 51, layout.span(67, 42), 14,
                    Component.translatable("gui.mnera.hub.tab.aid"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 1;
                        rebuildControls();
                        requestSync();
                    }
            ).setSelected(growthSubTab == 1);

            addStyledButton(leftPos + layout.x(111), topPos + 51, layout.span(111, 51), 14,
                    Component.translatable("gui.mnera.industry.tab"), MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 3;
                        rebuildControls();
                        requestSync();
                    }).setSelected(growthSubTab == 3);

            addStyledButton(
                    leftPos + layout.x(164), topPos + 51, layout.span(164, 48), 14,
                    Component.translatable("gui.mnera.hub.tab.settings"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 2;
                        rebuildControls();
                    }
            ).setSelected(growthSubTab == 2);

            if (growthSubTab == 0) {
                addStyledButton(
                        leftPos + layout.x(216), topPos + 51, layout.span(216, 104), 14,
                        Component.translatable("gui.mnera.hub.upgrade_btn"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> sendAction("UPGRADE_VILLAGE", viewArgs())
                );

                addStyledButton(
                        leftPos + layout.x(11), topPos + layout.bottom() - 15, layout.span(11, 114), 15,
                        Component.translatable("gui.mnera.expansion.deliver"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> sendAction("DELIVER_EXPANSION", viewArgs())
                );

                expAutoBtn = addStyledButton(
                        leftPos + layout.x(129), topPos + layout.bottom() - 15, layout.span(129, 90), 15,
                        Component.translatable("gui.mnera.hub.auto_short.off"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("TOGGLE_EXPANSION_AUTO", viewArgs())
                );

                expPauseBtn = addStyledButton(
                        leftPos + layout.x(223), topPos + layout.bottom() - 15, layout.span(223, 97), 15,
                        Component.translatable("gui.mnera.hub.pause_btn"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("TOGGLE_PAUSE_EXPANSION", viewArgs())
                );
            } else if (growthSubTab == 1) {
                aidCashBtn = addStyledButton(
                        leftPos + layout.x(216), topPos + 51, layout.span(216, 104), 14,
                        Component.translatable(cashMode ? "gui.mnera.hub.cash_mode" : "gui.mnera.hub.bank_mode"),
                        cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> {
                            cashMode = !cashMode;
                            b.setMessage(Component.translatable(
                                    cashMode ? "gui.mnera.hub.cash_mode" : "gui.mnera.hub.bank_mode"
                            ));
                            aidCashBtn.setStyle(cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_ACTION);
                        }
                );

                addStyledButton(
                        leftPos + layout.x(11), topPos + 68, layout.span(11, 16), 16,
                        Component.translatable("gui.mnera.prev"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> {
                            int total = availableWorkplaces(menu.snapshot()).size();
                            if (total > 0) {
                                aidProfIdx = (aidProfIdx - 1 + total) % total;
                            }
                        }
                );

                addStyledButton(
                        leftPos + layout.x(149), topPos + 68, layout.span(149, 16), 16,
                        Component.translatable("gui.mnera.next"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> {
                            int total = availableWorkplaces(menu.snapshot()).size();
                            if (total > 0) {
                                aidProfIdx = (aidProfIdx + 1) % total;
                            }
                        }
                );

                aidSizeBtn = addStyledButton(
                        leftPos + layout.x(168), topPos + 68, layout.span(168, 86), 16,
                        Component.translatable(aidLarge ? "gui.mnera.aid.size.large" : "gui.mnera.aid.size.small"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> aidLarge = !aidLarge
                );

                aidStartBtn = addStyledButton(
                        leftPos + layout.x(257), topPos + 68, layout.span(257, 63), 16,
                        Component.translatable("gui.mnera.aid.start_btn"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> {
                            Map<String, Object> spec = selectedWorkplace(menu.snapshot());
                            if (spec != null) {
                                Map<String, Object> args = viewArgs();
                                args.put("professionId", JsonLite.getString(spec, "professionId", ""));
                                args.put("size", aidLarge ? "large" : "small");
                                args.put("cashMode", cashMode);
                                sendAction("START_AID", args);
                            }
                        }
                );
            } else if (growthSubTab == 3) {
                buildIndustryControls();
            } else {
                renameInput = addTrackedEditBox(new EditBox(
                        font, leftPos + layout.x(11), topPos + 71, layout.span(11, 186), 15,
                        Component.translatable("gui.mnera.hub.rename_placeholder")
                ));
                renameInput.setMaxLength(32);
                renameInput.setValue(JsonLite.getString(menu.snapshot(), "villageName", ""));
                addRenderableWidget(renameInput);

                addStyledButton(
                        leftPos + layout.x(201), topPos + 71, layout.span(201, 119), 15,
                        Component.translatable("gui.mnera.save"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> {
                            String val = renameInput.getValue().trim();
                            if (!val.isEmpty()) {
                                Map<String, Object> args = viewArgs();
                                args.put("name", val);
                                sendAction("RENAME_VILLAGE", args);
                            }
                        }
                );

                addStyledButton(
                        leftPos + layout.x(11), topPos + layout.bottom() - 15, layout.span(11, 150), 15,
                        Component.translatable("gui.mnera.hub.relocate"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("RELOCATE_HUB", viewArgs())
                );

                addStyledButton(
                        leftPos + layout.x(169), topPos + layout.bottom() - 15, layout.span(169, 151), 15,
                        Component.translatable("gui.mnera.hub.terminate"),
                        MneraTheme.ButtonStyle.HUB_DANGER,
                        b -> {
                            if (!terminateArmed) {
                                terminateArmed = true;
                                b.setMessage(Component.translatable("gui.mnera.hub.terminate_confirm"));
                            } else {
                                terminateArmed = false;
                                sendAction("TERMINATE_PARTNERSHIP", viewArgs());
                            }
                        }
                );
            }
        }
    }

    @Override
    protected void paintPanel(ScreenCanvas canvas, int mouseX, int mouseY) {
        layout.paintFrame((x, y, u, v, w, h) -> canvas.blit(GUI_TEX, x, y, u, v, w, h, TEX_SIZE, TEX_SIZE));
        canvas.fill(9, 5, layout.width() - 9, 19, 0xFF704928);

        Map<String, Object> snap = menu.snapshot();
        syncDynamicGrowthButtons(snap);
        paintBanner(canvas, snap);

        int pmx = mouseX - leftPos;
        int pmy = mouseY - topPos;
        orderTagTips.clear();
        switch (activeTab) {
            case 0 -> paintOrdersTab(canvas, snap, pmx, pmy);
            case 1 -> paintWarehouseTab(canvas, snap, pmx, pmy);
            case 2 -> MarketBoard.draw(new IndustryDisplay(canvas, true), JsonLite.asObject(snap.get("marketBoard")),
                    11, 51, layout.bodyWidth(), layout.bottom() - 51, false, pmx, pmy);
            case 3 -> paintGrowthSettingsTab(canvas, snap, pmx, pmy);
            default -> {
            }
        }

        paintStatusLcd(canvas, snap);
    }

    /** Returns the screen-space center of the selected row's trade or project button. */
    public int[] projectActionPoint(int row) {
        if (row < 0 || row >= layout.rows()) return null;
        return new int[]{leftPos + layout.actionX() + layout.actionWidth() / 2, topPos + layout.rowContentY(row) + 7};
    }

    /** Returns the current basket control's screen-space center, or null when it is absent. */
    public int[] basketActionPoint(String action, int row) {
        int[] point = basket.actionPoint(action, row);
        return point == null ? null : new int[]{leftPos + point[0], topPos + point[1]};
    }

    private void buildIndustryControls() {
        for (IndustryPanel.Action action : IndustryPanel.Action.values()) {
            IndustryPanel.Bounds b = industry.bounds(action);
            StyledButton button = addStyledButton(leftPos + b.x(), topPos + b.y(), b.w(), b.h(),
                    Component.translatable(industry.buttonKey(action)),
                    action == IndustryPanel.Action.APPLY ? MneraTheme.ButtonStyle.HUB_PRIMARY
                            : MneraTheme.ButtonStyle.HUB_ACTION,
                    ignored -> {
                        String request = industry.click(action);
                        if (request != null) {
                            Map<String, Object> args = viewArgs();
                            args.put("request", request);
                            sendAction("SET_INDUSTRY", args);
                        }
                    });
            industryButtons.put(action, button);
        }
        reserveInput = addTrackedEditBox(IndustryDisplay.reserveInput(industry, font, leftPos, topPos, false));
        addRenderableWidget(reserveInput);
    }

    private void syncDynamicGrowthButtons(Map<String, Object> snap) {
        industry.sync(snap == null ? null : JsonLite.asObject(snap.get("projects")));
        IndustryDisplay.syncReserve(industry, reserveInput);
        industryButtons.forEach((action, button) -> {
            button.visible = industry.visible(action);
            button.active = industry.enabled(action);
            button.setMessage(Component.translatable(industry.buttonKey(action)));
        });
        if (expAutoBtn != null) {
            Map<String, Object> desire = JsonLite.asObject(snap.get("expansionDesire"));
            boolean auto = desire != null && JsonLite.getBoolean(desire, "autoFulfill", false);
            expAutoBtn.setMessage(Component.translatable(
                    auto ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off"
            ));
            expAutoBtn.setSelected(auto);
        }
        if (expPauseBtn != null) {
            boolean paused = JsonLite.getBoolean(snap, "expansionPaused", false);
            expPauseBtn.setMessage(Component.translatable(
                    paused ? "gui.mnera.hub.resume_btn" : "gui.mnera.hub.pause_btn"
            ));
            expPauseBtn.setStyle(paused ? MneraTheme.ButtonStyle.HUB_DANGER : MneraTheme.ButtonStyle.HUB_ACTION);
        }
        if (aidCashBtn != null) {
            aidCashBtn.setMessage(Component.translatable(
                    cashMode ? "gui.mnera.hub.cash_mode" : "gui.mnera.hub.bank_mode"
            ));
            aidCashBtn.setStyle(cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_ACTION);
        }
        if (aidSizeBtn != null || aidStartBtn != null) {
            Map<String, Object> spec = selectedWorkplace(snap);
            boolean civic = spec != null && CivicProject.isCivic(JsonLite.getString(spec, "professionId", ""));
            boolean largeUnlocked = spec != null && JsonLite.getBoolean(spec, "largeUnlocked", false);
            int minLvLarge = spec == null ? 3 : JsonLite.getInt(spec, "minLevelLarge", 3);
            boolean smallUnlocked = spec == null || JsonLite.getBoolean(spec, "smallUnlocked", true);
            if (aidSizeBtn != null) {
                if (!aidLarge && !smallUnlocked) {
                    aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small_locked",
                            JsonLite.getInt(spec, "minLevelSmall", 1)));
                } else if (!aidLarge) {
                    aidSizeBtn.setMessage(Component.translatable(civic ? "gui.mnera.aid.civic_small" : "gui.mnera.aid.size.small"));
                } else if (largeUnlocked) {
                    aidSizeBtn.setMessage(Component.translatable(civic ? "gui.mnera.aid.civic_large" : "gui.mnera.aid.size.large"));
                } else {
                    aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.large_locked", minLvLarge));
                }
            }
            if (aidStartBtn != null) {
                int queueSize = aidProjects(snap).size();
                int maxQueue = Math.max(1, JsonLite.getInt(snap, "maxAidQueue", 3));
                boolean depop = JsonLite.getBoolean(snap, "depopPaused", false);
                boolean unlocked = aidLarge ? largeUnlocked : smallUnlocked;
                boolean limitReached = spec != null && JsonLite.getBoolean(spec, "aidLimitReached", false);
                aidStartBtn.active = spec != null && !depop && queueSize < maxQueue && unlocked && !limitReached;
            }
        }
    }

    private void paintBanner(ScreenCanvas canvas, Map<String, Object> snap) {
        int dx = layout.width() - 332;
        String name = JsonLite.getString(snap, "villageName", "");
        String biomeKey = MneraTheme.normalizeBiomeKey(JsonLite.getString(snap, "biome", "plains"));
        int level = JsonLite.getInt(snap, "level", 1);
        int pop = JsonLite.getInt(snap, "population", 0);
        long funds = JsonLite.getLong(snap, "villageBalance", 0L);
        boolean depop = JsonLite.getBoolean(snap, "depopPaused", false);
        boolean chunkLoaded = JsonLite.getBoolean(snap, "chunkLoaderActive", false);
        String season = JsonLite.getString(snap, "season", "NONE");
        String infl = JsonLite.getString(snap, "inflationState", "STABLE");
        boolean bonusActive = JsonLite.getBoolean(snap, "bonusActive", false);
        long refreshRem = liveRefreshRemaining(snap);

        // Mayor crown emblem (212, 248, 16x16) at (13, 25)
        canvas.blit(GUI_TEX, 13, 25, MneraTheme.HUB_MAYOR_CROWN_U, MneraTheme.HUB_SPRITE_V, 16, 16, TEX_SIZE, TEX_SIZE);

        // Line 1 right: Biome 10x10 emblem + localized biome pill (y=23..33, right edge x=270)
        String biomeName = Component.translatable("biome.mnera." + biomeKey).getString();
        int biomeScaledW = Math.round(canvas.textWidth(biomeName) * 0.80F);
        bannerBiomeW = Math.max(38, Math.min(72, 13 + biomeScaledW + 4));
        bannerBiomeX = dx + 270 - bannerBiomeW;
        canvas.fill(bannerBiomeX, 23, bannerBiomeX + bannerBiomeW, 33, MneraTheme.biomePillBg(biomeKey));
        canvas.outline(bannerBiomeX, 23, bannerBiomeW, 10, MneraTheme.biomeAccentColor(biomeKey) & 0x00FFFFFF | 0xAA000000);
        canvas.blit(GUI_TEX, bannerBiomeX + 1, 23, MneraTheme.hubBiomeU(biomeKey), MneraTheme.HUB_BIOME_V, 10, 10, TEX_SIZE, TEX_SIZE);
        MneraTheme.drawFitString(
                canvas,
                biomeName,
                bannerBiomeX + 12,
                25,
                Math.max(20, bannerBiomeW - 14),
                0.62F,
                0xFFEAF7FF
        );

        // Line 1 left: Village Name + golden Lv.X title (zero collision with biome pill)
        String lvlText = Component.translatable(
                "gui.mnera.hub.level", level, Component.translatable("level.mnera." + level)
        ).getString();
        String titleLine = name.isEmpty() ? lvlText : (name + "  " + lvlText);
        MneraTheme.drawFitString(canvas, titleLine, 32, 24, Math.max(80, bannerBiomeX - 36), 0.68F, MneraTheme.GOLD_TEXT);

        // Line 2: Population + Funds (+ bonus star) on left; Weekly Calendar + countdown pill on right
        if (depop) {
            MneraTheme.drawFitString(
                    canvas,
                    Component.translatable("gui.mnera.hub.paused_depopulated").getString(),
                    32, 35, dx + 236, 0.65F, MneraTheme.DANGER_TEXT
            );
        } else {
            String stats = Component.translatable("gui.mnera.hub.population", pop).getString()
                    + " | " + Component.translatable("gui.mnera.hub.village_funds", MneraTheme.formatCompactNumber(funds)).getString()
                    + (bonusActive ? " ★" : "");
            MneraTheme.drawFitString(
                    canvas, stats, 32, 35, dx + 162, 0.65F,
                    bonusActive ? MneraTheme.MINT_TEXT : MneraTheme.CYAN_TEXT
            );

            // Weekly calendar countdown pill (199..270, y=34..44)
            canvas.fill(dx + 199, 34, dx + 270, 44, 0xFF0C1826);
            canvas.outline(dx + 199, 34, 71, 10, 0xFF28435C);
            canvas.blit(GUI_TEX, dx + 200, 33, MneraTheme.HUB_CALENDAR_U, MneraTheme.HUB_SPRITE_V, 12, 12, TEX_SIZE, TEX_SIZE);
            String countdown = MneraTheme.formatRestockCountdown(refreshRem);
            MneraTheme.drawFitString(canvas, countdown, dx + 214, 36, 54, 0.65F, 0xFFFFDF7A);
        }

        // Right Badge Strip (274..320): Season 12x12 (only when active) + CPI arrow 10x10 + Chunk-Loader 16x16
        int seasonU = MneraTheme.hubSeasonU(season);
        if (seasonU >= 0) {
            canvas.blit(GUI_TEX, dx + 274, 27, seasonU, MneraTheme.HUB_SPRITE_V, 12, 12, TEX_SIZE, TEX_SIZE);
        }

        int cpiU = MneraTheme.hubCpiArrowU(infl);
        canvas.blit(GUI_TEX, dx + 289, 28, cpiU, MneraTheme.HUB_SPRITE_V, 10, 10, TEX_SIZE, TEX_SIZE);

        if (chunkLoaded) {
            canvas.blit(GUI_TEX, dx + 303, 25, MneraTheme.HUB_CHUNK_LOADER_U, MneraTheme.HUB_SPRITE_V, 16, 16, TEX_SIZE, TEX_SIZE);
        } else {
            canvas.fill(dx + 304, 26, dx + 318, 40, 0xFF0E1824);
            canvas.outline(dx + 303, 25, 16, 16, 0xFF263B52);
            canvas.fill(dx + 309, 31, dx + 313, 35, 0xFF2C4257);
        }
    }

    private void paintOrdersTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        if (basket.active()) {
            basket.sync(snap, true);
            basket.draw(new IndustryDisplay(canvas), pmx, pmy);
            return;
        }
        List<Map<String, Object>> orders = filteredOrders();
        int totalPages = Math.max(1, (orders.size() + layout.rows() - 1) / layout.rows());
        if (orderPage >= totalPages) {
            orderPage = totalPages - 1;
        }
        if (picker.picking()) {
            MneraTheme.drawCenteredFitString(canvas, Component.translatable(
                    picker.hintKey(), picker.hintArgs(orderFilter == 2)).getString(),
                    layout.x(53), 51, layout.span(53, 91), 14, 0.66F, MneraTheme.GOLD_TEXT);
        }
        String pageLabel = (orderPage + 1) + "/" + totalPages;
        MneraTheme.drawCenteredFitString(canvas, pageLabel, layout.x(254), 51, layout.span(254, 29), 14, 0.65F, 0xFFB8D0E8);

        if (orders.isEmpty()) {
            MneraTheme.drawCenteredFitString(
                    canvas,
                    Component.translatable("gui.mnera.hub.no_orders").getString(),
                    11, 68, layout.bodyWidth(), layout.bodyHeight(), 0.80F, MneraTheme.MUTED_TEXT
            );
            return;
        }

        int start = orderPage * layout.rows();
        for (int i = 0; i < layout.rows() && start + i < orders.size(); i++) {
            Map<String, Object> o = orders.get(start + i);
            int rowY = layout.rowY(i), cardHeight = layout.rowHeight(i);
            int cy = layout.rowContentY(i);
            boolean villageSells = "VILLAGE_SELLS".equals(JsonLite.getString(o, "side", ""));
            String itemId = JsonLite.getString(o, "itemId", "");
            int totalQty = Math.max(1, JsonLite.getInt(o, "totalQty", 1));
            int fulfilled = Math.max(0, JsonLite.getInt(o, "fulfilledQty", 0));
            long unitPrice = JsonLite.getLong(o, "unitPrice", 1L);
            boolean auto = JsonLite.getBoolean(o, "autoFulfill", false);
            boolean seasonal = JsonLite.getBoolean(o, "seasonalBonus", false);
            boolean biomeSpec = JsonLite.getBoolean(o, "biomeSpecialty", false);
            boolean done = fulfilled >= totalQty;

            // Elevated dark ledger card chrome + 2px left semantic accent stripe
            int bg = done ? 0xFF161E26 : (villageSells ? 0xFF152333 : 0xFF241D14);
            int topHilite = done ? 0xFF1E2934 : (villageSells ? 0xFF20354D : 0xFF382C1D);
            int border = done ? 0xFF2C3A47 : (villageSells ? 0xFF34597D : 0xFF7D5D2D);
            int stripe = done ? MneraTheme.STRIPE_DONE : (villageSells ? MneraTheme.STRIPE_SELL : MneraTheme.STRIPE_BUY);

            canvas.fill(11, rowY, layout.x(320), rowY + cardHeight, bg);
            canvas.fill(13, rowY + 1, layout.x(320) - 1, rowY + 2, topHilite);
            canvas.outline(11, rowY, layout.bodyWidth(), cardHeight, border);
            canvas.fill(11, rowY + 1, 13, rowY + cardHeight - 1, stripe);

            // Item icon (15, cy)
            ItemStack preview = MneraNative.stack(itemId, 1);
            canvas.drawItem(preview, 15, cy);

            // Auto-Fulfill 14x14 sprite rendered & clickable ONLY on Buy orders!
            int contentRight = layout.actionX() - (villageSells || picker.picking() ? 4 : 22);
            if (!picker.picking() && !villageSells) {
                canvas.blit(
                        GUI_TEX, layout.actionX() - 18, cy,
                        auto ? MneraTheme.HUB_AUTO_ON_U : MneraTheme.HUB_AUTO_OFF_U,
                        MneraTheme.HUB_SPRITE_V, 14, 14, TEX_SIZE, TEX_SIZE
                );
            }

            // Line 1: localized item name on left + inline Biome Specialty & Seasonal tag pills beside name
            String biomeLbl = biomeSpec
                    ? Component.translatable(
                            villageSells ? "gui.mnera.order.tag.biome_sell" : "gui.mnera.order.tag.biome_buy"
                    ).getString()
                    : "";
            String seasonLbl = seasonal
                    ? Component.translatable(
                            villageSells ? "gui.mnera.order.tag.season_sell" : "gui.mnera.order.tag.season_buy"
                    ).getString()
                    : "";
            int biomePillW = biomeSpec ? MneraTheme.measureOrderTagPillWidth(canvas, biomeLbl, 0.68F, 58) : 0;
            int seasonPillW = seasonal ? MneraTheme.measureOrderTagPillWidth(canvas, seasonLbl, 0.68F, 58) : 0;
            int totalTagW = (biomeSpec ? biomePillW + 4 : 0)
                    + (seasonal ? seasonPillW + (biomeSpec ? 3 : 4) : 0);

            String itemName = MneraNative.localizedItemName(itemId);
            int nameMaxW = Math.max(60, (contentRight - 35) - totalTagW);
            MneraTheme.drawFitString(
                    canvas, itemName, 35, cy - 2, nameMaxW, 0.68F,
                    done ? 0xFF7B8C9E : MneraTheme.ICE_WHITE
            );
            int renderedNameW = Math.min(nameMaxW, canvas.textWidth(itemName));
            int tagCursorX = 35 + renderedNameW + 4;
            if (biomeSpec && tagCursorX + biomePillW <= contentRight) {
                MneraTheme.drawOrderTagPill(
                        canvas, GUI_TEX, tagCursorX, cy - 2, biomePillW,
                        MneraTheme.HUB_TAG_BIOME_U, MneraTheme.HUB_TAG_V,
                        biomeLbl, 0.68F, 0xFF112C1F, 0xFF3AC478, 0xFFA6FFCA
                );
                orderTagTips.add(new TagTipRect(
                        tagCursorX, cy - 2, biomePillW, 9,
                        villageSells ? "gui.mnera.order.tooltip.biome_sell" : "gui.mnera.order.tooltip.biome_buy"
                ));
                tagCursorX += biomePillW + 3;
            }
            if (seasonal && tagCursorX + seasonPillW <= contentRight) {
                MneraTheme.drawOrderTagPill(
                        canvas, GUI_TEX, tagCursorX, cy - 2, seasonPillW,
                        MneraTheme.HUB_TAG_SEASON_U, MneraTheme.HUB_TAG_V,
                        seasonLbl, 0.68F, 0xFF102A3A, 0xFF39B5DE, 0xFFAEEFFF
                );
                orderTagTips.add(new TagTipRect(
                        tagCursorX, cy - 2, seasonPillW, 9,
                        villageSells ? "gui.mnera.order.tooltip.season_sell" : "gui.mnera.order.tooltip.season_buy"
                ));
            }

            // Line 2: Progress on left + Unit price right-aligned (clear gap above bottom progress bar)
            String progStr = Component.translatable("gui.mnera.hub.order_progress", fulfilled, totalQty).getString();
            if (picker.picking()) progStr = Component.translatable("gui.mnera.projects.batch", totalQty).getString();
            String priceStr = Component.translatable("gui.mnera.hub.unit_price", unitPrice).getString();
            if (contentRight >= 314 && !picker.picking() && !done && unitPrice > 0
                    && totalQty - fulfilled <= Long.MAX_VALUE / unitPrice) {
                priceStr += "   " + Component.translatable("gui.mnera.hub.wide.order_total",
                        MneraTheme.formatCompactNumber((totalQty - fulfilled) * unitPrice)).getString();
            }
            int priceAlloc = Math.max(62, contentRight - 35 - 102);
            int progMaxW = Math.max(50, (contentRight - 35) - priceAlloc - 4);
            MneraTheme.drawFitString(
                    canvas, progStr, 35, cy + 8, progMaxW, 0.68F,
                    done ? MneraTheme.MINT_TEXT : 0xFFACCBE6
            );
            MneraTheme.drawRightFitString(
                    canvas, priceStr, contentRight, cy + 8, priceAlloc, 0.68F,
                    done ? 0xFF998F6A : MneraTheme.GOLD_TEXT
            );

            int barY = rowY + cardHeight - 3;
            canvas.fill(13, barY, layout.x(320) - 2, barY + 2, 0xFF0A111A);
            double ratio = Math.min(1.0, Math.max(0.0, fulfilled / (double) totalQty));
            int barW = (int) Math.round((layout.bodyWidth() - 4) * ratio);
            if (barW > 0) {
                int barCol = done ? 0xFF3CE87A : (villageSells ? MneraTheme.STRIPE_SELL : MneraTheme.STRIPE_BUY);
                canvas.fill(13, barY, 13 + barW, barY + 2, barCol);
            }

            // All order actions use the same origin as their click targets.
            String projectId = JsonLite.getString(o, "id", "");
            boolean paused = !villageSells && JsonLite.getLong(snap, "villageBalance", 0L) < unitPrice;
            boolean enabled = picker.picking() ? picker.enabled(projectId) : !done && !paused;
            boolean hoverBtn = enabled && layout.onAction(i, pmx, pmy);
            String labelKey = picker.picking() ? picker.buttonKey(projectId)
                    : done ? "gui.mnera.confirm" : paused ? "gui.mnera.projects.paused"
                    : villageSells ? "gui.mnera.hub.buy" : "gui.mnera.hub.deliver";
            String btnLbl = Component.translatable(labelKey).getString();
            MneraTheme.drawBevelButtonBox(
                    canvas, layout.actionX(), cy, layout.actionWidth(), 15,
                    villageSells ? MneraTheme.ButtonStyle.HUB_PRIMARY : MneraTheme.ButtonStyle.HUB_BUY,
                    enabled, hoverBtn, btnLbl
            );
        }
    }

    private void paintWarehouseTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        int page = JsonLite.getInt(snap, "whPage", whPage);
        int totalPages = Math.max(1, JsonLite.getInt(snap, "whTotalPages", 1));
        MneraTheme.drawCenteredFitString(canvas, (page + 1) + "/" + totalPages, layout.x(270), 51, layout.span(270, 32), 14, 0.72F, 0xFFCAE6FF);

        boolean outbound = "OUTBOUND".equals(JsonLite.getString(snap, "whZone", whZone));
        int slotU = outbound ? MneraTheme.HUB_SLOT_OUTBOUND_U : MneraTheme.HUB_SLOT_INBOUND_U;

        Map<String, Integer> totals = new LinkedHashMap<>();
        List<Object> slots = JsonLite.asArray(snap.get("whSlots"));
        for (int idx = 0; idx < WH_PAGE_SIZE; idx++) {
            int sx = layout.stockX(idx), sy = layout.stockY(idx);
            canvas.blit(GUI_TEX, sx, sy, slotU, MneraTheme.HUB_SPRITE_V, 18, 18, TEX_SIZE, TEX_SIZE);

            if (slots != null && idx < slots.size()) {
                Map<String, Object> sm = JsonLite.asObject(slots.get(idx));
                if (sm != null) {
                    String itemId = JsonLite.getString(sm, "itemId", "");
                    int count = JsonLite.getInt(sm, "count", 0);
                    if (!itemId.isEmpty() && count > 0) {
                        totals.merge(itemId, count, Integer::sum);
                        ItemStack stack = MneraNative.stack(itemId, Math.min(64, count));
                        canvas.drawItem(stack, sx + 1, sy + 1);
                        canvas.drawItemDecorations(stack, sx + 1, sy + 1, count > 1 ? String.valueOf(count) : null);
                    }
                }
            }
            if (pmx >= sx && pmx < sx + 18 && pmy >= sy && pmy < sy + 18) {
                canvas.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0x44FFFFFF);
                canvas.outline(sx, sy, 18, 18, outbound ? 0xFFFFCA66 : 0xFF6BC7FF);
            }
        }
        new HubPages(layout, new IndustryDisplay(canvas)).warehouse(totals,
                JsonLite.getInt(snap, "inboundUsed", 0), JsonLite.getInt(snap, "outboundUsed", 0));
    }

    private static List<HubPages.Material> expansionMaterials(Map<String, Object> desire) {
        if (desire == null) return List.of();
        Map<String, Object> req = JsonLite.asObject(desire.get("required"));
        Map<String, Object> del = JsonLite.asObject(desire.get("delivered"));
        if (req == null) return List.of();
        return req.keySet().stream().map(key -> new HubPages.Material(key,
                del == null ? 0 : JsonLite.getInt(del, key, 0), JsonLite.getInt(req, key, 0))).toList();
    }

    private void paintGrowthSettingsTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        var pages = new HubPages(layout, new IndustryDisplay(canvas));
        if (growthSubTab == 0) {
            var goals = new HubPages.Goals(JsonLite.getInt(snap, "level", 1), JsonLite.getInt(snap, "population", 0),
                    JsonLite.getLong(snap, "tradeVolume", 0), JsonLite.getLong(snap, "villageBalance", 0),
                    JsonLite.getInt(snap, "nextMinPop", 0), JsonLite.getLong(snap, "nextMinVol", 0),
                    JsonLite.getLong(snap, "nextMinBal", 0), JsonLite.getLong(snap, "nextUpgradeCost", 0));
            boolean paused = JsonLite.getBoolean(snap, "expansionPaused", false);
            String details = Component.translatable(paused ? "gui.mnera.expansion.pause.on"
                    : "gui.mnera.expansion.pause.off").getString();
            Map<String, Object> build = JsonLite.asObject(snap.get("activeBuild"));
            Map<String, Object> desire = JsonLite.asObject(snap.get("expansionDesire"));
            int pct = -1;
            String heading = Component.translatable("gui.mnera.expansion.none").getString();
            if (build != null || desire != null) {
                String key = JsonLite.getString(build != null ? build : desire,
                        "projectType", "SMALL_COTTAGE").toLowerCase(Locale.ROOT);
                Component name = Component.translatable(VillageIds.projectLabel(key));
                if (build != null) {
                    pct = Math.max(0, Math.min(100, JsonLite.getInt(build, "progressPct", 0)));
                    heading = Component.translatable("gui.mnera.expansion.building", name, pct).getString();
                } else {
                    heading = Component.translatable("gui.mnera.expansion.project", name).getString()
                            + "  " + JsonLite.getLong(desire, "budget", 0) + " UC";
                    details += "   " + Component.translatable(JsonLite.getBoolean(desire, "autoFulfill", false)
                            ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off").getString();
                }
            }
            pages.growth(goals, heading, pct, details, expansionMaterials(desire));
        } else if (growthSubTab == 1) {
            paintAidSubTab(canvas, pages, snap, pmx, pmy);
        } else if (growthSubTab == 3) {
            industry.draw(false, new IndustryDisplay(canvas));
        } else {
            List<Object> stations = JsonLite.asArray(snap.get("treraStations"));
            String nearby = stations == null || stations.isEmpty()
                    ? Component.translatable("gui.mnera.terminal.no_trera").getString()
                    : TreraSoftBridge.formatStationLabel(stations.get(0).toString())
                            + (stations.size() > 1 ? " (+" + (stations.size() - 1) + ")" : "");
            pages.settings(Component.translatable("gui.mnera.expansion.radius", JsonLite.getInt(snap, "minRadius", 16),
                            JsonLite.getInt(snap, "maxRadius", 64)).getString(),
                    Component.translatable("gui.mnera.terminal.trera_nearby", nearby).getString(),
                    JsonLite.getBoolean(snap, "canManage", false) ? ""
                            : Component.translatable("status.mnera.hub.not_owner").getString());
        }
    }

    private static String aidName(Map<String, Object> spec) {
        return localizedProfessionName(JsonLite.getString(spec, "archetype", "GENERIC"),
                JsonLite.getString(spec, "professionId", ""), JsonLite.getString(spec, "displayNameFallback", ""));
    }

    private void paintAidSubTab(ScreenCanvas canvas, HubPages pages, Map<String, Object> snap, int pmx, int pmy) {
        Map<String, Object> spec = selectedWorkplace(snap);
        List<Map<String, Object>> queue = aidProjects(snap);
        pages.aid(spec == null ? "" : JsonLite.getString(spec, "professionId", ""), aidLarge,
                spec == null ? "" : JsonLite.getString(spec, "workstationBlockId", ""),
                spec == null ? "" : aidName(spec),
                spec == null ? 0 : JsonLite.getLong(spec, aidLarge ? "costLargeUc" : "costSmallUc", 0),
                spec != null && JsonLite.getBoolean(spec, aidLarge ? "largeUnlocked" : "smallUnlocked", !aidLarge),
                JsonLite.getDouble(snap, "gatherSpeedMult", 1), JsonLite.getInt(snap, "unemployedCount", 0),
                JsonLite.getBoolean(snap, "bonusActive", false), JsonLite.getInt(snap, "qtyBonusPct", 0),
                JsonLite.getInt(snap, "lowUnempThresholdPct", 25), queue.size(), JsonLite.getInt(snap, "maxAidQueue", 3));
        for (int i = 0; i < Math.min(3, queue.size()); i++) {
            Map<String, Object> proj = queue.get(i);
            String status = JsonLite.getString(proj, "status", "COLLECTING");
            int pct = Math.max(0, Math.min(100, JsonLite.getInt(proj, "progressPct", 0)));
            String size = "LARGE".equalsIgnoreCase(JsonLite.getString(proj, "size", "SMALL")) ? "L" : "S";
            pages.aidRow(i, aidName(proj) + " [" + size + "]", aidStatusText(status, pct), pct,
                    "NO_SITE".equals(status) || "BLOCKED".equals(status), JsonLite.getLong(proj, "paidIc", 0));
            if (JsonLite.getBoolean(proj, "canCancel", false)) {
                boolean hover = layout.onCancel(i, pmx, pmy);
                MneraTheme.drawBevelButtonBox(canvas, layout.x(262), layout.cancelY(i), layout.span(262, 56),
                        layout.cancelHeight(), MneraTheme.ButtonStyle.HUB_DANGER, true, hover,
                        Component.translatable("gui.mnera.aid.cancel_btn").getString());
            }
        }
    }

    private void paintStatusLcd(ScreenCanvas canvas, Map<String, Object> snap) {
        new HubPages(layout, new IndustryDisplay(canvas)).accounts(
                MneraTheme.formatCompactNumber(JsonLite.getLong(snap, "playerBankBalance", 0)),
                JsonLite.getInt(snap, "inboundUsed", 0), JsonLite.getInt(snap, "outboundUsed", 0),
                JsonLite.getDouble(snap, "cpi", 1), JsonLite.getBoolean(snap, "chunkLoaderActive", false),
                MneraTheme.formatCompactNumber(JsonLite.getLong(snap, "tradeVolume", 0)),
                MneraTheme.formatRestockCountdown(liveRefreshRemaining(snap)), "");
    }

    @Override
    protected boolean handlePanelClick(double pmx, double pmy, int button, boolean shift) {
        if (button != 0) {
            return false;
        }
        if (activeTab == 0 && basket.active()) {
            if (!basket.contains(pmx, pmy)) return false;
            basket.sync(menu.snapshot(), true);
            String request = basket.click(pmx, pmy, shift);
            if (request != null) {
                Map<String, Object> args = viewArgs();
                args.put("request", request);
                sendAction("SETTLE_BASKET", args);
            }
            if (!basket.active()) rebuildControls();
            return true;
        }
        if (activeTab == 0) {
            List<Map<String, Object>> orders = filteredOrders();
            int start = orderPage * layout.rows();
            for (int i = 0; i < layout.rows() && start + i < orders.size(); i++) {
                Map<String, Object> o = orders.get(start + i);
                String orderId = JsonLite.getString(o, "id", "");
                boolean villageSells = "VILLAGE_SELLS".equals(JsonLite.getString(o, "side", ""));
                int totalQty = Math.max(1, JsonLite.getInt(o, "totalQty", 1));
                int fulfilled = Math.max(0, JsonLite.getInt(o, "fulfilledQty", 0));
                boolean done = fulfilled >= totalQty;

                if (picker.picking()) {
                    if (layout.onAction(i, pmx, pmy)) {
                        String request = picker.click(orderId);
                        if (request != null) {
                            Map<String, Object> args = viewArgs();
                            args.put("request", request);
                            sendAction("SELECT_PROJECT", args);
                        }
                        return true;
                    }
                    continue;
                }
                // Auto-Fulfill toggle ONLY active on Village Buy Orders!
                if (!picker.picking() && !villageSells && layout.onAuto(i, pmx, pmy)) {
                    Map<String, Object> args = viewArgs();
                    args.put("orderId", orderId);
                    sendAction("TOGGLE_ORDER_AUTO", args);
                    return true;
                }
                if (!done && layout.onAction(i, pmx, pmy)) {
                    if (!villageSells && JsonLite.getLong(menu.snapshot(), "villageBalance", 0L)
                            < JsonLite.getLong(o, "unitPrice", 1L)) return true;
                    int chosenQty = shift ? 64 : QTY_PRESETS[qtyPresetIdx];
                    Map<String, Object> args = viewArgs();
                    args.put("orderId", orderId);
                    args.put("qty", chosenQty);
                    args.put("cashMode", cashMode);
                    sendAction(villageSells ? "BUY_ORDER" : "SELL_ORDER", args);
                    return true;
                }
            }
        } else if (activeTab == 1) {
            List<Object> slots = JsonLite.asArray(menu.snapshot().get("whSlots"));
            int idx = layout.stockIndex(pmx, pmy);
            if (idx >= 0) {
                int absSlot = -1;
                if (slots != null && idx < slots.size()) {
                    Map<String, Object> sm = JsonLite.asObject(slots.get(idx));
                    if (sm != null) {
                        absSlot = JsonLite.getInt(sm, "slot", -1);
                    }
                }
                if (absSlot >= 0) {
                    Map<String, Object> args = viewArgs();
                    args.put("slot", absSlot);
                    args.put("shift", shift);
                    sendAction("WAREHOUSE_CLICK", args);
                    return true;
                }
            }
        } else if (activeTab == 3 && growthSubTab == 1) {
            List<Map<String, Object>> queue = aidProjects(menu.snapshot());
            int shown = Math.min(3, queue.size());
            for (int i = 0; i < shown; i++) {
                Map<String, Object> proj = queue.get(i);
                if (JsonLite.getBoolean(proj, "canCancel", false)
                        && layout.onCancel(i, pmx, pmy)) {
                    String projId = JsonLite.getString(proj, "projectId", "");
                    if (!projId.isEmpty()) {
                        Map<String, Object> args = viewArgs();
                        args.put("projectId", projId);
                        sendAction("CANCEL_AID", args);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    protected void paintOverlayTooltips(ScreenCanvas canvas, int mouseX, int mouseY) {
        int pmx = mouseX - leftPos;
        int pmy = mouseY - topPos;
        Map<String, Object> snap = menu.snapshot();

        if (activeTab == 0 && basket.active() && !basket.tooltip().isEmpty()) {
            canvas.drawTooltip(basket.tooltip().stream().<Component>map(Component::literal).toList(), mouseX, mouseY);
            return;
        }

        // 1. Order tag pills, item icons & Auto-Fulfill badges on Orders tab
        if (activeTab == 0 && !basket.active()) {
            for (TagTipRect rect : orderTagTips) {
                if (rect.contains(pmx, pmy)) {
                    canvas.drawTooltip(List.of(Component.translatable(rect.tooltipKey())), mouseX, mouseY);
                    return;
                }
            }
            List<Map<String, Object>> orders = filteredOrders();
            int start = orderPage * layout.rows();
            for (int i = 0; i < layout.rows() && start + i < orders.size(); i++) {
                int cy = layout.rowContentY(i);
                Map<String, Object> o = orders.get(start + i);
                boolean villageSells = "VILLAGE_SELLS".equals(JsonLite.getString(o, "side", ""));
                if (!picker.picking() && !villageSells && layout.onAuto(i, pmx, pmy)) {
                    boolean auto = JsonLite.getBoolean(o, "autoFulfill", false);
                    canvas.drawTooltip(List.of(Component.translatable(
                            auto ? "gui.mnera.hub.auto_fulfill.on" : "gui.mnera.hub.auto_fulfill.off"
                    )), mouseX, mouseY);
                    return;
                }
                if (pmx >= 15 && pmx < 31 && pmy >= cy && pmy < cy + 16) {
                    String itemId = JsonLite.getString(o, "itemId", "");
                    String ench = JsonLite.getString(o, "enchantSpec", "");
                    String optTag = JsonLite.getString(o, "optionalTag", "");
                    ItemStack st = MneraNative.stack(itemId, 1);
                    List<Component> tip = new ArrayList<>(3);
                    tip.add(st.isEmpty() ? Component.literal(itemId) : st.getHoverName());
                    if (!ench.isBlank()) {
                        tip.add(Component.literal(ench).withStyle(ChatFormatting.AQUA));
                    }
                    if (!villageSells && !optTag.isBlank()) {
                        tip.add(Component.translatable("gui.mnera.order.tooltip.accepts_tag", optTag)
                                .withStyle(ChatFormatting.GOLD));
                    }
                    canvas.drawTooltip(tip, mouseX, mouseY);
                    return;
                }
            }
        }

        // 2. Warehouse slot hover tooltips
        if (activeTab == 1) {
            List<Object> slots = JsonLite.asArray(snap.get("whSlots"));
            int idx = layout.stockIndex(pmx, pmy);
            if (idx >= 0) {
                if (slots != null && idx < slots.size()) {
                    Map<String, Object> sm = JsonLite.asObject(slots.get(idx));
                    if (sm != null) {
                        String itemId = JsonLite.getString(sm, "itemId", "");
                        int count = JsonLite.getInt(sm, "count", 0);
                        String metaHint = JsonLite.getString(sm, "metaHint", "");
                        if (!itemId.isEmpty() && count > 0) {
                            ItemStack st = MneraNative.stack(itemId, 1);
                            Component nameComp = st.isEmpty() ? Component.literal(itemId) : st.getHoverName();
                            List<Component> tip = new ArrayList<>(3);
                            tip.add(nameComp);
                            if (!metaHint.isBlank()) {
                                tip.add(Component.literal(metaHint).withStyle(ChatFormatting.AQUA));
                            }
                            tip.add(Component.translatable("gui.mnera.hub.slot_tooltip", count));
                            canvas.drawTooltip(tip, mouseX, mouseY);
                        }
                    }
                }
                return;
            }
        }

        // 3. Expansion materials use the very same cells as the growth card.
        if (activeTab == 3 && growthSubTab == 0 && JsonLite.asObject(snap.get("activeBuild")) == null) {
            var materials = expansionMaterials(JsonLite.asObject(snap.get("expansionDesire")));
            for (int i = 0; i < materials.size(); i++) {
                var cell = HubPages.material(layout, i, materials.size());
                if (pmx >= cell.x() && pmx < cell.x() + 16 && pmy >= cell.y() && pmy < cell.y() + 16) {
                    var material = materials.get(i);
                    ItemStack st = MneraNative.stack(material.item(), 1);
                    Component name = st.isEmpty() ? Component.literal(material.item()) : st.getHoverName();
                    canvas.drawTooltip(List.of(name, Component.translatable("gui.mnera.hub.order_progress",
                            material.delivered(), material.needed())), mouseX, mouseY);
                    return;
                }
            }
        }

        // 4. Aid construction queue & cap hover tooltips
        if (activeTab == 3 && growthSubTab == 1) {
            Map<String, Object> spec = selectedWorkplace(snap);
            if (spec != null && JsonLite.getBoolean(spec, "aidLimitReached", false)
                    && pmx >= layout.x(257) && pmx < layout.x(320) && pmy >= 68 && pmy < 84) {
                int aidMax = JsonLite.getInt(spec, "aidMax", WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION);
                canvas.drawTooltip(
                        List.of(Component.translatable("status.mnera.aid.profession_limit", aidMax)
                                .withStyle(ChatFormatting.RED)),
                        mouseX, mouseY
                );
                return;
            }
            List<Map<String, Object>> queue = aidProjects(snap);
            int shown = Math.min(3, queue.size());
            for (int i = 0; i < shown; i++) {
                int ry = layout.aidY(i);
                if (pmx >= 11 && pmx < layout.x(262) && pmy >= ry && pmy < ry + layout.aidHeight(i)) {
                    List<Component> tip = buildAidMaterialsTooltip(queue.get(i));
                    if (!tip.isEmpty()) {
                        canvas.drawTooltip(tip, mouseX, mouseY);
                    }
                    return;
                }
            }
        }

        // 5. Banner Biome Pill tooltip
        if (pmx >= bannerBiomeX && pmx < bannerBiomeX + bannerBiomeW && pmy >= 22 && pmy < 34) {
            String biomeKey = MneraTheme.normalizeBiomeKey(JsonLite.getString(snap, "biome", "plains"));
            canvas.drawTooltip(List.of(
                    Component.translatable("gui.mnera.hub.biome_tooltip", Component.translatable("biome.mnera." + biomeKey))
                            .withStyle(ChatFormatting.GOLD),
                    Component.translatable("gui.mnera.economy.biome_specialty").withStyle(ChatFormatting.GREEN)
            ), mouseX, mouseY);
            return;
        }

        // 6. Banner Weekly Calendar countdown tooltip
        int rightX = pmx - (layout.width() - 332);
        if (!JsonLite.getBoolean(snap, "depopPaused", false)
                && rightX >= 199 && rightX < 270 && pmy >= 33 && pmy < 45) {
            long refreshRem = liveRefreshRemaining(snap);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable(
                    "gui.mnera.hub.refresh_tooltip", MneraTheme.formatRestockCountdown(refreshRem)
            ).withStyle(ChatFormatting.GOLD));
            if (JsonLite.getBoolean(snap, "bonusActive", false)) {
                lines.add(Component.translatable(
                        "gui.mnera.aid.bonus_active",
                        JsonLite.getInt(snap, "qtyBonusPct", 0)
                ).withStyle(ChatFormatting.GREEN));
            }
            canvas.drawTooltip(lines, mouseX, mouseY);
            return;
        }

        // 7. Banner Population / Unemployment & Bonus tooltip
        if (!JsonLite.getBoolean(snap, "depopPaused", false)
                && pmx >= 32 && rightX < 196 && pmy >= 33 && pmy < 45) {
            int unempPct = JsonLite.getInt(snap, "unemploymentPct", 0);
            int unempCount = JsonLite.getInt(snap, "unemployedCount", 0);
            int workforce = JsonLite.getInt(snap, "workforceCount", 0);
            boolean bonusActive = JsonLite.getBoolean(snap, "bonusActive", false);
            int qtyPct = JsonLite.getInt(snap, "qtyBonusPct", 0);
            int thresholdPct = JsonLite.getInt(snap, "lowUnempThresholdPct", 25);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.mnera.hub.unemployment", unempPct, unempCount, workforce));
            if (bonusActive) {
                lines.add(Component.translatable("gui.mnera.aid.bonus_active", qtyPct)
                        .withStyle(ChatFormatting.GREEN));
            } else {
                lines.add(Component.translatable("gui.mnera.aid.bonus_inactive", thresholdPct)
                        .withStyle(ChatFormatting.GRAY));
            }
            canvas.drawTooltip(lines, mouseX, mouseY);
            return;
        }

        // 8. Banner Season badge tooltip (only when a season mod is active)
        String bannerSeason = JsonLite.getString(snap, "season", "NONE");
        if (MneraTheme.hubSeasonU(bannerSeason) >= 0 && rightX >= 274 && rightX < 286 && pmy >= 27 && pmy < 39) {
            canvas.drawTooltip(List.of(Component.translatable(
                    "gui.mnera.hub.season_tooltip",
                    Component.translatable("season.mnera." + bannerSeason.toLowerCase(Locale.ROOT))
            ).withStyle(ChatFormatting.AQUA)), mouseX, mouseY);
            return;
        }

        // 9. Banner CPI trend arrow tooltip
        if (rightX >= 289 && rightX < 299 && pmy >= 28 && pmy < 38) {
            double cpi = JsonLite.getDouble(snap, "cpi", 1.0);
            String infl = JsonLite.getString(snap, "inflationState", "STABLE").toLowerCase(Locale.ROOT);
            canvas.drawTooltip(List.of(
                    Component.translatable("gui.mnera.economy.cpi", String.format(Locale.ROOT, "%.2f", cpi))
                            .withStyle(ChatFormatting.GOLD),
                    Component.translatable("gui.mnera.economy." + infl)
            ), mouseX, mouseY);
            return;
        }

        // 10. Banner Chunk-Loader badge tooltip
        if (rightX >= 303 && rightX < 319 && pmy >= 25 && pmy < 41) {
            boolean cl = JsonLite.getBoolean(snap, "chunkLoaderActive", false);
            canvas.drawTooltip(List.of(Component.translatable(
                    cl ? "gui.mnera.hub.chunk_loader.active" : "gui.mnera.hub.chunk_loader.inactive"
            )), mouseX, mouseY);
        }
    }

    private List<Map<String, Object>> filteredOrders() {
        picker.sync(JsonLite.asObject(menu.snapshot().get("projects")));
        if (picker.picking()) return picker.rows(orderFilter == 2);
        List<Object> raw = JsonLite.asArray(menu.snapshot().get("orders"));
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (Object obj : raw) {
            Map<String, Object> om = JsonLite.asObject(obj);
            if (om == null) {
                continue;
            }
            if (!picker.visible(JsonLite.getString(om, "id", ""))) continue;
            String side = JsonLite.getString(om, "side", "");
            if (orderFilter == 1 && !"VILLAGE_SELLS".equals(side)) {
                continue;
            }
            if (orderFilter == 2 && !"VILLAGE_BUYS".equals(side)) {
                continue;
            }
            out.add(om);
        }
        return out;
    }

    private Component orderFilterComponent() {
        return switch (orderFilter) {
            case 1 -> Component.translatable("gui.mnera.hub.filter.sell");
            case 2 -> Component.translatable("gui.mnera.hub.filter.buy");
            default -> Component.translatable("gui.mnera.hub.filter.all");
        };
    }

    private Component payModeShortComponent() {
        return Component.translatable(cashMode ? "gui.mnera.hub.cash_short" : "gui.mnera.hub.bank_short");
    }

    private Component qtyPresetComponent() {
        int val = QTY_PRESETS[qtyPresetIdx];
        if (val >= 9999) {
            return Component.translatable("gui.mnera.hub.qty_preset", Component.translatable("gui.mnera.hub.qty_all"));
        }
        return Component.translatable("gui.mnera.hub.qty_preset", val);
    }

    static List<Map<String, Object>> availableWorkplaces(Map<String, Object> snap) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (snap == null) {
            return out;
        }
        List<Object> raw = JsonLite.asArray(snap.get("workplaces"));
        if (raw != null) {
            for (Object obj : raw) {
                Map<String, Object> m = JsonLite.asObject(obj);
                if (m != null) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    static List<Map<String, Object>> aidProjects(Map<String, Object> snap) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (snap == null) {
            return out;
        }
        List<Object> raw = JsonLite.asArray(snap.get("aidProjects"));
        if (raw != null) {
            for (Object obj : raw) {
                Map<String, Object> m = JsonLite.asObject(obj);
                if (m != null) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    private Map<String, Object> selectedWorkplace(Map<String, Object> snap) {
        List<Map<String, Object>> list = availableWorkplaces(snap);
        if (list.isEmpty()) {
            return null;
        }
        if (aidProfIdx < 0 || aidProfIdx >= list.size()) {
            aidProfIdx = 0;
        }
        return list.get(aidProfIdx);
    }

    static String localizedProfessionName(String archetypeName, String professionId, String fallback) {
        if (CivicProject.isCivic(professionId)) {
            return Component.translatable(CivicProject.langKey(professionId)).getString();
        }
        if (archetypeName != null && !archetypeName.isBlank() && !"GENERIC".equalsIgnoreCase(archetypeName)) {
            return Component.translatable("profession.mnera." + archetypeName.toLowerCase(Locale.ROOT)).getString();
        }
        if (professionId != null && !professionId.isBlank()) {
            int colon = professionId.indexOf(':');
            if (colon > 0) {
                String ns = professionId.substring(0, colon);
                String path = professionId.substring(colon + 1);
                Language lang = Language.getInstance();
                String mcKey = "entity.minecraft.villager." + ns + "." + path;
                if (lang.has(mcKey)) {
                    return Component.translatable(mcKey).getString();
                }
                String altKey = "entity.minecraft.villager." + path;
                if (lang.has(altKey)) {
                    return Component.translatable(altKey).getString();
                }
            }
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return Component.translatable("profession.mnera.generic").getString();
    }

    static String aidStatusText(String status, int pct) {
        if ("BLOCKED".equals(status)) return Component.translatable("gui.mnera.aid.status.blocked").getString();
        if ("BUILDING".equals(status)) {
            return Component.translatable("gui.mnera.aid.status.building", pct).getString();
        }
        if ("WAITING_SITE".equals(status)) {
            return Component.translatable("gui.mnera.aid.status.waiting_site").getString();
        }
        if ("NO_SITE".equals(status)) {
            return Component.translatable("gui.mnera.aid.status.no_site").getString();
        }
        return Component.translatable("gui.mnera.aid.status.collecting", pct).getString();
    }

    static List<Component> buildAidMaterialsTooltip(Map<String, Object> proj) {
        if (proj == null) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.mnera.aid.materials_tooltip").withStyle(ChatFormatting.GOLD));
        Map<String, Object> req = JsonLite.asObject(proj.get("requiredMaterials"));
        Map<String, Object> gathered = JsonLite.asObject(proj.get("gatheredMaterials"));
        if (req != null) {
            for (Map.Entry<String, Object> e : req.entrySet()) {
                int need = JsonLite.getInt(req, e.getKey(), 0);
                int have = gathered == null ? 0 : JsonLite.getInt(gathered, e.getKey(), 0);
                ItemStack st = MneraNative.stack(e.getKey(), 1);
                Component itemComp = st.isEmpty() ? Component.literal(e.getKey()) : st.getHoverName();
                lines.add(Component.literal("• ")
                        .append(itemComp)
                        .append(": " + have + " / " + need)
                        .withStyle(have >= need ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            }
        }
        return lines;
    }

    private Map<String, Object> viewArgs() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("zone", whZone);
        args.put("page", whPage);
        args.put("search", whSearch);
        return args;
    }

    private void requestSync() {
        sendAction("REQUEST_SYNC", viewArgs());
    }

    private void sendAction(String action, Map<String, Object> args) {
        String json = args.isEmpty() ? "{}" : JsonLite.toJson(new LinkedHashMap<>(args));
        MneraNative.sendToServer(new MneraActionPayload("HUB", menu.blockPos(), action, json));
    }
}
