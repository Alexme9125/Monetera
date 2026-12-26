package com.monetera.mnera.village;

/**
 * Pure-Java world terrain query callback implemented by platform adapters (NeoForge/Forge)
 * using {@code ServerLevel}, enabling deterministic collision-safe expansion planning in common code.
 */
public interface TerrainProbe {

    /** True when this position is in bounds and its chunk can be queried without loading it. */
    default boolean isLoaded(int x, int y, int z) {
        return true;
    }

    /** Registry name of a loaded block. An empty name denotes an unknown block. */
    default String blockId(int x, int y, int z) {
        return "";
    }

    /** True for an explicitly tracked player placement, even on an otherwise natural surface. */
    default boolean isPlayerPlaced(int x, int y, int z) {
        return false;
    }

    /** A live entity would intersect this particular solid block if it were placed now. */
    default boolean hasBlockingEntity(int x, int y, int z) {
        return false;
    }

    /** One preflight scan before committing a building. Real worlds use a single spatial query. */
    default boolean hasBlockingEntity(Aabb3i area) {
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int y = area.minY(); y <= area.maxY(); y++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    if (hasBlockingEntity(x, y, z)) return true;
                }
            }
        }
        return false;
    }

    /**
     * Positive evidence of a generated village street at this ground height. Adapters exclude
     * overlapping building footprints. Missing structure data must never authorize desert work.
     */
    default boolean isVillageStreet(int x, int y, int z) {
        return false;
    }

    /** Only real ground-level lanes and completed asphalt can anchor roadside work. */
    default boolean isRoadSurface(int x, int y, int z) {
        if (!isLoaded(x, y, z) || isPlayerPlaced(x, y, z)) return false;
        if (isPathSurface(x, y, z)) return true;
        String id = blockId(x, y, z);
        if ("minecraft:black_concrete".equals(id)) return true;
        // In deserts the same sandstone appears in houses. A roof, floor, town center, or
        // an entire sand dune must never qualify from the surface material alone.
        if (!"minecraft:smooth_sandstone".equals(id) || !isVillageStreet(x, y, z)
                || !isLoaded(x, y - 1, z) || isPlayerPlaced(x, y - 1, z)
                || !isSolidFoundation(x, y - 1, z) || isProtectedOrOccupied(x, y - 1, z)) return false;
        String below = blockId(x, y - 1, z);
        return ("minecraft:sand".equals(below) || "minecraft:dirt".equals(below))
                && isLoaded(x, y + 1, z) && isSkyClear(x, y + 1, z);
    }

    /** Artificial light only, independent of weather or daylight. */
    default int blockLight(int x, int y, int z) {
        return 0;
    }

    /** Existing village path used as a read-only reference when repairing gaps. */
    default boolean isPathSurface(int x, int y, int z) {
        return isLoaded(x, y, z) && !isPlayerPlaced(x, y, z)
                && "minecraft:dirt_path".equals(blockId(x, y, z));
    }

    /** Bare soils permitted for road repair and widening. Buildings never replace these blocks. */
    default boolean canReplaceGround(int x, int y, int z) {
        if (!isLoaded(x, y, z) || isPlayerPlaced(x, y, z) || isProtectedOrOccupied(x, y, z)
                || !isSolidFoundation(x, y, z)) return false;
        return switch (blockId(x, y, z)) {
            case "minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt",
                    "minecraft:podzol", "minecraft:gravel" -> true;
            default -> false;
        };
    }

    /** Only freestanding, non-redstone torches are movable. Never generalize this to a tag. */
    static boolean standingTorch(String id) {
        return "minecraft:torch".equals(id) || "minecraft:soul_torch".equals(id);
    }

    /** The loader verifies that a canopy is unmodified, non-persistent and dry. */
    default boolean wildLeaf(int x, int y, int z) { return false; }

    /** Atomically rechecks a bounded set of natural logs and foliage before clearing it. */
    default boolean clearVegetation(java.util.Map<BlockPos3i, String> cells) { return cells.isEmpty(); }

    /** Only a live adapter with a relocation or storage fallback can consume a light. */
    default boolean replaceTorch(ConstructionJob job, WorldBlockPlacement block, VillageRecord village,
            java.util.function.Predicate<WorldBlockPlacement> writer) { return false; }

    /** Free walking height above a landing, including a clear upper half of the entry. */
    default boolean hasHeadroom(int x, int floorY, int z) {
        for (int y = floorY + 1; y <= floorY + 2; y++) {
            if (!isLoaded(x, y, z)) return false;
            String id = blockId(x, y, z);
            if (standingTorch(id)) continue;
            if (isProtectedOrOccupied(x, y, z) || !isNaturalReplaceable(x, y, z)) return false;
            if ("minecraft:sweet_berry_bush".equals(id)) return false;
        }
        return true;
    }

    /** A dry, upright step climbing toward an existing doorway. */
    default boolean isApproachStair(int x, int y, int z, Facing2D towardDoor) {
        return false;
    }

    /** Read-only walking routes may use existing paths. No modification permission is implied. */
    default boolean isWalkableSurface(int x, int y, int z) {
        return isLoaded(x, y, z) && (isSolidFoundation(x, y, z) || isRoadSurface(x, y, z)
                || "minecraft:stone_bricks".equals(blockId(x, y, z)));
    }

    /** A plain source, never a waterlogged block, a flowing stream or an aquatic plant. */
    default boolean isNaturalWaterSource(int x, int y, int z) {
        return isLoaded(x, y, z) && isWaterSurface(x, z) && y <= getSurfaceY(x, z)
                && !isPlayerPlaced(x, y, z) && !isProtectedUnderwater(x, y, z)
                && !isSolidFoundation(x, y, z);
    }

    /** Shared whitelist of incidental surface vegetation. Logs, crops and saplings are preserved. */
    static boolean isGroundCover(String id) {
        return switch (id) {
            case "minecraft:vine", "minecraft:grass", "minecraft:short_grass", "minecraft:tall_grass",
                    "minecraft:fern", "minecraft:large_fern", "minecraft:dead_bush",
                    "minecraft:short_dry_grass", "minecraft:tall_dry_grass", "minecraft:snow",
                    "minecraft:moss_carpet", "minecraft:leaf_litter", "minecraft:pink_petals",
                    "minecraft:wildflowers", "minecraft:sweet_berry_bush", "minecraft:dandelion",
                    "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet",
                    "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip",
                    "minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower",
                    "minecraft:lily_of_the_valley", "minecraft:brown_mushroom", "minecraft:red_mushroom" -> true;
            default -> false;
        };
    }

    /** Dry, naturally occurring ground. Never use trees, powder snow or buildings as foundations. */
    static boolean isGround(String id) {
        return switch (id) {
            case "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
                    "minecraft:rooted_dirt", "minecraft:podzol", "minecraft:mycelium", "minecraft:clay",
                    "minecraft:moss_block", "minecraft:mud", "minecraft:sand", "minecraft:red_sand",
                    "minecraft:gravel", "minecraft:snow_block", "minecraft:stone", "minecraft:sandstone",
                    "minecraft:red_sandstone", "minecraft:granite", "minecraft:diorite", "minecraft:andesite",
                    "minecraft:deepslate", "minecraft:tuff", "minecraft:calcite", "minecraft:terracotta" -> true;
            default -> false;
        };
    }

    /**
     * Returns the Y coordinate of the highest load-bearing surface block at {@code (x, z)}
     * (or the water surface Y when {@link #isWaterSurface(int, int)} is {@code true}).
     *
     * @param x world X coordinate
     * @param z world Z coordinate
     * @return surface block Y coordinate
     */
    int getSurfaceY(int x, int z);

    /**
     * Checks whether the block at {@code (x, y, z)} is whitelisted natural surface clutter
     * (air, grass, ferns, flowers, snow layers or other small plants)
     * that expansion construction is permitted to clear.
     *
     * @param x world X coordinate
     * @param y world Y coordinate
     * @param z world Z coordinate
     * @return {@code true} if safely replaceable
     */
    boolean isNaturalReplaceable(int x, int y, int z);

    /**
     * Checks whether the block at {@code (x, y, z)} is solid natural ground suitable to bear
     * a structure foundation or support pillar (not air, fluid, leaves, or fragile clutter).
     *
     * @param x world X coordinate
     * @param y world Y coordinate
     * @param z world Z coordinate
     * @return {@code true} if solid load-bearing terrain
     */
    boolean isSolidFoundation(int x, int y, int z);

    /**
     * Checks whether the block at {@code (x, y, z)} must NEVER be overwritten or built over:
     * any BlockEntity (chests, furnaces, machines, pipes, IC2/LC2 blocks), any player-placed
     * block, any existing village building/road block, or fluids.
     *
     * @param x world X coordinate
     * @param y world Y coordinate
     * @param z world Z coordinate
     * @return {@code true} if protected or occupied
     */
    boolean isProtectedOrOccupied(int x, int y, int z);

    /**
     * Checks whether the top surface at {@code (x, z)} is water (river, lake, or ocean).
     *
     * @param x world X coordinate
     * @param z world Z coordinate
     * @return {@code true} if surface at {@code (x, z)} is water
     */
    boolean isWaterSurface(int x, int z);

    /**
     * Checks whether an underwater coordinate {@code (x, y, z)} contains a protected/occupied
     * block (player-placed block, BlockEntity, non-vanilla mod block, or non-water solid structure)
     * that waterfront pier pilings must NEVER overwrite. Unlike {@link #isProtectedOrOccupied},
     * plain natural water and aquatic plants return {@code false}.
     *
     * @param x world X coordinate
     * @param y world Y coordinate
     * @param z world Z coordinate
     * @return {@code true} if the underwater coordinate is protected
     */
    default boolean isProtectedUnderwater(int x, int y, int z) {
        return false;
    }

    /**
     * Checks whether the sky above {@code (x, fromY, z)} is clear and unobstructed for
     * open-sky LC2 logistics pads (helipads and piers). Platform adapters may override this
     * with {@code ServerLevel.canSeeSky} for O(1) heightmap checks.
     *
     * @param x world X coordinate
     * @param fromY starting Y coordinate above deck level
     * @param z world Z coordinate
     * @return {@code true} if sky corridor is unobstructed
     */
    default boolean isSkyClear(int x, int fromY, int z) {
        for (int dy = 0; dy < 16; dy++) {
            int y = fromY + dy;
            if (isProtectedOrOccupied(x, y, z) || !isNaturalReplaceable(x, y, z)) {
                return false;
            }
        }
        return true;
    }
}
