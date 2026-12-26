package com.monetera.mnera.village;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An infrastructure order follows a real village lane. The path and finished asphalt form the
 * route graph; a shoulder is deliberately never a new lane, so widening cannot spread into fields.
 */
final class RoadWorks {
    private static final String ASPHALT = "minecraft:black_concrete";
    private static final String SHOULDER = "minecraft:stone_bricks";
    private static final String[] POST = {
            "minecraft:polished_andesite", "minecraft:polished_blackstone_brick_wall",
            "minecraft:polished_blackstone_brick_wall", "minecraft:sea_lantern",
            "minecraft:polished_blackstone_brick_slab"
    };
    private static final Facing2D[] DIRECTIONS = Facing2D.values();
    private static final int LAMP_DISTANCE = 7;
    private static final int MAX_RADIUS = 48;
    private final TerrainProbe probe;
    private final CivicProject type;
    private final BlockPos3i hub;
    private final int radius;
    private boolean desert;
    private final List<Aabb3i> blocked;
    private final Set<BlockPos3i> queued;
    private final Map<Long, BlockPos3i> lanes = new LinkedHashMap<>();

    private RoadWorks(VillageRecord village, TerrainProbe probe, CivicProject type,
                      List<Aabb3i> blocked, Set<BlockPos3i> queued) {
        this.probe = probe;
        this.type = type;
        hub = village.getHubPos();
        desert = village.getBiomeStyle() == BiomeStyle.DESERT;
        radius = Math.min(MAX_RADIUS, village.getMaxExpansionRadius());
        this.blocked = blocked;
        this.queued = queued;
    }

    static boolean handles(CivicProject type) {
        return type == CivicProject.ASPHALT || type == CivicProject.ROAD_WIDENING
                || type == CivicProject.STREETLIGHTS;
    }

    static ExpansionPlanner.PlanResult plan(VillageRecord village, TerrainProbe probe,
            CivicProject type, WorkplaceSize size, String jobId, Aabb3i reserved,
            List<Aabb3i> blocked, Set<BlockPos3i> queued) {
        if (type == CivicProject.STREETLIGHTS) {
            // Orders awaiting materials have a rectangle but no individual post positions yet.
            // Leave enough room that two paid crews cannot pick neighboring lamps.
            blocked = new ArrayList<>(blocked);
            for (var order : village.getAidProjects()) {
                Aabb3i zone = order.reservedZone();
                if (zone != null && !zone.equals(reserved) && type == CivicProject.fromId(order.professionId())) {
                    blocked.add(zone.padHorizontal(LAMP_DISTANCE - 1));
                }
            }
        }
        RoadWorks survey = new RoadWorks(village, probe, type, blocked, queued);
        survey.scan();
        int units = type.units(size);
        List<BlockPos3i> work = survey.choose(units, reserved);
        if (work.size() < units) return ExpansionPlanner.PlanResult.fail("No safe road section for " + type);
        List<WorldBlockPlacement> blocks = new ArrayList<>();
        for (BlockPos3i p : work) {
            if (type == CivicProject.STREETLIGHTS) {
                for (int i = 0; i < POST.length; i++) blocks.add(new WorldBlockPlacement(p.above(i + 1), POST[i]));
            } else {
                blocks.add(new WorldBlockPlacement(p, type == CivicProject.ASPHALT ? ASPHALT : SHOULDER));
            }
        }
        Aabb3i box = Aabb3i.singleBlock(blocks.get(0).pos());
        for (var b : blocks) box = box.union(Aabb3i.singleBlock(b.pos()));
        ProjectType project = size == WorkplaceSize.LARGE ? ProjectType.AID_WORKPLACE_LARGE : ProjectType.AID_WORKPLACE_SMALL;
        // Preserve the road's verified structure style across restarts, even when the bell is
        // across a biome boundary. This does not change the village or its architecture.
        BiomeStyle roadStyle = survey.desert ? BiomeStyle.DESERT : village.getBiomeStyle();
        ConstructionJob job = new ConstructionJob(jobId, project, roadStyle, Facing2D.NORTH,
                work.get(0), box, blocks, List.of()).withRegistryIds(null,
                        roadStyle == village.getBiomeStyle() ? village.getBiomeStyleId() : null);
        return canBuild(job, type, probe) ? ExpansionPlanner.PlanResult.ok(job, box, null, job.getFacing())
                : ExpansionPlanner.PlanResult.fail("Road section changed during planning");
    }

