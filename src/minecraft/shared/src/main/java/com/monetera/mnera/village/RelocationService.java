package com.monetera.mnera.village;

import static com.monetera.mnera.village.VillageCensus.at;
import static com.monetera.mnera.village.VillageCensus.pos;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.village.VillageRelocation.Bill;
import com.monetera.mnera.village.VillageRelocation.Building;
import com.monetera.mnera.village.VillageRelocation.Layout;
import com.monetera.mnera.village.VillageRelocation.Resident;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;

import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** One server-side quote per open physical beacon. Nothing is reserved on the client. */
public final class RelocationService {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String PREFIX = "gui.mnera.move.";

    /** Version-specific access to the server's existing village structure records. */
    public record Houses(
            Predicate<Structure> village,
            Function<String, Optional<StructureTemplate>> template,
            Function<StructureTemplate.StructureBlockInfo, BlockPos> position) {}

    /** Platform-specific registries and the live server's ownership, ledger and placement hooks. */
    public record World(
            String dimension,
            String biome,
            Collection<VillageRecord> villages,
            Predicate<VillageRecord> manage,
            Predicate<VillageRecord> hubReady,
            BankAccountManager bank,
            LedgerService ledger,
            TerrainProbe ground,
            WorkplaceCatalog catalog,
            Function<ItemStack, SlotStack> read,
            MintIngredient.TagMatcher tags,
            Function<String, BlockState> parse,
            Function<BlockState, String> id,
            Houses houses,
            Block beacon,
            Block hub,
            BiPredicate<BlockPos, UUID> bind,
            Consumer<BlockPos> unmark,
            Runnable dirty) {}

    private record Quote(
            UUID town,
            BlockPos3i origin,
            int level,
            String style,
            List<UUID> ids,
            List<Building> buildings,
            VillageDemolition.Plan demolition,
            Bill bill) {}

    private final Map<UUID, Set<BlockPos3i>> preserved = new HashMap<>();
    private List<VillageDemolition.Site> displayed = List.of();
    private String token = "";
    private long last = Long.MIN_VALUE;
    private boolean original;
    private Quote departure;
    private Layout arrival;
    private UUID transfer;
    private UUID selected;

    /** Runs only for the active, distance-checked container. Each confirmation consumes its quote. */
    public String action(
            ServerLevel level, ServerPlayer player, BlockPos post, World world, String cmd) {
        var view = new LinkedHashMap<String, Object>();
        view.put("move", true);
        if (cmd == null || cmd.length() > 96 || !level.getBlockState(post).is(world.beacon))
            return reason(view, "changed");
        boolean commit = cmd.startsWith("commit/");
        boolean choosing = cmd.startsWith("keep/") || cmd.startsWith("revert/");
        if (!commit && !choosing && !List.of("open", "probe", "theme", "village").contains(cmd))
            return reason(view, "changed");
        long now = level.getGameTime();
        if (commit && (token.isEmpty() || !cmd.equals("commit/" + token) || now - last > 1200))
            return reason(view, "changed");
        if (!commit && last != Long.MIN_VALUE && now - last < 4) return reason(view, "wait");
        token = "";
        last = now;
        try {
            var options =
                    world.villages.stream()
                            .filter(
                                    v ->
                                            v.isPartnered()
                                                    && world.dimension.equals(v.getDimensionId())
                                                    && (v.inTransit()
                                                            || v.isHubDeployed()
                                                                    && v.getHubPos()
                                                                                    .distanceSq(
                                                                                            pos(
                                                                                                    post))
                                                                            <= 64)
                                                    && world.manage.test(v))
                            .sorted(
                                    Comparator.comparing(VillageRecord::inTransit)
                                            .thenComparing(VillageRecord::getVillageId))
                            .toList();
            if (options.isEmpty()) return reason(view, "near");
            int idx = 0;
            while (idx < options.size() && !options.get(idx).getVillageId().equals(selected)) idx++;
            if (idx == options.size()) {
                if (commit) return reason(view, "changed");
                idx = 0;
            }
            if (choosing) {
                if (!options.get(idx).getVillageId().equals(selected))
                    return reason(view, "changed");
                // Only the last server-issued list may opt a lot out. Even an edited packet
                // cannot approve a protected building or bypass the new physical survey.
                for (int i = 0; i < displayed.size(); i++) {
                    var site = displayed.get(i);
                    if (cmd.equals("keep/" + i)
                            && site.action() == VillageDemolition.Action.DISMANTLE)
                        preserved
                                .computeIfAbsent(selected, k -> new HashSet<>())
                                .add(site.anchor());
                    if (cmd.equals("revert/" + i) && site.action() == VillageDemolition.Action.KEEP)
                        preserved.get(selected).remove(site.anchor());
                }
            }
            displayed = List.of();
            if (cmd.equals("village")) {
                idx = (idx + 1) % options.size();
                original = false;
            }
            if (cmd.equals("theme")) original = !original;
            var v = options.get(idx);
            selected = v.getVillageId();
            view.put("village", v.getVillageName());
            view.put("villages", options.size());
            view.put("level", v.getLevel());
            view.put("arrival", v.inTransit());
            view.put("old", v.getBiomeStyle().id());
            if (v.getLevel() > 5) return reason(view, "level");
            if (!v.getConstructionQueue().isEmpty() || !v.getAidProjects().isEmpty())
                return reason(view, "busy");
            if (v.inTransit()) return arrive(level, player, post, world, v, view, commit);
            return depart(level, player, post, world, v, view, commit);
        } catch (RuntimeException | IOException ex) {
            LoggerFactory.getLogger(RelocationService.class)
                    .error("Relocation at {} could not complete", post, ex);
            return reason(view, "failed");
        }
    }

