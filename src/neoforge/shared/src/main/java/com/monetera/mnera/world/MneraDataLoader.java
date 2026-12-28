package com.monetera.mnera.world;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.commerce.FuelRegistry;
import com.monetera.mnera.api.commerce.GoodsCategoryRegistry;
import com.monetera.mnera.api.commerce.HubUpgradeRegistry;
import com.monetera.mnera.api.commerce.MilestoneRegistry;
import com.monetera.mnera.api.commerce.NegotiationRequirementRegistry;
import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.currency.MintArbitrageRegistry;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.GoodsDiagnostics;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MintRecipeRegistry;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.platform.DiscoveredProfession;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages Monetera's four-layer extensibility lifecycle ({@code built-in < SPI < datapack < config}):
 * <ol>
 *   <li>Built-in defaults &amp; {@link com.monetera.mnera.api.MoneteraExtensionProvider} SPI registrations</li>
 *   <li>Datapack JSON reload across all 14 commercial registries ({@code legal_tenders}, {@code categories},
 *       {@code precursors}, {@code milestones}, {@code market_events}, {@code negotiation}, {@code upgrades},
 *       {@code fuels}, {@code tag_goods}, {@code mint_recipes}, {@code goods}, {@code seasons}, {@code levels},
 *       {@code workplaces}) including partial per-level {@code levels.json} overrides</li>
 *   <li>External config overrides ({@code config/mnera/general.json} and {@code custom_*.json}) without
 *       discarding active datapack overlays during {@code /mnera reload}</li>
 *   <li>Client-side S2C catalog mirror for dedicated-server multiplayer consistency (EMI, JEI, terminal quotes)</li>
 * </ol>
 */
