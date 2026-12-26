package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.monetera.mnera.village.VillageRelocation.Building;
import com.monetera.mnera.village.VillageRelocation.Resident;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

final class VillageRelocationTest {
    private final BlockPos3i destination = new BlockPos3i(208, 65, 0);
    private final VillageRecord town = town(5);
    private final WorkplaceCatalog catalog = WorkplaceCatalog.createDefault();
    private final Building cottage = new Building(ProjectType.SMALL_COTTAGE, "", 24, -12, false);
    private final Resident person = new Resident(UUID.randomUUID(), "a".repeat(75000));
    private final List<Building> source =
            List.of(
                    cottage,
                    new Building(ProjectType.MEDIUM_RESIDENCE, "", 15, 16, true),
                    new Building(
                            ProjectType.AID_WORKPLACE_LARGE, "minecraft:farmer", 0, 24, false));
    private final VillageRelocation move =
            new VillageRelocation(UUID.randomUUID(), "mnera:taiga", source, List.of(person));

    private static VillageRecord town(int level) {
        var v =
                new VillageRecord(
                        UUID.randomUUID(),
                        "minecraft:overworld",
                        "Elm",
                        new BlockPos3i(0, 65, 0),
                        BiomeStyle.TAIGA);
        v.establishPartnership(UUID.randomUUID(), null, 500);
        v.setHubDeployed(true);
        v.setLevel(level);
        return v;
    }

