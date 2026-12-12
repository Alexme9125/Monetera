package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

final class DistrictArchitectureTest {
    private static final Set<CivicProject> BUILDINGS = EnumSet.of(
            CivicProject.TOWNHOUSE, CivicProject.VILLA, CivicProject.FACTORY, CivicProject.OFFICE);
    private static final Map<String, String> JOBS = Map.of(
            "minecraft:blast_furnace", "minecraft:armorer",
            "minecraft:smithing_table", "minecraft:toolsmith",
            "minecraft:grindstone", "minecraft:weaponsmith",
            "minecraft:lectern", "minecraft:librarian",
            "minecraft:cartography_table", "minecraft:cartographer");

    @TestFactory
    List<DynamicTest> allSizesBiomesAndRotations() {
        List<DynamicTest> cases = new ArrayList<>();
        for (CivicProject type : BUILDINGS) {
            for (WorkplaceSize size : WorkplaceSize.values()) {
                for (BiomeStyle style : BiomeStyle.values()) {
                    StructureBlueprint house = DistrictArchitecture.blueprint(type, size, style);
                    for (Facing2D direction : Facing2D.values()) {
                        String name = type + " " + size + " " + style + " " + direction;
                        cases.add(DynamicTest.dynamicTest(name, () -> {
                            StructureBlueprint plan = house.rotated(direction);
                            assertEquals(size.projectType(), plan.projectType());
                            assertEquals(style, plan.biomeStyle());
                            assertEquals(direction, plan.facing());
                            assertEquals(house.placements(), plan.rotated(Facing2D.NORTH).placements());
                            assertEquals(house.spawnMarkers(), plan.rotated(Facing2D.NORTH).spawnMarkers());
                            inspect(plan, type, size);
                        }));
                    }
                }
            }
        }
        return cases;
    }

    private static void inspect(StructureBlueprint plan, CivicProject type, WorkplaceSize size) {
        boolean large = size == WorkplaceSize.LARGE;
        boolean home = type == CivicProject.VILLA || type == CivicProject.TOWNHOUSE;
        int expected = (type == CivicProject.TOWNHOUSE || type == CivicProject.FACTORY ? 3 : 4) + (large ? 2 : 0);
        int floors = type == CivicProject.OFFICE && large ? 3 : 2;
        assertEquals(expected, type.units(size));
        assertEquals(expected, plan.spawnMarkers().size());
        assertTrue(plan.width() <= 15 && plan.depth() <= 15 && plan.width() % 2 == 1 && plan.depth() % 2 == 1);
        Facing2D front = plan.facing();
        BlockPos3i sill = new BlockPos3i(plan.roadAttachDx(), 0, plan.roadAttachDz());
        BlockPos3i center = new BlockPos3i(plan.width() / 2, 0, plan.depth() / 2);
        assertEquals(center.offset(front, front.swapsHorizontalAxes() ? center.x() : center.z()), sill);

        Map<BlockPos3i, String> blocks = new HashMap<>();
        for (BlockPlacement p : plan.placements()) {
            BlockPos3i pos = new BlockPos3i(p.dx(), p.dy(), p.dz());
            assertTrue(p.blockStateSpec().startsWith("minecraft:"));
            assertNull(blocks.put(pos, p.blockStateSpec()), pos.toString());
        }
        assertEquals(plan.width() * plan.depth(), blocks.keySet().stream().filter(k -> k.y() == 0).count());
        assertConnected(blocks.keySet(), sill);
        assertRoofLighting(plan, blocks, 4 * floors);
        Set<BlockPos3i> path = walk(blocks, sill, floors);
        for (int i = 0; i <= 3; i++) assertTrue(path.contains(sill.offset(front.opposite(), i)));
        Set<BlockPos3i> beds = new HashSet<>(), heads = new HashSet<>(), stations = new HashSet<>();
        Set<Integer> lit = new HashSet<>(), glazed = new HashSet<>(), used = new HashSet<>();
        int flights = 0;
        int entries = 0;
        for (var e : blocks.entrySet()) {
            String spec = e.getValue();
            String id = id(spec);
            BlockPos3i pos = e.getKey();
            if (JOBS.containsKey(id)) stations.add(pos);
            if (id.contains("glass")) glazed.add(pos.y() / 4);
            if (id.equals("minecraft:lantern")) {
                assertNotNull(blocks.get(pos.below()), "unsupported light " + pos);
                lit.add(pos.y() / 4);
            }
            if (id.endsWith("_door") && spec.contains("half=lower")) {
                entries++;
                assertTrue(spec.contains("facing=" + front.serializedName()));
                assertEquals(spec.replace("lower", "upper"), blocks.get(pos.above()));
                for (int i = -1; i <= 1; i++) assertTrue(path.contains(pos.below().offset(front, i)), pos.toString());
            }
            if (id.endsWith("_bed")) {
                assertTrue(home);
                assertNotNull(blocks.get(pos.below()));
                assertNull(blocks.get(pos.above()));
                assertNull(blocks.get(pos.above(2)));
                assertTrue(beside(path, pos.below()), "no bedside aisle at " + pos);
                if (spec.contains("part=foot")) {
                    beds.add(pos);
                    assertEquals(spec.replace("part=foot", "part=head"),
                            blocks.get(pos.offset(front.counterClockwise(), 1)));
                } else heads.add(pos);
            }
            if (id.endsWith("_stairs") && spec.contains("half=bottom")) {
                assertTrue(path.contains(pos), "unreachable stair " + pos);
                Facing2D up = pos.y() > 4 ? front : front.opposite();
                assertTrue(spec.contains("facing=" + up.serializedName()));
                for (int i = 1; i <= 3; i++) assertNull(blocks.get(pos.above(i)), "low clearance " + pos);
                if (pos.y() % 4 == 1) assertTrue(path.contains(pos.below().offset(up.opposite(), 1)));
                if (pos.y() % 4 == 0) assertTrue(path.contains(pos.offset(up, 1)));
                flights++;
            }
        }
        assertEquals((floors - 1) * 4, flights);
        assertEquals(type == CivicProject.VILLA ? 2 : 1, entries);
        assertEquals(home ? expected : 0, beds.size());
        assertEquals(beds.size(), heads.size());
        assertEquals(home ? 0 : expected, stations.size());
        Set<String> roles = new HashSet<>();
        Set<BlockPos3i> positions = new HashSet<>();
        for (SpawnMarker marker : plan.spawnMarkers()) {
            BlockPos3i pos = new BlockPos3i(marker.dx(), marker.dy(), marker.dz());
            assertTrue(positions.add(pos));
            assertNotNull(blocks.get(pos.below()));
            assertNull(blocks.get(pos.above()));
            used.add(pos.y() / 4);
            if (home) {
                assertEquals(SpawnMarker.MarkerKind.VILLAGER, marker.kind());
                assertEquals("minecraft:villager", marker.hint());
                assertNull(blocks.get(pos));
                assertTrue(path.contains(pos.below()));
                assertTrue(beds.contains(pos.offset(front.counterClockwise(), 1)));
            } else {
                assertEquals(SpawnMarker.MarkerKind.WORKSTATION, marker.kind());
                assertTrue(stations.remove(pos));
                assertEquals(JOBS.get(id(blocks.get(pos))), marker.hint());
                assertTrue(beside(path, pos.below()), "inaccessible job " + pos);
                roles.add(marker.hint());
            }
        }
        if (!home) assertEquals(type == CivicProject.OFFICE ? 2 : 3, roles.size());
        for (int i = 0; i < floors; i++) assertTrue(lit.contains(i) && glazed.contains(i) && used.contains(i));
    }

