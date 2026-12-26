package com.monetera.mnera.village;

import static com.monetera.mnera.village.VillageCensus.at;
import static com.monetera.mnera.village.VillageCensus.pos;

import com.mojang.serialization.JsonOps;
import com.monetera.mnera.village.VillageRelocation.Building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A census identifies useful houses, not ownership. Only matching, attributable blocks may be removed. */
final class VillageDemolition {
    private static final int FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private final ServerLevel level;
    private final RelocationService.World world;
    private final VillageRecord town;
    private final BlockPos post;
    private final Set<BlockPos> keep = new HashSet<>();
    private final Map<BlockPos, BlockState> removed = new LinkedHashMap<>();

    VillageDemolition(
            ServerLevel level, RelocationService.World world, VillageRecord town, BlockPos post) {
        this.level = level;
        this.world = world;
        this.town = town;
        this.post = post;
    }

    enum Action {
        PROTECTED,
        DISMANTLE,
        KEEP
    }

    record Site(BlockPos3i anchor, String type, Action action) {
        List<Object> row() {
            return List.of(anchor.x(), anchor.y(), anchor.z(), type, action.name());
        }
    }

    record Plan(List<Building> houses, Map<BlockPos, Block> blocks, List<Site> sites) {}

    Plan survey(List<VillageCensus.Lot> lots, Set<BlockPos3i> spared) {
        var sites = new ArrayList<Site>();
        var blocks = new HashMap<BlockPos, Block>();
        var houses = new ArrayList<Building>();
        var claimed = new HashSet<BlockPos>();
        for (var lot : lots) {
            keep.clear();
            var candidate = lot.plot() == null ? natural(lot) : commissioned(lot);
            var b = lot.building();
            String type = b.housing() ? "home" : b.type().isAidWorkplace() ? "shop" : "farm";
            Action action = Action.PROTECTED;
            if (!candidate.isEmpty() && Collections.disjoint(claimed, candidate.keySet())) {
                claimed.addAll(candidate.keySet());
                if (spared.contains(lot.anchor())) action = Action.KEEP;
                else {
                    action = Action.DISMANTLE;
                    blocks.putAll(candidate);
                    houses.add(b);
                }
            }
            sites.add(new Site(lot.anchor(), type, action));
        }
        return new Plan(List.copyOf(houses), Map.copyOf(blocks), List.copyOf(sites));
    }

    private boolean owned(BlockPos p) {
        return world.ground().isPlayerPlaced(p.getX(), p.getY(), p.getZ());
    }

    // Never treat an enclosing cuboid as a list of blocks to break. It is only a veto:
    // Any detected player alteration, occupant or unloaded edge protects the lot.
    private boolean protectedLot(Aabb3i box) {
        if (box.volume() > 65536 || box.contains(pos(post)) || box.contains(town.getHubPos()))
            return true;
        for (int cx = (box.minX() - 1) >> 4; cx <= (box.maxX() + 1) >> 4; cx++)
            for (int cz = (box.minZ() - 1) >> 4; cz <= (box.maxZ() + 1) >> 4; cz++)
                if (!level.hasChunk(cx, cz)) return true;
        var bounds =
                new AABB(
                        box.minX(),
                        box.minY(),
                        box.minZ(),
                        box.maxX() + 1,
                        box.maxY() + 2,
                        box.maxZ() + 1);
        if (!level.getEntitiesOfClass(
                        Entity.class,
                        bounds,
                        e ->
                                !e.isSpectator()
                                        && (e instanceof Player
                                                || !(e instanceof LivingEntity
                                                        || e instanceof ItemEntity)))
                .isEmpty()) return true;
        for (var p : BlockPos.betweenClosed(at(box.minCorner()), at(box.maxCorner()))) {
            if (owned(p)) return true;
            var s = level.getBlockState(p);
            if (protectedData(p, s)) {
                // Even an empty container may have a pending loot table. Do not open it.
                // Keep the entire load-bearing column, including a chest on an upper floor.
                if (!(level.getBlockEntity(p) instanceof Container) && !s.is(Blocks.LECTERN))
                    return true;
                for (int y = p.getY(); y >= box.minY(); y--)
                    keep.add(new BlockPos(p.getX(), y, p.getZ()));
            }
        }
        return false;
    }

