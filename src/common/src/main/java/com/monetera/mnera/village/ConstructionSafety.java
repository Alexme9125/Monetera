package com.monetera.mnera.village;

/** Live construction checks shared by both loaders. No world mutation is permitted here. */
final class ConstructionSafety {
    private ConstructionSafety() {
    }

    static boolean siteReady(ConstructionJob job, TerrainProbe probe) {
        if (CivicPlanner.isCivic(job)) return CivicPlanner.canBuild(job, probe);

        int floor = job.getOrigin().y();
        int next = job.getNextIndex();
        for (int i = 0; i < job.getPlacements().size(); i++) {
            WorldBlockPlacement block = job.getPlacements().get(i);
            BlockPos3i p = block.pos();
            if (!probe.isLoaded(p.x(), p.y(), p.z())) return false;
            if (i >= next) {
                if (!replaceable(job, block, probe)) return false;
            } else if (p.y() <= floor || block.blockId().endsWith("_door") || block.blockId().endsWith("_bed")
                    || !WorldBlockPlacement.isFragileOrAttached(block.blockStateSpec())) {
                // A missing structural block (including a roof tile) prevents completion.
                String actual = probe.blockId(p.x(), p.y(), p.z());
                if (!block.blockId().equals(actual) && !soilChanged(block.blockId(), actual)) return false;
            }
            if (p.y() <= floor && job.targetAt(p.below()) == null && !support(job, p, probe)) return false;
        }
        if (job.getProjectType().isResidential() || job.getProjectType().isAidWorkplace()) {
            if (!entryClear(job, probe)) return false;
        }
        for (SpawnMarker.WorldSpawnMarker marker : job.getSpawnMarkers()) {
            BlockPos3i p = marker.pos();
            if (marker.kind() == SpawnMarker.MarkerKind.WORKSTATION) {
                if (!probe.isNaturalReplaceable(p.x(), p.y() + 1, p.z())) return false;
                if (next > 0 && markerAlreadyBuilt(job, p, next)
                        && !probe.blockId(p.x(), p.y(), p.z()).equals(job.targetAt(p))) return false;
            } else if (marker.kind() == SpawnMarker.MarkerKind.VILLAGER
                    || marker.kind() == SpawnMarker.MarkerKind.ANIMAL) {
                if (!probe.hasHeadroom(p.x(), p.y() - 1, p.z())) return false;
            }
        }
        return true;
    }

    private static boolean markerAlreadyBuilt(ConstructionJob job, BlockPos3i pos, int next) {
        for (int i = 0; i < next; i++) {
            if (job.getPlacements().get(i).pos().equals(pos)) return true;
        }
        return false;
    }

    private static boolean soilChanged(String expected, String actual) {
        return ("minecraft:grass_block".equals(expected) || "minecraft:farmland".equals(expected))
                && "minecraft:dirt".equals(actual);
    }

    private static boolean entryClear(ConstructionJob job, TerrainProbe probe) {
        Facing2D front = job.getFacing();
        BlockPos3i sill = job.sill();

        // Keep the porch and the interior aisle open, even if somebody blocked the doorway
        // after the plan was reserved. The doorway itself is covered by placement validation.
        for (int n = 0; n <= 3; n++) {
            BlockPos3i p = sill.offset(front.opposite(), n);
            String target = job.targetAt(p.above());
            if (target != null && target.endsWith("_door")) continue;
            if (target != null || job.targetAt(p.above(2)) != null || !probe.hasHeadroom(p.x(), p.y(), p.z())) {
                return false;
            }
        }
        int landing = 0;
        BlockPos3i p = sill;
        for (int n = 1; n <= ExpansionPlanner.MAX_ROAD_SPUR_LENGTH; n++) {
            p = p.offset(front, 1);
            if (!probe.hasHeadroom(p.x(), p.y(), p.z())) return false;
            if (n > 1 && landing == 0 && !probe.hasHeadroom(p.x(), p.y() + 1, p.z())) return false;
            String spec = job.targetAt(p);
            if (spec != null && spec.endsWith("_stairs")) {
                landing = 0;
                p = p.below();
            } else {
                // Existing village paths and bridges are walking surfaces only. Using a landing
                // does not grant permission to replace it or support a new foundation there.
                boolean landingOnly = (spec == null || "minecraft:dirt_path".equals(spec))
                        && probe.isLoaded(p.x(), p.y(), p.z())
                        && !probe.isPlayerPlaced(p.x(), p.y(), p.z())
                        && probe.isWalkableSurface(p.x(), p.y(), p.z())
                        && (probe.isRoadSurface(p.x(), p.y(), p.z())
                            || "minecraft:stone_bricks".equals(probe.blockId(p.x(), p.y(), p.z())));
                if (!landingOnly && !firmGround(job, p, probe)) return false;
                if (++landing == 2) return true;
            }
        }
        return false;
    }

    static boolean canWrite(ConstructionJob job, WorldBlockPlacement block, TerrainProbe probe) {
        BlockPos3i pos = block.pos();
        if (!probe.isLoaded(pos.x(), pos.y(), pos.z()) || probe.hasBlockingEntity(pos.x(), pos.y(), pos.z())) return false;
        CivicProject type = CivicProject.fromJob(job);
        if (RoadWorks.handles(type)) return RoadWorks.canWrite(job, block, type, probe);
        return replaceable(job, block, probe)
                && (CivicPlanner.isCivic(job) || pos.y() > job.getOrigin().y() || support(job, pos, probe));
    }

    private static boolean support(ConstructionJob job, BlockPos3i pos, TerrainProbe probe) {
        BlockPos3i below = pos.below();
        String base = job.targetAt(below);
        if (base != null) return base.equals(probe.blockId(below.x(), below.y(), below.z()));
        // A pier deck spans water between anchored posts. All posts still require a firm bed.
        if (job.getProjectType().requiresWaterEdge() && pos.y() == job.getOrigin().y()) return true;
        return firmGround(job, below, probe);
    }

    private static boolean firmGround(ConstructionJob job, BlockPos3i p, TerrainProbe probe) {
        int x = p.x(), y = p.y(), z = p.z();
        if (probe.isSolidFoundation(x, y, z) && !probe.isProtectedOrOccupied(x, y, z)) return true;
        // Once work has begun, the player may have repaired an eroded footing. The repaired
        // block is only read here and remains protected by the per-destination write guard.
        return job.getPlacedCount() > 0 && probe.isPlayerPlaced(x, y, z)
                && TerrainProbe.isGround(probe.blockId(x, y, z)) && probe.isWalkableSurface(x, y, z);
    }

    private static boolean replaceable(ConstructionJob job, WorldBlockPlacement block, TerrainProbe probe) {
        int x = block.pos().x();
        int y = block.pos().y();
        int z = block.pos().z();
        if (!probe.isLoaded(x, y, z) || probe.isPlayerPlaced(x, y, z)
                || probe instanceof SiteTerrain site && !site.allowed(block.pos())) return false;
        if ((job.getProjectType().requiresWaterEdge() || job.getProjectType().isResidential()
                || job.getProjectType().isAidWorkplace()) && y < job.getOrigin().y()
                && block.blockStateSpec().endsWith("[waterlogged=true]")) {
            return probe.isNaturalWaterSource(x, y, z);
        }
        if ((CivicPlanner.isCivic(job) || !job.getBoundingBox().containsHorizontal(x,z))
                && "minecraft:dirt_path".equals(block.blockId())
                && probe.canReplaceGround(x, y, z)) return true;
        return !probe.isProtectedOrOccupied(x, y, z) && probe.isNaturalReplaceable(x, y, z);
    }
}