    /** Conservatively count light through open horizontal air only, with lanterns at level 15. */
    private static void assertRoofLighting(StructureBlueprint plan, Map<BlockPos3i, String> blocks, int roof) {
        Set<BlockPos3i> lit = new HashSet<>();
        ArrayDeque<BlockPos3i> lights = new ArrayDeque<>();
        blocks.forEach((pos, spec) -> {
            if (pos.y() >= roof && id(spec).equals("minecraft:lantern")) {
                lights.add(pos);
                lit.add(pos);
            }
        });
        for (int distance = 1; distance < 15; distance++) {
            for (int i = lights.size(); i > 0; i--) {
                BlockPos3i source = lights.remove();
                for (Facing2D dir : Facing2D.values()) {
                    BlockPos3i pos = source.offset(dir, 1);
                    if (!blocks.containsKey(pos) && lit.add(pos)) lights.add(pos);
                }
            }
        }
        for (int x = 0; x < plan.width(); x++) {
            for (int z = 0; z < plan.depth(); z++) {
                for (int y = plan.height() - 1; y >= roof - 1; y--) {
                    BlockPos3i tile = new BlockPos3i(x, y, z);
                    String state = blocks.get(tile);
                    if (state == null) continue;
                    String block = id(state);
                    boolean safeShape = block.endsWith("_slab") && !state.contains("type=top")
                            || block.endsWith("_stairs") && !state.contains("half=top")
                            || block.contains("glass") || block.equals("minecraft:lantern");
                    assertTrue(safeShape || lit.contains(tile.above()), () -> "unlit roof at " + tile);
                    break;
                }
            }
        }
    }

    private static String id(String spec) {
        int bracket = spec.indexOf('[');
        return bracket == -1 ? spec : spec.substring(0, bracket);
    }

    private static boolean beside(Set<BlockPos3i> path, BlockPos3i p) {
        for (Facing2D direction : Facing2D.values()) if (path.contains(p.offset(direction, 1))) return true;
        return false;
    }

