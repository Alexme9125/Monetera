package com.monetera.mnera.qa;

import com.google.gson.JsonObject;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.CivicPlanner;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.SpawnMarker;
import com.monetera.mnera.village.StructureBlueprint;
import com.monetera.mnera.village.VillageArchitectureCatalog;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.world.LevelTerrainProbe;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
        if (action.startsWith("move_")) {
            moveTrial(level,player,action,data,probe,out);
        } else if (action.startsWith("visit_")) {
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
        } else if (action.startsWith("destination_")) {
            check(village.inTransit(), "Not in transit");
            String[] part = action.split("_");
            force(level, false);
            cx = Integer.parseInt(part[1]);
            cz = Integer.parseInt(part[2]);
            force(level, true);
        } else if (action.equals("rebuild")) {
            resettle(level, player, probe, out);
        } else if (action.equals("census") || action.equals("depart")) {
            village.setLevel(5);
            village.setExpansionRadiusBounds(10, 48);
            var beacon = com.monetera.mnera.MneraRegistries.MOVE_BEACON.get();
            BlockPos site = null;
            for (BlockPos p : BlockPos.betweenClosed(hub.offset(-6, -4, -6), hub.offset(6, 4, 6))) {
                if (p.distSqr(hub) <= 64
                        && level.getBlockState(p).isAir()
                        && !level.getBlockState(p.below()).isAir()
                        && level.getBlockState(p.above()).isAir()) {
                    site = p.immutable();
                    break;
                }
            }
            check(site != null, "Missing survey site");
            level.setBlockAndUpdate(site, beacon.defaultBlockState());
            owner.setPos(site.getX() + 1.5, site.getY(), site.getZ() + .5);
            long started = System.nanoTime();
            out = useMovePost(level, site, false);
            out.addProperty("ms", (System.nanoTime() - started) / 1000000.0);
            String row = out.toString();
            check(
                    out.has("buildings") && out.get("buildings").getAsInt() > 0,
                    "No functional buildings: " + row);
            check(
                    out.get("people").getAsInt()
                            == MneraNative.findVillagersInRadius(level, hub, 60).size(),
                    "Incomplete population " + row);
            check(!village.inTransit() && village.isHubDeployed(), "Preview changed village");
            if (action.equals("depart")) {
                var materials =
                        List.of("oak_log", "oak_planks", "cobblestone", "glass_pane", "white_wool");
                for (int i = 0; i < materials.size(); i++) {
                    int count =
                            out.getAsJsonArray("need").get(i).getAsInt()
                                    - out.getAsJsonArray("recovered").get(i).getAsInt();
                    if (count > 0)
                        check(
                                village.getStorage()
                                                .insertExternal(
                                                        "minecraft:" + materials.get(i), count, "")
                                        == 0,
                                "Not enough inbound slots");
                }
                // Compare actual doors and every loaded container with the issued list.
                var anchors = new HashMap<BlockPos, Boolean>();
                var containers =
                        new HashMap<BlockPos, net.minecraft.world.level.block.entity.BlockEntity>();
                for (var entry : out.getAsJsonArray("oldSites")) {
                    var siteRow = entry.getAsJsonArray();
                    var door =
                            new BlockPos(
                                    siteRow.get(0).getAsInt(),
                                    siteRow.get(1).getAsInt(),
                                    siteRow.get(2).getAsInt());
                    check(
                            level.getBlockState(door).getBlock()
                                    instanceof net.minecraft.world.level.block.DoorBlock,
                            "Not a door " + door);
                    anchors.put(door, siteRow.get(4).getAsString().equals("DISMANTLE"));
                }
                for (int x = cx - 4; x <= cx + 4; x++)
                    for (int z = cz - 4; z <= cz + 4; z++) {
                        var chunk = level.getChunkSource().getChunkNow(x, z);
                        if (chunk == null) continue;
                        for (var item : chunk.getBlockEntities().entrySet()) {
                            if (item.getValue() instanceof net.minecraft.world.Container
                                    && !item.getKey().equals(hub))
                                containers.put(item.getKey(), item.getValue());
                        }
                    }
                var paid = useMovePost(level, site, true);
                for (var d : anchors.entrySet())
                    check(
                            level.getBlockState(d.getKey()).isAir() == d.getValue(),
                            "Door disagrees with preview " + d);
                for (var c : containers.entrySet())
                    check(
                            level.getBlockEntity(c.getKey()) == c.getValue(),
                            "Container lost or replaced: " + c.getKey());
                out.addProperty("containers", containers.size());
                out.addProperty("doors", anchors.size());
                check(
                        "packed".equals(paid.get("reason").getAsString())
                                && village.inTransit()
                                && population(level) == 0,
                        "Failed to pack " + paid);
                check(
                        out.get("balance").getAsLong() - out.get("fee").getAsLong()
                                == data.bank().getPersonal(OWNER).orElseThrow().balance(),
                        "Fee mismatch");
                check(
                        village.getStorage()
                                        .getTotalItemCount(
                                                com.monetera.mnera.village.CooperationHubStorage
                                                        .Zone.INBOUND)
                                == 0,
                        "Incorrect salvage credit");
                out.addProperty("packed", true);
                if (player != null)
                    MneraQaPlatform.teleportPlayer(
                            player,
                            level,
                            hub.getX() + 34.5,
                            hub.getY() + 43,
                            hub.getZ() + 46.5,
                            144f,
                            37f);
            } else level.removeBlock(site, false);
        } else if (action.startsWith("street_")) {
            street(level, data, probe, BiomeStyle.valueOf(action.substring(7)), out);
        } else if (action.startsWith("home_")) {
            String key = action.substring(5);
            house(level, data, probe, village, ProjectType.valueOf(key), key, null, out);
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
        if (Boolean.getBoolean("mnera.qa.siteWork")) {
            for (int flag : new int[]{1,2}) {
                var rules = village.planning();
                String cmd = "switch/"+rules.snapshot(village,OWNER,true).get("revision")+"/"+flag;
                check(com.monetera.mnera.village.SurveyDesk.action(village,OWNER,cmd,probe,
                        MneraDataLoader.workplaceCatalog(),MneraNative::blockExists,level.getGameTime(),false),
                        "Could not enable optional site work");
            }
            out.addProperty("siteWork",true);
        }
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
            // A desert may have no grass. Use any actual bearing surface and let vanilla
            // replace a snow layer or incidental vegetation during the placement, if needed.
            var preview = CivicPlanner.planAid(new ExpansionPlanner(), village, type.offer(), size, probe,
                    "preview", order.reservedZone());
            check(preview.success(), "Could not reproduce paid reservation");
            BlockPos chest = preview.job().getPlacements().stream().map(wp -> at(wp.pos()))
                    .filter(p -> probe.isSolidFoundation(p.getX(),p.getY()-1,p.getZ()))
                    .filter(p -> probe.isNaturalReplaceable(p.getX(),p.getY(),p.getZ())
                            && (level.getBlockState(p).isAir() || level.getBlockState(p).canBeReplaced()))
                    .sorted(java.util.Comparator.comparingInt(p -> level.getBlockState(p).isAir() ? 0 : 1))
                    .filter(p -> preview.job().getBoundingBox().containsHorizontal(p.getX(), p.getZ()))
                    .findFirst().orElseThrow(() -> new AssertionError("No free supported cell in " + order.reservedZone()));
            var stack = new net.minecraft.world.item.ItemStack(Blocks.CHEST);
            owner.setPos(chest.getX()+2.5,chest.getY(),chest.getZ()+.5);
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            owner.setItemInHand(hand, stack);
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atBottomCenterOf(chest),
                    net.minecraft.core.Direction.UP,chest.below(),false);
            var result = owner.gameMode.useItemOn(owner,level,stack,hand,hit);
            check(result.consumesAction() && level.getBlockState(chest).is(Blocks.CHEST),
                    "Survival chest placement failed at "+chest);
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
        if (Boolean.getBoolean("mnera.qa.siteWork") && type.isBuilding()) {
            var site = village.planning().terrain(village,probe);
            var area = job.getBoundingBox();
            int trees=0, water=0;
            for (var p : new java.util.ArrayList<>(original.keySet())) {
                if (sentinels.contains(p) || !area.containsHorizontal(p.getX(),p.getZ())
                        || data.isPlayerPlaced(MneraNative.dimensionId(level),p.getX(),p.getY(),p.getZ())) continue;
                if (original.get(p).endsWith("_log") && site.isNaturalReplaceable(p.getX(),p.getY(),p.getZ())) {
                    original.remove(p);
                    trees++;
                } else if (original.get(p).equals("minecraft:water") && job.getPlacements().stream()
                        .anyMatch(b->at(b.pos()).equals(p) && b.blockStateSpec().endsWith("[waterlogged=true]"))) {
                    original.remove(p);
                    water++;
                }
            }
            out.addProperty("permittedLogCells",trees);
            out.addProperty("waterloggedPiles",water);
        }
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
                var support=level.getBlockState(pos.below());
                check(!support.isAir() && (support.getFluidState().isEmpty() ||
                        (MneraNative.blockId(support).endsWith("_fence") && job.getPlacements().stream()
                                .anyMatch(b->at(b.pos()).equals(pos.below()) && b.blockStateSpec().endsWith("[waterlogged=true]")))),
                        "No support " + pos);
            }
            constructed.put(pos, target.blockId());
        }
        long jobs = job.getSpawnMarkers().stream().filter(m -> m.kind() == SpawnMarker.MarkerKind.WORKSTATION).count();
        int entered = population(level) - pop;
        if (type.isBuilding()) {
            check(doors == (type == CivicProject.VILLA ? 4 : 2), "Missing entrance or balcony door");
            check(beds / 2 + jobs == type.units(size), "Bed/workstation count");
            if (entered != Math.min(beds / 2, Math.max(0, VillageLevelTable.get(village.getLevel()).maxPopulationCap() - pop))) {
                var checks = job.getSpawnMarkers().stream().filter(m->m.kind()==SpawnMarker.MarkerKind.VILLAGER)
                        .map(m->m.pos()+" "+level.getBlockState(at(m.pos()))+" "+level.getBlockState(at(m.pos()).above()))
                        .toList();
                throw new AssertionError("Unexpected arrivals "+entered+" at "+pop+" "+checks);
            }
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
                    if (!accessible) {
                        var route = new java.util.ArrayList<String>();
                        for (int i=0; i<=outside.manhattanDistance(entry); i++) {
                            var p=outside.offset(facing.opposite(),i);
                            var cell=at(p);
                            while (cell.getY()<entry.y()+1 && !level.getBlockState(cell.above()).isAir())
                                cell=cell.above();
                            route.add(cell.toShortString()+" "+level.getBlockState(cell));
                        }
                        throw new AssertionError("Villager cannot reach "+type+" from "+outside.above()
                                +" to "+entry+" via "+route);
                    }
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

    private JsonObject useMovePost(ServerLevel level, BlockPos site, boolean commit)
            throws Exception {
        var beacon = com.monetera.mnera.MneraRegistries.MOVE_BEACON.get();
        var menu =
                new BeaconMenu(
                        com.monetera.mnera.MneraRegistries.BEACON_MENU.get(),
                        12,
                        level,
                        site,
                        beacon);
        var method =
                hook(
                        "readBeacon",
                        ServerPlayer.class,
                        ServerLevel.class,
                        BlockPos.class,
                        BeaconMenu.class,
                        String.class);
        var view =
                com.google.gson.JsonParser.parseString(
                                (String) method.invoke(null, owner, level, site, menu, "open"))
                        .getAsJsonObject();
        if (!commit || !view.has("ticket")) return view;
        owner.containerMenu = menu;
        return com.google.gson.JsonParser.parseString(
                        (String)
                                method.invoke(
                                        null,
                                        owner,
                                        level,
                                        site,
                                        menu,
                                        "commit/" + view.get("ticket").getAsString()))
                .getAsJsonObject();
    }

    // Try real, unmodified terrain. Only the temporary post is removed on failure.
    private void resettle(
            ServerLevel level, ServerPlayer player, LevelTerrainProbe probe, JsonObject out)
            throws Exception {
        var manifest = village.relocation();
        check(manifest != null, "Missing moving village");
        var beacon = com.monetera.mnera.MneraRegistries.MOVE_BEACON.get();
        out.addProperty("settled", false);
        for (int x = cx * 16 - 12; x <= cx * 16 + 28; x += 8)
            for (int z = cz * 16 - 12; z <= cz * 16 + 28; z += 8) {
                int y = probe.getSurfaceY(x, z);
                var p = new BlockPos(x, y + 1, z);
                var cover = level.getBlockState(p);
                if (!probe.isSolidFoundation(x, y, z)
                        || !(cover.isAir() || cover.is(Blocks.SNOW))) continue;
                level.setBlockAndUpdate(p, beacon.defaultBlockState());
                owner.setPos(x + 1.5, y + 1, z + .5);
                var result = useMovePost(level, p, true);
                var status = result.get("reason").getAsString();
                if (!status.equals("settled")) {
                    check(
                            village.relocation() == manifest && level.getBlockState(p).is(beacon),
                            "Partial move " + result);
                    level.setBlockAndUpdate(p, cover);
                    out.addProperty("last", status);
                    continue;
                }
                hub = p;
                check(!village.inTransit() && village.isHubDeployed(), "Failed to restore hub");
                check(
                        manifest.residents().stream().allMatch(r -> level.getEntity(r.id()) != null)
                                && population(level) == manifest.residents().size(),
                        "Missing residents");
                check(
                        village.getOccupiedZones().size() == manifest.buildings().size(),
                        "Missing lots");
                out.addProperty("settled", true);
                out.addProperty("where", p.toShortString());
                out.addProperty("biome", MneraNative.biomeId(level, p));
                out.addProperty("style", village.getBiomeStyle().id());
                out.addProperty("people", population(level));
                out.addProperty("buildings", village.getOccupiedZones().size());
                if (player != null) {
                    var boxes = village.getOccupiedZones();
                    double midX =
                            (boxes.stream().mapToInt(Aabb3i::minX).min().orElse(x)
                                            + boxes.stream().mapToInt(Aabb3i::maxX).max().orElse(x))
                                    * .5;
                    double midZ =
                            (boxes.stream().mapToInt(Aabb3i::minZ).min().orElse(z)
                                            + boxes.stream().mapToInt(Aabb3i::maxZ).max().orElse(z))
                                    * .5;
                    double span = boxes.stream().mapToDouble(b ->
                            Math.max(midX - b.minX(), midZ - b.minZ())).max().orElse(20);
                    double dist = Math.max(22, span * 1.12);
                    MneraQaPlatform.teleportPlayer(
                            player, level, midX + dist * .75, y + dist * 1.4, midZ + dist * 1.19,
                            148f, 44f);
                }
                return;
            }
    }

    private final java.util.Set<UUID> movingIds = new java.util.HashSet<>();
    private BlockPos movePost;
    private BlockPos originalChest, addedChest, testClaim;
    private final Map<BlockPos, BlockState> privateHouse = new HashMap<>();
    private final Map<BlockPos, BlockState> dismantled = new HashMap<>();
    private com.monetera.mnera.api.event.EconomyEventBus.Subscription refusal;
    private boolean sawDemolition;

    private static void valuables(ServerLevel level, BlockPos pos, int count) {
        var chest = (net.minecraft.world.Container) level.getBlockEntity(pos);
        chest.setItem(
                0,
                new net.minecraft.world.item.ItemStack(
                        net.minecraft.world.item.Items.EMERALD, count));
        chest.setChanged();
    }

    private void verifyOldSite(ServerLevel level, boolean packed) {
        for (var entry : privateHouse.entrySet()) {
            check(
                    level.getBlockState(entry.getKey()).is(entry.getValue().getBlock()),
                    "Player build damaged " + entry.getKey());
        }
        for (var entry : dismantled.entrySet()) {
            check(
                    packed
                            ? level.getBlockState(entry.getKey()).isAir()
                            : level.getBlockState(entry.getKey()).is(entry.getValue().getBlock()),
                    "Unexpected shell at " + entry.getKey());
        }
        for (var chest : List.of(originalChest, addedChest)) {
            check(
                    level.getBlockEntity(chest) instanceof net.minecraft.world.Container container
                            && container.getItem(0).is(net.minecraft.world.item.Items.EMERALD)
                            && container.getItem(0).getCount() == (chest == originalChest ? 7 : 9)
                            && !level.getBlockState(chest.below()).isAir(),
                    "Chest or its contents changed at " + chest);
        }
    }

    private void moveTrial(
            ServerLevel level,
            ServerPlayer player,
            String action,
            MoneteraSavedData data,
            LevelTerrainProbe probe,
            JsonObject out)
            throws Exception {
        check(player != null, "Missing operator");
        if (action.equals("move_setup")) {
            MneraQaChecks.setChunkRangeForced(level, -5, 5, -5, 5, true);
            int y = probe.getSurfaceY(0, 0) + 1;
            hub = new BlockPos(0, y, 0);
            movePost = new BlockPos(2, y, 0);
            village =
                    new VillageRecord(
                            UUID.randomUUID(),
                            MneraNative.dimensionId(level),
                            "Amber",
                            new BlockPos3i(0, y, 0),
                            BiomeStyle.TAIGA);
            village.setLevel(5);
            village.setExpansionRadiusBounds(10, 48);
            village.setExpansionPaused(true);
            village.establishPartnership(player.getUUID(), null, 500);
            village.setHubDeployed(true);
            data.bank().getOrCreatePersonal(player.getUUID(), "Operator");
            data.putVillage(village);
            MneraWorldManager.restoreHubBlock(level, village);
            for (int i = 0; i < 4; i++) {
                int cx = i == 0 ? -15 : i == 1 ? 15 : 0;
                int cz = i == 2 ? 16 : i == 3 ? -16 : 0;
                int side = i == 1 ? 9 : 7;
                var box =
                        Aabb3i.fromOriginAndSize(
                                new BlockPos3i(cx - side / 2, y, cz - side / 2),
                                side,
                                i == 1 ? 8 : 6,
                                side);
                var type = i == 1 ? ProjectType.MEDIUM_RESIDENCE : ProjectType.SMALL_COTTAGE;
                var planner = new ExpansionPlanner();
                var bp =
                        i == 3
                                ? com.monetera.mnera.village.WorkplaceArchitectureCatalog
                                        .getBlueprint(
                                                WorkplaceCatalog.createDefault()
                                                        .getByProfessionId("minecraft:librarian")
                                                        .orElseThrow(),
                                                WorkplaceSize.SMALL,
                                                BiomeStyle.TAIGA)
                                : VillageArchitectureCatalog.getBlueprint(BiomeStyle.TAIGA, type);
                var plan =
                        planner.planBlueprintIgnoringZone(
                                village, bp, probe, "move_house" + i, true, box);
                check(
                        plan.success() && planner.commitPlan(village, plan, level.getGameTime()),
                        "Source house");
                var tick =
                        hook(
                                "tickVillageConstruction",
                                ServerLevel.class,
                                MoneteraSavedData.class,
                                VillageRecord.class);
                int budget = 2000;
                while (!plan.job().isCompleted() && budget-- > 0)
                    tick.invoke(null, level, data, village);
                check(plan.job().isCompleted(), "Source construction");
                for (var block : plan.job().getPlacements()) {
                    var p = at(block.pos());
                    var state = level.getBlockState(p);
                    if (i == 2) privateHouse.put(p, state);
                    else if (state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                            || state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                            || state.is(Blocks.LECTERN)) {
                        dismantled.put(p, state);
                        if (i == 0) testClaim = p;
                    }
                    if (i == 0 && state.is(Blocks.CHEST)) {
                        originalChest = p;
                        valuables(level, p, 7);
                    }
                    if (i == 2 && state.is(Blocks.CHEST)) {
                        // Replace even an identical block in a village-built house.
                        level.removeBlock(p, false);
                        level.setBlockAndUpdate(p, Blocks.CHEST.defaultBlockState());
                        data.recordPlayerPlaced(MneraNative.dimensionId(level), p);
                        addedChest = p;
                        valuables(level, p, 9);
                    }
                }
            }
            // A separate, functional house of the very same design has no job record.
            var own =
                    VillageArchitectureCatalog.getBlueprint(
                                    BiomeStyle.TAIGA, ProjectType.SMALL_COTTAGE)
                            .forSite(25, -20);
            for (var cell : own.placements()) {
                var p = new BlockPos(22 + cell.dx(), y + cell.dy(), -23 + cell.dz());
                var state =
                        com.monetera.mnera.world.BlockStateSpecParser.parse(cell.blockStateSpec());
                level.setBlock(
                        p,
                        state,
                        net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                                | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
                privateHouse.put(p, state);
            }
            // Round-trip ownership evidence before the very first quote.
            village.planning().restore(village.planning().save());
            // Electing a Mayor changes its custom name. Use a non-candidate for this identity
            // check.
            var named = MneraQaPlatform.spawnAdultNitwitVillager(level, -2.5, y, .5, 37);
            named.setCustomName(net.minecraft.network.chat.Component.literal("Aster"));
            for (var e : MneraNative.findVillagersInRadius(level, hub, 48))
                movingIds.add(e.getUUID());
            check(movingIds.size() == 5, "Source population " + movingIds.size());
            village.setLevel(6);
            village.getStorage().depositToOutbound("minecraft:diamond", 3, "");
            village.getStorage().insertExternal("minecraft:oak_log", 12, "");
            MneraQaPlatform.teleportPlayer(player, level, 2.5, y, 3.5, 180f, 21f);
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            player.getInventory().clearContent();
            player.setItemInHand(
                    net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.item.ItemStack(
                            com.monetera.mnera.MneraRegistries.MOVE_BEACON_ITEM.get()));
        }
        if (action.equals("move_level")) village.setLevel(5);
        if (action.equals("move_before"))
            check(
                    movingIds.stream()
                            .anyMatch(
                                    id ->
                                            level.getEntity(id)
                                                            .getName()
                                                            .getString()
                                                            .equals("Aster")
                                                    && MneraNative.villagerXp(level.getEntity(id))
                                                            == 37),
                    "Identity missing before departure");
        if (action.equals("move_claim"))
            data.recordPlayerPlaced(MneraNative.dimensionId(level), testClaim);
        if (action.equals("move_unclaim")) {
            verifyOldSite(level, false);
            data.removePlayerPlaced(MneraNative.dimensionId(level), testClaim);
        }
        if (action.equals("move_decline")) {
            refusal =
                    com.monetera.mnera.api.event.EconomyEventBus.global()
                            .subscribe(
                                    com.monetera.mnera.api.event.BankTransactionEvent.Pre.class,
                                    event -> {
                                        if (event.memo().startsWith("Village relocation ")) {
                                            sawDemolition = level.getBlockState(testClaim).isAir();
                                            event.cancel("qa.relocation.refused");
                                        }
                                    });
        }
        if (action.equals("move_rejected")) {
            refusal.unsubscribe();
            check(sawDemolition, "Payment was not attempted after demolition");
            verifyOldSite(level, false);
            check(
                    village.getStorage().countInOutbound("minecraft:diamond") == 3,
                    "Rollback lost warehouse");
        }
        if (action.equals("move_packed")) {
            verifyOldSite(level, true);
            out.addProperty("privateBlocks", privateHouse.size());
            out.addProperty("doorsAndBedsRemoved", dismantled.size());
        }
        if (action.equals("move_changed"))
            village.getStorage().insertExternal("minecraft:birch_log", 1, "");
        if (action.equals("move_undo"))
            check(
                    village.getStorage().consumeFromInbound("minecraft:birch_log", 1),
                    "Missing temporary stock");
        if (action.equals("move_fund"))
            data.bank().deposit(player.getUUID(), 2000, level.getGameTime(), "Move QA");
        if (action.equals("move_materials")) {
            village.getStorage().insertExternal("minecraft:spruce_planks", 96, "");
            village.getStorage().insertExternal("minecraft:cobblestone", 64, "");
            village.getStorage().insertExternal("minecraft:glass_pane", 16, "");
            village.getStorage().insertExternal("minecraft:white_wool", 11, "");
            player.getInventory()
                    .add(
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.BIRCH_LOG, 20));
        }
        if (action.equals("move_reload")) {
            if (village == null) {
                village =
                        data.allVillages().stream()
                                .filter(VillageRecord::inTransit)
                                .findFirst()
                                .orElseThrow();
                check(
                        village.getOwnerPlayerUuid().equals(player.getUUID()),
                        "Ownership after server restart");
                hub = at(village.getHubPos());
                for (var person : village.relocation().residents()) movingIds.add(person.id());
                check(movingIds.size() == 5 && population(level) == 0, "Saved residents");
                player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                out.addProperty("restarted", true);
            }
            check(village.inTransit(), "Village was not packed");
            check(
                    level.getEntitiesOfClass(
                                    net.minecraft.world.entity.item.ItemEntity.class,
                                    new net.minecraft.world.phys.AABB(hub).inflate(5))
                            .isEmpty(),
                    "Warehouse contents dropped at old hub");
            var save =
                    MoneteraSavedData.class.getDeclaredMethod("saveVillage", VillageRecord.class);
            var load =
                    MoneteraSavedData.class.getDeclaredMethod(
                            "loadVillage", net.minecraft.nbt.CompoundTag.class);
            save.setAccessible(true);
            load.setAccessible(true);
            var restored = (VillageRecord) load.invoke(null, save.invoke(null, village));
            check(village.relocation().equals(restored.relocation()), "Manifest round trip");
            village = restored;
            data.putVillage(village);
            check(
                    village.getStorage().countInOutbound("minecraft:diamond") == 3
                            && !village.isHubDeployed(),
                    "Lost storage");
            MneraQaChecks.setChunkRangeForced(level, 8, 18, -5, 5, true);
            movePost = new BlockPos(208, probe.getSurfaceY(208, 0) + 1, 0);
            MneraQaPlatform.teleportPlayer(player, level, 208.5, movePost.getY(), 3.5, 180f, 21f);
            // The player receives a reusable post after packing.
            check(
                    player.getInventory()
                            .getItem(0)
                            .is(com.monetera.mnera.MneraRegistries.MOVE_BEACON_ITEM.get()),
                    "Return post");
            level.setBlockAndUpdate(movePost.above(), Blocks.STONE.defaultBlockState());
        }
        if (action.equals("move_clear")) level.removeBlock(movePost.above(), false);
        if (action.equals("move_obstruct")) {
            var p = movePost.offset(13, 0, 0);
            check(level.getBlockState(p).isAir(), "Occupied gallery site");
            level.setBlockAndUpdate(p, Blocks.CHEST.defaultBlockState());
            data.recordPlayerPlaced(MneraNative.dimensionId(level), p);
        }
        if (action.equals("move_unblock")) {
            var p = movePost.offset(13, 0, 0);
            check(
                    level.getBlockState(p).is(Blocks.CHEST)
                            && MneraNative.findVillagersInRadius(level, movePost, 48).isEmpty(),
                    "A stale plan damaged the site or spawned villagers");
            level.removeBlock(p, false);
            data.removePlayerPlaced(MneraNative.dimensionId(level), p);
        }
        if (action.equals("move_done")) {
            boolean lectern = false;
            for (var zone : village.getOccupiedZones())
                for (var p :
                        BlockPos.betweenClosed(
                                zone.minX(),
                                zone.minY(),
                                zone.minZ(),
                                zone.maxX(),
                                zone.maxY(),
                                zone.maxZ())) {
                    if (level.getBlockState(p).is(Blocks.LECTERN)) lectern = true;
                }
            check(lectern, "Lost library workstation");
            check(
                    !village.inTransit()
                            && village.isHubDeployed()
                            && village.getHubPos().x() == 208,
                    "No new Hub");
            check(village.getOccupiedZones().size() == 5, "Building count");
            var future =
                    VillageArchitectureCatalog.getBlueprint(
                            village.getBiomeStyle(), ProjectType.SMALL_COTTAGE);
            check(
                    new ExpansionPlanner()
                            .planBlueprintIgnoringZone(
                                    village, future, probe, "after_move", true, null)
                            .success(),
                    "Rebuilt village has no usable frontage");
            check(village.getStorage().countInOutbound("minecraft:diamond") == 3, "Lost stock");
            check(
                    village.getStorage()
                                    .getTotalItemCount(
                                            com.monetera.mnera.village.CooperationHubStorage.Zone
                                                    .INBOUND)
                            == 0,
                    "Materials");
            check(
                    movingIds.stream()
                            .allMatch(
                                    id ->
                                            level.getEntity(id) != null
                                                    && level.getEntity(id)
                                                                    .blockPosition()
                                                                    .distSqr(movePost)
                                                            < 48 * 48),
                    "Resident identity");
            check(
                    MneraNative.findVillagersInRadius(level, movePost, 48).size()
                            == movingIds.size(),
                    "Duplicate population");
            check(
                    level.getBlockEntity(movePost) instanceof CooperationHubBlockEntity be
                            && village.getVillageId().equals(be.getVillageId()),
                    "Hub link");
            check(
                    movingIds.stream()
                            .anyMatch(
                                    id ->
                                            level.getEntity(id)
                                                            .getName()
                                                            .getString()
                                                            .equals("Aster")
                                                    && MneraNative.villagerXp(level.getEntity(id))
                                                            == 37),
                    "Name or XP lost");
            player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            MneraQaPlatform.teleportPlayer(
                    player, level, 230.5, movePost.getY() + 19, 21.5, 133f, 31f);
        }
        out.addProperty("level", village.getLevel());
        out.addProperty("style", village.getBiomeStyle().id());
        out.addProperty("x", movePost.getX());
        out.addProperty("y", movePost.getY());
        out.addProperty(
                "balance", data.bank().getPersonal(player.getUUID()).orElseThrow().balance());
        out.addProperty("oldResidents", population(level));
        out.addProperty("inTransit", village.inTransit());
        out.addProperty("population", village.getPopulation());
        out.addProperty(
                "oldHub",
                level.getBlockState(hub)
                        .is(com.monetera.mnera.MneraRegistries.COOPERATION_HUB_BLOCK.get()));
        out.addProperty("buildings", village.getOccupiedZones().size());
        if (player.containerMenu instanceof com.monetera.mnera.village.BeaconMenu beacon) {
            out.addProperty("menu", beacon.pos.toShortString());
        }
    }

    private void street(
            ServerLevel level,
            MoneteraSavedData data,
            LevelTerrainProbe probe,
            BiomeStyle style,
            JsonObject out)
            throws Exception {
        int z = (style.ordinal() - 3) * 32;
        MneraQaChecks.setChunkRangeForced(level, -5, 10, (z >> 4) - 2, (z >> 4) + 1, true);
        int x = -58;
        var family = VillageArchitectureCatalog.getBlueprint(style, ProjectType.SMALL_COTTAGE);
        var seen = new java.util.HashSet<StructureBlueprint>();
        for (int lot = 0; lot < (Boolean.getBoolean("mnera.qa.cottages") ? 3 : 9); lot++) {
            ProjectType type =
                    switch (lot) {
                        case 3, 5 -> ProjectType.MEDIUM_RESIDENCE;
                        case 4, 6 -> ProjectType.MULTI_STORY_TOWNHOUSE;
                        case 7 -> ProjectType.AID_WORKPLACE_SMALL;
                        case 8 -> ProjectType.AID_WORKPLACE_LARGE;
                        default -> ProjectType.SMALL_COTTAGE;
                    };
            var plan = VillageArchitectureCatalog.getBlueprint(style, type);
            if (lot < 3) {
                while (x < 30 && !seen.add(family.forSite(x, z))) x++;
                check(x < 30, "Missing cottage variant");
            }
            int y = probe.getSurfaceY(x, z) + 1;
            var town =
                    new VillageRecord(
                            UUID.randomUUID(),
                            MneraNative.dimensionId(level),
                            "Gallery",
                            new BlockPos3i(x, y, z - 15),
                            style);
            town.setLevel(10);
            town.setExpansionRadiusBounds(10, 32);
            // A narrow reservation requests the compact house through the normal planner.
            int width = lot == 5 || lot == 6 ? 7 : plan.width();
            int depth = lot == 5 ? 11 : plan.depth();
            int height = lot == 6 ? 11 : plan.height();
            var box =
                    Aabb3i.fromOriginAndSize(
                            new BlockPos3i(x - width / 2, y, z - depth / 2), width, height, depth);
            String key = style.id() + lot;
            var details = new JsonObject();
            house(level, data, probe, town, type, key, box, details);
            out.add(key, details);
            x += 18;
        }
    }

    private void house(
            ServerLevel level,
            MoneteraSavedData data,
            LevelTerrainProbe probe,
            VillageRecord town,
            ProjectType type,
            String key,
            Aabb3i box,
            JsonObject out)
            throws Exception {
        var planner = new ExpansionPlanner();
        var bp = VillageArchitectureCatalog.getBlueprint(town.getBiomeStyle(), type);
        var plan = planner.planBlueprintIgnoringZone(town, bp, probe, key, true, box);
        if (box != null)
            check(
                    box.equals(plan.reservedZone()) && plan.facing() == Facing2D.NORTH,
                    "Unexpected gallery placement " + key + " " + plan.reservedZone());
        if (!plan.success()) {
            out.addProperty("status", "no_site");
            return;
        }
        var job = plan.job();
        for (var target : job.getPlacements()) {
            var pos = at(target.pos());
            check(
                    !original.containsKey(pos)
                            && !constructed.containsKey(pos)
                            && !data.isPlayerPlaced(
                                    MneraNative.dimensionId(level),
                                    pos.getX(),
                                    pos.getY(),
                                    pos.getZ()),
                    "Housing conflict " + pos);
        }
        check(planner.commitPlan(town, plan, level.getGameTime()), "Could not start " + key);
        var tick =
                hook(
                        "tickVillageConstruction",
                        ServerLevel.class,
                        MoneteraSavedData.class,
                        VillageRecord.class);
        int budget = (job.getTotalBlocks() + 1) * job.getTicksPerStep() + 20;
        while (!job.isBlocked() && !job.isCompleted() && budget-- > 0)
            tick.invoke(null, level, data, town);
        check(job.isCompleted(), key + " stopped at " + job.getPlacedCount());
        int beds = 0;
        var face = job.getFacing();
        var volume = job.getBoundingBox();
        var sill =
                new BlockPos3i(volume.center().x(), job.getOrigin().y(), volume.center().z())
                        .offset(
                                face,
                                (face.swapsHorizontalAxes() ? volume.sizeX() : volume.sizeZ()) / 2);
        var step = sill.offset(face, 1);
        var entry = sill.offset(face.opposite(), 2).above();
        var outside = step;
        for (int i = 0; i < ExpansionPlanner.MAX_ROAD_SPUR_LENGTH; ++i) {
            if (!MneraNative.blockId(level.getBlockState(at(outside))).endsWith("_stairs")) break;
            outside = outside.below().offset(face, 1);
        }
        check(
                MneraQaPlatform.canEnterBuilding(level, at(outside.above()), at(entry)),
                key + " entrance");
        for (var target : job.getPlacements()) {
            var pos = at(target.pos());
            var state = level.getBlockState(pos);
            check(MneraNative.blockId(state).equals(target.blockId()), key + " missing " + target);
            check(state.canSurvive(level, pos), key + " unstable " + target);
            constructed.put(pos, target.blockId());
            boolean bed = target.blockStateSpec().contains("part=foot");
            if (!bed
                    && job.getSpawnMarkers().stream()
                            .noneMatch(
                                    m ->
                                            m.kind() == SpawnMarker.MarkerKind.WORKSTATION
                                                    && m.pos().equals(target.pos()))) continue;
            if (bed) beds++;
            boolean found = false;
            for (var dir : Facing2D.values()) {
                var dest = at(target.pos().offset(dir, 1));
                if (level.getBlockState(dest).isAir()
                        && level.getBlockState(dest.above()).isAir()
                        && !level.getBlockState(dest.below()).isAir()
                        && MneraQaPlatform.canEnterBuilding(level, at(entry), dest)) {
                    found = true;
                    break;
                }
            }
            check(found, key + " no route beside " + target);
        }
        check(beds == type.villagerSpawnCount(), "Bed count in " + key);
        finished.put(key, job);
        out.addProperty("status", "complete");
        out.addProperty("beds", beds);
        out.addProperty("blocks", job.getPlacedCount());
        out.addProperty("facing", face.name());
        out.addProperty("origin", at(job.getOrigin()).toShortString());
    }

    private void camera(ServerLevel level, ServerPlayer player, ConstructionJob job) {
        Aabb3i box = job.getBoundingBox();
        Facing2D face = job.getFacing();
        boolean house =
                job.getProjectType().isResidential()
                        || (job.getProjectType().isAidWorkplace() && box.sizeY() <= 7);
        double distance =
                house
                        ? Math.max(box.sizeX() + 1.4, box.sizeY() * 1.24)
                        : Math.max(box.sizeX(), box.sizeZ()) * 1.15 + 6.0;
        if (job.getSpawnMarkers().isEmpty()) {
            var sample = job.getPlacements();
            // Aim at an actual patch of work even when a bend leaves the box centre off the road.
            var centre =
                    sample.stream()
                            .max(
                                    java.util.Comparator.comparingLong(
                                            a ->
                                                    sample.stream()
                                                            .filter(
                                                                    b ->
                                                                            b.pos()
                                                                                            .horizontalDistanceSq(
                                                                                                    a
                                                                                                            .pos())
                                                                                    < 45)
                                                            .count()))
                            .orElseThrow()
                            .pos();
            boolean longX = box.sizeX() > box.sizeZ();
            double offsetX = longX ? 5 : 10;
            double offsetZ = longX ? 10 : 5;
            double above = 9;
            MneraQaPlatform.teleportPlayer(
                    player,
                    level,
                    centre.x() + .5 + offsetX,
                    centre.y() + above,
                    centre.z() + .5 + offsetZ,
                    (float) Math.toDegrees(Math.atan2(offsetX, -offsetZ)),
                    39F);
            return;
        }
        double dx = distance * (face.stepX() + face.clockwise().stepX() * (house ? .41 : .53));
        double dz = distance * (face.stepZ() + face.clockwise().stepZ() * (house ? .41 : .53));
        double dy = distance * (house ? (box.sizeY() < 11 ? .15 : .32) : .42);
        double y =
                house
                        ? job.getOrigin().y() + (box.maxY() + 1 - job.getOrigin().y()) * .42
                        : box.minY() + box.sizeY() * .39;
        MneraQaPlatform.teleportPlayer(
                player,
                level,
                box.center().x() + .5 + dx,
                y + dy - 1.6,
                box.center().z() + .5 + dz,
                (float) Math.toDegrees(Math.atan2(dx, -dz)),
                (float) Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }
}
