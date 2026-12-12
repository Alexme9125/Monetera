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
    private final BlockPos3i hub;
    private final int radius;
    private final int side;
    private final Column[] columns;
    private final Column[] footways;
    private final boolean[] centers;
    private final boolean[] futureWork;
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
        this.probe = probe;
        hub = village.getHubPos();
        // Includes the front edge of a 15-wide building and its longest permitted entry.
        radius = village.getMaxExpansionRadius() + 16;
        side = 2 * radius + 1;
        columns = new Column[side * side];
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
                if (k >= 0) futureWork[k] = true;
            }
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
        return column(x, z).land;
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

    Site drySite(Aabb3i box) {
        // Reject cliffs, water, tree trunks and existing structures before scanning the interior.
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int i = 0; i < 4; i++) {
            Column c = column((i & 1) == 0 ? box.minX() : box.maxX(), i < 2 ? box.minZ() : box.maxZ());
            if (!c.land) return null;
            low = Math.min(low, c.y);
            high = Math.max(high, c.y);
        }
        if ((long) high - low > ExpansionPlanner.MAX_ELEVATION_DELTA) return null;
        for (int z = box.minZ(); z <= box.maxZ(); z++) {
            for (int x = box.minX(); x <= box.maxX(); x++) {
                Column c = column(x, z);
                if (!c.land) return null;
                low = Math.min(low, c.y);
                high = Math.max(high, c.y);
                if ((long) high - low > ExpansionPlanner.MAX_ELEVATION_DELTA) return null;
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
                if (!c.land && (inside || (!c.road && !c.water))) return false;
                if (Math.abs((long) c.y - low) > ExpansionPlanner.MAX_FOUNDATION_PILLAR_DEPTH) return false;
                if (!c.water && !protectedFreeBelow(c, x, z, low)) return false;
                if (!clearAbove(c, x, z, top)) return false;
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
        if (!probe.isLoaded(x, y, z) || !probe.isLoaded(x, y + 2, z)
                || probe.isPlayerPlaced(x, y, z)) return UNAVAILABLE;
        String id = probe.blockId(x, y, z);
        boolean road = probe.isRoadSurface(x, y, z)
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

    int height(int x, int z) { return column(x, z).y; }

    /** An approach may end on an existing road but may not cover or replace that road. */
    boolean acceptsStep(int x, int floor, int z) {
        Column c = column(x, z);
        return (c.land || (c.road && c.y == floor)) && c.y <= floor
                && (long) floor - c.y <= ExpansionPlanner.MAX_ELEVATION_DELTA + 1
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
            footways[k] = c != UNAVAILABLE && !c.water && (c.stair != null || probe.isWalkableSurface(x, c.y, z))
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
                    if (bank >= 0) {
                        parent[bank] = SOURCE;
                        queue[tail++] = bank;
                    }
                }
            }
        }
        return tail > 0;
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
        for (int p = goal; p >= 0; p = parent[p]) {
            if (blocked(p, house, steps)) return detour(goal, house, steps);
        }
        return true;
    }

    private boolean blocked(int p, Aabb3i house, Aabb3i steps) {
        return house.containsHorizontal(x(p), z(p)) || steps.containsHorizontal(x(p), z(p));
    }

    private boolean detour(int goal, Aabb3i house, Aabb3i steps) {
        if (detourBudget <= 0) return false;
        if (alternate == null) {
            alternate = new int[columns.length];
            visited = new int[columns.length];
        }
        int start = 0, end = 0;
        visited[goal] = ++search;
        alternate[end++] = goal;
        while (start < end && detourBudget-- > 0) {
            int p = alternate[start++];
            if (parent[p] == SOURCE) return true;
            for (Facing2D dir : DIRECTIONS) {
                int k = walkable(x(p) + dir.stepX(), z(p) + dir.stepZ());
                if (k < 0 || visited[k] == search || blocked(k, house, steps) || !connected(p, k, dir)) continue;
                visited[k] = search;
                alternate[end++] = k;
            }
        }
        return false;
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
