package com.monetera.mnera.client;

import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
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
    private static final int ORDERS_PER_PAGE = 3;
    private static final int WH_COLS = 16;
    private static final int WH_ROWS = 4;
    private static final int WH_PAGE_SIZE = WH_COLS * WH_ROWS;
    private static final int WH_GRID_X = 22;
    private static final int WH_GRID_Y = 69;
    private static final int WH_ROW_STEP = 19;
    private static final int[] QTY_PRESETS = {1, 16, 64, 9999};

    private int activeTab = 0;       // 0=Orders, 1=Warehouse, 2=Economy, 3=Growth/Settings
    private int orderFilter = 0;     // 0=All, 1=Sell, 2=Buy
    private int orderPage = 0;
    private int qtyPresetIdx = 1;    // default 16
    private boolean cashMode = false;

    private String whZone = "INBOUND";
    private int whPage = 0;
    private String whSearch = "";

    private int growthSubTab = 0;    // 0=Expansion, 1=Aid Construction, 2=Settings & Logistics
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
        super(menu, playerInventory, title, 332, 236);
    }

    @Override
    protected boolean drawDefaultLabels() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        lastSeenSyncRevision = menu.syncRevision();
        ticksSinceSync = 0;
        rebuildControls();
        requestSync();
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

        // Top 4 Tabs seated precisely inside (8, 4, 316x16) matching baked separators at x=87, 166, 245.
        // Indices 0..3 stay visible & active at all times for live QA button index compatibility.
        String[] tabKeys = {
                "gui.mnera.hub.tab.orders",
                "gui.mnera.hub.tab.warehouse",
                "gui.mnera.hub.tab.economy",
                "gui.mnera.hub.tab.growth"
        };
        int[] tabX = {9, 88, 167, 246};
        int[] tabW = {78, 78, 78, 77};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            addStyledButton(
                    leftPos + tabX[i], topPos + 5, tabW[i], 14,
                    Component.translatable(tabKeys[i]),
                    MneraTheme.ButtonStyle.HUB_TAB,
                    b -> {
                        activeTab = tabIdx;
                        rebuildControls();
                        requestSync();
                    }
            ).setSelected(activeTab == tabIdx);
        }

        if (activeTab == 0) {
            // Orders spacious toolbar inside viewport top (11..320, y=51)
            addStyledButton(
                    leftPos + 11, topPos + 51, 56, 14,
                    orderFilterComponent(),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        orderFilter = (orderFilter + 1) % 3;
                        orderPage = 0;
                        b.setMessage(orderFilterComponent());
                    }
            );

            payModeBtn = addStyledButton(
                    leftPos + 70, topPos + 51, 64, 14,
                    payModeShortComponent(),
                    cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY,
                    b -> {
                        cashMode = !cashMode;
                        b.setMessage(payModeShortComponent());
                        payModeBtn.setStyle(cashMode ? MneraTheme.ButtonStyle.HUB_BUY : MneraTheme.ButtonStyle.HUB_PRIMARY);
                    }
            );

            addStyledButton(
                    leftPos + 137, topPos + 51, 68, 14,
                    qtyPresetComponent(),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        qtyPresetIdx = (qtyPresetIdx + 1) % QTY_PRESETS.length;
                        b.setMessage(qtyPresetComponent());
                    }
            );

            addStyledButton(
                    leftPos + 284, topPos + 51, 16, 14,
                    Component.translatable("gui.mnera.prev"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> orderPage = Math.max(0, orderPage - 1)
            );

            addStyledButton(
                    leftPos + 303, topPos + 51, 16, 14,
                    Component.translatable("gui.mnera.next"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> {
                        int maxPage = Math.max(0, (filteredOrders().size() - 1) / ORDERS_PER_PAGE);
                        orderPage = Math.min(maxPage, orderPage + 1);
                    }
            );

        } else if (activeTab == 1) {
            // Warehouse toolbar (11..320, y=51)
            boolean isOut = "OUTBOUND".equals(whZone);
            whZoneBtn = addStyledButton(
                    leftPos + 11, topPos + 51, 70, 14,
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
                    font, leftPos + 84, topPos + 51, 118, 14,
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
                    leftPos + 205, topPos + 51, 44, 14,
                    Component.translatable("gui.mnera.hub.btn.put"),
                    MneraTheme.ButtonStyle.HUB_ACTION,
                    b -> sendAction("WAREHOUSE_DEPOSIT_INV", viewArgs())
            );

            addStyledButton(
                    leftPos + 253, topPos + 51, 16, 14,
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
                    leftPos + 303, topPos + 51, 16, 14,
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
            // Sub-toggle: 0=Expansion, 1=Aid, 2=Settings
            addStyledButton(
                    leftPos + 11, topPos + 51, 66, 14,
                    Component.translatable("gui.mnera.hub.tab.expansion"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 0;
                        rebuildControls();
                    }
            ).setSelected(growthSubTab == 0);

            addStyledButton(
                    leftPos + 80, topPos + 51, 60, 14,
                    Component.translatable("gui.mnera.hub.tab.aid"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 1;
                        rebuildControls();
                        requestSync();
                    }
            ).setSelected(growthSubTab == 1);

            addStyledButton(
                    leftPos + 143, topPos + 51, 60, 14,
                    Component.translatable("gui.mnera.hub.tab.settings"),
                    MneraTheme.ButtonStyle.HUB_SUBTAB,
                    b -> {
                        growthSubTab = 2;
                        rebuildControls();
                    }
            ).setSelected(growthSubTab == 2);

            if (growthSubTab == 0) {
                addStyledButton(
                        leftPos + 216, topPos + 51, 104, 14,
                        Component.translatable("gui.mnera.hub.upgrade_btn"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> sendAction("UPGRADE_VILLAGE", viewArgs())
                );

                addStyledButton(
                        leftPos + 11, topPos + 131, 114, 15,
                        Component.translatable("gui.mnera.expansion.deliver"),
                        MneraTheme.ButtonStyle.HUB_PRIMARY,
                        b -> sendAction("DELIVER_EXPANSION", viewArgs())
                );

                expAutoBtn = addStyledButton(
                        leftPos + 129, topPos + 131, 90, 15,
                        Component.translatable("gui.mnera.hub.auto_short.off"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("TOGGLE_EXPANSION_AUTO", viewArgs())
                );

                expPauseBtn = addStyledButton(
                        leftPos + 223, topPos + 131, 97, 15,
                        Component.translatable("gui.mnera.hub.pause_btn"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("TOGGLE_PAUSE_EXPANSION", viewArgs())
                );
            } else if (growthSubTab == 1) {
                aidCashBtn = addStyledButton(
                        leftPos + 216, topPos + 51, 104, 14,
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
                        leftPos + 11, topPos + 68, 16, 16,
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
                        leftPos + 149, topPos + 68, 16, 16,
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
                        leftPos + 168, topPos + 68, 86, 16,
                        Component.translatable(aidLarge ? "gui.mnera.aid.size.large" : "gui.mnera.aid.size.small"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> aidLarge = !aidLarge
                );

                aidStartBtn = addStyledButton(
                        leftPos + 257, topPos + 68, 63, 16,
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
            } else {
                renameInput = addTrackedEditBox(new EditBox(
                        font, leftPos + 11, topPos + 71, 186, 15,
                        Component.translatable("gui.mnera.hub.rename_placeholder")
                ));
                renameInput.setMaxLength(32);
                renameInput.setValue(JsonLite.getString(menu.snapshot(), "villageName", ""));
                addRenderableWidget(renameInput);

                addStyledButton(
                        leftPos + 201, topPos + 71, 62, 15,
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
                        leftPos + 11, topPos + 130, 150, 15,
                        Component.translatable("gui.mnera.hub.relocate"),
                        MneraTheme.ButtonStyle.HUB_ACTION,
                        b -> sendAction("RELOCATE_HUB", viewArgs())
                );

                addStyledButton(
                        leftPos + 169, topPos + 130, 151, 15,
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
        canvas.blit(GUI_TEX, 0, 0, 0, 0, imageWidth, imageHeight, TEX_SIZE, TEX_SIZE);

        Map<String, Object> snap = menu.snapshot();
        syncDynamicGrowthButtons(snap);
        paintBanner(canvas, snap);

        int pmx = mouseX - leftPos;
        int pmy = mouseY - topPos;
        orderTagTips.clear();
        switch (activeTab) {
            case 0 -> paintOrdersTab(canvas, snap, pmx, pmy);
            case 1 -> paintWarehouseTab(canvas, snap, pmx, pmy);
            case 2 -> paintEconomyTab(canvas, snap);
            case 3 -> paintGrowthSettingsTab(canvas, snap, pmx, pmy);
            default -> {
            }
        }

        paintStatusLcd(canvas, snap);
    }

    private void syncDynamicGrowthButtons(Map<String, Object> snap) {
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
            boolean largeUnlocked = spec != null && JsonLite.getBoolean(spec, "largeUnlocked", false);
            int minLvLarge = spec == null ? 3 : JsonLite.getInt(spec, "minLevelLarge", 3);
            boolean smallUnlocked = spec == null || JsonLite.getBoolean(spec, "smallUnlocked", true);
            if (aidSizeBtn != null) {
                if (!aidLarge) {
                    aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.small"));
                } else if (largeUnlocked) {
                    aidSizeBtn.setMessage(Component.translatable("gui.mnera.aid.size.large"));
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
        bannerBiomeX = 270 - bannerBiomeW;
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
                    32, 35, 236, 0.65F, MneraTheme.DANGER_TEXT
            );
        } else {
            String stats = Component.translatable("gui.mnera.hub.population", pop).getString()
                    + " | " + Component.translatable("gui.mnera.hub.village_funds", MneraTheme.formatCompactNumber(funds)).getString()
                    + (bonusActive ? " ★" : "");
            MneraTheme.drawFitString(
                    canvas, stats, 32, 35, 162, 0.65F,
                    bonusActive ? MneraTheme.MINT_TEXT : MneraTheme.CYAN_TEXT
            );

            // Weekly calendar countdown pill (199..270, y=34..44)
            canvas.fill(199, 34, 270, 44, 0xFF0C1826);
            canvas.outline(199, 34, 71, 10, 0xFF28435C);
            canvas.blit(GUI_TEX, 200, 33, MneraTheme.HUB_CALENDAR_U, MneraTheme.HUB_SPRITE_V, 12, 12, TEX_SIZE, TEX_SIZE);
            String countdown = MneraTheme.formatRestockCountdown(refreshRem);
            MneraTheme.drawFitString(canvas, countdown, 214, 36, 54, 0.65F, 0xFFFFDF7A);
        }

        // Right Badge Strip (274..320): Season 12x12 (only when active) + CPI arrow 10x10 + Chunk-Loader 16x16
        int seasonU = MneraTheme.hubSeasonU(season);
        if (seasonU >= 0) {
            canvas.blit(GUI_TEX, 274, 27, seasonU, MneraTheme.HUB_SPRITE_V, 12, 12, TEX_SIZE, TEX_SIZE);
        }

        int cpiU = MneraTheme.hubCpiArrowU(infl);
        canvas.blit(GUI_TEX, 289, 28, cpiU, MneraTheme.HUB_SPRITE_V, 10, 10, TEX_SIZE, TEX_SIZE);

        if (chunkLoaded) {
            canvas.blit(GUI_TEX, 303, 25, MneraTheme.HUB_CHUNK_LOADER_U, MneraTheme.HUB_SPRITE_V, 16, 16, TEX_SIZE, TEX_SIZE);
        } else {
            canvas.fill(304, 26, 318, 40, 0xFF0E1824);
            canvas.outline(303, 25, 16, 16, 0xFF263B52);
            canvas.fill(309, 31, 313, 35, 0xFF2C4257);
        }
    }

    private void paintOrdersTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        List<Map<String, Object>> orders = filteredOrders();
        int totalPages = Math.max(1, (orders.size() + ORDERS_PER_PAGE - 1) / ORDERS_PER_PAGE);
        if (orderPage >= totalPages) {
            orderPage = totalPages - 1;
        }
        String pageLabel = (orderPage + 1) + " / " + totalPages;
        MneraTheme.drawCenteredFitString(canvas, pageLabel, 210, 51, 70, 14, 0.75F, 0xFFB8D0E8);

        if (orders.isEmpty()) {
            MneraTheme.drawCenteredFitString(
                    canvas,
                    Component.translatable("gui.mnera.hub.no_orders").getString(),
                    16, 82, 300, 48, 0.80F, MneraTheme.MUTED_TEXT
            );
            return;
        }

        int start = orderPage * ORDERS_PER_PAGE;
        for (int i = 0; i < ORDERS_PER_PAGE && start + i < orders.size(); i++) {
            Map<String, Object> o = orders.get(start + i);
            int rowY = 68 + i * 26; // 68, 94, 120 (height 24px -> bottom 144)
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

            canvas.fill(11, rowY, 320, rowY + 24, bg);
            canvas.fill(13, rowY + 1, 319, rowY + 2, topHilite);
            canvas.outline(11, rowY, 309, 24, border);
            canvas.fill(11, rowY + 1, 13, rowY + 23, stripe);

            // Item icon (15, rowY + 4)
            ItemStack preview = MneraNative.stack(itemId, 1);
            canvas.drawItem(preview, 15, rowY + 4);

            // Auto-Fulfill 14x14 sprite rendered & clickable ONLY on Buy orders!
            int contentRight = villageSells ? 240 : 222;
            if (!villageSells) {
                canvas.blit(
                        GUI_TEX, 226, rowY + 4,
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
                    canvas, itemName, 35, rowY + 3, nameMaxW, 0.68F,
                    done ? 0xFF7B8C9E : MneraTheme.ICE_WHITE
            );
            int renderedNameW = Math.min(nameMaxW, canvas.textWidth(itemName));
            int tagCursorX = 35 + renderedNameW + 4;
            if (biomeSpec && tagCursorX + biomePillW <= contentRight) {
                MneraTheme.drawOrderTagPill(
                        canvas, GUI_TEX, tagCursorX, rowY + 2, biomePillW,
                        MneraTheme.HUB_TAG_BIOME_U, MneraTheme.HUB_TAG_V,
                        biomeLbl, 0.68F, 0xFF112C1F, 0xFF3AC478, 0xFFA6FFCA
                );
                orderTagTips.add(new TagTipRect(
                        tagCursorX, rowY + 2, biomePillW, 9,
                        villageSells ? "gui.mnera.order.tooltip.biome_sell" : "gui.mnera.order.tooltip.biome_buy"
                ));
                tagCursorX += biomePillW + 3;
            }
            if (seasonal && tagCursorX + seasonPillW <= contentRight) {
                MneraTheme.drawOrderTagPill(
                        canvas, GUI_TEX, tagCursorX, rowY + 2, seasonPillW,
                        MneraTheme.HUB_TAG_SEASON_U, MneraTheme.HUB_TAG_V,
                        seasonLbl, 0.68F, 0xFF102A3A, 0xFF39B5DE, 0xFFAEEFFF
                );
                orderTagTips.add(new TagTipRect(
                        tagCursorX, rowY + 2, seasonPillW, 9,
                        villageSells ? "gui.mnera.order.tooltip.season_sell" : "gui.mnera.order.tooltip.season_buy"
                ));
            }

            // Line 2: Progress on left + Unit price right-aligned (clear gap above bottom progress bar)
            String progStr = Component.translatable("gui.mnera.hub.order_progress", fulfilled, totalQty).getString();
            String priceStr = Component.translatable("gui.mnera.hub.unit_price", unitPrice).getString();
            int priceAlloc = Math.min(82, Math.max(54, (contentRight - 35) / 2));
            int progMaxW = Math.max(50, (contentRight - 35) - priceAlloc - 4);
            MneraTheme.drawFitString(
                    canvas, progStr, 35, rowY + 13, progMaxW, 0.68F,
                    done ? MneraTheme.MINT_TEXT : 0xFFACCBE6
            );
            MneraTheme.drawRightFitString(
                    canvas, priceStr, contentRight, rowY + 13, priceAlloc, 0.68F,
                    done ? 0xFF998F6A : MneraTheme.GOLD_TEXT
            );

            // Crisp 2px bottom progress bar across card width (13..318, rowY+21..rowY+23)
            canvas.fill(13, rowY + 21, 318, rowY + 23, 0xFF0A111A);
            double ratio = Math.min(1.0, Math.max(0.0, fulfilled / (double) totalQty));
            int barW = (int) Math.round(305.0 * ratio);
            if (barW > 0) {
                int barCol = done ? 0xFF3CE87A : (villageSells ? MneraTheme.STRIPE_SELL : MneraTheme.STRIPE_BUY);
                canvas.fill(13, rowY + 21, 13 + barW, rowY + 23, barCol);
            }

            // Styled Buy/Deliver CTA button (244, rowY+4, 72x15)
            boolean hoverBtn = !done && pmx >= 244 && pmx < 316 && pmy >= rowY + 4 && pmy < rowY + 19;
            String btnLbl = done
                    ? Component.translatable("gui.mnera.confirm").getString()
                    : Component.translatable(villageSells ? "gui.mnera.hub.buy" : "gui.mnera.hub.deliver").getString();
            MneraTheme.drawBevelButtonBox(
                    canvas, 244, rowY + 4, 72, 15,
                    villageSells ? MneraTheme.ButtonStyle.HUB_PRIMARY : MneraTheme.ButtonStyle.HUB_BUY,
                    !done, hoverBtn, btnLbl
            );
        }
    }

    private void paintWarehouseTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        int page = JsonLite.getInt(snap, "whPage", whPage);
        int totalPages = Math.max(1, JsonLite.getInt(snap, "whTotalPages", 1));
        MneraTheme.drawCenteredFitString(canvas, (page + 1) + "/" + totalPages, 270, 51, 32, 14, 0.72F, 0xFFCAE6FF);

        boolean outbound = "OUTBOUND".equals(JsonLite.getString(snap, "whZone", whZone));
        int slotU = outbound ? MneraTheme.HUB_SLOT_OUTBOUND_U : MneraTheme.HUB_SLOT_INBOUND_U;

        List<Object> slots = JsonLite.asArray(snap.get("whSlots"));
        for (int idx = 0; idx < WH_PAGE_SIZE; idx++) {
            int row = idx / WH_COLS;
            int col = idx % WH_COLS;
            int sx = WH_GRID_X + col * 18;
            int sy = WH_GRID_Y + row * WH_ROW_STEP;
            canvas.blit(GUI_TEX, sx, sy, slotU, MneraTheme.HUB_SPRITE_V, 18, 18, TEX_SIZE, TEX_SIZE);

            if (slots != null && idx < slots.size()) {
                Map<String, Object> sm = JsonLite.asObject(slots.get(idx));
                if (sm != null) {
                    String itemId = JsonLite.getString(sm, "itemId", "");
                    int count = JsonLite.getInt(sm, "count", 0);
                    if (!itemId.isEmpty() && count > 0) {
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
    }

    private void paintEconomyTab(ScreenCanvas canvas, Map<String, Object> snap) {
        double cpi = JsonLite.getDouble(snap, "cpi", 1.0);
        String infl = JsonLite.getString(snap, "inflationState", "STABLE");
        long money = JsonLite.getLong(snap, "moneySupply", 0L);
        long goods = JsonLite.getLong(snap, "goodsCirculation", 0L);
        double liq = JsonLite.getDouble(snap, "villageLiquidity", 1.0);
        String season = JsonLite.getString(snap, "season", "NONE");
        String biomeKey = MneraTheme.normalizeBiomeKey(JsonLite.getString(snap, "biome", "plains"));
        int tier = JsonLite.getInt(snap, "industrialTier", 0);
        long refreshRem = liveRefreshRemaining(snap);

        // Framed left ledger stats card (11..163, 51..145)
        canvas.fill(11, 51, 163, 145, 0xFF0D1622);
        canvas.outline(11, 51, 152, 94, 0xFF284059);

        int cpiColor = MneraTheme.inflationColor(infl);
        String inflText = Component.translatable("gui.mnera.economy." + infl.toLowerCase(Locale.ROOT)).getString();
        String cpiLine = Component.translatable("gui.mnera.hub.status.cpi", String.format(Locale.ROOT, "%.2f", cpi)).getString()
                + " (" + inflText + ")";
        MneraTheme.drawFitString(canvas, cpiLine, 15, 54, 144, 0.65F, cpiColor);
        canvas.fill(13, 64, 161, 65, 0xFF1A2C40);

        MneraTheme.drawFitString(
                canvas,
                Component.translatable("gui.mnera.economy.money_short", MneraTheme.formatCompactNumber(money)).getString(),
                15, 67, 144, 0.65F, 0xFFE2EFFA
        );
        MneraTheme.drawFitString(
                canvas,
                Component.translatable("gui.mnera.economy.goods_short", MneraTheme.formatCompactNumber(goods)).getString(),
                15, 78, 144, 0.65F, 0xFFE2EFFA
        );
        MneraTheme.drawFitString(
                canvas,
                Component.translatable("gui.mnera.economy.village_liquidity", String.format(Locale.ROOT, "%.2fx", liq)).getString(),
                15, 89, 144, 0.65F, 0xFFFFDF7F
        );
        String envLine = Component.translatable("biome.mnera." + biomeKey).getString()
                + " · " + Component.translatable("season.mnera." + season.toLowerCase(Locale.ROOT)).getString();
        MneraTheme.drawFitString(canvas, envLine, 15, 100, 144, 0.65F, 0xFF9BE8FF);
        MneraTheme.drawFitString(canvas, Component.translatable("tier.mnera." + tier).getString(), 15, 111, 144, 0.62F, 0xFFB8D4F0);

        int unempPct = JsonLite.getInt(snap, "unemploymentPct", 0);
        int unempCount = JsonLite.getInt(snap, "unemployedCount", 0);
        int workforce = JsonLite.getInt(snap, "workforceCount", 0);
        boolean bonusActive = JsonLite.getBoolean(snap, "bonusActive", false);
        int qtyPct = JsonLite.getInt(snap, "qtyBonusPct", 0);
        int thresholdPct = JsonLite.getInt(snap, "lowUnempThresholdPct", 25);

        MneraTheme.drawFitString(
                canvas,
                Component.translatable("gui.mnera.hub.unemployment", unempPct, unempCount, workforce).getString(),
                15, 122, 144, 0.60F, bonusActive ? MneraTheme.MINT_TEXT : 0xFFE0ECF8
        );
        String bonusLine = bonusActive
                ? Component.translatable("gui.mnera.hub.unemployment_bonus", qtyPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", thresholdPct).getString();
        MneraTheme.drawFitString(canvas, bonusLine, 15, 133, 144, 0.54F, bonusActive ? 0xFF56EC8B : MneraTheme.MUTED_TEXT);

        // Right Chart Header + Spacious CPI Chart (167..320, 63..145)
        String chartTitle = Component.translatable("gui.mnera.economy.cpi_chart").getString();
        MneraTheme.drawFitString(canvas, chartTitle, 168, 53, 74, 0.72F, 0xFFB8D2EB);
        String restockStr = Component.translatable(
                "gui.mnera.hub.refresh_label", MneraTheme.formatRestockCountdown(refreshRem)
        ).getString();
        MneraTheme.drawRightFitString(canvas, restockStr, 319, 53, 74, 0.65F, 0xFFFFDF7A);
        CpiChartRenderer.drawChart(canvas, 167, 63, 153, 82, extractCpiHistory(snap), false);
    }

    private void paintGrowthSettingsTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        if (growthSubTab == 0) {
            int level = JsonLite.getInt(snap, "level", 1);
            int pop = JsonLite.getInt(snap, "population", 0);
            long vol = JsonLite.getLong(snap, "tradeVolume", 0L);
            long bal = JsonLite.getLong(snap, "villageBalance", 0L);
            boolean canUp = JsonLite.getBoolean(snap, "canUpgrade", false);

            // Framed growth summary card (11..320, 68..128)
            canvas.fill(11, 68, 320, 128, 0xFF0E1824);
            canvas.outline(11, 68, 309, 60, 0xFF2B445E);

            if (level >= 10) {
                MneraTheme.drawFitString(
                        canvas,
                        Component.translatable("gui.mnera.hub.max_level").getString(),
                        15, 71, 301, 0.72F, MneraTheme.GOLD_TEXT
                );
            } else {
                int reqPop = JsonLite.getInt(snap, "nextMinPop", 0);
                long reqVol = JsonLite.getLong(snap, "nextMinVol", 0L);
                long reqBal = JsonLite.getLong(snap, "nextMinBal", 0L);
                String reqLine = Component.translatable(
                        "gui.mnera.hub.upgrade_req",
                        pop + "/" + reqPop,
                        MneraTheme.formatCompactNumber(vol) + "/" + MneraTheme.formatCompactNumber(reqVol),
                        MneraTheme.formatCompactNumber(bal) + "/" + MneraTheme.formatCompactNumber(reqBal)
                ).getString();
                MneraTheme.drawFitString(canvas, reqLine, 15, 71, 301, 0.70F, canUp ? MneraTheme.MINT_TEXT : 0xFFE0ECF8);
            }
            canvas.fill(13, 82, 318, 83, 0xFF1A2D42);

            boolean paused = JsonLite.getBoolean(snap, "expansionPaused", false);
            String pauseText = Component.translatable(paused ? "gui.mnera.expansion.pause.on" : "gui.mnera.expansion.pause.off").getString();

            Map<String, Object> build = JsonLite.asObject(snap.get("activeBuild"));
            Map<String, Object> desire = JsonLite.asObject(snap.get("expansionDesire"));
            if (build != null) {
                String pType = JsonLite.getString(build, "projectType", "SMALL_COTTAGE").toLowerCase(Locale.ROOT);
                int pct = Math.max(0, Math.min(100, JsonLite.getInt(build, "progressPct", 0)));
                Component pName = Component.translatable("project.mnera." + pType);
                MneraTheme.drawFitString(
                        canvas,
                        Component.translatable("gui.mnera.expansion.building", pName, pct).getString(),
                        15, 86, 200, 0.72F, 0xFF64E8FF
                );
                MneraTheme.drawRightFitString(canvas, pauseText, 316, 86, 98, 0.65F, paused ? 0xFFFF8866 : 0xFF7BE89A);
                canvas.fill(15, 100, 316, 112, 0xFF0A121C);
                canvas.outline(15, 100, 301, 12, 0xFF315678);
                int fillW = Math.max(0, (int) Math.round(299.0 * pct / 100.0));
                if (fillW > 0) {
                    canvas.fill(16, 101, 16 + fillW, 111, 0xFF36D988);
                    canvas.fill(16, 101, 16 + fillW, 103, 0xFF72FFB8);
                }
            } else if (desire != null) {
                String pType = JsonLite.getString(desire, "projectType", "SMALL_COTTAGE").toLowerCase(Locale.ROOT);
                long budget = JsonLite.getLong(desire, "budget", 0L);
                boolean auto = JsonLite.getBoolean(desire, "autoFulfill", false);
                Component pName = Component.translatable("project.mnera." + pType);
                String autoTxt = Component.translatable(
                        auto ? "gui.mnera.hub.auto_short.on" : "gui.mnera.hub.auto_short.off"
                ).getString();
                String header = pName.getString() + " (" + budget + " UC) " + autoTxt;
                MneraTheme.drawFitString(canvas, header, 15, 85, 204, 0.68F, 0xFFFFE066);
                MneraTheme.drawRightFitString(canvas, pauseText, 316, 85, 96, 0.62F, paused ? 0xFFFF8866 : 0xFF7BE89A);
                Map<String, Object> req = JsonLite.asObject(desire.get("required"));
                Map<String, Object> del = JsonLite.asObject(desire.get("delivered"));
                for (MaterialCell cell : layoutExpansionMaterials(req)) {
                    int need = JsonLite.getInt(req, cell.itemId(), 0);
                    int have = del == null ? 0 : JsonLite.getInt(del, cell.itemId(), 0);
                    ItemStack st = MneraNative.stack(cell.itemId(), 1);
                    canvas.drawItem(st, cell.x(), cell.y());
                    MneraTheme.drawFitString(
                            canvas,
                            have + "/" + need,
                            cell.x() + 18,
                            cell.y() + 4,
                            cell.textW(),
                            0.58F,
                            have >= need ? MneraTheme.MINT_TEXT : 0xFFFFCC66
                    );
                }
            } else {
                MneraTheme.drawFitString(
                        canvas,
                        Component.translatable("gui.mnera.expansion.none").getString(),
                        15, 96, 301, 0.72F, MneraTheme.MUTED_TEXT
                );
                MneraTheme.drawFitString(canvas, pauseText, 15, 114, 301, 0.68F, paused ? 0xFFFF8866 : 0xFF7BE89A);
            }
        } else if (growthSubTab == 1) {
            paintAidSubTab(canvas, snap, pmx, pmy);
        } else {
            // Settings & Nearby Logistics framed card (11..320, 90..126)
            canvas.fill(11, 90, 320, 126, 0xFF0E1824);
            canvas.outline(11, 90, 309, 36, 0xFF2B445E);

            int minR = JsonLite.getInt(snap, "minRadius", 16);
            int maxR = JsonLite.getInt(snap, "maxRadius", 64);
            MneraTheme.drawFitString(
                    canvas,
                    Component.translatable("gui.mnera.expansion.radius", minR, maxR).getString(),
                    16, 94, 300, 0.72F, 0xFFAEC8E0
            );

            List<Object> stations = JsonLite.asArray(snap.get("treraStations"));
            String treraSummary = (stations == null || stations.isEmpty())
                    ? Component.translatable("gui.mnera.terminal.no_trera").getString()
                    : TreraSoftBridge.formatStationLabel(stations.get(0).toString())
                            + (stations.size() > 1 ? " (+" + (stations.size() - 1) + ")" : "");
            MneraTheme.drawFitString(
                    canvas,
                    Component.translatable("gui.mnera.terminal.trera_nearby", treraSummary).getString(),
                    16, 105, 300, 0.70F, 0xFF64E8FF
            );

            boolean canManage = JsonLite.getBoolean(snap, "canManage", false);
            if (!canManage) {
                MneraTheme.drawFitString(
                        canvas,
                        Component.translatable("status.mnera.hub.not_owner").getString(),
                        16, 116, 300, 0.68F, 0xFFFF8866
                );
            }
        }
    }

    private void paintAidSubTab(ScreenCanvas canvas, Map<String, Object> snap, int pmx, int pmy) {
        Map<String, Object> spec = selectedWorkplace(snap);
        // Profession display box (29..147, 68..84, height 16px cleanly encloses 16x16 icon!)
        canvas.fill(29, 68, 147, 84, 0xFF101E2E);
        canvas.outline(29, 68, 118, 16, 0xFF3E6F9E);
        if (spec != null) {
            String wsBlockId = JsonLite.getString(spec, "workstationBlockId", "");
            String profId = JsonLite.getString(spec, "professionId", "");
            String arch = JsonLite.getString(spec, "archetype", "GENERIC");
            String fallback = JsonLite.getString(spec, "displayNameFallback", "");
            ItemStack wsStack = MneraNative.stack(wsBlockId, 1);
            if (!wsStack.isEmpty()) {
                canvas.drawItem(wsStack, 30, 68);
            }
            String profLabel = localizedProfessionName(arch, profId, fallback);
            MneraTheme.drawFitString(canvas, profLabel, 49, 72, 94, 0.68F, MneraTheme.ICE_WHITE);

            long cost = aidLarge
                    ? JsonLite.getLong(spec, "costLargeUc", 0L)
                    : JsonLite.getLong(spec, "costSmallUc", 0L);
            boolean unlocked = aidLarge
                    ? JsonLite.getBoolean(spec, "largeUnlocked", false)
                    : JsonLite.getBoolean(spec, "smallUnlocked", true);
            String costLine = Component.translatable("gui.mnera.aid.cost", cost).getString();
            MneraTheme.drawFitString(canvas, costLine, 11, 87, 148, 0.68F, unlocked ? MneraTheme.GOLD_TEXT : 0xFFFF7766);
        }

        double gatherMult = JsonLite.getDouble(snap, "gatherSpeedMult", 1.0);
        int unemployed = JsonLite.getInt(snap, "unemployedCount", 0);
        String rateLine = Component.translatable(
                "gui.mnera.aid.gather_rate",
                String.format(Locale.ROOT, "%.2f", gatherMult),
                unemployed
        ).getString();
        MneraTheme.drawFitString(canvas, rateLine, 164, 87, 156, 0.68F, MneraTheme.CYAN_TEXT);

        boolean bonusActive = JsonLite.getBoolean(snap, "bonusActive", false);
        int qtyPct = JsonLite.getInt(snap, "qtyBonusPct", 0);
        int thresholdPct = JsonLite.getInt(snap, "lowUnempThresholdPct", 25);
        String bonusLine = bonusActive
                ? Component.translatable("gui.mnera.aid.bonus_active", qtyPct).getString()
                : Component.translatable("gui.mnera.aid.bonus_inactive", thresholdPct).getString();
        MneraTheme.drawFitString(canvas, bonusLine, 11, 97, 222, 0.62F, bonusActive ? MneraTheme.MINT_TEXT : 0xFF9BB4CC);

        List<Map<String, Object>> queue = aidProjects(snap);
        int maxQueue = Math.max(1, JsonLite.getInt(snap, "maxAidQueue", 3));
        String qHeader = Component.translatable("gui.mnera.aid.queue_header", queue.size(), maxQueue).getString();
        MneraTheme.drawRightFitString(canvas, qHeader, 320, 97, 84, 0.68F, MneraTheme.GOLD_TEXT);

        if (queue.isEmpty()) {
            MneraTheme.drawCenteredFitString(
                    canvas,
                    Component.translatable("gui.mnera.aid.queue_empty").getString(),
                    16, 110, 300, 32, 0.75F, MneraTheme.MUTED_TEXT
            );
            return;
        }

        int shown = Math.min(3, queue.size());
        for (int i = 0; i < shown; i++) {
            Map<String, Object> proj = queue.get(i);
            int ry = 107 + i * 13; // 107, 120, 133 (height 12px -> bottom 145)
            String status = JsonLite.getString(proj, "status", "COLLECTING");
            int pct = Math.max(0, Math.min(100, JsonLite.getInt(proj, "progressPct", 0)));
            boolean canCancel = JsonLite.getBoolean(proj, "canCancel", false);
            String sizeStr = JsonLite.getString(proj, "size", "SMALL");
            String profName = localizedProfessionName(
                    JsonLite.getString(proj, "archetype", "GENERIC"),
                    JsonLite.getString(proj, "professionId", ""),
                    JsonLite.getString(proj, "displayNameFallback", "")
            );
            String sizeShort = "LARGE".equalsIgnoreCase(sizeStr) ? "L" : "S";

            int bg = "BUILDING".equals(status) ? 0xFF132936
                    : ("NO_SITE".equals(status) ? 0xFF2B1C16 : 0xFF14212E);
            int border = "BUILDING".equals(status) ? 0xFF4BE2FF
                    : ("NO_SITE".equals(status) ? 0xFFFF8855 : 0xFF395E84);
            canvas.fill(11, ry, 320, ry + 12, bg);
            canvas.outline(11, ry, 309, 12, border);

            int barMaxW = canCancel ? 248 : 307;
            int barW = (int) Math.round(barMaxW * pct / 100.0);
            if (barW > 0) {
                int barColor = "BUILDING".equals(status) ? 0xFF39D98A : 0xFF4CA8FF;
                canvas.fill(12, ry + 10, 12 + barW, ry + 11, barColor);
            }

            MneraTheme.drawFitString(canvas, profName + " [" + sizeShort + "]", 14, ry + 2, 126, 0.65F, MneraTheme.ICE_WHITE);
            MneraTheme.drawFitString(
                    canvas,
                    aidStatusText(status, pct),
                    142, ry + 2, canCancel ? 116 : 174, 0.65F,
                    "NO_SITE".equals(status) ? 0xFFFFAA66 : ("BUILDING".equals(status) ? MneraTheme.MINT_TEXT : 0xFFFFDF7F)
            );

            if (canCancel) {
                boolean hoverCancel = pmx >= 262 && pmx < 318 && pmy >= ry + 1 && pmy < ry + 11;
                MneraTheme.drawBevelButtonBox(
                        canvas, 262, ry + 1, 56, 10,
                        MneraTheme.ButtonStyle.HUB_DANGER, true, hoverCancel,
                        Component.translatable("gui.mnera.aid.cancel_btn").getString()
                );
            }
        }
    }

    private void paintStatusLcd(ScreenCanvas canvas, Map<String, Object> snap) {
        // Bottom-right Status LCD (183, 176, 140x53) — gilded top hairline baked at y=177..178
        long bankBal = JsonLite.getLong(snap, "playerBankBalance", 0L);
        int inUsed = JsonLite.getInt(snap, "inboundUsed", 0);
        int outUsed = JsonLite.getInt(snap, "outboundUsed", 0);
        double cpi = JsonLite.getDouble(snap, "cpi", 1.0);
        String infl = JsonLite.getString(snap, "inflationState", "STABLE");
        boolean cl = JsonLite.getBoolean(snap, "chunkLoaderActive", false);

        String[] rows = {
                Component.translatable("gui.mnera.hub.status.bank", MneraTheme.formatCompactNumber(bankBal)).getString(),
                Component.translatable("gui.mnera.hub.status.inbound", inUsed).getString(),
                Component.translatable("gui.mnera.hub.status.outbound", outUsed).getString(),
                Component.translatable("gui.mnera.hub.status.cpi", String.format(Locale.ROOT, "%.2f", cpi)).getString(),
                Component.translatable(cl ? "gui.mnera.hub.status.cl_on" : "gui.mnera.hub.status.cl_off").getString()
        };
        int[] colors = {
                0xFFFFE270,
                0xFF66C2FF,
                0xFFFFB866,
                MneraTheme.inflationColor(infl),
                cl ? 0xFF5EFFDB : 0xFF728699
        };
        for (int i = 0; i < rows.length; i++) {
            int ry = 181 + i * 9;
            if (i > 0) {
                canvas.fill(185, ry - 1, 321, ry, 0xFF172536);
            }
            MneraTheme.drawFitString(canvas, rows[i], 187, ry, 132, 0.75F, colors[i]);
        }
    }

    @Override
    protected boolean handlePanelClick(double pmx, double pmy, int button, boolean shift) {
        if (button != 0) {
            return false;
        }
        if (activeTab == 0) {
            List<Map<String, Object>> orders = filteredOrders();
            int start = orderPage * ORDERS_PER_PAGE;
            for (int i = 0; i < ORDERS_PER_PAGE && start + i < orders.size(); i++) {
                int rowY = 68 + i * 26;
                Map<String, Object> o = orders.get(start + i);
                String orderId = JsonLite.getString(o, "id", "");
                boolean villageSells = "VILLAGE_SELLS".equals(JsonLite.getString(o, "side", ""));
                int totalQty = Math.max(1, JsonLite.getInt(o, "totalQty", 1));
                int fulfilled = Math.max(0, JsonLite.getInt(o, "fulfilledQty", 0));
                boolean done = fulfilled >= totalQty;

                // Auto-Fulfill toggle ONLY active on Village Buy Orders!
                if (!villageSells && pmx >= 226 && pmx < 240 && pmy >= rowY + 4 && pmy < rowY + 18) {
                    Map<String, Object> args = viewArgs();
                    args.put("orderId", orderId);
                    sendAction("TOGGLE_ORDER_AUTO", args);
                    return true;
                }
                if (!done && pmx >= 244 && pmx < 316 && pmy >= rowY + 4 && pmy < rowY + 19) {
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
            for (int idx = 0; idx < WH_PAGE_SIZE; idx++) {
                int row = idx / WH_COLS;
                int col = idx % WH_COLS;
                int sx = WH_GRID_X + col * 18;
                int sy = WH_GRID_Y + row * WH_ROW_STEP;
                if (pmx >= sx && pmx < sx + 18 && pmy >= sy && pmy < sy + 18) {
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
            }
        } else if (activeTab == 3 && growthSubTab == 1) {
            List<Map<String, Object>> queue = aidProjects(menu.snapshot());
            int shown = Math.min(3, queue.size());
            for (int i = 0; i < shown; i++) {
                int ry = 107 + i * 13;
                Map<String, Object> proj = queue.get(i);
                if (JsonLite.getBoolean(proj, "canCancel", false)
                        && pmx >= 262 && pmx < 318 && pmy >= ry + 1 && pmy < ry + 11) {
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

        // 1. Order tag pills, item icons & Auto-Fulfill badges on Orders tab
        if (activeTab == 0) {
            for (TagTipRect rect : orderTagTips) {
                if (rect.contains(pmx, pmy)) {
                    canvas.drawTooltip(List.of(Component.translatable(rect.tooltipKey())), mouseX, mouseY);
                    return;
                }
            }
            List<Map<String, Object>> orders = filteredOrders();
            int start = orderPage * ORDERS_PER_PAGE;
            for (int i = 0; i < ORDERS_PER_PAGE && start + i < orders.size(); i++) {
                int rowY = 68 + i * 26;
                Map<String, Object> o = orders.get(start + i);
                boolean villageSells = "VILLAGE_SELLS".equals(JsonLite.getString(o, "side", ""));
                if (!villageSells && pmx >= 226 && pmx < 240 && pmy >= rowY + 4 && pmy < rowY + 18) {
                    boolean auto = JsonLite.getBoolean(o, "autoFulfill", false);
                    canvas.drawTooltip(List.of(Component.translatable(
                            auto ? "gui.mnera.hub.auto_fulfill.on" : "gui.mnera.hub.auto_fulfill.off"
                    )), mouseX, mouseY);
                    return;
                }
                if (pmx >= 15 && pmx < 31 && pmy >= rowY + 4 && pmy < rowY + 20) {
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
            for (int idx = 0; idx < WH_PAGE_SIZE; idx++) {
                int row = idx / WH_COLS;
                int col = idx % WH_COLS;
                int sx = WH_GRID_X + col * 18;
                int sy = WH_GRID_Y + row * WH_ROW_STEP;
                if (pmx >= sx && pmx < sx + 18 && pmy >= sy && pmy < sy + 18) {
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
        }

        // 3. Expansion material hover tooltips
        if (activeTab == 3 && growthSubTab == 0 && JsonLite.asObject(snap.get("activeBuild")) == null) {
            Map<String, Object> desire = JsonLite.asObject(snap.get("expansionDesire"));
            if (desire != null) {
                Map<String, Object> req = JsonLite.asObject(desire.get("required"));
                Map<String, Object> del = JsonLite.asObject(desire.get("delivered"));
                for (MaterialCell cell : layoutExpansionMaterials(req)) {
                    if (pmx >= cell.x() && pmx < cell.x() + cell.hitW()
                            && pmy >= cell.y() && pmy < cell.y() + 16) {
                        int need = JsonLite.getInt(req, cell.itemId(), 0);
                        int have = del == null ? 0 : JsonLite.getInt(del, cell.itemId(), 0);
                        ItemStack st = MneraNative.stack(cell.itemId(), 1);
                        Component nameComp = st.isEmpty() ? Component.literal(cell.itemId()) : st.getHoverName();
                        canvas.drawTooltip(List.of(
                                nameComp,
                                Component.translatable("gui.mnera.hub.order_progress", have, need)
                        ), mouseX, mouseY);
                        return;
                    }
                }
            }
        }

        // 4. Aid construction queue & cap hover tooltips
        if (activeTab == 3 && growthSubTab == 1) {
            Map<String, Object> spec = selectedWorkplace(snap);
            if (spec != null && JsonLite.getBoolean(spec, "aidLimitReached", false)
                    && pmx >= 257 && pmx < 320 && pmy >= 68 && pmy < 84) {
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
                int ry = 107 + i * 13;
                if (pmx >= 11 && pmx < 262 && pmy >= ry && pmy < ry + 12) {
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
        if (!JsonLite.getBoolean(snap, "depopPaused", false)
                && pmx >= 199 && pmx < 270 && pmy >= 33 && pmy < 45) {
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
                && pmx >= 32 && pmx < 196 && pmy >= 33 && pmy < 45) {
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
        if (MneraTheme.hubSeasonU(bannerSeason) >= 0 && pmx >= 274 && pmx < 286 && pmy >= 27 && pmy < 39) {
            canvas.drawTooltip(List.of(Component.translatable(
                    "gui.mnera.hub.season_tooltip",
                    Component.translatable("season.mnera." + bannerSeason.toLowerCase(Locale.ROOT))
            ).withStyle(ChatFormatting.AQUA)), mouseX, mouseY);
            return;
        }

        // 9. Banner CPI trend arrow tooltip
        if (pmx >= 289 && pmx < 299 && pmy >= 28 && pmy < 38) {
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
        if (pmx >= 303 && pmx < 319 && pmy >= 25 && pmy < 41) {
            boolean cl = JsonLite.getBoolean(snap, "chunkLoaderActive", false);
            canvas.drawTooltip(List.of(Component.translatable(
                    cl ? "gui.mnera.hub.chunk_loader.active" : "gui.mnera.hub.chunk_loader.inactive"
            )), mouseX, mouseY);
        }
    }

    private List<Map<String, Object>> filteredOrders() {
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

    private static List<Double> extractCpiHistory(Map<String, Object> snap) {
        List<Object> arr = JsonLite.asArray(snap.get("cpiHistory"));
        List<Double> out = new ArrayList<>();
        if (arr != null) {
            for (Object o : arr) {
                if (o instanceof Number n) {
                    out.add(n.doubleValue());
                }
            }
        }
        return out;
    }

    private record MaterialCell(String itemId, int x, int y, int textW, int hitW) {
    }

    private static List<MaterialCell> layoutExpansionMaterials(Map<String, Object> req) {
        if (req == null || req.isEmpty()) {
            return List.of();
        }
        int count = req.size();
        List<MaterialCell> cells = new ArrayList<>(count);
        if (count <= 6) {
            int step = Math.max(46, Math.min(72, 300 / Math.max(1, count)));
            int textW = Math.max(24, step - 20);
            int idx = 0;
            for (String itemId : req.keySet()) {
                int x = 15 + idx * step;
                cells.add(new MaterialCell(itemId, x, 100, textW, Math.min(step - 2, 18 + textW)));
                idx++;
            }
        } else {
            int perRow = (count + 1) / 2;
            int step = Math.max(44, Math.min(62, 300 / Math.max(1, perRow)));
            int textW = Math.max(22, step - 20);
            int idx = 0;
            for (String itemId : req.keySet()) {
                int col = idx % perRow;
                // Strictly non-overlapping 16px rows inside card y=84..128 (y=94..110 and y=111..127)
                int y = (idx < perRow) ? 94 : 111;
                int x = 15 + col * step;
                cells.add(new MaterialCell(itemId, x, y, textW, Math.min(step - 2, 18 + textW)));
                idx++;
            }
        }
        return cells;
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
