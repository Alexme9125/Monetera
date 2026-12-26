package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

final class ExpansionTerrainTest {
    private final ExpansionPlanner planner = new ExpansionPlanner();
    private final VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld",
            "Terrace", new BlockPos3i(0, 65, 0), BiomeStyle.PLAINS);

    private static StructureBlueprint house(int w, int d) {
        var type = w > 9 ? ProjectType.AID_WORKPLACE_LARGE : ProjectType.AID_WORKPLACE_SMALL;
        return StructureBlueprint.builder(type, BiomeStyle.PLAINS, w, 9, d)
                .fill(0, 0, 0, w - 1, 0, d - 1, "minecraft:oak_planks")
                .setDoor(w / 2, 1, 1, "minecraft:oak_door", Facing2D.NORTH)
                .roadAttach(w / 2, 0).build();
    }

    @FunctionalInterface
    private interface Area {
        boolean includes(int x, int z);
    }

    private static final class World implements TerrainProbe {
        Area loaded = (x, z) -> true;
        IntBinaryOperator heights = (x, z) -> 64;
        final Set<BlockPos3i> player = new HashSet<>();
        final Map<BlockPos3i, String> blocks = new HashMap<>();
        final Map<BlockPos3i, Facing2D> stairs = new HashMap<>();
        final Set<BlockPos3i> surveyed = new HashSet<>();
        final Set<BlockPos3i> entities = new HashSet<>();
        int volumeQueries;
        int cellQueries;
        int heightReads;
        int replacementChecks;
        private int surface(int x, int z) { return heights.applyAsInt(x, z); }

        @Override public boolean hasBlockingEntity(Aabb3i area) {
            volumeQueries++;
            return entities.stream().anyMatch(area::contains);
        }

        @Override public boolean hasBlockingEntity(int x, int y, int z) {
            cellQueries++;
            return entities.contains(new BlockPos3i(x, y, z));
        }

        @Override public boolean isLoaded(int x, int y, int z) {
            return y > 0 && y < 150 && loaded.includes(x, z);
        }

        @Override public int getSurfaceY(int x, int z) {
            assertTrue(isLoaded(x, 64, z), "height requested outside the loaded world");
            heightReads++;
            surveyed.add(new BlockPos3i(x, 0, z));
            return surface(x, z);
        }

        @Override public boolean isPlayerPlaced(int x, int y, int z) {
            return player.contains(new BlockPos3i(x, y, z));
        }

        @Override public String blockId(int x, int y, int z) {
            assertTrue(isLoaded(x, y, z), "block requested outside the loaded world");
            return blocks.getOrDefault(new BlockPos3i(x, y, z),
                    y > surface(x, z) ? "minecraft:air" : "minecraft:dirt");
        }

        @Override public boolean isSolidFoundation(int x, int y, int z) {
            return TerrainProbe.isGround(blockId(x, y, z));
        }

        @Override public boolean isWalkableSurface(int x, int y, int z) {
            // A sturdy top face alone would even accept logs and the roofs of houses.
            String id = blockId(x, y, z);
            return !"minecraft:air".equals(id) && !"minecraft:water".equals(id);
        }

        @Override public boolean isApproachStair(int x, int y, int z, Facing2D facing) {
            return stairs.get(new BlockPos3i(x, y, z)) == facing;
        }

        @Override public boolean isProtectedOrOccupied(int x, int y, int z) {
            String id = blockId(x, y, z);
            return !TerrainProbe.isGround(id) && !"minecraft:air".equals(id);
        }

        @Override public boolean isNaturalReplaceable(int x, int y, int z) {
            replacementChecks++;
            return "minecraft:air".equals(blockId(x, y, z));
        }

        @Override public boolean isWaterSurface(int x, int z) {
            return "minecraft:water".equals(blockId(x, surface(x, z), z));
        }

        void build(ConstructionJob job) {
            for (int i = 0; i <= job.getTotalBlocks() * job.getTicksPerStep() && !job.isCompleted(); i++) {
                job.tickChecked(this, placement -> {
                    BlockPos3i p = placement.pos();
                    assertFalse(player.contains(p));
                    assertTrue(p.y() > surface(p.x(), p.z()), "an existing surface would be overwritten");
                    if (p.y() <= job.getOrigin().y()) {
                        assertNotEquals("minecraft:air", blockId(p.x(), p.y() - 1, p.z()));
                    }
                    assertNull(blocks.putIfAbsent(p, placement.blockId()));
                    return true;
                });
                assertFalse(job.isBlocked(), "the live construction check rejected a planned site");
            }
            assertTrue(job.isCompleted());
        }
    }

    // Pin the original hillside when testing stairs and spatial queries. A free survey now prefers level ground.
    private Aabb3i hillside() { return Aabb3i.of(14,65,-7,26,77,7); }

    @Test
    void fullFourBlockRiseGetsFiveSupportedStairsAndTwoLevelLandings() {
        World world = new World();
        world.heights = (x, z) -> x >= 21 ? 68 : 64;
        village.setExpansionRadiusBounds(20, 20);
        var plan = planner.planBlueprintIgnoringZone(village, house(15, 13), world, "factory", true, hillside());
        assertTrue(plan.success(), plan.failureReason());
        assertEquals(Facing2D.WEST, plan.facing());
        var job = plan.job();
        assertEquals(69, job.getOrigin().y());
        for (int i = 1; i <= 5; i++) {
            BlockPos3i step = job.sill().offset(Facing2D.WEST, i).above(1 - i);
            assertTrue(job.targetAt(step).endsWith("_stairs"));
            for (int y = 65; y < step.y(); y++) {
                assertEquals(village.getBiomeStyle().palette().baseStone(),
                        job.targetAt(new BlockPos3i(step.x(), y, step.z())));
            }
        }
        for (int i = 6; i <= 7; i++) assertNull(job.targetAt(job.sill().offset(Facing2D.WEST, i).above(-5)));
        world.build(job);
    }

    @Test
    void exactSearchFindsASingleOffRingLotAcrossLoadedChunkBoundaries() {
        World world = new World();
        // Just enough space for a west-facing 15x13 building centered at (21,1), with a
        // two-block margin. The regular samples at radii 19, 22 and 24 all miss this center.
        world.loaded = (x, z) -> (x >= 13 && x <= 29 && z >= -8 && z <= 10) || (x >= 0 && x < 13 && z == 1);
        village.setExpansionRadiusBounds(19, 24);
        var plan = planner.planBlueprint(village, house(15, 13), world, "office", true);
        assertTrue(plan.success(), plan.failureReason());
        assertEquals(new BlockPos3i(15, 65, -6), plan.job().getOrigin());
        assertEquals(Facing2D.WEST, plan.facing());
        assertEquals(world.surveyed.size(), world.heightReads);
        world.build(plan.job());
    }

    @Test
    void roadsAreReadOnlyLandingsAndTheDoorCanFaceAwayFromTheShortestHubPath() {
        for (String road : new String[]{"minecraft:dirt_path", "minecraft:black_concrete", "minecraft:stone_bricks"}) {
            World world = new World();
            BlockPos3i entry = new BlockPos3i(26, 64, 0);
            world.blocks.put(entry, road);
            world.blocks.put(entry.offset(Facing2D.EAST, 1), "minecraft:black_concrete");
            village.setExpansionRadiusBounds(20, 20);
            var plan = planner.planBlueprint(village, house(9, 9), world, "villa", true);
            assertTrue(plan.success(), road);
            // The shortest path back to the village crosses this exact footprint. The planner
            // must route around the finished house, not reject its road-facing door.
            assertEquals(Facing2D.EAST, plan.facing(), road);
            assertEquals(new BlockPos3i(16, 65, -4), plan.job().getOrigin());
            assertNull(plan.job().targetAt(entry));
            world.build(plan.job());
            assertEquals(road, world.blocks.get(entry));
        }
    }

    @Test
    void recheckingARemoteReservationRejectsTrackedBlocksEvenIfTheyLookNatural() {
        World world = new World();
        village.setExpansionRadiusBounds(20, 32);
        var bp = house(15, 13);
        var preview = planner.planBlueprint(village, bp, world, "factory-preview", true);
        assertTrue(preview.success());
        village.addOccupiedZone(preview.reservedZone());
        BlockPos3i protectedAir = preview.job().getOrigin().offset(4, 3, 4);
        BlockPos3i protectedGround = preview.job().getOrigin().offset(2, -1, 1);
        world.player.add(protectedAir);
        world.player.add(protectedGround);
        var result = planner.planBlueprintIgnoringZone(village, bp, world, "factory", true, preview.reservedZone());
        assertTrue(result.success());
        for (var p : world.player) {
            assertFalse(result.reservedZone().padHorizontal(2).containsHorizontal(p.x(), p.z()));
            assertNull(result.job().targetAt(p));
        }
        world.build(result.job());
    }

    private boolean reaches(World world, Aabb3i building) {
        return new ExpansionSurvey(village, world, null).reaches(new BlockPos3i(18, world.surface(18, 0), 0),
                building, Aabb3i.singleBlock(new BlockPos3i(18, 64, 1)));
    }

    @Test
    void aFutureBuildingMustNotSeverItsOnlyPathAndRooftopsDoNotCountAsDetours() {
        Aabb3i building = new Aabb3i(9, 65, -2, 14, 74, 2);
        World world = new World();
        assertTrue(reaches(world, building));
        world.loaded = (x, z) -> z == 0 && x >= 0 && x <= 20;
        assertFalse(reaches(world, building));
        Aabb3i clear = building.translate(0, 0, 10);
        assertTrue(reaches(world, clear));
        var floor = new BlockPos3i(8, 64, 0);
        for (var obstacle : new String[]{"minecraft:oak_log", "minecraft:oak_planks", "minecraft:oak_leaves",
                "minecraft:magma_block", "minecraft:water"}) {
            world.blocks.put(floor, obstacle);
            assertFalse(reaches(world, clear), obstacle);
        }
        world.blocks.put(floor.below(), "minecraft:air");
        for (var roof : new String[]{"minecraft:stone_bricks", "minecraft:black_concrete", "minecraft:sandstone"}) {
            world.blocks.put(floor, roof);
            assertFalse(reaches(world, clear), roof);
        }
    }

    @Test
    void walkingUpOneBlockNeedsHeadroomAndAnExistingStairMustFaceTheRightWay() {
        World world = new World();
        world.loaded = (x, z) -> z == 0 && x >= 0 && x <= 20;
        world.heights = (x, z) -> x < 8 ? 64 : 65;
        var offPath = Aabb3i.singleBlock(new BlockPos3i(10, 65, 5));
        assertTrue(reaches(world, offPath));
        var ceiling = new BlockPos3i(7, 67, 0);
        world.blocks.put(ceiling, "minecraft:oak_log");
        assertFalse(reaches(world, offPath));
        world.blocks.remove(ceiling);
        var stair = new BlockPos3i(8, 65, 0);
        world.blocks.put(stair, "minecraft:oak_stairs");
        world.stairs.put(stair, Facing2D.WEST);
        assertFalse(reaches(world, offPath));
        world.stairs.put(stair, Facing2D.EAST);
        assertTrue(reaches(world, offPath));
    }

    @Test
    void suspendedBellUsesTheGroundUnderItsCanopyAndCannotSkipAnEnclosingWall() {
        World world = new World();
        // The acacia well has a bell at 73, a roof at 74 and dirt paths at 70. Only the
        // east and west sides have open headroom. Other sides have solid fence posts.
        world.heights = (x, z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? 74 : 70;
        var town = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Well",
                new BlockPos3i(0, 73, 0), BiomeStyle.SAVANNA);
        town.setExpansionRadiusBounds(20, 24);
        town.addOccupiedZone(Aabb3i.singleBlock(town.getHubPos()).padHorizontal(4));
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                world.blocks.put(new BlockPos3i(x, 70, z), "minecraft:dirt_path");
                for (int y = 71; y <= 73; y++) {
                    world.blocks.put(new BlockPos3i(x, y, z), z == 0 ? "minecraft:air" : "minecraft:acacia_fence");
                }
                world.blocks.put(new BlockPos3i(x, 74, z), "minecraft:acacia_slab");
            }
        }
        world.blocks.put(town.getHubPos(), "mnera:cooperation_hub");
        var preview = planner.planBlueprint(town, house(15, 13), world, "savanna", true);
        assertTrue(preview.success(), preview.failureReason());
        for (int x : new int[]{-1, 1}) world.blocks.put(new BlockPos3i(x, 71, 0), "minecraft:acacia_fence");
        assertFalse(planner.planBlueprint(town, house(9, 9), world, "sealed", true).success());
    }

    @Test
    void roofedWellNeedsARealDryRimWithAnExitToTheVillagePath() {
        World world = new World();
        var well = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Taiga",
                new BlockPos3i(0, 76, 0), BiomeStyle.TAIGA);
        well.setExpansionRadiusBounds(18, 24);
        world.heights = (x, z) -> Math.abs(x) + Math.abs(z) <= 1 ? 77 : x == 0 && z == -2 ? 76 : 72;
        for (Facing2D dir : Facing2D.values()) {
            BlockPos3i pool = well.getHubPos().offset(dir, 1);
            world.blocks.put(pool.above(), "minecraft:spruce_log");
            for (int i = 0; i < 3; i++) world.blocks.put(pool.below(i), "minecraft:air");
            world.blocks.put(pool.below(3), "minecraft:water");
            world.blocks.put(pool.below(4), "minecraft:water");
        }
        BlockPos3i rim = new BlockPos3i(0, 73, -2);
        world.blocks.put(rim, "minecraft:cobblestone");
        world.blocks.put(rim.below(), "minecraft:mossy_cobblestone");
        world.blocks.put(rim.above(), "minecraft:air");
        world.blocks.put(rim.above(2), "minecraft:air");
        world.blocks.put(rim.above(3), "minecraft:spruce_log");
        assertFalse(new ExpansionSurvey(well, world, null).hasFrontage());
        world.blocks.put(new BlockPos3i(0, 72, -3), "minecraft:dirt_path");
        assertTrue(planner.planBlueprint(well, house(9, 9), world, "out", true).success());
        world.player.add(rim.below());
        assertFalse(new ExpansionSurvey(well, world, null).hasFrontage());
        world.player.clear();
        world.blocks.put(rim.above(), "minecraft:spruce_fence");
        assertFalse(new ExpansionSurvey(well, world, null).hasFrontage());
    }

    @Test
    void aDryPavedPlazaIsTraversableButWaterAroundTheBellIsNot() {
        World world = new World();
        for (Facing2D dir : Facing2D.values()) {
            BlockPos3i p = village.getHubPos().below().offset(dir, 1);
            world.blocks.put(p, "minecraft:smooth_sandstone");
        }
        village.setExpansionRadiusBounds(20, 24);
        var plan = planner.planBlueprint(village, house(9, 9), world, "desert", true);
        assertTrue(plan.success());
        world.blocks.replaceAll((p, id) -> "minecraft:water");
        assertFalse(planner.planBlueprint(village, house(9, 9), world, "moat", true).success());
    }

    @Test
    void desertFountainMayUseACloseStreetButNeverCrossWaterOrIgnoreAnObstruction() {
        World world = new World();
        var fountain = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Fountain",
                new BlockPos3i(0, 64, 0), BiomeStyle.DESERT);
        fountain.setExpansionRadiusBounds(20, 24);
        for (Facing2D dir : Facing2D.values()) {
            BlockPos3i p = fountain.getHubPos().offset(dir, 1);
            world.blocks.put(p, "minecraft:water");
            world.blocks.put(p.below(), "minecraft:smooth_sandstone");
        }
        BlockPos3i water = new BlockPos3i(0, 64, -1), bank = new BlockPos3i(0, 64, -2);
        BlockPos3i next = new BlockPos3i(0, 64, -3);
        assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage());
        world.blocks.put(bank, "minecraft:smooth_sandstone");
        assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage());
        world.blocks.put(next, "minecraft:smooth_sandstone");
        var plan = planner.planBlueprint(fountain, house(15, 13), world, "desert-road", true);
        assertTrue(plan.success(), plan.failureReason());
        assertNull(plan.job().targetAt(water));
        assertNull(plan.job().targetAt(bank));
        world.blocks.put(water.above(), "minecraft:cobblestone_wall");
        assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage());
        world.blocks.put(water.above(), "minecraft:water");
        assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage());
        world.blocks.remove(water.above());
        for (BlockPos3i p : new BlockPos3i[]{water, water.above(), bank, bank.below(), next}) {
            world.player.add(p);
            assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage(), p.toString());
            world.player.clear();
        }
        world.blocks.put(bank, "minecraft:water");
        world.blocks.put(next.offset(Facing2D.NORTH, 1), "minecraft:smooth_sandstone");
        assertFalse(new ExpansionSurvey(fountain, world, null).hasFrontage());
    }

    @Test
    void entitiesInTheFoundationEmptyRoomsOrStairsForceAnotherSiteWithoutBlockByBlockRoomQueries() {
        village.setExpansionRadiusBounds(20, 32);
        var bp = house(15, 13);
        World empty = new World();
        empty.heights = (x, z) -> x >= 21 ? 68 : 64;
        var preview = planner.planBlueprintIgnoringZone(village, bp, empty, "office", true, hillside());
        assertTrue(preview.success());
        assertEquals(1, empty.volumeQueries);
        assertEquals(15, empty.cellQueries, "only the five steps and ten exterior supports should be queried");
        var original = preview.reservedZone();
        var foundation = new BlockPos3i(15, 65, 0);
        var upperRoom = new BlockPos3i(15, original.maxY(), 0);
        var stair = preview.job().sill().offset(Facing2D.WEST, 1);
        for (var entity : new BlockPos3i[]{foundation, upperRoom, stair, stair.below()}) {
            World world = new World();
            world.heights = empty.heights;
            world.entities.add(entity);
            var alternative = planner.planBlueprintIgnoringZone(village, bp, world, "office", true, original);
            assertTrue(alternative.success(), entity.toString());
            assertFalse(alternative.reservedZone().contains(entity));
            assertNull(alternative.job().targetAt(entity));
            assertTrue(world.volumeQueries >= 2);
            world.build(alternative.job());
        }
    }

    @Test
    void isolatedHubDoesNotRescanTheSameTerrainForEveryRotation() {
        World world = new World();
        for (int i = -5; i <= 5; i++) {
            world.blocks.put(new BlockPos3i(i, 64, 5), "minecraft:water");
            world.blocks.put(new BlockPos3i(i, 64, -5), "minecraft:water");
            world.blocks.put(new BlockPos3i(5, 64, i), "minecraft:water");
            world.blocks.put(new BlockPos3i(-5, 64, i), "minecraft:water");
        }
        village.setExpansionRadiusBounds(12, 72);
        var plan = planner.planBlueprint(village, house(15, 13), world, "island", true);
        assertFalse(plan.success());
        assertEquals(world.surveyed.size(), world.heightReads);
        assertTrue(world.replacementChecks < 100_000, "excess scans: " + world.replacementChecks);
    }
}
