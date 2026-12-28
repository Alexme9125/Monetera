package com.monetera.mnera.forge.data;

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
import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.GoodsDiagnostics;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MintRecipeRegistry;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.util.MneraVillagerHelpers;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.WorkplaceCatalog;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Central runtime holder and datapack reload listener for Monetera 4.0.0's strict 4-layer
 * precedence hierarchy: {@code built-in < SPI/API < datapack < config}.
 *
 * <p>Loads all 14 datapack categories ({@code categories}, {@code legal_tenders},
 * {@code mint_recipes}, {@code goods}, {@code tag_goods}, {@code seasons}, {@code precursors},
 * {@code milestones}, {@code market_events}, {@code negotiation}, {@code upgrades}, {@code fuels},
 * {@code levels}, {@code workplaces}), caches the last prepared datapack payload so
 * {@code /mnera reload} cleanly clears and replays all layers without wiping datapack presets or
 * accumulating stale entries, invalidates Machinera's workshop cache, and triggers S2C catalog
 * sync to online clients.
 */
public final class MneraRuntimeData {

    private static final Logger LOGGER = LoggerFactory.getLogger("mnera");

    private static volatile MneraConfig config = MneraConfig.defaults();
    private static volatile MintRecipeRegistry mintRecipes = MintRecipeRegistry.createDefault();
    private static volatile boolean auditPending;

    /** Rebuilds a read-only snapshot with the current server's item tags. */
    public static GoodsDiagnostics diagnostics() {
        return new GoodsDiagnostics(goodsCatalog, MneraIds::itemExists, net.minecraftforge.fml.ModList.get()::isLoaded,
                MneraIds::findFirstItemIdForTag, MneraIds::findAllItemIdsForTag, true);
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
    private static volatile PreparedPayload lastDatapackPayload = PreparedPayload.EMPTY;
    @Nullable
    private static volatile Consumer<MinecraftServer> catalogSyncBroadcaster;

    // Isolated client-side S2C mirror so dedicated-server clients match server datapacks/configs
    // without mutating integrated singleplayer server registries.
    @Nullable
    private static volatile GoodsCatalog syncedClientGoods;
    @Nullable
    private static volatile MintRecipeRegistry syncedClientMintRecipes;
    @Nullable
    private static volatile GoodsCategoryRegistry syncedClientCategories;
    @Nullable
    private static volatile LegalTenderRegistry syncedClientLegalTenders;
    private static volatile List<MacroMarketEvent> syncedClientActiveEvents = List.of();
    private static volatile boolean hasClientSync = false;

    private MneraRuntimeData() {
    }

    /** Installs the S2C catalog sync broadcaster called after datapack/config reloads. */
    public static void setCatalogSyncBroadcaster(@Nullable Consumer<MinecraftServer> broadcaster) {
        catalogSyncBroadcaster = broadcaster;
    }

    /** Returns the active configuration snapshot. */
    public static MneraConfig config() {
        return config;
    }

    /** Returns the active minting recipe registry. */
    public static MintRecipeRegistry mintRecipes() {
        return mintRecipes;
    }

    /** Returns the active trade goods catalog. */
    public static GoodsCatalog goodsCatalog() {
        return goodsCatalog;
    }

    /** Returns the active village level progression table. */
    public static VillageLevelTable levelTable() {
        return levelTable;
    }

    /** Returns the active aided villager workplace catalog. */
    public static WorkplaceCatalog workplaceCatalog() {
        return workplaceCatalog;
    }

    /** Creates a {@link DemandGenerator} bound to the current catalog, config, and level table. */
    public static DemandGenerator demandGenerator() {
        return new DemandGenerator(goodsCatalog, config, levelTable);
    }

    /** Returns the {@code config/mnera/} directory path. */
    public static Path configDir() {
        return FMLPaths.CONFIGDIR.get().resolve("mnera");
    }

    /** Loads external config files on startup (Layer 4 over built-in + SPI), generating starter templates. */
    public static void bootstrapExternalConfig() {
        rebuildAllLayers(PreparedPayload.EMPTY, false);
    }

    /** Scans live Forge registries for third-party modded villager professions and merges them into the catalog. */
    public static void refreshModdedProfessions() {
        mergeDiscoveredModdedProfessions(workplaceCatalog, config);
    }

    /**
     * Cleanly reloads external {@code config/mnera/*.json} overrides while preserving SPI and
     * replaying the last loaded datapack payload strictly in {@code built-in < SPI < datapack < config}
     * order (zero stale accumulation, zero wiped datapacks).
     */
    public static void reloadExternalConfigOnly() {
        rebuildAllLayers(lastDatapackPayload, true);
    }

    /**
     * Serializes active server-side legal tenders, categories, mint recipes, trade goods, and
     * active macro market events into a single JSON snapshot for S2C synchronization.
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
     * Applies a server-pushed S2C catalog snapshot into isolated client-side mirrors without
     * mutating integrated singleplayer server registries.
     */
    public static synchronized void applyClientCatalogSync(String json) {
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

            GoodsCatalog clientGoods = new GoodsCatalog().setItemTagResolver(MneraIds::itemTradeTags);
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
        } catch (Exception e) {
            LOGGER.warn("Failed to apply S2C Monetera catalog sync: {}", e.getMessage());
        }
    }

