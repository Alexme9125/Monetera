package com.monetera.mnera.village;

import com.monetera.mnera.village.VillageRelocation.Building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/** A live census, independent of the sparse exclusion boxes around legacy village doors. */
final class VillageCensus {
    private final ServerLevel level;
    private final VillageRecord town;
    private final TerrainProbe terrain;
    private final Function<BlockState, String> blockId;
    private final Collection<VillageRecord> villages;
    private final Map<String, String> stations = new TreeMap<>();
    private final Map<BlockPos3i, Direction> doors = new LinkedHashMap<>();
    private final Map<BlockPos3i, String> furniture = new LinkedHashMap<>();

    record Lot(
            Building building,
            VillagePlanning.Plot plot,
            BlockPos3i anchor,
            List<BlockPos3i> contents) {}

    private final List<Lot> buildings = new ArrayList<>();
    private final Set<BlockPos3i> seen = new HashSet<>();
    private final int radius;
    private final BlockPos3i origin;

    VillageCensus(
            ServerLevel level,
            VillageRecord source,
            TerrainProbe terrain,
            Collection<VillageRecord> villages,
            WorkplaceCatalog catalog,
            Function<BlockState, String> blockId) {
        this.blockId = blockId;
        this.level = level;
        this.town = source;
        this.terrain = terrain;
        this.villages = villages;
        origin = source.getHubPos();
        radius = source.effectiveVillagerScanRadius();
        for (var spec : catalog.allConfiguredWorkplaces())
            stations.putIfAbsent(spec.workstationBlockId(), spec.professionId());
    }

    static BlockPos at(BlockPos3i p) {
        return new BlockPos(p.x(), p.y(), p.z());
    }

    static BlockPos3i pos(BlockPos p) {
        return new BlockPos3i(p.getX(), p.getY(), p.getZ());
    }

    private boolean belongs(BlockPos3i pos) {
        if (!VillageIndustry.belongsTo(town, villages, pos)) return false;
        for (var v : villages) {
            if (v == town || v.inTransit() || !town.getDimensionId().equals(v.getDimensionId()))
                continue;
            // A neighbouring vanilla village need not have a signed contract yet.
            if (v.getHubPos().distanceSq(pos) < origin.distanceSq(pos)) return false;
        }
        return true;
    }

    List<Entity> people() {
        return level
                .getEntitiesOfClass(
                        Entity.class,
                        new AABB(at(origin)).inflate(radius),
                        e ->
                                e.getType() == ResidentCodec.villager()
                                        && e.isAlive()
                                        && belongs(pos(e.blockPosition())))
                .stream()
                .sorted(Comparator.comparing(Entity::getUUID))
                .toList();
    }