public final class MneraDataLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(MneraDataLoader.class);

    private static final String[] ORDERED_CATEGORIES = {
            "legal_tenders",
            "categories",
            "precursors",
            "milestones",
            "market_events",
            "negotiation",
            "upgrades",
            "fuels",
            "tag_goods",
            "mint_recipes",
            "goods",
            "seasons",
            "levels",
            "workplaces"
    };

    private static volatile MneraConfig config = MneraConfig.defaults();
    private static volatile MintRecipeRegistry mintRecipes = MintRecipeRegistry.createDefault();
    private static volatile boolean auditPending;

    /** Rebuilds a read-only snapshot with the current server's item tags. */
    public static GoodsDiagnostics diagnostics() {
        return new GoodsDiagnostics(goodsCatalog, MneraNative::itemExists, MneraNative::isModLoaded,
                MneraNative::findFirstItemIdForTag, MneraNative::findAllItemIdsForTag, false);
    }

    /** Defer until the server has committed the tag bindings for this reload. */
    public static void runPendingGoodsAudit() {
        if (!auditPending) return;
        auditPending = false;
        try {
            var lines = diagnostics().auditPage(1);
            LOGGER.info("{}", lines.get(0));
            for (int i = 1; i < lines.size(); i++) LOGGER.warn("{}", lines.get(i));
        } catch (RuntimeException ex) {
            LOGGER.warn("Monetera goods audit failed", ex);
        }
    }

    private static volatile GoodsCatalog goodsCatalog = GoodsCatalog.createDefault();
    private static volatile VillageLevelTable levelTable = VillageLevelTable.DEFAULT;
    private static volatile WorkplaceCatalog workplaceCatalog = WorkplaceCatalog.createDefault();
    private static volatile DemandGenerator demandGenerator = new DemandGenerator(goodsCatalog, config);

    // Retained datapack entries so `/mnera reload` never wipes active datapack overlays
    private static final Map<String, String> lastDatapackEntries = new LinkedHashMap<>();
    private static Map<String, String> stagingDatapackEntries;

    // Post-reload callbacks (e.g. broadcasting S2C catalog sync to online players)
    private static final List<Runnable> postReloadHooks = new CopyOnWriteArrayList<>();

    // Dedicated-server S2C client mirror (never mutates singleplayer server registries)
    private static volatile GoodsCatalog syncedClientGoods;
    private static volatile MintRecipeRegistry syncedClientMintRecipes;
    private static volatile GoodsCategoryRegistry syncedClientCategories;
    private static volatile LegalTenderRegistry syncedClientLegalTenders;
    private static volatile List<MacroMarketEvent> syncedClientActiveEvents = List.of();
    private static volatile boolean hasClientSync = false;

    private MneraDataLoader() {
    }

    /** Loads external configs on startup and registers the server datapack reload listener. */
    public static void install(IEventBus gameBus) {
        reloadExternalConfigsOnly();
        MneraNative.registerReloadListener(
                gameBus,
                MneraDataLoader::beginDatapackReload,
                MneraDataLoader::acceptDatapackJson,
                MneraDataLoader::finishDatapackReload
        );
    }

    /** Registers a callback invoked after every datapack or {@code /mnera reload} rebuild. */
    public static void registerPostReloadHook(Runnable hook) {
        if (hook != null) {
            postReloadHooks.add(hook);
        }
    }

    /** Returns the active configuration loaded from {@code config/mnera/general.json}. */
    public static MneraConfig config() {
        return config;
    }

    /** Returns the active Minting Machine recipe registry. */
    public static MintRecipeRegistry mintRecipes() {
        return mintRecipes;
    }

    /** Returns the active village trade goods catalog. */
    public static GoodsCatalog goodsCatalog() {
        return goodsCatalog;
    }

    /** Returns the active village progression table. */
    public static VillageLevelTable levelTable() {
        return levelTable;
    }

    /** Returns the active aided villager workplace catalog (built-in + datapack + external + modded). */
    public static WorkplaceCatalog workplaceCatalog() {
        return workplaceCatalog;
    }

    /** Returns the active demand generator bound to current catalog &amp; config. */
    public static DemandGenerator demandGenerator() {
        return demandGenerator;
    }

    /**
     * Reloads {@code config/mnera/*.json} immediately (startup or {@code /mnera reload})
     * while preserving all currently loaded datapack layers underneath external config overrides.
     */
    public static synchronized void reloadExternalConfigsOnly() {
        rebuildAllFromLayers(new LinkedHashMap<>(lastDatapackEntries));
    }

    private static synchronized void beginDatapackReload() {
        stagingDatapackEntries = new LinkedHashMap<>();
    }

    private static synchronized void acceptDatapackJson(String key, String json) {
        if (stagingDatapackEntries == null) {
            stagingDatapackEntries = new LinkedHashMap<>();
        }
        if (key != null && json != null) {
            stagingDatapackEntries.put(key, json);
        }
    }

    private static synchronized void finishDatapackReload() {
        lastDatapackEntries.clear();
        if (stagingDatapackEntries != null) {
            lastDatapackEntries.putAll(stagingDatapackEntries);
            stagingDatapackEntries = null;
        }
        rebuildAllFromLayers(new LinkedHashMap<>(lastDatapackEntries));
    }

    private static synchronized void rebuildAllFromLayers(Map<String, String> datapackEntries) {
        Path configDir = configDirectory();
        try {
            config = MneraConfig.loadOrCreate(configDir.resolve("general.json"));
        } catch (IOException ex) {
            LOGGER.warn("Failed to load config/mnera/general.json, using defaults: {}", ex.getMessage());
            config = MneraConfig.defaults();
        }

        // Layer 1 + 2: reset reloadable layers while keeping built-ins & SPI providers intact
        MoneteraApi.clearReloadableDatapackLayers();
        NegotiationRequirementRegistry.global().registerBuiltInDefaults(config);

        MintRecipeRegistry recipes = MintRecipeRegistry.createDefault();
        GoodsCatalog goods = GoodsCatalog.createDefault(MneraNative::isModLoaded)
                .setItemTagResolver(MneraNative::itemTradeTags);
        WorkplaceCatalog workplaces = WorkplaceCatalog.createDefault();
        VillageLevelTable levels = VillageLevelTable.DEFAULT;
        List<Map.Entry<String, String>> seasonOverlays = new ArrayList<>();

        // Layer 3: Datapack overlays applied in deterministic dependency order
        Map<String, List<Map.Entry<String, String>>> byCategory = new LinkedHashMap<>();
        for (String cat : ORDERED_CATEGORIES) {
            byCategory.put(cat, new ArrayList<>());
        }
        for (Map.Entry<String, String> entry : datapackEntries.entrySet()) {
            String key = entry.getKey();
            int sep = key.indexOf('|');
            String category = sep >= 0 ? key.substring(0, sep) : "";
            List<Map.Entry<String, String>> bucket = byCategory.get(category);
            if (bucket != null) {
                bucket.add(entry);
            }
        }

        for (String category : ORDERED_CATEGORIES) {
            for (Map.Entry<String, String> entry : byCategory.get(category)) {
                String id = entry.getKey();
                String source = id.substring(id.indexOf('|') + 1);
                String json = entry.getValue();
                try {
                    switch (category) {
                        case "legal_tenders" -> LegalTenderRegistry.global().mergeFromJson(json, false);
                        case "categories" -> GoodsCategoryRegistry.global().mergeFromJson(json, false);
                        case "precursors" -> MintArbitrageRegistry.global().mergeFromJson(json, false);
                        case "milestones" -> MilestoneRegistry.global().mergeFromJson(json, false);
                        case "market_events" -> MacroEventRegistry.global().mergeFromJson(json, false);
                        case "negotiation" -> NegotiationRequirementRegistry.global().mergeFromJson(json, false);
                        case "upgrades" -> HubUpgradeRegistry.global().mergeFromJson(json, false);
                        case "fuels" -> FuelRegistry.global().mergeFromJson(json, false);
                        case "tag_goods" -> TagGoodsRegistry.global().mergeFromJson(json, false, source);
                        case "mint_recipes" -> recipes.mergeFromJson(json);
                        case "goods" -> goods.mergeFromJson(json, source);
                        case "seasons" -> seasonOverlays.add(entry);
                        case "levels" -> levels = levels.mergeFromJson(json);
                        case "workplaces" -> workplaces.mergeFromJson(json);
                        default -> {
                        }
                    }
                } catch (Exception ex) {
                    LOGGER.warn("Failed to parse Monetera datapack JSON {} ({}): {}", id, category, ex.getMessage());
                }
            }
        }

        for (var overlay : seasonOverlays) {
            try {
                goods.mergeSeasonsOverlayJson(overlay.getValue(), overlay.getKey().substring(overlay.getKey().indexOf('|') + 1));
            } catch (Exception ex) {
                LOGGER.warn("Failed to apply Monetera season overlay: {}", ex.getMessage());
            }
        }

        // Layer 4: External config overrides (highest precedence)
        levels = applyExternalOverrides(configDir, recipes, goods, workplaces, levels);
        mergeModdedProfessions(workplaces, config);

        VillageLevelTable.setActive(levels);
        mintRecipes = recipes;
        goodsCatalog = goods;
        auditPending = true;
        levelTable = levels;
        workplaceCatalog = workplaces;
        demandGenerator = new DemandGenerator(goodsCatalog, config, levels);

        MacroEconomyEngine.setActiveMintRecipeRegistry(mintRecipes, MneraNative::itemIdHasTag);
        MacroEconomyEngine.setActiveGoodsCatalog(goodsCatalog);
        MacroEconomyEngine.setActiveMintArbitrageRegistry(MintArbitrageRegistry.global());
        MheraSoftBridge.invalidateWorkshopRecipeCache();

        LOGGER.info(
                "Loaded Monetera data: {} legacy mint valuation entries (bank blanks only), {} trade goods, {} legal tenders, {} categories, {} levels, {} available workplaces, disableMheraMetalFormerCoinRecipe={}",
                mintRecipes.allRecipes().size(),
                goodsCatalog.allGoods().size(),
                LegalTenderRegistry.global().allTenders().size(),
                GoodsCategoryRegistry.global().allCategories().size(),
                levelTable.maxLevel(),
                workplaceCatalog.getAvailableWorkplaces(MneraNative::blockExists).size(),
                config.disableMheraMetalFormerCoinRecipe()
        );

        for (Runnable hook : postReloadHooks) {
            try {
                hook.run();
            } catch (Exception ex) {
                LOGGER.warn("Monetera post-reload hook failed: {}", ex.getMessage());
            }
        }
    }

    private static VillageLevelTable applyExternalOverrides(
            Path configDir,
            MintRecipeRegistry recipes,
            GoodsCatalog goods,
            WorkplaceCatalog workplaces,
            VillageLevelTable levels
    ) {
        mergeOptionalExternalJson(configDir.resolve("custom_legal_tenders.json"),
                json -> LegalTenderRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_categories.json"),
                json -> GoodsCategoryRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_precursors.json"),
                json -> MintArbitrageRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_milestones.json"),
                json -> MilestoneRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_market_events.json"),
                json -> MacroEventRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_negotiation.json"),
                json -> NegotiationRequirementRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_upgrades.json"),
                json -> HubUpgradeRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_fuels.json"),
                json -> FuelRegistry.global().mergeFromJson(json, true));
        mergeOptionalExternalJson(configDir.resolve("custom_tag_goods.json"),
                json -> TagGoodsRegistry.global().mergeFromJson(json, true));

        Path customLevels = configDir.resolve("custom_levels.json");
        if (Files.exists(customLevels)) {
            try {
                levels = levels.mergeFromJson(Files.readString(customLevels, StandardCharsets.UTF_8));
            } catch (Exception ex) {
                LOGGER.warn("Failed to load {}: {}", customLevels.getFileName(), ex.getMessage());
            }
        }

        try {
            recipes.loadExternalConfig(configDir.resolve("custom_mint_recipes.json"), true);
        } catch (Exception ex) {
            LOGGER.warn("Failed to load config/mnera/custom_mint_recipes.json: {}", ex.getMessage());
        }
        try {
            goods.loadExternalConfig(configDir.resolve("custom_goods.json"), true);
        } catch (Exception ex) {
            LOGGER.warn("Failed to load config/mnera/custom_goods.json: {}", ex.getMessage());
        }
        try {
            workplaces.loadExternalConfig(configDir.resolve("custom_workplaces.json"), true);
        } catch (Exception ex) {
            LOGGER.warn("Failed to load config/mnera/custom_workplaces.json: {}", ex.getMessage());
        }
        return levels;
    }

    @FunctionalInterface
    private interface JsonConsumer {
        void accept(String json) throws Exception;
    }

    private static void mergeOptionalExternalJson(Path path, JsonConsumer consumer) {
        if (!Files.exists(path)) {
            return;
        }
        try {
            consumer.accept(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            LOGGER.warn("Failed to load config/mnera/{}: {}", path.getFileName(), ex.getMessage());
        }
    }

    private static void mergeModdedProfessions(WorkplaceCatalog workplaces, MneraConfig cfg) {
        workplaces.clearDynamicModdedProfessions();
        if (cfg == null || !cfg.enableModdedProfessions()) {
            return;
        }
        for (DiscoveredProfession dp : MneraNative.discoverModdedProfessions()) {
            workplaces.registerModdedProfession(
                    dp.professionId(),
                    dp.workstationBlockId(),
                    dp.displayNameFallback(),
                    cfg
            );
        }
    }

    // ---- Multiplayer S2C Catalog Sync ----

    /**
     * Serializes active server-side goods, mint recipes, categories, legal tenders, and active
     * macro market events into a compact JSON payload for S2C client synchronization.
     */
    public static String buildCatalogSyncJson(long currentTick) {
        return buildCatalogSyncJson(currentTick, List.of());
    }

    /** Builds the catalog with the active events of the requesting server's overworld. */
    public static String buildCatalogSyncJson(long currentTick, List<MacroMarketEvent> activeEvents) {
        Map<String, Object> root = new LinkedHashMap<>();

        List<Map<String, Object>> tenderMaps = new ArrayList<>();
        for (LegalTenderSpec spec : LegalTenderRegistry.global().allTenders()) {
            tenderMaps.add(spec.toDataMap());
        }
        root.put("legal_tenders", tenderMaps);

        List<Map<String, Object>> catMaps = new ArrayList<>();
        for (CategorySpec cat : GoodsCategoryRegistry.global().allCategories()) {
            catMaps.add(cat.toDataMap());
        }
        root.put("categories", catMaps);

        List<Map<String, Object>> recipeMaps = new ArrayList<>();
        for (MintRecipe r : mintRecipes.allRecipes()) {
            recipeMaps.add(r.toDataMap());
        }
        root.put("mint_recipes", recipeMaps);

        List<Map<String, Object>> goodMaps = new ArrayList<>();
        for (TradeGood g : goodsCatalog.allGoods()) {
            goodMaps.add(g.toDataMap());
        }
        root.put("goods", goodMaps);

        List<Map<String, Object>> eventMaps = new ArrayList<>();
        for (MacroMarketEvent ev : activeEvents) {
            eventMaps.add(ev.toDataMap());
        }
        root.put("active_market_events", eventMaps);

        return JsonLite.toJson(root);
    }

    /**
     * Applies an S2C catalog snapshot received from the server into isolated client-side mirrors
     * without mutating local server registries.
     */
    public static void applyClientCatalogSync(String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            Map<String, Object> root = JsonLite.parseObject(json);

            LegalTenderRegistry clientTenders = new LegalTenderRegistry();
            List<Object> rawTenders = JsonLite.asArray(root.get("legal_tenders"));
            if (rawTenders != null) {
                for (Object elem : rawTenders) {
                    Map<String, Object> m = JsonLite.asObject(elem);
                    if (m != null) {
                        clientTenders.register(LegalTenderSpec.fromDataMap(m));
                    }
                }
            } else {
                clientTenders.registerBuiltInDefaults();
            }

            GoodsCategoryRegistry clientCats = new GoodsCategoryRegistry();
            List<Object> rawCats = JsonLite.asArray(root.get("categories"));
            if (rawCats != null) {
                for (Object elem : rawCats) {
                    Map<String, Object> m = JsonLite.asObject(elem);
                    if (m != null) {
                        clientCats.register(CategorySpec.fromDataMap(m));
                    }
                }
            } else {
                clientCats.registerBuiltInDefaults();
            }

            MintRecipeRegistry clientRecipes = new MintRecipeRegistry();
            List<Object> rawRecipes = JsonLite.asArray(root.get("mint_recipes"));
            if (rawRecipes != null) {
                for (Object elem : rawRecipes) {
                    Map<String, Object> m = JsonLite.asObject(elem);
                    if (m != null) {
                        clientRecipes.register(MintRecipe.fromDataMap(m));
                    }
                }
            } else {
                clientRecipes = MintRecipeRegistry.createDefault();
            }

            GoodsCatalog clientGoods = new GoodsCatalog().setItemTagResolver(MneraNative::itemTradeTags);
            List<Object> rawGoods = JsonLite.asArray(root.get("goods"));
            if (rawGoods != null) {
                for (Object elem : rawGoods) {
                    Map<String, Object> m = JsonLite.asObject(elem);
                    if (m != null) {
                        clientGoods.register(TradeGood.fromDataMap(m));
                    }
                }
            } else {
                clientGoods = GoodsCatalog.createDefault();
            }

            List<MacroMarketEvent> clientEvents = new ArrayList<>();
            List<Object> rawEvents = JsonLite.asArray(root.get("active_market_events"));
            if (rawEvents != null) {
                for (Object elem : rawEvents) {
                    Map<String, Object> m = JsonLite.asObject(elem);
                    if (m != null) {
                        clientEvents.add(MacroMarketEvent.fromDataMap(m));
                    }
                }
            }

            syncedClientLegalTenders = clientTenders;
            syncedClientCategories = clientCats;
            syncedClientMintRecipes = clientRecipes;
            syncedClientGoods = clientGoods;
            syncedClientActiveEvents = Collections.unmodifiableList(clientEvents);
            hasClientSync = true;
            LOGGER.debug(
                    "Applied S2C Monetera catalog sync: {} goods, {} legacy mint valuation entries (bank blanks only), {} tenders, {} active events",
                    clientGoods.allGoods().size(),
                    clientRecipes.allRecipes().size(),
                    clientTenders.allTenders().size(),
                    clientEvents.size()
            );
        } catch (Exception ex) {
            LOGGER.warn("Failed to apply S2C Monetera catalog sync: {}", ex.getMessage());
        }
    }

    /** Clears the dedicated-server S2C client mirror upon disconnecting from a world/server. */
    public static void clearClientCatalogSync() {
        hasClientSync = false;
        syncedClientGoods = null;
        syncedClientMintRecipes = null;
        syncedClientCategories = null;
        syncedClientLegalTenders = null;
        syncedClientActiveEvents = List.of();
    }

    /** Returns the client-synced goods catalog when connected to a server, or the local catalog. */
    public static GoodsCatalog clientGoodsCatalog() {
        GoodsCatalog synced = syncedClientGoods;
        return (hasClientSync && synced != null) ? synced : goodsCatalog;
    }

    /** Returns the client-synced mint recipe registry when connected, or the local registry. */
    public static MintRecipeRegistry clientMintRecipes() {
        MintRecipeRegistry synced = syncedClientMintRecipes;
        return (hasClientSync && synced != null) ? synced : mintRecipes;
    }

    /** Returns the client-synced category registry when connected, or the global registry. */
    public static GoodsCategoryRegistry clientCategories() {
        GoodsCategoryRegistry synced = syncedClientCategories;
        return (hasClientSync && synced != null) ? synced : GoodsCategoryRegistry.global();
    }

    /** Returns the client-synced legal tender registry when connected, or the global registry. */
    public static LegalTenderRegistry clientLegalTenders() {
        LegalTenderRegistry synced = syncedClientLegalTenders;
        return (hasClientSync && synced != null) ? synced : LegalTenderRegistry.global();
    }

    /** Returns active macro market events received from the server (or local global events). */
    public static List<MacroMarketEvent> clientActiveMarketEvents() {
        return hasClientSync ? syncedClientActiveEvents : List.of();
    }

    private static Path configDirectory() {
        return FMLPaths.CONFIGDIR.get().resolve("mnera");
    }
}
