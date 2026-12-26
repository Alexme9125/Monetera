package com.monetera.mnera.village;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** A single survey or server tick. Readable headroom and permission to write are deliberately separate. */
final class SiteTerrain implements TerrainProbe {
    private static final Set<String> LOGS =
            Set.of(
                    "minecraft:oak_log",
                    "minecraft:birch_log",
                    "minecraft:spruce_log",
                    "minecraft:acacia_log",
                    "minecraft:jungle_log",
                    "minecraft:cherry_log",
                    "minecraft:dark_oak_log",
                    "minecraft:mangrove_log");
    private final TerrainProbe raw;
    private final VillageRecord village;
    private final VillagePlanning rules;
    private final boolean forest;
    private final Map<BlockPos3i, Boolean> trunks = new HashMap<>();
    private final Map<BlockPos3i, BlockPos3i> roots = new HashMap<>();
    private final Map<BlockPos3i, Integer> heights = new HashMap<>();

    SiteTerrain(VillageRecord v, TerrainProbe raw) {
        this(v, raw, true);
    }

    SiteTerrain(VillageRecord v, TerrainProbe raw, boolean building) {
        village = v;
        rules = v.planning();
        forest = building && rules.trees;
        this.raw = raw;
    }

    @Override
    public String blockId(int x, int y, int z) {
        return raw.blockId(x, y, z);
    }

    @Override
    public boolean isLoaded(int x, int y, int z) {
        return raw.isLoaded(x, y, z);
    }

    @Override
    public int blockLight(int x, int y, int z) {
        return raw.blockLight(x, y, z);
    }

    @Override
    public boolean hasBlockingEntity(Aabb3i area) {
        return raw.hasBlockingEntity(area);
    }

    @Override
    public boolean hasBlockingEntity(int x, int y, int z) {
        return raw.hasBlockingEntity(x, y, z);
    }

    @Override
    public boolean isRoadSurface(int x, int y, int z) {
        return raw.isRoadSurface(x, y, z);
    }

    @Override
    public boolean isPathSurface(int x, int y, int z) {
        return raw.isPathSurface(x, y, z);
    }

    @Override
    public boolean isVillageStreet(int x, int y, int z) {
        return raw.isVillageStreet(x, y, z);
    }

    @Override
    public boolean isApproachStair(int x, int y, int z, Facing2D dir) {
        return raw.isApproachStair(x, y, z, dir);
    }

    @Override
    public boolean isNaturalWaterSource(int x, int y, int z) {
        return raw.isNaturalWaterSource(x, y, z);
    }

    @Override
    public boolean isProtectedUnderwater(int x, int y, int z) {
        return raw.isProtectedUnderwater(x, y, z);
    }

    @Override
    public boolean isWaterSurface(int x, int z) {
        return raw.isWaterSurface(x, z);
    }

    @Override
    public boolean isSkyClear(int x, int y, int z) {
        return raw.isSkyClear(x, y, z);
    }

    @Override
    public boolean canReplaceGround(int x, int y, int z) {
        // Both routing and ConstructionSafety must see the same approved natural surfaces.
        return rules.settling
                ? VillageRelocation.canPave(raw, new BlockPos3i(x, y, z))
                : raw.canReplaceGround(x, y, z);
    }

    private boolean support(int x, int y, int z) {
        if (!rules.platforms || !raw.isPlayerPlaced(x, y, z) || !raw.isWalkableSurface(x, y, z))
            return false;
        return switch (blockId(x, y, z)) {
            case "minecraft:dirt",
                    "minecraft:grass_block",
                    "minecraft:stone",
                    "minecraft:cobblestone",
                    "minecraft:sandstone",
                    "minecraft:coarse_dirt" ->
                    true;
            default -> false;
        };
    }

    @Override
    public boolean isSolidFoundation(int x, int y, int z) {
        return raw.isSolidFoundation(x, y, z) || support(x, y, z);
    }

    @Override
    public boolean isWalkableSurface(int x, int y, int z) {
        return raw.isWalkableSurface(x, y, z) || support(x, y, z);
    }

