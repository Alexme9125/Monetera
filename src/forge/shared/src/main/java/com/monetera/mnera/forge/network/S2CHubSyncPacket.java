package com.monetera.mnera.forge.network;

import com.monetera.mnera.village.VillageIds;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.client.MneraClientHandlers;
import com.monetera.mnera.forge.compat.TreraSoftBridge;
import com.monetera.mnera.forge.compat.SeasonSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.SupplyCycleClock;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageLabor;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Full village/warehouse/economy/expansion snapshot synced to
 * {@link com.monetera.mnera.forge.client.CooperationHubScreen} and reused inside
 * {@link S2CTerminalSyncPacket}.
 */
public final class S2CHubSyncPacket {

    public static final int WAREHOUSE_PAGE_SIZE = 64; // 4 rows x 16 cols cleanly fits 316x101 viewport

    public record OrderDto(
            String orderId,
            boolean isVillageBuy,
            String itemId,
            String enchantSpec,
            int totalQty,
            int fulfilledQty,
            long unitPrice,
            boolean autoFulfill,
            boolean seasonalBonus,
            boolean biomeSpecialty,
            String optionalTag
    ) {
        /** Adapts a preview for display only. Its ID is not an executable order ID. */
        public static OrderDto preview(Map<String, Object> row) {
            return new OrderDto(JsonLite.getString(row, "id", ""),
                    OrderSide.VILLAGE_BUYS.name().equals(row.get("side")),
                    JsonLite.getString(row, "itemId", ""), "", JsonLite.getInt(row, "totalQty", 1),
                    0, JsonLite.getLong(row, "unitPrice", 1), false, false,
                    JsonLite.getBoolean(row, "biomeSpecialty", false), JsonLite.getString(row, "optionalTag", ""));
        }

        public int remainingQty() {
            return Math.max(0, totalQty - fulfilledQty);
        }
    }

    public record SlotDto(int absSlot, String itemId, int count, String nbtJson) {
    }

    public record MatDto(String itemId, int delivered, int required) {
    }

    public record WorkplaceDto(
            String professionId,
            String workstationBlockId,
            String archetypeName,
            String displayNameFallback,
            long costSmallUc,
            long costLargeUc,
            int minLevelSmall,
            int minLevelLarge,
            boolean smallUnlocked,
            boolean largeUnlocked,
            boolean aidLimitReached
    ) {
    }

    public record AidProjectDto(
            String projectId,
            String professionId,
            String workstationBlockId,
            String archetypeName,
            String displayNameFallback,
            boolean large,
            String statusName,
            int progressPct,
            long paidIc,
            boolean canCancel,
            List<MatDto> materials
    ) {
    }

    public final UUID villageId;
    public final String villageName;
    public final String biomeStyleId;
    public final int level;
    public final int population;
    public final long cumulativeVolume;
    public final long villageBalance;
    public final String mayorName;
    public final boolean depopulatedPaused;
    public final boolean expansionPaused;
    public final boolean canManage;
    public final boolean chunkLoaderActive;
    public final int refreshSecondsRemaining;
    public final long refreshRemainingTicks;
    public final long refreshTotalTicks;
    public final long activeBankBalance;

    public final List<OrderDto> orders;
    public final Map<String, Object> projects;

    public final boolean outboundZone;
    public final int pageIndex;
    public final int totalPages;
    public final int inboundUsed;
    public final int outboundUsed;
    public final List<SlotDto> warehouseSlots;

    public final double cpi;
    public final String inflationState;
    public final long moneySupply;
    public final double goodsCirculation;
    public final String seasonKey;
    public final int playerTierLevel;
    public final double[] cpiHistory;
    public final Map<String, Object> marketBoard;

    public final boolean canUpgrade;
    public final int nextMinPop;
    public final long nextMinVol;
    public final long nextMinBal;
    public final long nextSinkCost;

    public final boolean hasExpansion;
    public final String expProjectKey;
    public final long expBudget;
    public final boolean expAutoFulfill;
    public final List<MatDto> expMaterials;

