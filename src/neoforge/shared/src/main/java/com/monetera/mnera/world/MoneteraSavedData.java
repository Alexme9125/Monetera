package com.monetera.mnera.world;

import com.monetera.mnera.api.currency.MintArbitrageRegistry;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.api.market.PricingPipeline;
import com.monetera.mnera.api.peripheral.CommercialPeripheralApi;
import com.monetera.mnera.api.peripheral.DefaultCommercialPeripheralApi;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.platform.MneraSavedDataBase;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.MayorState;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.SpawnMarker;
import com.monetera.mnera.village.SupplyCycleClock;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.MintOrders;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import com.monetera.mnera.village.WorldBlockPlacement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Single Overworld-scoped {@link net.minecraft.world.level.saveddata.SavedData} persisting:
 * <ul>
 *   <li>{@link BankAccountManager} (Personal & Guild/Company accounts + 32-entry logs)</li>
 *   <li>{@link MacroEconomyEngine} (Money supply, goods circulation, CPI, 48-point history)</li>
 *   <li>{@link IndustrialTier.Tracker} (Player/Company industrial progression)</li>
 *   <li>All tracked {@link VillageRecord}s (including 1,000-slot warehouses & construction queues)</li>
 *   <li>Chunk-indexed {@code PlayerPlacedBlockTracker} preventing village expansion from overwriting player builds</li>
 * </ul>
 */
public final class MoneteraSavedData extends MneraSavedDataBase {

    private static final Logger LOGGER = LoggerFactory.getLogger(MoneteraSavedData.class);

    private BankAccountManager bank = new BankAccountManager();
    private MacroEconomyEngine economy = new MacroEconomyEngine(MneraDataLoader.config());
    private IndustrialTier.Tracker industrialTiers = new IndustrialTier.Tracker();
    private final Map<UUID, VillageRecord> villages = new LinkedHashMap<>();
    private final Map<String, Map<Long, Set<Long>>> playerPlacedByDimension = new HashMap<>();
    private long lastUpkeepDay = -1L;
    private transient LedgerService ledgerService;

    private final HolderLookup.Provider registries;

    public MoneteraSavedData() {
        this(null);
    }

    /** Captures the world's registry access for native warehouse stack decoding. */
    public MoneteraSavedData(HolderLookup.Provider registries) {
        this.registries = registries;
    }

    public BankAccountManager bank() {
        return bank;
    }

    public MacroEconomyEngine economy() {
        economy.setConfig(MneraDataLoader.config());
        economy.setLevelTable(VillageLevelTable.active());
        economy.setGoodsCatalog(MneraDataLoader.goodsCatalog());
        economy.setMintRecipeRegistry(MneraDataLoader.mintRecipes(), MneraNative::itemIdHasTag);
        economy.setMintArbitrageRegistry(MintArbitrageRegistry.global());
        economy.setPricingPipeline(PricingPipeline.global());
        economy.setEventBus(EconomyEventBus.global());
        return economy;
    }

    /** Returns the strong-conservation {@link LedgerService} bound to live bank, economy, and villages. */
    public LedgerService ledgerService() {
        if (ledgerService == null) {
            ledgerService = new LedgerService(bank, economy(), VillageAccountAdapter.fromMap(villages));
        }
        return ledgerService;
    }

    /** Returns a read/write {@link CommercialPeripheralApi} facade for Computera / addon peripherals. */
    public CommercialPeripheralApi peripheralApi() {
        return new DefaultCommercialPeripheralApi(
                economy(),
                MneraDataLoader.goodsCatalog(),
                bank,
                ledgerService(),
                () -> villages,
                null
        );
    }

    /** Re-synchronizes bank/custom/village totals and partnered village count into {@link MacroEconomyEngine}. */
    public void syncMacroAccountTotals() {
        long villageTotal = 0L;
        int partnered = 0;
        double capacity = 0;
        for (VillageRecord v : villages.values()) {
            if (v.isPartnered()) {
                partnered++;
                capacity += Math.max(1_000.0, MacroEconomyEngine.targetVillageReserve(v.getLevel()));
            }
            long bal = v.getVillageBalance();
            villageTotal = Long.MAX_VALUE - villageTotal < bal ? Long.MAX_VALUE : villageTotal + bal;
        }
        economy().syncAccountTotals(bank.getTotalCombinedBalance(), villageTotal, Math.max(1, partnered));
        economy().setMarketCapacity(Math.max(1_000, capacity));
    }

    public IndustrialTier.Tracker industrialTiers() {
        return industrialTiers;
    }

    public Map<UUID, VillageRecord> villagesMap() {
        return villages;
    }

    public Collection<VillageRecord> allVillages() {
        return Collections.unmodifiableCollection(villages.values());
    }

    public Optional<VillageRecord> getVillage(UUID villageId) {
        return villageId == null ? Optional.empty() : Optional.ofNullable(villages.get(villageId));
    }

    public void putVillage(VillageRecord village) {
        village.finance().bind(villages::get);
        village.setDeliveryMatcher(order -> MneraWorldManager.buildOrderSlotMatcher(order, registries));
        villages.put(village.getVillageId(), village);
        setDirty();
    }

    public long lastUpkeepDay() {
        return lastUpkeepDay;
    }

    public void setLastUpkeepDay(long day) {
        this.lastUpkeepDay = day;
        setDirty();
    }

