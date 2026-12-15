package com.monetera.mnera.village;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.api.commerce.BiomeStyleRegistry.BiomeStyleSpec;
import com.monetera.mnera.api.commerce.ProjectTypeRegistry.ProjectTypeSpec;
import com.monetera.mnera.api.commerce.WorkplaceArchetypeRegistry.ArchetypeSpec;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RegisteredConstructionTest {
    private static final TerrainProbe FLAT = new TerrainProbe() {
        public int getSurfaceY(int x, int z) { return 64; }
        public boolean isNaturalReplaceable(int x, int y, int z) { return y > 64; }
        public boolean isSolidFoundation(int x, int y, int z) { return y <= 64; }
        public boolean isProtectedOrOccupied(int x, int y, int z) { return false; }
        public boolean isWaterSurface(int x, int z) { return false; }
    };

    private final VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Cherry",
            new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
    private final BiomeStyleSpec style = new BiomeStyleSpec("orchard:cherry", BiomeStyle.DESERT.palette(),
            Set.of("orchard:grove"), Set.of(), BiomeStyle.PLAINS);

    @AfterEach
    void reset() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void registeredPaletteAndProjectSurviveMissingProviders() {
        var planner = new ExpansionPlanner();
        assertEquals("mnera:plains", village.getBiomeStyleId());
        assertEquals(BiomeStyle.SNOWY, BiomeStyle.fromBiomeId("minecraft:grove"));
        MoneteraApi.biomeStyles().register(style);
        village.setBiomeStyleId(VillageIds.biome("orchard:grove").id());
        assertEquals(style.id(), village.getBiomeStyleId());
        assertEquals(BiomeStyle.PLAINS, village.getBiomeStyle());
        assertSame(style.palette(), village.palette());
        var road = MoneteraApi.projectTypes().getById("ROAD_AND_LAMPS").orElseThrow();
        var layout = VillageArchitectureCatalog.getRegisteredBlueprint(village, road);
        assertTrue(layout.placements().stream().anyMatch(p -> p.blockStateSpec().equals(style.palette().roadPrimary())));
        var addon = new ProjectTypeSpec("orchard:garden", 1, 0, 0, false, false, false, false, 71, null,
                ignored -> Map.of("orchard:sapling", 3), actual -> {
                    assertEquals(style.id(), actual.id());
                    return layout;
                });
        MoneteraApi.projectTypes().register(addon);
        village.addOccupiedZone(Aabb3i.of(30, 64, 30, 32, 67, 32));
        assertEquals(addon.id(), planner.selectNextProject(village, false).id());
        var desire = ExpansionDesire.createRegistered("order", addon, village, false).withAutoFulfill(true);
        assertEquals(addon.id(), desire.projectTypeId());
        assertEquals(71, desire.constructionBudgetCost());
        assertEquals(Map.of("orchard:sapling", 3), desire.requiredMaterials());
        var plan = planner.planRegistered(village, addon.id(), FLAT, "orchard_job");
        assertTrue(plan.success(), plan.failureReason());
        assertEquals(addon.id(), plan.job().getProjectTypeId());
        assertEquals(style.id(), plan.job().getBiomeStyleId());
        assertTrue(planner.commitPlan(village, plan, 0));
        MoneteraApi.projectTypes().unregister(addon.id());
        assertFalse(desire.available());
        village.getStorage().insertExternal("orchard:sapling", 3, "");
        assertSame(desire, desire.pullAvailableFromInbound(village.getStorage()));
        assertEquals(3, village.getStorage().countInInbound("orchard:sapling"));
        assertTrue(ConstructionJob.runnable(village, FLAT, 1).isEmpty());
        assertFalse(planner.planRegistered(village, addon.id(), FLAT, "missing_project").success());
        MoneteraApi.projectTypes().register(addon);
        MoneteraApi.biomeStyles().unregister(style.id());
        assertTrue(village.style().isEmpty());
        assertTrue(ConstructionJob.runnable(village, FLAT, 1).isEmpty());
        assertFalse(planner.planRegistered(village, addon.id(), FLAT, "missing_biome").success());
        MoneteraApi.biomeStyles().register(style);
        assertTrue(desire.available());
        assertFalse(new VillageResources(id -> !id.equals("orchard:sapling"), id -> true).supports(village, desire));
        assertFalse(new VillageResources(id -> true, id -> !id.equals(style.palette().roadPrimary())).supports(village, desire));
        assertTrue(new VillageResources(id -> true, id -> true).supports(village, desire));
        assertSame(plan.job(), ConstructionJob.runnable(village, FLAT, 1).orElseThrow());
    }

    @Test
    void unknownArchetypeKeepsItsIdAndResumesWithRegisteredMaterials() {
        var garden = new ArchetypeSpec("orchard:garden", "orchard.garden", WorkplaceArchetype.FARMER,
                (biome, size) -> Map.of("orchard:plant", 3));
        var decoded = WorkplaceSpec.fromDataMap(Map.of("archetype", garden.id(), "professionId", "orchard:planter",
                "workstationBlockId", "minecraft:composter"));
        assertFalse(decoded.hasArchetype());
        assertEquals(garden.id(), decoded.toDataMap().get("archetype"));
        var spec = WorkplaceSpec.fromDataMap(decoded.withEnabled(false).withEnabled(true).toDataMap());
        var planner = new ExpansionPlanner();
        assertFalse(CivicPlanner.planAid(planner, village, spec, WorkplaceSize.SMALL, FLAT, "aid", null).success());
        MoneteraApi.workplaceArchetypes().register(garden);
        assertEquals(WorkplaceArchetype.FARMER, spec.archetype());
        var aid = AidConstructionProject.create("aid", spec, WorkplaceSize.SMALL, village.getBiomeStyle(),
                10, 100, null, null, null, false, village.palette());
        assertEquals(3, aid.requiredMaterials().get("orchard:plant"));
        var resources = new VillageResources(id -> !id.equals("orchard:plant"), id -> true);
        assertTrue(resources.prepareAid(village, () -> aid).isEmpty());
        assertTrue(resources.prepareAid(village, () -> { throw new IllegalStateException("invalid bill"); }).isEmpty());
        var building = aid.advanceGathering(100).withBuilding("job");
        assertEquals(garden.id(), building.toWorkplaceSpec().archetypeId());
        assertEquals(garden.id(), building.toWorkplaceSpec().toDataMap().get("archetype"));
        MoneteraApi.workplaceArchetypes().unregister(garden.id());
        assertFalse(building.toWorkplaceSpec().hasArchetype());
        MoneteraApi.workplaceArchetypes().register(garden);
        assertTrue(building.toWorkplaceSpec().hasArchetype());
    }

    @Test
    void cashPreflightRejectsBeforeChangingStorageOrOrders() {
        String oak = "minecraft:oak_log";
        village.establishPartnership(UUID.randomUUID(), null, 100);
        village.setActiveOrders(List.of(
                new VillageTradeOrder("buy", OrderSide.VILLAGE_BUYS, oak, "", "", 2, 0, 7, 0, 168000, false, false),
                new VillageTradeOrder("sell", OrderSide.VILLAGE_SELLS, oak, "", "", 2, 0, 9, 0, 168000, false, false)));
        village.getStorage().insertExternal(oak, 2, "");
        long before = village.getVillageBalance();
        var quoted = new AtomicLong();
        var buy = village.executeBuyOrderAndRecord("buy", 1, null, new MacroEconomyEngine(), GoodsCatalog.createDefault(),
                amount -> { quoted.set(amount); return false; });
        assertFalse(buy.success());
        assertEquals(7, quoted.get());
        assertEquals(2, village.getStorage().countInInbound(oak));
        var sell = village.executeSellOrderToOutbound("sell", 1, "", 64, 100,
                amount -> { quoted.set(amount); return false; });
        assertFalse(sell.success());
        assertEquals(9, quoted.get());
        assertTrue(village.getStorage().getSlot(500).isEmpty());
        assertEquals(before, village.getVillageBalance());
        assertTrue(village.getActiveOrders().stream().allMatch(order -> order.fulfilledQty() == 0));
    }
}