    public final boolean hasJob;
    public final String jobProjectKey;
    public final int jobPlaced;
    public final int jobTotal;
    public final List<String> nearbyTreraStations;
    public final int workforceCount;
    public final int employedCount;
    public final int unemployedCount;
    public final int unemploymentPct;
    public final boolean employmentBonusActive;
    public final int restockBonusPct;
    public final int qtyBonusPct;
    public final double gatherSpeedMult;
    public final int lowUnempThresholdPct;
    public final int maxQueuedAid;
    public final List<WorkplaceDto> availableWorkplaces;
    public final List<AidProjectDto> aidProjects;
    public final Component feedbackComponent;
    public final String feedback;

    public S2CHubSyncPacket(
            UUID villageId,
            String villageName,
            String biomeStyleId,
            int level,
            int population,
            long cumulativeVolume,
            long villageBalance,
            String mayorName,
            boolean depopulatedPaused,
            boolean expansionPaused,
            boolean canManage,
            boolean chunkLoaderActive,
            int refreshSecondsRemaining,
            long refreshRemainingTicks,
            long refreshTotalTicks,
            long activeBankBalance,
            List<OrderDto> orders,
            Map<String, Object> projects,
            boolean outboundZone,
            int pageIndex,
            int totalPages,
            int inboundUsed,
            int outboundUsed,
            List<SlotDto> warehouseSlots,
            double cpi,
            String inflationState,
            long moneySupply,
            double goodsCirculation,
            String seasonKey,
            int playerTierLevel,
            double[] cpiHistory,
            Map<String, Object> marketBoard,
            boolean canUpgrade,
            int nextMinPop,
            long nextMinVol,
            long nextMinBal,
            long nextSinkCost,
            boolean hasExpansion,
            String expProjectKey,
            long expBudget,
            boolean expAutoFulfill,
            List<MatDto> expMaterials,
            boolean hasJob,
            String jobProjectKey,
            int jobPlaced,
            int jobTotal,
            List<String> nearbyTreraStations,
            int workforceCount,
            int employedCount,
            int unemployedCount,
            int unemploymentPct,
            boolean employmentBonusActive,
            int restockBonusPct,
            int qtyBonusPct,
            double gatherSpeedMult,
            int lowUnempThresholdPct,
            int maxQueuedAid,
            List<WorkplaceDto> availableWorkplaces,
            List<AidProjectDto> aidProjects,
            Component feedbackComponent
    ) {
        this.villageId = villageId;
        this.villageName = villageName;
        this.biomeStyleId = biomeStyleId;
        this.level = level;
        this.population = population;
        this.cumulativeVolume = cumulativeVolume;
        this.villageBalance = villageBalance;
        this.mayorName = mayorName;
        this.depopulatedPaused = depopulatedPaused;
        this.expansionPaused = expansionPaused;
        this.canManage = canManage;
        this.chunkLoaderActive = chunkLoaderActive;
        this.refreshSecondsRemaining = refreshSecondsRemaining;
        this.refreshRemainingTicks = refreshRemainingTicks;
        this.refreshTotalTicks = refreshTotalTicks;
        this.activeBankBalance = activeBankBalance;
        this.orders = orders;
        this.projects = projects;
        this.outboundZone = outboundZone;
        this.pageIndex = pageIndex;
        this.totalPages = totalPages;
        this.inboundUsed = inboundUsed;
        this.outboundUsed = outboundUsed;
        this.warehouseSlots = warehouseSlots;
        this.cpi = cpi;
        this.inflationState = inflationState;
        this.moneySupply = moneySupply;
        this.goodsCirculation = goodsCirculation;
        this.seasonKey = seasonKey;
        this.playerTierLevel = playerTierLevel;
        this.cpiHistory = cpiHistory;
        this.marketBoard = marketBoard;
        this.canUpgrade = canUpgrade;
        this.nextMinPop = nextMinPop;
        this.nextMinVol = nextMinVol;
        this.nextMinBal = nextMinBal;
        this.nextSinkCost = nextSinkCost;
        this.hasExpansion = hasExpansion;
        this.expProjectKey = expProjectKey;
        this.expBudget = expBudget;
        this.expAutoFulfill = expAutoFulfill;
        this.expMaterials = expMaterials;
        this.hasJob = hasJob;
        this.jobProjectKey = jobProjectKey;
        this.jobPlaced = jobPlaced;
        this.jobTotal = jobTotal;
        this.nearbyTreraStations = nearbyTreraStations;
        this.workforceCount = workforceCount;
        this.employedCount = employedCount;
        this.unemployedCount = unemployedCount;
        this.unemploymentPct = unemploymentPct;
        this.employmentBonusActive = employmentBonusActive;
        this.restockBonusPct = restockBonusPct;
        this.qtyBonusPct = qtyBonusPct;
        this.gatherSpeedMult = gatherSpeedMult;
        this.lowUnempThresholdPct = lowUnempThresholdPct;
        this.maxQueuedAid = maxQueuedAid;
        this.availableWorkplaces = availableWorkplaces;
        this.aidProjects = aidProjects;
        this.feedbackComponent = feedbackComponent == null ? Component.empty() : feedbackComponent;
        this.feedback = this.feedbackComponent.getString();
    }