    // --- PlayerPlacedBlockTracker (chunk-indexed) ---

    private static final int MAX_NBT_STRING_CHUNK = 24_000;

    private static long packChunkKey(int cx, int cz) {
        return (((long) cx) & 0xFFFFFFFFL) | ((((long) cz) & 0xFFFFFFFFL) << 32);
    }

    /** Keep placements made before a village or relocated hub is discovered, too. */
    public void recordPlayerPlaced(String dimensionId, BlockPos pos) {
        long chunkKey = packChunkKey(pos.getX() >> 4, pos.getZ() >> 4);
        boolean added = playerPlacedByDimension
                .computeIfAbsent(dimensionId, ignored -> new HashMap<>())
                .computeIfAbsent(chunkKey, ignored -> new HashSet<>())
                .add(pos.asLong());
        if (added) {
            setDirty();
        }
    }

    /** Clears {@code pos} from player-placed tracking when broken. */
    public void removePlayerPlaced(String dimensionId, BlockPos pos) {
        Map<Long, Set<Long>> byChunk = playerPlacedByDimension.get(dimensionId);
        if (byChunk == null) {
            return;
        }
        long chunkKey = packChunkKey(pos.getX() >> 4, pos.getZ() >> 4);
        Set<Long> positions = byChunk.get(chunkKey);
        if (positions != null && positions.remove(pos.asLong())) {
            if (positions.isEmpty()) {
                byChunk.remove(chunkKey);
            }
            setDirty();
        }
    }

    /** Returns {@code true} if a player placed a block at {@code (x, y, z)} in {@code dimensionId}. */
    public boolean isPlayerPlaced(String dimensionId, int x, int y, int z) {
        Map<Long, Set<Long>> byChunk = playerPlacedByDimension.get(dimensionId);
        if (byChunk == null) {
            return false;
        }
        Set<Long> positions = byChunk.get(packChunkKey(x >> 4, z >> 4));
        return positions != null && positions.contains(BlockPos.asLong(x, y, z));
    }

    // --- NBT Serialization ---

    @Override
    public CompoundTag saveToTag(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        putLargeString(root, "bank_json", bank.toJson());
        putLargeString(root, "economy_json", economy.toJson());
        putLargeString(root, "tiers_json", JsonLite.toJson(industrialTiers.toDataMap()));
        putLargeString(root, "active_market_events_json", JsonLite.toJson(economy.macroEventRegistry().toActiveEventsDataList()));
        root.putLong("last_upkeep_day", lastUpkeepDay);

        ListTag villageList = new ListTag();
        for (VillageRecord v : villages.values()) {
            villageList.add(saveVillage(v));
        }
        root.put("villages", villageList);

        ListTag dimList = new ListTag();
        for (Map.Entry<String, Map<Long, Set<Long>>> dimEntry : playerPlacedByDimension.entrySet()) {
            CompoundTag dimTag = new CompoundTag();
            dimTag.putString("dim", dimEntry.getKey());
            ListTag chunkList = new ListTag();
            for (Map.Entry<Long, Set<Long>> cEntry : dimEntry.getValue().entrySet()) {
                if (cEntry.getValue().isEmpty()) {
                    continue;
                }
                CompoundTag cTag = new CompoundTag();
                cTag.putLong("chunk", cEntry.getKey());
                long[] packed = new long[cEntry.getValue().size()];
                int idx = 0;
                for (Long p : cEntry.getValue()) {
                    packed[idx++] = p;
                }
                cTag.putLongArray("pos", packed);
                chunkList.add(cTag);
            }
            dimTag.put("chunks", chunkList);
            dimList.add(dimTag);
        }
        root.put("player_placed", dimList);
        return root;
    }

