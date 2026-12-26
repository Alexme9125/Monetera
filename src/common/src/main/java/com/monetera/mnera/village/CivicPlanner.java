package com.monetera.mnera.village;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plans small repairs in the loaded village without emitting profession or population markers. */
public final class CivicPlanner {
    private static final Facing2D[] CARDINALS = Facing2D.values();
    private static final Facing2D[] ROAD_AXES = {Facing2D.EAST, Facing2D.SOUTH};
    private static final int SEARCH_LIMIT = 32;
    private static final int LAMP_SPACING = 7;
    private final VillageRecord village;
    private final TerrainProbe terrain;
    private final BlockPos3i hub;
    private final CivicProject type;
    private final String jobId;
    private final boolean large;
    private final int radius;
    private final List<Aabb3i> blocked;
    private final List<Aabb3i> houseBuffers = new ArrayList<>();
    private final Set<BlockPos3i> queued = new HashSet<>();

    private CivicPlanner(VillageRecord village, TerrainProbe terrain, CivicProject type, WorkplaceSize size,
                         String jobId, Aabb3i reserved) {
        this.village = village;
        this.terrain = terrain;
        this.hub = village.getHubPos();
        this.type = type;
        this.jobId = type.jobId(jobId);
        this.large = size == WorkplaceSize.LARGE;
        this.radius = Math.min(SEARCH_LIMIT, village.getMaxExpansionRadius());
        blocked = new ArrayList<>(village.getOccupiedZones());
        if (reserved != null) blocked.remove(reserved);
        if (type == CivicProject.HOUSE_EXTENSION || RoadWorks.handles(type)) {
            // Vanilla homes were recorded with a padded box around their door or bed.
            // The padding is not an active job. Only allow work outside that exact home.
            for (Aabb3i zone : blocked) {
                if (isLegacyHouseBuffer(zone)) houseBuffers.add(zone);
            }
            blocked.removeAll(houseBuffers);
            for (AidConstructionProject order : village.getAidProjects()) {
                if (order.reservedZone() != null && !order.reservedZone().equals(reserved)) {
                    blocked.add(order.reservedZone());
                }
            }
        }
        for (var plot : village.planning().plots()) {
            if (!plot.zone() || plot.use() == VillagePlanning.Use.EXCLUDE) blocked.add(plot.box());
        }
        for (ConstructionJob job : village.getConstructionQueue()) {
            blocked.add(job.getBoundingBox());
            for (WorldBlockPlacement placement : job.getPlacements()) queued.add(placement.pos());
        }
        int pad = ExpansionPlanner.LC2_PAD_CLEARANCE;
        for (BlockPos3i pos : village.getReservedTreraPads()) {
            blocked.add(Aabb3i.singleBlock(pos).padHorizontal(pad));
        }
    }

    private boolean isLegacyHouseBuffer(Aabb3i area) {
        if (area.sizeX() != area.sizeZ()) return false;
        boolean forge = area.sizeX() == 7 && area.sizeY() == 6;
        boolean neoForge = area.sizeX() == 9 && area.sizeY() == 7;
        if (!forge && !neoForge) return false;
        BlockPos3i anchor = new BlockPos3i(area.center().x(), area.minY() + 1, area.center().z());
        String marker = id(terrain, anchor);
        return woodDoor(marker) || marker.startsWith("minecraft:") && marker.endsWith("_bed");
    }

    /**
     * Runs the same safe-site check for previews, delayed launches and command orders.
     * Ordinary professions retain their normal blueprint planner and collision checks.
     */
    public static ExpansionPlanner.PlanResult planAid(
            ExpansionPlanner planner, VillageRecord village, WorkplaceSpec spec, WorkplaceSize size,
            TerrainProbe terrain, String jobId, Aabb3i reserved) {
        if (village.inTransit()) return ExpansionPlanner.PlanResult.fail("Village in transit");
        if (village.style().isEmpty() || !spec.hasArchetype()) {
            return ExpansionPlanner.PlanResult.fail("Missing workplace or biome style");
        }
        CivicProject type = CivicProject.fromId(spec.professionId());
        terrain = new SiteTerrain(village,terrain,type == null || type.isBuilding());
        String key = "aid/" + spec.professionId() + "/" + size.name();
        if (type == null) {
            StructureBlueprint blueprint = WorkplaceArchitectureCatalog.forPalette(spec, size, village.getBiomeStyle(), village.palette());
            return planner.planFor(village,blueprint,terrain,jobId,true,reserved,key,VillagePlanning.use(spec));
        }
        if (type.isBuilding()) {
            StructureBlueprint blueprint = DistrictArchitecture.blueprint(type, size, village.getBiomeStyle(), village.palette());
            return planner.planFor(village,blueprint,terrain,jobId,true,reserved,key,VillagePlanning.use(spec));
        }
        CivicPlanner civic = new CivicPlanner(village, terrain, type, size, jobId, reserved);
        if (RoadWorks.handles(type)) {
            return RoadWorks.plan(village, terrain, type, size, civic.jobId, reserved, civic.blocked, civic.queued);
        }
        return civic.findSite(reserved);
    }