    // Beds have a block entity even though they have no inventory. Never clear a container,
    // a written lectern, a sign, or an unknown mod's block entity.
    private boolean protectedData(BlockPos p, BlockState s) {
        if (s.getBlock() instanceof BedBlock) return false;
        if (s.is(Blocks.LECTERN) && !s.getValue(LecternBlock.HAS_BOOK)) return false;
        return s.hasBlockEntity() || level.getBlockEntity(p) != null;
    }

    private boolean safe(BlockPos p, BlockState s) {
        if (p.equals(post)
                || p.equals(at(town.getHubPos()))
                || owned(p)
                || protectedData(p, s)
                || !level.getWorldBorder().isWithinBounds(p)
                || (!s.getFluidState().isEmpty() && !s.is(Blocks.WATER))) return false;
        for (var dir : Direction.values()) {
            var q = p.relative(dir);
            if (!level.hasChunkAt(q) || owned(q) || q.equals(post)) return false;
            var neighbor = level.getBlockState(q);
            if (protectedData(q, neighbor)
                    && (dir == Direction.UP
                            || !(level.getBlockEntity(q) instanceof Container
                                    || neighbor.is(Blocks.LECTERN)))) return false;
        }
        return true;
    }

    private Map<BlockPos, Block> commissioned(VillageCensus.Lot lot) {
        var box = lot.plot().box();
        if (protectedLot(box)) return Map.of();
        var recorded = town.planning().constructed(box);
        if (recorded.isEmpty()) recorded = legacyBlueprint(lot);
        if (recorded.isEmpty()) return Map.of();
        var candidate = new HashMap<BlockPos, Block>();
        for (var entry : recorded.entrySet()) {
            var p = at(entry.getKey());
            if (!level.hasChunkAt(p)) return Map.of();
            var s = level.getBlockState(p);
            String id = entry.getValue();
            if (!id.startsWith("minecraft:") || !id.equals(world.id().apply(s))) return Map.of();
            // A completed farm's own irrigation water goes with its retaining walls.
            // Any other fluid or waterlogged replacement makes the footprint ambiguous.
            if (keep.contains(p)) continue;
            if (s.is(Blocks.WATER) && !s.getFluidState().isSource()) return Map.of();
            if (!safe(p, s)) return Map.of();
            candidate.put(p, s.getBlock());
        }
        return candidate.size() >= 16 ? candidate : Map.of();
    }

    // Old surveys stored the footprint and orientation but no placement list. Require an
    // exact match of the original blueprint. Never infer ownership from a door or a bed.
    private Map<BlockPos3i, String> legacyBlueprint(VillageCensus.Lot lot) {
        var bp = lot.building().blueprint(town, world.catalog());
        var plot = lot.plot();
        if (bp == null || !plot.key().equals(bp.policy().id())) return Map.of();
        bp = bp.rotated(plot.face());
        var b = plot.box();
        if (b.sizeX() != bp.width() || b.sizeZ() != bp.depth() || b.sizeY() < bp.height())
            return Map.of();
        var origin = new BlockPos3i(b.minX(), b.maxY() - bp.height() + 1, b.minZ());
        var cells = new HashMap<BlockPos3i, String>();
        for (var cell : bp.placements()) {
            var q = origin.offset(cell.dx(), cell.dy(), cell.dz());
            cells.put(q, new WorldBlockPlacement(q, cell.blockStateSpec()).blockId());
        }
        return cells;
    }