    /** Builds a full village snapshot for Hub or Comm Terminal screens with translatable feedback. */
    public static S2CHubSyncPacket buildFor(
            ServerPlayer player,
            VillageRecord village,
            @Nullable CooperationHubBlockEntity hubBe,
            CooperationHubStorage.Zone zone,
            int pageIndex,
            String searchQuery,
            Component feedback
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        data.syncMacroAccountTotals();
        MacroEconomyEngine econ = data.economy();
        ServerLevel dimLevel = MoneteraForgeWorldManager.resolveLevel(player.getServer(), village.getDimensionId());
        if (dimLevel == null) {
            dimLevel = player.getServer().overworld();
        }
        Season season = SeasonSoftBridge.currentSeason(dimLevel);
        MneraConfig cfg = MneraRuntimeData.config();
        VillageEmploymentStats emp = village.getEmploymentStats();
        long dayTime = player.getServer().overworld().getDayTime();
        int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
        long refreshRemainingTicks = SupplyCycleClock.remainingRefreshTicks(
                dayTime, village.getLastDemandRefreshTick(), refreshTicks
        );
        int refreshSecs = (int) Math.max(0L, refreshRemainingTicks / 20L);

        MoneteraForgeWorldManager.ensureProjects(dimLevel, data, village);
        List<OrderDto> orderDtos = new ArrayList<>();
        for (VillageTradeOrder o : village.getActiveOrders()) {
            String displayTag = o.side() == OrderSide.VILLAGE_BUYS
                    ? MneraRuntimeData.goodsCatalog().deliveryTagLabel(o.displayHint(), o.itemId(), o.optionalTag(), true)
                    : "";
            orderDtos.add(new OrderDto(
                    o.orderId(),
                    o.side() == OrderSide.VILLAGE_BUYS,
                    o.itemId(),
                    o.enchantSpec(),
                    o.totalQty(),
                    o.fulfilledQty(),
                    o.unitPrice(),
                    o.autoFulfill(),
                    o.seasonalBonus(),
                    o.biomeSpecialty(),
                    displayTag
            ));
        }

        CooperationHubStorage storage = village.getStorage();
        CooperationHubStorage.PageResult page = storage.getPage(zone, pageIndex, WAREHOUSE_PAGE_SIZE, searchQuery);
        List<SlotDto> slotDtos = new ArrayList<>(page.slotIndices().size());
        for (int absSlot : page.slotIndices()) {
            var opt = storage.getSlot(absSlot);
            if (opt.isPresent()) {
                String rawNbt = opt.get().nbtJson();
                String compactNbt = (rawNbt != null && rawNbt.length() <= 256)
                        ? rawNbt
                        : (rawNbt != null && rawNbt.startsWith("enchant:") ? rawNbt.substring(0, 256) : "");
                slotDtos.add(new SlotDto(absSlot, opt.get().itemId(), opt.get().count(), compactNbt));
            } else {
                slotDtos.add(new SlotDto(absSlot, "", 0, ""));
            }
        }

        List<MacroEconomyEngine.PriceSnapshot> hist = econ.history();
        double[] histArr = new double[Math.max(1, hist.size())];
        if (hist.isEmpty()) {
            histArr[0] = econ.computeCpi();
        } else {
            for (int i = 0; i < hist.size(); i++) {
                histArr[i] = hist.get(i).cpiIndex();
            }
        }

        VillageLevelTable.UpgradeStatus upg = village.evaluateUpgrade(MneraRuntimeData.levelTable());
        int nPop = upg.targetSpec() == null ? 0 : upg.targetSpec().minPopulation();
        long nVol = upg.targetSpec() == null ? 0L : upg.targetSpec().minTradeVolume();
        long nBal = upg.targetSpec() == null ? 0L : upg.targetSpec().minVillageBalance();
        long nSink = upg.targetSpec() == null ? 0L : upg.targetSpec().upgradeCostSink();

        ExpansionDesire exp = village.getActiveExpansion();
        List<MatDto> matDtos = new ArrayList<>();
        if (exp != null) {
            for (Map.Entry<String, Integer> e : exp.requiredMaterials().entrySet()) {
                matDtos.add(new MatDto(
                        e.getKey(),
                        exp.deliveredMaterials().getOrDefault(e.getKey(), 0),
                        e.getValue()
                ));
            }
        }

        Optional<ConstructionJob> jobOpt = village.getActiveConstructionJob();
        List<String> treraStations = TreraSoftBridge.scanAllLogisticsStations(
                dimLevel, village.getDimensionId(), MneraIds.toMc(village.getHubPos()), TreraSoftBridge.DEFAULT_SCAN_RADIUS
        );

        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long playerBankBal = data.bank().getActiveBalance(player.getUUID());
        int ownerTier = data.resolveVillageOwnerTier(village).level();

        double liveCpi = econ.computeCpi();
        int unempPct = emp.workforceCount() <= 0 ? 0 : (int) Math.round(emp.unemploymentRate() * 100.0);
        boolean empBonusActive = emp.isLowUnemploymentBonusActive(cfg);
        int restockBonusPct = 0;
        int qtyBonusPct = empBonusActive
                ? (int) Math.round((emp.tradeQuantityMultiplier(cfg) - 1.0) * 100.0) : 0;
        double gatherSpeed = emp.gatherSpeedMultiplier(cfg);
        int thresholdPct = (int) Math.round(cfg.lowUnemploymentThreshold() * 100.0);

        List<WorkplaceDto> workplaceDtos = new ArrayList<>();
        for (WorkplaceSpec spec : MneraRuntimeData.workplaceCatalog().getAvailableAidProjects(MneraIds::blockExists)) {
            int priorBuilds = village.getTotalAidCountForProfession(spec.professionId());
            boolean limitReached = !village.canStartAidForProfession(spec.professionId());
            workplaceDtos.add(new WorkplaceDto(
                    spec.professionId(),
                    spec.workstationBlockId(),
                    spec.archetype().name(),
                    spec.displayNameFallback(),
                    WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.SMALL, liveCpi, cfg, priorBuilds),
                    WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.LARGE, liveCpi, cfg, priorBuilds),
                    spec.minVillageLevelSmall(),
                    spec.minVillageLevelLarge(),
                    spec.isUnlockedAtLevel(village.getLevel(), WorkplaceSize.SMALL),
                    spec.isUnlockedAtLevel(village.getLevel(), WorkplaceSize.LARGE),
                    limitReached
            ));
        }

        List<AidProjectDto> aidDtos = new ArrayList<>();
        for (AidConstructionProject proj : village.getAidProjects()) {
            Map<String, Integer> gathered = proj.displayedGatheredMaterials();
            List<MatDto> aidMats = new ArrayList<>(proj.requiredMaterials().size());
            for (Map.Entry<String, Integer> e : proj.requiredMaterials().entrySet()) {
                aidMats.add(new MatDto(e.getKey(), gathered.getOrDefault(e.getKey(), 0), e.getValue()));
            }
            aidDtos.add(new AidProjectDto(
                    proj.projectId(),
                    proj.professionId(),
                    proj.workstationBlockId(),
                    proj.archetype().name(),
                    proj.displayNameFallback(),
                    proj.size() == WorkplaceSize.LARGE,
                    village.aidState(proj),
                    MoneteraForgeWorldManager.resolveAidProgressPct(village, proj),
                    proj.paidIc(),
                    village.canCancelAid(proj),
                    aidMats
            ));
        }

        var projects = VillageLabor.snapshot(village, MoneteraForgeWorldManager.canManageVillage(player, data, village),
                cfg, MneraIds::findAllItemIdsForTag, dayTime, data.bank(), data.allVillages(), player.getUUID());
        for (Object entry : JsonLite.asArray(projects.get("rows"))) {
            var row = JsonLite.asObject(entry);
            if (OrderSide.VILLAGE_BUYS.name().equals(row.get("side"))) {
                row.put("optionalTag", MneraRuntimeData.goodsCatalog().deliveryTagLabel(JsonLite.getString(row, "id", ""),
                        JsonLite.getString(row, "itemId", ""), JsonLite.getString(row, "optionalTag", ""), true));
            }
        }
        return new S2CHubSyncPacket(
                village.getVillageId(),
                village.getVillageName(),
                village.getBiomeStyle().id(),
                village.getLevel(),
                village.getPopulation(),
                village.getCumulativeTradeVolume(),
                village.getVillageBalance(),
                village.getMayorState().getMayorName(),
                village.getMayorState().isPausedDueToDepopulation(),
                village.isExpansionPaused(),
                MoneteraForgeWorldManager.canManageVillage(player, data, village),
                hubBe != null && hubBe.isChunkLoaderActive(),
                refreshSecs,
                refreshRemainingTicks,
                refreshTicks,
                playerBankBal,
                orderDtos,
                projects,
                zone == CooperationHubStorage.Zone.OUTBOUND,
                page.pageIndex(),
                page.totalPages(),
                storage.getUsedSlotCount(CooperationHubStorage.Zone.INBOUND),
                storage.getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND),
                slotDtos,
                liveCpi,
                econ.getInflationState().name(),
                econ.totalMoneySupply(),
                econ.rollingGoodsCirculation(),
                season.key(),
                ownerTier,
                histArr,
                com.monetera.mnera.village.MarketBoard.snapshot(econ, village, cfg, season.key(),
                        ownerTier, player.getServer().overworld().getGameTime()),
                upg.eligible(),
                nPop,
                nVol,
                nBal,
                nSink,
                exp != null,
                exp == null ? "" : VillageIds.displayKey(exp.projectTypeId()),
                exp == null ? 0L : exp.constructionBudgetCost(),
                exp != null && exp.autoFulfill(),
                matDtos,
                jobOpt.isPresent(),
                jobOpt.map(village::buildKey).orElse(""),
                jobOpt.map(ConstructionJob::getPlacedCount).orElse(0),
                jobOpt.map(ConstructionJob::getTotalBlocks).orElse(0),
                treraStations,
                emp.workforceCount(),
                emp.employedCount(),
                emp.unemployedCount(),
                unempPct,
                empBonusActive,
                restockBonusPct,
                qtyBonusPct,
                gatherSpeed,
                thresholdPct,
                cfg.maxQueuedAidProjects(),
                workplaceDtos,
                aidDtos,
                feedback
        );
    }

    private static String clip(@Nullable String s, int maxLen) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    public static void encode(S2CHubSyncPacket p, FriendlyByteBuf buf) {
        buf.writeUUID(p.villageId);
        buf.writeUtf(clip(p.villageName, 64), 64);
        buf.writeUtf(clip(p.biomeStyleId, 32), 32);
        buf.writeVarInt(p.level);
        buf.writeVarInt(p.population);
        buf.writeVarLong(p.cumulativeVolume);
        buf.writeVarLong(p.villageBalance);
        buf.writeUtf(clip(p.mayorName, 64), 64);
        buf.writeBoolean(p.depopulatedPaused);
        buf.writeBoolean(p.expansionPaused);
        buf.writeBoolean(p.canManage);
        buf.writeBoolean(p.chunkLoaderActive);
        buf.writeVarInt(p.refreshSecondsRemaining);
        buf.writeVarLong(p.refreshRemainingTicks);
        buf.writeVarLong(p.refreshTotalTicks);
        buf.writeVarLong(p.activeBankBalance);
        buf.writeUtf(JsonLite.toJson(p.projects), 32767);

        int orderCount = Math.min(64, p.orders.size());
        buf.writeVarInt(orderCount);
        for (int i = 0; i < orderCount; i++) {
            OrderDto o = p.orders.get(i);
            buf.writeUtf(clip(o.orderId(), 64), 64);
            buf.writeBoolean(o.isVillageBuy());
            buf.writeUtf(clip(o.itemId(), 96), 96);
            buf.writeUtf(clip(o.enchantSpec(), 64), 64);
            buf.writeVarInt(o.totalQty());
            buf.writeVarInt(o.fulfilledQty());
            buf.writeVarLong(o.unitPrice());
            buf.writeBoolean(o.autoFulfill());
            buf.writeBoolean(o.seasonalBonus());
            buf.writeBoolean(o.biomeSpecialty());
            buf.writeUtf(clip(o.optionalTag(), 256), 256);
        }

        buf.writeBoolean(p.outboundZone);
        buf.writeVarInt(p.pageIndex);
        buf.writeVarInt(p.totalPages);
        buf.writeVarInt(p.inboundUsed);
        buf.writeVarInt(p.outboundUsed);
        int slotCount = Math.min(64, p.warehouseSlots.size());
        buf.writeVarInt(slotCount);
        for (int i = 0; i < slotCount; i++) {
            SlotDto s = p.warehouseSlots.get(i);
            buf.writeVarInt(s.absSlot());
            buf.writeUtf(clip(s.itemId(), 96), 96);
            buf.writeVarInt(s.count());
            buf.writeUtf(clip(s.nbtJson(), 256), 256);
        }

        buf.writeDouble(Double.isFinite(p.cpi) ? p.cpi : 1.0);
        buf.writeUtf(clip(p.inflationState, 32), 32);
        buf.writeVarLong(p.moneySupply);
        buf.writeDouble(Double.isFinite(p.goodsCirculation) ? p.goodsCirculation : 0.0);
        buf.writeUtf(clip(p.seasonKey, 16), 16);
        buf.writeVarInt(p.playerTierLevel);
        int histLen = Math.min(64, p.cpiHistory.length);
        buf.writeVarInt(histLen);
        for (int i = 0; i < histLen; i++) {
            double v = p.cpiHistory[i];
            buf.writeDouble(Double.isFinite(v) ? v : 1.0);
        }

        buf.writeUtf(JsonLite.toJson(p.marketBoard), 8192);
        buf.writeBoolean(p.canUpgrade);
        buf.writeVarInt(p.nextMinPop);
        buf.writeVarLong(p.nextMinVol);
        buf.writeVarLong(p.nextMinBal);
        buf.writeVarLong(p.nextSinkCost);

        buf.writeBoolean(p.hasExpansion);
        buf.writeUtf(clip(p.expProjectKey, 48), 48);
        buf.writeVarLong(p.expBudget);
        buf.writeBoolean(p.expAutoFulfill);
        int matCount = Math.min(32, p.expMaterials.size());
        buf.writeVarInt(matCount);
        for (int i = 0; i < matCount; i++) {
            MatDto m = p.expMaterials.get(i);
            buf.writeUtf(clip(m.itemId(), 96), 96);
            buf.writeVarInt(m.delivered());
            buf.writeVarInt(m.required());
        }

        buf.writeBoolean(p.hasJob);
        buf.writeUtf(clip(p.jobProjectKey, 48), 48);
        buf.writeVarInt(p.jobPlaced);
        buf.writeVarInt(p.jobTotal);
        int lc2Count = Math.min(16, p.nearbyTreraStations.size());
        buf.writeVarInt(lc2Count);
        for (int i = 0; i < lc2Count; i++) {
            buf.writeUtf(clip(p.nearbyTreraStations.get(i), 64), 64);
        }
        buf.writeVarInt(p.workforceCount);
        buf.writeVarInt(p.employedCount);
        buf.writeVarInt(p.unemployedCount);
        buf.writeVarInt(p.unemploymentPct);
        buf.writeBoolean(p.employmentBonusActive);
        buf.writeVarInt(p.restockBonusPct);
        buf.writeVarInt(p.qtyBonusPct);
        buf.writeDouble(Double.isFinite(p.gatherSpeedMult) ? p.gatherSpeedMult : 1.0);
        buf.writeVarInt(p.lowUnempThresholdPct);
        buf.writeVarInt(p.maxQueuedAid);
        int wpCount = Math.min(128, p.availableWorkplaces.size());
        buf.writeVarInt(wpCount);
        for (int i = 0; i < wpCount; i++) {
            WorkplaceDto wp = p.availableWorkplaces.get(i);
            buf.writeUtf(clip(wp.professionId(), 96), 96);
            buf.writeUtf(clip(wp.workstationBlockId(), 96), 96);
            buf.writeUtf(clip(wp.archetypeName(), 32), 32);
            buf.writeUtf(clip(wp.displayNameFallback(), 64), 64);
            buf.writeVarLong(wp.costSmallUc());
            buf.writeVarLong(wp.costLargeUc());
            buf.writeVarInt(wp.minLevelSmall());
            buf.writeVarInt(wp.minLevelLarge());
            buf.writeBoolean(wp.smallUnlocked());
            buf.writeBoolean(wp.largeUnlocked());
            buf.writeBoolean(wp.aidLimitReached());
        }
        int aidCount = Math.min(16, p.aidProjects.size());
        buf.writeVarInt(aidCount);
        for (int i = 0; i < aidCount; i++) {
            AidProjectDto aid = p.aidProjects.get(i);
            buf.writeUtf(clip(aid.projectId(), 64), 64);
            buf.writeUtf(clip(aid.professionId(), 96), 96);
            buf.writeUtf(clip(aid.workstationBlockId(), 96), 96);
            buf.writeUtf(clip(aid.archetypeName(), 32), 32);
            buf.writeUtf(clip(aid.displayNameFallback(), 64), 64);
            buf.writeBoolean(aid.large());
            buf.writeUtf(clip(aid.statusName(), 24), 24);
            buf.writeVarInt(aid.progressPct());
            buf.writeVarLong(aid.paidIc());
            buf.writeBoolean(aid.canCancel());
            int amCount = Math.min(32, aid.materials().size());
            buf.writeVarInt(amCount);
            for (int k = 0; k < amCount; k++) {
                MatDto m = aid.materials().get(k);
                buf.writeUtf(clip(m.itemId(), 96), 96);
                buf.writeVarInt(m.delivered());
                buf.writeVarInt(m.required());
            }
        }
        buf.writeComponent(p.feedbackComponent);
    }

    public static S2CHubSyncPacket decode(FriendlyByteBuf buf) {
        UUID vid = buf.readUUID();
        String name = buf.readUtf(64);
        String biome = buf.readUtf(32);
        int lv = buf.readVarInt();
        int pop = buf.readVarInt();
        long vol = buf.readVarLong();
        long bal = buf.readVarLong();
        String mayor = buf.readUtf(64);
        boolean depop = buf.readBoolean();
        boolean expPaused = buf.readBoolean();
        boolean manage = buf.readBoolean();
        boolean chunk = buf.readBoolean();
        int refSecs = buf.readVarInt();
        long refRemTicks = buf.readVarLong();
        long refTotTicks = buf.readVarLong();
        long bankBal = buf.readVarLong();
        Map<String, Object> projects = JsonLite.parseObject(buf.readUtf(32767));

        int oCount = Math.min(64, buf.readVarInt());
        List<OrderDto> orders = new ArrayList<>(oCount);
        for (int i = 0; i < oCount; i++) {
            orders.add(new OrderDto(
                    buf.readUtf(64),
                    buf.readBoolean(),
                    buf.readUtf(96),
                    buf.readUtf(64),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarLong(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readUtf(256)
            ));
        }

        boolean outZone = buf.readBoolean();
        int pIdx = buf.readVarInt();
        int totPages = buf.readVarInt();
        int inUsed = buf.readVarInt();
        int outUsed = buf.readVarInt();
        int sCount = Math.min(64, buf.readVarInt());
        List<SlotDto> slots = new ArrayList<>(sCount);
        for (int i = 0; i < sCount; i++) {
            slots.add(new SlotDto(buf.readVarInt(), buf.readUtf(96), buf.readVarInt(), buf.readUtf(256)));
        }

        double cpi = buf.readDouble();
        String inf = buf.readUtf(32);
        long ms = buf.readVarLong();
        double gc = buf.readDouble();
        String season = buf.readUtf(16);
        int tier = buf.readVarInt();
        int hLen = Math.min(64, buf.readVarInt());
        double[] hist = new double[hLen];
        for (int i = 0; i < hLen; i++) {
            hist[i] = buf.readDouble();
        }

        Map<String, Object> board = JsonLite.parseObject(buf.readUtf(8192));
        boolean canUpg = buf.readBoolean();
        int nPop = buf.readVarInt();
        long nVol = buf.readVarLong();
        long nBal = buf.readVarLong();
        long nSink = buf.readVarLong();

        boolean hasExp = buf.readBoolean();
        String expProj = buf.readUtf(48);
        long expBud = buf.readVarLong();
        boolean expAuto = buf.readBoolean();
        int mCount = Math.min(32, buf.readVarInt());
        List<MatDto> mats = new ArrayList<>(mCount);
        for (int i = 0; i < mCount; i++) {
            mats.add(new MatDto(buf.readUtf(96), buf.readVarInt(), buf.readVarInt()));
        }

        boolean hasJob = buf.readBoolean();
        String jobProj = buf.readUtf(48);
        int jobPlaced = buf.readVarInt();
        int jobTotal = buf.readVarInt();
        int lc2Count = Math.min(16, buf.readVarInt());
        List<String> lc2 = new ArrayList<>(lc2Count);
        for (int i = 0; i < lc2Count; i++) {
            lc2.add(buf.readUtf(64));
        }
        int wf = buf.readVarInt();
        int empCnt = buf.readVarInt();
        int unempCnt = buf.readVarInt();
        int unempPct = buf.readVarInt();
        boolean bonusAct = buf.readBoolean();
        int restockPct = buf.readVarInt();
        int qtyPct = buf.readVarInt();
        double gatherMult = buf.readDouble();
        int threshPct = buf.readVarInt();
        int maxAid = buf.readVarInt();
        int wpCount = Math.min(128, buf.readVarInt());
        List<WorkplaceDto> wps = new ArrayList<>(wpCount);
        for (int i = 0; i < wpCount; i++) {
            wps.add(new WorkplaceDto(
                    buf.readUtf(96),
                    buf.readUtf(96),
                    buf.readUtf(32),
                    buf.readUtf(64),
                    buf.readVarLong(),
                    buf.readVarLong(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean()
            ));
        }
        int aidCount = Math.min(16, buf.readVarInt());
        List<AidProjectDto> aids = new ArrayList<>(aidCount);
        for (int i = 0; i < aidCount; i++) {
            String pId = buf.readUtf(64);
            String profId = buf.readUtf(96);
            String wsId = buf.readUtf(96);
            String arch = buf.readUtf(32);
            String fbName = buf.readUtf(64);
            boolean large = buf.readBoolean();
            String status = buf.readUtf(24);
            int prog = buf.readVarInt();
            long paid = buf.readVarLong();
            boolean cancel = buf.readBoolean();
            int amCount = Math.min(32, buf.readVarInt());
            List<MatDto> ams = new ArrayList<>(amCount);
            for (int k = 0; k < amCount; k++) {
                ams.add(new MatDto(buf.readUtf(96), buf.readVarInt(), buf.readVarInt()));
            }
            aids.add(new AidProjectDto(pId, profId, wsId, arch, fbName, large, status, prog, paid, cancel, ams));
        }
        Component fb = buf.readComponent();

        return new S2CHubSyncPacket(
                vid, name, biome, lv, pop, vol, bal, mayor, depop, expPaused, manage, chunk,
                refSecs, refRemTicks, refTotTicks, bankBal, orders, projects, outZone, pIdx, totPages, inUsed, outUsed, slots,
                cpi, inf, ms, gc, season, tier, hist, board, canUpg, nPop, nVol, nBal, nSink,
                hasExp, expProj, expBud, expAuto, mats, hasJob, jobProj, jobPlaced, jobTotal, lc2,
                wf, empCnt, unempCnt, unempPct, bonusAct, restockPct, qtyPct, gatherMult,
                threshPct, maxAid, wps, aids, fb
        );
    }

    public static void handle(S2CHubSyncPacket pkt, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MneraClientHandlers.handleHubSync(pkt));
        ctx.setPacketHandled(true);
    }
}