    /** Identifies civic jobs even after an interrupted build has been restored from disk. */
    public static boolean isCivic(ConstructionJob job) {
        return CivicProject.fromJob(job) != null;
    }

    private ExpansionPlanner.PlanResult findSite(Aabb3i reserved) {
        // Retest the preview area first. If another block appeared, allow a different safe site.
        if (reserved != null && reserved.sizeX() <= 2 * radius + 1 && reserved.sizeZ() <= 2 * radius + 1) {
            for (int dx = -2; dx <= reserved.sizeX() + 1; dx++) {
                for (int dz = -2; dz <= reserved.sizeZ() + 1; dz++) {
                    ExpansionPlanner.PlanResult site = candidate(reserved.minX() + dx, reserved.minZ() + dz);
                    if (site != null && reserved.equals(site.reservedZone())) return site;
                }
            }
        }
        // Walk each square ring once. No random sampling: a single door or pothole must not be missed.
        for (int r = 0; r <= radius; r++) {
            for (int d = -r; d <= r; d++) {
                ExpansionPlanner.PlanResult site = candidate(hub.x() + d, hub.z() - r);
                if (site != null) return site;
                if (r == 0) continue;
                site = candidate(hub.x() + d, hub.z() + r);
                if (site != null) return site;
                if (d == -r || d == r) continue;
                site = candidate(hub.x() - r, hub.z() + d);
                if (site != null) return site;
                site = candidate(hub.x() + r, hub.z() + d);
                if (site != null) return site;
            }
        }
        return ExpansionPlanner.PlanResult.fail("No accessible repair site for " + type);
    }

    private ExpansionPlanner.PlanResult candidate(int x, int z) {
        if (!terrain.isLoaded(x, hub.y(), z)) return null;
        int y = terrain.getSurfaceY(x, z);
        if (Math.abs((long) y - hub.y()) > 16) return null;
        BlockPos3i ground = new BlockPos3i(x, y, z);
        return switch (type) {
            case LIGHTING -> lighting(ground);
            case ROAD_REPAIR -> road(ground);
            case GRADING -> grading(ground.above());
            case HOUSE_EXTENSION -> porch(ground);
            default -> null;
        };
    }

    private ExpansionPlanner.PlanResult build(BlockPos3i origin, Facing2D facing, List<WorldBlockPlacement> blocks) {
        if (blocks.isEmpty()) return null;
        Aabb3i area = Aabb3i.singleBlock(blocks.get(0).pos());
        for (WorldBlockPlacement block : blocks) {
            BlockPos3i pos = block.pos();
            if (pos.horizontalDistanceSq(hub) > (long) radius * radius || queued.contains(pos)) return null;
            area = area.union(Aabb3i.singleBlock(pos));
        }
        if (area.containsHorizontal(hub.x(), hub.z())) return null;
        for (Aabb3i other : blocked) {
            if (area.intersectsHorizontal(other)) return null;
        }
        for (Aabb3i houseBuffer : houseBuffers) {
            if (area.intersectsHorizontal(houseBuffer) && !houseBuffer.contains(origin.above())) return null;
        }
        ProjectType project = large ? ProjectType.AID_WORKPLACE_LARGE : ProjectType.AID_WORKPLACE_SMALL;
        ConstructionJob job = new ConstructionJob(jobId, project, village.getBiomeStyle(), facing, origin, area,
                blocks, List.of()).withRegistryIds(null, village.getBiomeStyleId());
        return canBuild(job, terrain) ? ExpansionPlanner.PlanResult.ok(job, area, null, facing) : null;
    }