    private static long key(int x, int z) { return (long) x << 32 | (z & 0xffffffffL); }

    private void scan() {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                int x = hub.x() + dx, z = hub.z() + dz;
                if (!probe.isLoaded(x, hub.y(), z)) continue;
                int y = probe.getSurfaceY(x, z);
                if (Math.abs((long) y - hub.y()) > 16 || !probe.isRoadSurface(x, y, z)) continue;
                BlockPos3i p = new BlockPos3i(x, y, z);
                if (inStreet(probe, p, desert) && lane(probe, p)) lanes.put(key(x, z), p);
            }
        }
        // A desert village can have a bell in a river (classified as plains). The platform
        // confirms desert street pieces independently of that bell. Also recognize a previously
        // paved piece so a later widening order still respects its exact street boundaries.
        if (!desert && lanes.values().stream().anyMatch(p -> !probe.isPathSurface(p.x(), p.y(), p.z())
                && probe.isVillageStreet(p.x(), p.y(), p.z()))) {
            desert = true;
            lanes.values().removeIf(p -> !probe.isVillageStreet(p.x(), p.y(), p.z()));
        }
    }

    /** Follow bends and one-block grades before considering another stretch across a gap. */
    private List<List<BlockPos3i>> stretches(Map<Long, BlockPos3i> network, int minimum) {
        Set<BlockPos3i> visited = new HashSet<>();
        List<List<BlockPos3i>> result = new ArrayList<>();
        for (BlockPos3i start : network.values()) {
            if (!visited.add(start)) continue;
            ArrayDeque<BlockPos3i> frontier = new ArrayDeque<>();
            List<BlockPos3i> route = new ArrayList<>();
            frontier.add(start);
            while (!frontier.isEmpty()) {
                BlockPos3i p = frontier.removeFirst();
                route.add(p);
                for (Facing2D dir : DIRECTIONS) {
                    var next = network.get(key(p.x() + dir.stepX(), p.z() + dir.stepZ()));
                    if (next != null && Math.abs(next.y() - p.y()) <= 1 && visited.add(next)) frontier.add(next);
                }
            }
            if (route.size() >= minimum) result.add(route);
        }
        result.sort(Comparator.<List<BlockPos3i>>comparingInt(List::size).reversed()
                .thenComparingLong(route -> route.get(0).horizontalDistanceSq(hub)));
        return result;
    }

    private List<BlockPos3i> choose(int required, Aabb3i preferred) {
        List<BlockPos3i> candidates = new ArrayList<>();
        Set<BlockPos3i> tested = new HashSet<>();
        Set<BlockPos3i> paved = new HashSet<>();
        for (List<BlockPos3i> stretch : stretches(lanes, 2)) {
            if (type == CivicProject.ASPHALT) {
                for (BlockPos3i road : stretch) {
                    if (unpaved(probe, road, desert) && free(road)
                            && plainTop(probe, road) && !occupied(road)) candidates.add(road);
                }
            } else {
                for (BlockPos3i road : stretch) {
                    if (ASPHALT.equals(probe.blockId(road.x(), road.y(), road.z()))) paved.add(road);
                }
                // Complete one verge at a time. A lamp stands one space behind the shoulder.
                for (Facing2D side : DIRECTIONS) for (BlockPos3i road : stretch) {
                    BlockPos3i p = road.offset(side, type == CivicProject.STREETLIGHTS ? 2 : 1);
                    if (!tested.add(p) || !free(p)) continue;
                    if (type == CivicProject.ROAD_WIDENING) {
                        if (shoulder(probe, p, false, desert) && !occupied(p)) candidates.add(p);
                    } else candidates.add(p);
                }
            }
        }
        if (type != CivicProject.STREETLIGHTS) {
            // Removing a protected farm or an occupied house lot can split one long road into
            // many little fragments. Prefer an uninterrupted run of the actual writable cells.
            Map<Long, BlockPos3i> cells = new LinkedHashMap<>();
            for (BlockPos3i p : candidates) cells.put(key(p.x(), p.z()), p);
            candidates.clear();
            for (var segment : stretches(cells, 1)) candidates.addAll(segment);
        }
        if (!paved.isEmpty()) {
            // Keep successive paving, widening and lighting orders on the same street when possible.
            int distance = type == CivicProject.STREETLIGHTS ? 2 : 1;
            Set<BlockPos3i> besidePaving = new HashSet<>();
            for (BlockPos3i road : paved) {
                for (Facing2D direction : DIRECTIONS) besidePaving.add(road.offset(direction, distance));
            }
            candidates.sort(Comparator.comparingInt(p -> besidePaving.contains(p) ? 0 : 1));
        }
        if (preferred != null) {
            // A stable partition restores the quoted section first, then fills any new gaps.
            candidates.sort(Comparator.comparingInt(p -> preferred.containsHorizontal(p.x(), p.z()) ? 0 : 1));
        }
        List<BlockPos3i> chosen = new ArrayList<>();
        for (BlockPos3i p : candidates) {
            if (type == CivicProject.STREETLIGHTS && (!spaced(chosen, p) || !lampSite(probe, p, desert)
                    || probe.blockLight(p.x(), p.y() + 1, p.z()) > 6 || !emptyPost(p) || existingLight(probe, p))) continue;
            chosen.add(p);
            if (chosen.size() == required) break;
        }
        return chosen;
    }

    private boolean free(BlockPos3i ground) {
        if (ground.horizontalDistanceSq(hub) > (long) radius * radius
                || ground.horizontalDistanceSq(hub) < 4) return false;
        for (Aabb3i other : blocked) if (other.containsHorizontal(ground.x(), ground.z())) return false;
        int end = type == CivicProject.STREETLIGHTS ? POST.length : 0;
        for (int dy = 0; dy <= end; dy++) if (queued.contains(ground.above(dy))) return false;
        return true;
    }

    private boolean occupied(BlockPos3i p) { return probe.hasBlockingEntity(p.x(), p.y(), p.z()); }

    private boolean emptyPost(BlockPos3i p) {
        for (int dy = 1; dy <= POST.length; dy++) {
            BlockPos3i above = p.above(dy);
            if (!clear(probe, above) || occupied(above)) return false;
        }
        return true;
    }

    private static boolean spaced(Iterable<BlockPos3i> posts, BlockPos3i candidate) {
        for (BlockPos3i p : posts) {
            if (candidate.horizontalDistanceSq(p) < LAMP_DISTANCE * LAMP_DISTANCE) return false;
        }
        return true;
    }

    // Block light can lag just after a reload. Do not sell another lamp next to an existing one.
    private static boolean existingLight(TerrainProbe probe, BlockPos3i p) {
        for (int dx = 1 - LAMP_DISTANCE; dx < LAMP_DISTANCE; dx++) {
            for (int dz = 1 - LAMP_DISTANCE; dz < LAMP_DISTANCE; dz++) {
                if (dx * dx + dz * dz >= LAMP_DISTANCE * LAMP_DISTANCE) continue;
                int x = p.x() + dx, z = p.z() + dz;
                if (!probe.isLoaded(x, p.y(), z)) continue;
                int y = probe.getSurfaceY(x, z);
                if (POST[4].equals(probe.blockId(x, y, z)) && POST[3].equals(probe.blockId(x, y - 1, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean available(TerrainProbe t, BlockPos3i p) {
        return t.isLoaded(p.x(), p.y(), p.z()) && !t.isPlayerPlaced(p.x(), p.y(), p.z());
    }

    private static boolean solid(TerrainProbe t, BlockPos3i p) {
        return available(t, p) && t.isSolidFoundation(p.x(), p.y(), p.z())
                && !t.isProtectedOrOccupied(p.x(), p.y(), p.z());
    }

    private static boolean clear(TerrainProbe t, BlockPos3i p) {
        return available(t, p) && (!(t instanceof SiteTerrain site) || site.allowed(p))
                && t.isNaturalReplaceable(p.x(), p.y(), p.z())
                && !t.isProtectedOrOccupied(p.x(), p.y(), p.z());
    }

    private static boolean open(TerrainProbe t, BlockPos3i p) {
        return available(t, p.above()) && available(t, p.above(2)) && t.hasHeadroom(p.x(), p.y(), p.z());
    }

    private static boolean plainTop(TerrainProbe t, BlockPos3i p) {
        if (!open(t, p)) return false;
        return switch (t.blockId(p.x(), p.y() + 1, p.z())) {
            case "minecraft:air", "minecraft:cave_air", "minecraft:snow" -> true;
            default -> false;
        };
    }

    private static boolean lane(TerrainProbe t, BlockPos3i p) {
        return t.isRoadSurface(p.x(), p.y(), p.z()) && t.getSurfaceY(p.x(), p.z()) == p.y()
                && solid(t, p.below()) && open(t, p);
    }

    private static boolean inStreet(TerrainProbe t, BlockPos3i p, boolean desert) {
        return !desert || t.isVillageStreet(p.x(), p.y(), p.z());
    }

    private static boolean unpaved(TerrainProbe t, BlockPos3i p, boolean desert) {
        return t.isPathSurface(p.x(), p.y(), p.z()) || desert
                && "minecraft:smooth_sandstone".equals(t.blockId(p.x(), p.y(), p.z()))
                && t.isRoadSurface(p.x(), p.y(), p.z());
    }

    /** An edge must run along a lane, not extend out from its dead end. */
    private static boolean bordersLane(TerrainProbe t, BlockPos3i p, int distance, boolean desert) {
        for (Facing2D dir : DIRECTIONS) {
            BlockPos3i road = p.offset(dir, distance);
            if (!lane(t, road) || !inStreet(t, road, desert)) continue;
            if (distance == 2) {
                BlockPos3i middle = p.offset(dir, 1);
                if (!available(t, middle) || !inStreet(t, middle, desert) || !open(t, middle) || !solid(t, middle.below())
                        || !(solid(t, middle) || SHOULDER.equals(t.blockId(middle.x(), middle.y(), middle.z())))) continue;
            }
            for (int step : new int[]{-1, 1}) {
                BlockPos3i side = road.offset(dir.clockwise(), step);
                if (lane(t, side) || lane(t, side.above()) || lane(t, side.below())) return true;
            }
        }
        return false;
    }

    /** Keep curbs and posts away from foundations, crops, water, steep edges and private blocks. */
    private static boolean safeVerge(TerrainProbe t, BlockPos3i ground) {
        for (Facing2D dir : DIRECTIONS) {
            BlockPos3i n = ground.offset(dir, 1);
            int x = n.x(), z = n.z();
            if (!t.isLoaded(x, n.y(), z)) return false;
            int y = t.getSurfaceY(x, z);
            if (Math.abs((long) y - ground.y()) > 1) return false;
            BlockPos3i top = new BlockPos3i(x, y, z);
            if (!available(t, top) || !open(t, top)) return false;
            if (!solid(t, top) && !t.isRoadSurface(x, y, z) && !SHOULDER.equals(t.blockId(x, y, z))) return false;
        }
        return true;
    }

    private static boolean roadsideSoil(TerrainProbe t, BlockPos3i p, boolean desert) {
        if (t.canReplaceGround(p.x(), p.y(), p.z())) return true;
        return desert && solid(t, p) && "minecraft:sand".equals(t.blockId(p.x(), p.y(), p.z()))
                && inStreet(t, p, true);
    }

    private static boolean shoulder(TerrainProbe t, BlockPos3i p, boolean done, boolean desert) {
        return available(t, p) && inStreet(t, p, desert)
                && t.getSurfaceY(p.x(), p.z()) == p.y() && plainTop(t, p)
                && solid(t, p.below()) && (done ? SHOULDER.equals(t.blockId(p.x(), p.y(), p.z()))
                    : roadsideSoil(t, p, desert))
                && bordersLane(t, p, 1, desert) && safeVerge(t, p);
    }

    private static boolean lampSite(TerrainProbe t, BlockPos3i p, boolean desert) {
        return solid(t, p) && inStreet(t, p, desert) && (!desert || roadsideSoil(t, p, true))
                && solid(t, p.below()) && bordersLane(t, p, 2, desert) && safeVerge(t, p)
                && clear(t, p.above(POST.length + 1)) && t.isSkyClear(p.x(), p.y() + POST.length + 1, p.z());
    }

    /** Validate the exact outstanding work including every completed foundation on a resumed job. */
    static boolean canBuild(ConstructionJob job, CivicProject type, TerrainProbe t) {
        List<WorldBlockPlacement> blocks = job.getPlacements();
        WorkplaceSize size = job.getProjectType() == ProjectType.AID_WORKPLACE_LARGE
                ? WorkplaceSize.LARGE : WorkplaceSize.SMALL;
        boolean posts = type == CivicProject.STREETLIGHTS;
        boolean desert = job.getBiomeStyle() == BiomeStyle.DESERT;
        if (blocks.size() != type.units(size) * (posts ? POST.length : 1)) return false;
        Set<BlockPos3i> targets = new HashSet<>();
        List<BlockPos3i> bases = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            var p = block.pos();
            boolean done = i < job.getNextIndex();
            if (!targets.add(p) || !job.getBoundingBox().contains(p) || !available(t, p)) return false;
            if (done && !block.blockId().equals(t.blockId(p.x(), p.y(), p.z()))) return false;
            // A passer-by at the far end of a street should not hold up the entire crew.
            if (!done && i - job.getNextIndex() < job.getBlocksPerStep()
                    && t.hasBlockingEntity(p.x(), p.y(), p.z())) return false;
            if (posts) {
                if (!done && !clear(t, p)) return false;
                if (POST[0].equals(block.blockStateSpec())) {
                    BlockPos3i ground = p.below();
                    if (!spaced(bases, ground) || !lampSite(t, ground, desert)) return false;
                    if (job.getNextIndex() == 0 && existingLight(t, ground)) return false;
                    for (int dy = 0; dy < POST.length; dy++) {
                        if (!POST[dy].equals(job.targetAt(p.above(dy)))) return false;
                    }
                    bases.add(ground);
                }
            } else if (!pavement(t, type, block, done, desert)) return false;
        }
        return !posts || bases.size() == type.units(size);
    }

    private static boolean pavement(TerrainProbe t, CivicProject type, WorldBlockPlacement block,
                                    boolean done, boolean desert) {
        BlockPos3i p = block.pos();
        if (!inStreet(t, p, desert)) return false;
        if (type == CivicProject.ROAD_WIDENING) {
            return SHOULDER.equals(block.blockStateSpec()) && shoulder(t, p, done, desert);
        }
        return ASPHALT.equals(block.blockStateSpec()) && lane(t, p) && plainTop(t, p)
                && (done ? ASPHALT.equals(t.blockId(p.x(), p.y(), p.z())) : unpaved(t, p, desert));
    }

    /** A road job is never authorized to write air, protected soil, or an already upgraded lane. */
    static boolean canWrite(ConstructionJob job, WorldBlockPlacement block, CivicProject type, TerrainProbe t) {
        BlockPos3i p = block.pos();
        if (!available(t, p) || !block.blockId().equals(job.targetAt(p))) return false;
        if (type != CivicProject.STREETLIGHTS) return pavement(t, type, block, false, job.getBiomeStyle() == BiomeStyle.DESERT);
        if (!clear(t, p)) return false;
        String support = job.targetAt(p.below());
        return support == null ? solid(t, p.below()) : available(t, p.below())
                && support.equals(t.blockId(p.x(), p.y() - 1, p.z()));
    }
}
