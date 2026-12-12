package com.monetera.mnera.qa;

import com.google.gson.JsonObject;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.CivicPlanner;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.SpawnMarker;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.world.LevelTerrainProbe;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Dedicated test worlds only. Exercise real paid orders on original, unflattened village terrain. */
final class NaturalVillageTrial {
    private static final UUID OWNER = new UUID(0x323412341234L, 0x9b845a3bcdefL);
    private static final int LOAD_RADIUS = 5;
    private VillageRecord village;
    private BlockPos hub;
    private FakePlayer owner;
    private int cx, cz;
    private final Map<String, ConstructionJob> finished = new HashMap<>();
    private final Map<BlockPos, String> original = new HashMap<>();
    private final Map<BlockPos, String> constructed = new HashMap<>();
    private final List<BlockPos> sentinels = new ArrayList<>();

    private static Method hook(String name, Class<?>... signature) throws NoSuchMethodException {
        Method m = MneraWorldManager.class.getDeclaredMethod(name, signature);
        m.setAccessible(true);
        return m;
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }

    JsonObject run(ServerLevel level, ServerPlayer player, String action) throws Exception {
        JsonObject out = new JsonObject();
        MoneteraSavedData data = MneraWorldManager.getData(level);
        var probe = new LevelTerrainProbe(level, data);
        if (action.startsWith("visit_")) {
            String[] parts = action.split("_");
            int x = Integer.parseInt(parts[1]), z = Integer.parseInt(parts[2]);
            if (hub != null) force(level, false);
            village = null;
            original.clear();
            constructed.clear();
            sentinels.clear();
            finished.clear();
            cx = x >> 4;
            cz = z >> 4;
            force(level, true);
            BlockPos start = new BlockPos(x, probe.getSurfaceY(x, z), z);
            hub = (BlockPos) hook("findNearbyBell", ServerLevel.class, BlockPos.class, int.class)
                    .invoke(null, level, start, 64);
            if (hub == null) {
                force(level, false);
                out.addProperty("noBell", true);
                return out;
            }
            out.addProperty("bell", hub.toShortString());
            out.addProperty("biome", MneraNative.biomeId(level, hub));
        } else if ("survey".equals(action)) {
            prepare(level, data, probe, out);
        } else if (action.startsWith("build_")) {
            var type = CivicProject.valueOf(action.substring(6, action.lastIndexOf('_')));
            var size = WorkplaceSize.valueOf(action.substring(action.lastIndexOf('_') + 1));
            build(level, data, probe, type, size, out);
        } else if (action.startsWith("view_")) {
            check(player != null, "No camera");
            ConstructionJob job = finished.get(action.substring(5));
            camera(level, player, job);
        } else if ("audit".equals(action)) {
            int conflicts = 0, missing = 0;
            Map<String, Integer> terrainChanges = new java.util.TreeMap<>();
            for (var entry : original.entrySet()) {
                String current = MneraNative.blockId(level.getBlockState(entry.getKey()));
                if (entry.getValue().equals(current)) continue;
                // World generation and random ticks continue between orders. Count changes even at
                // remote control sites, but fail if work touched the sample or an adjacent cell.
                BlockPos pos = entry.getKey();
                terrainChanges.merge(entry.getValue() + " -> " + current, 1, Integer::sum);
                if (sentinels.contains(pos) || constructed.containsKey(pos)
                        || java.util.Arrays.stream(net.minecraft.core.Direction.values())
                                .anyMatch(dir -> constructed.containsKey(pos.relative(dir)))) conflicts++;
            }
            for (var entry : constructed.entrySet()) {
                if (!MneraNative.blockId(level.getBlockState(entry.getKey())).equals(entry.getValue())) missing++;
            }
            out.addProperty("protectedSamples", original.size());
            out.addProperty("observedTerrainChanges", terrainChanges.toString());
            out.addProperty("conflicts", conflicts);
            out.addProperty("placements", constructed.size());
            out.addProperty("missing", missing);
            out.addProperty("trackedPlayerBlocks", sentinels.size());
            out.addProperty("population", population(level));
            out.addProperty("jobs", finished.size());
            out.addProperty("remainingOrders", village.getAidProjects().size());
            check(conflicts == 0 && missing == 0, "Protected conflicts " + conflicts + ", missing blocks " + missing);
        } else throw new IllegalArgumentException(action);
        return out;
    }