    private ExpansionPlanner.PlanResult lighting(BlockPos3i ground) {
        if (ground.horizontalDistanceSq(hub) < 9 || !darkSite(terrain, ground)) return null;
        BiomePalette palette = village.palette();
        for (Facing2D facing : CARDINALS) {
            List<WorldBlockPlacement> blocks = new ArrayList<>();
            for (int i = 0; i < (large ? 3 : 1); i++) {
                BlockPos3i pos = ground.offset(facing, i * LAMP_SPACING);
                if (i != 0 && !darkSite(terrain, pos)) break;
                blocks.add(new WorldBlockPlacement(pos.above(), palette.lampPost()));
                blocks.add(new WorldBlockPlacement(pos.above(2), palette.lampPost()));
                blocks.add(new WorldBlockPlacement(pos.above(3), palette.lampLight()));
            }
            if (large && blocks.size() < 9) continue;
            ExpansionPlanner.PlanResult site = build(ground, facing, blocks);
            if (site != null) return site;
            if (!large) break;
        }
        return null;
    }

    private static boolean darkSite(TerrainProbe terrain, BlockPos3i ground) {
        return solid(terrain, ground) && terrain.blockLight(ground.x(), ground.y() + 1, ground.z()) <= 5
                && clear(terrain, ground.above()) && clear(terrain, ground.above(2))
                && clear(terrain, ground.above(3)) && clear(terrain, ground.above(4))
                && terrain.getSurfaceY(ground.x(), ground.z()) == ground.y();
    }

    private ExpansionPlanner.PlanResult road(BlockPos3i start) {
        if (!path(terrain, start)) return null;
        // Existing road ends are anchors, never targets. The intervening gap may include a shallow hole.
        for (Facing2D facing : ROAD_AXES) {
            List<WorldBlockPlacement> blocks = new ArrayList<>();
            for (int i = 1; i <= (large ? 11 : 5); i++) {
                BlockPos3i target = start.offset(facing, i);
                if (path(terrain, target)) {
                    if (!blocks.isEmpty() && (!large || blocks.size() > 4)) {
                        ExpansionPlanner.PlanResult site = build(start, facing, blocks);
                        if (site != null) return site;
                    }
                    break;
                }
                if (!roadCell(terrain, target)) break;
                blocks.add(new WorldBlockPlacement(target, "minecraft:dirt_path"));
            }
        }
        return null;
    }

    private static boolean roadCell(TerrainProbe terrain, BlockPos3i target) {
        return solid(terrain, target.below()) && headroom(terrain, target)
                && (clear(terrain, target) || terrain.canReplaceGround(target.x(), target.y(), target.z()));
    }