    @Override
    public boolean isPlayerPlaced(int x, int y, int z) {
        return raw.isPlayerPlaced(x, y, z)
                && !TerrainProbe.standingTorch(blockId(x, y, z))
                && !support(x, y, z);
    }

    @Override
    public boolean isProtectedOrOccupied(int x, int y, int z) {
        return raw.isProtectedOrOccupied(x, y, z) && !support(x, y, z) && !soft(x, y, z);
    }

    @Override
    public boolean isNaturalReplaceable(int x, int y, int z) {
        return raw.isNaturalReplaceable(x, y, z) || soft(x, y, z);
    }

    private boolean soft(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        String id = blockId(x, y, z);
        return TerrainProbe.standingTorch(id) || forest && natural(x, y, z, id);
    }

    @Override
    public int getSurfaceY(int x, int z) {
        int top = raw.getSurfaceY(x, z);
        // Never treat a torch as the foundation, including on custom height maps.
        if (TerrainProbe.standingTorch(blockId(x, top, z))) top--;
        if (!forest) return top;
        int y = top;
        while (top - y < 20 && isLoaded(x, y, z) && natural(x, y, z, blockId(x, y, z))) y--;
        return y;
    }

    private boolean natural(int x, int y, int z, String id) {
        if (!id.startsWith("minecraft:") || raw.isPlayerPlaced(x, y, z) || rules.excluded(x, z))
            return false;
        if (id.endsWith("_leaves")) return raw.wildLeaf(x, y, z);
        if (!LOGS.contains(id) && !id.equals("minecraft:bamboo")) return false;
        var cell = new BlockPos3i(x, y, z);
        if (trunks.containsKey(cell)) return trunks.get(cell);
        // Only intact, rooted, single-trunk trees. A cabin, harvested pole, planted sapling,
        // hive or attached redstone device must not be mistaken for a natural tree.
        int lo = y, hi = y;
        while (y - lo < 18 && id.equals(blockId(x, lo - 1, z))) lo--;
        while (hi - lo < 18 && id.equals(blockId(x, hi + 1, z))) hi++;
        boolean bamboo = id.equals("minecraft:bamboo");
        boolean safe =
                hi - lo < 18
                        && (bamboo || hi - lo >= 2)
                        && raw.isSolidFoundation(x, lo - 1, z)
                        && !raw.isPlayerPlaced(x, lo - 1, z)
                        && isLoaded(x, hi + 1, z)
                        && (bamboo
                                ? raw.isNaturalReplaceable(x, hi + 1, z)
                                : raw.wildLeaf(x, hi + 1, z));
        for (int at = lo; safe && at <= hi; at++) {
            if (!isLoaded(x, at, z) || raw.isPlayerPlaced(x, at, z)) safe = false;
            for (var dir : Facing2D.values()) {
                int a = x + dir.stepX(), b = z + dir.stepZ();
                if (!isLoaded(a, at, b)
                        || raw.isPlayerPlaced(a, at, b)
                        || !(raw.isNaturalReplaceable(a, at, b)
                                || raw.wildLeaf(a, at, b)
                                || bamboo && "minecraft:bamboo".equals(blockId(a, at, b))))
                    safe = false;
            }
        }
        var root = new BlockPos3i(x, lo, z);
        for (int i = lo; i <= hi; i++) {
            BlockPos3i p = new BlockPos3i(x, i, z);
            trunks.put(p, safe);
            if (safe) roots.put(p, root);
        }
        if (safe) heights.put(root, hi - lo + 1);
        return safe;
    }

    // A survey can plan to fell trees only inside the building, never along an unmodified walk.
    boolean walkingClear(int x, int y, int z) {
        return !forest || raw.hasHeadroom(x, y, z);
    }

    boolean grade() {
        return rules.grade;
    }