    private String reason(Map<String, Object> view, String code) {
        if (code.equals("ready")) {
            token = UUID.randomUUID().toString();
            view.put("ticket", token);
        }
        view.put("reason", code);
        return JsonLite.toJson(view);
    }

    private static void totals(Map<String, Object> view, List<Building> buildings, int people) {
        view.put("buildings", buildings.size());
        view.put("people", people);
        view.put(
                "homes",
                buildings.stream()
                        .filter(
                                b ->
                                        b.type().isResidential()
                                                || b.profession().equals("mnera:villa")
                                                || b.profession().equals("mnera:townhouse"))
                        .count());
    }

    private String depart(
            ServerLevel level,
            ServerPlayer player,
            BlockPos post,
            World w,
            VillageRecord v,
            Map<String, Object> view,
            boolean commit)
            throws IOException {
        var hub = at(v.getHubPos());
        if (!level.hasChunkAt(hub) || !level.getBlockState(hub).is(w.hub) || !w.hubReady.test(v))
            return reason(view, "slots");
        var census = new VillageCensus(level, v, w.ground, w.villages, w.catalog, w.id);
        var lots = census.survey();
        if (lots == null) return reason(view, "chunks");
        var buildings = lots.stream().map(VillageCensus.Lot::building).toList();
        var people = census.people();
        totals(view, buildings, people.size());
        if (people.isEmpty() && buildings.isEmpty()) return reason(view, "empty");
        if (people.stream()
                .anyMatch(e -> e.isPassenger() || e.isVehicle() || ResidentCodec.busy(e)))
            return reason(view, "residents");
        var bag = new LinkedHashMap<Integer, SlotStack>();
        var inventory = player.getInventory();
        for (int i = 0; i < 36; i++) {
            var stack = w.read.apply(inventory.getItem(i));
            if (stack != null) bag.put(i, stack);
        }
        var demolition = new VillageDemolition(level, w, v, post);
        var removal = demolition.survey(lots, preserved.getOrDefault(selected, Set.of()));
        displayed = removal.sites();
        view.put("oldSites", displayed.stream().map(VillageDemolition.Site::row).toList());
        var bill =
                VillageRelocation.quote(
                        buildings, people.size(), v.getStorage(), bag, w.tags, removal.houses());
        var quote =
                new Quote(
                        selected,
                        v.getHubPos(),
                        v.getLevel(),
                        v.getBiomeStyleId(),
                        people.stream().map(Entity::getUUID).toList(),
                        buildings,
                        removal,
                        bill);
        long balance =
                w.bank.getPersonal(player.getUUID())
                        .map(BankAccountManager.PersonalAccount::balance)
                        .orElse(0L);
        view.put("fee", bill.fee());
        view.put("balance", balance);
        view.put("demolish", removal.houses().size());
        view.put("preserve", buildings.size() - removal.houses().size());
        view.put("recovered", bill.recovered());
        view.put("need", bill.required());
        view.put("store", bill.stored());
        view.put("bag", bill.carried());
        if (commit && !quote.equals(departure)) return reason(view, "changed");
        if (balance < bill.fee()) return reason(view, "funds");
        if (!bill.ready()) return reason(view, "materials");
        if (!commit) {
            departure = quote;
            return reason(view, "ready");
        }

        var saved = new ArrayList<Resident>();
        for (var e : people) {
            var ticket = snapshot(level, e);
            // Refuse a departure if even one resident cannot be reconstructed on this version.
            decode(level, ticket);
            saved.add(ticket);
        }
        var move = new VillageRelocation(UUID.randomUUID(), v.getBiomeStyleId(), buildings, saved);
        var beforeHub = level.getBlockState(hub);
        var beforePost = level.getBlockState(post);
        var warehouse = v.getStorage();
        var beforeStock = warehouse.exportSnapshot();
        var afterStock = warehouse.copy();
        var beforeBag = new HashMap<Integer, ItemStack>();
        for (var take : bill.takes()) {
            if (take.inbound()) {
                var old = afterStock.getSlot(take.slot()).orElseThrow();
                afterStock.setSlotRaw(
                        take.slot(),
                        old.count() == take.amount()
                                ? null
                                : SlotStack.of(old.itemId(), old.count() - take.amount()));
            } else beforeBag.put(take.slot(), inventory.getItem(take.slot()).copy());
        }
        // The engine may empty a WorldlyContainer while removing its block. Detach the
        // persistent warehouse before either native callback and spend only after both succeed.
        boolean paid = false;
        try {
            warehouse.clearAll();
            if (!demolition.remove(removal)) return reason(view, "changed");
            if (!level.setBlock(post, Blocks.AIR.defaultBlockState(), FLAGS)
                    || !level.setBlock(hub, Blocks.AIR.defaultBlockState(), FLAGS))
                return reason(view, "changed");
            warehouse.importSnapshot(afterStock.exportSnapshot());
            for (var take : bill.takes())
                if (!take.inbound()) {
                    var stack = w.read.apply(inventory.getItem(take.slot()));
                    if (stack == null
                            || !take.item().equals(stack.itemId())
                            || stack.count() < take.amount()
                            || !stack.nbtJson().isEmpty()) return reason(view, "changed");
                    inventory.removeItem(take.slot(), take.amount());
                }
            var receipt =
                    w.ledger.executeExact(
                            LedgerTransaction.sink(
                                    null,
                                    AccountId.personal(player.getUUID()),
                                    bill.fee(),
                                    TransactionKind.FEE,
                                    level.getGameTime(),
                                    "Village relocation " + v.getVillageName()),
                            demolition::stillClear);
            if (!receipt.success()) return reason(view, "funds");
            paid = true;
        } finally {
            if (!paid) {
                demolition.rollback();
                beforeBag.forEach(inventory::setItem);
                warehouse.importSnapshot(beforeStock);
                level.setBlock(post, beforePost, FLAGS);
                level.setBlock(hub, beforeHub, FLAGS);
                w.bind.test(hub, selected);
                v.setHubDeployed(true);
                w.dirty.run();
            }
        }
        v.pack(move);
        w.unmark.accept(hub);
        w.unmark.accept(post);
        w.dirty.run();
        people.forEach(Entity::discard);
        var item = new ItemStack(w.beacon);
        if (!inventory.add(item)) player.drop(item, false);
        inventory.setChanged();
        player.closeContainer();
        player.sendSystemMessage(
                Component.translatable(
                        PREFIX + "packed", v.getVillageName(), buildings.size(), people.size()));
        return reason(view, "packed");
    }