    private void force(ServerLevel level, boolean on) {
        MneraQaChecks.setChunkRangeForced(level, cx - LOAD_RADIUS, cx + LOAD_RADIUS,
                cz - LOAD_RADIUS, cz + LOAD_RADIUS, on);
    }

    private int population(ServerLevel level) {
        return MneraNative.findVillagersInRadius(level, hub, village.effectiveVillagerScanRadius()).size();
    }

    private void prepare(ServerLevel level, MoneteraSavedData data, LevelTerrainProbe probe, JsonObject out)
            throws Exception {
        String dim = MneraNative.dimensionId(level);
        check(hub != null && level.getBlockState(hub).is(Blocks.BELL), "Expected a generated village bell");
        village = MneraWorldManager.findNearestVillage(level, hub, 2).orElseGet(() ->
                new VillageRecord(UUID.randomUUID(), dim, "Natural",
                        new BlockPos3i(hub.getX(), hub.getY(), hub.getZ()),
                        BiomeStyle.fromBiomeId(MneraNative.biomeId(level, hub))));
        village.setLevel(10);
        village.setExpansionRadiusBounds(village.getMinExpansionRadius(), VillageLevelTable.get(10).expansionRadiusMax());
        int residents = population(level);
        out.addProperty("population", residents);
        if (residents < 2) return;
        owner = MneraQaPlatform.createFakePlayer(level, OWNER, "VillageSurvey");
        owner.setPos(hub.getX() + 1, hub.getY(), hub.getZ());
        data.bank().getOrCreatePersonal(OWNER, "VillageSurvey");
        data.bank().deposit(OWNER, 250_000, level.getGameTime(), "QA");
        village.establishPartnership(OWNER, null, 2000);
        village.setPopulation(residents);
        village.setExpansionPaused(true);
        village.setHubDeployed(true);
        data.putVillage(village);
        MneraWorldManager.restoreHubBlock(level, village);
        hook("registerExistingVillageZones", ServerLevel.class, VillageRecord.class, BlockPos.class)
                .invoke(null, level, village, hub);
        hook("evaluateVillageMayorAndPop", ServerLevel.class, MoneteraSavedData.class, VillageRecord.class,
                BlockPos.class, long.class).invoke(null, level, data, village, hub, level.getGameTime());
        data.syncMacroAccountTotals();
        owner.containerMenu = new CooperationHubMenu(20, owner.getInventory(),
                (CooperationHubBlockEntity) level.getBlockEntity(hub));
        StringBuilder survey = new StringBuilder("dx,dz,groundY,top,below,nearHubLayers\n");
        int low = 9999, high = -9999, paths = 0, liquid = 0;
        for (int x = hub.getX() - 60; x <= hub.getX() + 60; x++) {
            for (int z = hub.getZ() - 60; z <= hub.getZ() + 60; z++) {
                if (!probe.isLoaded(x, hub.getY(), z)) continue;
                int y = probe.getSurfaceY(x, z);
                int dx = x - hub.getX(), dz = z - hub.getZ();
                survey.append(dx).append(',').append(dz).append(',').append(y).append(',')
                        .append(probe.blockId(x, y, z)).append(',').append(probe.blockId(x, y - 1, z)).append(',');
                if (Math.abs(dx) <= 8 && Math.abs(dz) <= 8) {
                    for (int k = -5; k <= 7; k++) {
                        survey.append(probe.blockId(x, hub.getY() + k, z).replace("minecraft:", "")).append('|');
                    }
                }
                survey.append('\n');
                if (probe.isSolidFoundation(x, y, z)) {
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                }
                if (probe.isRoadSurface(x, y, z)) {
                    paths++;
                    // Keep a real, otherwise writable path cell marked as belonging to a player.
                    if (sentinels.isEmpty() && Math.abs(x - hub.getX()) < 19 && Math.abs(z - hub.getZ()) < 19) {
                        BlockPos road = new BlockPos(x, y, z);
                        sentinels.add(road);
                        data.recordPlayerPlaced(dim, road);
                        original.put(road, probe.blockId(x, y, z));
                    }
                }
                if (probe.isWaterSurface(x, z)) liquid++;
                for (int dy = -11; dy <= 1; dy++) {
                    BlockPos pos = new BlockPos(x, y + dy, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;
                    String id = MneraNative.blockId(state);
                    if (state.hasBlockEntity() || state.is(Blocks.WATER) || id.endsWith("_door")
                            || id.endsWith("_bed") || id.endsWith("_planks") || id.endsWith("_stairs")
                            || id.endsWith("_log") || id.endsWith("_fence") || id.endsWith("_glass_pane")
                            || id.equals("minecraft:farmland")) original.put(pos, id);
                }
            }
        }
        Files.writeString(Path.of("terrain-" + village.getBiomeStyle().id() + ".csv"), survey);
        out.addProperty("groundMin", low);
        out.addProperty("groundMax", high);
        out.addProperty("waterColumns", liquid);
        out.addProperty("paths", paths);
        out.addProperty("houseZones", village.getOccupiedZones().size());
        out.addProperty("style", village.getBiomeStyle().id());
    }

    private static BlockPos at(BlockPos3i pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    private void build(ServerLevel level, MoneteraSavedData data, LevelTerrainProbe probe, CivicProject type,
            WorkplaceSize size, JsonObject out) throws Exception {
        check(village != null && village.getAidProjects().isEmpty(), "Another order is still pending");
        long balance = data.bank().getActiveBalance(OWNER);
        long treasury = village.getVillageBalance();
        long quoted = WorkplaceCatalog.quoteCostUc(type.offer(), size, data.economy().computeCpi(), MneraDataLoader.config());
        int pop = population(level);
        int staff = village.getEmploymentStats().employedCount();
        var args = new JsonObject();
        args.addProperty("professionId", type.offer().professionId());
        args.addProperty("size", size.id());
        args.addProperty("cashMode", false);
        MneraQaPlatform.clearActionBarKey(owner);
        long begin = System.nanoTime();
        MneraWorldManager.handleActionPayload(owner, level, new MneraActionPayload("HUB", hub, "START_AID", args.toString()));
        out.addProperty("previewMs", (System.nanoTime() - begin) / 1_000_000.0);
        long paid = balance - data.bank().getActiveBalance(OWNER);
        out.addProperty("paid", paid);
        if (village.getAidProjects().isEmpty()) {
            String reason = MneraQaPlatform.lastActionBarKey(owner);
            check(paid == 0 && treasury == village.getVillageBalance() && reason.equals("status.mnera.aid.no_site"),
                    "Order rejected unexpectedly: " + reason + ", paid " + paid);
            out.addProperty("status", "no_site");
            return;
        }
        AidConstructionProject order = village.getAidProjects().get(0);
        check(quoted == paid && paid > 0 && treasury == village.getVillageBalance(), "Incorrect booking");
        if (type == CivicProject.TOWNHOUSE && Boolean.getBoolean("mnera.qa.obstruct")) {
            // Place a chest after payment, using actual survival placement in the reserved footprint.
            // Only select an air cell sitting directly on natural soil. Do not prepare or clear the site.
            var preview = CivicPlanner.planAid(new ExpansionPlanner(), village, type.offer(), size, probe,
                    "preview", order.reservedZone());
            check(preview.success(), "Could not reproduce paid reservation");
            BlockPos chest = preview.job().getPlacements().stream().map(wp -> at(wp.pos()))
                    .filter(p -> level.getBlockState(p).isAir() && level.getBlockState(p.below()).is(Blocks.GRASS_BLOCK))
                    .filter(p -> preview.job().getBoundingBox().containsHorizontal(p.getX(), p.getZ()))
                    .findFirst().orElseThrow();
            MneraQaChecks.survivalPlace(level, owner, "minecraft:chest", chest);
            owner.setPos(hub.getX() + 1, hub.getY(), hub.getZ());
            data.recordPlayerPlaced(MneraNative.dimensionId(level), chest);
            original.put(chest, "minecraft:chest");
            sentinels.add(chest);
            out.addProperty("obstruction", chest.toShortString());
        }
        village.updateAidProject(order.advanceGathering(order.requiredTicks()));
        hook("tickVillageAidProjects", ServerLevel.class, MoneteraSavedData.class, MneraConfig.class,
                VillageRecord.class, long.class).invoke(null, level, data, MneraDataLoader.config(), village, level.getGameTime());
        ConstructionJob job = village.getConstructionQueue().stream().findFirst().orElseThrow();
        if (out.has("obstruction")) {
            check(!job.getBoundingBox().equals(order.reservedZone()), "Should have re-sited the house");
            out.addProperty("moved", true);
        }
        Method tick = hook("tickVillageConstruction", ServerLevel.class, MoneteraSavedData.class, VillageRecord.class);
        int supports = 0;
        for (var target : job.getPlacements()) {
            var p = target.pos();
            check(!data.isPlayerPlaced(MneraNative.dimensionId(level), p.x(), p.y(), p.z())
                    && !original.containsKey(at(p)) && !constructed.containsKey(at(p)), "Conflict " + p);
            if (type.isBuilding() && p.y() < job.getOrigin().y()) supports++;
        }
        // Accelerate only time between batches. Placement and completion run the production methods.
        int budget = (job.getTotalBlocks() + 1) * job.getTicksPerStep() + 20;
        while (!job.isBlocked() && !job.isCompleted() && budget-- > 0) {
            tick.invoke(null, level, data, village);
        }
        if (!job.isCompleted()) {
            var next = job.getPlacements().get(job.getNextIndex());
            throw new AssertionError(type + " blocked at " + job.getPlacedCount() + "/" + job.getTotalBlocks()
                    + " next=" + next + " found=" + level.getBlockState(at(next.pos()))
                    + " entity=" + probe.hasBlockingEntity(next.pos().x(), next.pos().y(), next.pos().z()));
        }
        long share = village.getVillageBalance() - treasury;
        check(share == VillageRecord.aidTreasuryShare(paid) && village.getAidProjects().isEmpty(),
                "Aid treasury mismatch " + share + " on " + paid);
        int beds = 0, doors = 0, lamps = 0;
        for (var target : job.getPlacements()) {
            BlockPos pos = at(target.pos());
            BlockState state = level.getBlockState(pos);
            check(MneraNative.blockId(state).equals(target.blockId()), "Material mismatch " + target);
            if (target.blockId().endsWith("_door") || target.blockId().endsWith("_bed")
                    || target.blockId().endsWith("lantern")) {
                check(state.canSurvive(level, pos), "Unstable " + target);
            }
            if (target.blockId().endsWith("_door")) doors++;
            if (target.blockId().endsWith("_bed")) beds++;
            if (target.blockId().equals("minecraft:sea_lantern")) lamps++;
            if (type.isBuilding() && pos.getY() <= job.getOrigin().y()) {
                check(!level.getBlockState(pos.below()).isAir()
                        && level.getBlockState(pos.below()).getFluidState().isEmpty(), "No support " + pos);
            }
            constructed.put(pos, target.blockId());
        }
        long jobs = job.getSpawnMarkers().stream().filter(m -> m.kind() == SpawnMarker.MarkerKind.WORKSTATION).count();
        int entered = population(level) - pop;
        if (type.isBuilding()) {
            check(doors == (type == CivicProject.VILLA ? 4 : 2), "Missing entrance or balcony door");
            check(beds / 2 + jobs == type.units(size), "Bed/workstation count");
            check(entered == Math.min(beds / 2, Math.max(0, VillageLevelTable.get(village.getLevel()).maxPopulationCap() - pop)), "Unexpected arrivals " + entered + " at " + pop);
            for (var target : job.getPlacements()) {
                if (!target.blockStateSpec().contains("half=lower") || !target.blockId().endsWith("_door")) continue;
                if (target.pos().y() == job.getOrigin().y() + 1) {
                    Facing2D facing = job.getFacing();
                    BlockPos3i outside = target.pos().offset(facing, type == CivicProject.VILLA ? 2 : 1).below();
                    int flat = 0;
                    for (int n = 1; n <= ExpansionPlanner.MAX_ROAD_SPUR_LENGTH && flat < 2; n++) {
                        outside = outside.offset(facing, 1);
                        if (probe.blockId(outside.x(), outside.y(), outside.z()).endsWith("_stairs")) {
                            outside = outside.below();
                            flat = 0;
                        } else flat++;
                    }
                    var entry = target.pos().offset(facing.opposite(), 1);
                    boolean accessible = MneraQaPlatform.canEnterBuilding(level, at(outside.above()), at(entry));
                    out.addProperty("entrancePath", accessible);
                    check(accessible, "Villager cannot reach " + type + " from " + outside.above() + " to " + entry);
                    int destinations = 0;
                    for (var marker : job.getSpawnMarkers()) {
                        BlockPos3i goal = marker.pos();
                        if (marker.kind() == SpawnMarker.MarkerKind.WORKSTATION) {
                            boolean found = false;
                            for (Facing2D dir : Facing2D.values()) {
                                BlockPos3i approach = goal.offset(dir, 1);
                                if (probe.hasHeadroom(approach.x(), approach.y() - 1, approach.z())
                                        && probe.isWalkableSurface(approach.x(), approach.y() - 1, approach.z())
                                        && MneraQaPlatform.canEnterBuilding(level, at(entry), at(approach))) {
                                    found = true;
                                    break;
                                }
                            }
                            check(found, "Unreachable workstation " + goal + " at " + type);
                        } else {
                            check(MneraQaPlatform.canEnterBuilding(level, at(entry), at(goal)),
                                    "Unreachable bedroom " + goal + " at " + type);
                        }
                        destinations++;
                    }
                    out.addProperty("reachableDestinations", destinations);
                }
                for (int n : new int[] {-1, 1}) {
                    var p = target.pos().offset(job.getFacing(), n);
                    check(probe.hasHeadroom(p.x(), p.y() - 1, p.z())
                            && probe.isWalkableSurface(p.x(), p.y() - 1, p.z()), "Obstructed entrance " + p);
                }
            }
        } else if (type == CivicProject.STREETLIGHTS) {
            check(lamps == type.units(size), "Wrong number of lamps");
        } else {
            check(job.getPlacedCount() == type.units(size), "Wrong number of road cells");
        }
        finished.put(type.name(), job);
        out.addProperty("status", "complete");
        out.addProperty("bounds", job.getBoundingBox().toString());
        out.addProperty("facing", job.getFacing().name());
        out.addProperty("origin", at(job.getOrigin()).toShortString());
        out.addProperty("blocks", job.getPlacedCount());
        out.addProperty("belowFloor", supports);
        out.addProperty("beds", beds / 2);
        out.addProperty("populationBefore", pop);
        out.addProperty("arrivals", entered);
        out.addProperty("stations", jobs);
        out.addProperty("employmentChange", village.getEmploymentStats().employedCount() - staff);
        out.addProperty("lamps", lamps);
        out.addProperty("treasuryCredit", share);
    }

    private void camera(ServerLevel level, ServerPlayer player, ConstructionJob job) {
        Aabb3i box = job.getBoundingBox();
        Facing2D face = job.getFacing();
        double distance = Math.max(box.sizeX(), box.sizeZ()) * 1.15 + 6.0;
        if (job.getSpawnMarkers().isEmpty()) {
            var sample = job.getPlacements();
            // Aim at an actual patch of work even when a bend leaves the box centre off the road.
            var centre = sample.stream().max(java.util.Comparator.comparingLong(a -> sample.stream().filter(b ->
                    b.pos().horizontalDistanceSq(a.pos()) < 45).count())).orElseThrow().pos();
            boolean longX = box.sizeX() > box.sizeZ();
            double offsetX = longX ? 5 : 10;
            double offsetZ = longX ? 10 : 5;
            double above = 9;
            MneraQaPlatform.teleportPlayer(player, level, centre.x() + .5 + offsetX, centre.y() + above,
                    centre.z() + .5 + offsetZ, (float) Math.toDegrees(Math.atan2(offsetX, -offsetZ)), 39F);
            return;
        }
        double dx = distance * (face.stepX() + face.clockwise().stepX() * .53);
        double dz = distance * (face.stepZ() + face.clockwise().stepZ() * .53);
        double dy = distance * .42;
        double y = box.minY() + box.sizeY() * .39;
        MneraQaPlatform.teleportPlayer(player, level, box.center().x() + .5 + dx, y + dy - 1.6,
                box.center().z() + .5 + dz, (float) Math.toDegrees(Math.atan2(dx, -dz)),
                (float) Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }
}