    /** Restores a {@link MoneteraSavedData} instance from NBT. */
    public static MoneteraSavedData loadFromTag(CompoundTag root, HolderLookup.Provider registries) {
        MoneteraSavedData data = new MoneteraSavedData(registries);
        String bankJson = getLargeString(root, "bank_json");
        if (!bankJson.isBlank()) {
            try {
                data.bank = BankAccountManager.fromJson(bankJson);
            } catch (Exception ex) {
                LOGGER.warn("Failed to load Mnera BankAccountManager: {}", ex.getMessage());
            }
        }
        String econJson = getLargeString(root, "economy_json");
        if (!econJson.isBlank()) {
            try {
                data.economy = MacroEconomyEngine.fromJson(econJson, MneraDataLoader.config());
            } catch (Exception ex) {
                LOGGER.warn("Failed to load Mnera MacroEconomyEngine: {}", ex.getMessage());
            }
        }
        String tiersJson = getLargeString(root, "tiers_json");
        if (!tiersJson.isBlank()) {
            try {
                data.industrialTiers = IndustrialTier.Tracker.fromDataMap(JsonLite.parseObject(tiersJson));
            } catch (Exception ex) {
                LOGGER.warn("Failed to load Mnera IndustrialTier tracker: {}", ex.getMessage());
            }
        }
        String activeEventsJson = getLargeString(root, "active_market_events_json");
        if (!activeEventsJson.isBlank()) {
            try {
                List<Object> parsedEvents = JsonLite.asArray(JsonLite.parse(activeEventsJson));
                data.economy().macroEventRegistry().loadActiveEventsFromDataList(parsedEvents);
            } catch (Exception ex) {
                LOGGER.warn("Failed to load Monetera active market events: {}", ex.getMessage());
                data.economy().macroEventRegistry().clearActiveEvents();
            }
        } else {
            data.economy().macroEventRegistry().clearActiveEvents();
        }
        data.ledgerService = null;
        data.lastUpkeepDay = MneraNbt.getLong(root, "last_upkeep_day", -1L);

        for (CompoundTag vTag : MneraNbt.getCompoundList(root, "villages")) {
            try {
                VillageRecord v = loadVillage(vTag);
                v.finance().bind(data.villages::get);
                v.setDeliveryMatcher(order -> MneraWorldManager.buildOrderSlotMatcher(order, registries));
                data.villages.put(v.getVillageId(), v);
            } catch (Exception ex) {
                LOGGER.warn("Skipping malformed VillageRecord in SavedData: {}", ex.getMessage());
            }
        }

        for (CompoundTag dimTag : MneraNbt.getCompoundList(root, "player_placed")) {
            String dim = MneraNbt.getString(dimTag, "dim", "");
            if (dim.isBlank()) {
                continue;
            }
            Map<Long, Set<Long>> byChunk = data.playerPlacedByDimension.computeIfAbsent(dim, k -> new HashMap<>());
            for (CompoundTag cTag : MneraNbt.getCompoundList(dimTag, "chunks")) {
                long chunkKey = MneraNbt.getLong(cTag, "chunk", 0L);
                long[] packed = MneraNbt.getLongArray(cTag, "pos");
                if (packed.length > 0) {
                    Set<Long> set = byChunk.computeIfAbsent(chunkKey, k -> new HashSet<>(packed.length));
                    for (long p : packed) {
                        set.add(p);
                    }
                }
            }
        }
        if (MintOrders.restoreSigners(data.bank(),data.villages.values())) data.setDirty();
        data.syncMacroAccountTotals();
        data.economy.finishLoadingAccounts();
        return data;
    }