    private Map<BlockPos, Block> natural(VillageCensus.Lot lot) {
        var anchor = lot.anchor();
        var chunks = level.getChunkSource();
        var chunk = chunks.getChunkNow(anchor.x() >> 4, anchor.z() >> 4);
        if (chunk == null) return Map.of();
        for (var ref : chunk.getAllReferences().entrySet()) {
            if (!world.houses().village().test(ref.getKey())) continue;
            for (long origin : ref.getValue()) {
                var main = chunks.getChunkNow(ChunkPos.getX(origin), ChunkPos.getZ(origin));
                if (main == null) continue;
                var start = main.getStartForStructure(ref.getKey());
                if (start == null || !start.isValid()) continue;
                for (var piece : start.getPieces()) {
                    if (!(piece instanceof PoolElementStructurePiece pool)
                            || !piece.getBoundingBox().isInside(at(anchor))) continue;
                    var match = verifyPiece(lot, pool);
                    if (!match.isEmpty()) return match;
                }
            }
        }
        return Map.of();
    }

    // The game's own structure metadata and rotated template supply a second independent
    // check for existing vanilla villages. No template or inventory is copied into the save.
    private Map<BlockPos, Block> verifyPiece(
            VillageCensus.Lot lot, PoolElementStructurePiece pool) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var source =
                StructurePoolElement.CODEC
                        .encodeStart(ops, pool.getElement())
                        .result()
                        .orElse(null);
        if (source == null || !source.isJsonObject()) return Map.of();
        var key = source.getAsJsonObject().get("location");
        if (key == null || !key.isJsonPrimitive()) return Map.of();
        var name = key.getAsString();
        if (!name.matches(
                "minecraft:village/(plains|savanna|snowy|desert|taiga)/houses/[a-z0-9_]+"))
            return Map.of();
        var template = world.houses().template().apply(name).orElse(null);
        if (template == null) return Map.of();
        var settings = new StructurePlaceSettings().setRotation(pool.getRotation());
        var origin = pool.getPosition();
        var b = template.getBoundingBox(settings, origin);
        var box = new Aabb3i(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
        if (!box.contains(lot.anchor()) || protectedLot(box)) return Map.of();
        var types = new HashSet<Block>();
        for (var p : BlockPos.betweenClosed(at(box.minCorner()), at(box.maxCorner()))) {
            var state = level.getBlockState(p);
            if (!state.isAir()
                    && state.getFluidState().isEmpty()
                    && world.id().apply(state).startsWith("minecraft:"))
                types.add(state.getBlock());
        }
        var candidate = new HashMap<BlockPos, Block>();
        int matches = 0, checked = 0;
        for (var type : types) {
            for (var cell : template.filterBlocks(origin, settings, type)) {
                var p = world.houses().position().apply(cell);
                if (!b.isInside(p) || p.getY() < lot.anchor().y() - 1) continue;
                var s = level.getBlockState(p);
                checked++;
                if (!s.is(type)) continue;
                matches++;
                // Leave terrain and the subfloor under a generated house intact.
                if (p.getY() < lot.anchor().y() && TerrainProbe.isGround(world.id().apply(s)))
                    continue;
                if (keep.contains(p)) continue;
                if (!safe(p, s)) return Map.of();
                candidate.put(p, type);
            }
        }
        if (!candidate.containsKey(at(lot.anchor()))
                || candidate.size() < 16
                || matches * 4 < checked * 3
                || lot.contents().stream()
                        .noneMatch(q -> candidate.containsKey(at(q)) || keep.contains(at(q))))
            return Map.of();
        return candidate;
    }

    // Top down, without drops, neighbor cascades or inventory extraction. Every changed
    // block is journaled until the warehouse, backpack and ledger have committed.
    boolean remove(Plan plan) {
        var ordered = new ArrayList<>(plan.blocks().keySet());
        ordered.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).reversed());
        for (var p : ordered) {
            if (!level.hasChunkAt(p)) return false;
            var state = level.getBlockState(p);
            if (!state.is(plan.blocks().get(p)) || !safe(p, state)) return false;
            removed.put(p, state);
            if (!level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS)) return false;
        }
        return true;
    }

    boolean stillClear() {
        return removed.keySet().stream().allMatch(p -> level.getBlockState(p).isAir());
    }

    void rollback() {
        var steps = new ArrayList<>(removed.entrySet());
        Collections.reverse(steps);
        for (var step : steps) level.setBlock(step.getKey(), step.getValue(), FLAGS);
    }
}
