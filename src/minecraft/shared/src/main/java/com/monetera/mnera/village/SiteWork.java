package com.monetera.mnera.village;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Exact, server-only edits shared by both loaders. */
public final class SiteWork {
    private SiteWork() {}

    /** Persistent or waterlogged leaves are never cleared by the forestry option. */
    public static boolean leaf(ServerLevel level, TerrainProbe probe, int x, int y, int z) {
        if (!probe.isLoaded(x, y, z) || probe.isPlayerPlaced(x, y, z)) return false;
        BlockPos pos = new BlockPos(x, y, z);
        var state = level.getBlockState(pos);
        return state.getBlock() instanceof LeavesBlock
                && !state.getValue(LeavesBlock.PERSISTENT)
                && state.getFluidState().isEmpty()
                && !state.hasBlockEntity()
                && level.getBlockEntity(pos) == null;
    }

    /** Tree recognition is done in common code. Reject any changed or protected cell. */
    public static boolean clear(
            ServerLevel level, TerrainProbe probe, Map<BlockPos3i, String> cells) {
        for (var entry : cells.entrySet()) {
            var p = entry.getKey();
            if (!probe.isLoaded(p.x(), p.y(), p.z())
                    || probe.isPlayerPlaced(p.x(), p.y(), p.z())
                    || !entry.getValue().equals(probe.blockId(p.x(), p.y(), p.z()))) return false;
            BlockPos pos = new BlockPos(p.x(), p.y(), p.z());
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()
                    || state.hasBlockEntity()
                    || level.getBlockEntity(pos) != null) return false;
        }
        for (var p : cells.keySet()) {
            BlockPos pos = new BlockPos(p.x(), p.y(), p.z());
            if (!level.setBlock(
                    pos,
                    Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
        }
        return true;
    }

    /** Pick a dim supported spot outside the site. No torch is created before the original is replaced. */
    public static boolean relocate(
            ServerLevel level,
            TerrainProbe raw,
            ConstructionJob job,
            WorldBlockPlacement target,
            VillageRecord v,
            Predicate<WorldBlockPlacement> writer,
            BiConsumer<BlockPos, Boolean> track) {
        var old = target.pos();
        var pos = new BlockPos(old.x(), old.y(), old.z());
        var light = level.getBlockState(pos);
        String id = raw.blockId(old.x(), old.y(), old.z());
        if (!TerrainProbe.standingTorch(id)
                || !light.getFluidState().isEmpty()
                || level.getBlockEntity(pos) != null) return false;
        var box = job.getBoundingBox();
        BlockPos best = null;
        int score = Integer.MAX_VALUE;
        for (int r = 1; r <= 3; r++) {
            for (int x = box.minX() - r; x <= box.maxX() + r; x++)
                for (int z = box.minZ() - r; z <= box.maxZ() + r; z++) {
                    if (x > box.minX() - r
                            && x < box.maxX() + r
                            && z > box.minZ() - r
                            && z < box.maxZ() + r) continue;
                    if (!raw.isLoaded(x, old.y(), z) || v.planning().excluded(x, z)) continue;
                    int y = raw.getSurfaceY(x, z) + 1;
                    if (Math.abs(y - old.y()) > 5
                            || !raw.isLoaded(x, y, z)
                            || !raw.isSolidFoundation(x, y - 1, z)
                            || raw.isPlayerPlaced(x, y, z)
                            || raw.hasBlockingEntity(x, y, z)) continue;
                    var next = new BlockPos(x, y, z);
                    if (!level.getBlockState(next).isAir() || !light.canSurvive(level, next))
                        continue;
                    var p = new BlockPos3i(x, y, z);
                    if (v.planning().blocked(Aabb3i.singleBlock(p), null)
                            || v.getConstructionQueue().stream()
                                    .anyMatch(
                                            q ->
                                                    q.targetAt(p) != null
                                                            || q.getBoundingBox()
                                                                    .containsHorizontal(
                                                                            p.x(), p.z())))
                        continue;
                    int cost = raw.blockLight(x, y, z) * 3 + p.manhattanDistance(old);
                    if (cost < score) {
                        best = next;
                        score = cost;
                    }
                }
        }
        boolean storage = v.getStorage().depositToOutbound(id, 1, "", 64, true) == 0;
        if (best == null && !storage) return false;
        if (!writer.test(target)) return false;
        track.accept(pos, false);
        if (best != null
                && level.getBlockState(best).isAir()
                && light.canSurvive(level, best)
                && level.setBlock(best, light, Block.UPDATE_ALL)) {
            track.accept(best, true);
        } else if (v.getStorage().depositToOutbound(id, 1, "") != 0) {
            Block.popResource(level, pos, new net.minecraft.world.item.ItemStack(light.getBlock()));
        }
        return true;
    }
}