    private static CompoundTag saveVillage(VillageRecord v) {
        CompoundTag t = new CompoundTag();
        t.putString("id", v.getVillageId().toString());
        t.putString("dim", v.getDimensionId());
        t.putString("name", v.getVillageName());
        t.putInt("hx", v.getHubPos().x());
        t.putInt("hy", v.getHubPos().y());
        t.putInt("hz", v.getHubPos().z());
        t.putString("biome", v.getBiomeStyle().name());
        t.putString("biomeId", v.getBiomeStyleId());
        t.putBoolean("partnered", v.isPartnered());
        if (v.getOwnerPlayerUuid() != null) {
            t.putString("owner", v.getOwnerPlayerUuid().toString());
        }
        if (v.getCompanyAccountId() != null) {
            t.putString("company", v.getCompanyAccountId());
        }
        t.putInt("level", v.getLevel());
        t.putInt("pop", v.getPopulation());
        t.putLong("volume", v.getCumulativeTradeVolume());
        t.putLong("balance", v.getVillageBalance());
        t.putBoolean("exp_paused", v.isExpansionPaused());
        t.putInt("min_rad", v.getMinExpansionRadius());
        t.putInt("max_rad", v.getMaxExpansionRadius());
        t.putLong("last_demand_tick", v.getLastDemandRefreshTick());
        t.putBoolean("orders_initialized", v.hasInitialOrdersGenerated());
        t.putLong("last_stipend_tick", v.getLastStipendTick());
        t.putBoolean("init_wc_granted", v.isInitialWorkingCapitalGranted());
        t.putLong("last_term_tick", v.getLastTerminationTick());
        t.putBoolean("hub_deployed", v.isHubDeployed());
        if (!v.getCompletedAidCounts().isEmpty()) {
            t.putString("aid_completed_json", JsonLite.toJson(new LinkedHashMap<>(v.getCompletedAidCounts())));
        }
        t.putLong("last_exp_tick", v.getLastExpansionTick());
        t.putBoolean("chunk_loader", v.isChunkLoaderInstalled());

        // MayorState
        MayorState ms = v.getMayorState();
        CompoundTag mTag = new CompoundTag();
        if (ms.getMayorEntityUuid() != null) {
            mTag.putString("uuid", ms.getMayorEntityUuid().toString());
        }
        mTag.putString("name", ms.getMayorName());
        mTag.putLong("elected_tick", ms.getElectedTick());
        mTag.putBoolean("reelect", ms.isReelectionPending());
        mTag.putBoolean("paused_depop", ms.isPausedDueToDepopulation());
        mTag.putInt("last_pop", ms.getLastKnownVillagerCount());
        mTag.putLong("last_attempt", ms.getLastElectionAttemptTick());
        mTag.putInt("elections", ms.getElectionsHeldCount());
        t.put("mayor", mTag);

        // Sparse 1,000-slot warehouse
        ListTag slotsTag = new ListTag();
        for (CooperationHubStorage.SlotEntry e : v.getStorage().exportNonEmptySlots()) {
            CompoundTag st = new CompoundTag();
            st.putInt("s", e.slot());
            st.putString("i", e.stack().itemId());
            st.putInt("c", e.stack().count());
            if (!e.stack().nbtJson().isEmpty()) {
                st.putString("n", e.stack().nbtJson());
            }
            slotsTag.add(st);
        }
        t.put("storage", slotsTag);

        // Active orders
        ListTag ordersTag = new ListTag();
        for (VillageTradeOrder o : v.getActiveOrders()) {
            CompoundTag ot = new CompoundTag();
            ot.putString("id", o.orderId());
            ot.putString("side", o.side().name());
            ot.putString("item", o.itemId());
            ot.putString("hint", o.displayHint());
            ot.putString("ench", o.enchantSpec());
            ot.putInt("total", o.totalQty());
            ot.putInt("done", o.fulfilledQty());
            ot.putLong("price", o.unitPrice());
            ot.putLong("created", o.createdTick());
            ot.putLong("expires", o.expiresTick());
            ot.putBoolean("auto", o.autoFulfill());
            ot.putBoolean("season", o.seasonalBonus());
            ot.putBoolean("BiomeSpecialty", o.biomeSpecialty());
            if (!o.optionalTag().isEmpty()) {
                ot.putString("opt_tag", o.optionalTag());
            }
            ordersTag.add(ot);
        }
        putLargeString(t, "VillageProjects", JsonLite.toJson(v.projects().save()));
        putLargeString(t, "VillageIndustry", JsonLite.toJson(v.industry().save()));
        putLargeString(t, "AidReceipts", v.settledAidJson());
        putLargeString(t, "LandUse", v.planning().save());
        if (v.inTransit()) putLargeString(t, "Relocation", v.saveRelocation());
        putLargeString(t, "MunicipalFinance", v.finance().save());
        t.put("orders", ordersTag);

        // Active ExpansionDesire
        if (v.getActiveExpansion() != null) {
            ExpansionDesire ed = v.getActiveExpansion();
            CompoundTag edTag = new CompoundTag();
            edTag.putString("id", ed.desireId());
            edTag.putString("type", ed.projectType().name());
            edTag.putString("projectTypeId", ed.projectTypeId());
            edTag.putLong("budget", ed.constructionBudgetCost());
            edTag.putBoolean("done", ed.completed());
            edTag.putBoolean("auto", ed.autoFulfill());
            edTag.putString("req_json", JsonLite.toJson(new LinkedHashMap<>(ed.requiredMaterials())));
            edTag.putString("del_json", JsonLite.toJson(new LinkedHashMap<>(ed.deliveredMaterials())));
            t.put("expansion_desire", edTag);
        }

        // Occupied zones
        ListTag zonesTag = new ListTag();
        for (Aabb3i z : v.getOccupiedZones()) {
            CompoundTag zt = new CompoundTag();
            zt.putInt("x0", z.minX());
            zt.putInt("y0", z.minY());
            zt.putInt("z0", z.minZ());
            zt.putInt("x1", z.maxX());
            zt.putInt("y1", z.maxY());
            zt.putInt("z1", z.maxZ());
            zonesTag.add(zt);
        }
        t.put("zones", zonesTag);

        // Reserved Transitera logistics pads
        ListTag padsTag = new ListTag();
        for (BlockPos3i p : v.getReservedTreraPads()) {
            CompoundTag pt = new CompoundTag();
            pt.putInt("x", p.x());
            pt.putInt("y", p.y());
            pt.putInt("z", p.z());
            padsTag.add(pt);
        }
        t.put("trera_pads", padsTag);

        // Construction queue
        ListTag jobsTag = new ListTag();
        for (ConstructionJob job : v.getConstructionQueue()) {
            if (job.isCompleted()) {
                continue;
            }
            CompoundTag jt = new CompoundTag();
            jt.putString("id", job.getJobId());
            jt.putString("type", job.getProjectType().name());
            jt.putString("projectTypeId", job.getProjectTypeId());
            jt.putString("biome", job.getBiomeStyle().name());
            jt.putString("biomeId", job.getBiomeStyleId());
            jt.putString("facing", job.getFacing().name());
            jt.putInt("ox", job.getOrigin().x());
            jt.putInt("oy", job.getOrigin().y());
            jt.putInt("oz", job.getOrigin().z());
            Aabb3i bb = job.getBoundingBox();
            jt.putInt("bx0", bb.minX());
            jt.putInt("by0", bb.minY());
            jt.putInt("bz0", bb.minZ());
            jt.putInt("bx1", bb.maxX());
            jt.putInt("by1", bb.maxY());
            jt.putInt("bz1", bb.maxZ());
            jt.putInt("bps", job.getBlocksPerStep());
            jt.putInt("tps", job.getTicksPerStep());
            jt.putInt("next", job.getNextIndex());
            jt.putInt("acc", job.getTickAccumulator());

            ListTag pList = new ListTag();
            for (WorldBlockPlacement wp : job.getPlacements()) {
                CompoundTag pt = new CompoundTag();
                pt.putInt("x", wp.pos().x());
                pt.putInt("y", wp.pos().y());
                pt.putInt("z", wp.pos().z());
                pt.putString("s", wp.blockStateSpec());
                pList.add(pt);
            }
            jt.put("blocks", pList);

            ListTag mList = new ListTag();
            for (SpawnMarker.WorldSpawnMarker sm : job.getSpawnMarkers()) {
                CompoundTag smt = new CompoundTag();
                smt.putString("k", sm.kind().name());
                smt.putInt("x", sm.pos().x());
                smt.putInt("y", sm.pos().y());
                smt.putInt("z", sm.pos().z());
                smt.putString("h", sm.hint());
                mList.add(smt);
            }
            jt.put("markers", mList);
            jobsTag.add(jt);
        }
        t.put("jobs", jobsTag);

        // Aid construction projects
        ListTag aidTag = new ListTag();
        for (AidConstructionProject ap : v.getAidProjects()) {
            CompoundTag at = new CompoundTag();
            at.putString("id", ap.projectId());
            at.putString("prof", ap.professionId());
            at.putString("block", ap.workstationBlockId());
            at.putString("arch", ap.archetype().name());
            at.putString("archetypeId", ap.archetypeId());
            if (!ap.displayNameFallback().isEmpty()) {
                at.putString("fallback", ap.displayNameFallback());
            }
            at.putString("size", ap.size().name());
            at.putString("status", ap.status().name());
            at.putLong("paid", ap.paidIc());
            at.putString("req_json", JsonLite.toJson(new LinkedHashMap<>(ap.requiredMaterials())));
            at.putDouble("gathered", ap.gatheredProgressTicks());
            at.putInt("req_ticks", ap.requiredTicks());
            if (ap.reservedZone() != null) {
                Aabb3i rz = ap.reservedZone();
                at.putBoolean("rz_has", true);
                at.putInt("rz_x0", rz.minX());
                at.putInt("rz_y0", rz.minY());
                at.putInt("rz_z0", rz.minZ());
                at.putInt("rz_x1", rz.maxX());
                at.putInt("rz_y1", rz.maxY());
                at.putInt("rz_z1", rz.maxZ());
            }
            if (!ap.plannedJobId().isEmpty()) {
                at.putString("job_id", ap.plannedJobId());
            }
            if (ap.payerPlayerUuid() != null) {
                at.putString("payer_uuid", ap.payerPlayerUuid().toString());
            }
            if (ap.payerCompanyId() != null) {
                at.putString("payer_co", ap.payerCompanyId());
            }
            at.putBoolean("paid_cash", ap.paidWithCash());
            aidTag.add(at);
        }
        t.put("aid_projects", aidTag);

        // VillageEmploymentStats
        VillageEmploymentStats es = v.getEmploymentStats();
        CompoundTag empTag = new CompoundTag();
        empTag.putInt("wf", es.workforceCount());
        empTag.putInt("emp", es.employedCount());
        empTag.putInt("unemp", es.unemployedCount());
        empTag.putBoolean("mayor_emp", es.mayorCountedEmployed());
        empTag.putString("profs_json", JsonLite.toJson(new LinkedHashMap<>(es.activeProfessionCounts())));
        empTag.putLong("scan_tick", es.lastScanTick());
        t.put("employment", empTag);
        v.saveDistrict();
        if (!v.getExtensions().isEmpty()) {
            putLargeString(t, "extensions_json", v.extensionsToJson());
        }
        return t;
    }