    private static void assertConnected(Set<BlockPos3i> all, BlockPos3i start) {
        Set<BlockPos3i> left = new HashSet<>(all);
        ArrayDeque<BlockPos3i> todo = new ArrayDeque<>();
        todo.add(start);
        while (!todo.isEmpty()) {
            BlockPos3i pos = todo.remove();
            if (!left.remove(pos)) continue;
            todo.add(pos.above());
            todo.add(pos.below());
            for (Facing2D dir : Facing2D.values()) todo.add(pos.offset(dir, 1));
        }
        assertTrue(left.isEmpty(), () -> "detached blocks " + left);
    }

    private static boolean passable(String state) {
        return state == null || id(state).endsWith("_door");
    }

    /** Walk on the actual floors and climb only in the uphill direction of complete stair blocks. */
    private static Set<BlockPos3i> walk(Map<BlockPos3i, String> blocks, BlockPos3i start, int floors) {
        Set<BlockPos3i> visited = new HashSet<>();
        ArrayDeque<BlockPos3i> todo = new ArrayDeque<>();
        todo.add(start);
        while (!todo.isEmpty()) {
            BlockPos3i p = todo.remove();
            if (!visited.add(p)) continue;
            for (Facing2D dir : Facing2D.values()) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos3i q = p.offset(dir, 1).above(dy);
                    String base = blocks.get(q);
                    if (base == null || q.y() >= 4 * floors) continue;
                    if (dy == 0 && q.y() % 4 != 0) continue;
                    if (dy == 1 && (!base.contains("_stairs[facing=" + dir.serializedName() + ",half=bottom]")
                            || !passable(blocks.get(p.above(3))))) continue;
                    if (passable(blocks.get(q.above())) && passable(blocks.get(q.above(2)))) todo.add(q);
                }
            }
        }
        return visited;
    }

    private static final class Slope implements TerrainProbe {
        final Map<BlockPos3i, String> placed = new HashMap<>();

        @Override
        public int getSurfaceY(int x, int z) {
            return x >= -18 ? 65 : 64;
        }

        @Override
        public boolean isNaturalReplaceable(int x, int y, int z) {
            return y > getSurfaceY(x, z) && !isProtectedOrOccupied(x, y, z);
        }

        @Override
        public boolean isSolidFoundation(int x, int y, int z) {
            return y <= getSurfaceY(x, z);
        }

        @Override
        public boolean isProtectedOrOccupied(int x, int y, int z) {
            return placed.containsKey(new BlockPos3i(x, y, z));
        }

        @Override
        public boolean isWaterSurface(int x, int z) {
            return false;
        }

        @Override
        public String blockId(int x, int y, int z) {
            return placed.getOrDefault(new BlockPos3i(x, y, z),
                    isSolidFoundation(x, y, z) ? "minecraft:dirt" : "minecraft:air");
        }
    }

    @Test
    void everyDistrictPlanBuildsOnSlopingGroundAndFiresItsMarkersOnce() {
        ExpansionPlanner planner = new ExpansionPlanner();
        for (CivicProject type : BUILDINGS) {
            for (WorkplaceSize size : WorkplaceSize.values()) {
                for (BiomeStyle style : BiomeStyle.values()) {
                    Slope world = new Slope();
                    VillageRecord v = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Ridge",
                            new BlockPos3i(-34, 65, 20), style);
                    v.setExpansionRadiusBounds(16, 32);
                    var plan = CivicPlanner.planAid(planner, v, type.offer(), size, world, "district", null);
                    assertTrue(plan.success(), plan.failureReason());
                    ConstructionJob job = plan.job();
                    assertFalse(CivicPlanner.isCivic(job));
                    assertTrue(job.targetAt(job.sill().offset(job.getFacing(), 1)).endsWith("_stairs"));
                    int limit = job.getTotalBlocks() * job.getTicksPerStep() + 1;
                    int fired = 0;
                    while (!job.isCompleted() && --limit > 0) {
                        var step = job.tickChecked(world, block -> {
                            BlockPos3i p = block.pos();
                            assertTrue(p.y() > world.getSurfaceY(p.x(), p.z()));
                            assertNull(world.placed.put(p, block.blockId()));
                            return true;
                        });
                        assertFalse(job.isBlocked(), () -> type + " blocked at " + job.getNextIndex());
                        fired += step.spawnMarkersToTrigger().size();
                        if (!step.completedNow()) assertTrue(step.spawnMarkersToTrigger().isEmpty());
                    }
                    assertTrue(job.isCompleted());
                    assertEquals(type.units(size), fired);
                    assertEquals(job.getTotalBlocks(), world.placed.size());
                    assertTrue(ConstructionSafety.siteReady(job, world));
                    assertTrue(job.tickChecked(world, block -> false).spawnMarkersToTrigger().isEmpty());
                }
            }
        }
    }

    @Test
    void onlyFullBuildingsHaveDistrictBlueprints() {
        for (CivicProject type : CivicProject.values()) {
            if (!BUILDINGS.contains(type)) {
                assertThrows(IllegalArgumentException.class, () ->
                        DistrictArchitecture.blueprint(type, WorkplaceSize.SMALL, BiomeStyle.PLAINS));
            }
        }
    }
}
