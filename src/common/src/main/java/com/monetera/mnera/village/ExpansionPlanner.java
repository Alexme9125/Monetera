package com.monetera.mnera.village;

import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.api.commerce.ProjectTypeRegistry.ProjectTypeSpec;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Collision-safe concentric-ring village expansion planner.
 *
 * <p>Searches concentric rings outward from {@link VillageRecord#getHubPos()} within
 * {@code [minExpansionRadius, maxExpansionRadius]} while enforcing:
 * <ol>
 *   <li>Zero overlap (with a 2-block horizontal clearance buffer) against every registered
 *       {@code occupiedZone}, queued {@link ConstructionJob}, Cooperation Hub core, and
 *       reserved LC2 logistics pad airway/waterway corridor.</li>
 *   <li>Terrain flatness check ({@code maxY - minY <= 4}).</li>
 *   <li>Strict protection check ({@code !probe.isProtectedOrOccupied(...)}) across the entire
 *       padded footprint and interior, replacing only natural clutter.</li>
 *   <li>Water-edge requirement for {@link ProjectType#TRERA_WATERFRONT_PIER} and open-sky
 *       clearance for {@link ProjectType#TRERA_HELIPAD_PLAZA} and piers.</li>
 *   <li>Bottom-up foundations and an accessible entry with supported steps down to natural terrain.</li>
 * </ol>
 */
public final class ExpansionPlanner {

    /** Minimum horizontal clearance buffer (blocks) kept around every structure footprint. */
    public static final int CLEARANCE_PADDING = 2;

    /** Maximum permitted terrain elevation delta ({@code maxY - minY}) across a footprint. */
    public static final int MAX_ELEVATION_DELTA = 4;

    /** Minimum horizontal keep-out radius around the Cooperation Hub block itself. */
    public static final int HUB_CORE_CLEARANCE = 4;

    /** Horizontal clearance radius preserved around each reserved LC2 logistics pad. */
    public static final int LC2_PAD_CLEARANCE = 6;

    /** Maximum downward depth (blocks) for slope foundation support pillars. */
    public static final int MAX_FOUNDATION_PILLAR_DEPTH = 6;

    /** Maximum downward depth (blocks) for underwater waterfront pier pilings. */
    public static final int MAX_PIER_PILING_DEPTH = 8;

    /** A raised floor, the steepest allowed foundation, and two clear landing blocks. */
    public static final int MAX_ROAD_SPUR_LENGTH = MAX_FOUNDATION_PILLAR_DEPTH + 3;

    /** Radial step size (blocks) between concentric search rings. */
    public static final int RING_STEP = 3;

    /**
     * Outcome returned by {@link #plan(VillageRecord, ProjectType, TerrainProbe, String)}.
     *
     * @param success whether a collision-safe site was found
     * @param job planned bottom-up {@link ConstructionJob} (null on failure)
     * @param reservedZone 3D bounding box to register in {@link VillageRecord#addOccupiedZone(Aabb3i)} (null on failure)
     * @param lc2PadPos reserved LC2 pad coordinate if project is an LC2 pad (nullable)
     * @param facing chosen structure facing (null on failure)
     * @param failureReason human-readable reason when {@code success == false}
     */
    public record PlanResult(
            boolean success,
            ConstructionJob job,
            Aabb3i reservedZone,
            BlockPos3i lc2PadPos,
            Facing2D facing,
            String failureReason) {

        /**
         * Returns the planned {@link ConstructionJob} wrapped in an {@link Optional}.
         *
         * @return optional construction job
         */
        public Optional<ConstructionJob> jobOptional() {
            return Optional.ofNullable(job);
        }

        /**
         * Returns the reserved LC2 pad position wrapped in an {@link Optional}.
         *
         * @return optional LC2 pad anchor
         */
        public Optional<BlockPos3i> lc2PadOptional() {
            return Optional.ofNullable(lc2PadPos);
        }

        static PlanResult fail(String reason) {
            return new PlanResult(false, null, null, null, null, reason);
        }

        static PlanResult ok(
                ConstructionJob job, Aabb3i reservedZone, BlockPos3i lc2PadPos, Facing2D facing) {
            return new PlanResult(true, job, reservedZone, lc2PadPos, facing, "");
        }
    }

    /**
     * Creates a stateless {@link ExpansionPlanner}.
     */
    public ExpansionPlanner() {
    }

    /**
     * Plans a collision-safe placement for {@code projectType} around {@code village} without
     * mutating {@code village}. Call {@link #commitPlan(VillageRecord, PlanResult, long)} to
     * register the reserved zone and enqueue the {@link ConstructionJob}.
     *
     * @param village target village state
     * @param projectType structure category to place
     * @param probe pure-Java terrain callback
     * @param jobId unique identifier assigned to the generated {@link ConstructionJob}
     * @return planning result
     */
    public PlanResult plan(
            VillageRecord village, ProjectType projectType, TerrainProbe probe, String jobId) {
        Objects.requireNonNull(village, "village");
        Objects.requireNonNull(projectType, "projectType");
        return planRegistered(village, VillageIds.key(null, projectType), probe, jobId);
    }

    /** Resolves the exact project and style. Missing providers leave the pending desire untouched. */
    public PlanResult planRegistered(VillageRecord village, String projectId, TerrainProbe probe, String jobId) {
        var spec = ProjectTypeRegistry.global().getById(projectId).orElse(null);
        if (village.style().isEmpty() || spec == null || spec.legacyType() == null && spec.blueprintProvider() == null)
            return PlanResult.fail("Missing village style or project layout: " + projectId);
        StructureBlueprint canonical;
        try {
            canonical = VillageArchitectureCatalog.getRegisteredBlueprint(village, spec);
        } catch (RuntimeException | LinkageError error) {
            return PlanResult.fail("Invalid blueprint for " + projectId + ": " + error.getMessage());
        }
        return planBlueprintIgnoringZone(village, canonical, probe, jobId, false, null);
    }

    /** Keeps the standard rotation intact when no addon projects are installed. */
    public ProjectTypeSpec selectNextProject(
            VillageRecord village, boolean hasNearbyWater) {
        var registry = ProjectTypeRegistry.global();
        for (var plot : village.planning().plots()) {
            if (plot.zone() || plot.key().startsWith("aid/")) continue;
            var requested = registry.getById(plot.key()).orElse(null);
            if (requested != null && !requested.aidWorkplace() && village.getLevel() >= requested.minVillageLevel())
                return requested;
        }
        ProjectType base = selectNextProjectType(village, hasNearbyWater);
        int age = village.getOccupiedZones().size();
        // Leave the housing turns and special reserved pads to the existing planner.
        if (age % 2 == 1 && !base.isTreraLogisticsPad()) {
            var addons = registry.allProjectTypes().stream()
                    .filter(spec -> spec.legacyType() == null
                            || !spec.id().equals(VillageIds.key(null, spec.legacyType())))
                    .filter(spec -> spec.blueprintProvider() != null || spec.legacyType() != null)
                    .filter(spec -> !spec.aidWorkplace() && village.getLevel() >= spec.minVillageLevel())
                    .filter(spec -> !spec.requiresWaterEdge() || hasNearbyWater)
                    .sorted(java.util.Comparator.comparing(s -> s.id())).toList();
            if (!addons.isEmpty()) return addons.get((age / 2) % addons.size());
        }
        return registry.getById(base.name()).orElseThrow();
    }

    /**
     * Plans a collision-safe placement for an explicit canonical {@link StructureBlueprint}
     * (used by both regular village expansion and player-funded aided workplaces) without mutating
     * {@code village}.
     *
     * @param village target village state
     * @param canonical canonical {@link Facing2D#NORTH}-facing blueprint
     * @param probe pure-Java terrain callback
     * @param jobId unique identifier assigned to the generated {@link ConstructionJob}
     * @param ignorePause {@code true} to allow player-funded aid construction even while auto-expansion is paused
     * @return planning result
     */
    public PlanResult planBlueprint(
            VillageRecord village,
            StructureBlueprint canonical,
            TerrainProbe probe,
            String jobId,
            boolean ignorePause) {
        return planBlueprintIgnoringZone(village, canonical, probe, jobId, ignorePause, null);
    }

    /**
     * Plans a collision-safe placement for an explicit canonical {@link StructureBlueprint},
     * optionally ignoring one pre-reserved {@link Aabb3i} belonging to the same aid project so it
     * can finalize cleanly onto its own reserved footprint (or fall back to any other safe ring site).
     *
     * @param village target village state
     * @param canonical canonical {@link Facing2D#NORTH}-facing blueprint
     * @param probe pure-Java terrain callback
     * @param jobId unique identifier assigned to the generated {@link ConstructionJob}
     * @param ignorePause {@code true} to bypass {@link VillageRecord#isExpansionPaused()}
     * @param ignoredOwnReservedZone optional pre-locked zone owned by this aid project (nullable)
     * @return planning result
     */
    public PlanResult planBlueprintIgnoringZone(
            VillageRecord village,
            StructureBlueprint canonical,
            TerrainProbe probe,
            String jobId,
            boolean ignorePause,
            Aabb3i ignoredOwnReservedZone) {
        return planFor(village,canonical,probe,jobId,ignorePause,ignoredOwnReservedZone,
                canonical.policy().id(), VillagePlanning.use(canonical.projectType()));
    }

    PlanResult planFor(
            VillageRecord village,
            StructureBlueprint bp,
            TerrainProbe raw,
            String jobId,
            boolean ignorePause,
            Aabb3i reserved,
            String key,
            VillagePlanning.Use use) {
        var search = new SiteSearch(key, use, village.planning().pin(key, reserved));
        return survey(village, bp, raw, jobId, ignorePause, reserved, search);
    }

    PlanResult survey(
            VillageRecord village,
            StructureBlueprint canonical,
            TerrainProbe raw,
            String jobId,
            boolean ignorePause,
            Aabb3i reserved,
            SiteSearch search) {
        TerrainProbe terrain = village.planning().terrain(village, raw);
        var type = canonical.projectType();
        boolean hasVariant =
                canonical.policy().id().equals(VillageIds.key(null, type))
                        && (type == ProjectType.MEDIUM_RESIDENCE
                                        && canonical.width() == 9
                                        && canonical.depth() == 9
                                || type == ProjectType.MULTI_STORY_TOWNHOUSE
                                        && canonical.width() == 11
                                        && canonical.depth() == 9);
        boolean slim =
                hasVariant
                        && (search.exact != null
                                ? search.exact.narrow()
                                : reserved != null
                                        ? Math.min(reserved.sizeX(), reserved.sizeZ()) == 7
                                        : village.planning().crowded(village));
        var primary =
                slim
                        ? VillageArchitectureCatalog.compactHouse(
                                village.getBiomeStyle(), village.palette(), type)
                        : canonical;
        PlanResult result =
                searchLayout(village, primary, terrain, jobId, ignorePause, reserved, search);
        if (!result.success() && hasVariant && search.exact == null) {
            var alternative =
                    slim
                            ? canonical
                            : VillageArchitectureCatalog.compactHouse(
                                    village.getBiomeStyle(), village.palette(), type);
            result =
                    searchLayout(
                            village,
                            alternative,
                            terrain,
                            jobId,
                            ignorePause,
                            reserved,
                            search.restart());
        }
        return result;
    }

    private PlanResult searchLayout(
            VillageRecord village,
            StructureBlueprint canonical,
            TerrainProbe probe,
            String jobId,
            boolean ignorePause,
            Aabb3i ignoredOwnReservedZone,
            SiteSearch search) {
        Objects.requireNonNull(village, "village");
        Objects.requireNonNull(canonical, "canonical");
        Objects.requireNonNull(probe, "probe");
        if (jobId == null || jobId.isBlank()) {
            throw new IllegalArgumentException("jobId must not be null or blank");
        }

        if (village.inTransit()) return PlanResult.fail("Village in transit");
        if (!ignorePause && village.isExpansionPaused()) {
            return PlanResult.fail("Village expansion is currently paused");
        }

        int minRadius = village.getMinExpansionRadius();
        int maxRadius = village.getMaxExpansionRadius();
        if (minRadius > maxRadius) {
            return PlanResult.fail("Invalid expansion radius bounds");
        }

        var projectType = canonical.policy();
        BlockPos3i hub = village.getHubPos();

        // Collect all existing blocked zones (registered occupiedZones excluding own pre-reserved
        // zone + active queue)
        List<Aabb3i> blockedZones =
                new ArrayList<>(
                        village.getOccupiedZones().size() + village.getConstructionQueue().size());
        boolean skippedOwnZone = false;
        for (Aabb3i zone : village.getOccupiedZones()) {
            if (!skippedOwnZone
                    && ignoredOwnReservedZone != null
                    && ignoredOwnReservedZone.equals(zone)) {
                skippedOwnZone = true;
                continue;
            }
            blockedZones.add(zone);
        }
        for (var plot : village.planning().plots()) {
            if (plot != search.exact && (!plot.zone() || plot.use() == VillagePlanning.Use.EXCLUDE))
                blockedZones.add(plot.box());
        }
        Set<BlockPos3i> queuedBlockCoords = new HashSet<>();
        for (ConstructionJob queued : village.getConstructionQueue()) {
            blockedZones.add(queued.getBoundingBox());
            for (WorldBlockPlacement wp : queued.getPlacements()) {
                queuedBlockCoords.add(wp.pos());
            }
        }

        ExpansionSurvey routes =
                !projectType.requiresWaterEdge()
                                && (projectType.isResidential() || projectType.aidWorkplace())
                        ? new ExpansionSurvey(village, probe, ignoredOwnReservedZone, search)
                        : null;
        if (routes != null && !routes.hasFrontage()) {
            search.reject("route", hub);
            search.countRejection();
            return PlanResult.fail("No accessible loaded walking surface beside the village hub");
        }
        Map<Facing2D, StructureBlueprint> orientations = new EnumMap<>(Facing2D.class);

        // A signed survey never silently relocates a building after payment.
        if (search.exact != null) {
            var plot = search.exact;
            var pos = plot.box().center();
            var bp = canonical.rotated(plot.face());
            long dist = pos.horizontalDistanceSq(hub);
            if (dist < (long) minRadius * minRadius || dist > (long) maxRadius * maxRadius) {
                search.reject("radius", pos);
            } else if (bp.width() != plot.box().sizeX() || bp.depth() != plot.box().sizeZ()) {
                search.reject("changed", pos);
            } else {
                var candidate =
                        evaluateCandidate(
                                village,
                                bp,
                                plot.box().minX(),
                                plot.box().minZ(),
                                probe,
                                blockedZones,
                                queuedBlockCoords,
                                jobId,
                                routes,
                                search);
                if (candidate.isPresent()) {
                    var chosen = candidate.get();
                    if (village.planning().plots().contains(plot)
                            && !chosen.reservedZone().equals(plot.box())) {
                        search.reject("changed", pos);
                        search.countRejection();
                        return PlanResult.fail("Reserved site elevation changed");
                    }
                    search.accept(
                            village,
                            probe,
                            chosen,
                            routes != null
                                    && routes.facesRoad(
                                            pos.x(), pos.z(), plot.face(), canonical.depth() / 2),
                            plot.narrow());
                    if (chosen.job().earthworksCost() > plot.maxCharge()) {
                        search.reject("changed", pos);
                        search.countRejection();
                        return PlanResult.fail("Site work exceeds confirmed amount");
                    }
                    return chosen;
                }
            }
            search.countRejection();
            return PlanResult.fail("Reserved site unavailable");
        }

        // First attempt: reuse the exact pre-reserved footprint if still clean and collision-safe
        if (ignoredOwnReservedZone != null) {
            int cx = ignoredOwnReservedZone.minX() + (ignoredOwnReservedZone.sizeX() / 2);
            int cz = ignoredOwnReservedZone.minZ() + (ignoredOwnReservedZone.sizeZ() / 2);
            Facing2D[] preferredFacings = candidateFacings(hub, cx, cz, canonical, routes);
            for (Facing2D facing : preferredFacings) {
                StructureBlueprint bp = orientations.computeIfAbsent(facing, canonical::rotated);
                if (bp.width() == ignoredOwnReservedZone.sizeX()
                        && bp.depth() == ignoredOwnReservedZone.sizeZ()) {
                    Optional<PlanResult> reservedCandidate =
                            evaluateCandidate(
                                    village,
                                    bp,
                                    ignoredOwnReservedZone.minX(),
                                    ignoredOwnReservedZone.minZ(),
                                    probe,
                                    blockedZones,
                                    queuedBlockCoords,
                                    jobId,
                                    routes,
                                    search);
                    if (reservedCandidate.isPresent()) {
                        search.accept(
                                village,
                                probe,
                                reservedCandidate.get(),
                                false,
                                canonical.projectType().isResidential()
                                        && canonical.width() == 7
                                        && canonical.depth() >= 9);
                        return reservedCandidate.get();
                    }
                }
            }
        }

        // Try the center and the four quarters of each matching district before the general scan.
        for (var district : village.planning().preferred(search.use)) {
            var center = district.box().center();
            for (int offset : new int[] {0, 1, -1})
                for (int dz : new int[] {0, 1, -1}) {
                    int x = center.x() + offset * district.box().sizeX() / 4;
                    int z = center.z() + dz * district.box().sizeZ() / 4;
                    long distance = new BlockPos3i(x, 0, z).horizontalDistanceSq(hub);
                    if (distance < (long) minRadius * minRadius
                            || distance > (long) maxRadius * maxRadius) continue;
                    tryCenter(
                            village,
                            canonical,
                            orientations,
                            x,
                            z,
                            probe,
                            blockedZones,
                            queuedBlockCoords,
                            jobId,
                            routes,
                            search);
                }
        }

        // Rotate starting angle based on existing structure count so village expands evenly in 360
        // degrees
        double baseAngleOffset = (blockedZones.size() * 2.399963229728653); // golden angle (rad)

        for (int r = minRadius; r <= maxRadius; r = nextRadius(r, maxRadius)) {
            int steps = Math.max(12, (int) Math.round((2.0 * Math.PI * r) / 4.0));
            for (int i = 0; i < steps; i++) {
                double angle = baseAngleOffset + (2.0 * Math.PI * i) / steps;
                int cx = hub.x() + (int) Math.round(Math.cos(angle) * r);
                int cz = hub.z() + (int) Math.round(Math.sin(angle) * r);

                PlanResult site =
                        tryCenter(
                                village,
                                canonical,
                                orientations,
                                cx,
                                cz,
                                probe,
                                blockedZones,
                                queuedBlockCoords,
                                jobId,
                                routes,
                                search);
                if (site != null) return site;
            }
            if (r == maxRadius) {
                break;
            }
        }

        if (search.best != null) return search.best;

        // Ring samples are deliberately sparse. A densely built village may only have one
        // viable origin for a 15-by-13 building, between two of those samples. Cover every
        // remaining integer center in the configured annulus, near to far, just once.
        if (routes != null) {
            for (int edge = 1; edge <= maxRadius; edge++) {
                for (int offset = -edge; offset < edge; offset++) {
                    int distance = edge * edge + offset * offset;
                    if (distance < minRadius * minRadius || distance > maxRadius * maxRadius)
                        continue;
                    for (Facing2D dir : CARDINALS) {
                        int cx = hub.x() + edge * dir.stepX() - offset * dir.stepZ();
                        int cz = hub.z() + edge * dir.stepZ() + offset * dir.stepX();
                        PlanResult site =
                                tryCenter(
                                        village,
                                        canonical,
                                        orientations,
                                        cx,
                                        cz,
                                        probe,
                                        blockedZones,
                                        queuedBlockCoords,
                                        jobId,
                                        routes,
                                        search);
                        if (site != null) return site;
                    }
                }
            }
        }

        if (search.best != null) return search.best;
        return PlanResult.fail(
                "No collision-safe terrain site found for "
                        + projectType.id()
                        + " within radius "
                        + minRadius
                        + ".."
                        + maxRadius);
    }

    private static final Facing2D[] CARDINALS = Facing2D.values();

    private PlanResult tryCenter(
            VillageRecord village,
            StructureBlueprint canonical,
            Map<Facing2D, StructureBlueprint> orientations,
            int cx,
            int cz,
            TerrainProbe probe,
            List<Aabb3i> blockedZones,
            Set<BlockPos3i> queuedBlockCoords,
            String jobId,
            ExpansionSurvey routes,
            SiteSearch search) {
        if (!search.visit(cx, cz)) return null;
        if (routes != null && !routes.newCenter(cx, cz, canonical.depth() / 2)) {
            search.countRejection();
            return null;
        }
        Facing2D[] directions = candidateFacings(village.getHubPos(), cx, cz, canonical, routes);
        for (Facing2D facing : directions) {
            StructureBlueprint bp = orientations.computeIfAbsent(facing, canonical::rotated);
            int originX = cx - bp.width() / 2;
            int originZ = cz - bp.depth() / 2;
            Optional<PlanResult> found =
                    evaluateCandidate(
                            village,
                            bp,
                            originX,
                            originZ,
                            probe,
                            blockedZones,
                            queuedBlockCoords,
                            jobId,
                            routes,
                            search);
            if (found.isPresent()) {
                search.accept(
                        village,
                        probe,
                        found.get(),
                        routes != null && routes.facesRoad(cx, cz, facing, canonical.depth() / 2),
                        canonical.projectType().isResidential()
                                && canonical.width() == 7
                                && canonical.depth() >= 9);
                return search.enough() ? search.best : null;
            }
        }
        search.countRejection();
        return null;
    }

    /**
     * Commits a successful {@link PlanResult} into {@code village}: registers its occupied zone,
     * registers any reserved LC2 pad coordinate, enqueues the {@link ConstructionJob}, and records
     * {@code currentTick} as {@link VillageRecord#getLastExpansionTick()}.
     *
     * @param village target village record to mutate
     * @param result successful plan result
     * @param currentTick current server game tick
     * @return {@code true} if committed, {@code false} if {@code result} was unsuccessful
     */
    public boolean commitPlan(VillageRecord village, PlanResult result, long currentTick) {
        return commitPlanWithPriority(village, result, currentTick, false);
    }

    /**
     * Commits a successful {@link PlanResult} into {@code village} with optional high-priority queue
     * insertion for player-funded aid construction.
     *
     * <p>When {@code highPriority} is {@code true}, the job is placed ahead of queued regular expansion
     * jobs (at index 1 if index 0 already has placed blocks, or index 0 otherwise) and does not overwrite
     * {@link VillageRecord#getLastExpansionTick()} so regular auto-expansion cadence stays independent.
     *
     * @param village target village record to mutate
     * @param result successful plan result
     * @param currentTick current server game tick
     * @param highPriority {@code true} for aided workplace priority insertion
     * @return {@code true} if committed, {@code false} if {@code result} was unsuccessful
     */
    public boolean commitPlanWithPriority(
            VillageRecord village, PlanResult result, long currentTick, boolean highPriority) {
        Objects.requireNonNull(village, "village");
        Objects.requireNonNull(result, "result");
        if (!result.success() || result.job() == null || result.reservedZone() == null) {
            return false;
        }
        if (!village.getOccupiedZones().contains(result.reservedZone())) {
            village.addOccupiedZone(result.reservedZone());
        }
        if (result.lc2PadPos() != null) {
            village.addReservedTreraPad(result.lc2PadPos());
        }
        village.planning().commit(result.job());
        village.enqueueConstructionWithPriority(result.job(), highPriority);
        if (!highPriority) {
            village.setLastExpansionTick(currentTick);
        }
        return true;
    }

    /**
     * Recommends the next {@link ProjectType} for a village based on its level, current population
     * vs cap from {@link VillageLevelTable#active()}, and previously built projects.
     *
     * @param village target village record
     * @param hasNearbyWater whether a waterfront site is known to be near the village
     * @return recommended project type
     */
    public ProjectType selectNextProjectType(VillageRecord village, boolean hasNearbyWater) {
        return selectNextProjectType(village, hasNearbyWater, VillageLevelTable.active());
    }

    /**
     * Recommends the next {@link ProjectType} for a village consuming an explicit
     * {@link VillageLevelTable} (defaults to {@link VillageLevelTable#active()} if null).
     *
     * @param village target village record
     * @param hasNearbyWater whether a waterfront site is known to be near the village
     * @param levelTable active village level progression table
     * @return recommended project type
     */
    public ProjectType selectNextProjectType(
            VillageRecord village, boolean hasNearbyWater, VillageLevelTable levelTable) {
        Objects.requireNonNull(village, "village");
        VillageLevelTable table = levelTable == null ? VillageLevelTable.active() : levelTable;
        int level = village.getLevel();
        int popCap = table.getSpecClamped(level).maxPopulationCap();
        int occupiedCount = village.getOccupiedZones().size();

        // Early priority: grow housing whenever population has room to grow
        if (village.getPopulation() < popCap) {
            int cycle = occupiedCount % 4;
            if (cycle == 0 || cycle == 2) {
                if (level >= ProjectType.MULTI_STORY_TOWNHOUSE.minVillageLevel()) {
                    return ProjectType.MULTI_STORY_TOWNHOUSE;
                }
                if (level >= ProjectType.MEDIUM_RESIDENCE.minVillageLevel()) {
                    return ProjectType.MEDIUM_RESIDENCE;
                }
                return ProjectType.SMALL_COTTAGE;
            }
        }

        // LC2 logistics pads once unlocked and none reserved yet
        if (village.getReservedTreraPads().isEmpty()) {
            if (hasNearbyWater && level >= ProjectType.TRERA_WATERFRONT_PIER.minVillageLevel()) {
                return ProjectType.TRERA_WATERFRONT_PIER;
            }
            if (level >= ProjectType.TRERA_HELIPAD_PLAZA.minVillageLevel()) {
                return ProjectType.TRERA_HELIPAD_PLAZA;
            }
        }

        // Balanced civic & agrarian mix
        return switch (occupiedCount % 5) {
            case 0 -> ProjectType.ROAD_AND_LAMPS;
            case 1 -> ProjectType.CROP_FARM;
            case 2 -> level >= ProjectType.ANIMAL_RANCH.minVillageLevel()
                    ? ProjectType.ANIMAL_RANCH
                    : ProjectType.CROP_FARM;
            case 3 -> level >= ProjectType.TRERA_HELIPAD_PLAZA.minVillageLevel()
                    ? ProjectType.TRERA_HELIPAD_PLAZA
                    : ProjectType.SMALL_COTTAGE;
            default -> level >= ProjectType.MEDIUM_RESIDENCE.minVillageLevel()
                    ? ProjectType.MEDIUM_RESIDENCE
                    : ProjectType.SMALL_COTTAGE;
        };
    }

    private Optional<PlanResult> evaluateCandidate(
            VillageRecord village,
            StructureBlueprint bp,
            int originX,
            int originZ,
            TerrainProbe probe,
            List<Aabb3i> blockedZones,
            Set<BlockPos3i> queuedBlockCoords,
            String jobId,
            ExpansionSurvey routes, SiteSearch search) {
        int w = bp.width();
        int h = bp.height();
        int d = bp.depth();
        int maxX = originX + w - 1;
        int maxZ = originZ + d - 1;

        // 1. Fast horizontal overlap check against Hub core, reserved LC2 pads, and all occupied zones (+2 clearance!)
        Aabb3i prelimHorizBox = new Aabb3i(originX, 0, originZ, maxX, 0, maxZ);
        Aabb3i paddedHorizBox = prelimHorizBox.padHorizontal(CLEARANCE_PADDING);

        Aabb3i hubCoreBox = Aabb3i.singleBlock(village.getHubPos()).padHorizontal(HUB_CORE_CLEARANCE);
        search.reject("reserved",prelimHorizBox.center());
        if (paddedHorizBox.intersectsHorizontal(hubCoreBox)) {
            return Optional.empty();
        }
        for (Aabb3i zone : blockedZones) {
            if (paddedHorizBox.intersectsHorizontal(zone)) {
                return Optional.empty();
            }
        }
        for (BlockPos3i pad : village.getReservedTreraPads()) {
            Aabb3i padClearance = Aabb3i.singleBlock(pad).padHorizontal(LC2_PAD_CLEARANCE);
            if (paddedHorizBox.intersectsHorizontal(padClearance)) {
                return Optional.empty();
            }
        }

        search.reject("terrain",prelimHorizBox.center());
        // 2. Terrain elevation, foundation, and special waterfront/sky rules
        boolean isPier = bp.policy().requiresWaterEdge();
        int[][] surfaceYs = routes == null ? new int[w][d] : null;
        boolean[][] isWater = routes == null ? new boolean[w][d] : null;
        int originY;
        int foundationY = 0;
        if (routes != null) {
            ExpansionSurvey.Site site = routes.drySite(prelimHorizBox);
            if (site == null) return Optional.empty();
            originY = site.high() + 1;
            foundationY = site.low() + 1;
            if (!routes.clear(paddedHorizBox, prelimHorizBox, site.low(), originY + h)) return Optional.empty();
        } else {

            // A footprint may cross a chunk corner. Verify both the floor and its clearance halo
            // before asking a probe for heights, including the shore just beyond a pier.
            if (!probe.isLoaded(originX, hubCoreBox.minY(), originZ)
                    || !probe.isLoaded(maxX, hubCoreBox.minY(), maxZ)) return Optional.empty();
            for (int x = paddedHorizBox.minX(); x <= paddedHorizBox.maxX(); x++) {
                for (int z = paddedHorizBox.minZ(); z <= paddedHorizBox.maxZ(); z++) {
                    if (!probe.isLoaded(x, hubCoreBox.minY(), z)) return Optional.empty();
                }
            }

            int minGroundY;

            if (isPier) {
                PierFit pierFit = evaluatePierTerrain(bp, originX, originZ, probe, surfaceYs, isWater);
                if (pierFit == null) {
                    return Optional.empty();
                }
                originY = pierFit.originY;
                minGroundY = pierFit.minGroundY;
            } else {
                int minY = Integer.MAX_VALUE;
                int maxY = Integer.MIN_VALUE;
                for (int dx = 0; dx < w; dx++) {
                    int wx = originX + dx;
                    for (int dz = 0; dz < d; dz++) {
                        int wz = originZ + dz;
                        if (probe.isWaterSurface(wx, wz)) {
                            return Optional.empty();
                        }
                        int sy = probe.getSurfaceY(wx, wz);
                        if (!probe.isSolidFoundation(wx, sy, wz) || probe.isProtectedOrOccupied(wx, sy, wz)) {
                            return Optional.empty();
                        }
                        surfaceYs[dx][dz] = sy;
                        if (sy < minY) {
                            minY = sy;
                        }
                        if (sy > maxY) {
                            maxY = sy;
                        }
                        if (maxY - minY > MAX_ELEVATION_DELTA) return Optional.empty();
                    }
                }
                originY = maxY + 1;
                minGroundY = minY;
            }

            // 3. Strict protection & natural-only clearance across padded footprint + interior
            int scanMaxY = originY + h;
            for (int wx = originX - CLEARANCE_PADDING; wx <= maxX + CLEARANCE_PADDING; wx++) {
                for (int wz = originZ - CLEARANCE_PADDING; wz <= maxZ + CLEARANCE_PADDING; wz++) {
                    boolean insideFootprint = wx >= originX && wx <= maxX && wz >= originZ && wz <= maxZ;
                    boolean waterCol = insideFootprint
                            ? isWater[wx - originX][wz - originZ]
                            : probe.isWaterSurface(wx, wz);
                    int colSurfaceY = insideFootprint
                            ? surfaceYs[wx - originX][wz - originZ]
                            : probe.getSurfaceY(wx, wz);

                    // For water columns (allowed in pier water zone or outer margin), check strictly above water surface;
                    // for land columns, check from ground surface upward so buried pipes/cables/floors are never touched!
                    if (!waterCol && Math.abs((long) colSurfaceY - minGroundY) > MAX_FOUNDATION_PILLAR_DEPTH) {
                        return Optional.empty();
                    }
                    int scanStartY = waterCol ? colSurfaceY + 1 : Math.min(colSurfaceY, minGroundY);
                    for (int y = scanStartY; y <= scanMaxY; y++) {
                        if (probe.isProtectedOrOccupied(wx, y, wz)) {
                            return Optional.empty();
                        }
                        if (insideFootprint && y >= originY && y < originY + h) {
                            if (!probe.isNaturalReplaceable(wx, y, wz)) {
                                return Optional.empty();
                            }
                        }
                        if (insideFootprint && !waterCol && y > colSurfaceY && y < originY) {
                            // Slope foundation fill zone must only displace natural clutter
                            if (!probe.isNaturalReplaceable(wx, y, wz)) {
                                return Optional.empty();
                            }
                        }
                    }
                }
            }
        }

        // 4. Open-sky clearance for LC2 logistics pads (helipad & pier deck)
        if (bp.policy().requiresOpenSky()) {
            int padMinX = originX + 1;
            int padMaxX = maxX - 1;
            int padMinZ = originZ + 1;
            int padMaxZ = maxZ - 1;
            for (int wx = padMinX; wx <= padMaxX; wx++) {
                for (int wz = padMinZ; wz <= padMaxZ; wz++) {
                    if (!probe.isSkyClear(wx, originY + 1, wz)) {
                        return Optional.empty();
                    }
                }
            }
        }

        // Resolve once for both the beacon and the persisted job, after cheap terrain rejection.
        bp = bp.forSite(originX + w / 2, originZ + d / 2);

        // 5. Assemble complete bottom-up placements: foundation pillars + blueprint + connecting road spur
        BlockPos3i origin = new BlockPos3i(originX, originY, originZ);
        BiomePalette palette = village.palette();
        Map<BlockPos3i, String> placementMap = new LinkedHashMap<>();

        // Reject an unreachable entrance before materializing hundreds of blueprint cells.
        if (!addEntrance(bp, origin, probe, blockedZones, queuedBlockCoords,
                palette, placementMap, prelimHorizBox, routes)) {
            search.reject("route",origin);
            return Optional.empty();
        }
        if (routes != null) routes.connect(placementMap, blockedZones);

        // Only inspect entities after the much cheaper site and access tests. Check the
        // entire building in one spatial query, including its empty rooms. At this point the
        // placement map contains only the external stairway and its supporting columns.
        if (routes != null) {
            Aabb3i volume = new Aabb3i(originX, foundationY, originZ, maxX, originY + h - 1, maxZ);
            if (probe.hasBlockingEntity(volume)) {
                search.reject("entity",origin);
                return Optional.empty();
            }
            for (BlockPos3i step : placementMap.keySet()) {
                if (probe.hasBlockingEntity(step.x(), step.y(), step.z())) return Optional.empty();
            }
        }

        // 5a. Every dry floor column reaches solid ground. A pier requires solid anchors
        // beneath every post and uses waterlogged piles in natural source blocks.
        if (!addFoundations(bp, origin, surfaceYs, isWater, probe, palette, placementMap, routes)) {
            return Optional.empty();
        }
        int lowestPlacedY = originY;

        // 5b. Blueprint blocks (override any pillar/spur overlap)
        for (BlockPlacement rel : bp.placements()) {
            BlockPos3i wp = origin.offset(rel.dx(), rel.dy(), rel.dz());
            placementMap.put(wp, rel.blockStateSpec());
        }

        // Build final bottom-up sorted placement list
        List<WorldBlockPlacement> worldPlacements = new ArrayList<>(placementMap.size());
        for (Map.Entry<BlockPos3i, String> e : placementMap.entrySet()) {
            if (queuedBlockCoords.contains(e.getKey())) return Optional.empty();
            if (probe instanceof SiteTerrain site && !site.allowed(e.getKey())) {
                search.reject("protected",e.getKey());
                return Optional.empty();
            }
            if (prelimHorizBox.containsHorizontal(e.getKey().x(),e.getKey().z()))
                lowestPlacedY = Math.min(lowestPlacedY, e.getKey().y());
            worldPlacements.add(new WorldBlockPlacement(e.getKey(), e.getValue()));
        }
        worldPlacements.sort(WorldBlockPlacement.BOTTOM_UP_ORDER);

        // Translate spawn markers and locate any LC2 pad reservation anchor
        List<SpawnMarker.WorldSpawnMarker> worldMarkers = new ArrayList<>(bp.spawnMarkers().size());
        BlockPos3i lc2PadPos = null;
        for (SpawnMarker marker : bp.spawnMarkers()) {
            SpawnMarker.WorldSpawnMarker wm = marker.toWorld(origin);
            worldMarkers.add(wm);
            if (wm.kind() == SpawnMarker.MarkerKind.TRERA_PORT_PAD
                    || wm.kind() == SpawnMarker.MarkerKind.TRERA_HELIPAD_CENTER) {
                lc2PadPos = wm.pos();
            }
        }

        Aabb3i reservedZone = new Aabb3i(
                originX,
                Math.min(lowestPlacedY, originY),
                originZ,
                maxX,
                originY + h - 1,
                maxZ);

        ConstructionJob job = new ConstructionJob(
                jobId,
                bp.projectType(),
                bp.biomeStyle(),
                bp.facing(),
                origin,
                reservedZone,
                worldPlacements,
                worldMarkers).withRegistryIds(bp.policy().id(), village.getBiomeStyleId());

        // Verify the very same supported landing, indoor aisle and spawn cells that will be
        // checked again when work starts, including player obstructions in an empty doorway.
        if (routes != null && !ConstructionSafety.siteReady(job, probe)) return Optional.empty();
        if (probe instanceof SiteTerrain site && !site.prepare(job,false)) {
            search.reject("trees",origin);
            return Optional.empty();
        }
        return Optional.of(PlanResult.ok(job, reservedZone, lc2PadPos, bp.facing()));
    }

    private PierFit evaluatePierTerrain(
            StructureBlueprint bp,
            int originX,
            int originZ,
            TerrainProbe probe,
            int[][] surfaceYs,
            boolean[][] isWater) {
        int w = bp.width();
        int d = bp.depth();
        int shoreMinY = Integer.MAX_VALUE;
        int shoreMaxY = Integer.MIN_VALUE;
        int waterMaxY = Integer.MIN_VALUE;
        int dryCount = 0;
        int waterCount = 0;

        for (int dx = 0; dx < w; dx++) {
            int wx = originX + dx;
            for (int dz = 0; dz < d; dz++) {
                int wz = originZ + dz;
                boolean water = probe.isWaterSurface(wx, wz);
                int sy = probe.getSurfaceY(wx, wz);
                isWater[dx][dz] = water;
                surfaceYs[dx][dz] = sy;
                if (water) {
                    waterCount++;
                    if (sy > waterMaxY) {
                        waterMaxY = sy;
                    }
                } else {
                    if (!probe.isSolidFoundation(wx, sy, wz) || probe.isProtectedOrOccupied(wx, sy, wz)) {
                        return null;
                    }
                    dryCount++;
                    if (sy < shoreMinY) {
                        shoreMinY = sy;
                    }
                    if (sy > shoreMaxY) {
                        shoreMaxY = sy;
                    }
                }
            }
        }

        // Must bridge shore and water
        if (dryCount == 0 || waterCount == 0) {
            return null;
        }
        // Shore abutment edge (containing roadAttach) must be dry solid land; opposite dock edge must be water!
        if (!checkPierShoreAndWaterEdges(bp, isWater, originX, originZ, probe)) {
            return null;
        }
        if (shoreMaxY - shoreMinY > MAX_ELEVATION_DELTA) {
            return null;
        }
        if (shoreMaxY - waterMaxY > 3 || waterMaxY - shoreMinY > 2) {
            return null;
        }
        int originY = Math.max(shoreMaxY, waterMaxY) + 1;
        return new PierFit(originY, Math.min(shoreMinY, waterMaxY));
    }

    private boolean checkPierShoreAndWaterEdges(
            StructureBlueprint bp, boolean[][] isWater, int originX, int originZ, TerrainProbe probe) {
        int w = bp.width();
        int d = bp.depth();
        int ax = bp.roadAttachDx();
        int az = bp.roadAttachDz();

        if (az == 0) {
            // Shore at dz=0, water edge at dz=d-1 extending +Z
            for (int x = 0; x < w; x++) {
                if (isWater[x][0] || !isWater[x][d - 1]) {
                    return false;
                }
            }
            return probe.isWaterSurface(originX + w / 2, originZ + d);
        }
        if (az == d - 1) {
            // Shore at dz=d-1, water edge at dz=0 extending -Z
            for (int x = 0; x < w; x++) {
                if (isWater[x][d - 1] || !isWater[x][0]) {
                    return false;
                }
            }
            return probe.isWaterSurface(originX + w / 2, originZ - 1);
        }
        if (ax == 0) {
            // Shore at dx=0, water edge at dx=w-1 extending +X
            for (int z = 0; z < d; z++) {
                if (isWater[0][z] || !isWater[w - 1][z]) {
                    return false;
                }
            }
            return probe.isWaterSurface(originX + w, originZ + d / 2);
        }
        if (ax == w - 1) {
            // Shore at dx=w-1, water edge at dx=0 extending -X
            for (int z = 0; z < d; z++) {
                if (isWater[w - 1][z] || !isWater[0][z]) {
                    return false;
                }
            }
            return probe.isWaterSurface(originX - 1, originZ + d / 2);
        }
        return false;
    }

    private static boolean addFoundations(
            StructureBlueprint bp, BlockPos3i origin, int[][] surfaceYs, boolean[][] water,
            TerrainProbe probe, BiomePalette palette, Map<BlockPos3i, String> blocks, ExpansionSurvey routes) {
        int w = bp.width();
        int d = bp.depth();
        for (BlockPlacement rel : bp.placements()) {
            if (rel.dy() != 0) continue;
            int dx = rel.dx();
            int dz = rel.dz();
            int x = origin.x() + dx;
            int z = origin.z() + dz;
            int surface = routes == null ? surfaceYs[dx][dz] : routes.height(x, z);
            if (routes != null && routes.water(x,z)) {
                // A short pile on a river margin, with an actual bed under each supported tile.
                int y = floorPost(origin,probe,palette,blocks,x,z,surface);
                if (y < origin.y() - MAX_PIER_PILING_DEPTH) return false;
            } else if (water != null && water[dx][dz]) {
                boolean post = ((dx == 0 || dx == w - 1) && (dz == 0 || dz == d - 1 || dz == d / 2))
                        || ((dz == 0 || dz == d - 1) && dx == w / 2);
                if (!post) continue;
                int y = origin.y() - 1;
                for (; y >= origin.y() - MAX_PIER_PILING_DEPTH; y--) {
                    if (probe.isProtectedUnderwater(x, y, z)) return false;
                    if (probe.isSolidFoundation(x, y, z)) break;
                    boolean submerged = y <= surface;
                    if (submerged ? !probe.isNaturalWaterSource(x, y, z)
                            : !probe.isNaturalReplaceable(x, y, z)) return false;
                    blocks.put(new BlockPos3i(x, y, z), submerged
                            ? palette.fence() + "[waterlogged=true]"
                            : BiomePalette.withAxisIfSupported(palette.waterPierLog(), "y"));
                }
                if (y < origin.y() - MAX_PIER_PILING_DEPTH) return false;
            } else if (!supportColumn(blocks, probe, palette, x, z, surface, origin.y())) {
                return false;
            } else if (bp.projectType().isResidential() && bp.policy().blueprintProvider() == null
                    && origin.y() - surface > 2) {
                finishRetainingWall(bp, palette, blocks, origin, rel, surface);
            }
        }
        return true;
    }

    private static void finishRetainingWall(
            StructureBlueprint bp,
            BiomePalette palette,
            Map<BlockPos3i, String> blocks,
            BlockPos3i origin,
            BlockPlacement rel,
            int surface) {
        // Finish exposed dry foundations only after checking every support block.
        // Leave the bottom course, stair supports and submerged piles untouched.
        int insetX = Math.min(rel.dx(), bp.width() - 1 - rel.dx());
        int insetZ = Math.min(rel.dz(), bp.depth() - 1 - rel.dz());
        if (Math.min(insetX, insetZ) <= 1) {
            var top = origin.offset(rel.dx(), -1, rel.dz());
            boolean post =
                    (insetX == 1 && insetZ == 1)
                            || (insetX == 0 && insetZ == 2)
                            || (insetZ == 0 && insetX == 2);
            if (post) {
                for (var pos = top; pos.y() > surface + 1; pos = pos.below()) {
                    blocks.replace(pos, palette.log());
                }
            } else {
                String cap =
                        bp.biomeStyle() == BiomeStyle.DESERT
                                ? palette.log()
                                : VillageRoofs.beam(palette.strippedLog(), insetX < insetZ);
                blocks.replace(top, cap);
            }
        }
    }

    private static int floorPost(BlockPos3i origin, TerrainProbe probe, BiomePalette palette,
            Map<BlockPos3i,String> blocks, int x, int z, int surface) {
        for (int y=origin.y()-1; y>=origin.y()-MAX_PIER_PILING_DEPTH; y--) {
            if (!probe.isLoaded(x,y,z) || probe.isProtectedUnderwater(x,y,z)) break;
            if (probe.isSolidFoundation(x,y,z)) return y;
            if (y <= surface ? !probe.isNaturalWaterSource(x,y,z) : !probe.isNaturalReplaceable(x,y,z)) break;
            blocks.put(new BlockPos3i(x,y,z), y <= surface ? palette.fence()+"[waterlogged=true]"
                    : BiomePalette.withAxisIfSupported(palette.waterPierLog(),"y"));
        }
        return Integer.MIN_VALUE;
    }

    private static boolean supportColumn(Map<BlockPos3i, String> blocks, TerrainProbe probe,
            BiomePalette palette, int x, int z, int ground, int floor) {
        if (floor - ground > MAX_FOUNDATION_PILLAR_DEPTH + 1 || ground >= floor) return false;
        for (int y = ground + 1; y < floor; y++) {
            if (probe.isProtectedOrOccupied(x, y, z) || !probe.isNaturalReplaceable(x, y, z)) return false;
            boolean sand = probe.blockId(x,ground,z).endsWith("sand");
            String face = sand ? "minecraft:sandstone" : floor - ground >= 3 && y == floor - 1 && probe instanceof SiteTerrain site && site.grade()
                    ? palette.accentStone() : palette.baseStone();
            blocks.put(new BlockPos3i(x, y, z), face);
        }
        return true;
    }

    private static boolean addEntrance(StructureBlueprint bp, BlockPos3i origin, TerrainProbe probe,
            List<Aabb3i> zones, Set<BlockPos3i> queued, BiomePalette palette,
            Map<BlockPos3i, String> blocks, Aabb3i footprint, ExpansionSurvey routes) {
        Facing2D outward = bp.facing();
        BlockPos3i sill = origin.offset(bp.roadAttachDx(), 0, bp.roadAttachDz());
        int y = sill.y();
        int landing = 0;
        Aabb3i stairs = Aabb3i.singleBlock(sill);
        for (int n = 1; n <= MAX_ROAD_SPUR_LENGTH; n++) {
            int x = sill.x() + outward.stepX() * n;
            int z = sill.z() + outward.stepZ() * n;
            if (!probe.isLoaded(x, y, z) || isInsideAnyZone(x, z, zones)) return false;
            int ground;
            if (routes != null) {
                if (!routes.acceptsStep(x, y, z)) return false;
                ground = routes.height(x, z);
            } else {
                if (probe.isWaterSurface(x, z)) return false;
                ground = probe.getSurfaceY(x, z);
                if (ground > y || y - ground > MAX_ELEVATION_DELTA + 1
                        || !probe.isSolidFoundation(x, ground, z) || probe.isProtectedOrOccupied(x, ground, z)
                        || !probe.hasHeadroom(x, y, z)) return false;
            }
            for (int checkY = ground; checkY <= y + 2; checkY++) {
                if (queued.contains(new BlockPos3i(x, checkY, z))
                        && !(routes != null && checkY == y && ground == y && routes.sharedPath(x,z))) return false;
            }
            // The lower end of a stair also needs room for a villager's head while ascending.
            if (routes != null && n > 1 && landing == 0
                    && !probe.hasHeadroom(x, y + 1, z)) return false;
            if (ground == y) {
                if (++landing >= 2) {
                    return routes == null || routes.reaches(new BlockPos3i(x, y, z), footprint, stairs);
                }
                continue;
            }
            if (!supportColumn(blocks, probe, palette, x, z, ground, y)
                    || probe.isProtectedOrOccupied(x, y, z) || !probe.isNaturalReplaceable(x, y, z)) {
                return false;
            }
            BlockPos3i step = new BlockPos3i(x, y, z);
            stairs = stairs.union(Aabb3i.singleBlock(step));
            blocks.put(step,
                    palette.stairs() + "[facing=" + outward.opposite().serializedName() + ",half=bottom]");
            landing = 0;
            y--;
        }
        return false;
    }

    private static boolean isInsideAnyZone(int x, int z, List<Aabb3i> zones) {
        for (Aabb3i zone : zones) {
            if (zone.containsHorizontal(x, z)) {
                return true;
            }
        }
        return false;
    }

    private static Facing2D[] candidateFacings(BlockPos3i hub, int cx, int cz,
            StructureBlueprint canonical, ExpansionSurvey survey) {
        Facing2D towardHub = Facing2D.fromDelta(hub.x() - cx, hub.z() - cz);
        Facing2D[] order = {towardHub, towardHub.clockwise(), towardHub.counterClockwise(), towardHub.opposite()};
        if (survey != null) {
            // Stable partition, keeping hub-facing doors first on sites without adjoining roads.
            int roads = 0;
            for (int i = 0; i < order.length; i++) {
                Facing2D dir = order[i];
                if (!survey.facesRoad(cx, cz, dir, canonical.depth() / 2)) continue;
                System.arraycopy(order, roads, order, roads + 1, i - roads);
                order[roads++] = dir;
            }
        }
        return order;
    }

    private static int nextRadius(int current, int maxRadius) {
        if (current >= maxRadius) {
            return maxRadius + 1;
        }
        return Math.min(maxRadius, current + RING_STEP);
    }

    private record PierFit(int originY, int minGroundY) {
    }
}