    private static VillageRecord loadVillage(CompoundTag t) {
        UUID id = UUID.fromString(MneraNbt.getString(t, "id", UUID.randomUUID().toString()));
        String dim = MneraNbt.getString(t, "dim", "minecraft:overworld");
        String name = MneraNbt.getString(t, "name", "Village");
        BlockPos3i hubPos = new BlockPos3i(
                MneraNbt.getInt(t, "hx", 0),
                MneraNbt.getInt(t, "hy", 64),
                MneraNbt.getInt(t, "hz", 0)
        );
        BiomeStyle biome = BiomeStyle.fromNameOrDefault(MneraNbt.getString(t, "biome", "PLAINS"), BiomeStyle.PLAINS);
        boolean partnered = MneraNbt.getBoolean(t, "partnered", false);
        String ownerStr = MneraNbt.getString(t, "owner", "");
        UUID ownerUuid = ownerStr.isBlank() ? null : UUID.fromString(ownerStr);
        String companyId = MneraNbt.getString(t, "company", "");
        int level = MneraNbt.getInt(t, "level", 1);
        int pop = MneraNbt.getInt(t, "pop", 0);
        long volume = MneraNbt.getLong(t, "volume", 0L);
        long balance = MneraNbt.getLong(t, "balance", 0L);

        CompoundTag mTag = MneraNbt.getCompound(t, "mayor");
        String mayorUuidStr = MneraNbt.getString(mTag, "uuid", "");
        UUID mayorUuid = mayorUuidStr.isBlank() ? null : UUID.fromString(mayorUuidStr);
        MayorState mayorState = new MayorState(
                mayorUuid,
                MneraNbt.getString(mTag, "name", ""),
                MneraNbt.getLong(mTag, "elected_tick", 0L),
                MneraNbt.getBoolean(mTag, "reelect", false),
                MneraNbt.getBoolean(mTag, "paused_depop", false),
                MneraNbt.getInt(mTag, "last_pop", 0),
                MneraNbt.getLong(mTag, "last_attempt", 0L),
                MneraNbt.getInt(mTag, "elections", 0)
        );

        CooperationHubStorage storage = new CooperationHubStorage();
        List<CooperationHubStorage.SlotEntry> entries = new ArrayList<>();
        for (CompoundTag st : MneraNbt.getCompoundList(t, "storage")) {
            int slot = MneraNbt.getInt(st, "s", -1);
            String itemId = MneraNbt.getString(st, "i", "");
            int count = MneraNbt.getInt(st, "c", 0);
            String nbt = MneraNbt.getString(st, "n", "");
            if (slot >= 0 && slot < CooperationHubStorage.TOTAL_SLOTS && !itemId.isBlank() && count > 0) {
                entries.add(new CooperationHubStorage.SlotEntry(slot, new SlotStack(itemId, count, nbt)));
            }
        }
        storage.importSlots(entries);

        List<VillageTradeOrder> orders = new ArrayList<>();
        for (CompoundTag ot : MneraNbt.getCompoundList(t, "orders")) {
            try {
                orders.add(new VillageTradeOrder(
                        MneraNbt.getString(ot, "id", "order"),
                        OrderSide.valueOf(MneraNbt.getString(ot, "side", "VILLAGE_SELLS")),
                        MneraNbt.getString(ot, "item", "minecraft:wheat"),
                        MneraNbt.getString(ot, "hint", ""),
                        MneraNbt.getString(ot, "ench", ""),
                        Math.max(1, MneraNbt.getInt(ot, "total", 1)),
                        Math.max(0, MneraNbt.getInt(ot, "done", 0)),
                        Math.max(1L, MneraNbt.getLong(ot, "price", 1L)),
                        MneraNbt.getLong(ot, "created", 0L),
                        MneraNbt.getLong(ot, "expires", SupplyCycleClock.TICKS_PER_WEEK),
                        MneraNbt.getBoolean(ot, "auto", false),
                        MneraNbt.getBoolean(ot, "season", false),
                        MneraNbt.getBoolean(ot, "BiomeSpecialty", false),
                        MneraNbt.getString(ot, "opt_tag", "")
                ));
            } catch (Exception ignored) {
                // Skip invalid order
            }
        }

        ExpansionDesire expansion = null;
        if (t.contains("expansion_desire")) {
            CompoundTag edTag = MneraNbt.getCompound(t, "expansion_desire");
            String edId = MneraNbt.getString(edTag, "id", "");
            if (!edId.isBlank()) {
                ProjectType pt = ProjectType.valueOf(MneraNbt.getString(edTag, "type", "SMALL_COTTAGE"));
                Map<String, Integer> req = parseIntMap(MneraNbt.getString(edTag, "req_json", "{}"));
                Map<String, Integer> del = parseIntMap(MneraNbt.getString(edTag, "del_json", "{}"));
                if (!req.isEmpty() || !MneraNbt.getString(edTag, "projectTypeId", "").isBlank()) {
                    expansion = new ExpansionDesire(
                            edId,
                            pt,
                            req,
                            del,
                            MneraNbt.getLong(edTag, "budget", pt.defaultBudgetCost()),
                            MneraNbt.getBoolean(edTag, "done", false),
                            MneraNbt.getBoolean(edTag, "auto", false),
                        MneraNbt.getString(edTag, "projectTypeId", "")
                    );
                }
            }
        }

        List<Aabb3i> zones = new ArrayList<>();
        for (CompoundTag zt : MneraNbt.getCompoundList(t, "zones")) {
            zones.add(Aabb3i.of(
                    MneraNbt.getInt(zt, "x0", 0), MneraNbt.getInt(zt, "y0", 0), MneraNbt.getInt(zt, "z0", 0),
                    MneraNbt.getInt(zt, "x1", 0), MneraNbt.getInt(zt, "y1", 0), MneraNbt.getInt(zt, "z1", 0)
            ));
        }

        List<BlockPos3i> pads = new ArrayList<>();
        for (CompoundTag pt : MneraNbt.getCompoundList(t, "trera_pads")) {
            pads.add(new BlockPos3i(
                    MneraNbt.getInt(pt, "x", 0), MneraNbt.getInt(pt, "y", 0), MneraNbt.getInt(pt, "z", 0)
            ));
        }

        List<ConstructionJob> jobs = new ArrayList<>();
        for (CompoundTag jt : MneraNbt.getCompoundList(t, "jobs")) {
            try {
                List<WorldBlockPlacement> blocks = new ArrayList<>();
                for (CompoundTag bt : MneraNbt.getCompoundList(jt, "blocks")) {
                    blocks.add(new WorldBlockPlacement(
                            new BlockPos3i(
                                    MneraNbt.getInt(bt, "x", 0),
                                    MneraNbt.getInt(bt, "y", 0),
                                    MneraNbt.getInt(bt, "z", 0)
                            ),
                            MneraNbt.getString(bt, "s", "minecraft:cobblestone")
                    ));
                }
                List<SpawnMarker.WorldSpawnMarker> markers = new ArrayList<>();
                for (CompoundTag smt : MneraNbt.getCompoundList(jt, "markers")) {
                    markers.add(new SpawnMarker.WorldSpawnMarker(
                            SpawnMarker.MarkerKind.valueOf(MneraNbt.getString(smt, "k", "VILLAGER")),
                            new BlockPos3i(
                                    MneraNbt.getInt(smt, "x", 0),
                                    MneraNbt.getInt(smt, "y", 0),
                                    MneraNbt.getInt(smt, "z", 0)
                            ),
                            MneraNbt.getString(smt, "h", "")
                    ));
                }
                jobs.add(new ConstructionJob(
                        MneraNbt.getString(jt, "id", "job"),
                        ProjectType.valueOf(MneraNbt.getString(jt, "type", "SMALL_COTTAGE")),
                        BiomeStyle.fromNameOrDefault(MneraNbt.getString(jt, "biome", "PLAINS"), BiomeStyle.PLAINS),
                        Facing2D.fromNameOrDefault(MneraNbt.getString(jt, "facing", "NORTH"), Facing2D.NORTH),
                        new BlockPos3i(
                                MneraNbt.getInt(jt, "ox", 0),
                                MneraNbt.getInt(jt, "oy", 64),
                                MneraNbt.getInt(jt, "oz", 0)
                        ),
                        Aabb3i.of(
                                MneraNbt.getInt(jt, "bx0", 0), MneraNbt.getInt(jt, "by0", 0), MneraNbt.getInt(jt, "bz0", 0),
                                MneraNbt.getInt(jt, "bx1", 0), MneraNbt.getInt(jt, "by1", 0), MneraNbt.getInt(jt, "bz1", 0)
                        ),
                        blocks,
                        markers,
                        Math.max(1, MneraNbt.getInt(jt, "bps", ConstructionJob.DEFAULT_BLOCKS_PER_STEP)),
                        Math.max(1, MneraNbt.getInt(jt, "tps", ConstructionJob.DEFAULT_TICKS_PER_STEP)),
                        Math.max(0, MneraNbt.getInt(jt, "next", 0)),
                        Math.max(0, MneraNbt.getInt(jt, "acc", 0)),
                        false
                ).withRegistryIds(MneraNbt.getString(jt, "projectTypeId", ""), MneraNbt.getString(jt, "biomeId", "")));
            } catch (Exception ignored) {
                // Skip invalid job
            }
        }

        List<AidConstructionProject> aidProjects = new ArrayList<>();
        for (CompoundTag at : MneraNbt.getCompoundList(t, "aid_projects")) {
            try {
                String apId = MneraNbt.getString(at, "id", "");
                String profId = MneraNbt.getString(at, "prof", "");
                String blockId = MneraNbt.getString(at, "block", "");
                if (apId.isBlank() || profId.isBlank() || blockId.isBlank()) {
                    continue;
                }
                WorkplaceArchetype arch = WorkplaceArchetype.fromNameOrDefault(
                        MneraNbt.getString(at, "arch", "GENERIC"), WorkplaceArchetype.GENERIC
                );
                String fallback = MneraNbt.getString(at, "fallback", "");
                WorkplaceSize size = WorkplaceSize.fromNameOrDefault(
                        MneraNbt.getString(at, "size", "SMALL"), WorkplaceSize.SMALL
                );
                AidConstructionProject.Status status;
                try {
                    status = AidConstructionProject.Status.valueOf(MneraNbt.getString(at, "status", "COLLECTING"));
                } catch (IllegalArgumentException ex) {
                    status = AidConstructionProject.Status.COLLECTING;
                }
                long paidIc = Math.max(0L, MneraNbt.getLong(at, "paid", 0L));
                Map<String, Integer> reqMats = parseIntMap(MneraNbt.getString(at, "req_json", "{}"));
                if (reqMats.isEmpty() && MneraNbt.getString(at, "archetypeId", "").isBlank()) {
                    WorkplaceSpec tmpSpec = new WorkplaceSpec(
                            profId, blockId, arch, Math.max(1L, paidIc),
                            size.defaultCostMultiplier(), 1, 3, List.of(), true, false, fallback
                    );
                    reqMats = WorkplaceCatalog.requiredMaterials(tmpSpec, size, biome);
                }
                double gathered = MneraNbt.getDouble(at, "gathered", 0.0);
                int reqTicks = Math.max(1, MneraNbt.getInt(at, "req_ticks", size.defaultGatherTicks()));
                Aabb3i reservedZone = null;
                if (MneraNbt.getBoolean(at, "rz_has", false)) {
                    reservedZone = Aabb3i.of(
                            MneraNbt.getInt(at, "rz_x0", 0), MneraNbt.getInt(at, "rz_y0", 0), MneraNbt.getInt(at, "rz_z0", 0),
                            MneraNbt.getInt(at, "rz_x1", 0), MneraNbt.getInt(at, "rz_y1", 0), MneraNbt.getInt(at, "rz_z1", 0)
                    );
                }
                String jobId = MneraNbt.getString(at, "job_id", "");
                String payerUuidStr = MneraNbt.getString(at, "payer_uuid", "");
                UUID payerUuid = null;
                if (!payerUuidStr.isBlank()) {
                    try {
                        payerUuid = UUID.fromString(payerUuidStr);
                    } catch (IllegalArgumentException ignored) {
                        payerUuid = null;
                    }
                }
                String payerCo = MneraNbt.getString(at, "payer_co", "");
                boolean paidCash = MneraNbt.getBoolean(at, "paid_cash", false);
                aidProjects.add(new AidConstructionProject(
                        apId,
                        profId,
                        blockId,
                        arch,
                        fallback,
                        size,
                        status,
                        paidIc,
                        reqMats,
                        gathered,
                        reqTicks,
                        reservedZone,
                        jobId,
                        payerUuid,
                        payerCo.isBlank() ? null : payerCo,
                        paidCash,
                    MneraNbt.getString(at, "archetypeId", "")
                ));
            } catch (Exception ignored) {
                // Skip invalid aid project entry cleanly
            }
        }

        VillageEmploymentStats employmentStats = VillageEmploymentStats.EMPTY;
        if (t.contains("employment")) {
            CompoundTag empTag = MneraNbt.getCompound(t, "employment");
            int wf = Math.max(0, MneraNbt.getInt(empTag, "wf", 0));
            int emp = Math.max(0, MneraNbt.getInt(empTag, "emp", 0));
            int unemp = Math.max(0, MneraNbt.getInt(empTag, "unemp", Math.max(0, wf - emp)));
            boolean mayorEmp = MneraNbt.getBoolean(empTag, "mayor_emp", false);
            Map<String, Integer> profCounts = parseIntMap(MneraNbt.getString(empTag, "profs_json", "{}"));
            long scanTick = Math.max(0L, MneraNbt.getLong(empTag, "scan_tick", 0L));
            employmentStats = new VillageEmploymentStats(wf, emp, unemp, mayorEmp, profCounts, scanTick);
        }

        long loadedDemandTick = t.contains("last_demand_tick")
                ? MneraNbt.getLong(t, "last_demand_tick", -1L)
                : -1L;
        VillageRecord record = new VillageRecord(
                id,
                dim,
                name,
                hubPos,
                biome,
                partnered,
                ownerUuid,
                companyId.isBlank() ? null : companyId,
                level,
                pop,
                volume,
                balance,
                mayorState,
                storage,
                orders,
                expansion,
                zones,
                pads,
                MneraNbt.getBoolean(t, "exp_paused", false),
                MneraNbt.getInt(t, "min_rad", VillageRecord.MIN_CONFIGURABLE_RADIUS),
                MneraNbt.getInt(t, "max_rad", VillageRecord.MAX_CONFIGURABLE_RADIUS),
                loadedDemandTick,
                MneraNbt.getLong(t, "last_exp_tick", 0L),
                jobs,
                aidProjects,
                employmentStats
        );
        record.setBiomeStyleId(MneraNbt.getString(t, "biomeId", ""));
        try {
            record.planning().restore(getLargeString(t, "LandUse"));
            record.finance().restore(getLargeString(t, "MunicipalFinance"), record.getVillageBalance());
            record.restoreSettledAid(getLargeString(t, "AidReceipts"));
            record.industry().restore(getLargeString(t, "VillageIndustry"));
        } catch (IllegalArgumentException ex) {
            record.industry().stop();
            LOGGER.warn("Invalid village work data for {}, stopping renewal", id, ex);
        }
        try {
            record.projects().restore(getLargeString(t, "VillageProjects"));
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Invalid shortlist for village {}, keeping weekly orders and storage", id, ex);
        }
        if (t.contains("orders_initialized")) {
            record.setInitialOrdersGenerated(MneraNbt.getBoolean(t, "orders_initialized", false));
        }
        if (t.contains("last_stipend_tick")) {
            record.setLastStipendTick(MneraNbt.getLong(t, "last_stipend_tick", -1L));
        }
        if (t.contains("init_wc_granted")) {
            record.setInitialWorkingCapitalGranted(MneraNbt.getBoolean(t, "init_wc_granted", partnered));
        }
        if (t.contains("last_term_tick")) {
            record.setLastTerminationTick(MneraNbt.getLong(t, "last_term_tick", -1L));
        }
        if (t.contains("hub_deployed")) {
            record.setHubDeployed(MneraNbt.getBoolean(t, "hub_deployed", partnered));
        }
        if (t.contains("aid_completed_json")) {
            record.setCompletedAidCounts(parseIntMap(MneraNbt.getString(t, "aid_completed_json", "{}")));
        }
        record.setChunkLoaderInstalled(MneraNbt.getBoolean(t, "chunk_loader", false));
        String extJson = getLargeString(t, "extensions_json");
        if (!extJson.isBlank()) {
            try {
                record.loadExtensionsFromJson(extJson);
            } catch (Exception ex) {
                LOGGER.warn("Failed to load extensions for village {}: {}", id, ex.getMessage());
            }
        }
        record.loadRelocation(getLargeString(t,"Relocation"));
        return record;
    }

