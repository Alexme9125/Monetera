package com.monetera.mnera.village;

import java.util.Arrays;

/**
 * One immutable-world planning pass. Cache the loaded surface and the checked vertical interval
 * of each column; discard the survey before returning the plan, including a failed preview.
 */
final class ExpansionSurvey {
    private static final Facing2D[] DIRECTIONS = Facing2D.values();
    private static final int UNSEEN = -1;
    private static final int SOURCE = -2;
    private static final Column UNAVAILABLE = new Column(0, false, false, false, null);
    private final TerrainProbe probe;
    private final VillageRecord village;
    private final SiteSearch searchInfo;
    private final boolean grade;
    private int[] detourParent;
    private java.util.List<BlockPos3i> approach = java.util.List.of();
    private final BlockPos3i hub;
    private final int radius;
    private final int side;
    private final Column[] columns;
    private final int[] surface;
    private final Column[] footways;
    private final boolean[] centers;
    private final boolean[] futureWork;
    // Roads laid in a single relocation are walkable shared routes, never new building lots.
    private final java.util.BitSet sharedPaths = new java.util.BitSet();
    private final int[] parent;
    private final int[] queue;
    private int head;
    private int tail;
    private boolean started;
    private int[] alternate;
    private int[] visited;
    private int search;
    private int detourBudget;

    ExpansionSurvey(VillageRecord village, TerrainProbe probe, Aabb3i ownZone) {
        this(village, probe, ownZone, new SiteSearch("", VillagePlanning.Use.HOUSING, null));
    }

    ExpansionSurvey(VillageRecord village, TerrainProbe probe, Aabb3i ownZone, SiteSearch info) {
        this.village = village;
        searchInfo = info;
        grade = village.planning().grade;
        this.probe = probe;
        hub = village.getHubPos();
        // Includes the front edge of a 15-wide building and its longest permitted entry.
        radius = village.getMaxExpansionRadius() + 16;
        side = 2 * radius + 1;
        columns = new Column[side * side];
        surface = new int[columns.length];
        footways = new Column[columns.length];
        centers = new boolean[columns.length];
        futureWork = new boolean[columns.length];
        parent = new int[columns.length];
        Arrays.fill(parent, UNSEEN);
        queue = new int[columns.length];
        detourBudget = 4 * columns.length;
        // A house buffer may contain an actual public path. Only the hub itself and work that
        // will change the ground are unconditionally unavailable for walking.
        futureWork[index(hub.x(), hub.z())] = true;
        for (BlockPos3i pad : village.getReservedTreraPads()) {
            exclude(Aabb3i.singleBlock(pad).padHorizontal(ExpansionPlanner.LC2_PAD_CLEARANCE));
        }
        for (ConstructionJob job : village.getConstructionQueue()) {
            exclude(job.getBoundingBox());
            for (WorldBlockPlacement b : job.getPlacements()) {
                int k = index(b.pos().x(), b.pos().z());
                if (k < 0) continue;
                if (village.planning().settling
                        && "minecraft:dirt_path".equals(b.blockId())
                        && !job.getBoundingBox().containsHorizontal(b.pos().x(), b.pos().z()))
                    sharedPaths.set(k);
                else futureWork[k] = true;
            }
        }
        for (var plot : village.planning().plots()) {
            if (!plot.zone() && plot != info.exact) exclude(plot.box());
        }
        for (AidConstructionProject aid : village.getAidProjects()) {
            if (aid.reservedZone() != null && !aid.reservedZone().equals(ownZone)) exclude(aid.reservedZone());
        }
    }

    private void exclude(Aabb3i zone) {
        int x0 = Math.max(zone.minX(), hub.x() - radius), x1 = Math.min(zone.maxX(), hub.x() + radius);
        int z0 = Math.max(zone.minZ(), hub.z() - radius), z1 = Math.min(zone.maxZ(), hub.z() + radius);
        for (int z = z0; z <= z1 && x0 <= x1; z++) {
            Arrays.fill(futureWork, index(x0, z), index(x1, z) + 1, true);
        }
    }

