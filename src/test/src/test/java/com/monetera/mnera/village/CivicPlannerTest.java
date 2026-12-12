package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.core.MneraConfig;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class CivicPlannerTest {
    private static final BlockPos3i HUB = new BlockPos3i(0, 65, 0);
    private static final BlockPos3i SITE = new BlockPos3i(6, 64, 3);
    private final VillageRecord village = new VillageRecord(
            UUID.randomUUID(), "minecraft:overworld", "Test", HUB, BiomeStyle.PLAINS);
    private final ExpansionPlanner planner = new ExpansionPlanner();
    private final Terrain terrain = new Terrain();

    private ExpansionPlanner.PlanResult plan(CivicProject project, WorkplaceSize size, Aabb3i own) {
        return CivicPlanner.planAid(planner, village, project.offer(), size, terrain, "aid_1", own);
    }

    private ConstructionJob small(CivicProject project) {
        var result = plan(project, WorkplaceSize.SMALL, null);
        assertTrue(result.success(), result.failureReason());
        assertTrue(CivicPlanner.isCivic(result.job()));
        assertTrue(result.job().getSpawnMarkers().isEmpty());
        return result.job();
    }

    @Test
    void publicWorksAreSeparateFromProfessionsAndSurviveAidTransitions() {
        WorkplaceCatalog catalog = WorkplaceCatalog.createDefault();
        var jobs = catalog.getAvailableWorkplaces(block -> true);
        var aid = catalog.getAvailableAidProjects(block -> true);
        assertEquals(jobs.size() + CivicProject.values().length, aid.size());
        assertEquals(jobs, aid.subList(0, jobs.size()));
        for (CivicProject type : CivicProject.values()) {
            var spec = type.offer();
            String id = spec.professionId();
            assertTrue(catalog.getByProfessionId(id).isEmpty());
            assertTrue(catalog.tradeCategoriesFor(id).isEmpty());
            assertEquals(spec, catalog.getAidById(id).orElseThrow());
            assertFalse(CivicProject.langKey(id).isEmpty());
            assertEquals(spec.baseCostSmallUc(),
                    WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.SMALL, 1, MneraConfig.defaults(), 5));
            assertEquals(spec.baseCostUc(WorkplaceSize.LARGE),
                    WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.LARGE, 1, MneraConfig.defaults(), 1));
            int level = switch (type) {
                case TOWNHOUSE -> 3;
                case VILLA -> 4;
                case FACTORY -> 5;
                case OFFICE -> 6;
                case STREETLIGHTS, ASPHALT, ROAD_WIDENING -> 2;
                default -> 1;
            };
            assertTrue(spec.isUnlockedAtLevel(level, WorkplaceSize.SMALL));
            assertFalse(spec.isUnlockedAtLevel(level - 1, WorkplaceSize.SMALL));
            assertFalse(spec.isUnlockedAtLevel(level + 1, WorkplaceSize.LARGE));
            assertTrue(spec.isUnlockedAtLevel(level + 2, WorkplaceSize.LARGE));
            var order = AidConstructionProject.create("p", spec, WorkplaceSize.SMALL, BiomeStyle.PLAINS,
                    120, 20, null, UUID.randomUUID(), null, false);
            assertEquals(spec, order.toWorkplaceSpec());
            assertFalse(order.requiredMaterials().isEmpty());
            assertFalse(order.requiredMaterials().containsKey("minecraft:chest"));
            var ready = order.advanceGathering(20);
            assertEquals(AidConstructionProject.Status.WAITING_SITE, ready.status());
            var blocked = ready.withBuilding("temporary").withStatus(AidConstructionProject.Status.NO_SITE);
            assertTrue(blocked.canCancel());
            assertEquals("", blocked.plannedJobId());
            assertEquals(120, blocked.paidIc());
            village.incrementCompletedAidCount(id);
            village.incrementCompletedAidCount(id);
            assertTrue(village.canStartAidForProfession(id));
            assertEquals(0, village.getTotalAidCountForProfession(id));
        }
        assertTrue(catalog.getAvailableAidProjects(block -> !block.equals("minecraft:lantern")).stream()
                .noneMatch(w -> w.equals(CivicProject.LIGHTING.offer())));
    }

    @Test
    void streetLampsUseDarkWalkableSitesAndHonorExistingReservations() {
        ConstructionJob first = small(CivicProject.LIGHTING);
        assertEquals(3, first.getTotalBlocks());
        assertEquals("minecraft:lantern", first.getPlacements().get(2).blockStateSpec());
        village.addOccupiedZone(first.getBoundingBox());
        ConstructionJob second = small(CivicProject.LIGHTING);
        assertFalse(second.getBoundingBox().intersectsHorizontal(first.getBoundingBox()));
        var launch = plan(CivicProject.LIGHTING, WorkplaceSize.SMALL, first.getBoundingBox());
        assertEquals(first.getBoundingBox(), launch.reservedZone());
        terrain.placed.add(first.getOrigin().above());
        assertFalse(CivicPlanner.canBuild(first, terrain));
        assertNotEquals(first.getBoundingBox(),
                plan(CivicProject.LIGHTING, WorkplaceSize.SMALL, first.getBoundingBox()).reservedZone());
        var full = plan(CivicProject.LIGHTING, WorkplaceSize.LARGE, null);
        assertEquals(9, full.job().getTotalBlocks());
        assertEquals(3, full.job().getPlacements().stream()
                .filter(b -> b.blockStateSpec().equals("minecraft:lantern")).count());
        terrain.light = 10;
        assertFalse(plan(CivicProject.LIGHTING, WorkplaceSize.SMALL, null).success());
    }

    @Test
    void roadRequiresTwoRealEndsAndRejectsProtectedGroundAndLateObstacles() {
        terrain.set(SITE, "minecraft:dirt_path");
        assertFalse(plan(CivicProject.ROAD_REPAIR, WorkplaceSize.SMALL, null).success());
        BlockPos3i gap = SITE.offset(Facing2D.EAST, 1);
        terrain.set(SITE.offset(Facing2D.EAST, 3), "minecraft:dirt_path");
        var road = small(CivicProject.ROAD_REPAIR);
        assertEquals(2, road.getTotalBlocks());
        assertTrue(road.getPlacements().stream().allMatch(b -> b.blockStateSpec().equals("minecraft:dirt_path")));
        terrain.placed.add(gap);
        assertFalse(CivicPlanner.canBuild(road, terrain));
        assertFalse(plan(CivicProject.ROAD_REPAIR, WorkplaceSize.SMALL, null).success());
        terrain.placed.clear();
        terrain.set(gap, "minecraft:air");
        finish(small(CivicProject.ROAD_REPAIR));
        assertFalse(plan(CivicProject.ROAD_REPAIR, WorkplaceSize.SMALL, null).success());
        for (String bad : new String[]{"minecraft:water", "minecraft:farmland", "minecraft:chest"}) {
            terrain.set(gap, bad);
            assertFalse(plan(CivicProject.ROAD_REPAIR, WorkplaceSize.SMALL, null).success());
        }
        terrain.set(gap, "minecraft:dirt");
        terrain.set(gap.above(2), "minecraft:stone");
        assertFalse(plan(CivicProject.ROAD_REPAIR, WorkplaceSize.SMALL, null).success());
    }

    @Test
    void gradingOnlyFillsShallowEnclosedPitsWithoutChangingTheRim() {
        assertFalse(plan(CivicProject.GRADING, WorkplaceSize.SMALL, null).success());
        terrain.set(SITE, "minecraft:air");
        var fill = small(CivicProject.GRADING);
        assertEquals(1, fill.getTotalBlocks());
        assertEquals(new WorldBlockPlacement(SITE, "minecraft:dirt"), fill.getPlacements().get(0));
        terrain.set(SITE.below(), "minecraft:air");
        assertFalse(CivicPlanner.canBuild(fill, terrain));
        assertFalse(plan(CivicProject.GRADING, WorkplaceSize.SMALL, null).success());
        terrain.set(SITE.below(), "minecraft:dirt");
        terrain.set(SITE, "minecraft:water");
        assertFalse(plan(CivicProject.GRADING, WorkplaceSize.SMALL, null).success());
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) terrain.set(SITE.offset(x, 0, z), "minecraft:air");
        }
        assertFalse(plan(CivicProject.GRADING, WorkplaceSize.SMALL, null).success());
        ConstructionJob grading = plan(CivicProject.GRADING, WorkplaceSize.LARGE, null).job();
        assertEquals(9, grading.getTotalBlocks());
        finish(grading);
        assertEquals("minecraft:grass_block", terrain.blockId(SITE.x() - 1, SITE.y(), SITE.z()));
        assertFalse(plan(CivicProject.GRADING, WorkplaceSize.LARGE, null).success());
    }

    @Test
    void porchExtendsExistingDoorOnlyAndPreservesAnUnblockedPassage() {
        assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
        BlockPos3i door = SITE.above();
        terrain.set(door, "minecraft:oak_door");
        terrain.set(door.above(), "minecraft:oak_door");
        terrain.set(door.above(2), "minecraft:oak_planks");
        terrain.set(door.offset(Facing2D.WEST, 1), "minecraft:oak_planks");
        terrain.set(door.offset(Facing2D.EAST, 1), "minecraft:oak_planks");
        terrain.set(SITE.offset(Facing2D.NORTH, 1), "minecraft:oak_planks");
        terrain.placed.add(door);
        assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
        terrain.placed.clear();
        var porch = small(CivicProject.HOUSE_EXTENSION);
        assertEquals(Facing2D.SOUTH, porch.getFacing());
        for (var block : porch.getPlacements()) {
            var pos = block.pos();
            assertTrue(pos.z() > SITE.z());
            if (pos.x() == SITE.x()) assertTrue(pos.y() >= SITE.y() + 3);
        }
        BlockPos3i exit = door.offset(Facing2D.SOUTH, 2);
        terrain.set(exit.above(), "minecraft:chest");
        assertFalse(CivicPlanner.canBuild(porch, terrain));
        assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
        terrain.set(exit.above(), "minecraft:air");
        var large = plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.LARGE, null).job();
        assertTrue(large.getTotalBlocks() > porch.getTotalBlocks());
        finish(large);
        assertEquals("minecraft:oak_door", terrain.blockId(door.x(), door.y(), door.z()));
        assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
    }

    @Test
    void porchAlwaysFacesOutsideAndCanResumeAfterAChangeToItsApproach() {
        BlockPos3i door = SITE.above();
        for (Facing2D outward : Facing2D.values()) {
            terrain.blocks.clear();
            terrain.set(door, "minecraft:birch_door");
            terrain.set(door.above(), "minecraft:birch_door");
            terrain.set(door.above(2), "minecraft:sandstone");
            for (int side : new int[]{-1, 1}) {
                terrain.set(door.offset(outward.clockwise(), side), "minecraft:sandstone");
            }
            // A stone interior floor looks just like natural terrain. The covered side is indoors.
            for (int depth = 1; depth <= 5; depth++) {
                BlockPos3i floor = SITE.offset(outward.opposite(), depth);
                terrain.set(floor, "minecraft:sandstone");
                terrain.set(floor.above(4), "minecraft:sandstone");
            }
            var job = small(CivicProject.HOUSE_EXTENSION);
            assertEquals(outward, job.getFacing());
            for (var block : job.step().placedBlocks()) terrain.set(block.pos(), block.blockId());
            var restored = new ConstructionJob(job.getJobId(), job.getProjectType(), job.getBiomeStyle(),
                    job.getFacing(), job.getOrigin(), job.getBoundingBox(), job.getPlacements(),
                    job.getSpawnMarkers(), job.getBlocksPerStep(), job.getTicksPerStep(), job.getNextIndex(), 0, false);
            assertTrue(CivicPlanner.canBuild(restored, terrain));
            BlockPos3i obstacle = door.offset(outward, 1);
            terrain.placed.add(obstacle);
            assertFalse(CivicPlanner.canBuild(restored, terrain));
            terrain.placed.clear();
            finish(restored);
        }
    }

    @Test
    void savedDoorAndBedBuffersPermitOnlyTheOriginalPorch() {
        BlockPos3i door = SITE.above();
        terrain.set(door, "minecraft:oak_door");
        terrain.set(door.above(), "minecraft:oak_door");
        terrain.set(door.above(2), "minecraft:oak_planks");
        terrain.set(door.offset(Facing2D.WEST, 1), "minecraft:oak_planks");
        terrain.set(door.offset(Facing2D.EAST, 1), "minecraft:oak_planks");
        terrain.set(SITE.offset(Facing2D.NORTH, 1), "minecraft:oak_planks");
        BlockPos3i bed = door.offset(Facing2D.NORTH, 2);
        terrain.set(bed, "minecraft:white_bed");
        for (BlockPos3i marker : new BlockPos3i[]{door, bed}) {
            for (int half : new int[]{3, 4}) {
                var box = Aabb3i.fromOriginAndSize(marker.offset(-half, -1, -half),
                        2 * half + 1, half + 3, 2 * half + 1);
                village.addOccupiedZone(box);
                ConstructionJob porch = small(CivicProject.HOUSE_EXTENSION);
                var pending = Aabb3i.singleBlock(porch.getPlacements().get(0).pos());
                village.addOccupiedZone(pending);
                assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
                village.removeOccupiedZone(pending);
                terrain.placed.add(marker);
                assertFalse(plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null).success());
                terrain.placed.clear();
                village.removeOccupiedZone(box);
            }
        }
    }

    @Test
    void existingExpansionHousesKeepTheirOriginalStepsLandingsAndDoors() {
        // Candidate padding can touch a missing chunk even if both opposite corners are loaded.
        // The probe rejects any attempt to read a block outside this window.
        terrain.loadedRadius = 18;
        planner.plan(village, ProjectType.MEDIUM_RESIDENCE, terrain, "border");
        terrain.loadedRadius = 40;
        for (var house : new ProjectType[]{ProjectType.SMALL_COTTAGE, ProjectType.MEDIUM_RESIDENCE}) {
            for (BiomeStyle style : BiomeStyle.values()) {
                terrain.blocks.clear();
                terrain.stairs.clear();
                village.setBiomeStyle(style);
                var housePlan = planner.plan(village, house, terrain, "first");
                assertTrue(housePlan.success(), housePlan.failureReason());
                ConstructionJob existing = housePlan.job();
                village.addOccupiedZone(housePlan.reservedZone());
                for (WorldBlockPlacement block : existing.getPlacements()) {
                    terrain.set(block.pos(), block.blockId());
                    if (block.blockId().endsWith("_stairs") && block.pos().y() == existing.getOrigin().y()) {
                        assertTrue(block.blockStateSpec().contains("facing=" + existing.getFacing().opposite().serializedName()));
                        terrain.stairs.put(block.pos(), existing.getFacing().opposite());
                    }
                }
                assertEquals(1, terrain.stairs.size());
                var stair = terrain.stairs.keySet().iterator().next();
                var before = Map.copyOf(terrain.blocks);
                var result = plan(CivicProject.HOUSE_EXTENSION, WorkplaceSize.SMALL, null);
                assertTrue(result.success(), house + "/" + style);
                var porch = result.job();
                assertFalse(porch.getBoundingBox().intersectsHorizontal(housePlan.reservedZone()));
                assertEquals(existing.getFacing(), porch.getFacing());
                terrain.placed.add(stair);
                assertFalse(CivicPlanner.canBuild(porch, terrain));
                terrain.placed.clear();
                terrain.stairs.put(stair, existing.getFacing());
                assertFalse(CivicPlanner.canBuild(porch, terrain));
                terrain.stairs.put(stair, existing.getFacing().opposite());
                finish(porch);
                before.forEach((pos, block) -> assertEquals(block, terrain.blocks.get(pos)));
                village.removeOccupiedZone(housePlan.reservedZone());
            }
        }
    }

    private void finish(ConstructionJob job) {
        int budget = (job.getTotalBlocks() + 1) * job.getTicksPerStep();
        while (!job.isCompleted() && budget-- > 0) {
            job.tickChecked(terrain, block -> {
                terrain.set(block.pos(), block.blockId());
                return true;
            });
            assertFalse(job.isBlocked());
        }
        assertTrue(job.isCompleted());
        assertTrue(CivicPlanner.canBuild(job, terrain));
    }

    private static final class Terrain implements TerrainProbe {
        final Map<BlockPos3i, String> blocks = new HashMap<>();
        final Set<BlockPos3i> placed = new HashSet<>();
        final Map<BlockPos3i, Facing2D> stairs = new HashMap<>();
        int light;
        int loadedRadius = 18;

        void set(BlockPos3i pos, String block) {
            blocks.put(pos, block);
        }

        @Override public int blockLight(int x, int y, int z) { return light; }
        @Override public boolean isApproachStair(int x, int y, int z, Facing2D towardDoor) {
            return !isPlayerPlaced(x, y, z) && stairs.get(new BlockPos3i(x, y, z)) == towardDoor;
        }
        @Override public boolean isLoaded(int x, int y, int z) { return Math.abs(x) <= loadedRadius && Math.abs(z) <= loadedRadius; }
        @Override public boolean isPlayerPlaced(int x, int y, int z) {
            return placed.contains(new BlockPos3i(x, y, z));
        }
        @Override public String blockId(int x, int y, int z) {
            assertTrue(isLoaded(x, y, z));
            return blocks.getOrDefault(new BlockPos3i(x, y, z),
                    y > 64 ? "minecraft:air" : y == 64 ? "minecraft:grass_block" : "minecraft:dirt");
        }
        @Override public int getSurfaceY(int x, int z) {
            for (int y = 72; y > 60; y--) if (!blockId(x, y, z).equals("minecraft:air")) return y;
            return 60;
        }
        @Override public boolean isNaturalReplaceable(int x, int y, int z) {
            return blockId(x, y, z).equals("minecraft:air");
        }
        @Override public boolean isSolidFoundation(int x, int y, int z) {
            return TerrainProbe.isGround(blockId(x, y, z)) && !isPlayerPlaced(x, y, z);
        }
        @Override public boolean isProtectedOrOccupied(int x, int y, int z) {
            return isPlayerPlaced(x, y, z) || (!isNaturalReplaceable(x, y, z) && !isSolidFoundation(x, y, z));
        }
        @Override public boolean isWaterSurface(int x, int z) {
            return "minecraft:water".equals(blockId(x, getSurfaceY(x, z), z));
        }
    }
}