    private static void putLargeString(CompoundTag root, String key, String value) {
        if (value == null) {
            value = "";
        }
        String chunksKey = key + "_chunks";
        if (value.length() <= MAX_NBT_STRING_CHUNK) {
            root.putString(key, value);
            root.remove(chunksKey);
            return;
        }
        ListTag chunks = new ListTag();
        for (int start = 0; start < value.length(); start += MAX_NBT_STRING_CHUNK) {
            int end = Math.min(value.length(), start + MAX_NBT_STRING_CHUNK);
            CompoundTag part = new CompoundTag();
            part.putString("v", value.substring(start, end));
            chunks.add(part);
        }
        root.put(chunksKey, chunks);
        root.remove(key);
    }

    private static String getLargeString(CompoundTag root, String key) {
        String chunksKey = key + "_chunks";
        List<CompoundTag> chunks = MneraNbt.getCompoundList(root, chunksKey);
        if (!chunks.isEmpty()) {
            StringBuilder sb = new StringBuilder(chunks.size() * MAX_NBT_STRING_CHUNK);
            for (CompoundTag part : chunks) {
                sb.append(MneraNbt.getString(part, "v", ""));
            }
            return sb.toString();
        }
        return MneraNbt.getString(root, key, "");
    }

    private static Map<String, Integer> parseIntMap(String json) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        try {
            Map<String, Object> raw = JsonLite.parseObject(json);
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                if (e.getValue() instanceof Number n && n.intValue() > 0) {
                    result.put(e.getKey(), n.intValue());
                }
            }
        } catch (Exception ignored) {
            // Return empty map
        }
        return result;
    }
}