    private ExpansionPlanner.PlanResult grading(BlockPos3i start) {
        // Flood only a closed one-block-deep hollow. A descending edge, cave, water or structure fails the site.
        if (!solid(terrain, start.offset(Facing2D.WEST, 1))) return null;
        int max = large ? 16 : 6;
        Set<BlockPos3i> seen = new HashSet<>();
        List<WorldBlockPlacement> blocks = new ArrayList<>();
        seen.add(start);
        blocks.add(new WorldBlockPlacement(start, "minecraft:dirt"));
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos3i pos = blocks.get(i).pos();
            if (!solid(terrain, pos.below()) || !clear(terrain, pos) || !headroom(terrain, pos)) return null;
            for (Facing2D dir : CARDINALS) {
                BlockPos3i neighbor = pos.offset(dir, 1);
                if (solid(terrain, neighbor) || path(terrain, neighbor) || !seen.add(neighbor)) continue;
                if (seen.size() > max) return null;
                blocks.add(new WorldBlockPlacement(neighbor, "minecraft:dirt"));
            }
        }
        if (large && blocks.size() <= 6) return null;
        return build(start, Facing2D.NORTH, blocks);
    }

    private ExpansionPlanner.PlanResult porch(BlockPos3i top) {
        if (!houseBlock(terrain, top, true)) return null;
        // The height map sees the roof. Descend through this column only, looking for a two-block door.
        for (int n = 1; n <= 10; n++) {
            BlockPos3i door = top.below(n);
            String block = id(terrain, door);
            if (!woodDoor(block) || !block.equals(id(terrain, door.above()))) continue;
            for (Facing2D outward : CARDINALS) {
                BlockPos3i sill = door.below();
                Porch porch = accessibleDoor(terrain, sill, outward, large);
                if (porch == null) continue;
                ExpansionPlanner.PlanResult result = porchAt(sill, outward, porch);
                if (result != null) return result;
            }
            return null;
        }
        return null;
    }

    private record Porch(BlockPos3i start, boolean stair) {}

    private ExpansionPlanner.PlanResult porchAt(BlockPos3i sill, Facing2D outward, Porch porch) {
        int halfWidth = large ? 2 : 1;
        int depth = large ? 3 : 2;
        BiomePalette palette = village.palette();
        List<WorldBlockPlacement> blocks = new ArrayList<>();
        for (int d = 0; d < depth; d++) {
            for (int side = -halfWidth; side <= halfWidth; side++) {
                BlockPos3i pos = porch.start().offset(outward, d).offset(outward.clockwise(), side);
                boolean outer = Math.abs(side) == halfWidth;
                if (outer) {
                    if (!solid(terrain, pos) || !headroom(terrain, pos)) return null;
                    if (d == depth - 1) {
                        for (int y = 1; y <= (porch.stair() ? 3 : 2); y++) {
                            blocks.add(new WorldBlockPlacement(pos.above(y), palette.log()));
                        }
                    } else if (side < 0 && d == 0) {
                        blocks.add(new WorldBlockPlacement(pos.above(), palette.log()));
                        blocks.add(new WorldBlockPlacement(pos.above(2), palette.lampLight()));
                    } else {
                        blocks.add(new WorldBlockPlacement(pos.above(), palette.slab()));
                    }
                } else if (side != 0 && !walkable(terrain, pos)) {
                    return null;
                }
                // Leave the original roof overhang intact, but never attach to a player-built eave.
                BlockPos3i roof = pos.above(porch.stair() ? 4 : 3);
                if (d == 0 && houseBlock(terrain, roof, true)) continue;
                blocks.add(new WorldBlockPlacement(roof, palette.roofSlab()));
            }
        }
        return build(sill, outward, blocks);
    }

    private static Porch accessibleDoor(TerrainProbe terrain, BlockPos3i sill, Facing2D outward, boolean large) {
        BlockPos3i door = sill.above();
        String lower = id(terrain, door);
        if (!woodDoor(lower) || !lower.equals(id(terrain, door.above()))) return null;
        if (!houseBlock(terrain, door.above(2), true) || !floor(terrain, sill)) return null;
        for (int side : new int[]{-1, 1}) {
            if (!houseBlock(terrain, door.offset(outward.clockwise(), side), false)) return null;
        }
        BlockPos3i interior = sill.offset(outward.opposite(), 1);
        if (!floor(terrain, interior) || !headroom(terrain, interior)) return null;

        // Elevated homes have a stair immediately outside or after a one-block landing.
        // Keep both the old landing and the stair untouched, extending only on the yard side.
        BlockPos3i start = sill.offset(outward, 1);
        Facing2D inward = outward.opposite();
        BlockPos3i second = start.offset(outward, 1);
        if (terrain.isApproachStair(second.x(), second.y(), second.z(), inward)) {
            if (!floor(terrain, start) || !headroom(terrain, start)) return null;
            start = second;
        }
        boolean stair = terrain.isApproachStair(start.x(), start.y(), start.z(), inward);
        if (stair) {
            if (!headroom(terrain, start) || !solid(terrain, start.below())) return null;
            start = start.below();
        }
        // Open sky beyond the canopy prevents an interior sandstone floor being mistaken for the yard.
        int depth = large ? 3 : 2;
        for (int step = stair ? 1 : 0; step <= depth; step++) {
            if (!walkable(terrain, start.offset(outward, step))) return null;
        }
        BlockPos3i yard = start.offset(outward, depth);
        if (!terrain.isSkyClear(yard.x(), yard.y() + 1, yard.z())) return null;
        return new Porch(start, stair);
    }

    private static boolean woodDoor(String id) {
        return id.startsWith("minecraft:") && id.endsWith("_door")
                && !id.contains("iron") && !id.contains("copper");
    }

    private static boolean houseBlock(TerrainProbe terrain, BlockPos3i pos, boolean roof) {
        String id = id(terrain, pos);
        if (!id.startsWith("minecraft:")) return false;
        return id.endsWith("_planks") || id.endsWith("_log") || id.endsWith("_wood")
                || id.endsWith("cobblestone") || id.endsWith("stone_bricks") || id.endsWith("sandstone")
                || id.endsWith("terracotta") || id.equals("minecraft:snow_block") || id.equals("minecraft:mud_bricks")
                || roof && (id.endsWith("_slab") || id.endsWith("_stairs"));
    }

    /** Rechecks actual blocks and access as a job starts or resumes, including partially built sites. */
    public static boolean canBuild(ConstructionJob job, TerrainProbe terrain) {
        CivicProject project = CivicProject.fromJob(job);
        if (project == null) return true;
        if (RoadWorks.handles(project)) return RoadWorks.canBuild(job, project, terrain);
        if (project.isBuilding()) return false; // Full buildings never carry an infrastructure prefix.
        List<WorldBlockPlacement> blocks = job.getPlacements();
        Set<BlockPos3i> targets = new HashSet<>();
        for (int i = 0; i < blocks.size(); i++) {
            WorldBlockPlacement block = blocks.get(i);
            BlockPos3i pos = block.pos();
            if (!targets.add(pos) || !available(terrain, pos)) return false;
            if (i < job.getNextIndex()) {
                String actual = id(terrain, pos);
                // Grass may spread to filled earth before the last batch runs.
                if (!block.blockId().equals(actual)
                        && !(project == CivicProject.GRADING && actual.equals("minecraft:grass_block"))) return false;
            } else if (project == CivicProject.ROAD_REPAIR) {
                if (!roadCell(terrain, pos)) return false;
            } else if (!clear(terrain, pos)) {
                return false;
            }
        }
        BlockPos3i origin = job.getOrigin();
        Facing2D facing = job.getFacing();
        boolean large = job.getProjectType() == ProjectType.AID_WORKPLACE_LARGE;
        switch (project) {
            case LIGHTING -> {
                for (int i = 0; i < (large ? 3 : 1); i++) {
                    BlockPos3i post = origin.offset(facing, i * LAMP_SPACING);
                    if (!solid(terrain, post)) return false;
                    // A post must leave space to walk around it on every side.
                    for (Facing2D dir : CARDINALS) {
                        if (!walkable(terrain, post.offset(dir, 1))) return false;
                    }
                }
            }
            case ROAD_REPAIR -> {
                BlockPos3i end = origin.offset(facing, blocks.size() + 1);
                if (!path(terrain, origin) || !path(terrain, end)
                        || !headroom(terrain, origin) || !headroom(terrain, end)) return false;
                for (BlockPos3i pos : targets) {
                    if (!solid(terrain, pos.below()) || !headroom(terrain, pos)) return false;
                }
            }
            case GRADING -> {
                for (BlockPos3i pos : targets) {
                    if (!solid(terrain, pos.below()) || !headroom(terrain, pos)) return false;
                    for (Facing2D dir : CARDINALS) {
                        BlockPos3i rim = pos.offset(dir, 1);
                        if (!targets.contains(rim) && !walkable(terrain, rim)) return false;
                    }
                }
            }
            case HOUSE_EXTENSION -> {
                Porch porch = accessibleDoor(terrain, origin, facing, large);
                if (porch == null || porch.start().y() + 1 != job.getBoundingBox().minY()) return false;
                for (BlockPos3i pos : targets) {
                    if (pos.y() == porch.start().y() + 1 && !solid(terrain, pos.below())) return false;
                }
            }
        }
        return true;
    }

    private static boolean available(TerrainProbe terrain, BlockPos3i pos) {
        return terrain.isLoaded(pos.x(), pos.y(), pos.z()) && !terrain.isPlayerPlaced(pos.x(), pos.y(), pos.z());
    }

    private static String id(TerrainProbe terrain, BlockPos3i pos) {
        return available(terrain, pos) ? terrain.blockId(pos.x(), pos.y(), pos.z()) : "";
    }

    private static boolean clear(TerrainProbe terrain, BlockPos3i pos) {
        return available(terrain, pos) && (!(terrain instanceof SiteTerrain site) || site.allowed(pos))
                && terrain.isNaturalReplaceable(pos.x(), pos.y(), pos.z())
                && !terrain.isProtectedOrOccupied(pos.x(), pos.y(), pos.z());
    }

    private static boolean solid(TerrainProbe terrain, BlockPos3i pos) {
        return available(terrain, pos) && terrain.isSolidFoundation(pos.x(), pos.y(), pos.z());
    }

    private static boolean path(TerrainProbe terrain, BlockPos3i pos) {
        return available(terrain, pos) && terrain.isRoadSurface(pos.x(), pos.y(), pos.z());
    }

    private static boolean floor(TerrainProbe terrain, BlockPos3i pos) {
        return solid(terrain, pos) || path(terrain, pos) || houseBlock(terrain, pos, false);
    }

    private static boolean headroom(TerrainProbe terrain, BlockPos3i pos) {
        return available(terrain, pos.above()) && available(terrain, pos.above(2))
                && terrain.hasHeadroom(pos.x(), pos.y(), pos.z());
    }

    private static boolean walkable(TerrainProbe terrain, BlockPos3i pos) {
        return (solid(terrain, pos) || path(terrain, pos)) && headroom(terrain, pos);
    }
}