    private int index(int x, int z) {
        int dx = x - hub.x() + radius, dz = z - hub.z() + radius;
        return dx < 0 || dx >= side || dz < 0 || dz >= side ? -1 : dz * side + dx;
    }

    private int x(int k) { return hub.x() - radius + k % side; }
    private int z(int k) { return hub.z() - radius + k / side; }

    /** Suppresses duplicates between rounded ring samples and the exact infill scan. */
    boolean newCenter(int x, int z, int halfDepth) {
        int k = index(x, z);
        if (k < 0 || centers[k]) return false;
        centers[k] = true;
        // Once the shared flood has visited every accessible column, a site without even
        // one possible reachable landing needs no further terrain or volume probes.
        if (started && head == tail && !possibleLanding(x, z, halfDepth)) return false;
        var c = column(x,z);
        if (!c.land) reject(x,z,c);
        return c.land;
    }

    private boolean possibleLanding(int cx, int cz, int halfDepth) {
        for (Facing2D dir : DIRECTIONS) {
            for (int n = 2; n <= ExpansionPlanner.MAX_ROAD_SPUR_LENGTH; n++) {
                int k = index(cx + dir.stepX() * (halfDepth + n), cz + dir.stepZ() * (halfDepth + n));
                if (k >= 0 && parent[k] != UNSEEN) return true;
            }
        }
        return false;
    }

    /** Candidate base heights. The complete floor sits above the highest natural point. */
    record Site(int low, int high) {}

    private void reject(int x, int z, Column c) {
        int y = c == UNAVAILABLE ? hub.y() : c.y;
        if (!probe.isLoaded(x, y, z)) {
            searchInfo.reject("unloaded", new BlockPos3i(x, y, z));
            return;
        }
        if (c == UNAVAILABLE) {
            int index = index(x, z);
            if (index < 0 || futureWork[index]) {
                searchInfo.reject("reserved", new BlockPos3i(x, y, z));
                return;
            }
            y = surface[index];
            if (!probe.isLoaded(x, y, z)) {
                searchInfo.reject("unloaded", new BlockPos3i(x, y, z));
                return;
            }
        }
        String id = probe.blockId(x, y, z);
        searchInfo.reject(
                c.water
                        ? "water"
                        : c.road
                                ? "road"
                                : id.endsWith("_log")
                                                || id.endsWith("_leaves")
                                                || id.equals("minecraft:bamboo")
                                        ? "trees"
                                        : "protected",
                new BlockPos3i(x, y, z));
    }