    @Test
    void recoveryPaysOnlyForVerifiedBuildingsAndNeverCreatesStacks() {
        var stock = town.getStorage();
        stock.insertExternal("minecraft:oak_log", 64, "");
        var before = stock.exportSnapshot();
        var bag = new HashMap<Integer, SlotStack>();
        bag.put(3, SlotStack.of("minecraft:oak_planks", 64));
        var bill =
                VillageRelocation.quote(
                        source, 5, stock, bag, null, List.of(cottage, source.get(2)));
        assertEquals(375, bill.fee());
        assertEquals(List.of(40, 120, 80, 20, 9), bill.required());
        assertEquals(List.of(12, 36, 24, 6, 1), bill.recovered());
        assertEquals(List.of(28, 0, 0, 0, 0), bill.stored());
        assertEquals(List.of(0, 64, 0, 0, 0), bill.carried());
        assertFalse(bill.ready());
        assertEquals(before, stock.exportSnapshot());
        assertEquals(64, bag.get(3).count());
        var all = VillageRelocation.quote(source, 5, stock, bag, null, source);
        assertEquals(List.of(20, 60, 40, 10, 4), all.recovered());
        assertEquals(60, all.carried().get(1));
        assertEquals(
                List.of(0, 0, 0, 0, 0),
                VillageRelocation.quote(source, 5, stock, bag, null).recovered());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        VillageRelocation.quote(
                                source, 5, stock, bag, null, List.of(cottage, cottage)));
    }

    @Test
    void onlyCompletedShellsAreRecordedAndNewSitesReplaceThem() {
        var planner = new ExpansionPlanner();
        var start = planner.plan(town, ProjectType.SMALL_COTTAGE, new Ground(), "original");
        assertTrue(planner.commitPlan(town, start, 1));
        var job = start.job();
        var box = job.getBoundingBox();
        var plans = town.planning();
        assertTrue(plans.constructed(box).isEmpty());
        plans.completed(job);
        var before = plans.constructed(box);
        assertFalse(before.isEmpty());
        assertTrue(before.values().stream().anyMatch(s -> s.endsWith("_bed")));
        assertFalse(before.containsValue("minecraft:dirt_path"));
        plans.restore(plans.save());
        assertEquals(before, plans.constructed(box));
        town.clearConstructionQueue();
        town.pack(move);
        var layout =
                move.plan(town, destination, "mnera:plains", new Ground(), catalog, List.of(town));
        assertNotNull(layout);
        town.settle(move, destination, layout, 12);
        plans.restore(plans.save());
        assertTrue(plans.constructed(box).isEmpty());
        for (var rebuilt : layout.jobs())
            assertFalse(plans.constructed(rebuilt.getBoundingBox()).isEmpty());
    }

    @Test
    void membershipIsWorldOwnedAndCannotBeRedeemedTwice() {
        var high = town(6);
        assertThrows(IllegalStateException.class, () -> high.pack(move));
        var unsettled = town(3);
        var job =
                new ExpansionPlanner()
                        .plan(unsettled, ProjectType.SMALL_COTTAGE, new Ground(), "job");
        assertTrue(new ExpansionPlanner().commitPlan(unsettled, job, 3));
        assertThrows(IllegalStateException.class, () -> unsettled.pack(move));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new VillageRelocation(
                                UUID.randomUUID(), "mnera:taiga", source, List.of(person, person)));
        town.getStorage().depositToOutbound("minecraft:diamond", 5, "");
        var owner = town.getOwnerPlayerUuid();
        var id = town.getVillageId();
        town.addOccupiedZone(Aabb3i.singleBlock(town.getHubPos()));
        town.addReservedTreraPad(town.getHubPos());
        town.setPopulation(1);
        town.pack(move);
        town.terminatePartnership();
        assertTrue(town.isPartnered());
        assertEquals(0, town.tryUpgrade());
        assertFalse(town.canGenerateOrders());
        assertFalse(town.isHubDeployed());
        assertEquals(0, town.getPopulation());
        assertTrue(town.inTransit());
        assertFalse(
                new ExpansionPlanner()
                        .plan(town, ProjectType.SMALL_COTTAGE, new Ground(), "job")
                        .success());
        assertThrows(IllegalStateException.class, () -> town.pack(move));
        var restored = town(5);
        restored.loadRelocation(town.saveRelocation());
        assertEquals(move, restored.relocation());
        assertFalse(restored.isHubDeployed());
        var plan =
                move.plan(town, destination, "mnera:plains", new Ground(), catalog, List.of(town));
        assertNotNull(plan);
        assertEquals(3, plan.jobs().size());
        assertFalse(plan.paving().isEmpty());
        assertTrue(
                plan.cells().size()
                        > plan.jobs().stream().mapToInt(ConstructionJob::getTotalBlocks).sum());
        assertFalse(plan.cells().containsKey(destination));
        assertTrue(plan.cells().values().stream().anyMatch(s -> s.contains(":oak_door[")));
        town.settle(move, destination, plan, 5000);
        assertFalse(town.inTransit());
        assertEquals(id, town.getVillageId());
        assertEquals(owner, town.getOwnerPlayerUuid());
        assertEquals(5, town.getLevel());
        assertEquals(500, town.getVillageBalance());
        assertEquals(5, town.getStorage().countInOutbound("minecraft:diamond"));
        assertTrue(town.getReservedTreraPads().isEmpty());
        assertEquals(3, town.getOccupiedZones().size());
        assertEquals(1, town.getPopulation());
        assertEquals(BiomeStyle.PLAINS, town.getBiomeStyle());
        assertTrue(town.isHubDeployed());
        assertEquals("", town.saveRelocation());
        assertThrows(IllegalStateException.class, () -> town.settle(move, destination, plan, 5001));
    }

    @Test
    void failedSurveyCannotStripTheManifestOrOverwriteANeighbour() {
        town.pack(move);
        var ground = new Ground();
        var a = move.plan(town, destination, "mnera:desert", ground, catalog, List.of(town));
        var b = move.plan(town, destination, "mnera:desert", ground, catalog, List.of(town));
        assertNotNull(a);
        assertTrue(a.sameSite(b));
        assertFalse(
                a.sameSite(
                        move.plan(
                                town,
                                destination,
                                move.sourceStyle(),
                                ground,
                                catalog,
                                List.of(town))));
        var near = town(1);
        near.setHubPos(destination.offset(90, 0, 0));
        assertNull(
                move.plan(town, destination, "mnera:desert", ground, catalog, List.of(town, near)));
        ground.blocked = true;
        assertNull(move.plan(town, destination, "mnera:desert", ground, catalog, List.of(town)));
        assertEquals(move, town.relocation());
        assertEquals(new BlockPos3i(0, 65, 0), town.getHubPos());
        var lost = town(1);
        lost.loadRelocation("broken");
        assertTrue(lost.inTransit());
        assertEquals("broken", lost.saveRelocation());
    }

    @Test
    void quoteIsReadOnlyUsesInboundFirstAndNeverUsesSalesOrNamedStacks() {
        var stock = town.getStorage();
        stock.insertExternal("minecraft:oak_log", 4, "");
        stock.insertExternal("minecraft:cobblestone", 16, "");
        stock.insertExternal("minecraft:glass_pane", 4, "");
        stock.insertExternal("minecraft:oak_planks", 24, "");
        stock.insertExternal("minecraft:white_wool", 3, "named");
        stock.depositToOutbound("minecraft:white_wool", 3, "");
        var before = stock.exportSnapshot();
        var bag = new HashMap<Integer, SlotStack>();
        bag.put(1, SlotStack.of("minecraft:birch_log", 4));
        var bill =
                VillageRelocation.quote(
                        List.of(cottage),
                        1,
                        stock,
                        bag,
                        (id, tag) -> tag.equals("minecraft:logs") && id.endsWith("_log"));
        assertFalse(bill.ready());
        assertEquals(List.of(4, 24, 16, 4, 0), bill.stored());
        assertEquals(List.of(4, 0, 0, 0, 0), bill.carried());
        bag.put(4, SlotStack.of("minecraft:white_wool", 3));
        bill =
                VillageRelocation.quote(
                        List.of(cottage),
                        1,
                        stock,
                        bag,
                        (id, tag) -> tag.equals("minecraft:logs") && id.endsWith("_log"));
        assertTrue(bill.ready());
        assertEquals(175, bill.fee());
        assertEquals(before, stock.exportSnapshot());
        assertEquals(2, bag.size());
    }

    @Test
    void aLargeNaturalVillageCanRebuildEveryLotEvenAboveTheLevelPopulationCap() {
        var houses = new ArrayList<Building>();
        for (int i = 0; i < 21; i++) {
            var type =
                    i < 16
                            ? ProjectType.SMALL_COTTAGE
                            : i < 18
                                    ? ProjectType.MEDIUM_RESIDENCE
                                    : ProjectType.AID_WORKPLACE_SMALL;
            houses.add(new Building(type, i >= 18 ? "minecraft:farmer" : "", i * 12, 5, false));
        }
        var people = new ArrayList<Resident>();
        for (int i = 0; i < 20; i++) people.add(new Resident(UUID.randomUUID(), "entry" + i));
        var transfer = new VillageRelocation(UUID.randomUUID(), "mnera:desert", houses, people);
        town.pack(transfer);
        var plan =
                transfer.plan(
                        town, destination, "mnera:savanna", new Ground(), catalog, List.of(town));
        assertNotNull(plan);
        assertEquals(21, plan.jobs().size());
        town.settle(transfer, destination, plan, 11);
        assertEquals(20, town.getPopulation());
        assertEquals(21, town.getOccupiedZones().size());
    }

    @Test
    void relocationRoadsKeepFullHeightAndClearOnlyUnprotectedCover() {
        var ground = new Ground();
        town.pack(move);
        var pos = destination.offset(1, -1, 0);
        ground.cover = "minecraft:tall_grass";
        assertTrue(VillageRelocation.canPave(ground, pos));
        var plan = move.plan(town, destination, "mnera:plains", ground, catalog, List.of(town));
        assertNotNull(plan);
        assertTrue(plan.paving().contains(pos));
        assertTrue(plan.groundCover().contains(pos.above()));
        assertFalse(plan.cells().containsValue("minecraft:dirt_path"));
        ground.cover = "minecraft:snow";
        assertTrue(VillageRelocation.canPave(ground, pos));
        for (var id : List.of("minecraft:torch", "minecraft:poppy", "minecraft:chest")) {
            ground.cover = id;
            assertFalse(VillageRelocation.canPave(ground, pos));
        }
        ground.cover = "minecraft:air";
        ground.surface = "minecraft:sand";
        var desert = move.plan(town, destination, "mnera:desert", ground, catalog, List.of(town));
        assertNotNull(desert);
        assertTrue(
                desert.paving().stream()
                        .anyMatch(q -> "minecraft:smooth_sandstone".equals(desert.cells().get(q))));
    }

    @Test
    void aRebuiltPlazaStillLeadsToNewExpansionLotsAfterReload() {
        town.pack(move);
        var layout =
                move.plan(town, destination, "mnera:plains", new Ground(), catalog, List.of(town));
        assertNotNull(layout);
        town.settle(move, destination, layout, 5000);
        var actual =
                new Ground() {
                    @Override
                    public String blockId(int x, int y, int z) {
                        return layout.cells()
                                .getOrDefault(new BlockPos3i(x, y, z), super.blockId(x, y, z));
                    }

                    @Override
                    public boolean isSolidFoundation(int x, int y, int z) {
                        return TerrainProbe.isGround(blockId(x, y, z));
                    }

                    @Override
                    public boolean isWalkableSurface(int x, int y, int z) {
                        return y == 64;
                    }
                };
        town.planning().restore(town.planning().save());
        assertTrue(new ExpansionSurvey(town, actual, null).hasFrontage());
        assertTrue(
                new ExpansionPlanner()
                        .plan(town, ProjectType.SMALL_COTTAGE, actual, "afterMove")
                        .success());
    }

    private static class Ground implements TerrainProbe {
        String surface = "minecraft:grass_block";
        String cover = "minecraft:air";
        boolean blocked;

        public int getSurfaceY(int x, int z) {
            return 64;
        }

        public boolean isNaturalReplaceable(int x, int y, int z) {
            return !blocked && y > 64;
        }

        public boolean isSolidFoundation(int x, int y, int z) {
            return y <= 64;
        }

        public boolean isProtectedOrOccupied(int x, int y, int z) {
            return blocked;
        }

        public boolean isWaterSurface(int x, int z) {
            return false;
        }

        public String blockId(int x, int y, int z) {
            return y == 64
                    ? surface
                    : y < 64 ? "minecraft:dirt" : y == 65 ? cover : "minecraft:air";
        }
    }
}