    private static Resident snapshot(ServerLevel level, Entity entity) throws IOException {
        var tag = ResidentCodec.save(level, entity);
        // Do not carry references to old beds, job sites, meeting points, vehicles or leads.
        for (String key :
                List.of(
                        "Brain",
                        "brain",
                        "Passengers",
                        "passengers",
                        "Leash",
                        "leash",
                        "SleepingX",
                        "SleepingY",
                        "SleepingZ",
                        "sleeping_pos",
                        "PortalCooldown",
                        "portal_cooldown")) tag.remove(key);
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        }
        return new Resident(
                entity.getUUID(), Base64.getEncoder().encodeToString(bytes.toByteArray()));
    }

    private static Entity decode(ServerLevel level, Resident passenger) throws IOException {
        try (var in =
                new DataInputStream(
                        new ByteArrayInputStream(Base64.getDecoder().decode(passenger.data())))) {
            var entity = ResidentCodec.read(level, NbtIo.read(in));
            if (!entity.getUUID().equals(passenger.id()) || !entity.isAlive())
                throw new IOException("Invalid resident");
            return entity;
        }
    }

    private String arrive(
            ServerLevel level,
            ServerPlayer player,
            BlockPos post,
            World w,
            VillageRecord v,
            Map<String, Object> view,
            boolean commit)
            throws IOException {
        var move = v.relocation();
        if (move == null) return reason(view, "failed");
        totals(view, move.buildings(), move.residents().size());
        var centre = pos(post);
        var biome = VillageIds.biome(w.biome);
        String style = original ? move.sourceStyle() : biome.id();
        view.put("original", original);
        view.put("local", biome.legacyFallback().id());
        view.put("x", centre.x());
        view.put("y", centre.y());
        view.put("z", centre.z());
        if (w.villages.stream()
                .anyMatch(
                        other ->
                                other != v
                                        && !other.inTransit()
                                        && other.getDimensionId().equals(w.dimension)
                                        && other.getHubPos().horizontalDistanceSq(centre)
                                                <= 96L * 96)) return reason(view, "nearby");
        var target = post.below();
        if (!w.ground.isSolidFoundation(target.getX(), target.getY(), target.getZ())
                || !w.ground.isNaturalReplaceable(post.getX(), post.getY() + 1, post.getZ())
                || !level.getWorldBorder().isWithinBounds(post)) return reason(view, "floor");
        int radius = v.effectiveVillagerScanRadius();
        if (!level.getEntitiesOfClass(
                        Entity.class,
                        new AABB(post).inflate(radius),
                        e -> e.getType() == ResidentCodec.villager() && e.isAlive())
                .isEmpty()) return reason(view, "occupied");
        if (move.residents().stream().anyMatch(r -> level.getEntity(r.id()) != null))
            return reason(view, "occupied");

        var plan = move.plan(v, centre, style, w.ground, w.catalog, w.villages);
        if (plan == null) return reason(view, "space");
        for (var cell : plan.cells().entrySet()) {
            var q = cell.getKey();
            var p = at(q);
            if (!level.getWorldBorder().isWithinBounds(p)
                    || !level.hasChunkAt(p)
                    || w.ground.isPlayerPlaced(q.x(), q.y(), q.z())
                    || level.getBlockEntity(p) != null
                    || !(w.ground.isNaturalReplaceable(q.x(), q.y(), q.z())
                            || plan.paving().contains(q) && VillageRelocation.canPave(w.ground, q)))
                return reason(view, "space");
        }
        view.put(
                "lots",
                plan.jobs().stream()
                        .map(
                                job -> {
                                    var b = job.getBoundingBox();
                                    return List.of(
                                            b.minX() - centre.x(),
                                            b.minZ() - centre.z(),
                                            b.sizeX(),
                                            b.sizeZ(),
                                            job.getProjectType().isResidential() ? 1 : 0);
                                })
                        .toList());
        int extent =
                plan.jobs().stream()
                        .map(ConstructionJob::getBoundingBox)
                        .mapToInt(
                                b ->
                                        Math.max(
                                                Math.max(
                                                        b.maxX() - centre.x(),
                                                        centre.x() - b.minX()),
                                                Math.max(
                                                        b.maxZ() - centre.z(),
                                                        centre.z() - b.minZ())))
                        .max()
                        .orElse(10);
        view.put("radius", extent + 3);
        if (!commit) {
            arrival = plan;
            transfer = move.ticket();
            return reason(view, "ready");
        }
        if (!move.ticket().equals(transfer) || !plan.sameSite(arrival))
            return reason(view, "changed");
        var residents = new ArrayList<Entity>();
        for (var rider : move.residents()) residents.add(decode(level, rider));
        if (!place(level, post, w, v, move, plan, residents)) return reason(view, "space");
        player.closeContainer();
        player.sendSystemMessage(
                Component.translatable(
                        PREFIX + "settled",
                        v.getVillageName(),
                        plan.jobs().size(),
                        residents.size()));
        return reason(view, "settled");
    }

    private boolean place(
            ServerLevel level,
            BlockPos post,
            World w,
            VillageRecord v,
            VillageRelocation move,
            Layout plan,
            List<Entity> residents) {
        var previous = new LinkedHashMap<BlockPos, BlockState>();
        var entered = new ArrayList<Entity>();
        boolean done = false;
        try {
            for (var q : plan.groundCover()) {
                var p = at(q);
                if (!w.ground.isNaturalReplaceable(q.x(), q.y(), q.z())
                        || level.getBlockEntity(p) != null) return false;
                previous.put(p, level.getBlockState(p));
                if (!level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS)) return false;
            }
            for (var cell : plan.cells().entrySet()) {
                var p = at(cell.getKey());
                var state = w.parse.apply(cell.getValue());
                if (state.isAir()
                        || !w.id.apply(state)
                                .equals(
                                        new WorldBlockPlacement(cell.getKey(), cell.getValue())
                                                .blockId())) return false;
                previous.put(p, level.getBlockState(p));
                if (!level.setBlock(p, state, FLAGS)) return false;
            }
            // Some residents can outnumber beds. Restore people exactly once, ignoring the
            // generic population rewards of normal construction jobs.
            var spots = new LinkedHashSet<BlockPos>();
            for (var job : plan.jobs())
                for (var marker : job.getSpawnMarkers())
                    if (marker.kind() == SpawnMarker.MarkerKind.VILLAGER)
                        spots.add(at(marker.pos()));
            for (int r = 1; r <= 8; r++)
                for (int dx = -r; dx <= r; dx++)
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int x = post.getX() + dx, z = post.getZ() + dz;
                        if (!level.hasChunk(x >> 4, z >> 4)) continue;
                        int y = w.ground.getSurfaceY(x, z);
                        if (w.ground.isWalkableSurface(x, y, z) && Math.abs(y - post.getY()) <= 3)
                            spots.add(new BlockPos(x, y + 1, z));
                    }
            var places = spots.iterator();
            for (var entity : residents) {
                boolean placed = false;
                while (places.hasNext()) {
                    var p = places.next();
                    if (!level.getWorldBorder().isWithinBounds(p)
                            || !level.getBlockState(p).isAir()
                            || !level.getBlockState(p.above()).isAir()) continue;
                    entity.setPos(p.getX() + .5, p.getY(), p.getZ() + .5);
                    entity.setDeltaMovement(0, 0, 0);
                    if (!level.noCollision(entity)
                            || !level.getEntities(entity, entity.getBoundingBox()).isEmpty())
                        continue;
                    if (!level.addFreshEntity(entity)) return false;
                    entered.add(entity);
                    placed = true;
                    break;
                }
                if (!placed) return false;
            }
            previous.put(post, level.getBlockState(post));
            if (!level.setBlock(post, w.hub.defaultBlockState(), FLAGS)
                    || !w.bind.test(post, selected)) return false;
            v.settle(move, pos(post), plan, level.getGameTime());
            done = true;
            w.unmark.accept(post);
            w.dirty.run();
            return true;
        } finally {
            if (!done) {
                entered.forEach(Entity::discard);
                var cells = new ArrayList<>(previous.entrySet());
                Collections.reverse(cells);
                for (var entry : cells) level.setBlock(entry.getKey(), entry.getValue(), FLAGS);
            }
        }
    }
}
