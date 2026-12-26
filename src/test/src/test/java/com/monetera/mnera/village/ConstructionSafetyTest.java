package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class ConstructionSafetyTest {
    private final ExpansionPlanner planner = new ExpansionPlanner();

    private static VillageRecord village(BiomeStyle style) {
        VillageRecord village = new VillageRecord(
                UUID.randomUUID(), "minecraft:overworld", "Meadow", new BlockPos3i(0, 65, 0), style);
        village.setExpansionRadiusBounds(16, 32);
        return village;
    }

    private static class World implements TerrainProbe {
        final Map<BlockPos3i, String> placed = new HashMap<>();
        final Set<BlockPos3i> playerBlocks = new HashSet<>();
        final Set<BlockPos3i> holes = new HashSet<>();
        final Set<BlockPos3i> unloaded = new HashSet<>();
        boolean isolated;
        boolean moat;
        boolean slope;
        boolean harbor;
        int seabed = 60;

        @Override
        public int getSurfaceY(int x, int z) {
            if (harbor && z >= 18) return 63;
            if (slope && x >= 15) return 65;
            return 64;
        }

        @Override
        public boolean isNaturalReplaceable(int x, int y, int z) {
            return y > getSurfaceY(x, z) && !isProtectedOrOccupied(x, y, z);
        }

        @Override
        public boolean isSolidFoundation(int x, int y, int z) {
            if (isolated && (x < 13 || x > 19 || Math.abs(z) > 3)) return false;
            if (moat && Math.max(Math.abs(x), Math.abs(z)) == 6) return false;
            return !holes.contains(new BlockPos3i(x, y, z)) && !isProtectedOrOccupied(x, y, z)
                    && y <= (isWaterSurface(x, z) ? seabed : getSurfaceY(x, z));
        }

        @Override
        public boolean isWalkableSurface(int x, int y, int z) {
            return isSolidFoundation(x, y, z) || (y == getSurfaceY(x, z) && isPlayerPlaced(x, y, z));
        }

        @Override
        public boolean isProtectedOrOccupied(int x, int y, int z) {
            return !isLoaded(x, y, z) || isPlayerPlaced(x, y, z)
                    || placed.containsKey(new BlockPos3i(x, y, z))
                    || (isWaterSurface(x, z) && y <= 63 && y > seabed);
        }

        @Override
        public boolean isLoaded(int x, int y, int z) {
            return !unloaded.contains(new BlockPos3i(x >> 4, 0, z >> 4));
        }

        @Override
        public boolean isWaterSurface(int x, int z) {
            return harbor && z >= 18;
        }

        @Override
        public boolean isPlayerPlaced(int x, int y, int z) {
            return playerBlocks.contains(new BlockPos3i(x, y, z));
        }

        @Override
        public String blockId(int x, int y, int z) {
            return placed.getOrDefault(new BlockPos3i(x, y, z), y > getSurfaceY(x, z)
                    ? "minecraft:air" : "minecraft:dirt");
        }

        boolean write(WorldBlockPlacement block) {
            BlockPos3i pos = block.pos();
            assertFalse(playerBlocks.contains(pos));
            assertTrue(pos.y() > getSurfaceY(pos.x(), pos.z())
                    || block.blockStateSpec().endsWith("[waterlogged=true]"), block.toString());
            assertNull(placed.put(pos, block.blockId()));
            return true;
        }
    }

    private static void finish(ConstructionJob job, World world) {
        int time = job.getTotalBlocks() * job.getTicksPerStep() + 1;
        int completions = 0;
        while (!job.isCompleted() && time-- > 0) {
            var step = job.tickChecked(world, world::write);
            if (step.completedNow()) completions++;
            if (job.isBlocked()) fail(job.getJobId() + " blocked at " + job.getNextIndex());
        }
        assertEquals(1, completions);
        assertEquals(job.getTotalBlocks(), world.placed.size());
    }

    @Test
    void housesAndEveryWorkplaceHaveSupportedEntrancesAndFinishOnSlopes() {
        WorkplaceCatalog workplaces = WorkplaceCatalog.createDefault();
        for (BiomeStyle style : BiomeStyle.values()) {
            VillageRecord v = village(style);
            for (ProjectType type : ProjectType.values()) {
                if (type.requiresWaterEdge()) continue;
                checkBuilding(v, VillageArchitectureCatalog.getBlueprint(style, type), type.name());
            }
            for (var type : new ProjectType[]{ProjectType.MEDIUM_RESIDENCE,ProjectType.MULTI_STORY_TOWNHOUSE}) {
                checkBuilding(v,VillageArchitectureCatalog.compactHouse(style,style.palette(),type),type.name()+" compact");
            }
            for (WorkplaceSpec spec : workplaces.allConfiguredWorkplaces()) {
                for (WorkplaceSize size : WorkplaceSize.values()) {
                    checkBuilding(v, WorkplaceArchitectureCatalog.getBlueprint(spec, size, style),
                            spec.professionId() + size + style);
                }
            }
        }
    }

    @Test
    void cottageVariantsKeepTheirFootprintAndRotateWithTheReservation() {
        for (BiomeStyle style : BiomeStyle.values()) {
            var family = VillageArchitectureCatalog.getBlueprint(style, ProjectType.SMALL_COTTAGE);
            var layouts = new HashSet<StructureBlueprint>();
            var profiles = new HashSet<Set<BlockPos3i>>();
            for (int x = -44; x <= 44; x += 11) {
                for (int z = -44; z <= 44; z += 11) {
                    var bp = family.forSite(x, z);
                    if (!layouts.add(bp)) continue;
                    assertEquals(7, bp.width());
                    assertEquals(7, bp.depth());
                    assertEquals(6, bp.height());
                    assertEquals(1, bp.spawnMarkers().size());
                    assertEquals(
                            2,
                            bp.placements().stream()
                                    .filter(b -> b.blockStateSpec().contains("_bed["))
                                    .count());
                    assertTrue(
                            bp.placements().stream()
                                    .noneMatch(b -> b.blockStateSpec().endsWith("glass_pane")));
                    Set<BlockPos3i> shape = new HashSet<>();
                    for (var p : bp.placements()) {
                        if (p.dy() >= 3) shape.add(new BlockPos3i(p.dx(), p.dy(), p.dz()));
                    }
                    profiles.add(shape);
                    for (Facing2D facing : Facing2D.values()) {
                        var turned = family.rotated(facing).forSite(x, z);
                        assertEquals(bp.rotated(facing).placements(), turned.placements());
                        checkLayout(turned, style + " cottage " + x + "," + z + " " + facing);
                    }

                    // A reserved site must produce the same cells as the selected blueprint.
                    var town =
                            new VillageRecord(
                                    UUID.randomUUID(),
                                    "minecraft:overworld",
                                    "House",
                                    new BlockPos3i(x, 65, z - 16),
                                    style);
                    town.setExpansionRadiusBounds(10, 32);
                    var exact = Aabb3i.fromOriginAndSize(new BlockPos3i(x - 3, 65, z - 3), 7, 6, 7);
                    var plan =
                            planner.planBlueprintIgnoringZone(
                                    town, family, new World(), "lot", true, exact);
                    assertTrue(plan.success());
                    assertEquals(exact, plan.reservedZone());
                    var job = plan.job();
                    for (var p : bp.rotated(job.getFacing()).placements()) {
                        var at = job.getOrigin().offset(p.dx(), p.dy(), p.dz());
                        assertTrue(
                                job.getPlacements()
                                        .contains(new WorldBlockPlacement(at, p.blockStateSpec())));
                    }
                    finish(job, new World());
                }
            }
            assertEquals(3, layouts.size(), style.toString());
            assertEquals(3, profiles.size(), style.toString());
        }
    }

    @Test
    void exposedFoundationHasAStoneFootAndFramedUpperCourses() {
        var world =
                new World() {
                    @Override
                    public int getSurfaceY(int x, int z) {
                        return x < 16 ? 64 : 68;
                    }
                };
        var family =
                VillageArchitectureCatalog.getBlueprint(
                        BiomeStyle.PLAINS, ProjectType.SMALL_COTTAGE);
        var exact = Aabb3i.fromOriginAndSize(new BlockPos3i(13, 65, -3), 7, 10, 7);
        var result =
                planner.planBlueprintIgnoringZone(
                        village(BiomeStyle.PLAINS), family, world, "cliff", true, exact);
        assertTrue(result.success());
        var job = result.job();
        assertEquals(exact, job.getBoundingBox());
        assertEquals("minecraft:cobblestone", job.targetAt(new BlockPos3i(13, 65, -1)));
        assertEquals("minecraft:oak_log", job.targetAt(new BlockPos3i(13, 67, -1)));
        assertEquals("minecraft:stripped_oak_log", job.targetAt(new BlockPos3i(13, 68, 0)));
        finish(job, world);
    }

    private void checkBuilding(VillageRecord v, StructureBlueprint bp, String name) {
        if (bp.projectType().isResidential() || bp.projectType().isAidWorkplace()) {
            for (Facing2D facing : Facing2D.values()) {
                checkLayout(bp.rotated(facing), name + " / " + facing);
            }
        }
        World world = new World();
        world.slope = true;
        // Force the hillside. A ranked free survey correctly prefers an adjacent flat plot.
        var west = bp.rotated(Facing2D.WEST);
        var slope = Aabb3i.fromOriginAndSize(new BlockPos3i(16-west.width()/2,65,-west.depth()/2),
                west.width(),west.height(),west.depth());
        var plan = planner.planBlueprintIgnoringZone(v, bp, world, name, true, slope);
        assertTrue(plan.success(), name);
        ConstructionJob job = plan.job();
        StructureBlueprint rotated = bp.rotated(job.getFacing());
        BlockPos3i sill = job.getOrigin().offset(rotated.roadAttachDx(), 0, rotated.roadAttachDz());
        BlockPos3i step = sill.offset(job.getFacing(), 1);
        assertTrue(job.targetAt(step).endsWith("_stairs"));
        assertEquals(v.getBiomeStyle().palette().baseStone(), job.targetAt(step.below()));
        assertTrue(job.targetAt(step.below().offset(job.getFacing(), 1)).endsWith("_stairs"));
        finish(job, world);
    }

    private static void checkLayout(StructureBlueprint bp, String name) {
        Map<BlockPos3i, String> blocks = new HashMap<>();
        for (BlockPlacement rel : bp.placements()) {
            blocks.put(new BlockPos3i(rel.dx(), rel.dy(), rel.dz()), rel.blockStateSpec());
        }
        BlockPos3i sill = new BlockPos3i(bp.roadAttachDx(), 0, bp.roadAttachDz());
        assertTrue(blocks.containsKey(sill), name);
        assertFalse(blocks.containsValue("minecraft:glass_pane"), name + " unconnected glass");
        assertFalse(blocks.containsValue("minecraft:iron_bars"), name + " unconnected grille");

        // Flood from the ground through face-adjacent blocks to catch detached roof and trim.
        Set<BlockPos3i> disconnected = new HashSet<>(blocks.keySet());
        ArrayDeque<BlockPos3i> queue = new ArrayDeque<>();
        queue.add(sill);
        while (!queue.isEmpty()) {
            BlockPos3i p = queue.remove();
            if (!disconnected.remove(p)) continue;
            for (Facing2D dir : Facing2D.values()) queue.add(p.offset(dir, 1));
            queue.add(p.above());
            queue.add(p.below());
        }
        assertTrue(disconnected.isEmpty(), () -> name + " disconnected " + disconnected);

        // Walk from the front door with two free spaces above the floor. Upper levels must
        // be reached by stairs rising in the actual direction of movement.
        Set<BlockPos3i> visited = new HashSet<>();
        queue.add(sill);
        while (!queue.isEmpty()) {
            BlockPos3i p = queue.remove();
            if (!visited.add(p)) continue;
            for (Facing2D dir : Facing2D.values()) {
                BlockPos3i adjacent = p.offset(dir, 1);
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos3i dest = adjacent.above(dy);
                    String base = blocks.get(dest);
                    if (base == null || base.equals("minecraft:water")) continue;
                    if (dy == 1 && !base.contains("_stairs[facing=" + dir.serializedName())) continue;
                    if (dy == 0 && dest.y() != 0 && dest.y() != 4) continue;
                    if (dest.y() == 4 && !base.contains("_stairs")
                            && bp.projectType() != ProjectType.MULTI_STORY_TOWNHOUSE) continue;
                    if (passable(blocks.get(dest.above())) && passable(blocks.get(dest.above(2)))) queue.add(dest);
                }
            }
        }
        for (var entry : blocks.entrySet()) {
            String spec = entry.getValue();
            BlockPos3i p = entry.getKey();
            if (spec.contains("_door[") && spec.contains("half=lower")) {
                assertTrue(visited.contains(p.below()), name + ": door " + p);
                assertTrue(visited.contains(p.below().offset(bp.facing().opposite(), 1)), name + ": indoor " + p);
                if (!sill.equals(p.below())) {
                    assertTrue(visited.contains(p.below().offset(bp.facing(), 1)), name + ": outdoor " + p);
                }
            }
            if (p.y() == 1 && spec.contains("_stairs[") && spec.contains("half=bottom")
                    && bp.projectType() == ProjectType.MULTI_STORY_TOWNHOUSE) {
                assertNull(blocks.get(p.above(3)), name + ": first riser ceiling " + p);
            }
            if (spec.contains("_bed[") && spec.contains("part=foot")) {
                assertTrue(accessibleFrom(visited, p.below()), name + ": bed " + p);
            }
        }
        for (SpawnMarker marker : bp.spawnMarkers()) {
            BlockPos3i p = new BlockPos3i(marker.dx(), marker.dy() - 1, marker.dz());
            assertTrue(marker.kind() == SpawnMarker.MarkerKind.WORKSTATION
                    ? accessibleFrom(visited, p) : visited.contains(p), name + ": " + marker);
        }
    }

    private static boolean passable(String block) {
        return block == null || block.contains("_door[");
    }

    private static boolean accessibleFrom(Set<BlockPos3i> visited, BlockPos3i p) {
        for (Facing2D dir : Facing2D.values()) if (visited.contains(p.offset(dir, 1))) return true;
        return false;
    }

    @Test
    void theApproachMustConnectToTheHubEvenWhenTheDoorAndLandingAreClear() {
        World world = new World();
        VillageRecord v = village(BiomeStyle.PLAINS);
        v.addOccupiedZone(Aabb3i.singleBlock(v.getHubPos()).padHorizontal(4));
        world.moat = true;
        assertFalse(planner.plan(v, ProjectType.SMALL_COTTAGE, world, "moat").success());
        world.moat = false;
        assertTrue(planner.plan(v, ProjectType.SMALL_COTTAGE, world, "connected").success());
    }

    @Test
    void anIsolatedPlateauOrTooDeepRiverCannotYieldAFloatingBuilding() {
        VillageRecord village = village(BiomeStyle.PLAINS);
        World world = new World();
        world.isolated = true;
        assertFalse(planner.plan(village, ProjectType.SMALL_COTTAGE, world, "island").success());
        world.isolated = false;
        world.harbor = true;
        world.seabed = 35;
        assertFalse(planner.plan(village, ProjectType.TRERA_WATERFRONT_PIER, world, "deep").success());
        world.seabed = 60;
        var pier = planner.plan(village, ProjectType.TRERA_WATERFRONT_PIER, world, "shallow");
        assertTrue(pier.success());
        assertTrue(pier.job().getPlacements().stream().anyMatch(p -> p.blockStateSpec().contains("waterlogged=true")));
        finish(pier.job(), world);
    }

    @Test
    void aChangedSiteBeforeFirstBlockReleasesTheReservationWithoutStartingAid() {
        VillageRecord v = village(BiomeStyle.TAIGA);
        World world = new World();
        WorkplaceSpec spec = WorkplaceCatalog.createDefault().getByProfessionId("minecraft:farmer").orElseThrow();
        var plan = planner.planBlueprint(v, WorkplaceArchitectureCatalog.getBlueprint(
                spec, WorkplaceSize.SMALL, v.getBiomeStyle()), world, "aid", true);
        assertTrue(planner.commitPlanWithPriority(v, plan, 0, true));
        AidConstructionProject aid = AidConstructionProject.create("market", spec, WorkplaceSize.SMALL,
                v.getBiomeStyle(), 250L, 10, plan.reservedZone(), UUID.randomUUID(), null, false);
        v.addAidProject(aid.withBuilding("aid"));
        ConstructionJob job = plan.job();
        world.holes.add(job.getPlacements().get(2).pos().below());
        for (int i = 0; i < 3; i++) job.tickChecked(world, world::write);
        assertTrue(job.isBlocked());
        assertTrue(world.placed.isEmpty());
        assertTrue(job.retryUnstartedAid(v));
        assertTrue(v.getOccupiedZones().isEmpty());
        assertTrue(v.getConstructionQueue().isEmpty());
        var retried = v.findAidProject("market").orElseThrow();
        assertEquals(AidConstructionProject.Status.NO_SITE, retried.status());
        assertTrue(retried.plannedJobId().isEmpty());
        assertTrue(v.canCancelAid(retried));
    }

    @Test
    void aBlockedWriteDoesNotAdvanceTheCursorOrLockUnrelatedJobs() {
        VillageRecord v = village(BiomeStyle.PLAINS);
        World world = new World();
        ConstructionJob job = planner.plan(v, ProjectType.SMALL_COTTAGE, world, "first").job();
        v.enqueueConstruction(job);
        ConstructionJob next = planner.plan(v, ProjectType.MEDIUM_RESIDENCE, world, "second").job();
        v.enqueueConstruction(next);
        for (int i = 0; i < 3; i++) {
            job.tickChecked(world, p -> world.placed.isEmpty() && world.write(p));
        }
        assertEquals(1, job.getNextIndex());
        assertTrue(job.isBlocked());
        assertSame(next, ConstructionJob.runnable(v, world, 1L).orElseThrow());
        assertSame(job, ConstructionJob.runnable(v, world, 40L).orElseThrow());
        BlockPos3i player = job.getPlacements().get(1).pos();
        world.playerBlocks.add(player);
        assertTrue(job.tickChecked(world, world::write).placedBlocks().isEmpty());
        assertEquals(1, job.getPlacedCount());
        world.playerBlocks.clear();
        finish(job, world);
    }

    @Test
    void aRepairedFoundationCanResumeWithoutWritingThePlayersBlock() {
        World world = new World();
        var job = planner.plan(village(BiomeStyle.PLAINS), ProjectType.SMALL_COTTAGE, world, "repair").job();
        for (int i = 0; i < 3; i++) job.tickChecked(world, world::write);
        BlockPos3i footing = job.getPlacements().get(job.getNextIndex()).pos().below();
        world.holes.add(footing);
        for (int i = 0; i < 3; i++) job.tickChecked(world, world::write);
        assertTrue(job.isBlocked());
        world.holes.clear();
        world.playerBlocks.add(footing);
        finish(job, world);
        assertFalse(world.placed.containsKey(footing));
    }

    @Test
    void lateObstructionInDoorwayPreventsCompletionAndSpawningUntilRemoved() {
        VillageRecord v = village(BiomeStyle.PLAINS);
        World world = new World();
        var job = planner.plan(v, ProjectType.SMALL_COTTAGE, world, "late").job();
        for (int i = 0; i < 3; i++) job.tickChecked(world, world::write);
        var entry = job.getPlacements().stream().filter(p -> p.blockId().endsWith("_door")
                && p.blockStateSpec().contains("half=lower")).findFirst().orElseThrow();
        world.playerBlocks.add(entry.pos().offset(job.getFacing(), 1).above());
        for (int i = 0; i < job.getTotalBlocks() * 3 && !job.isBlocked(); i++) {
            var result = job.tickChecked(world, world::write);
            assertFalse(result.completedNow());
            assertTrue(result.spawnMarkersToTrigger().isEmpty());
        }
        assertTrue(job.isBlocked());
        assertFalse(job.isCompleted());
        world.playerBlocks.clear();
        finish(job, world);
    }
}