    /** Clears the dedicated-server S2C client mirror upon disconnecting from a server/world. */
    public static synchronized void clearClientCatalogSync() {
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

    /** Returns the client-synced mint recipe registry when connected to a server, or the local registry. */
    public static MintRecipeRegistry clientMintRecipes() {
        MintRecipeRegistry synced = syncedClientMintRecipes;
        return (hasClientSync && synced != null) ? synced : mintRecipes;
    }

    /** Returns the client-synced category registry when connected to a server, or the global registry. */
    public static GoodsCategoryRegistry clientCategories() {
        GoodsCategoryRegistry synced = syncedClientCategories;
        return (hasClientSync && synced != null) ? synced : GoodsCategoryRegistry.global();
    }

    /** Returns the client-synced legal tender registry when connected to a server, or the global registry. */
    public static LegalTenderRegistry clientLegalTenders() {
        LegalTenderRegistry synced = syncedClientLegalTenders;
        return (hasClientSync && synced != null) ? synced : LegalTenderRegistry.global();
    }

    /** Returns active macro market events synced from the server (or local global events). */
    public static List<MacroMarketEvent> clientActiveMarketEvents() {
        return hasClientSync ? syncedClientActiveEvents : List.of();
    }

    private static synchronized void rebuildAllLayers(PreparedPayload payload, boolean broadcastToClients) {
        PreparedPayload effectivePayload = payload == null ? PreparedPayload.EMPTY : payload;
        Path dir = configDir();

        // 1. Load general config first so NegotiationRequirementRegistry built-in defaults align with config
        try {
            config = MneraConfig.loadOrCreate(dir.resolve("general.json"));
        } catch (Exception e) {
            LOGGER.warn("Failed to load config/mnera/general.json, keeping previous/defaults: {}", e.getMessage());
            if (config == null) {
                config = MneraConfig.defaults();
            }
        }

        // 2. Clear all reloadable datapack/config layers (built-in + SPI layers stay intact!)
        MoneteraApi.clearReloadableDatapackLayers();
        NegotiationRequirementRegistry.global().registerBuiltInDefaults(config);

        // 3. Apply Layer 3 (datapack) in dependency order (categories & legal_tenders BEFORE mint/goods!)
        applyJsonEntries(effectivePayload.categoryFiles(), "categories",
                json -> GoodsCategoryRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.legalTenderFiles(), "legal_tenders",
                json -> LegalTenderRegistry.global().mergeFromJson(json, false));

        MintRecipeRegistry freshMint = MintRecipeRegistry.createDefault();
        applyJsonEntries(effectivePayload.mintRecipeFiles(), "mint_recipes", freshMint::mergeFromJson);

        GoodsCatalog freshGoods = GoodsCatalog.createDefault(net.minecraftforge.fml.ModList.get()::isLoaded)
                .setItemTagResolver(MneraIds::itemTradeTags);
        applyNamedEntries(effectivePayload.goodsFiles(), "goods", freshGoods::mergeFromJson);
        applyNamedEntries(effectivePayload.seasonFiles(), "seasons", freshGoods::mergeSeasonsOverlayJson);

        applyNamedEntries(effectivePayload.tagGoodsFiles(), "tag_goods",
                (json, source) -> TagGoodsRegistry.global().mergeFromJson(json, false, source));
        applyJsonEntries(effectivePayload.precursorFiles(), "precursors",
                json -> MintArbitrageRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.milestoneFiles(), "milestones",
                json -> MilestoneRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.marketEventFiles(), "market_events",
                json -> MacroEventRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.negotiationFiles(), "negotiation",
                json -> NegotiationRequirementRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.upgradeFiles(), "upgrades",
                json -> HubUpgradeRegistry.global().mergeFromJson(json, false));
        applyJsonEntries(effectivePayload.fuelFiles(), "fuels",
                json -> FuelRegistry.global().mergeFromJson(json, false));

        VillageLevelTable freshLevels = VillageLevelTable.DEFAULT;
        for (Map.Entry<ResourceLocation, String> entry : effectivePayload.levelFiles()) {
            try {
                freshLevels = freshLevels.mergeFromJson(entry.getValue());
            } catch (Exception e) {
                LOGGER.warn("Skipping invalid Mnera levels JSON {}: {}", entry.getKey(), e.getMessage());
            }
        }

        WorkplaceCatalog freshWorkplaces = WorkplaceCatalog.createDefault();
        applyJsonEntries(effectivePayload.workplaceFiles(), "workplaces", freshWorkplaces::mergeFromJson);

        // 4. Apply Layer 4 (external config overrides — highest precedence)
        freshLevels = loadExternalOverrides(dir, freshMint, freshGoods, freshWorkplaces, freshLevels);
        mergeDiscoveredModdedProfessions(freshWorkplaces, config);

        // 5. Commit active registries and bind cross-module hooks
        mintRecipes = freshMint;
        goodsCatalog = freshGoods;
        auditPending = true;
        levelTable = freshLevels;
        workplaceCatalog = freshWorkplaces;

        MoneteraApi.setVillageLevelTable(freshLevels);
        MacroEconomyEngine.setActiveMintRecipeRegistry(freshMint, MneraIds.ITEM_TAG_MATCHER);
        MacroEconomyEngine.setActiveGoodsCatalog(freshGoods);
        MacroEconomyEngine.setActiveMintArbitrageRegistry(MintArbitrageRegistry.global());
        MheraBridge.invalidateWorkshopRecipeCache();

        if (broadcastToClients) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            Consumer<MinecraftServer> broadcaster = catalogSyncBroadcaster;
            if (server != null && broadcaster != null) {
                broadcaster.accept(server);
            }
        }
    }

