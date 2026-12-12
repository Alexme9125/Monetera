package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.network.S2CTerminalSyncPacket;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Normalizes the typed Forge packet once per sync for the shared terminal view. */
final class ForgeTerminalSnapshot {
    private ForgeTerminalSnapshot() {}

    static Map<String, Object> view(S2CTerminalSyncPacket packet) {
        if (packet == null) return Map.of();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("energyEu", packet.batteryEu);
        root.put("maxEu", packet.maxBatteryEu);
        root.put("boundVillages", packet.boundVillages.stream().map(v -> Map.of(
                "id", v.villageId().toString(), "name", v.name(), "level", v.level(),
                "biome", v.biomeStyleId(), "partnered", v.partnered(), "depopulated", v.depopulated())).toList());
        if (packet.activeIndex >= 0 && packet.activeIndex < packet.boundVillages.size()) {
            root.put("selectedId", packet.boundVillages.get(packet.activeIndex).villageId().toString());
        }
        S2CHubSyncPacket v = packet.selectedVillage;
        if (v == null) return root;
        Map<String, Object> village = new LinkedHashMap<>();
        root.put("selectedVillage", village);
        village.put("villageId", v.villageId.toString());
        village.put("villageName", v.villageName);
        village.put("level", v.level);
        village.put("biome", v.biomeStyleId);
        village.put("season", v.seasonKey);
        village.put("refreshRemainingTicks", v.refreshRemainingTicks);
        village.put("playerBankBalance", v.activeBankBalance);
        village.put("villageBalance", v.villageBalance);
        village.put("projects", v.projects);
        village.put("orders", v.orders.stream().map(ForgeTerminalSnapshot::order).toList());
        village.put("inboundUsed", v.inboundUsed);
        village.put("outboundUsed", v.outboundUsed);
        village.put("inboundSummary", stock(packet.inboundSummary));
        village.put("outboundSummary", stock(packet.outboundSummary));
        village.put("population", v.population);
        village.put("tradeVolume", v.cumulativeVolume);
        village.put("canUpgrade", v.canUpgrade);
        village.put("nextMinPop", v.nextMinPop);
        village.put("nextMinVol", v.nextMinVol);
        village.put("nextMinBal", v.nextMinBal);
        village.put("nextUpgradeCost", v.nextSinkCost);
        village.put("expansionPaused", v.expansionPaused);
        village.put("depopPaused", v.depopulatedPaused);
        village.put("treraStations", v.nearbyTreraStations);
        if (v.hasExpansion) village.put("expansionDesire", Map.of(
                "projectType", v.expProjectKey, "budget", v.expBudget, "autoFulfill", v.expAutoFulfill,
                "required", materials(v.expMaterials, true), "delivered", materials(v.expMaterials, false)));
        if (v.hasJob) village.put("activeBuild", Map.of("projectType", v.jobProjectKey,
                "progressPct", v.jobTotal <= 0 ? 0 : (int) (100L * v.jobPlaced / v.jobTotal)));
        village.put("workforceCount", v.workforceCount);
        village.put("unemploymentPct", v.unemploymentPct);
        village.put("unemployedCount", v.unemployedCount);
        village.put("bonusActive", v.employmentBonusActive);
        village.put("qtyBonusPct", v.qtyBonusPct);
        village.put("gatherSpeedMult", v.gatherSpeedMult);
        village.put("lowUnempThresholdPct", v.lowUnempThresholdPct);
        village.put("maxAidQueue", v.maxQueuedAid);
        village.put("workplaces", v.availableWorkplaces.stream().map(w -> Map.ofEntries(
                Map.entry("professionId", w.professionId()), Map.entry("workstationBlockId", w.workstationBlockId()),
                Map.entry("archetype", w.archetypeName()), Map.entry("displayNameFallback", w.displayNameFallback()),
                Map.entry("costSmallUc", w.costSmallUc()), Map.entry("costLargeUc", w.costLargeUc()),
                Map.entry("minLevelSmall", w.minLevelSmall()), Map.entry("minLevelLarge", w.minLevelLarge()), Map.entry("smallUnlocked", w.smallUnlocked()),
                Map.entry("largeUnlocked", w.largeUnlocked()), Map.entry("aidLimitReached", w.aidLimitReached()))).toList());
        village.put("aidProjects", v.aidProjects.stream().map(ForgeTerminalSnapshot::project).toList());
        return root;
    }

    private static Map<String, Object> stock(List<S2CTerminalSyncPacket.StockEntry> entries) {
        Map<String, Object> totals = new LinkedHashMap<>();
        for (var e : entries) totals.put(e.itemId(), e.count());
        return totals;
    }

    private static Map<String, Object> materials(List<S2CHubSyncPacket.MatDto> materials, boolean required) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (var m : materials) result.put(m.itemId(), required ? m.required() : m.delivered());
        return result;
    }

    private static Map<String, Object> order(S2CHubSyncPacket.OrderDto row) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", row.orderId());
        data.put("side", row.isVillageBuy() ? "VILLAGE_BUYS" : "VILLAGE_SELLS");
        data.put("itemId", row.itemId());
        data.put("enchantSpec", row.enchantSpec());
        data.put("totalQty", row.totalQty());
        data.put("fulfilledQty", row.fulfilledQty());
        data.put("unitPrice", row.unitPrice());
        data.put("autoFulfill", row.autoFulfill());
        data.put("seasonalBonus", row.seasonalBonus());
        data.put("biomeSpecialty", row.biomeSpecialty());
        data.put("optionalTag", row.optionalTag());
        return data;
    }

    private static Map<String, Object> project(S2CHubSyncPacket.AidProjectDto row) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", row.projectId());
        data.put("professionId", row.professionId());
        data.put("workstationBlockId", row.workstationBlockId());
        data.put("archetype", row.archetypeName());
        data.put("displayNameFallback", row.displayNameFallback());
        data.put("size", row.large() ? "LARGE" : "SMALL");
        data.put("status", row.statusName());
        data.put("progressPct", row.progressPct());
        data.put("canCancel", row.canCancel());
        data.put("requiredMaterials", materials(row.materials(), true));
        data.put("gatheredMaterials", materials(row.materials(), false));
        return data;
    }
}