    Site drySite(Aabb3i box) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, wet = 0;
        for (int z = box.minZ(); z <= box.maxZ(); z++) {
            for (int x = box.minX(); x <= box.maxX(); x++) {
                Column c = column(x, z);
                if (!c.land && !(grade && c.water && ++wet * 3 <= box.footprintArea())) {
                    reject(x, z, c);
                    return null;
                }
                low = Math.min(low, c.y);
                high = Math.max(high, c.y);
                if ((long) high - low
                        > (grade
                                ? ExpansionPlanner.MAX_FOUNDATION_PILLAR_DEPTH
                                : ExpansionPlanner.MAX_ELEVATION_DELTA)) {
                    searchInfo.reject("slope", new BlockPos3i(x, c.y, z));
                    return null;
                }
            }
        }
        return new Site(low, high);
    }

    boolean clear(Aabb3i padded, Aabb3i box, int low, int top) {
        for (int z = padded.minZ(); z <= padded.maxZ(); z++) {
            for (int x = padded.minX(); x <= padded.maxX(); x++) {
                boolean inside = box.containsHorizontal(x, z);
                // Queued entrance steps may meet the outside of a reservation. They still
                // cannot occupy its footprint, its own stairs, or any certified walking route.
                Column c = inspectColumn(x, z, inside);
                if (!c.land && !(c.water && (grade || !inside)) && !(!inside && c.road)) {
                    reject(x, z, c);
                    return false;
                }
                if (Math.abs((long) c.y - low) > ExpansionPlanner.MAX_FOUNDATION_PILLAR_DEPTH)
                    return false;
                if (!c.water && !protectedFreeBelow(c, x, z, low)) return false;
                if (!clearAbove(c, x, z, top)) {
                    int y = c.checkedHigh + 1;
                    String id = probe.isLoaded(x, y, z) ? probe.blockId(x, y, z) : "";
                    searchInfo.reject(
                            id.endsWith("_leaves") || id.endsWith("_log") ? "trees" : "protected",
                            new BlockPos3i(x, y, z));
                    return false;
                }
            }
        }
        return true;
    }

    private boolean protectedFreeBelow(Column c, int x, int z, int bottom) {
        while (c.checkedLow > bottom) {
            int y = c.checkedLow - 1;
            if (c.blockedBelow || !probe.isLoaded(x, y, z) || probe.isPlayerPlaced(x, y, z)
                    || probe.isProtectedOrOccupied(x, y, z)) {
                c.blockedBelow = true;
                return false;
            }
            c.checkedLow = y;
        }
        return true;
    }

    private boolean clearAbove(Column c, int x, int z, int top) {
        while (c.checkedHigh < top) {
            int y = c.checkedHigh + 1;
            if (c.blockedAbove || !probe.isLoaded(x, y, z) || probe.isPlayerPlaced(x, y, z)
                    || probe.isProtectedOrOccupied(x, y, z) || !probe.isNaturalReplaceable(x, y, z)) {
                c.blockedAbove = true;
                return false;
            }
            c.checkedHigh = y;
        }
        return true;
    }

    private Column column(int x, int z) {
        return inspectColumn(x, z, true);
    }

    private Column inspectColumn(int x, int z, boolean excludeWork) {
        int k = index(x, z);
        if (k < 0 || (excludeWork && futureWork[k])) return UNAVAILABLE;
        if (columns[k] == null) columns[k] = inspect(x, z);
        return columns[k];
    }

    private Column inspect(int x, int z) {
        if (!probe.isLoaded(x, hub.y(), z)) return UNAVAILABLE;
        int y = probe.getSurfaceY(x, z);
        surface[index(x,z)] = y;
        if (!probe.isLoaded(x, y, z) || !probe.isLoaded(x, y + 2, z)
                || probe.isPlayerPlaced(x, y, z)) return UNAVAILABLE;
        String id = probe.blockId(x, y, z);
        boolean road =
                sharedPaths.get(index(x, z))
                        || village.planning().publicWay(x, y, z, id)
                        || probe.isRoadSurface(x, y, z)
                        || ("minecraft:stone_bricks".equals(id) && besideRoad(x, y, z));
        boolean land = !road && probe.isSolidFoundation(x, y, z) && !probe.isProtectedOrOccupied(x, y, z);
        Facing2D stair = null;
        if (!land && !road) {
            if (probe.isWaterSurface(x, z)) return new Column(y, false, false, true, null);
            if (id.endsWith("_stairs")) {
                for (Facing2D dir : DIRECTIONS) {
                    if (probe.isApproachStair(x, y, z, dir)) {
                        stair = dir;
                        break;
                    }
                }
            }
            if (stair == null) return UNAVAILABLE;
        }
        // The top of a roof, a detached shelf or a block over a cavity is not a building site
        // or a footpath. Named surfaces must have natural support immediately below them.
        if (!id.isEmpty() && (!probe.isLoaded(x, y - 1, z) || !probe.isSolidFoundation(x, y - 1, z)
                || probe.isPlayerPlaced(x, y - 1, z))) return UNAVAILABLE;
        if (road && !probe.isWalkableSurface(x, y, z)) return UNAVAILABLE;
        return new Column(y, land, road, false, stair);
    }

    boolean water(int x,int z) { return column(x,z).water; }

    int height(int x, int z) { return column(x, z).y; }

    /** An approach may end on an existing road but may not cover or replace that road. */
    boolean acceptsStep(int x, int floor, int z) {
        Column c = column(x, z);
        return (c.land || (c.road && c.y == floor)) && c.y <= floor
                && (c.y < floor || !(probe instanceof SiteTerrain site) || site.walkingClear(x,floor,z))
                && (long) floor - c.y <= (grade ? ExpansionPlanner.MAX_FOUNDATION_PILLAR_DEPTH : ExpansionPlanner.MAX_ELEVATION_DELTA) + 1
                && clearAbove(c, x, z, floor + 2) && probe.hasHeadroom(x, floor, z);
    }

    /** Prefer a door adjoining an existing public road when choosing between safe orientations. */
    boolean facesRoad(int cx, int cz, Facing2D facing, int halfDepth) {
        for (int n = 1; n <= ExpansionPlanner.MAX_ROAD_SPUR_LENGTH; n++) {
            Column c = column(cx + facing.stepX() * (halfDepth + n), cz + facing.stepZ() * (halfDepth + n));
            if (c.road) return true;
            if (!c.land) break;
        }
        return false;
    }

    private boolean besideRoad(int x, int y, int z) {
        for (Facing2D dir : DIRECTIONS) {
            int nx = x + dir.stepX(), nz = z + dir.stepZ();
            if (probe.isLoaded(nx, y, nz) && probe.isRoadSurface(nx, y, nz)) return true;
        }
        return false;
    }

    private static boolean paving(String id) {
        return switch (id) {
            case "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:stone_bricks",
                    "minecraft:smooth_sandstone", "minecraft:cut_sandstone", "minecraft:smooth_red_sandstone",
                    "minecraft:polished_andesite", "minecraft:smooth_stone", "minecraft:bricks" -> true;
            default -> false;
        };
    }

    // A bell may hang three blocks above a path beneath a wooden canopy. A height map sees
    // the roof. Read the floor under it, without making any of these columns buildable.
    private Column plaza(int x, int z) {
        if (Math.abs(x - hub.x()) > 8 || Math.abs(z - hub.z()) > 8) return UNAVAILABLE;
        for (int dy = 0; dy >= -5; dy--) {
            int y = hub.y() + dy;
            if (!probe.isLoaded(x, y - 1, z) || !probe.isLoaded(x, y + 2, z)
                    || probe.isPlayerPlaced(x, y, z) || probe.isPlayerPlaced(x, y - 1, z)) continue;
            String id = probe.blockId(x, y, z);
            if (!TerrainProbe.isGround(id) && !probe.isRoadSurface(x, y, z) && !paving(id)
                    && !(id.endsWith("_planks") && besideRoad(x, y, z))) continue;
            if (!probe.isSolidFoundation(x, y - 1, z) || !probe.isWalkableSurface(x, y, z)) continue;
            Column floor = new Column(y, false, false, false, null);
            if (clearAbove(floor, x, z, y + 2) && probe.hasHeadroom(x, y, z)) return floor;
        }
        return UNAVAILABLE;
    }

    private int walkable(int x, int z) {
        int k = index(x, z);
        if (k < 0 || futureWork[k]) return -1;
        if (footways[k] == null) {
            Column c = column(x, z);
            if (c == UNAVAILABLE) c = plaza(x, z);
            footways[k] = c != UNAVAILABLE && !c.water
                    && (!(probe instanceof SiteTerrain site) || site.walkingClear(x,c.y,z))
                    && (c.stair != null || probe.isWalkableSurface(x, c.y, z))
                    && clearAbove(c, x, z, c.y + 2) && probe.hasHeadroom(x, c.y, z) ? c : UNAVAILABLE;
        }
        return footways[k] == UNAVAILABLE ? -1 : k;
    }

    private boolean connected(int a, int b, Facing2D dir) {
        Column from = footways[a], to = footways[b];
        if (from.stair != null || to.stair != null) {
            if (from.stair != null && from.stair != dir && from.stair != dir.opposite()) return false;
            if (to.stair != null && to.stair != dir && to.stair != dir.opposite()) return false;
            // Connect the low edge of a bottom stair to the lower floor and the high edge to
            // the upper floor. Never assume a villager can jump a stair from the side.
            if (from.y - (from.stair == dir.opposite() ? 1 : 0) != to.y - (to.stair == dir ? 1 : 0)) return false;
        }
        if (from.y == to.y) return true;
        if (Math.abs((long) from.y - to.y) != 1) return false;
        // Crossing an elevation change needs more than two empty cells in the lower column.
        int lower = from.y < to.y ? a : b;
        return clearAbove(footways[lower], x(lower), z(lower), footways[lower].y + 3);
    }

    /** Find standing cells from which a villager can approach the hub directly. */
    boolean hasFrontage() {
        if (!started) {
            started = true;
            for (Facing2D dir : DIRECTIONS) {
                int neighbor = walkable(hub.x() + dir.stepX(), hub.z() + dir.stepZ());
                if (neighbor >= 0 && footways[neighbor].y >= hub.y() - 3 && footways[neighbor].y <= hub.y()) {
                    parent[neighbor] = SOURCE;
                    queue[tail++] = neighbor;
                }
            }
            // A desert fountain may have the bell on its own block in a pool. The street two
            // cells away is close enough for interaction. Water is never a node of the flood.
            if (tail == 0) {
                for (Facing2D dir : DIRECTIONS) {
                    int bank = streetAcrossPool(dir);
                    if (bank < 0) bank = coveredWellRim(dir);
                    if (bank < 0) bank = decoratedBell(dir);
                    if (bank >= 0) {
                        parent[bank] = SOURCE;
                        queue[tail++] = bank;
                    }
                }
            }
        }
        return tail > 0;
    }

    // Generated spruce trapdoor pedestals and roofed acacia wells leave standing room
    // at the second cell. Require the actual material sequence and a connected public lane.
    private int decoratedBell(Facing2D dir) {
        BlockPos3i inner = hub.offset(dir, 1), rim = hub.offset(dir, 2), exit = hub.offset(dir, 3);
        for (BlockPos3i p : new BlockPos3i[] {inner, rim, exit}) {
            for (int dy = -4; dy <= 1; dy++) {
                int y = hub.y() + dy;
                if (!probe.isLoaded(p.x(), y, p.z()) || probe.isPlayerPlaced(p.x(), y, p.z()))
                    return -1;
            }
        }
        boolean spruce =
                "minecraft:spruce_planks".equals(probe.blockId(hub.x(), hub.y() - 1, hub.z()))
                        && "minecraft:spruce_trapdoor"
                                .equals(probe.blockId(inner.x(), hub.y() - 1, inner.z()))
                        && probe.isRoadSurface(inner.x(), hub.y() - 2, inner.z())
                        && probe.hasHeadroom(inner.x(), hub.y() - 1, inner.z());
        boolean well =
                !spruce
                        && probe.isNaturalWaterSource(inner.x(), hub.y() - 2, inner.z())
                        && "minecraft:acacia_stairs"
                                .equals(probe.blockId(inner.x(), hub.y() + 1, inner.z()))
                        && "minecraft:acacia_wood"
                                .equals(probe.blockId(rim.x(), hub.y() - 2, rim.z()))
                        && TerrainProbe.standingTorch(probe.blockId(rim.x(), hub.y() - 1, rim.z()))
                        && probe.hasHeadroom(inner.x(), hub.y() - 2, inner.z())
                        && probe.hasHeadroom(rim.x(), hub.y() - 2, rim.z());
        if (!spruce && !well) return -1;
        int floor = hub.y() - (spruce ? 2 : 3);
        int street = walkable(exit.x(), exit.z());
        if (street < 0
                || footways[street].y != floor
                || !probe.isRoadSurface(exit.x(), floor, exit.z())) return -1;
        int k = index(rim.x(), rim.z());
        if (k < 0 || futureWork[k] || !probe.isRoadSurface(rim.x(), floor, rim.z())) return -1;
        if (spruce) {
            if (walkable(rim.x(), rim.z()) < 0 || footways[k].y != floor) return -1;
        } else {
            if (!probe.isWalkableSurface(rim.x(), floor + 1, rim.z())
                    || !probe.isSolidFoundation(rim.x(), floor - 1, rim.z())) return -1;
            footways[k] = new Column(floor + 1, false, false, false, null);
        }
        if (connected(k, street, dir)) return k;
        footways[k] = UNAVAILABLE;
        return -1;
    }

    /** A bell can hang over a roofed well. Only the dry masonry rim facing an actual path
     * is a destination. Neither the water under the beam nor the roof becomes a walkable node. */
    private int coveredWellRim(Facing2D dir) {
        BlockPos3i water = hub.below(3).offset(dir, 1);
        BlockPos3i rim = water.offset(dir, 1);
        BlockPos3i street = rim.offset(dir, 1).below();
        int k = index(rim.x(), rim.z());
        if (k < 0 || futureWork[k]) return -1;
        for (BlockPos3i p : new BlockPos3i[]{water, rim}) {
            if (!probe.isLoaded(p.x(), p.y() - 2, p.z()) || !probe.isLoaded(p.x(), p.y() + 4, p.z())
                    || !probe.hasHeadroom(p.x(), p.y(), p.z())) return -1;
            for (int y = p.y() - 2; y <= p.y() + 4; y++) {
                if (probe.isPlayerPlaced(p.x(), y, p.z())) return -1;
            }
        }
        if (!"minecraft:water".equals(probe.blockId(water.x(), water.y(), water.z()))
                || !probe.blockId(water.x(), hub.y() + 1, water.z()).endsWith("_log")
                || !probe.isNaturalReplaceable(water.x(), hub.y(), water.z())
                || !wellStone(rim) || !wellStone(rim.below())
                || !probe.isSolidFoundation(rim.x(), rim.y() - 2, rim.z())
                || !probe.isWalkableSurface(rim.x(), rim.y(), rim.z())) return -1;
        int next = walkable(street.x(), street.z());
        if (next < 0 || footways[next].y != street.y()
                || !probe.isRoadSurface(street.x(), street.y(), street.z())) return -1;
        Column floor = new Column(rim.y(), false, false, false, null);
        footways[k] = floor;
        if (connected(k, next, dir)) return k;
        footways[k] = UNAVAILABLE;
        return -1;
    }

    private boolean wellStone(BlockPos3i p) {
        String id = probe.blockId(p.x(), p.y(), p.z());
        return "minecraft:cobblestone".equals(id) || "minecraft:mossy_cobblestone".equals(id);
    }

    private int streetAcrossPool(Facing2D dir) {
        int x = hub.x() + dir.stepX(), z = hub.z() + dir.stepZ();
        Column pool = column(x, z);
        if (!pool.water || pool.y > hub.y() || pool.y < hub.y() - 1
                || !probe.isNaturalWaterSource(x, pool.y, z) || !probe.hasHeadroom(x, pool.y, z)
                || !clearAbove(pool, x, z, hub.y() + 2)) return -1;
        int bx = x + dir.stepX(), bz = z + dir.stepZ();
        int bank = walkable(bx, bz);
        if (!isStreet(bank, pool.y)) return -1;
        // A single block on an island or a natural bank is not a connected village lane.
        for (Facing2D side : DIRECTIONS) {
            if (side == dir.opposite()) continue;
            int next = walkable(bx + side.stepX(), bz + side.stepZ());
            if (isStreet(next, pool.y) && connected(bank, next, side)) return bank;
        }
        return -1;
    }

    private boolean isStreet(int index, int y) {
        if (index < 0 || footways[index].y != y) return false;
        int x = x(index), z = z(index);
        return !probe.isPlayerPlaced(x, y, z) && (probe.isRoadSurface(x, y, z) || paving(probe.blockId(x, y, z)));
    }

    /**
     * Grow a shared shortest-path tree from the loaded hub frontage. If its preferred route is
     * about to be covered by this house or stairway, look for a real detour before rejecting it.
     */
    boolean reaches(BlockPos3i landing, Aabb3i house, Aabb3i steps) {
        int goal = walkable(landing.x(), landing.z());
        if (goal < 0 || footways[goal].y != landing.y() || !hasFrontage()) return false;
        while (head < tail && parent[goal] == UNSEEN) {
            int p = queue[head++];
            for (Facing2D dir : DIRECTIONS) {
                int k = walkable(x(p) + dir.stepX(), z(p) + dir.stepZ());
                if (k < 0 || parent[k] != UNSEEN || !connected(p, k, dir)) continue;
                parent[k] = p;
                queue[tail++] = k;
            }
        }
        if (parent[goal] == UNSEEN) return false;
        var path = new java.util.ArrayList<BlockPos3i>();
        for (int p = goal; p >= 0; p = parent[p]) {
            if (blocked(p, house, steps)) return detour(goal, house, steps);
            path.add(new BlockPos3i(x(p),footways[p].y,z(p)));
        }
        approach = path;
        return true;
    }

    private boolean blocked(int p, Aabb3i house, Aabb3i steps) {
        return house.containsHorizontal(x(p), z(p)) || steps.containsHorizontal(x(p), z(p));
    }

    private boolean detour(int goal, Aabb3i house, Aabb3i steps) {
        if (detourBudget <= 0) return false;
        if (alternate == null) {
            alternate = new int[columns.length];
            detourParent = new int[columns.length];
            visited = new int[columns.length];
        }
        int start = 0, end = 0;
        visited[goal] = ++search;
        alternate[end++] = goal;
        while (start < end && detourBudget-- > 0) {
            int p = alternate[start++];
            if (parent[p] == SOURCE) {
                var path = new java.util.ArrayList<BlockPos3i>();
                for (int at = p;;at = detourParent[at]) {
                    path.add(new BlockPos3i(x(at),footways[at].y,z(at)));
                    if (at == goal) break;
                }
                java.util.Collections.reverse(path);
                approach = path;
                return true;
            }
            for (Facing2D dir : DIRECTIONS) {
                int k = walkable(x(p) + dir.stepX(), z(p) + dir.stepZ());
                if (k < 0 || visited[k] == search || blocked(k, house, steps) || !connected(p, k, dir)) continue;
                visited[k] = search;
                detourParent[k] = p;
                alternate[end++] = k;
            }
        }
        return false;
    }

    boolean sharedPath(int x, int z) {
        int cell = index(x, z);
        return cell >= 0 && sharedPaths.get(cell);
    }

    /** Follow the certified walk to the first existing street. Pave bare soil only. */
    void connect(java.util.Map<BlockPos3i, String> blocks, java.util.List<Aabb3i> zones) {
        boolean settling = village.planning().settling;
        if (approach.isEmpty()
                || (!settling && (!grade || approach.get(0).horizontalDistanceSq(hub) < 24 * 24)))
            return;
        for (BlockPos3i p : approach) {
            int x = p.x(), y = p.y(), z = p.z();
            if (sharedPath(x, z)
                    || probe.isRoadSurface(x, y, z)
                    || p.horizontalDistanceSq(hub) <= (settling ? 2 : 25)) break;
            // The recessed path surface can make the last rise exceed a villager's step height.
            // Keep both level landing blocks and the immediate turning space at full height.
            if (p.horizontalDistanceSq(approach.get(0)) <= 2) continue;
            if (blocks.size() > 160
                    || village.planning().excluded(x, z)
                    || !probe.canReplaceGround(x, y, z)
                    || !probe.isSolidFoundation(x, y - 1, z)
                    || !probe.isNaturalReplaceable(x, y + 1, z)
                    || TerrainProbe.standingTorch(probe.blockId(x, y + 1, z))) continue;
            boolean busy = false;
            for (var zone : zones)
                if (zone.containsHorizontal(x, z)) {
                    busy = true;
                    break;
                }
            if (!busy) blocks.putIfAbsent(p, "minecraft:dirt_path");
        }
    }

    private static final class Column {
        final int y;
        final boolean land;
        final boolean road;
        final boolean water;
        final Facing2D stair;
        int checkedLow;
        int checkedHigh;
        boolean blockedBelow;
        boolean blockedAbove;

        Column(int y, boolean land, boolean road, boolean water, Facing2D stair) {
            this.y = checkedLow = checkedHigh = y;
            this.land = land;
            this.road = road;
            this.water = water;
            this.stair = stair;
        }
    }
}