    boolean allowed(BlockPos3i p) {
        if (rules.excluded(p.x(), p.z())) return false;
        String id = blockId(p.x(), p.y(), p.z());
        if (TerrainProbe.standingTorch(id)) return rules.torches;
        if (!forest
                && id.startsWith("minecraft:")
                && (id.endsWith("_tulip")
                        || id.equals("minecraft:poppy")
                        || id.equals("minecraft:dandelion")
                        || id.endsWith("_orchid")
                        || id.endsWith("_daisy")
                        || id.equals("minecraft:allium")
                        || id.equals("minecraft:azure_bluet")
                        || id.equals("minecraft:cornflower")
                        || id.equals("minecraft:lily_of_the_valley"))) return false;
        return true;
    }

    boolean prepare(ConstructionJob job, boolean execute) {
        if (CivicPlanner.isCivic(job) || job.getPlacedCount() != 0) return true;
        if (execute
                && (job.getProjectType().isResidential()
                        || job.getProjectType().isAidWorkplace())) {
            var space = job.getBoundingBox();
            if (hasBlockingEntity(space)) return false;
            // A new machine or player wall in an empty room must also pause the first write.
            for (int x = space.minX(); x <= space.maxX(); x++)
                for (int z = space.minZ(); z <= space.maxZ(); z++)
                    for (int y = job.getOrigin().y(); y <= space.maxY(); y++)
                        if (!isNaturalReplaceable(x, y, z) || isProtectedOrOccupied(x, y, z))
                            return false;
        }
        if (!forest) return true;
        var cells = new LinkedHashMap<BlockPos3i, String>();
        var box = job.getBoundingBox();
        for (int x = box.minX(); x <= box.maxX(); x++)
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    String id = blockId(x, y, z);
                    if (!natural(x, y, z, id)) continue;
                    // The bounding box also contains empty corners and, for civic works, entire
                    // streets. Only clear a cell that the actual blueprint needs.
                    boolean needed = job.targetAt(new BlockPos3i(x, y, z)) != null;
                    // The headroom of upstairs bedrooms is part of the house as well.
                    if (!needed && y >= job.getOrigin().y())
                        needed = job.targetAt(new BlockPos3i(x, job.getOrigin().y(), z)) != null;
                    if (!needed) continue;
                    collect(cells, new BlockPos3i(x, y, z), id);
                }
            }
        // The approach extends past the house. Include only approved stair supports
        // and walking clearance, never all the columns in the road's bounding rectangle.
        for (var placement : job.getPlacements()) {
            var p = placement.pos();
            if (box.containsHorizontal(p.x(), p.z())
                    || placement.blockId().equals("minecraft:dirt_path")) continue;
            int above = placement.blockId().endsWith("_stairs") ? 3 : 0;
            for (int dy = 0; dy <= above; dy++) {
                var at = p.above(dy);
                String id = blockId(at.x(), at.y(), at.z());
                if (natural(at.x(), at.y(), at.z(), id)) collect(cells, at, id);
            }
        }
        if (cells.size() > 1024) return false;
        for (var p : cells.keySet()) if (hasBlockingEntity(p.x(), p.y(), p.z())) return false;
        return !execute || cells.isEmpty() || raw.clearVegetation(cells);
    }

    private void collect(Map<BlockPos3i, String> cells, BlockPos3i p, String id) {
        var root = roots.get(p);
        if (root == null) cells.put(p, id);
        else for (int i = heights.get(root) - 1; i >= 0; i--) cells.put(root.above(i), id);
    }

    boolean write(
            ConstructionJob job, WorldBlockPlacement block, Predicate<WorldBlockPlacement> writer) {
        var p = block.pos();
        if (!allowed(p)) return false;
        if (TerrainProbe.standingTorch(blockId(p.x(), p.y(), p.z())))
            return raw.replaceTorch(job, block, village, writer);
        if (raw.isPlayerPlaced(p.x(), p.y(), p.z())) return false;
        // A tree appearing after foundation work must not be partially removed.
        if (forest && natural(p.x(), p.y(), p.z(), blockId(p.x(), p.y(), p.z()))) return false;
        return writer.test(block);
    }
}
