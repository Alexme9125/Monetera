package com.monetera.mnera.world;

import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.SiteWork;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorldBlockPlacement;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.Heightmap;

/** Non-loading live terrain queries for expansion, aid and the final placement guard. */
public final class LevelTerrainProbe implements TerrainProbe {

    private final ServerLevel level;
    private final MoneteraSavedData savedData;
    private final String dimensionId;
    private final int minY;
    private final int maxY;

    public LevelTerrainProbe(ServerLevel level, MoneteraSavedData savedData) {
        this.level = level;
        this.savedData = savedData;
        this.dimensionId = MneraNative.dimensionId(level);
        this.minY = MneraNative.minBuildY(level);
        this.maxY = MneraNative.maxBuildY(level);
    }

    @Override
    public boolean isLoaded(int x, int y, int z) {
        return y >= minY && y < maxY && level.hasChunk(x >> 4, z >> 4);
    }

    @Override
    public boolean hasBlockingEntity(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return true;
        return occupied(new AABB(x, y, z, x + 1, y + 1, z + 1));
    }

    @Override
    public boolean hasBlockingEntity(Aabb3i area) {
        for (int cx = area.minX() >> 4; cx <= area.maxX() >> 4; cx++) {
            for (int cz = area.minZ() >> 4; cz <= area.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) return true;
            }
        }
        return occupied(new AABB(area.minX(), area.minY(), area.minZ(),
                area.maxX() + 1, area.maxY() + 1, area.maxZ() + 1));
    }

    private boolean occupied(AABB cell) {
        return !level.getEntitiesOfClass(Entity.class, cell, e -> {
            if (!e.isAlive() || e.isSpectator()) return false;
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
            return !"minecraft:item".equals(id) && !"minecraft:experience_orb".equals(id);
        }).isEmpty();
    }

    @Override
    public boolean isVillageStreet(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        var chunks = level.getChunkSource();
        var local = chunks.getChunkNow(x >> 4, z >> 4);
        if (local == null) return false;
        // Reference records point to the real start chunk. Never force a load during a survey.
        boolean street = false;
        for (var ref : local.getAllReferences().entrySet()) {
            if (!MneraNative.isDesertVillage(level, ref.getKey())) continue;
            for (long origin : ref.getValue()) {
                var chunk = chunks.getChunkNow(ChunkPos.getX(origin), ChunkPos.getZ(origin));
                if (chunk == null) return false;
                var start = chunk.getStartForStructure(ref.getKey());
                if (start == null || !start.isValid()) return false;
                for (var piece : start.getPieces()) {
                    var b = piece.getBoundingBox();
                    if (x < b.minX() || x > b.maxX() || z < b.minZ() || z > b.maxZ()) continue;
                    // Rigid house, plaza and decoration bounds veto any overlapping road piece.
                    if (!(piece instanceof PoolElementStructurePiece pool) || b.getYSpan() != 2
                            || pool.getElement().getProjection() != StructureTemplatePool.Projection.TERRAIN_MATCHING) {
                        return false;
                    }
                    if (Math.abs(y - b.minY()) <= 3) street = true;
                }
            }
        }
        return street;
    }

    @Override
    public boolean isPlayerPlaced(int x, int y, int z) {
        return savedData.isPlayerPlaced(dimensionId, x, y, z);
    }

    @Override
    public String blockId(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return "";
        return id(level.getBlockState(new BlockPos(x, y, z)));
    }

    private static String id(BlockState state) {
        return MneraNative.blockId(state);
    }

    @Override
    public int blockLight(int x, int y, int z) {
        return isLoaded(x, y, z) ? level.getBrightness(LightLayer.BLOCK, new BlockPos(x, y, z)) : 0;
    }

    @Override
    public int getSurfaceY(int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) return minY;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, Math.min(top, maxY - 1), z);
        while (cursor.getY() > minY) {
            BlockState state = level.getBlockState(cursor);
            if (!state.isAir() && (!TerrainProbe.isGroundCover(id(state))
                    || isPlayerPlaced(x, cursor.getY(), z) || !state.getFluidState().isEmpty())) break;
            cursor.move(0, -1, 0);
        }
        return cursor.getY();
    }

    private boolean protectedAt(BlockPos pos, BlockState state) {
        return isPlayerPlaced(pos.getX(), pos.getY(), pos.getZ())
                || state.hasBlockEntity() || level.getBlockEntity(pos) != null;
    }

    @Override
    public boolean wildLeaf(int x, int y, int z) {
        return SiteWork.leaf(level, this, x,y,z);
    }

    @Override
    public boolean clearVegetation(java.util.Map<BlockPos3i,String> cells) {
        return SiteWork.clear(level, this, cells);
    }

    @Override
    public boolean replaceTorch(ConstructionJob job, WorldBlockPlacement block, VillageRecord village,
            java.util.function.Predicate<WorldBlockPlacement> writer) {
        return SiteWork.relocate(level, this, job, block, village, writer, (pos, put) -> {
            if (put) savedData.recordPlayerPlaced(dimensionId, pos); else savedData.removePlayerPlaced(dimensionId, pos);
        });
    }

    @Override
    public boolean isNaturalReplaceable(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        return !protectedAt(pos, state) && state.getFluidState().isEmpty()
                && (state.isAir() || TerrainProbe.isGroundCover(id(state)));
    }

    @Override
    public boolean isSolidFoundation(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !protectedAt(pos, state) && state.getFluidState().isEmpty()
                && TerrainProbe.isGround(id(state)) && state.isFaceSturdy(level, pos, Direction.UP);
    }

    @Override
    public boolean isApproachStair(int x, int y, int z, Facing2D towardDoor) {
        if (!isLoaded(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof StairBlock && id(state).startsWith("minecraft:")
                && !protectedAt(pos, state) && state.getFluidState().isEmpty()
                && state.getValue(StairBlock.HALF) == Half.BOTTOM
                && state.getValue(StairBlock.FACING).name().equals(towardDoor.name());
    }

    @Override
    public boolean isWalkableSurface(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        // Walking over a path or an existing bridge is safe even when editing it is forbidden.
        return state.getFluidState().isEmpty() && !state.is(Blocks.MAGMA_BLOCK) && !state.is(Blocks.CACTUS)
                && (state.is(Blocks.DIRT_PATH) || state.isFaceSturdy(level, pos, Direction.UP));
    }

    @Override
    public boolean isProtectedOrOccupied(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return true;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (protectedAt(pos, state) || !state.getFluidState().isEmpty()) return true;
        if (state.isAir()) return false;
        String id = id(state);
        return !TerrainProbe.isGround(id) && !TerrainProbe.isGroundCover(id);
    }

    @Override
    public boolean isNaturalWaterSource(int x, int y, int z) {
        if (!isLoaded(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        return state.is(Blocks.WATER) && state.getFluidState().isSource() && !protectedAt(pos, state);
    }

    @Override
    public boolean isProtectedUnderwater(int x, int y, int z) {
        return !isNaturalWaterSource(x, y, z) && isProtectedOrOccupied(x, y, z);
    }

    @Override
    public boolean isWaterSurface(int x, int z) {
        return isNaturalWaterSource(x, getSurfaceY(x, z), z);
    }

    @Override
    public boolean isSkyClear(int x, int fromY, int z) {
        return isLoaded(x, fromY, z) && level.canSeeSky(new BlockPos(x, fromY, z));
    }
}
