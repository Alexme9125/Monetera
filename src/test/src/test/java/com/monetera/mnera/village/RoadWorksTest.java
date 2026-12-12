package com.monetera.mnera.village;

import static com.monetera.mnera.village.CivicProject.*;
import static com.monetera.mnera.village.WorkplaceSize.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class RoadWorksTest {
    private static final String PATH = "minecraft:dirt_path", BLACK = "minecraft:black_concrete";
    private static final String BRICKS = "minecraft:stone_bricks", AIR = "minecraft:air";
    private static final BlockPos3i HUB = new BlockPos3i(0, 65, 0);
    private final VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld",
            "Sunrise", HUB, BiomeStyle.PLAINS);
    private final Terrain terrain = new Terrain();

    private ExpansionPlanner.PlanResult plan(CivicProject type, WorkplaceSize size, Aabb3i own) {
        return CivicPlanner.planAid(new ExpansionPlanner(), village, type.offer(), size, terrain, "order", own);
    }

    private ConstructionJob job(CivicProject type, WorkplaceSize size) {
        var plan = plan(type, size, null);
        assertTrue(plan.success(), plan.failureReason());
        var job = plan.job();
        assertTrue(CivicPlanner.isCivic(job));
        assertTrue(job.getSpawnMarkers().isEmpty());
        Map<String, Integer> bill = new HashMap<>();
        for (var block : job.getPlacements()) bill.merge(block.blockId(), 1, Integer::sum);
        assertEquals(type.materials(size, village.getBiomeStyle()), bill);
        assertTrue(CivicPlanner.canBuild(job, terrain));
        return job;
    }

    private void straight(int length, String block) {
        for (int x = -length / 2; x < length - length / 2; x++) terrain.blocks.put(new BlockPos3i(x, 64, 8), block);
    }

    private static ConstructionJob restore(ConstructionJob old) {
        return new ConstructionJob(old.getJobId(), old.getProjectType(), old.getBiomeStyle(), old.getFacing(),
                old.getOrigin(), old.getBoundingBox(), old.getPlacements(), old.getSpawnMarkers(),
                old.getBlocksPerStep(), old.getTicksPerStep(), old.getNextIndex(), 0, false);
    }

    private void batch(ConstructionJob job) {
        int before = job.getNextIndex();
        for (int i = 0; i < job.getTicksPerStep(); i++) {
            job.tickChecked(terrain, terrain::write);
            if (job.getNextIndex() != before || job.isBlocked()) return;
        }
    }

    private void finish(ConstructionJob job) {
        while (!job.isCompleted()) {
            batch(job);
            assertFalse(job.isBlocked(), () -> job.getJobId() + " stopped at " + job.getNextIndex());
        }
        assertTrue(CivicPlanner.canBuild(job, terrain));
    }

    @Test
    void aBentUphillLaneCanBePavedOnceAndWidenedOnTheSameRoad() {
        for (int x = -16; x <= 4; x++) terrain.blocks.put(new BlockPos3i(x, x > 0 ? 65 : 64, -8), PATH);
        for (int z = -7; z <= 3; z++) terrain.blocks.put(new BlockPos3i(4, 65, z), PATH);
        var old = Set.copyOf(terrain.blocks.keySet());
        var asphalt = job(ASPHALT, LARGE);
        assertEquals(32, asphalt.getTotalBlocks());
        batch(asphalt);
        finish(restore(asphalt));
        for (BlockPos3i p : old) assertEquals(BLACK, terrain.blocks.get(p));
        assertFalse(plan(ASPHALT, SMALL, null).success());
        var widening = job(ROAD_WIDENING, SMALL);
        assertEquals(8, widening.getTotalBlocks());
        finish(widening);
        for (BlockPos3i p : old) assertEquals(BLACK, terrain.blocks.get(p));
    }

    @Test
    void incompleteSectionsSkipForeignReservationsAndNeverOverwriteTheObstacle() {
        straight(20, PATH);
        BlockPos3i center = new BlockPos3i(0, 64, 8);
        terrain.placed.add(center);
        terrain.blocks.put(center.offset(1, 1, 0), "minecraft:oak_log");
        terrain.blocks.put(center.offset(-1, 0, 0), "minecraft:water");
        terrain.blocks.put(center.offset(-2, -1, 0), AIR);
        terrain.entities.add(center.offset(2, 0, 0));
        Aabb3i locked = Aabb3i.singleBlock(center.offset(3, 0, 0));
        village.addOccupiedZone(locked);
        var first = job(ASPHALT, SMALL);
        assertEquals(12, first.getTotalBlocks());
        for (var block : first.getPlacements()) assertTrue(Math.abs(block.pos().x()) > 2 && !locked.contains(block.pos()));
        village.addOccupiedZone(first.getBoundingBox());
        assertFalse(plan(ASPHALT, SMALL, null).success());
        var launch = plan(ASPHALT, SMALL, first.getBoundingBox());
        assertEquals(first.getPlacements(), launch.job().getPlacements());
        finish(launch.job());
        assertEquals(PATH, terrain.blocks.get(center));
        assertEquals("minecraft:oak_log", terrain.blocks.get(center.offset(1, 1, 0)));
        assertEquals("minecraft:water", terrain.blocks.get(center.offset(-1, 0, 0)));
    }

    @Test
    void continuousStretchesWinOverFragmentsAndTheSameRoadGetsShouldersAndLamps() {
        straight(34, PATH);
        for (int x = -16; x <= -6; x += 2) {
            terrain.entities.add(new BlockPos3i(x, 64, 8));
        }
        var paving = job(ASPHALT, SMALL);
        assertTrue(paving.getPlacements().stream().allMatch(b -> b.pos().x() >= -5));
        finish(paving);
        terrain.entities.clear();
        var widening = job(ROAD_WIDENING, SMALL);
        for (var b : widening.getPlacements()) {
            assertEquals(BLACK, terrain.blocks.get(new BlockPos3i(b.pos().x(), 64, 8)));
        }
        finish(widening);
        var lamps = job(STREETLIGHTS, SMALL);
        for (var b : lamps.getPlacements()) {
            assertEquals(BLACK, terrain.blocks.get(new BlockPos3i(b.pos().x(), 64, 8)));
        }
    }

    @Test
    void roadShouldersAvoidFarmsHousesAndTreesAndCannotBeUsedToKeepWidening() {
        straight(22, PATH);
        terrain.blocks.put(new BlockPos3i(-3, 64, 7), "minecraft:farmland");
        terrain.blocks.put(new BlockPos3i(-3, 65, 7), "minecraft:wheat");
        terrain.blocks.put(new BlockPos3i(0, 65, 7), "minecraft:oak_log");
        terrain.blocks.put(new BlockPos3i(2, 65, 7), "minecraft:oak_door");
        terrain.blocks.put(new BlockPos3i(4, 64, 7), "minecraft:water");
        terrain.placed.add(new BlockPos3i(6, 64, 7));
        var initial = Map.copyOf(terrain.blocks);
        var widening = job(ROAD_WIDENING, LARGE);
        assertEquals(20, widening.getTotalBlocks());
        batch(widening);
        finish(restore(widening));
        initial.forEach((p, id) -> assertEquals(id, terrain.blocks.get(p)));
        for (var b : widening.getPlacements()) {
            assertEquals(BRICKS, b.blockId());
            assertEquals(1, Math.abs(b.pos().z() - 8));
        }
        assertFalse(plan(ROAD_WIDENING, LARGE, null).success());
        terrain.blocks.clear();
        terrain.placed.clear();
        straight(8, BLACK);
        finish(job(ROAD_WIDENING, SMALL));
        finish(job(ROAD_WIDENING, SMALL));
        assertFalse(plan(ROAD_WIDENING, SMALL, null).success());
    }

    @Test
    void streetlightsKeepTheirFiveBlockProfilesWithAWalkableShoulderAndNoRepeatBilling() {
        for (WorkplaceSize size : WorkplaceSize.values()) {
            terrain.blocks.clear();
            int count = STREETLIGHTS.units(size);
            straight((count - 1) * 7 + 1, BLACK);
            finish(job(ROAD_WIDENING, SMALL));
            var lamps = job(STREETLIGHTS, size);
            assertEquals(count * 5, lamps.getTotalBlocks());
            Set<BlockPos3i> lights = new HashSet<>();
            for (var p : lamps.getPlacements()) {
                assertEquals(2, Math.abs(p.pos().z() - 8));
                if (!p.blockId().equals("minecraft:sea_lantern")) continue;
                assertEquals(68, p.pos().y());
                assertTrue(lights.stream().allMatch(q -> q.horizontalDistanceSq(p.pos()) >= 49));
                lights.add(p.pos());
            }
            assertEquals(count, lights.size());
            batch(lamps);
            var restored = restore(lamps);
            var support = lamps.getPlacements().get(0);
            terrain.blocks.put(support.pos(), AIR);
            assertFalse(CivicPlanner.canBuild(restored, terrain));
            terrain.blocks.put(support.pos(), support.blockId());
            finish(restored);
            assertFalse(plan(STREETLIGHTS, SMALL, null).success());
        }
    }

    @Test
    void aLoadedJobRechecksNeighborsUtilitiesAndTheNextWriteWithoutLosingItsCursor() {
        straight(14, PATH);
        var job = job(ROAD_WIDENING, SMALL);
        var target = job.getPlacements().get(1).pos();
        for (int i = 0; i < job.getTicksPerStep(); i++) {
            job.tickChecked(terrain, p -> {
                terrain.entities.add(target);
                return terrain.write(p);
            });
        }
        assertTrue(job.isBlocked());
        assertEquals(1, job.getNextIndex());
        var restored = restore(job);
        terrain.entities.clear();
        terrain.placed.add(target);
        batch(restored);
        assertTrue(restored.isBlocked());
        terrain.placed.clear();
        terrain.blocks.put(target.below(), "minecraft:water");
        assertFalse(CivicPlanner.canBuild(restored, terrain));
        terrain.blocks.remove(target.below());
        var lane = new BlockPos3i(target.x(), target.y(), 8);
        terrain.blocks.put(lane, "minecraft:grass_block");
        assertFalse(CivicPlanner.canBuild(restored, terrain));
        terrain.blocks.put(lane, PATH);
        terrain.unloaded.add(target);
        assertFalse(CivicPlanner.canBuild(restored, terrain));
        terrain.unloaded.clear();
        finish(restored);
    }

    @Test
    void unrelatedTerrainAndUnsupportedPathsNeverQualifyForARoadOrder() {
        for (var type : List.of(ASPHALT, ROAD_WIDENING, STREETLIGHTS)) {
            assertFalse(plan(type, SMALL, null).success());
        }
        straight(16, PATH);
        for (var p : Set.copyOf(terrain.blocks.keySet())) terrain.blocks.put(p.below(), AIR);
        for (var type : List.of(ASPHALT, ROAD_WIDENING, STREETLIGHTS)) {
            assertFalse(plan(type, SMALL, null).success());
        }
    }

    @Test
    void desertRoadNeedsAPositiveStreetMatchAndNeitherShouldersNorPostsCanSpreadIntoSand() {
        village.setBiomeStyle(BiomeStyle.DESERT);
        for (int x = -16; x < 16; x++) {
            for (int z = 5; z <= 11; z++) terrain.blocks.put(new BlockPos3i(x, 64, z), "minecraft:sand");
            terrain.blocks.put(new BlockPos3i(x, 63, 8), "minecraft:sand");
        }
        for (var type : List.of(ASPHALT, ROAD_WIDENING, STREETLIGHTS)) assertFalse(plan(type, SMALL, null).success());
        straight(32, "minecraft:smooth_sandstone");
        for (var type : List.of(ASPHALT, ROAD_WIDENING, STREETLIGHTS)) assertFalse(plan(type, SMALL, null).success());
        for (int x = -16; x < 16; x++) terrain.streets.add(new BlockPos3i(x, 64, 8));
        assertFalse(plan(ROAD_WIDENING, SMALL, null).success());
        assertFalse(plan(STREETLIGHTS, SMALL, null).success());
        var resurface = job(ASPHALT, LARGE);
        batch(resurface);
        var restored = restore(resurface);
        BlockPos3i conflict = restored.getPlacements().get(4).pos();
        terrain.streets.remove(conflict);
        assertFalse(CivicPlanner.canBuild(restored, terrain));
        terrain.streets.add(conflict);
        finish(restored);
        assertFalse(plan(ROAD_WIDENING, SMALL, null).success());
        for (int x = -16; x < 16; x++) {
            terrain.streets.add(new BlockPos3i(x, 64, 7));
            terrain.streets.add(new BlockPos3i(x, 64, 6));
        }
        var widening = job(ROAD_WIDENING, LARGE);
        assertTrue(widening.getPlacements().stream().allMatch(b -> b.pos().z() == 7));
        finish(widening);
        var lamps = job(STREETLIGHTS, LARGE);
        assertTrue(lamps.getPlacements().stream().allMatch(b -> b.pos().z() == 6));
        finish(lamps);
        for (int x = -16; x < 16; x++) {
            assertEquals("minecraft:sand", terrain.blocks.get(new BlockPos3i(x, 64, 9)));
        }
    }

    @Test
    void aRiverBellDoesNotHideTheOriginalDesertVillageStreet() {
        assertEquals(BiomeStyle.PLAINS, village.getBiomeStyle());
        straight(12, "minecraft:smooth_sandstone");
        for (int x = -6; x < 6; x++) terrain.streets.add(new BlockPos3i(x, 64, 8));
        ConstructionJob repave = job(ASPHALT, SMALL);
        assertEquals(BiomeStyle.DESERT, repave.getBiomeStyle());
        batch(repave);
        finish(restore(repave));
        assertEquals(BiomeStyle.PLAINS, village.getBiomeStyle());
        assertFalse(plan(ROAD_WIDENING, SMALL, null).success());
        for (int x = -6; x < 6; x++) {
            var shoulder = new BlockPos3i(x, 64, 7);
            terrain.blocks.put(shoulder, "minecraft:sand");
            terrain.streets.add(shoulder);
        }
        finish(job(ROAD_WIDENING, SMALL));
    }

    @Test
    void identicalLookingRoofsFloorsAndPlayerPavingAreRejectedEvenInsideAStreetBox() {
        village.setBiomeStyle(BiomeStyle.DESERT);
        straight(12, "minecraft:smooth_sandstone");
        for (int x = -6; x < 6; x++) terrain.streets.add(new BlockPos3i(x, 64, 8));
        BlockPos3i p = new BlockPos3i(2, 64, 8);
        for (String material : List.of("minecraft:sandstone", "minecraft:smooth_sandstone",
                "minecraft:water", "minecraft:oak_planks", "minecraft:stone", AIR)) {
            terrain.blocks.put(p.below(), material);
            assertFalse(plan(ASPHALT, SMALL, null).success(), material);
        }
        terrain.blocks.put(p.below(), "minecraft:dirt");
        terrain.placed.add(p);
        assertFalse(plan(ASPHALT, SMALL, null).success());
        terrain.placed.clear();
        terrain.placed.add(p.below());
        assertFalse(plan(ASPHALT, SMALL, null).success());
        terrain.placed.clear();
        terrain.blocks.put(p.above(4), "minecraft:oak_planks");
        assertFalse(plan(ASPHALT, SMALL, null).success());
        terrain.blocks.remove(p.above(4));
        finish(job(ASPHALT, SMALL));
    }

    @Test
    void missingBedHalfAndNewEntityPauseOrdinaryBuildingsWithExistingPublicLandings() {
        for (int half = 0; half < 2; half++) {
            terrain.blocks.clear();
            BlockPos3i base = new BlockPos3i(7, 64, 7);
            BlockPos3i foot = base.offset(2, 1, 0);
            var placements = List.of(new WorldBlockPlacement(foot, "minecraft:white_bed[part=foot]"),
                    new WorldBlockPlacement(foot.offset(0, 0, 1), "minecraft:white_bed[part=head]"),
                    new WorldBlockPlacement(foot.above(), "minecraft:oak_log"));
            var job = new ConstructionJob("home", ProjectType.SMALL_COTTAGE, BiomeStyle.PLAINS, Facing2D.NORTH,
                    base, Aabb3i.fromOriginAndSize(base.offset(-2, 0, -2), 5, 4, 5), placements, List.of());
            terrain.blocks.put(job.sill().offset(job.getFacing(), 1), PATH);
            terrain.blocks.put(job.sill().offset(job.getFacing(), 2), BLACK);
            assertTrue(ConstructionSafety.siteReady(job, terrain));
            batch(job);
            assertEquals(2, job.getPlacedCount());
            var missing = placements.get(half);
            terrain.blocks.remove(missing.pos());
            batch(job);
            assertTrue(job.isBlocked());
            terrain.blocks.put(missing.pos(), missing.blockId());
            terrain.entities.add(foot.above());
            batch(job);
            assertTrue(job.isBlocked());
            assertEquals(2, job.getPlacedCount());
            terrain.entities.clear();
            finish(job);
        }
    }

    private static final class Terrain implements TerrainProbe {
        final Map<BlockPos3i, String> blocks = new HashMap<>();
        final Set<BlockPos3i> placed = new HashSet<>(), entities = new HashSet<>(), unloaded = new HashSet<>();

        final Set<BlockPos3i> streets = new HashSet<>();
        @Override public boolean isVillageStreet(int x, int y, int z) {
            return streets.contains(new BlockPos3i(x, y, z));
        }

        boolean write(WorldBlockPlacement block) {
            assertFalse(entities.contains(block.pos()));
            assertFalse(placed.contains(block.pos()));
            blocks.put(block.pos(), block.blockId());
            return true;
        }
        @Override public boolean hasBlockingEntity(int x, int y, int z) {
            return entities.contains(new BlockPos3i(x, y, z));
        }
        @Override public boolean isPlayerPlaced(int x, int y, int z) {
            return placed.contains(new BlockPos3i(x, y, z));
        }
        @Override public boolean isLoaded(int x, int y, int z) {
            return Math.abs(x) <= 22 && Math.abs(z) <= 22 && !unloaded.contains(new BlockPos3i(x, y, z));
        }
        @Override public String blockId(int x, int y, int z) {
            assertTrue(isLoaded(x, y, z));
            return blocks.getOrDefault(new BlockPos3i(x, y, z), y > 64 ? AIR
                    : y == 64 ? "minecraft:grass_block" : "minecraft:dirt");
        }
        @Override public int getSurfaceY(int x, int z) {
            for (int y = 72; y >= 60; y--) if (!blockId(x, y, z).equals(AIR)) return y;
            return 59;
        }
        @Override public boolean isNaturalReplaceable(int x, int y, int z) {
            return blockId(x, y, z).equals(AIR) && !isPlayerPlaced(x, y, z);
        }
        @Override public boolean isSolidFoundation(int x, int y, int z) {
            return TerrainProbe.isGround(blockId(x, y, z)) && !isPlayerPlaced(x, y, z);
        }
        @Override public boolean isProtectedOrOccupied(int x, int y, int z) {
            return !isLoaded(x, y, z) || isPlayerPlaced(x, y, z)
                    || !isNaturalReplaceable(x, y, z) && !isSolidFoundation(x, y, z);
        }
        @Override public boolean isWaterSurface(int x, int z) { return blockId(x, getSurfaceY(x, z), z).equals("minecraft:water"); }
    }
}
