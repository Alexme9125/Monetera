package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.village.VillagePlanning.Plot;
import com.monetera.mnera.village.VillagePlanning.Use;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class LandPlanningTest {
    private final UUID actor = UUID.randomUUID();
    private final VillageRecord village =
            new VillageRecord(
                    UUID.randomUUID(),
                    "minecraft:overworld",
                    "Town",
                    new BlockPos3i(0, 65, 0),
                    BiomeStyle.PLAINS);
    private final VillagePlanning rules = village.planning();
    private final BlockPos3i beacon = new BlockPos3i(12, 65, -6);
    private final BlockPos3i center = new BlockPos3i(18, 65, 0);
    private final Ground ground = new Ground();
    private final ExpansionPlanner planner = new ExpansionPlanner();
    private long tick = 10;

    LandPlanningTest() {
        village.establishPartnership(actor, null, 500);
        village.setHubDeployed(true);
        village.setExpansionRadiusBounds(10, 40);
        ground.put(beacon, "construction_beacon");
        ground.blocks.put(beacon, "mnera:construction_beacon");
        ground.placed.add(beacon);
    }

    private static final class Ground implements TerrainProbe {
        final Map<BlockPos3i, String> blocks = new HashMap<>();
        final Set<BlockPos3i> placed = new HashSet<>();
        int moved;
        boolean water, hill;

        void put(BlockPos3i p, String id) {
            blocks.put(p, "minecraft:" + id);
        }

        @Override
        public String blockId(int x, int y, int z) {
            var id = blocks.get(new BlockPos3i(x, y, z));
            if (id != null) return id;
            if (water && x >= 20 && y <= 64 && y > 61) return "minecraft:water";
            return y <= (hill && x >= 20 ? 69 : 64) ? "minecraft:dirt" : "minecraft:air";
        }

        @Override
        public int getSurfaceY(int x, int z) {
            for (int y = 76; y >= 64; y--) if (!"minecraft:air".equals(blockId(x, y, z))) return y;
            return 64;
        }

        @Override
        public boolean isPlayerPlaced(int x, int y, int z) {
            return placed.contains(new BlockPos3i(x, y, z));
        }

        @Override
        public boolean isNaturalReplaceable(int x, int y, int z) {
            return !isPlayerPlaced(x, y, z) && "minecraft:air".equals(blockId(x, y, z));
        }

        @Override
        public boolean isSolidFoundation(int x, int y, int z) {
            return !isPlayerPlaced(x, y, z) && TerrainProbe.isGround(blockId(x, y, z));
        }

        @Override
        public boolean isWalkableSurface(int x, int y, int z) {
            return TerrainProbe.isGround(blockId(x, y, z))
                    || "minecraft:dirt_path".equals(blockId(x, y, z));
        }

        @Override
        public boolean isProtectedOrOccupied(int x, int y, int z) {
            return !isNaturalReplaceable(x, y, z) && !isSolidFoundation(x, y, z);
        }

        @Override
        public boolean isWaterSurface(int x, int z) {
            return water && x >= 20;
        }

        @Override
        public boolean wildLeaf(int x, int y, int z) {
            return !isPlayerPlaced(x, y, z) && blockId(x, y, z).equals("minecraft:oak_leaves");
        }

        @Override
        public boolean clearVegetation(Map<BlockPos3i, String> cells) {
            cells.keySet().forEach(blocks::remove);
            return true;
        }

        @Override
        public boolean replaceTorch(
                ConstructionJob job,
                WorldBlockPlacement block,
                VillageRecord v,
                Predicate<WorldBlockPlacement> writer) {
            if (!writer.test(block)) return false;
            placed.remove(block.pos());
            moved++;
            return true;
        }

        void build(VillageRecord village, ConstructionJob job) {
            for (int i = 0; i < job.getTotalBlocks() * 4 && !job.isCompleted(); i++) {
                job.tickChecked(
                        village.planning().terrain(village, this),
                        b -> {
                            assertFalse(
                                    placed.contains(b.pos())
                                            && !TerrainProbe.standingTorch(blocks.get(b.pos())));
                            blocks.put(b.pos(), b.blockId());
                            return true;
                        });
                assertFalse(
                        job.isBlocked(),
                        "blocked at " + job.getNextIndex() + " of " + job.getTotalBlocks());
            }
            assertTrue(job.isCompleted());
        }
    }

    private void open() {
        SurveyDesk.open(village, actor, beacon, false, ground, null, id -> true, tick += 10);
    }

    private Map<String, Object> data() {
        return rules.snapshot(village, actor, true);
    }

    private boolean act(String cmd) {
        return SurveyDesk.action(village, actor, cmd, ground, null, id -> true, tick += 10, false);
    }

    private boolean confirm() {
        return act("confirm/" + data().get("ticket"));
    }

    private ExpansionPlanner.PlanResult plan() {
        return planner.plan(village, ProjectType.SMALL_COTTAGE, ground, "build");
    }

    @Test
    void standingTorchesAreWalkableAndOnlyActualWritesMoveThem() {
        for (int x = 0; x <= 22; x++)
            for (int z = -4; z <= 4; z++) {
                var at = new BlockPos3i(x, 65, z);
                if (x == 0 && z == 0) continue;
                ground.put(at, x % 2 == 0 ? "torch" : "soul_torch");
                ground.placed.add(at);
            }
        open();
        assertEquals(50, data().get("lights"), data().toString());
        assertEquals(0, ground.moved);
        assertTrue(confirm());
        var p = plan();
        assertTrue(p.success());
        assertEquals(18, p.reservedZone().center().x());
        ground.build(village, p.job());
        assertEquals(50, ground.moved); // 49 floor blocks and one entrance step
        assertTrue(ground.placed.contains(new BlockPos3i(14, 65, 0)));
        assertTrue(ground.placed.contains(new BlockPos3i(1, 65, 0)));
    }

    @Test
    void keepLightsOptionStillPermitsTheMarginAndReadonlyRoute() {
        rules.torches = false;
        var side = center.offset(4, 0, 0);
        ground.put(side, "torch");
        ground.placed.add(side);
        open();
        assertNotNull(data().get("ticket"));
        ground.put(center, "soul_torch");
        open();
        assertNull(data().get("ticket"));
    }

    @Test
    void explicitSiteDoesNotRelocateOrConsumeMaterialsWhenAPlayerIntervenes() {
        open();
        assertTrue(confirm(), data().toString());
        assertFalse(confirm());
        var before = village.getVillageBalance();
        var desire = village.getActiveExpansion();
        assertNotNull(desire);
        for (String id :
                new String[] {
                    "redstone_torch",
                    "wall_torch",
                    "soul_wall_torch",
                    "chest",
                    "oak_planks",
                    "hopper"
                }) {
            ground.put(center, id);
            assertFalse(plan().success(), id);
        }
        assertSame(desire, village.getActiveExpansion());
        assertEquals(before, village.getVillageBalance());
        assertEquals(1, rules.plots().size());
        ground.blocks.remove(center);
        var result = plan();
        assertTrue(result.success());
        planner.commitPlan(village, result, 200);
        assertTrue(rules.plots().isEmpty());
    }

    @Test
    void confirmedCottageKeepsItsShapeAcrossReloadAndRetry() {
        open();
        act("rotate");
        assertEquals("EAST", data().get("face"));
        var previews = new java.util.ArrayList<String>();
        SurveyDesk.project(village, actor, tick, false, (box, shape, state, issue) -> previews.add(shape));
        assertTrue(confirm(), data().toString());
        var planned = plan().job();
        assertEquals(java.util.List.of(Projection.shape(planned)), previews);
        rules.restore(rules.save());
        var resumed = planner.plan(village, ProjectType.SMALL_COTTAGE, ground, "retry").job();
        assertEquals(planned.getPlacements(), resumed.getPlacements());
        assertEquals(Projection.shape(planned), Projection.shape(resumed));
        assertEquals(planned.getFacing(), resumed.getFacing());
    }

    @Test
    void signatureRequiresTheSameViewerCurrentRevisionAndAnUnchangedSite() {
        open();
        String ticket = "confirm/" + data().get("ticket");
        assertFalse(
                SurveyDesk.action(
                        village, UUID.randomUUID(), ticket, ground, null, id -> true, 100, false));
        assertFalse(SurveyDesk.action(village, actor, ticket, ground, null, id -> true, 100, true));
        ground.put(center, "torch");
        assertFalse(act(ticket));
        assertTrue(rules.plots().isEmpty());
        open();
        ticket = "confirm/" + data().get("ticket");
        assertTrue(act("switch/" + rules.revision() + "/2"));
        assertFalse(act(ticket));
        assertTrue(rules.plots().isEmpty());
    }

    @Test
    void artificialGroundIsSupportOnlyAndRoundTripsWithReservations() {
        ground.placed.add(center.below());
        open();
        assertNull(data().get("ticket"));
        rules.platforms = true;
        open();
        assertTrue(confirm(), data().toString());
        var restored = new VillagePlanning();
        restored.restore(rules.save());
        assertEquals(rules.plots(), restored.plots());
        assertTrue(restored.platforms);
        assertNull(restored.snapshot(village, actor, true).get("ticket"));
        var t = rules.terrain(village, ground);
        assertFalse(t.canReplaceGround(18, 64, 0));
        ground.build(village, plan().job());
        assertTrue(ground.placed.contains(center.below()));
        restored.restore("");
        assertTrue(restored.torches);
        assertFalse(restored.trees || restored.platforms || restored.grade);
    }

    @Test
    void zonesSteerAutomaticSelectionAndProtectPublicWorksToo() {
        var area = Aabb3i.singleBlock(center).padHorizontal(8);
        assertTrue(rules.add(new Plot("", Use.HOUSING, area, Facing2D.NORTH, false), village));
        assertTrue(
                area.containsHorizontal(
                        plan().reservedZone().center().x(), plan().reservedZone().center().z()));
        assertTrue(rules.add(new Plot("", Use.EXCLUDE, area, Facing2D.NORTH, false), village));
        assertFalse(area.intersectsHorizontal(plan().reservedZone()));
        open();
        assertNull(data().get("ticket"));
        var job =
                CivicPlanner.planAid(
                        planner,
                        village,
                        CivicProject.LIGHTING.offer(),
                        WorkplaceSize.SMALL,
                        ground,
                        "lamps",
                        null);
        if (job.success()) assertFalse(area.intersectsHorizontal(job.reservedZone()));
    }

    @Test
    void autoSurveyAvoidsSlopeAndKeepsProgressiveHousingVariants() {
        ground.hill = true;
        rules.grade = true;
        var selected = plan();
        assertTrue(selected.success());
        assertEquals(65, selected.job().getOrigin().y());
        assertEquals(selected.job().getOrigin().y(), selected.reservedZone().minY());
        village.setLevel(4);
        open();
        act("next");
        act("next");
        assertTrue(confirm(), data().toString());
        var p = planner.plan(village, ProjectType.MEDIUM_RESIDENCE, ground, "row");
        assertTrue(p.success(), p.failureReason());
        assertEquals(7, p.reservedZone().sizeX());
        assertEquals(11, p.reservedZone().sizeZ());
        ground.build(village, p.job());
    }

    @Test
    void optInShoreFoundationsReachTheBedAndNeverReplaceFlowingWater() {
        ground.water = true;
        open();
        assertNull(data().get("ticket"));
        rules.grade = true;
        open();
        assertTrue(confirm(), data().toString());
        var p = plan();
        assertTrue(p.success(), p.failureReason());
        assertTrue(
                p.job().getPlacements().stream()
                        .anyMatch(b -> b.blockStateSpec().endsWith("[waterlogged=true]")));
        ground.build(village, p.job());
    }

    @Test
    void newOutlyingRoadRemainsAValidLandingAtCompletion() {
        rules.grade = true;
        var marker = new BlockPos3i(28, 65, -6);
        ground.blocks.put(marker, "mnera:construction_beacon");
        SurveyDesk.open(village, actor, marker, false, ground, null, id -> true, 10);
        assertTrue(confirm(), data().toString());
        var result = plan();
        assertTrue(result.success());
        assertTrue(
                result.job().getPlacements().stream()
                        .anyMatch(b -> b.blockId().equals("minecraft:dirt_path")));
        ground.build(village, result.job());
    }

    @Test
    void aCrowdedVillageUsesTheCompactTwoStoreyLayoutAndKeepsThreeBeds() {
        village.setLevel(6);
        village.setExpansionRadiusBounds(12, 24);
        for (int x : new int[] {-12, 12})
            for (int z : new int[] {-12, 12})
                village.addOccupiedZone(
                        Aabb3i.singleBlock(new BlockPos3i(x, 65, z)).padHorizontal(4));
        assertTrue(rules.crowded(village));
        var plan = planner.plan(village, ProjectType.MULTI_STORY_TOWNHOUSE, ground, "compact");
        assertTrue(plan.success(), plan.failureReason());
        assertEquals(63, plan.reservedZone().footprintArea());
        assertEquals(3, plan.job().getSpawnMarkers().size());
        assertEquals(
                6,
                plan.job().getPlacements().stream()
                        .filter(b -> b.blockId().endsWith("_bed"))
                        .count());
        ground.build(village, plan.job());
    }

    @Test
    void routeAndFoundationChangesCannotSpendMoreThanTheReservedBudget() {
        var marker = new BlockPos3i(28, 65, -6);
        ground.blocks.put(marker, "mnera:construction_beacon");
        SurveyDesk.open(village, actor, marker, false, ground, null, id -> true, 10);
        assertTrue(confirm());
        assertTrue(plan().success());
        rules.grade = true;
        assertFalse(plan().success());
        assertEquals(1, rules.plots().size());
    }

    @Test
    void manuallyZonedLandOnlyCommitsAtTheHubAndRequiresAnExplicitRelease() {
        open();
        act("group");
        assertEquals("zone", data().get("kind"));
        act("size");
        assertEquals(25, data().get("span"));
        assertTrue(confirm());
        assertNull(village.getActiveExpansion());
        assertEquals(25, rules.plots().get(0).box().sizeX());
        int rev = rules.revision();
        assertFalse(act("delete/" + (rev - 1) + "/0"));
        assertTrue(act("delete/" + rev + "/0"));
        assertTrue(rules.plots().isEmpty());
    }

    @Test
    void existingMachinesInAnEmptyRoomPreventEvenTheFirstConstructionWrite() {
        var job = plan().job();
        var room = job.getOrigin().offset(3, 1, 3);
        ground.put(room, "chest");
        ground.placed.add(room);
        for (int i = 0; i < 4; i++)
            job.tickChecked(
                    rules.terrain(village, ground),
                    b -> {
                        fail("premature placement");
                        return false;
                    });
        assertTrue(job.isBlocked());
        assertEquals(0, job.getPlacedCount());
    }

    @Test
    void doorAndRoofAppearInTheViewerOnlyOutline() {
        var job = plan().job();
        var a = job.getBoundingBox();
        var encoded =
                com.monetera.mnera.core.JsonLite.toJson(
                        Map.of(
                                "views",
                                java.util.List.of(
                                        Map.of(
                                                "x",
                                                a.minX(),
                                                "y",
                                                a.minY(),
                                                "z",
                                                a.minZ(),
                                                "w",
                                                7,
                                                "h",
                                                6,
                                                "d",
                                                7,
                                                "rgb",
                                                0xFFCA36,
                                                "shape",
                                                Projection.shape(job)))));
        Projection.accept(encoded);
        try {
            assertTrue(Projection.lines().size() > 24);
            assertTrue(Projection.lines().stream().anyMatch(b -> b.start().y() == a.maxY() + 1));
            assertTrue(
                    Projection.lines().stream().allMatch(b -> (b.argb() & 0xffffff) == 0xffca36));
        } finally {
            Projection.clear();
        }
        assertTrue(Projection.lines().isEmpty());
    }

    @Test
    void wildTreeRequiresConsentAndLiveCanopyAndRejectsPlayerGrownTrunks() {
        for (int y = 0; y < 5; y++) ground.put(center.above(y), "oak_log");
        ground.put(center.above(5), "oak_leaves");
        open();
        assertNull(data().get("ticket"));
        rules.trees = true;
        ground.placed.add(center);
        open();
        assertNull(data().get("ticket"));
        ground.placed.clear();
        open();
        assertTrue(confirm(), data().toString());
        assertEquals("minecraft:oak_log", ground.blocks.get(center));
        var job = plan().job();
        ground.build(village, job);
        assertNotEquals("minecraft:oak_leaves", ground.blocks.get(center.above(5)));
        // Only the new, persistent garden hedge should remain.
        var hedge =
                job.getPlacements().stream()
                        .filter(
                                b ->
                                        b.blockStateSpec()
                                                .equals("minecraft:oak_leaves[persistent=true]"))
                        .map(WorldBlockPlacement::pos)
                        .collect(Collectors.toSet());
        assertFalse(hedge.isEmpty());
        assertEquals(
                hedge,
                ground.blocks.entrySet().stream()
                        .filter(e -> e.getValue().equals("minecraft:oak_leaves"))
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toSet()));
    }
}