    private static void applyJsonEntries(
            List<Map.Entry<ResourceLocation, String>> entries,
            String label,
            Consumer<String> merger
    ) {
        applyNamedEntries(entries, label, (json, ignored) -> merger.accept(json));
    }

    private static void applyNamedEntries(List<Map.Entry<ResourceLocation, String>> entries, String label,
            java.util.function.BiConsumer<String, String> merger) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        for (Map.Entry<ResourceLocation, String> entry : entries) {
            try {
                merger.accept(entry.getValue(), entry.getKey().toString());
            } catch (Exception e) {
                LOGGER.warn("Skipping invalid Mnera {} JSON {}: {}", label, entry.getKey(), e.getMessage());
            }
        }
    }

    private static VillageLevelTable loadExternalOverrides(
            Path dir,
            MintRecipeRegistry targetMint,
            GoodsCatalog targetGoods,
            WorkplaceCatalog targetWorkplaces,
            VillageLevelTable currentLevels
    ) {
        // Optional Layer-4 overrides for open registries (loaded if present)
        loadOptionalConfigJson(dir.resolve("custom_categories.json"), "custom_categories.json",
                json -> GoodsCategoryRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_legal_tenders.json"), "custom_legal_tenders.json",
                json -> LegalTenderRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_tag_goods.json"), "custom_tag_goods.json",
                json -> TagGoodsRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_precursors.json"), "custom_precursors.json",
                json -> MintArbitrageRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_milestones.json"), "custom_milestones.json",
                json -> MilestoneRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_market_events.json"), "custom_market_events.json",
                json -> MacroEventRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_negotiation.json"), "custom_negotiation.json",
                json -> NegotiationRequirementRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_upgrades.json"), "custom_upgrades.json",
                json -> HubUpgradeRegistry.global().mergeFromJson(json, true));
        loadOptionalConfigJson(dir.resolve("custom_fuels.json"), "custom_fuels.json",
                json -> FuelRegistry.global().mergeFromJson(json, true));

        // Core starter config files (auto-created with clean templates if absent)
        try {
            targetMint.loadExternalConfig(dir.resolve("custom_mint_recipes.json"), true);
        } catch (Exception e) {
            LOGGER.warn("Failed to load config/mnera/custom_mint_recipes.json: {}", e.getMessage());
        }
        try {
            targetGoods.loadExternalConfig(dir.resolve("custom_goods.json"), true);
        } catch (Exception e) {
            LOGGER.warn("Failed to load config/mnera/custom_goods.json: {}", e.getMessage());
        }
        try {
            targetWorkplaces.loadExternalConfig(dir.resolve("custom_workplaces.json"), true);
        } catch (Exception e) {
            LOGGER.warn("Failed to load config/mnera/custom_workplaces.json: {}", e.getMessage());
        }

        VillageLevelTable resultLevels = currentLevels;
        Path customLevelsPath = dir.resolve("custom_levels.json");
        if (Files.isRegularFile(customLevelsPath)) {
            try {
                resultLevels = resultLevels.mergeFromJson(Files.readString(customLevelsPath, StandardCharsets.UTF_8));
            } catch (Exception e) {
                LOGGER.warn("Failed to load config/mnera/custom_levels.json: {}", e.getMessage());
            }
        }
        return resultLevels;
    }

    private static void loadOptionalConfigJson(Path path, String fileName, Consumer<String> merger) {
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            if (!text.isBlank()) {
                merger.accept(text);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load config/mnera/{}: {}", fileName, e.getMessage());
        }
    }

    private static void mergeDiscoveredModdedProfessions(WorkplaceCatalog catalog, MneraConfig cfg) {
        catalog.clearDynamicModdedProfessions();
        if (!cfg.enableModdedProfessions()) {
            return;
        }
        try {
            int added = 0;
            for (MneraVillagerHelpers.DiscoveredProfession dp : MneraVillagerHelpers.discoverModdedProfessions()) {
                if (catalog.registerModdedProfession(
                        dp.professionId(), dp.workstationBlockId(), dp.displayNameFallback(), cfg)) {
                    added++;
                }
            }
            if (added > 0) {
                LOGGER.info("Monetera discovered {} dynamic modded villager professions.", added);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to scan dynamic modded villager professions: {}", e.getMessage());
        }
    }

    /** Creates the Forge {@link SimplePreparableReloadListener} registered on {@code AddReloadListenerEvent}. */
    public static SimplePreparableReloadListener<PreparedPayload> createReloadListener() {
        return new ReloadListener();
    }

    /** Immutable prepared JSON payload collected asynchronously off the server tick thread. */
    public record PreparedPayload(
            List<Map.Entry<ResourceLocation, String>> categoryFiles,
            List<Map.Entry<ResourceLocation, String>> legalTenderFiles,
            List<Map.Entry<ResourceLocation, String>> mintRecipeFiles,
            List<Map.Entry<ResourceLocation, String>> goodsFiles,
            List<Map.Entry<ResourceLocation, String>> tagGoodsFiles,
            List<Map.Entry<ResourceLocation, String>> seasonFiles,
            List<Map.Entry<ResourceLocation, String>> precursorFiles,
            List<Map.Entry<ResourceLocation, String>> milestoneFiles,
            List<Map.Entry<ResourceLocation, String>> marketEventFiles,
            List<Map.Entry<ResourceLocation, String>> negotiationFiles,
            List<Map.Entry<ResourceLocation, String>> upgradeFiles,
            List<Map.Entry<ResourceLocation, String>> fuelFiles,
            List<Map.Entry<ResourceLocation, String>> levelFiles,
            List<Map.Entry<ResourceLocation, String>> workplaceFiles
    ) {
        public static final PreparedPayload EMPTY = new PreparedPayload(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );
    }

    private static final class ReloadListener extends SimplePreparableReloadListener<PreparedPayload> {

        @Override
        protected PreparedPayload prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            List<Map.Entry<ResourceLocation, String>> categoryFiles = collectDual(resourceManager, "categories");
            List<Map.Entry<ResourceLocation, String>> legalTenderFiles = collectDual(resourceManager, "legal_tenders");
            List<Map.Entry<ResourceLocation, String>> mintFiles = collectDual(resourceManager, "mint_recipes");
            List<Map.Entry<ResourceLocation, String>> goodsFiles = collectDual(resourceManager, "goods");
            List<Map.Entry<ResourceLocation, String>> tagGoodsFiles = collectDual(resourceManager, "tag_goods");
            List<Map.Entry<ResourceLocation, String>> seasonFiles = collectDual(resourceManager, "seasons");
            List<Map.Entry<ResourceLocation, String>> precursorFiles = collectDual(resourceManager, "precursors");
            List<Map.Entry<ResourceLocation, String>> milestoneFiles = collectDual(resourceManager, "milestones");
            List<Map.Entry<ResourceLocation, String>> marketEventFiles = collectDual(resourceManager, "market_events");
            List<Map.Entry<ResourceLocation, String>> negotiationFiles = collectDual(resourceManager, "negotiation");
            List<Map.Entry<ResourceLocation, String>> upgradeFiles = collectDual(resourceManager, "upgrades");
            List<Map.Entry<ResourceLocation, String>> fuelFiles = collectDual(resourceManager, "fuels");

            List<Map.Entry<ResourceLocation, String>> levelFiles = collectDual(resourceManager, "levels");
            collectSingleJson(resourceManager, "mnera/levels.json", levelFiles);

            List<Map.Entry<ResourceLocation, String>> workplaceFiles = collectDual(resourceManager, "workplaces");

            return new PreparedPayload(
                    categoryFiles, legalTenderFiles, mintFiles, goodsFiles, tagGoodsFiles,
                    seasonFiles, precursorFiles, milestoneFiles, marketEventFiles,
                    negotiationFiles, upgradeFiles, fuelFiles, levelFiles, workplaceFiles
            );
        }

        @Override
        protected void apply(PreparedPayload payload, ResourceManager resourceManager, ProfilerFiller profiler) {
            lastDatapackPayload = payload;
            rebuildAllLayers(payload, true);
            LOGGER.info(
                    "Monetera data reloaded: {} legacy mint valuation entries (bank blanks only), {} trade goods ({} tag rules), {} categories, "
                            + "{} legal tenders, {} village levels, {} workplaces, {} market event templates.",
                    mintRecipes.allRecipes().size(),
                    goodsCatalog.allGoods().size(),
                    TagGoodsRegistry.global().allRules().size(),
                    GoodsCategoryRegistry.global().allCategories().size(),
                    LegalTenderRegistry.global().allTenders().size(),
                    levelTable.allLevels().size(),
                    workplaceCatalog.allConfiguredWorkplaces().size(),
                    MacroEventRegistry.global().allTemplates().size()
            );
        }

        private static List<Map.Entry<ResourceLocation, String>> collectDual(
                ResourceManager manager, String folderName
        ) {
            List<Map.Entry<ResourceLocation, String>> out = new ArrayList<>();
            collectJson(manager, folderName, out);
            collectJson(manager, "mnera/" + folderName, out);
            return out;
        }

        private static void collectJson(
                ResourceManager manager,
                String folder,
                List<Map.Entry<ResourceLocation, String>> out
        ) {
            Map<ResourceLocation, Resource> found = manager.listResources(
                    folder, rl -> rl.getPath().endsWith(".json")
            );
            List<ResourceLocation> sortedKeys = new ArrayList<>(found.keySet());
            sortedKeys.sort(Comparator.comparing(ResourceLocation::toString));
            for (ResourceLocation rl : sortedKeys) {
                // Only load files under mnera namespace for bare folder names
                if (!folder.startsWith("mnera/") && !"mnera".equals(rl.getNamespace())) {
                    continue;
                }
                String text = readResource(found.get(rl));
                if (text != null) {
                    out.add(Map.entry(rl, text));
                }
            }
        }

        private static void collectSingleJson(
                ResourceManager manager,
                String pathSuffix,
                List<Map.Entry<ResourceLocation, String>> out
        ) {
            Map<ResourceLocation, Resource> found = manager.listResources(
                    "mnera", rl -> rl.getPath().equals(pathSuffix)
            );
            for (Map.Entry<ResourceLocation, Resource> entry : found.entrySet()) {
                String text = readResource(entry.getValue());
                if (text != null) {
                    out.add(Map.entry(entry.getKey(), text));
                }
            }
        }

        private static String readResource(Resource resource) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(resource.open(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                return sb.toString();
            } catch (IOException e) {
                LOGGER.warn("Failed to read Monetera datapack resource: {}", e.getMessage());
                return null;
            }
        }
    }
}