    /** Only sections whose palette actually contains doors, beds or workstations are enumerated. */
    List<Lot> survey() {
        for (int cx = (origin.x() - radius) >> 4; cx <= (origin.x() + radius) >> 4; cx++)
            for (int cz = (origin.z() - radius) >> 4; cz <= (origin.z() + radius) >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null
                        || !level.areEntitiesLoaded(Integer.toUnsignedLong(cx) | ((long) cz << 32)))
                    return null;
                var sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    int base = level.getSectionYFromSectionIndex(i) * 16;
                    var section = sections[i];
                    if (base > origin.y() + radius
                            || base + 15 < origin.y() - radius
                            || section.hasOnlyAir()
                            || !section.maybeHas(
                                    s ->
                                            s.getBlock() instanceof BedBlock
                                                    || s.getBlock() instanceof DoorBlock
                                                    || stations.containsKey(blockId.apply(s))))
                        continue;
                    for (int y = 0; y < 16; y++)
                        for (int x = 0; x < 16; x++)
                            for (int z = 0; z < 16; z++) {
                                BlockState s = section.getBlockState(x, y, z);
                                if (s.isAir()) continue;
                                var p = new BlockPos3i(cx * 16 + x, base + y, cz * 16 + z);
                                if (s.getBlock() instanceof DoorBlock) {
                                    if (s.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                                            && belongs(p)
                                            && loaded(p.above())
                                            && level.getBlockState(at(p.above())).is(s.getBlock()))
                                        doors.put(p, s.getValue(DoorBlock.FACING));
                                } else if (s.getBlock() instanceof BedBlock) {
                                    if (s.getValue(BedBlock.PART) == BedPart.FOOT && belongs(p)) {
                                        var head = at(p).relative(s.getValue(BedBlock.FACING));
                                        if (level.hasChunkAt(head)
                                                && level.getBlockState(head).is(s.getBlock())
                                                && roof(p)) furniture.put(p, "");
                                    }
                                } else {
                                    String profession = stations.get(blockId.apply(s));
                                    if (profession != null && belongs(p) && roof(p))
                                        furniture.put(p, profession);
                                }
                            }
                }
            }
        // Known building envelopes group all storeys, including balcony doors. A stale box
        // without a usable entrance and furniture cannot be claimed as a house.
        for (var plot : town.planning().built()) {
            var box = plot.box();
            if (!belongs(box.center())) continue;
            if (plot.key().equals("mnera:crop_farm") || plot.key().equals("mnera:animal_ranch")) {
                boolean farm = plot.key().equals("mnera:crop_farm");
                if (intactField(box, farm))
                    buildings.add(
                            new Lot(
                                    new Building(
                                            farm ? ProjectType.CROP_FARM : ProjectType.ANIMAL_RANCH,
                                            "",
                                            box.center().x(),
                                            box.center().z(),
                                            false),
                                    plot,
                                    box.center(),
                                    List.of()));
                continue;
            }
            if (doors.keySet().stream().noneMatch(box::contains)) continue;
            var contents = furniture.keySet().stream().filter(box::contains).toList();
            if (!contents.isEmpty()) {
                register(contents, box.center(), plot);
                doors.keySet().removeIf(box::contains);
            }
        }
        for (var entry : doors.entrySet()) {
            var door = entry.getKey();
            for (Direction dir : List.of(entry.getValue(), entry.getValue().getOpposite())) {
                var start = pos(at(door).relative(dir));
                if (!inside(start) || seen.contains(start)) continue;
                var room = room(start);
                if (room.size() < 3) continue;
                var contents = room.stream().filter(furniture::containsKey).toList();
                if (!contents.isEmpty()) register(contents, door, null);
            }
        }
        return List.copyOf(buildings);
    }

    private boolean intactField(Aabb3i box, boolean farm) {
        int count = 0;
        for (int x = box.minX(); x <= box.maxX(); x++)
            for (int z = box.minZ(); z <= box.maxZ(); z++)
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    String id = terrain.blockId(x, y, z);
                    if (farm ? id.equals("minecraft:farmland") : id.endsWith("_fence")) count++;
                }
        return count >= (farm ? 12 : 14);
    }

    private boolean loaded(BlockPos3i p) {
        return terrain.isLoaded(p.x(), p.y(), p.z());
    }

    private boolean roof(BlockPos3i p) {
        for (int dy = 2; dy <= 7; dy++) {
            var q = p.above(dy);
            if (!loaded(q)) break;
            var cell = at(q);
            BlockState s = level.getBlockState(cell);
            if (!s.isAir()
                    && !s.getCollisionShape(level, cell).isEmpty()
                    && !s.is(net.minecraft.tags.BlockTags.LEAVES)) return true;
        }
        return false;
    }

    private boolean inside(BlockPos3i p) {
        if (furniture.containsKey(p)) return true;
        if (!loaded(p) || !loaded(p.below()) || !loaded(p.above())) return false;
        var q = at(p);
        var state = level.getBlockState(q);
        if (state.getBlock() instanceof DoorBlock
                || level.getBlockState(q.below()).getCollisionShape(level, q.below()).isEmpty())
            return false;
        return (state.getBlock() instanceof BedBlock || state.getCollisionShape(level, q).isEmpty())
                && level.getBlockState(q.above()).getCollisionShape(level, q.above()).isEmpty()
                && roof(p);
    }

    private Set<BlockPos3i> room(BlockPos3i start) {
        var queue = new ArrayDeque<BlockPos3i>();
        var room = new LinkedHashSet<BlockPos3i>();
        queue.add(start);
        while (!queue.isEmpty() && room.size() < 256) {
            var p = queue.remove();
            if (!seen.add(p) || !inside(p)) continue;
            room.add(p);
            for (var side : Facing2D.values()) queue.add(p.offset(side, 1));
        }
        return room;
    }

    private void register(List<BlockPos3i> points, BlockPos3i center, VillagePlanning.Plot plot) {
        int beds = 0;
        var work = new TreeMap<String, Integer>();
        for (var p : points) {
            String station = furniture.remove(p);
            if (station.isEmpty()) beds++;
            else work.merge(station, 1, Integer::sum);
        }
        String profession = "";
        boolean slim = false;
        ProjectType type;
        var box = plot == null ? null : plot.box();
        int width = box == null ? 0 : plot.face().swapsHorizontalAxes() ? box.sizeZ() : box.sizeX();
        int depth = box == null ? 0 : plot.face().swapsHorizontalAxes() ? box.sizeX() : box.sizeZ();
        // Distinguish the commissioned 9 by 11 townhouse from the ordinary 11 by 9 shopfront.
        if (depth >= 11 && width >= 9) {
            boolean office =
                    work.containsKey("minecraft:cartographer")
                            || work.containsKey("minecraft:librarian");
            var civic =
                    beds > 0
                            ? (width == depth ? CivicProject.VILLA : CivicProject.TOWNHOUSE)
                            : (office ? CivicProject.OFFICE : CivicProject.FACTORY);
            boolean large = civic == CivicProject.OFFICE ? width == 13 : depth == 13;
            profession = civic.offer().professionId();
            type = large ? ProjectType.AID_WORKPLACE_LARGE : ProjectType.AID_WORKPLACE_SMALL;
        } else if (beds > 0) {
            type =
                    beds == 1
                            ? ProjectType.SMALL_COTTAGE
                            : beds == 2
                                    ? ProjectType.MEDIUM_RESIDENCE
                                    : ProjectType.MULTI_STORY_TOWNHOUSE;
            slim = width == 7 && beds > 1;
        } else {
            profession =
                    work.entrySet().stream()
                            .max(Map.Entry.comparingByValue())
                            .orElseThrow()
                            .getKey();
            type =
                    points.size() >= 3
                            ? ProjectType.AID_WORKPLACE_LARGE
                            : ProjectType.AID_WORKPLACE_SMALL;
        }
        buildings.add(
                new Lot(
                        new Building(type, profession, center.x(), center.z(), slim),
                        plot,
                        center,
                        points));
    }
}
