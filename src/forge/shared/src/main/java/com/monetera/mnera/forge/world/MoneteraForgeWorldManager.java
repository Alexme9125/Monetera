package com.monetera.mnera.forge.world;

import com.monetera.mnera.api.commerce.NegotiationRequirementRegistry;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.peripheral.CommercialPeripheralApi;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.currency.CashTransactions;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.compat.SeasonSoftBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.gui.MayorNegotiationMenu;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.item.MneraBlockItem;
import com.monetera.mnera.forge.network.S2CCatalogSyncPacket;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraChunkTickets;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.util.MneraVillagerHelpers;
import com.monetera.mnera.progress.CommerceProgress;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.MintOrders;
import com.monetera.mnera.village.MarketDesk;
import com.monetera.mnera.village.DepotInlet;
import com.monetera.mnera.village.BasketSettlement;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.CivicPlanner;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.MayorElectionRules;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.ServerSurvey;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.SpawnMarker;
import com.monetera.mnera.village.SupplyCycleClock;
import com.monetera.mnera.village.SurveyDesk;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageIds;
import com.monetera.mnera.village.VillageIndustry;
import com.monetera.mnera.village.VillageLabor;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageResources;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import javax.annotation.Nullable;

/**
 * Authoritative Forge 1.19.2 server lifecycle coordinator for Monetera:
 * village Bell/Hub detection, Mayor election/death/re-election, emerald-trade blocking,
 * virtual demand cycles, municipal upkeep, auto-fulfillment, collision-safe gradual village
 * expansion, industrial tier tracking, and all trade/upgrade/relocation actions.
 */
public final class MoneteraForgeWorldManager {

    public static final String TAG_MAYOR = "mnera_mayor";
    public static final String TAG_VILLAGE_ID = "mnera_village_id";
    public static final int VILLAGE_SCAN_RADIUS = 48;
    public static final int MIN_VILLAGE_SEPARATION = 96;

    private static final Set<String> BASIC_NEGOTIATION_FOODS = Set.of(
            "minecraft:bread", "minecraft:baked_potato", "minecraft:cooked_beef",
            "minecraft:cooked_porkchop", "minecraft:cooked_mutton", "minecraft:cooked_chicken",
            "minecraft:cooked_cod", "minecraft:cooked_salmon", "minecraft:cooked_rabbit",
            "minecraft:carrot", "minecraft:apple", "minecraft:potato", "minecraft:beetroot",
            "minecraft:sweet_berries", "minecraft:pumpkin_pie", "minecraft:golden_carrot"
    );

    private static final Set<String> REJECTED_NEGOTIATION_FOODS = Set.of(
            "minecraft:rotten_flesh",
            "minecraft:spider_eye",
            "minecraft:pufferfish",
            "minecraft:poisonous_potato",
            "minecraft:chorus_fruit"
    );

    private static final ExpansionPlanner PLANNER = new ExpansionPlanner();
    private static final VillageResources RESOURCES = new VillageResources(MneraIds::itemExists, MneraIds::blockExists);
    private static final Random RNG = new Random();

    private record ActiveNegotiation(UUID mayorUuid, UUID playerUuid, String dimensionId) {
    }

    /** Active Mayor negotiations keyed by Mayor entity UUID so the Mayor stays stationary and faces the player. */
    private static final Map<UUID, ActiveNegotiation> ACTIVE_NEGOTIATIONS = new ConcurrentHashMap<>();

    private MoneteraForgeWorldManager() {
    }

    /** Exposes the world's strong-conservation {@link LedgerService} for addon/SPI consumers. */
    public static LedgerService getLedgerService(MinecraftServer server) {
        return MoneteraForgeSavedData.get(server).ledger();
    }

    /** Exposes the world's {@link CommercialPeripheralApi} for peripheral/automation consumers (e.g. Computera). */
    public static CommercialPeripheralApi getPeripheralApi(MinecraftServer server) {
        return MoneteraForgeSavedData.get(server).peripheralApi();
    }

    /** Result DTO returned by trade, upgrade, negotiation, and hub management actions. */
    public record ActionFeedback(boolean success, String translationKey, Object... args) {
        public Component toComponent() {
            return Component.translatable(translationKey, args);
        }
    }

    /** Live player possession snapshot for the Mayor Negotiation GUI. */
    public record NegotiationStatus(
            long cashIc,
            long bankIc,
            long requiredIc,
            int haveLogs,
            int requiredLogs,
            int haveIron,
            int requiredIron,
            int haveFood,
            int requiredFood,
            boolean extraRequirementsMet
    ) {
        public NegotiationStatus(
                long cashIc,
                long bankIc,
                long requiredIc,
                int haveLogs,
                int requiredLogs,
                int haveIron,
                int requiredIron,
                int haveFood,
                int requiredFood
        ) {
            this(cashIc, bankIc, requiredIc, haveLogs, requiredLogs, haveIron, requiredIron, haveFood, requiredFood, true);
        }

        public boolean currencyMet() {
            return cashIc + bankIc >= requiredIc;
        }

        public boolean logsMet() {
            return haveLogs >= requiredLogs;
        }

        public boolean ironMet() {
            return haveIron >= requiredIron;
        }

        public boolean foodMet() {
            return haveFood >= requiredFood;
        }

        public boolean allMet() {
            return currencyMet() && logsMet() && ironMet() && foodMet() && extraRequirementsMet;
        }
    }

    @SubscribeEvent
    public static void onBeaconUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(ForgeCompat.level(player) instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!level.hasChunkAt(pos)) return;
        Block block = level.getBlockState(pos).getBlock();
        if (player.isShiftKeyDown() && !player.isSpectator()) {
            var data = MoneteraForgeSavedData.get(level);
            MarketDesk desk = MarketDesk.find(pos, MneraIds.blockId(block), level.dimension().location().toString(), data.allVillages());
            if (desk != null) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                var provider = new SimpleMenuProvider(
                        (id, inv, user) -> new BeaconMenu(MneraForgeRegistries.BEACON_MENU.get(), id, level, pos, block).merchant(desk),
                        Component.translatable("gui.mnera.shop.title"));
                net.minecraftforge.network.NetworkHooks.openScreen(player, provider, buf -> buf.writeBlockPos(pos));
                return;
            }
        }
        boolean moving = block == MneraForgeRegistries.MOVE_BEACON.get();
        if (!moving && block != MneraForgeRegistries.BEACON.get()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!moving && player.isShiftKeyDown()) {
            readBeacon(player, level, pos, null, "rotate");
            return;
        }
        var provider =
                new SimpleMenuProvider(
                        (id, inv, user) ->
                                new BeaconMenu(
                                        MneraForgeRegistries.BEACON_MENU.get(),
                                        id,
                                        level,
                                        pos,
                                        block),
                        Component.translatable(
                                moving
                                        ? "block.mnera.relocation_beacon"
                                        : "block.mnera.construction_beacon"));
        net.minecraftforge.network.NetworkHooks.openScreen(
                player, provider, buf -> buf.writeBlockPos(pos));
    }

    private static String readBeacon(
            ServerPlayer player, ServerLevel level, BlockPos pos, BeaconMenu menu, String cmd) {
        var data = MoneteraForgeSavedData.get(level);
        if (menu != null && menu.market != null) {
            return menu.market.run(player, level, data.allVillages(), v -> canManageVillage(player, data, v),
                    new ServerTerrainProbe(level, data.placedBlocks()), data.bank(), data.ledger(), data.economy(), cmd, data::setDirty);
        }
        if (menu != null && level.getBlockState(pos).is(MneraForgeRegistries.MOVE_BEACON.get())) {
            String dim = level.dimension().location().toString();
            var world =
                    new com.monetera.mnera.village.RelocationService.World(
                            dim,
                            level.getBiome(pos)
                                    .unwrapKey()
                                    .map(k -> k.location().toString())
                                    .orElse(""),
                            data.allVillages(),
                            v -> canManageVillage(player, data, v),
                            v -> {
                                var where = v.getHubPos();
                                return level.getBlockEntity(
                                                        new BlockPos(
                                                                where.x(), where.y(), where.z()))
                                                instanceof CooperationHubBlockEntity hub
                                        && v.getVillageId().equals(hub.getVillageId())
                                        && hub.upgradeContainer.isEmpty();
                            },
                            data.bank(),
                            data.ledger(),
                            new ServerTerrainProbe(level, data.placedBlocks()),
                            MneraRuntimeData.workplaceCatalog(),
                            MneraIds::toSlotStack,
                            MneraIds.ITEM_TAG_MATCHER,
                            MneraIds::parseBlockState,
                            s -> MneraIds.blockId(s.getBlock()),
                            ForgeCompat.villageHouses(level),
                            MneraForgeRegistries.MOVE_BEACON.get(),
                            MneraForgeRegistries.COOPERATION_HUB_BLOCK.get(),
                            (p, id) -> {
                                if (!(level.getBlockEntity(p)
                                        instanceof CooperationHubBlockEntity hub)) return false;
                                hub.setVillageId(id);
                                return true;
                            },
                            p -> data.placedBlocks().markRemoved(dim, p),
                            () -> {
                                data.syncMacroAccountTotals();
                                data.setDirty();
                            });
            return menu.relocation().action(level, player, pos, world, cmd);
        }
        return ServerSurvey.beacon(
                player,
                pos,
                menu,
                data.allVillages(),
                level.dimension().location().toString(),
                v -> canManageVillage(player, data, v),
                cmd,
                new ServerTerrainProbe(level, data.placedBlocks()),
                MneraRuntimeData.workplaceCatalog(),
                MneraIds::blockExists,
                level.getGameTime());
    }

    /** Handle a physical construction or relocation beacon. */
    public static void beaconAction(ServerPlayer player, BeaconMenu menu, String command) {
        if (player.containerMenu != menu
                || !menu.stillValid(player)
                || !(ForgeCompat.level(player) instanceof ServerLevel level)) return;
        if (!menu.inLevel(level)) return;
        var json = readBeacon(player, level, menu.pos, menu, command);
        com.monetera.mnera.forge.network.MneraForgeNetwork.sendToPlayer(
                player, new com.monetera.mnera.forge.network.S2CBeaconPacket(menu.pos, json));
    }

    private static void drawSites(ServerPlayer player, ServerLevel level) {
        var data = MoneteraForgeSavedData.get(level);
        boolean holding =
                player.getMainHandItem().is(MneraForgeRegistries.BEACON_ITEM.get())
                        || player.getOffhandItem().is(MneraForgeRegistries.BEACON_ITEM.get());
        String frame =
                ServerSurvey.project(
                        player,
                        level,
                        level.dimension().location().toString(),
                        holding,
                        data.allVillages(),
                        v -> canManageVillage(player, data, v));
        if (!frame.isEmpty())
            com.monetera.mnera.forge.network.MneraForgeNetwork.sendToPlayer(
                    player, new com.monetera.mnera.forge.network.S2CBeaconPacket(null, frame));
    }

    /** Validates both handheld and physical-hub planning requests. */
    public static void planLand(ServerPlayer player, UUID villageId, String command) {
        var data = MoneteraForgeSavedData.get(player.getServer());
        var village = data.getVillage(villageId).orElse(null);
        if (village == null || village.inTransit() || !canManageVillage(player, data, village)) return;
        ServerLevel target = resolveLevel(player.getServer(), village.getDimensionId());
        if (target != null
                && SurveyDesk.action(
                        village,
                        player.getUUID(),
                        command,
                        new ServerTerrainProbe(target, data.placedBlocks()),
                        MneraRuntimeData.workplaceCatalog(),
                        MneraIds::blockExists,
                        target.getGameTime(),
                        false)) data.setDirty();
    }

    // --- Forge Event Bus Handlers ---

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        ServerLevel overworld = server.overworld();
        long gameTime = overworld.getGameTime();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        MneraConfig cfg = MneraRuntimeData.config();

        if (gameTime % 10 == 0) for (var player : server.getPlayerList().getPlayers()) {
            if (ForgeCompat.level(player) instanceof ServerLevel current) drawSites(player,current);
        }
        MneraRuntimeData.runPendingGoodsAudit();
        // 0. Keep actively negotiating Mayors stationary and facing the player every server tick
        tickActiveNegotiations(server);

        // 1. Scan for village Bells / Hubs and update Mayor elections every 100 ticks
        if (gameTime % 100L == 0L) {
            scanAndUpdateVillages(server, data, gameTime);
        }

        // 2. Virtual village economy, demand refresh, upkeep, auto-fulfillment, and Mayor plaza anchoring
        if (gameTime % 20L == 0L) {
            tickVirtualVillages(server, overworld, data, cfg, gameTime);
            tickMayorAnchors(server, data);
        }

        // 3. Gradual collision-safe construction jobs (ticks every tick; ConstructionJob throttles blocks/step)
        tickConstructionJobs(server, data);
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            S2CCatalogSyncPacket.sendToPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        ServerPlayer single = event.getPlayer();
        if (single != null) {
            S2CCatalogSyncPacket.sendToPlayer(single);
        } else {
            for (ServerPlayer player : event.getPlayerList().getPlayers()) {
                S2CCatalogSyncPacket.sendToPlayer(player);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            endMayorNegotiation(player, null);
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (event.getEntity() instanceof Player player) {
            MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
            String dim = level.dimension().location().toString();
            boolean placed = data.placedBlocks().markPlaced(dim, event.getPos());
            if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
                for (var part : multi.getReplacedBlockSnapshots()) {
                    placed |= data.placedBlocks().markPlaced(dim, part.getPos());
                }
            }
            if (player instanceof ServerPlayer sp && event.getPlacedBlock().is(MneraForgeRegistries.BEACON.get()))
                readBeacon(sp,level,event.getPos(),null,"open");
            if (player instanceof ServerPlayer owner && DepotInlet.placed(level,dim,owner,event.getPos(),data.allVillages(),data.bank())) {
                data.setDirty();
            }
            String blockId = MneraIds.blockId(event.getPlacedBlock().getBlock());
            boolean milestone = data.tiers().recordItemMilestone(
                    player.getUUID(), blockId, mod -> ModList.get() != null && ModList.get().isLoaded(mod),
                    MneraIds.ITEM_TAG_MATCHER);
            if (placed || milestone) {
                data.setDirty();
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockState state = event.getState();
        if (state.is(MneraForgeRegistries.COOPERATION_HUB_BLOCK.get())) {
            Player player = event.getPlayer();
            if (player == null || !(player.isCreative() && player.hasPermissions(2))) {
                event.setCanceled(true);
                if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(
                            Component.translatable("status.mnera.hub.protected").withStyle(ChatFormatting.RED),
                            true
                    );
                }
                return;
            }
            MoneteraForgeSavedData hubData = MoneteraForgeSavedData.get(level);
            hubData.findVillageAtHub(level.dimension().location().toString(), event.getPos()).ifPresent(v -> {
                v.setHubDeployed(false);
                hubData.setDirty();
            });
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
        if (data.placedBlocks().markRemoved(level.dimension().location().toString(), event.getPos())) {
            data.setDirty();
        }
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) {
            return;
        }
        event.getAffectedBlocks().removeIf(pos ->
                level.getBlockState(pos).is(MneraForgeRegistries.COOPERATION_HUB_BLOCK.get())
        );
    }

    @SubscribeEvent
    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        recordMilestone(event.getEntity(), event.getCrafting());
    }

    @SubscribeEvent
    public static void onItemSmelted(PlayerEvent.ItemSmeltedEvent event) {
        recordMilestone(event.getEntity(), event.getSmelting());
    }

    @SubscribeEvent
    public static void onItemPickup(EntityItemPickupEvent event) {
        recordMilestone(event.getEntity(), event.getItem().getItem());
    }

    private static void recordMilestone(Player player, ItemStack stack) {
        if (player == null || stack.isEmpty() || !(ForgeCompat.level(player) instanceof ServerLevel level)) {
            return;
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
        String id = MneraIds.itemId(stack);
        if (data.tiers().recordItemMilestone(
                player.getUUID(), id, mod -> ModList.get() != null && ModList.get().isLoaded(mod),
                MneraIds.ITEM_TAG_MATCHER)) {
            data.setDirty();
        }
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (event.getTarget().getClass() != Villager.class) {
            return;
        }
        Villager villager = (Villager) event.getTarget();
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
        CompoundTag pdata = villager.getPersistentData();
        String dim = level.dimension().location().toString();

        // Case 1: Interacting with a Village Mayor
        if (pdata.getBoolean(TAG_MAYOR) && pdata.contains(TAG_VILLAGE_ID)) {
            UUID villageId = parseUuidSafe(pdata.getString(TAG_VILLAGE_ID));
            Optional<VillageRecord> recOpt = data.getVillage(villageId);
            if (recOpt.isPresent()) {
                VillageRecord village = recOpt.get();
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                if (!village.isPartnered()) {
                    if (MarketDesk.mayor(player, village, data.bank(), data.ledger(), level.getGameTime(), data::setDirty)) return;
                    startMayorNegotiation(player, villager);
                    openMayorNegotiationScreen(player, village, villager.getUUID());
                } else {
                    villager.getNavigation().stop();
                    villager.getLookControl().setLookAt(player, 30.0F, 30.0F);
                    player.sendSystemMessage(Component.translatable(
                            "mayor.mnera.partnered_status",
                            village.getVillageName(),
                            village.getLevel(),
                            village.getVillageBalance(),
                            village.getActiveOrders().size()
                    ).withStyle(ChatFormatting.GOLD));
                }
                return;
            }
        }

        // Case 2: Any villager belonging to a partnered village has vanilla emerald trading disabled!
        Optional<VillageRecord> nearest = data.findNearestVillage(
                dim, villager.blockPosition(), VillageRecord.MAX_CONFIGURABLE_RADIUS + 12
        );
        if (nearest.isPresent() && nearest.get().isPartnered()) {
            VillageRecord nv = nearest.get();
            int scanRad = nv.effectiveVillagerScanRadius();
            BlockPos hubMc = MneraIds.toMc(nv.getHubPos());
            if (Math.abs(villager.blockPosition().getY() - hubMc.getY()) <= 24
                    && villager.blockPosition().distSqr(hubMc) <= (double) scanRad * scanRad) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                player.displayClientMessage(
                        Component.translatable("mayor.mnera.villager_redirect").withStyle(ChatFormatting.GOLD),
                        true
                );
            }
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Villager villager) || !(ForgeCompat.level(villager) instanceof ServerLevel level)) {
            return;
        }
        CompoundTag pdata = villager.getPersistentData();
        if (!pdata.getBoolean(TAG_MAYOR) || !pdata.contains(TAG_VILLAGE_ID)) {
            return;
        }
        UUID villageId = parseUuidSafe(pdata.getString(TAG_VILLAGE_ID));
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
        Optional<VillageRecord> recOpt = data.getVillage(villageId);
        if (recOpt.isEmpty()) {
            return;
        }
        VillageRecord village = recOpt.get();
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        int scanRadius = village.effectiveVillagerScanRadius();
        List<Villager> others = findLivingVillagers(level, hubPos, scanRadius, villager.getUUID());
        List<MayorElectionRules.MayorCandidate> candidates = toCandidates(others);
        long tick = level.getServer().overworld().getGameTime();

        boolean wasPaused = village.getMayorState().isPausedDueToDepopulation();
        MayorElectionRules.ElectionOutcome outcome = MayorElectionRules.onMayorDeathAndReelect(
                village.getMayorState(),
                villager.getUUID(),
                others.size(),
                candidates,
                tick
        );
        village.setPopulation(others.size());
        updateEmploymentStats(village, others, tick);
        data.setDirty();

        ACTIVE_NEGOTIATIONS.remove(villager.getUUID());
        syncMayorEntityTags(level, others, outcome.mayorUuid(), village);

        broadcastToVillageStakeholders(
                level, hubPos, village,
                Component.translatable("mayor.mnera.died", village.getVillageName()).withStyle(ChatFormatting.RED)
        );
        if (outcome.action() == MayorElectionRules.Action.ELECTED_NEW_MAYOR
                || outcome.action() == MayorElectionRules.Action.RESUMED_AND_ELECTED) {
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable("mayor.mnera.elected", village.getVillageName()).withStyle(ChatFormatting.GOLD)
            );
        } else if (outcome.action() == MayorElectionRules.Action.PAUSED_DEPOPULATED && !wasPaused) {
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable("mayor.mnera.paused_depopulated", village.getVillageName())
                            .withStyle(ChatFormatting.YELLOW)
            );
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            MneraChunkTickets.clearLevel(level);
            String dim = level.dimension().location().toString();
            ACTIVE_NEGOTIATIONS.values().removeIf(neg -> dim.equals(neg.dimensionId()));
        }
    }

    // --- Village Scanning, Mayor Election, Virtual Ticks & Gradual Construction ---

    private static void scanAndUpdateVillages(MinecraftServer server, MoneteraForgeSavedData data, long gameTime) {
        // A. Discover Bells near players
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = ForgeCompat.serverLevel(player);
            String dim = level.dimension().location().toString();
            BlockPos center = player.blockPosition();
            AABB box = new AABB(center).inflate(VILLAGE_SCAN_RADIUS);
            List<Villager> nearbyVillagers = level.getEntitiesOfClass(Villager.class, box, Villager::isAlive);
            if (nearbyVillagers.size() < MayorElectionRules.MIN_VILLAGERS_FOR_MAYOR) {
                continue;
            }
            // Find a Bell in the area if no tracked village is already within 96 blocks
            if (data.findNearestVillage(dim, center, MIN_VILLAGE_SEPARATION).isEmpty()) {
                BlockPos bellPos = findNearbyBell(level, center, 32);
                if (bellPos != null && data.findNearestVillage(dim, bellPos, MIN_VILLAGE_SEPARATION).isEmpty()) {
                    List<Villager> bellVillagers = findLivingVillagers(level, bellPos, null);
                    if (bellVillagers.size() >= MayorElectionRules.MIN_VILLAGERS_FOR_MAYOR) {
                        var style = VillageIds.biome(level.getBiome(bellPos).unwrapKey()
                                .map(k -> k.location().toString()).orElse(""));
                        VillageRecord created = new VillageRecord(
                                UUID.randomUUID(),
                                dim,
                                data.allocateDefaultVillageName(style.legacyFallback()),
                                MneraIds.toCore(bellPos),
                                style.legacyFallback()
                        );
                        created.setBiomeStyleId(style.id());
                        created.setPopulation(bellVillagers.size());
                        updateEmploymentStats(created, bellVillagers, gameTime);
                        data.putVillage(created);
                    }
                }
            }
        }

        // B. Evaluate Mayor lifecycle, population & employment stats on all tracked villages whose Hub chunk is loaded
        for (VillageRecord village : new ArrayList<>(data.allVillages())) {
            if (village.inTransit()) continue;
            ServerLevel level = resolveLevel(server, village.getDimensionId());
            if (level == null) {
                continue;
            }
            BlockPos hubPos = MneraIds.toMc(village.getHubPos());
            if (!level.hasChunkAt(hubPos)) {
                continue;
            }
            int scanRadius = village.effectiveVillagerScanRadius();
            List<Villager> villagers = findLivingVillagers(level, hubPos, scanRadius, null);
            List<MayorElectionRules.MayorCandidate> candidates = toCandidates(villagers);
            village.setPopulation(villagers.size());

            boolean wasPaused = village.getMayorState().isPausedDueToDepopulation();
            MayorElectionRules.ElectionOutcome outcome = MayorElectionRules.evaluate(
                    village.getMayorState(),
                    villagers.size(),
                    candidates,
                    gameTime
            );
            // Always synchronize Mayor tags and immediately strip any disqualified Nitwit / stale Mayors
            syncMayorEntityTags(level, villagers, outcome.mayorUuid(), village);

            // Recompute cached workforce & employment stats (with newly updated Mayor UUID)
            if (updateEmploymentStats(village, villagers, gameTime)) {
                data.setDirty();
            }
            if (village.isPartnered() && village.isHubDeployed()) {
                countWorkers(data, village, villagers);
                if (VillageLabor.tick(village, data.bank(), data.ledger(), server.overworld().getDayTime(),
                        gameTime, MoneteraForgeWorldManager::industryStackLimit)) data.setDirty();
            }

            switch (outcome.action()) {
                case ELECTED_NEW_MAYOR -> {
                    data.setDirty();
                    if (village.isPartnered()) {
                        broadcastToVillageStakeholders(
                                level, hubPos, village,
                                Component.translatable("mayor.mnera.elected", village.getVillageName())
                                        .withStyle(ChatFormatting.GOLD)
                        );
                    }
                }
                case RESUMED_AND_ELECTED -> {
                    data.setDirty();
                    broadcastToVillageStakeholders(
                            level, hubPos, village,
                            Component.translatable("mayor.mnera.resumed", village.getVillageName())
                                    .withStyle(ChatFormatting.GREEN)
                    );
                }
                case PAUSED_DEPOPULATED -> {
                    if (!wasPaused) {
                        data.setDirty();
                        if (village.isPartnered()) {
                            broadcastToVillageStakeholders(
                                    level, hubPos, village,
                                    Component.translatable("mayor.mnera.paused_depopulated", village.getVillageName())
                                            .withStyle(ChatFormatting.YELLOW)
                            );
                        }
                    }
                }
                case NO_CHANGE -> {
                    // Mayor tags already verified by syncMayorEntityTags above
                }
                default -> {
                    // INSUFFICIENT_POPULATION or WAITING_FOR_ADULT_CANDIDATE (disqualified Mayors already stripped)
                    data.setDirty();
                }
            }
        }
    }

    /** Begins an active Mayor negotiation: stops the Mayor immediately and faces {@code player}. */
    public static void startMayorNegotiation(ServerPlayer player, Villager mayor) {
        if (player == null || mayor == null || !mayor.isAlive()) {
            return;
        }
        String dim = ForgeCompat.level(mayor).dimension().location().toString();
        ACTIVE_NEGOTIATIONS.put(mayor.getUUID(), new ActiveNegotiation(mayor.getUUID(), player.getUUID(), dim));
        freezeMayorFacingPlayer(mayor, player);
    }

    /** Releases a negotiating Mayor when the menu closes, partnership is signed, or player logs out. */
    public static void endMayorNegotiation(ServerPlayer player, @Nullable UUID mayorUuid) {
        if (player == null || player.getServer() == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (mayorUuid != null) {
            ActiveNegotiation removed = ACTIVE_NEGOTIATIONS.remove(mayorUuid);
            if (removed != null) {
                releaseMayorTradingState(server, removed);
            }
            return;
        }
        List<ActiveNegotiation> toRelease = new ArrayList<>();
        ACTIVE_NEGOTIATIONS.values().removeIf(neg -> {
            if (neg.playerUuid().equals(player.getUUID())) {
                toRelease.add(neg);
                return true;
            }
            return false;
        });
        for (ActiveNegotiation neg : toRelease) {
            releaseMayorTradingState(server, neg);
        }
    }

    private static void releaseMayorTradingState(MinecraftServer server, ActiveNegotiation neg) {
        ServerLevel level = resolveLevel(server, neg.dimensionId());
        if (level == null) {
            return;
        }
        Entity e = level.getEntity(neg.mayorUuid());
        if (e instanceof Villager mayor) {
            mayor.setTradingPlayer(null);
        }
    }

    private static void tickActiveNegotiations(MinecraftServer server) {
        if (ACTIVE_NEGOTIATIONS.isEmpty()) {
            return;
        }
        for (ActiveNegotiation neg : new ArrayList<>(ACTIVE_NEGOTIATIONS.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(neg.playerUuid());
            ServerLevel level = resolveLevel(server, neg.dimensionId());
            Entity entity = level != null ? level.getEntity(neg.mayorUuid()) : null;
            if (player == null || !player.isAlive()
                    || !(player.containerMenu instanceof MayorNegotiationMenu)
                    || !(entity instanceof Villager mayor) || !mayor.isAlive()
                    || ForgeCompat.level(mayor) != ForgeCompat.level(player)
                    || mayor.distanceToSqr(player) > 256.0) {
                ACTIVE_NEGOTIATIONS.remove(neg.mayorUuid());
                if (entity instanceof Villager v && (player == null || v.getTradingPlayer() == player)) {
                    v.setTradingPlayer(null);
                }
                continue;
            }
            freezeMayorFacingPlayer(mayor, player);
        }
    }

    private static void freezeMayorFacingPlayer(Villager mayor, ServerPlayer player) {
        mayor.setTradingPlayer(player);
        mayor.getNavigation().stop();
        Vec3 vel = mayor.getDeltaMovement();
        mayor.setDeltaMovement(0.0, Math.min(0.0, vel.y), 0.0);
        mayor.getLookControl().setLookAt(player, 30.0F, 30.0F);
        double dx = player.getX() - mayor.getX();
        double dz = player.getZ() - mayor.getZ();
        if (dx * dx + dz * dz > 1.0E-4) {
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
            mayor.setYHeadRot(targetYaw);
            mayor.setYBodyRot(targetYaw);
            mayor.setYRot(targetYaw);
        }
    }

    /** Anchors each loaded village's Mayor near the Bell / Cooperation Hub plaza during daytime. */
    private static void tickMayorAnchors(MinecraftServer server, MoneteraForgeSavedData data) {
        for (VillageRecord village : data.allVillages()) {
            if (village.inTransit()) continue;
            UUID mayorUuid = village.getMayorState().getMayorEntityUuid();
            if (mayorUuid == null || ACTIVE_NEGOTIATIONS.containsKey(mayorUuid)) {
                continue;
            }
            ServerLevel level = resolveLevel(server, village.getDimensionId());
            if (level == null) {
                continue;
            }
            BlockPos hubPos = MneraIds.toMc(village.getHubPos());
            if (!level.hasChunkAt(hubPos)) {
                continue;
            }
            Entity entity = level.getEntity(mayorUuid);
            if (!(entity instanceof Villager mayor) || !mayor.isAlive()) {
                continue;
            }
            if (mayor.isSleeping() || mayor.getLastHurtByMob() != null || mayor.hurtTime > 0) {
                continue;
            }
            // Bind Brain MEETING_POINT memory to the village Bell / Cooperation Hub
            mayor.getBrain().setMemory(MemoryModuleType.MEETING_POINT, GlobalPos.of(level.dimension(), hubPos));

            if (!level.isDay()) {
                continue;
            }
            double hx = hubPos.getX() + 0.5;
            double hz = hubPos.getZ() + 0.5;
            double dx = mayor.getX() - hx;
            double dz = mayor.getZ() - hz;
            double horizDistSq = dx * dx + dz * dz;
            if (horizDistSq > 14.0 * 14.0) {
                mayor.getNavigation().moveTo(hx, hubPos.getY() + 1.0, hz, 0.55D);
            } else if (horizDistSq <= 10.0 * 10.0) {
                Player nearPlayer = level.getNearestPlayer(mayor, 5.0);
                if (nearPlayer != null && !nearPlayer.isSpectator()) {
                    mayor.getNavigation().stop();
                    mayor.getLookControl().setLookAt(nearPlayer, 30.0F, 30.0F);
                }
            }
        }
    }

    private static void tickVirtualVillages(
            MinecraftServer server,
            ServerLevel overworld,
            MoneteraForgeSavedData data,
            MneraConfig cfg,
            long gameTime
    ) {
        data.syncMacroAccountTotals();
        long dayTime = overworld.getDayTime();
        if (data.economy().macroEventRegistry().pruneExpired(gameTime) > 0) {
            data.setDirty();
        }
        // Match NeoForge: daily municipal upkeep uses monotonic gameTime so /time set cannot skip or trigger upkeep
        long currentDay = gameTime / SupplyCycleClock.TICKS_PER_DAY;
        boolean runDailyUpkeep = currentDay > data.lastUpkeepDay() && data.lastUpkeepDay() >= 0L;
        if (data.lastUpkeepDay() < 0L) {
            data.setLastUpkeepDay(currentDay);
        }

        // 1. Daily Municipal Upkeep sink runs on ALL villages with remaining treasury via strong-conservation LedgerService
        if (runDailyUpkeep) {
            long totalUpkeep = 0L;
            double clampedRate = Double.isFinite(cfg.municipalUpkeepRate())
                    ? Math.min(0.25, Math.max(0.0, cfg.municipalUpkeepRate())) : 0.0;
            for (VillageRecord v : data.allVillages()) {
                if (v.inTransit()) continue;
                if (clampedRate > 0.0 && v.getVillageBalance() > 0L) {
                    double target = VillageLevelTable.active().targetReserveFor(v.getLevel());
                    if (v.getVillageBalance() > target) {
                        long excess = (long) Math.floor(v.getVillageBalance() - target);
                        long upkeep = Math.min(v.getVillageBalance(), (long) Math.floor(excess * clampedRate));
                        if (upkeep > 0L) {
                            LedgerReceipt receipt = data.ledger().execute(LedgerTransaction.sink(
                                    null,
                                    AccountId.village(v.getVillageId()),
                                    upkeep,
                                    TransactionKind.SYSTEM_ADJUST,
                                    gameTime,
                                    "Daily Municipal Upkeep"
                            ));
                            if (receipt.success()) {
                                data.economy().reserveForExports(upkeep / 2, false);
                                totalUpkeep += upkeep;
                            }
                        }
                    }
                }
            }
            if (totalUpkeep > 0L) {
                data.setDirty();
            }
        }

        int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
        data.economy().refreshMarketEvents(gameTime);
        if (data.economy().advanceDemandCycleIfDue(dayTime, refreshTicks, gameTime).isPresent()) {
            MintOrders.close(data.bank(), data.economy());
            data.setDirty();
        }
        for (VillageRecord village : data.allVillages()) {
            if (village.district().arrivals(village, data.ledger(), data.economy(), gameTime)) data.setDirty();
            if (village.inTransit()) continue;
            if (!village.isPartnered()) {
                continue;
            }
            ServerLevel exactLevel = resolveLevel(server, village.getDimensionId());
            ServerLevel dimLevel = exactLevel != null ? exactLevel : overworld;

            // 2. Auto-Fulfill Buy Orders & Expansion Desire from Inbound 0..499
            if (gameTime % Math.max(20, cfg.autoFulfillIntervalTicks()) == 0L) {
                runAutoFulfill(data, village, gameTime);
                if (exactLevel != null && village.district().hasInlet() && DepotInlet.dispatch(exactLevel,village,
                        new ServerTerrainProbe(exactLevel,data.placedBlocks()),data.ledger(),data.economy(),data.bank())) data.setDirty();
            }

            // 3. Fixed Weekly Calendar Demand Refresh (dayTime-based; never early-reset on all-orders-completed)
            if (village.normalizeDemandRefreshAnchor(dayTime)) {
                data.setDirty();
            }
            boolean neverInitialized = !village.hasInitialOrdersGenerated();
            boolean dueForRefresh = SupplyCycleClock.isRefreshDue(
                    dayTime,
                    village.getLastDemandRefreshTick(),
                    refreshTicks,
                    neverInitialized
            );
            if (dueForRefresh && village.canGenerateOrders()) {
                if (neverInitialized) {
                    village.anchorStipendIfUnset(dayTime);
                } else if (village.finance().settleWeek(village, dayTime, refreshTicks,
                        cfg.weeklyMunicipalStipendRatio(), data.ledger(), data.economy(), gameTime, MneraIds::itemExists)) {
                    data.setDirty();
                }
                refreshVillageOrders(dimLevel, data, village, dayTime);
            }

            // 4. Periodic Expansion Desire generation
            if (!village.isExpansionPaused()
                    && village.style().isPresent()
                    && village.getActiveExpansion() == null
                    && village.getActiveConstructionJob().isEmpty()
                    && (gameTime - village.getLastExpansionTick()) >= cfg.expansionIntervalTicks()) {
                boolean hasWater = hasNearbyWaterIfLoaded(dimLevel, MneraIds.toMc(village.getHubPos()));
                RESOURCES.propose(PLANNER, village, hasWater,
                        "exp_" + gameTime + "_" + village.getOccupiedZones().size()).ifPresent(village::setActiveExpansion);
                village.setLastExpansionTick(gameTime);
                data.setDirty();
            }

            // 5. Aid Construction virtual material gathering & loaded-chunk site launch (never paused by expansionPaused!)
            tickAidProjects(exactLevel, data, village, cfg, gameTime);
        }

        if (runDailyUpkeep) {
            data.setLastUpkeepDay(currentDay);
        }
        data.syncMacroAccountTotals();
    }

    private static void runAutoFulfill(MoneteraForgeSavedData data, VillageRecord village, long gameTime) {
        BankAccountManager.AccountRef payoutAccount = resolveVillageSettlementAccount(data, village);
        boolean changed = false;

        // Auto-fulfill enabled Village Buy Orders from Inbound 0..499 (tag-aware)
        for (VillageTradeOrder order : new ArrayList<>(village.getActiveOrders())) {
            if (order.side() != OrderSide.VILLAGE_BUYS || !order.autoFulfill() || order.isCompleted()) {
                continue;
            }
            Predicate<SlotStack> slotMatcher = buildOrderSlotMatcher(order);
            int available = village.getStorage().countInInbound(slotMatcher);
            if (available <= 0) {
                continue;
            }
            if (payoutAccount == null) continue;
            VillageRecord.TradeExecutionResult res = village.executeBuyOrderAndRecord(
                    order.orderId(), available, slotMatcher, data.economy(), MneraRuntimeData.goodsCatalog());
            if (res.success() && res.executedQty() > 0) {
                data.bank().creditAccount(
                        payoutAccount,
                        res.totalCurrency(),
                        BankAccountManager.TransactionType.TRADE_SELL,
                        gameTime,
                        village.getVillageName(),
                        "Auto-Fulfill " + res.executedQty() + "x " + order.itemId()
                );
                changed = true;
            }
        }

        // Auto-fulfill enabled Expansion Desire from Inbound 0..499 & auto-launch once all materials + funds/site are ready
        ExpansionDesire exp = village.getActiveExpansion();
        if (exp != null && !exp.completed() && !village.isExpansionPaused()
                && RESOURCES.supports(village, exp)) {
            ExpansionDesire current = exp;
            if (current.autoFulfill()) {
                ExpansionDesire updated = current.pullAvailableFromInbound(village.getStorage(), MneraIds.ITEM_TAG_MATCHER);
                if (updated != current) {
                    village.setActiveExpansion(updated);
                    current = updated;
                    changed = true;
                }
            }
            if (current.allMaterialsDelivered()
                    && gameTime >= village.getNextAutoExpansionRetryTick()
                    && village.getActiveConstructionJob().isEmpty()
                    && village.getVillageBalance() >= current.constructionBudgetCost()) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                ServerLevel dimLevel = server == null ? null : resolveLevel(server, village.getDimensionId());
                if (dimLevel != null && dimLevel.hasChunkAt(MneraIds.toMc(village.getHubPos()))) {
                    ActionFeedback launched = tryLaunchExpansionConstruction(dimLevel, data, village, gameTime);
                    if (launched.success()) {
                        changed = true;
                    } else {
                        village.setNextAutoExpansionRetryTick(gameTime + 400L);
                    }
                }
            }
        }

        if (changed) {
            data.syncMacroAccountTotals();
            data.setDirty();
        }
    }

    private static void tickConstructionJobs(MinecraftServer server, MoneteraForgeSavedData data) {
        for (VillageRecord village : data.allVillages()) {
            if (village.inTransit()) continue;
            if (village.getConstructionQueue().isEmpty()) continue;
            ServerLevel level = resolveLevel(server, village.getDimensionId());
            BlockPos hub = MneraIds.toMc(village.getHubPos());
            if (level == null || !level.hasChunkAt(hub)) continue;
            var probe = village.planning().terrain(village, new ServerTerrainProbe(level, data.placedBlocks()));
            ConstructionJob job = ConstructionJob.runnable(village, probe, level.getGameTime()).orElse(null);
            if (job == null) continue;
            boolean wasBlocked = job.isBlocked();
            int previous = job.getPlacedCount();
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            ConstructionJob.StepResult step = job.tickChecked(probe, wp -> {
                BlockPos pos = MneraIds.toMc(wp.pos());
                BlockState target = MneraIds.parseBlockState(wp.blockStateSpec());
                if (target.isAir() || !wp.blockId().equals(MneraIds.blockId(target.getBlock()))
                        || !level.setBlock(pos, target, flags)) return false;
                SoundType sound = target.getSoundType(level, pos, null);
                level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS,
                        0.55F, 0.9F + RNG.nextFloat() * 0.2F);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.6,
                        pos.getZ() + 0.5, 3, 0.2, 0.2, 0.2, 0.01);
                return true;
            });
            if (previous == 0 && !step.placedBlocks().isEmpty()) {
                if (village.creditAidOnStart(job, data.economy()) > 0L) data.syncMacroAccountTotals();
            }
            if (job.isBlocked() && !wasBlocked) {
                AidConstructionProject aid = village.findAidProjectByJobId(job.getJobId()).orElse(null);
                Component message = aid != null && job.retryUnstartedAid(village)
                        ? Component.translatable("status.mnera.aid.no_site_waiting", village.getVillageName(),
                                MneraVillagerHelpers.workplaceDisplayComponent(aid.professionId(), aid.archetype(),
                                        aid.displayNameFallback(), aid.size()))
                        : Component.translatable("status.mnera.construction.blocked", village.getVillageName());
                broadcastToVillageStakeholders(level, hub, village, message.copy().withStyle(ChatFormatting.YELLOW));
                data.setDirty();
            }
            if (step.completedNow()) {
                handleConstructionCompleted(level, data, village, job, step.spawnMarkersToTrigger());
                village.pruneCompletedConstructionJobs();
            }
            if (!step.placedBlocks().isEmpty()) data.setDirty();
        }
    }

    private static void handleConstructionCompleted(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            ConstructionJob job,
            List<SpawnMarker.WorldSpawnMarker> markers
    ) {
        int popCap = MneraRuntimeData.levelTable().getSpecClamped(village.getLevel()).maxPopulationCap();
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        int scanRadius = village.effectiveVillagerScanRadius();
        int currentPop = findLivingVillagers(level, hubPos, scanRadius, null).size();

        for (SpawnMarker.WorldSpawnMarker marker : markers) {
            BlockPos spawnPos = MneraIds.toMc(marker.pos());
            if (!level.hasChunkAt(spawnPos)) {
                continue;
            }
            if (marker.kind() == SpawnMarker.MarkerKind.VILLAGER && currentPop < popCap) {
                Villager v = EntityType.VILLAGER.create(level);
                if (v != null) {
                    v.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, RNG.nextFloat() * 360F, 0F);
                    v.finalizeSpawn(level, level.getCurrentDifficultyAt(spawnPos), MobSpawnType.EVENT, null, null);
                    if (level.noCollision(v) && level.addFreshEntity(v)) currentPop++;
                }
            } else if (marker.kind() == SpawnMarker.MarkerKind.ANIMAL) {
                EntityType<?> entityType = resolveAnimalType(marker.hint());
                Entity e = entityType.create(level);
                if (e != null) {
                    e.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, RNG.nextFloat() * 360F, 0F);
                    level.addFreshEntity(e);
                }
            } else if (marker.kind() == SpawnMarker.MarkerKind.WORKSTATION) {
                MneraVillagerHelpers.assignVillagerToWorkstation(
                        level,
                        spawnPos,
                        marker.hint(),
                        village.getMayorState().getMayorEntityUuid(),
                        scanRadius
                );
            }
        }

        // Spawn an Iron Golem per 10 villagers if fewer golems than floor(pop / 10)
        int desiredGolems = currentPop / 10;
        if (desiredGolems > 0 && !CivicPlanner.isCivic(job)) {
            List<IronGolem> existing = level.getEntitiesOfClass(
                    IronGolem.class, new AABB(hubPos).inflate(scanRadius), IronGolem::isAlive
            );
            if (existing.size() < desiredGolems) {
                IronGolem golem = EntityType.IRON_GOLEM.create(level);
                if (golem != null) {
                    BlockPos origin = MneraIds.toMc(job.getOrigin());
                    golem.moveTo(origin.getX() + 0.5, origin.getY() + 1.0, origin.getZ() + 0.5, 0F, 0F);
                    golem.setPlayerCreated(false);
                    level.addFreshEntity(golem);
                }
            }
        }

        List<Villager> updatedVillagers = findLivingVillagers(level, hubPos, scanRadius, null);
        village.setPopulation(updatedVillagers.size());
        updateEmploymentStats(village, updatedVillagers, level.getServer().overworld().getGameTime());

        Optional<AidConstructionProject> aidOpt = village.findAidProjectByJobId(job.getJobId());
        if (aidOpt.isPresent()) {
            AidConstructionProject completedAid = aidOpt.get();
            if (CivicProject.releaseSiteOnCompletion(completedAid.professionId()) && completedAid.reservedZone() != null) {
                village.removeOccupiedZone(completedAid.reservedZone());
            }
            village.incrementCompletedAidCount(completedAid.professionId());
            village.removeAidProject(completedAid.projectId());
            Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                    completedAid.professionId(),
                    completedAid.archetype(),
                    completedAid.displayNameFallback(),
                    completedAid.size()
            );
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable("status.mnera.aid.completed", village.getVillageName(), wpName)
                            .withStyle(ChatFormatting.GREEN)
            );
        } else {
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable(
                            "status.mnera.expansion.completed",
                            village.getVillageName(),
                            Component.translatable(VillageIds.projectLabel(job.getProjectTypeId()))
                    ).withStyle(ChatFormatting.GREEN)
            );
        }
    }

    /** Generates a fresh weekly set of Sell & Buy orders for {@code village} anchored to {@code dayTime}. */
    public static void refreshVillageOrders(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            long dayTime
    ) {
        long safeDayTime = Math.max(0L, dayTime);
        Season season = SeasonSoftBridge.currentSeason(level);
        IndustrialTier ownerTier = data.resolveVillageOwnerTier(village);
        Set<String> ownerMilestones = data.resolveVillageOwnerMilestones(village);
        Predicate<String> modLoaded = modId -> ModList.get() != null && ModList.get().isLoaded(modId);
        MneraRuntimeData.demandGenerator().refresh(village, ownerTier, season, data.economy(),
                MneraIds::itemExists, modLoaded, MneraIds::findFirstItemIdForTag, MneraIds::findAllItemIdsForTag,
                MneraRuntimeData.workplaceCatalog(), ownerMilestones, level.getGameTime(), safeDayTime, RNG);
        data.setDirty();
    }

    /** Migrates an existing partnership lazily, leaving its weekly orders and clock intact. */
    public static void ensureProjects(ServerLevel level, MoneteraForgeSavedData data, VillageRecord village) {
        if (!village.projects().initialized() && MneraRuntimeData.demandGenerator().initializeProjects(
                village, data.economy(), MneraIds::itemExists, ModList.get()::isLoaded,
                MneraIds::findFirstItemIdForTag, MneraIds::findAllItemIdsForTag, SeasonSoftBridge.currentSeason(level),
                level.getGameTime(), RNG)) {
            data.setDirty();
        }
    }

    private static int industryStackLimit(String id) {
        if (!MneraIds.itemExists(id)) return 0;
        ItemStack item = MneraIds.createStack(id, 1, "", "");
        return item.isEmpty() ? 0 : item.getMaxStackSize();
    }

    private static void countWorkers(MoneteraForgeSavedData data, VillageRecord v, List<Villager> residents) {
        UUID mayor = v.getMayorState().getMayorEntityUuid();
        int eligible = 0;
        var villages = data.allVillages();
        for (Villager resident : residents) {
            var worker = MneraVillagerHelpers.toEmploymentSnapshot(resident);
            if (!resident.isAlive() || !worker.adult() || worker.nitwit() || resident.getUUID().equals(mayor)) continue;
            if (VillageIndustry.belongsTo(v, villages, MneraIds.toCore(resident.blockPosition()))) eligible++;
        }
        v.industry().updateWorkforce(eligible);
    }

    /** Processes one explicitly confirmed bank exchange, including remote terminal energy. */
    public static Component settleBasket(ServerPlayer player, UUID villageId, String request, @Nullable ItemStack terminal) {
        MinecraftServer server = player.getServer();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        VillageRecord v = data.getVillage(villageId).orElse(null);
        if (v == null || !canAccessVillage(player, data, v)
                || terminal != null && !CommTerminalItem.getBoundVillages(terminal).contains(villageId)) {
            return Component.translatable("status.mnera.hub.not_owner");
        }
        var result = BasketSettlement.settle(v, player.getUUID(), request, data.bank(), data.ledger(),
                data.economy(), MneraRuntimeData.goodsCatalog(), server.overworld().getDayTime(),
                server.overworld().getGameTime(), MoneteraForgeWorldManager::buildOrderSlotMatcher,
                order -> {
                    ItemStack sample = MneraIds.createStack(order.itemId(), 1, "", order.enchantSpec());
                    return sample.isEmpty() ? null : new BasketSettlement.Product(
                            MneraIds.nbtJson(sample), sample.getMaxStackSize());
                }, () -> terminal == null || CommTerminalItem.consumeAction(terminal, player,
                        TriModePowerMath.TerminalAction.REMOTE_TRADE));
        if (result.success()) {
            data.syncMacroAccountTotals();
            data.setDirty();
            CommerceProgress.cart(player, terminal != null, result);
        }
        return Component.translatable("status.mnera.basket." + result.status(), result.net());
    }

    /** Processes a confirmed recurring hire for the actual open or selected village. */
    public static Component configureIndustry(ServerPlayer player, UUID villageId, String request) {
        MinecraftServer server = player.getServer();
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        VillageRecord v = data.getVillage(villageId).orElse(null);
        if (v == null || !canManageVillage(player, data, v)) return Component.translatable("status.mnera.industry.not_owner");
        ServerLevel level = resolveLevel(server, v.getDimensionId());
        BlockPos hub = MneraIds.toMc(v.getHubPos());
        countWorkers(data, v, level != null && level.hasChunkAt(hub)
                ? findLivingVillagers(level, hub, v.effectiveVillagerScanRadius(), null) : List.of());
        String status = VillageLabor.configure(v, true, request, data.bank(), data.ledger(),
                server.overworld().getDayTime(), server.overworld().getGameTime(),
                MoneteraForgeWorldManager::industryStackLimit, player.getUUID());
        data.setDirty();
        return Component.translatable("status.mnera.industry." + status);
    }

    /** Applies one local or remote selection against the server-owned catalog. */
    public static Component selectProject(ServerPlayer player, UUID villageId, String request) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        VillageRecord v = data.getVillage(villageId).orElse(null);
        if (v == null) return Component.translatable("status.mnera.projects.unavailable");
        String status = v.projects().select(v, canManageVillage(player, data, v), request, data.bank(),
                data.economy(), MneraRuntimeData.config(), player.getServer().overworld().getGameTime(),
                MneraIds::findAllItemIdsForTag);
        data.setDirty();
        return Component.translatable("status.mnera.projects." + status);
    }

    // --- Public Player / GUI Actions ---

    /** Opens the Mayor Negotiation GUI for an unpartnered village. */
    public static void openMayorNegotiationScreen(ServerPlayer player, VillageRecord village) {
        openMayorNegotiationScreen(player, village, village.getMayorState().getMayorEntityUuid());
    }

    /** Opens the Mayor Negotiation GUI for an unpartnered village carrying {@code mayorEntityUuid}. */
    public static void openMayorNegotiationScreen(
            ServerPlayer player,
            VillageRecord village,
            @Nullable UUID mayorEntityUuid
    ) {
        NetworkHooks.openScreen(
                player,
                new SimpleMenuProvider(
                        (id, inv, p) -> new MayorNegotiationMenu(id, inv, village.getVillageId(), mayorEntityUuid),
                        Component.translatable("container.mnera.mayor_negotiation")
                ),
                buf -> {
                    buf.writeUUID(village.getVillageId());
                    buf.writeBoolean(mayorEntityUuid != null);
                    if (mayorEntityUuid != null) {
                        buf.writeUUID(mayorEntityUuid);
                    }
                }
        );
    }

    /** Computes current player resources vs required Mayor negotiation package. */
    public static NegotiationStatus evaluateNegotiation(ServerPlayer player, MoneteraForgeSavedData data) {
        return evaluateNegotiation(player, data, null);
    }

    /** Computes current player resources vs required Mayor negotiation package (including custom data-driven rules). */
    public static NegotiationStatus evaluateNegotiation(
            ServerPlayer player, MoneteraForgeSavedData data, @Nullable VillageRecord village
    ) {
        MneraConfig cfg = MneraRuntimeData.config();
        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long cashIc = MneraIds.countPlayerCash(player);
        long bankIc = data.bank().getActiveBalance(player.getUUID());
        String biomeId = village == null ? null : village.getBiomeStyle().id();
        List<NegotiationRequirementRegistry.NegotiationRequirement> activeReqs =
                activeNegotiationRequirements(biomeId);

        int reqLogs = 0;
        int reqIron = 0;
        int reqFood = 0;
        int haveLogs = countMatchingItems(player.getInventory(), s -> MneraIds.matchesItemOrTag(s, "#minecraft:logs"));
        int haveIron = countMatchingItems(player.getInventory(), s -> MneraIds.matchesItemOrTag(s, "#ingots/iron"));
        int haveFood = countMatchingItems(player.getInventory(), MoneteraForgeWorldManager::isBasicNegotiationFood);
        boolean extraMet = true;

        for (NegotiationRequirementRegistry.NegotiationRequirement req : activeReqs) {
            if ("mnera:logs".equals(req.id())) {
                reqLogs = req.count();
                haveLogs = countMatchingItems(player.getInventory(), s -> matchesNegotiationRequirement(s, req));
            } else if ("mnera:iron".equals(req.id())) {
                reqIron = req.count();
                haveIron = countMatchingItems(player.getInventory(), s -> matchesNegotiationRequirement(s, req));
            } else if ("mnera:food".equals(req.id())) {
                reqFood = req.count();
                haveFood = countMatchingItems(player.getInventory(), s -> matchesNegotiationRequirement(s, req));
            } else {
                int have = countMatchingItems(player.getInventory(), s -> matchesNegotiationRequirement(s, req));
                if (have < req.count()) {
                    extraMet = false;
                }
            }
        }
        return new NegotiationStatus(
                cashIc, bankIc, MintOrders.cost(data.bank(), player.getUUID(), cfg.negotiationCostUc()),
                haveLogs, reqLogs,
                haveIron, reqIron,
                haveFood, reqFood,
                extraMet
        );
    }

    private static List<NegotiationRequirementRegistry.NegotiationRequirement> activeNegotiationRequirements(
            @Nullable String biomeId
    ) {
        List<NegotiationRequirementRegistry.NegotiationRequirement> all =
                NegotiationRequirementRegistry.global().requirementsForBiome(biomeId);
        List<NegotiationRequirementRegistry.NegotiationRequirement> active = new ArrayList<>(all.size());
        for (NegotiationRequirementRegistry.NegotiationRequirement req : all) {
            if (req.requiredModId() == null
                    || (ModList.get() != null && ModList.get().isLoaded(req.requiredModId()))) {
                active.add(req);
            }
        }
        return active;
    }

    private static boolean matchesNegotiationRequirement(
            ItemStack stack, NegotiationRequirementRegistry.NegotiationRequirement req
    ) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if ("mnera:food".equals(req.id()) && isBasicNegotiationFood(stack)) {
            return true;
        }
        return MneraIds.matchesItemOrTag(stack, req.spec());
    }

    /** Signs a formal village partnership, consumes supplies, replaces Bell with Cooperation Hub, and generates Lv 1 orders. */
    public static ActionFeedback signPartnership(ServerPlayer player, UUID villageId) {
        ServerLevel level = ForgeCompat.serverLevel(player);
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
        Optional<VillageRecord> recOpt = data.getVillage(villageId);
        if (recOpt.isEmpty()) {
            return new ActionFeedback(false, "status.mnera.negotiation.missing_requirements");
        }
        VillageRecord village = recOpt.get();
        if (village.isPartnered()) {
            return new ActionFeedback(true, "status.mnera.hub.partnership_signed", village.getVillageName());
        }
        MneraConfig cfg = MneraRuntimeData.config();
        long dayTime = level.getServer().overworld().getDayTime();
        long tick = level.getServer().overworld().getGameTime();
        if (village.normalizeDemandRefreshAnchor(dayTime)) {
            data.setDirty();
        }
        int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
        long resignCooldown = village.remainingResignCooldownTicks(tick, refreshTicks);
        if (resignCooldown > 0L) {
            return new ActionFeedback(
                    false, "status.mnera.negotiation.resign_cooldown", formatRemainingMcTime(resignCooldown)
            );
        }
        NegotiationStatus status = evaluateNegotiation(player, data, village);
        if (!status.allMet()) {
            return new ActionFeedback(false, "status.mnera.negotiation.missing_requirements");
        }

        // 1. Deduct currency (cash first, remainder from active bank settlement account)
        long requiredIc = status.requiredIc();
        long payFromCash = Math.min(requiredIc, status.cashIc());
        long payFromBank = requiredIc - payFromCash;
        BankAccountManager.AccountRef activeRef = data.bank().resolveSettlementAccount(player.getUUID());
        var refund = MneraIds.CASH.payout(payFromCash);
        if (payFromCash > 0L) {
            if (refund.isEmpty() || !MneraIds.consumePhysicalCash(player, null, payFromCash, MheraBridge.isLoaded())) {
                return new ActionFeedback(false, "status.mnera.negotiation.missing_requirements");
            }
        }
        if (payFromBank > 0L) {
            BankAccountManager.BankResult res = data.bank().debitAccount(
                    activeRef, payFromBank, BankAccountManager.TransactionType.NEGOTIATION,
                    tick, village.getVillageName(), "Village Partnership Capital"
            );
            if (!res.success()) {
                if (payFromCash > 0L) {
                    CashTransactions.give(player, refund);
                }
                return new ActionFeedback(false, "status.mnera.negotiation.missing_requirements");
            }
        }

        // 2. Establish partnership (dispatches PartnershipLifecycleEvent.Pre/Post; roll back currency if cancelled)
        String companyId = activeRef.scope() == BankAccountManager.AccountScope.COMPANY ? activeRef.accountId() : null;
        village.establishPartnershipWithWorkingCapital(
                player.getUUID(), companyId, requiredIc, cfg.initialVillageWorkingCapital()
        );
        if (!village.isPartnered()) {
            if (payFromCash > 0L) {
                CashTransactions.give(player, refund);
            }
            if (payFromBank > 0L) {
                data.bank().creditAccount(
                        activeRef, payFromBank, BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        tick, village.getVillageName(), "Partnership Cancelled Refund"
                );
            }
            return new ActionFeedback(false, "status.mnera.negotiation.missing_requirements");
        }
        if (payFromCash > 0L) {
            data.economy().recordCashPaidToVillage(payFromCash);
        }

        MintOrders.signed(data.bank(), player.getUUID());
        // 3. Consume all active data-driven startup supplies
        for (NegotiationRequirementRegistry.NegotiationRequirement req :
                activeNegotiationRequirements(village.getBiomeStyle().id())) {
            consumeMatchingItems(player.getInventory(), s -> matchesNegotiationRequirement(s, req), req.count());
        }
        village.setHubDeployed(true);
        village.anchorStipendIfUnset(dayTime);

        ServerLevel villageLevel = resolveLevel(level.getServer(), village.getDimensionId());
        if (villageLevel == null) {
            villageLevel = level;
        }
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        registerExistingVillageZones(villageLevel, village, hubPos);

        // 4. Replace village Bell with blast-proof Cooperation Hub bound to villageId
        if (villageLevel.hasChunkAt(hubPos)) {
            villageLevel.setBlock(hubPos, MneraForgeRegistries.COOPERATION_HUB_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (villageLevel.getBlockEntity(hubPos) instanceof CooperationHubBlockEntity hubBe) {
                hubBe.setVillageId(village.getVillageId());
            }
            villageLevel.playSound(null, hubPos, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 1.0F, 1.0F);
        }

        // 5. Generate initial orders (or refresh only if weekly cycle is due) & release negotiating Mayor
        if (SupplyCycleClock.isRefreshDue(
                dayTime, village.getLastDemandRefreshTick(), refreshTicks, !village.hasInitialOrdersGenerated())) {
            refreshVillageOrders(villageLevel, data, village, dayTime);
        }
        endMayorNegotiation(player, village.getMayorState().getMayorEntityUuid());
        data.syncMacroAccountTotals();
        data.setDirty();
        CommerceProgress.partnership(player);
        return new ActionFeedback(true, "status.mnera.hub.partnership_signed", village.getVillageName());
    }

    /** Executes a player purchasing from a {@link OrderSide#VILLAGE_SELLS} order (cash or bank settlement). */
    public static ActionFeedback executeSellOrder(
            ServerPlayer player,
            UUID villageId,
            String orderId,
            int requestedQty,
            boolean useBank,
            @Nullable Container cashSlot
    ) {
        return executeSellOrder(player, villageId, orderId, requestedQty, useBank, cashSlot, null);
    }

    /**
     * Executes a player purchasing from a {@link OrderSide#VILLAGE_SELLS} order, validating
     * Outbound capacity and player balance BEFORE deducting {@code terminalStack} 200 FE.
     */
    public static ActionFeedback executeSellOrder(
            ServerPlayer player,
            UUID villageId,
            String orderId,
            int requestedQty,
            boolean useBank,
            @Nullable Container cashSlot,
            @Nullable ItemStack terminalStack
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        VillageRecord village = vOpt.get();
        Optional<VillageTradeOrder> oOpt = village.findOrder(orderId);
        if (oOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        VillageTradeOrder order = oOpt.get();
        if (order.side() != OrderSide.VILLAGE_SELLS || order.isCompleted()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        int qty = Math.min(Math.max(1, requestedQty), order.remainingQty());
        if (qty <= 0) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }

        ItemStack sample = MneraIds.createStack(order.itemId(), 1, "", order.enchantSpec());
        int maxStack = sample.isEmpty() ? 64 : sample.getMaxStackSize();
        String nbtJson = MneraIds.nbtJson(sample);
        if (!village.getStorage().canFitInOutbound(order.itemId(), qty, nbtJson, maxStack)) {
            return new ActionFeedback(false, "status.mnera.hub.outbound_full");
        }

        long availableBudget;
        if (useBank) {
            data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
            availableBudget = data.bank().getActiveBalance(player.getUUID());
        } else {
            availableBudget = MneraIds.CASH.availableCash(player, cashSlot, 0);
        }
        if (availableBudget < order.totalPriceFor(qty)) {
            return new ActionFeedback(false, "status.mnera.atm.insufficient_balance");
        }
        if (terminalStack != null
                && !player.isCreative()
                && !TriModePowerMath.canAffordTerminalAction(
                        CommTerminalItem.getStoredFe(terminalStack), TriModePowerMath.TerminalAction.REMOTE_TRADE)) {
            return new ActionFeedback(false, "status.mnera.terminal.low_power");
        }

        // Execute budget-bounded sell order (dispatches TradeSettlementEvent.Pre/Post and respects price overrides)
        VillageRecord.TradeExecutionResult res = village.executeSellOrderToOutbound(
                orderId, qty, nbtJson, maxStack, availableBudget,
                amount -> useBank || MneraIds.CASH.collect(player, cashSlot, 0, amount)
        );
        if (!res.success()) {
            return switch (res.failureCode()) {
                case OUTBOUND_FULL -> new ActionFeedback(false, "status.mnera.hub.outbound_full");
                case INSUFFICIENT_VILLAGE_FUNDS -> new ActionFeedback(false, "status.mnera.atm.insufficient_balance");
                default -> new ActionFeedback(
                        false,
                        (res.failureReason() != null && res.failureReason().startsWith("status."))
                                ? res.failureReason() : "gui.mnera.hub.no_orders"
                );
            };
        }

        long settledCost = res.totalCurrency();
        long tick = player.getServer().overworld().getGameTime();
        if (useBank) {
            BankAccountManager.AccountRef ref = data.bank().resolveSettlementAccount(player.getUUID());
            BankAccountManager.BankResult debit = data.bank().debitAccount(
                    ref, settledCost, BankAccountManager.TransactionType.TRADE_BUY,
                    tick, village.getVillageName(), ""
            );
            if (!debit.success()) {
                village.adjustVillageBalance(-settledCost);
                return new ActionFeedback(false, debit.errorKey());
            }
        } else {
            data.economy().recordCashPaidToVillage(settledCost);
        }

        if (terminalStack != null) {
            CommTerminalItem.consumeAction(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_TRADE);
        }

        long basePrice = MneraRuntimeData.goodsCatalog()
                .findOrderGood(order.displayHint(), order.itemId(), false)
                .map(TradeGood::basePrice).orElse(order.unitPrice());
        data.economy().recordTrade(order.itemId(), res.executedQty(), basePrice, false, res.totalCurrency());
        data.syncMacroAccountTotals();
        data.setDirty();
        CommerceProgress.purchase(player, terminalStack != null);
        return new ActionFeedback(true, "status.mnera.hub.order_fulfilled", settledCost);
    }

    /** Executes a player fulfilling a {@link OrderSide#VILLAGE_BUYS} order from Hub Inbound slots (or player inv). */
    public static ActionFeedback executeBuyOrder(
            ServerPlayer player,
            UUID villageId,
            String orderId,
            int requestedQty,
            boolean useBank,
            boolean allowPlayerInventoryFallback
    ) {
        return executeBuyOrder(player, villageId, orderId, requestedQty, useBank, allowPlayerInventoryFallback, null);
    }

    /**
     * Executes a player fulfilling a {@link OrderSide#VILLAGE_BUYS} order using tag-aware matching,
     * checking village treasury affordability and Inbound stock BEFORE pulling from player inventory
     * or deducting {@code terminalStack} 200 FE.
     */
    public static ActionFeedback executeBuyOrder(
            ServerPlayer player,
            UUID villageId,
            String orderId,
            int requestedQty,
            boolean useBank,
            boolean allowPlayerInventoryFallback,
            @Nullable ItemStack terminalStack
    ) {
        boolean isTerminal = terminalStack != null || !allowPlayerInventoryFallback;
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        VillageRecord village = vOpt.get();
        Optional<VillageTradeOrder> oOpt = village.findOrder(orderId);
        if (oOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        VillageTradeOrder order = oOpt.get();
        if (order.side() != OrderSide.VILLAGE_BUYS || order.isCompleted()) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }
        int desired = Math.min(Math.max(1, requestedQty), order.remainingQty());
        if (desired <= 0) {
            return new ActionFeedback(false, "gui.mnera.hub.no_orders");
        }

        // 1. Check village funds affordability FIRST (before pulling player items or deducting Terminal FE)
        int affordableQty = (int) Math.min(Integer.MAX_VALUE, village.getVillageBalance() / Math.max(1L, order.unitPrice()));
        if (affordableQty <= 0) {
            return new ActionFeedback(
                    false,
                    "status.mnera.hub.village_low_funds_detail",
                    village.getVillageBalance(),
                    order.unitPrice()
            );
        }

        // 2. Both the warehouse and player inventory must use the same live delivery rules.
        Predicate<SlotStack> slotMatcher = buildOrderSlotMatcher(order);
        Predicate<ItemStack> stackMatcher = buildOrderStackMatcher(order);

        // 3. At local Hub, pull at most (min(desired, affordableQty) - currentMatchingInbound) from player inv
        int cappedTarget = Math.min(desired, affordableQty);
        int currentMatchingInbound = village.getStorage().countInInbound(slotMatcher);
        if (allowPlayerInventoryFallback && currentMatchingInbound < cappedTarget) {
            int need = cappedTarget - currentMatchingInbound;
            pullMatchingItemsFromPlayerIntoInbound(player.getInventory(), village, stackMatcher, need);
            currentMatchingInbound = village.getStorage().countInInbound(slotMatcher);
        }

        // 4. Verify matching Inbound stock > 0 BEFORE deducting Terminal 200 FE (never falsely report low funds!)
        if (currentMatchingInbound <= 0) {
            return new ActionFeedback(
                    false,
                    isTerminal ? "status.mnera.terminal.insufficient_goods" : "status.mnera.hub.insufficient_goods"
            );
        }

        // 5. Verify Terminal FE before settling (free in Creative mode)
        if (terminalStack != null
                && !player.isCreative()
                && !TriModePowerMath.canAffordTerminalAction(
                        CommTerminalItem.getStoredFe(terminalStack), TriModePowerMath.TerminalAction.REMOTE_TRADE)) {
            return new ActionFeedback(false, "status.mnera.terminal.low_power");
        }

        List<ItemStack> payout = new ArrayList<>();
        VillageRecord.TradeExecutionResult res = village.executeBuyOrderAndRecord(
                orderId, cappedTarget, slotMatcher, data.economy(), MneraRuntimeData.goodsCatalog(),
                amount -> useBank || payout.addAll(MneraIds.CASH.payout(amount)));
        if (!res.success()) {
            if ("status.mnera.basket.payroll".equals(res.failureReason())) {
                return new ActionFeedback(false, res.failureReason());
            }
            return switch (res.failureCode()) {
                case INSUFFICIENT_INBOUND_ITEMS -> new ActionFeedback(
                        false,
                        isTerminal ? "status.mnera.terminal.insufficient_goods" : "status.mnera.hub.insufficient_goods"
                );
                case INSUFFICIENT_VILLAGE_FUNDS -> new ActionFeedback(
                        false,
                        "status.mnera.hub.village_low_funds_detail",
                        village.getVillageBalance(),
                        order.unitPrice()
                );
                case OUTBOUND_FULL -> new ActionFeedback(false, "status.mnera.hub.outbound_full");
                default -> new ActionFeedback(
                        false,
                        (res.failureReason() != null && res.failureReason().startsWith("status."))
                                ? res.failureReason() : "gui.mnera.hub.no_orders"
                );
            };
        }
        if (terminalStack != null) {
            CommTerminalItem.consumeAction(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_TRADE);
        }

        long tick = player.getServer().overworld().getGameTime();
        if (useBank) {
            data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
            BankAccountManager.AccountRef ref = data.bank().resolveSettlementAccount(player.getUUID());
            data.bank().creditAccount(
                    ref, res.totalCurrency(), BankAccountManager.TransactionType.TRADE_SELL,
                    tick, village.getVillageName(), ""
            );
        } else {
            CashTransactions.give(player, payout);
            data.economy().recordVillagePaidCash(res.totalCurrency());
        }

        data.syncMacroAccountTotals();
        data.setDirty();
        CommerceProgress.delivery(player, terminalStack != null);
        return new ActionFeedback(true, "status.mnera.hub.order_fulfilled", res.totalCurrency());
    }

    /** Toggles per-order auto-fulfill flag. */
    public static boolean toggleOrderAutoFulfill(MinecraftServer server, UUID villageId, String orderId) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(server);
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return false;
        }
        VillageRecord village = vOpt.get();
        Optional<VillageTradeOrder> oOpt = village.findOrder(orderId);
        if (oOpt.isEmpty()) {
            return false;
        }
        VillageTradeOrder updated = oOpt.get().withAutoFulfill(!oOpt.get().autoFulfill());
        village.updateOrder(updated);
        data.setDirty();
        return true;
    }

    /** Attempts to upgrade a partnered village to {@code level + 1}, burning the municipal capital sink. */
    public static ActionFeedback upgradeVillage(ServerPlayer player, UUID villageId) {
        return upgradeVillage(player, villageId, null);
    }

    /** Attempts to upgrade a partnered village, validating eligibility BEFORE deducting {@code terminalStack} 400 FE. */
    public static ActionFeedback upgradeVillage(
            ServerPlayer player,
            UUID villageId,
            @Nullable ItemStack terminalStack
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "status.mnera.hub.upgrade_failed");
        }
        VillageRecord village = vOpt.get();
        if (!village.evaluateUpgrade(MneraRuntimeData.levelTable()).eligible()) {
            return new ActionFeedback(false, "status.mnera.hub.upgrade_failed");
        }
        if (terminalStack != null
                && !player.isCreative()
                && !TriModePowerMath.canAffordTerminalAction(
                        CommTerminalItem.getStoredFe(terminalStack),
                        TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
            return new ActionFeedback(false, "status.mnera.terminal.low_power");
        }
        int levelBefore = village.getLevel();
        long burned = village.tryUpgrade(MneraRuntimeData.levelTable());
        if (village.getLevel() <= levelBefore) {
            return new ActionFeedback(false, "status.mnera.hub.upgrade_failed");
        }
        if (terminalStack != null) {
            CommTerminalItem.consumeAction(
                    terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION
            );
        }
        if (burned > 0L) {
            data.economy().recordVillageMoneySink(burned);
        }
        data.syncMacroAccountTotals();
        data.setDirty();
        CommerceProgress.upgrade(player);
        return new ActionFeedback(
                true,
                "status.mnera.hub.upgraded",
                village.getVillageName(),
                village.getLevel(),
                Component.translatable("level.mnera." + village.getLevel())
        );
    }

    /** Pulls available expansion materials from Hub Inbound (and player inventory if at Hub) and starts construction when ready. */
    public static ActionFeedback deliverExpansionMaterials(
            ServerPlayer player,
            UUID villageId,
            boolean pullFromPlayerInventory
    ) {
        return deliverExpansionMaterials(player, villageId, pullFromPlayerInventory, null);
    }

    /** Pulls available expansion materials and starts construction, returning accurate expansion fund errors. */
    public static ActionFeedback deliverExpansionMaterials(
            ServerPlayer player,
            UUID villageId,
            boolean pullFromPlayerInventory,
            @Nullable ItemStack terminalStack
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.expansion.none");
        }
        VillageRecord village = vOpt.get();
        ExpansionDesire exp = village.getActiveExpansion();
        if (exp != null && !RESOURCES.supports(village, exp)) {
            return new ActionFeedback(false, "status.mnera.expansion.no_site");
        }
        if (exp == null) {
            // Propose a fresh desire immediately so player can trigger expansion on demand
            ServerLevel dimLevel = resolveLevel(player.getServer(), village.getDimensionId());
            boolean hasWater = dimLevel != null && hasNearbyWaterIfLoaded(dimLevel, MneraIds.toMc(village.getHubPos()));
            exp = RESOURCES.propose(PLANNER, village, hasWater,
                    "exp_" + player.getServer().overworld().getGameTime()).orElse(null);
            if (exp == null) return new ActionFeedback(false, "status.mnera.expansion.no_site");
            village.setActiveExpansion(exp);
            data.setDirty();
        }

        if (exp.allMaterialsDelivered() && village.getVillageBalance() < exp.constructionBudgetCost()) {
            return new ActionFeedback(
                    false,
                    "status.mnera.expansion.low_funds",
                    exp.constructionBudgetCost(),
                    village.getVillageBalance()
            );
        }

        // Guard Comm Terminal 400 FE when no remaining expansion materials exist in Hub Inbound
        if (terminalStack != null && !exp.allMaterialsDelivered()) {
            boolean hasAnyInbound = false;
            for (String reqItemId : exp.remainingMaterials().keySet()) {
                if (ExpansionDesire.countAvailableInInbound(
                        village.getStorage(), reqItemId, MneraIds.ITEM_TAG_MATCHER) > 0) {
                    hasAnyInbound = true;
                    break;
                }
            }
            if (!hasAnyInbound) {
                return new ActionFeedback(
                        false,
                        "status.mnera.expansion.missing_materials",
                        buildMissingMaterialsComponent(exp)
                );
            }
        }

        if (terminalStack != null
                && !CommTerminalItem.consumeAction(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
            return new ActionFeedback(false, "status.mnera.terminal.low_power");
        }

        int deliveredBefore = totalDelivered(exp);
        if (pullFromPlayerInventory) {
            for (var entry : exp.remainingMaterials().entrySet()) {
                pullExpansionMaterialFromPlayerIntoInbound(
                        player.getInventory(), village, entry.getKey(), entry.getValue()
                );
            }
        }
        ExpansionDesire updated = exp.pullAvailableFromInbound(village.getStorage(), MneraIds.ITEM_TAG_MATCHER);
        village.setActiveExpansion(updated);
        data.setDirty();

        if (!updated.allMaterialsDelivered()) {
            boolean deliveredAny = totalDelivered(updated) > deliveredBefore;
            return new ActionFeedback(
                    deliveredAny,
                    deliveredAny
                            ? "status.mnera.expansion.delivered_partial"
                            : "status.mnera.expansion.missing_materials",
                    buildMissingMaterialsComponent(updated)
            );
        }
        if (village.getVillageBalance() < updated.constructionBudgetCost()) {
            return new ActionFeedback(
                    false,
                    "status.mnera.expansion.low_funds",
                    updated.constructionBudgetCost(),
                    village.getVillageBalance()
            );
        }
        ServerLevel dimLevel = resolveLevel(player.getServer(), village.getDimensionId());
        if (dimLevel == null) {
            return new ActionFeedback(false, "status.mnera.expansion.no_site");
        }
        return tryLaunchExpansionConstruction(dimLevel, data, village, player.getServer().overworld().getGameTime());
    }

    private static int totalDelivered(ExpansionDesire desire) {
        int sum = 0;
        for (int qty : desire.deliveredMaterials().values()) {
            sum += Math.max(0, qty);
        }
        return sum;
    }

    /** Builds a client-translatable comma-separated list of missing expansion materials ({@code <Item> ×N}). */
    private static MutableComponent buildMissingMaterialsComponent(ExpansionDesire desire) {
        MutableComponent list = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> entry : desire.remainingMaterials().entrySet()) {
            if (!first) {
                list.append(Component.literal(", "));
            }
            first = false;
            Item item = MneraIds.getItem(entry.getKey());
            Component itemName = item != null
                    ? Component.translatable(item.getDescriptionId())
                    : Component.literal(entry.getKey());
            list.append(itemName).append(Component.literal(" \u00D7" + entry.getValue()));
        }
        return list;
    }

    /** Plans and launches gradual construction for the village's current {@link ExpansionDesire}. */
    public static ActionFeedback tryLaunchExpansionConstruction(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            long gameTime
    ) {
        ExpansionDesire exp = village.getActiveExpansion();
        if (exp == null || !RESOURCES.supports(village, exp)) {
            return new ActionFeedback(false, "gui.mnera.expansion.none");
        }
        ServerTerrainProbe probe = new ServerTerrainProbe(level, data.placedBlocks());
        String jobId = "job_" + gameTime + "_" + village.getOccupiedZones().size();
        ExpansionPlanner.PlanResult plan = PLANNER.planRegistered(village, exp.projectTypeId(), probe, jobId);
        if (!plan.success()) {
            return new ActionFeedback(false, "status.mnera.expansion.no_site");
        }
        if (Long.MAX_VALUE - exp.constructionBudgetCost() < plan.job().earthworksCost())
            return new ActionFeedback(false, "status.mnera.expansion.no_site");
        long cost = exp.constructionBudgetCost() + plan.job().earthworksCost();
        if (cost > 0L) {
            LedgerReceipt receipt = data.ledger().execute(LedgerTransaction.sink(
                    null,
                    AccountId.village(village.getVillageId()),
                    cost,
                    TransactionKind.SYSTEM_ADJUST,
                    gameTime,
                    "Village Expansion: " + exp.projectTypeId()
            ));
            if (!receipt.success()) {
                return new ActionFeedback(false, "status.mnera.expansion.low_funds", cost, village.getVillageBalance());
            }
        }
        PLANNER.commitPlan(village, plan, gameTime);
        village.setActiveExpansion(null);
        data.syncMacroAccountTotals();
        data.setDirty();

        Component projName = Component.translatable(VillageIds.projectLabel(exp.projectTypeId()));
        broadcastToVillageStakeholders(
                level, MneraIds.toMc(village.getHubPos()), village,
                Component.translatable("status.mnera.expansion.started", village.getVillageName(), projName)
                        .withStyle(ChatFormatting.AQUA)
        );
        return new ActionFeedback(true, "status.mnera.expansion.started", village.getVillageName(), projName);
    }

    /** Admin/command helper that plans & enqueues an expansion immediately without requiring materials. */
    public static ActionFeedback forcePlanExpansion(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            @Nullable ProjectType forcedType
    ) {
        return forcePlanRegisteredExpansion(level, data, village, forcedType == null ? null : forcedType.name());
    }

    /** Plans a registered project by stable ID, or selects an eligible one if omitted. */
    public static ActionFeedback forcePlanRegisteredExpansion(
            ServerLevel level, MoneteraForgeSavedData data, VillageRecord village, @Nullable String forcedType
    ) {
        long gameTime = level.getServer().overworld().getGameTime();
        String type = forcedType != null ? forcedType : PLANNER.selectNextProject(
                village, hasNearbyWaterIfLoaded(level, MneraIds.toMc(village.getHubPos()))).id();
        boolean wasPaused = village.isExpansionPaused();
        village.setExpansionPaused(false);
        ServerTerrainProbe probe = new ServerTerrainProbe(level, data.placedBlocks());
        ExpansionPlanner.PlanResult plan;
        try {
            plan = PLANNER.planRegistered(village, type, probe, "cmd_job_" + gameTime);
        } finally {
            village.setExpansionPaused(wasPaused);
        }
        if (!plan.success()) {
            return new ActionFeedback(false, "status.mnera.expansion.no_site");
        }
        PLANNER.commitPlan(village, plan, gameTime);
        data.setDirty();
        return new ActionFeedback(
                true,
                "status.mnera.expansion.started",
                village.getVillageName(),
                Component.translatable(VillageIds.projectLabel(plan.job().getProjectTypeId()))
        );
    }

    /**
     * Player-funded Aid Construction commissioning action shared by Cooperation Hub (bank or cash)
     * and Commerce Comm Terminal (bank + 400 FE). Validates village eligibility, queue capacity,
     * workplace spec, level unlock, live CPI funds, and loaded-chunk site availability BEFORE
     * deducting Terminal FE or charging currency.
     */
    public static ActionFeedback startAidConstruction(
            ServerPlayer player,
            UUID villageId,
            String professionId,
            WorkplaceSize size,
            boolean useBank,
            @Nullable Container cashSlot,
            @Nullable ItemStack terminalStack
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        MneraConfig cfg = MneraRuntimeData.config();
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty() || !vOpt.get().isPartnered()) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        VillageRecord village = vOpt.get();
        if (village.getMayorState().isPausedDueToDepopulation()) {
            return new ActionFeedback(false, "gui.mnera.hub.paused_depopulated");
        }
        if (village.getAidProjects().size() >= cfg.maxQueuedAidProjects()) {
            return new ActionFeedback(false, "status.mnera.aid.queue_full", cfg.maxQueuedAidProjects());
        }

        String rawProf = professionId == null ? "" : professionId.trim();
        Optional<WorkplaceSpec> specOpt = MneraRuntimeData.workplaceCatalog().getAidById(rawProf);
        if (specOpt.isEmpty() || !specOpt.get().enabled()
                || !specOpt.get().hasArchetype() || !RESOURCES.supports(village)
                || !MneraIds.blockExists(specOpt.get().workstationBlockId())) {
            return new ActionFeedback(false, "status.mnera.aid.unknown_profession", rawProf);
        }
        WorkplaceSpec spec = specOpt.get();
        WorkplaceSize effectiveSize = size == null ? WorkplaceSize.SMALL : size;
        if (!spec.isUnlockedAtLevel(village.getLevel(), effectiveSize)) {
            return new ActionFeedback(false, "status.mnera.aid.level_locked", spec.minVillageLevel(effectiveSize));
        }
        if (!village.canStartAidForProfession(spec.professionId())) {
            return new ActionFeedback(
                    false, "status.mnera.aid.profession_limit", WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION
            );
        }

        data.syncMacroAccountTotals();
        int priorBuilds = village.getTotalAidCountForProfession(spec.professionId());
        long costIc = WorkplaceCatalog.quoteCostUc(spec, effectiveSize, data.economy().computeCpi(), cfg, priorBuilds);
        boolean payBank = terminalStack != null || useBank;

        // Validate player funds BEFORE site preview or Terminal 400 FE deduction
        if (payBank) {
            data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
            if (data.bank().getActiveBalance(player.getUUID()) < costIc) {
                return new ActionFeedback(false, "status.mnera.atm.insufficient_balance");
            }
        } else {
            long cash = MneraIds.CASH.availableCash(player, cashSlot, 0);
            if (cash < costIc) {
                return new ActionFeedback(false, "status.mnera.atm.insufficient_balance");
            }
        }

        // If Hub chunk IS loaded, pre-check site availability and pre-reserve footprint (no charge if no site!)
        ServerLevel dimLevel = resolveLevel(player.getServer(), village.getDimensionId());
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        Aabb3i preReservedZone = null;
        if (dimLevel != null && dimLevel.hasChunkAt(hubPos)) {
            ServerTerrainProbe probe = new ServerTerrainProbe(dimLevel, data.placedBlocks());
            ExpansionPlanner.PlanResult preview = CivicPlanner.planAid(
                    PLANNER, village, spec, effectiveSize, probe, "aid_preview", null);
            if (!preview.success()) {
                return new ActionFeedback(false, "status.mnera.aid.no_site");
            }
            preReservedZone = preview.reservedZone();
        }

        long tick = player.getServer().overworld().getGameTime();
        var ref = data.bank().resolveSettlementAccount(player.getUUID());
        String payerCompanyId = payBank && ref.scope() == BankAccountManager.AccountScope.COMPANY
                ? ref.accountId() : null;
        String projectId = "aid_" + tick + "_" + RNG.nextInt(100_000);
        var zone = preReservedZone;
        int requiredTicks = effectiveSize.gatherTicks(cfg);
        var project = RESOURCES.prepareAid(village, () -> AidConstructionProject.create(
                projectId, spec, effectiveSize, village.getBiomeStyle(), costIc, requiredTicks,
                zone, player.getUUID(), payerCompanyId, !payBank, village.palette())).orElse(null);
        if (project == null) return new ActionFeedback(false, "status.mnera.aid.no_site");

        // Deduct Terminal 400 FE ONLY after all eligibility, funds, and site checks pass (free in Creative mode)
        if (terminalStack != null
                && !CommTerminalItem.consumeAction(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
            return new ActionFeedback(false, "status.mnera.terminal.low_power");
        }

        if (payBank) {
            LedgerReceipt receipt = data.ledger().execute(LedgerTransaction.sink(
                    null,
                    ref.toAccountId(),
                    costIc,
                    TransactionKind.TRADE_BUY,
                    tick,
                    "Aid Construction: " + spec.professionId()
            ));
            if (!receipt.success()) {
                return new ActionFeedback(false, receipt.errorKey() != null ? receipt.errorKey() : "status.mnera.atm.insufficient_balance");
            }
        } else {
            if (!MneraIds.consumePhysicalCash(player, cashSlot, costIc, MheraBridge.isLoaded())) {
                return new ActionFeedback(false, "status.mnera.atm.insufficient_balance");
            }
            data.economy().recordMoneySink(costIc);
        }

        if (preReservedZone != null) {
            village.addOccupiedZone(preReservedZone);
        }
        village.addAidProject(project);
        data.syncMacroAccountTotals();
        data.setDirty();

        Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                spec.professionId(), spec.archetype(), spec.displayNameFallback(), effectiveSize
        );
        if (dimLevel != null) {
            broadcastToVillageStakeholders(
                    dimLevel, hubPos, village,
                    Component.translatable("status.mnera.aid.started", village.getVillageName(), wpName, costIc)
                            .withStyle(ChatFormatting.AQUA)
            );
        }
        return new ActionFeedback(true, "status.mnera.aid.started", village.getVillageName(), wpName, costIc);
    }

    /**
     * Cancels a queued aid construction project prior to block placement, releasing its pre-reserved
     * footprint, refunding {@code paidIc} in full, and reversing the matching macro-economy sink so
     * global money supply {@code M} stays strictly conserved.
     */
    public static ActionFeedback cancelAidConstruction(
            ServerPlayer player,
            UUID villageId,
            String projectId,
            boolean allowCashRefund
    ) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.aid.queue_empty");
        }
        VillageRecord village = vOpt.get();
        Optional<AidConstructionProject> projOpt = village.findAidProject(projectId);
        if (projOpt.isEmpty()) {
            return new ActionFeedback(false, "gui.mnera.aid.queue_empty");
        }
        AidConstructionProject proj = projOpt.get();
        boolean isPayer = player.getUUID().equals(proj.payerPlayerUuid());
        if (!isPayer && !canManageVillage(player, data, village)) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        if (!village.canCancelAid(proj)) {
            return new ActionFeedback(false, "status.mnera.aid.cannot_cancel");
        }

        long refundIc = proj.paidIc();
        boolean refundAsCash = proj.paidWithCash() && allowCashRefund && isPayer;
        var refund = refundAsCash ? MneraIds.CASH.payout(refundIc) : List.<ItemStack>of();
        if (refundAsCash && refundIc > 0 && refund.isEmpty())
            return new ActionFeedback(false, "status.mnera.atm.invalid_amount");
        if (proj.reservedZone() != null) {
            village.removeOccupiedZone(proj.reservedZone());
        }
        village.discardUnstartedAidJob(proj);
        village.removeAidProject(proj.projectId());

        long tick = player.getServer().overworld().getGameTime();
        if (refundIc > 0L) {
            if (refundAsCash) {
                CashTransactions.give(player, refund);
            } else {
                BankAccountManager.AccountRef ref;
                if (proj.payerCompanyId() != null && data.bank().getCompany(proj.payerCompanyId()).isPresent()) {
                    ref = BankAccountManager.AccountRef.company(proj.payerCompanyId());
                } else if (proj.payerPlayerUuid() != null) {
                    data.bank().getOrCreatePersonal(proj.payerPlayerUuid(), null);
                    ref = BankAccountManager.AccountRef.personal(proj.payerPlayerUuid());
                } else {
                    data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
                    ref = data.bank().resolveSettlementAccount(player.getUUID());
                }
                data.bank().creditAccount(
                        ref, refundIc, BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        tick, village.getVillageName(), "Aid Construction Cancelled Refund"
                );
            }
            data.economy().refundAid(refundIc, proj.paidWithCash(), refundAsCash);
        }

        data.syncMacroAccountTotals();
        data.setDirty();
        Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                proj.professionId(), proj.archetype(), proj.displayNameFallback(), proj.size()
        );
        return new ActionFeedback(true, "status.mnera.aid.cancelled", wpName, refundIc);
    }

    /** Admin/OP helper for {@code /mnera aid <profession> [small|large]} launching an aid workplace immediately. */
    public static ActionFeedback forcePlanAid(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            String professionId,
            WorkplaceSize size
    ) {
        MneraConfig cfg = MneraRuntimeData.config();
        if (village.getAidProjects().size() >= cfg.maxQueuedAidProjects()) {
            return new ActionFeedback(false, "status.mnera.aid.queue_full", cfg.maxQueuedAidProjects());
        }
        Optional<WorkplaceSpec> specOpt = MneraRuntimeData.workplaceCatalog().getAidById(professionId);
        if (specOpt.isEmpty() || !specOpt.get().enabled()
                || !specOpt.get().hasArchetype() || !RESOURCES.supports(village)
                || !MneraIds.blockExists(specOpt.get().workstationBlockId())) {
            return new ActionFeedback(false, "status.mnera.aid.unknown_profession", professionId);
        }
        WorkplaceSpec spec = specOpt.get();
        if (!village.canStartAidForProfession(spec.professionId())) {
            return new ActionFeedback(
                    false, "status.mnera.aid.profession_limit", WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION);
        }
        WorkplaceSize effectiveSize = size == null ? WorkplaceSize.SMALL : size;
        long gameTime = level.getServer().overworld().getGameTime();
        ServerTerrainProbe probe = new ServerTerrainProbe(level, data.placedBlocks());
        String projectId = "cmd_aid_" + gameTime + "_" + RNG.nextInt(10_000);
        String jobId = "aid_job_" + projectId;
        ExpansionPlanner.PlanResult plan = CivicPlanner.planAid(
                PLANNER, village, spec, effectiveSize, probe, jobId, null);
        if (!plan.success()) {
            return new ActionFeedback(false, "status.mnera.aid.no_site");
        }
        PLANNER.commitPlanWithPriority(village, plan, gameTime, true);
        AidConstructionProject proj = AidConstructionProject.create(
                projectId,
                spec,
                effectiveSize,
                village.getBiomeStyle(),
                0L,
                effectiveSize.gatherTicks(MneraRuntimeData.config()),
                plan.reservedZone(),
                null,
                null,
                false,
                village.palette()
        ).withBuilding(plan.job().getJobId());
        village.addAidProject(proj);
        data.setDirty();

        Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                spec.professionId(), spec.archetype(), spec.displayNameFallback(), effectiveSize
        );
        broadcastToVillageStakeholders(
                level, MneraIds.toMc(village.getHubPos()), village,
                Component.translatable("status.mnera.aid.building", village.getVillageName(), wpName)
                        .withStyle(ChatFormatting.AQUA)
        );
        return new ActionFeedback(true, "status.mnera.aid.building", village.getVillageName(), wpName);
    }

    /** Computes display progress percentage (0..100) for an aid project, using live block placement when BUILDING. */
    public static int resolveAidProgressPct(VillageRecord village, AidConstructionProject proj) {
        if (proj.status() == AidConstructionProject.Status.BUILDING) {
            for (ConstructionJob job : village.getConstructionQueue()) {
                if (proj.plannedJobId().equals(job.getJobId())) {
                    int total = job.getTotalBlocks();
                    return total > 0 ? Math.min(100, (job.getPlacedCount() * 100) / total) : 0;
                }
            }
            return 100;
        }
        return (int) Math.min(100L, Math.max(0L, Math.round(proj.completionRatio() * 100.0)));
    }

    private static void tickAidProjects(
            ServerLevel dimLevel,
            MoneteraForgeSavedData data,
            VillageRecord village,
            MneraConfig cfg,
            long gameTime
    ) {
        if (village.getAidProjects().isEmpty()) {
            return;
        }
        // 1. Advance head COLLECTING aid project virtually (runs even while unloaded and even when expansionPaused!)
        double speedMult = village.getEmploymentStats().gatherSpeedMultiplier(cfg);
        for (AidConstructionProject proj : new ArrayList<>(village.getAidProjects())) {
            if (!RESOURCES.supports(village, proj)) {
                continue;
            }
            if (proj.status() == AidConstructionProject.Status.COLLECTING) {
                AidConstructionProject updated = proj.advanceGathering(20.0 * speedMult);
                if (updated != proj) {
                    village.updateAidProject(updated);
                    data.setDirty();
                }
                break;
            }
        }

        // 2. When Hub chunk IS loaded, launch WAITING_SITE projects immediately and retry NO_SITE every 400 ticks
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        if (dimLevel == null || !dimLevel.hasChunkAt(hubPos)) {
            return;
        }
        boolean retryNoSite = (gameTime % 400L == 0L);
        for (AidConstructionProject proj : new ArrayList<>(village.getAidProjects())) {
            if (!RESOURCES.supports(village, proj)) {
                continue;
            }
            if (proj.status() != AidConstructionProject.Status.WAITING_SITE
                    && !(proj.status() == AidConstructionProject.Status.NO_SITE && retryNoSite)) {
                continue;
            }
            launchAidConstruction(dimLevel, data, village, proj, gameTime);
        }
    }

    private static void launchAidConstruction(
            ServerLevel level,
            MoneteraForgeSavedData data,
            VillageRecord village,
            AidConstructionProject proj,
            long gameTime
    ) {
        WorkplaceSpec spec = MneraRuntimeData.workplaceCatalog()
                .getAidById(proj.professionId())
                .filter(current -> current.archetypeId().equals(proj.archetypeId()))
                .orElseGet(proj::toWorkplaceSpec);
        ServerTerrainProbe probe = new ServerTerrainProbe(level, data.placedBlocks());
        String jobId = "aid_job_" + proj.projectId() + "_" + gameTime;

        ExpansionPlanner.PlanResult plan = CivicPlanner.planAid(
                PLANNER, village, spec, proj.size(), probe, jobId, proj.reservedZone()
        );
        Component wpName = MneraVillagerHelpers.workplaceDisplayComponent(
                proj.professionId(), proj.archetype(), proj.displayNameFallback(), proj.size()
        );
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        if (plan.success()) {
            if (proj.reservedZone() != null && !proj.reservedZone().equals(plan.reservedZone())) {
                village.removeOccupiedZone(proj.reservedZone());
            }
            PLANNER.commitPlanWithPriority(village, plan, gameTime, true);
            village.updateAidProject(proj.withReservedZone(plan.reservedZone()).withBuilding(plan.job().getJobId()));
            data.setDirty();
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable("status.mnera.aid.building", village.getVillageName(), wpName)
                            .withStyle(ChatFormatting.AQUA)
            );
        } else if (proj.status() == AidConstructionProject.Status.WAITING_SITE) {
            village.updateAidProject(proj.withStatus(AidConstructionProject.Status.NO_SITE));
            data.setDirty();
            broadcastToVillageStakeholders(
                    level, hubPos, village,
                    Component.translatable("status.mnera.aid.no_site_waiting", village.getVillageName(), wpName)
                            .withStyle(ChatFormatting.YELLOW)
            );
        }
    }

    /** Recomputes and stores {@link VillageEmploymentStats} from living villagers; returns {@code true} if counts changed. */
    private static boolean updateEmploymentStats(VillageRecord village, List<Villager> villagers, long gameTime) {
        List<VillageEmploymentStats.VillagerSnapshot> snaps = new ArrayList<>(villagers.size());
        for (Villager v : villagers) {
            snaps.add(MneraVillagerHelpers.toEmploymentSnapshot(v));
        }
        VillageEmploymentStats prev = village.getEmploymentStats();
        VillageEmploymentStats next = VillageEmploymentStats.computeFromSnapshots(
                snaps,
                village.getMayorState().getMayorEntityUuid(),
                gameTime
        );
        village.setEmploymentStats(next);
        return prev.workforceCount() != next.workforceCount()
                || prev.employedCount() != next.employedCount()
                || prev.unemployedCount() != next.unemployedCount()
                || prev.mayorCountedEmployed() != next.mayorCountedEmployed()
                || !prev.activeProfessionCounts().equals(next.activeProfessionCounts());
    }

    /**
     * Checks whether {@code player} is authorized to operate {@code village}'s Cooperation Hub,
     * warehouse, orders, aid queue, or remote terminal bindings (owner, partner company member,
     * server OP, or any player while unpartnered).
     */
    public static boolean canAccessVillage(ServerPlayer player, MoneteraForgeSavedData data, VillageRecord village) {
        if (village != null && village.inTransit()) return false;
        if (player == null || village == null) {
            return false;
        }
        if (!village.isPartnered() || player.hasPermissions(2)) {
            return true;
        }
        if (player.getUUID().equals(village.getOwnerPlayerUuid())) {
            return true;
        }
        if (village.getCompanyAccountId() != null) {
            return data.bank().getCompany(village.getCompanyAccountId())
                    .map(co -> co.isMember(player.getUUID()))
                    .orElse(false);
        }
        return false;
    }

    /** Restores a partnered village's Cooperation Hub block and block entity at its canonical coordinates. */
    public static BlockPos restoreHubBlock(ServerLevel fallbackLevel, VillageRecord village) {
        if (village.inTransit()) throw new IllegalStateException("Village in transit");
        ServerLevel targetLevel = resolveLevel(fallbackLevel.getServer(), village.getDimensionId());
        if (targetLevel == null) {
            targetLevel = fallbackLevel;
        }
        BlockPos hubPos = MneraIds.toMc(village.getHubPos());
        targetLevel.setBlock(hubPos, MneraForgeRegistries.COOPERATION_HUB_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
        if (targetLevel.getBlockEntity(hubPos) instanceof CooperationHubBlockEntity hubBe) {
            hubBe.setVillageId(village.getVillageId());
        }
        village.setHubDeployed(true);
        village.anchorStipendIfUnset(targetLevel.getServer().overworld().getDayTime());
        MoneteraForgeSavedData.get(targetLevel).setDirty();
        return hubPos;
    }

    /** Checks whether {@code player} is authorized to manage ownership/relocation/termination for {@code village}. */
    public static boolean canManageVillage(ServerPlayer player, MoneteraForgeSavedData data, VillageRecord village) {
        if (player.hasPermissions(2)) {
            return true;
        }
        if (player.getUUID().equals(village.getOwnerPlayerUuid())) {
            return true;
        }
        if (village.getCompanyAccountId() != null) {
            return data.bank().getCompany(village.getCompanyAccountId())
                    .map(co -> co.ownerUuid().equals(player.getUUID()))
                    .orElse(false);
        }
        return false;
    }

    /** Packs the Cooperation Hub safely into a bound item without losing any of its 1,000 warehouse slots. */
    public static ActionFeedback relocateHub(ServerPlayer player, UUID villageId) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        VillageRecord village = vOpt.get();
        if (!canManageVillage(player, data, village)) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        if (!ForgeCompat.serverLevel(player).dimension().location().toString().equals(village.getDimensionId())) {
            return new ActionFeedback(false, "status.mnera.hub.wrong_dimension");
        }
        ServerLevel dimLevel = resolveLevel(player.getServer(), village.getDimensionId());
        if (dimLevel == null) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        BlockPos oldPos = MneraIds.toMc(village.getHubPos());
        if (!dimLevel.isLoaded(oldPos)
                || !dimLevel.getBlockState(oldPos).is(MneraForgeRegistries.COOPERATION_HUB_BLOCK.get())) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        if (dimLevel.getBlockEntity(oldPos) instanceof CooperationHubBlockEntity hubBe) {
            hubBe.dropUpgradesTo(player);
        }
        if (!dimLevel.removeBlock(oldPos, false)) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        village.setHubDeployed(false);
        ItemStack boundHub = new ItemStack(MneraForgeRegistries.COOPERATION_HUB_ITEM.get());
        CompoundTag tag = boundHub.getOrCreateTag();
        tag.putUUID(MneraBlockItem.TAG_BOUND_VILLAGE_ID, village.getVillageId());
        tag.putString(MneraBlockItem.TAG_BOUND_VILLAGE_NAME, village.getVillageName());
        if (!player.getInventory().add(boundHub)) {
            player.drop(boundHub, false);
        }
        data.setDirty();
        return new ActionFeedback(true, "status.mnera.hub.relocated");
    }

    /** Terminates partnership, refunds pending aid projects, restores the village Bell, and clears queues safely. */
    public static ActionFeedback terminatePartnership(ServerPlayer player, UUID villageId) {
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(villageId).filter(v -> !v.inTransit());
        if (vOpt.isEmpty()) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        VillageRecord village = vOpt.get();
        if (!canManageVillage(player, data, village)) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        String name = village.getVillageName();
        long tick = player.getServer().overworld().getGameTime();
        List<AidConstructionProject> pendingAid = new ArrayList<>(village.getAidProjects());
        village.terminatePartnership(tick);
        village.district().endPartnership(village,data.ledger(),tick);
        if (village.isPartnered()) {
            return new ActionFeedback(false, "status.mnera.hub.not_owner");
        }
        for (AidConstructionProject proj : pendingAid) {
            if (proj.reservedZone() != null) {
                village.removeOccupiedZone(proj.reservedZone());
            }
            if (village.canCancelAid(proj) && proj.paidIc() > 0L) {
                BankAccountManager.AccountRef ref;
                if (proj.payerCompanyId() != null && data.bank().getCompany(proj.payerCompanyId()).isPresent()) {
                    ref = BankAccountManager.AccountRef.company(proj.payerCompanyId());
                } else if (proj.payerPlayerUuid() != null) {
                    data.bank().getOrCreatePersonal(proj.payerPlayerUuid(), null);
                    ref = BankAccountManager.AccountRef.personal(proj.payerPlayerUuid());
                } else {
                    data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
                    ref = data.bank().resolveSettlementAccount(player.getUUID());
                }
                data.bank().creditAccount(
                        ref, proj.paidIc(), BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        tick, name, "Aid Refund (Termination)"
                );
                data.economy().refundAid(proj.paidIc(), proj.paidWithCash(), false);
            } else if (!village.canCancelAid(proj)) {
                // Already BUILDING: count toward per-profession aid cap so termination cannot reset build caps
                village.incrementCompletedAidCount(proj.professionId());
            }
        }
        village.clearAidProjects();
        village.clearConstructionQueue();
        village.setChunkLoaderInstalled(false);
        ServerLevel dimLevel = resolveLevel(player.getServer(), village.getDimensionId());
        if (dimLevel != null) {
            BlockPos hubPos = MneraIds.toMc(village.getHubPos());
            if (dimLevel.hasChunkAt(hubPos)
                    && dimLevel.getBlockState(hubPos).is(MneraForgeRegistries.COOPERATION_HUB_BLOCK.get())) {
                if (dimLevel.getBlockEntity(hubPos) instanceof CooperationHubBlockEntity hubBe) {
                    hubBe.dropUpgradesTo(player);
                }
                BlockState bell = Blocks.BELL.defaultBlockState();
                if (bell.canSurvive(dimLevel, hubPos)) {
                    dimLevel.setBlock(hubPos, bell, Block.UPDATE_ALL);
                } else {
                    dimLevel.removeBlock(hubPos, false);
                }
            }
        }
        data.syncMacroAccountTotals();
        data.setDirty();
        return new ActionFeedback(true, "status.mnera.hub.partnership_terminated", name);
    }

    // --- Internal Helpers ---

    @Nullable
    public static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
        ResourceLocation rl = MneraIds.parse(dimensionId);
        if (rl == null) {
            return server.overworld();
        }
        ResourceKey<Level> key = ForgeCompat.dimensionKey(rl);
        return server.getLevel(key);
    }

    private static List<Villager> findLivingVillagers(ServerLevel level, BlockPos center, @Nullable UUID exclude) {
        return findLivingVillagers(level, center, VILLAGE_SCAN_RADIUS, exclude);
    }

    private static List<Villager> findLivingVillagers(
            ServerLevel level, BlockPos center, int radius, @Nullable UUID exclude
    ) {
        AABB box = new AABB(center).inflate(Math.max(VILLAGE_SCAN_RADIUS, radius));
        return level.getEntitiesOfClass(
                Villager.class,
                box,
                v -> v.isAlive() && (exclude == null || !v.getUUID().equals(exclude))
        );
    }

    private static List<MayorElectionRules.MayorCandidate> toCandidates(List<Villager> villagers) {
        List<MayorElectionRules.MayorCandidate> list = new ArrayList<>(villagers.size());
        for (Villager v : villagers) {
            String baseName = v.hasCustomName()
                    ? v.getCustomName().getString().replaceFirst("^\\[[^]]+]\\s*", "")
                    : v.getDisplayName().getString();
            list.add(new MayorElectionRules.MayorCandidate(
                    v.getUUID(),
                    baseName,
                    !v.isBaby(),
                    v.getVillagerData().getProfession() == VillagerProfession.NITWIT,
                    v.isAlive(),
                    v.getVillagerXp(),
                    v.tickCount
            ));
        }
        return list;
    }

    /**
     * Synchronizes Mayor persistent tags &amp; localized golden display name onto {@code mayorUuid},
     * and immediately strips {@code mnera_mayor}, {@code mnera_village_id}, custom name, and glowing
     * from any villager in the scan that is no longer the elected Mayor (including disqualified Nitwits).
     */
    private static void syncMayorEntityTags(
            ServerLevel level,
            List<Villager> villagers,
            @Nullable UUID mayorUuid,
            VillageRecord village
    ) {
        String villageIdStr = village.getVillageId().toString();
        for (Villager v : villagers) {
            CompoundTag pdata = v.getPersistentData();
            if (mayorUuid != null && v.getUUID().equals(mayorUuid)) {
                pdata.putBoolean(TAG_MAYOR, true);
                pdata.putString(TAG_VILLAGE_ID, villageIdStr);
                Component displayComp = resolveMayorDisplayComponent(v, village);
                v.setCustomName(Component.translatable("mayor.mnera.name_format", displayComp)
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                v.setCustomNameVisible(true);
                v.setPersistenceRequired();
            } else if (pdata.getBoolean(TAG_MAYOR)
                    && (villageIdStr.equals(pdata.getString(TAG_VILLAGE_ID))
                    || v.getVillagerData().getProfession() == VillagerProfession.NITWIT)) {
                pdata.remove(TAG_MAYOR);
                pdata.remove(TAG_VILLAGE_ID);
                v.setCustomName(null);
                v.setCustomNameVisible(false);
                v.setGlowingTag(false);
                if (v.getTradingPlayer() != null) {
                    v.setTradingPlayer(null);
                }
                ACTIVE_NEGOTIATIONS.remove(v.getUUID());
            }
        }
    }

    /**
     * Resolves a client-localizable {@link Component} for the Mayor's name argument inside
     * {@code mayor.mnera.name_format} (translatable villager profession when no player-given custom
     * name exists, or village name for jobless villagers, so {@code zh_cn} clients never see
     * server-flattened English profession names like {@code "Librarian"}).
     */
    private static Component resolveMayorDisplayComponent(Villager v, VillageRecord village) {
        VillagerProfession prof = v.getVillagerData().getProfession();
        ResourceLocation profKey = ForgeRegistries.VILLAGER_PROFESSIONS.getKey(prof);
        Component profComp = (prof != VillagerProfession.NONE && profKey != null)
                ? Component.translatable(
                        "entity.minecraft.villager."
                                + ("minecraft".equals(profKey.getNamespace())
                                ? profKey.getPath()
                                : profKey.getNamespace() + "." + profKey.getPath())
                )
                : null;
        String stored = village.getMayorState().getMayorName();
        String trimmed = stored == null ? "" : stored.trim();
        boolean isGenericOrUnset = trimmed.isEmpty()
                || "Villager".equalsIgnoreCase(trimmed)
                || (profComp != null && trimmed.equalsIgnoreCase(profComp.getString()))
                || trimmed.equalsIgnoreCase(village.getVillageName());
        if (!isGenericOrUnset) {
            return Component.literal(trimmed);
        }
        return profComp != null ? profComp : Component.literal(village.getVillageName());
    }

    private static void broadcastToVillageStakeholders(
            ServerLevel level,
            BlockPos hubPos,
            VillageRecord village,
            Component message
    ) {
        UUID owner = village.getOwnerPlayerUuid();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            boolean isOwner = owner != null && owner.equals(player.getUUID());
            boolean isNear = ForgeCompat.level(player) == level && player.blockPosition().closerThan(hubPos, 64.0);
            if (isOwner || isNear) {
                player.sendSystemMessage(message);
            }
        }
    }

    @Nullable
    private static BlockPos findNearbyBell(ServerLevel level, BlockPos center, int radius) {
        int minY = Math.max(level.getMinBuildHeight(), center.getY() - 12);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + 16);
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;

        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        int radiusSq = radius * radius;

        // Fast exact O(BE) scan over all loaded chunks in range (covers all even & odd coordinates)
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof BellBlockEntity)) {
                        continue;
                    }
                    BlockPos bp = be.getBlockPos();
                    if (bp.getY() < minY || bp.getY() > maxY) {
                        continue;
                    }
                    int dx = bp.getX() - center.getX();
                    int dz = bp.getZ() - center.getZ();
                    if (dx * dx + dz * dz > radiusSq) {
                        continue;
                    }
                    double dSq = bp.distSqr(center);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        best = bp.immutable();
                    }
                }
            }
        }
        if (best != null) {
            return best;
        }

        // Exact 1-block-step fallback in case a Bell block exists without a loaded BE entry
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int wx = center.getX() + dx;
                int wz = center.getZ() + dz;
                if (!level.hasChunkAt(cursor.set(wx, center.getY(), wz))) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    if (level.getBlockState(cursor.set(wx, y, wz)).is(Blocks.BELL)) {
                        double dSq = cursor.distSqr(center);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            best = cursor.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private static void registerExistingVillageZones(ServerLevel level, VillageRecord village, BlockPos hubPos) {
        // Protect Cooperation Hub core (5x5)
        village.addOccupiedZone(new Aabb3i(
                hubPos.getX() - 2, hubPos.getY() - 1, hubPos.getZ() - 2,
                hubPos.getX() + 2, hubPos.getY() + 3, hubPos.getZ() + 2
        ));
        if (!level.hasChunkAt(hubPos)) {
            return;
        }
        // Scan radius 32 for existing village beds, doors, and workstations and register protected boxes
        int radius = 32;
        int minY = Math.max(level.getMinBuildHeight(), hubPos.getY() - 8);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, hubPos.getY() + 14);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int wx = hubPos.getX() + dx;
                int wz = hubPos.getZ() + dz;
                if (!level.hasChunkAt(cursor.set(wx, hubPos.getY(), wz))) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    BlockState st = level.getBlockState(cursor.set(wx, y, wz));
                    if (st.is(BlockTags.BEDS) || st.is(BlockTags.DOORS)) {
                        Aabb3i box = new Aabb3i(wx - 3, y - 1, wz - 3, wx + 3, y + 4, wz + 3);
                        boolean duplicate = false;
                        for (Aabb3i existing : village.getOccupiedZones()) {
                            if (existing.contains(wx, y, wz)) {
                                duplicate = true;
                                break;
                            }
                        }
                        if (!duplicate) {
                            village.addOccupiedZone(box);
                        }
                    }
                }
            }
        }
    }

    private static boolean hasNearbyWaterIfLoaded(ServerLevel level, BlockPos hubPos) {
        if (!level.hasChunkAt(hubPos)) {
            return false;
        }
        ServerTerrainProbe probe = new ServerTerrainProbe(level, MoneteraForgeSavedData.get(level).placedBlocks());
        for (int r = 12; r <= 48; r += 8) {
            for (int a = 0; a < 12; a++) {
                double ang = (Math.PI * 2.0 * a) / 12.0;
                int wx = hubPos.getX() + (int) Math.round(Math.cos(ang) * r);
                int wz = hubPos.getZ() + (int) Math.round(Math.sin(ang) * r);
                if (probe.isWaterSurface(wx, wz)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static BankAccountManager.AccountRef resolveVillageSettlementAccount(
            MoneteraForgeSavedData data,
            VillageRecord village
    ) {
        if (village.getCompanyAccountId() != null && data.bank().getCompany(village.getCompanyAccountId()).isPresent()) {
            return BankAccountManager.AccountRef.company(village.getCompanyAccountId());
        }
        if (village.getOwnerPlayerUuid() != null) {
            data.bank().getOrCreatePersonal(village.getOwnerPlayerUuid(), null);
            return BankAccountManager.AccountRef.personal(village.getOwnerPlayerUuid());
        }
        return null;
    }

    static Predicate<SlotStack> buildOrderSlotMatcher(VillageTradeOrder order) {
        return slot -> slot != null && slot.count() > 0 && matchesOrderItem(order, slot.itemId())
                && tradeConditionOk(MneraIds.deliveryStack(slot));
    }

    private static Predicate<ItemStack> buildOrderStackMatcher(VillageTradeOrder order) {
        return stack -> !stack.isEmpty() && matchesOrderItem(order, MneraIds.itemId(stack)) && tradeConditionOk(stack);
    }

    private static boolean tradeConditionOk(ItemStack stack) {
        return MheraBridge.tradeConditionOk(stack) && !MneraIds.hasTradeCargo(stack);
    }

    /** Returns the delivery tag resolved for this order, including legacy orders with no stored tag. */
    @Nullable
    public static String resolveOrderOptionalTag(VillageTradeOrder order) {
        String tag = MneraRuntimeData.goodsCatalog().deliveryTag(order.displayHint(), order.itemId(), order.optionalTag());
        return tag.isBlank() ? null : tag;
    }

    private static boolean matchesOrderItem(VillageTradeOrder order, String candidate) {
        return MneraRuntimeData.goodsCatalog().matchesDelivery(order.displayHint(), order.itemId(), order.optionalTag(),
                candidate, MneraIds.ITEM_TAG_MATCHER::hasTag);
    }

    private static int pullExpansionMaterialFromPlayerIntoInbound(
            Inventory inv,
            VillageRecord village,
            String requiredItemId,
            int maxNeeded
    ) {
        // Exact item ID first, then controlled common-tag substitutes using the exact same matcher as ExpansionDesire
        int movedExact = pullMatchingItemsFromPlayerIntoInbound(
                inv,
                village,
                stack -> !stack.isEmpty() && requiredItemId.equalsIgnoreCase(MneraIds.itemId(stack)),
                maxNeeded
        );
        int remaining = maxNeeded - movedExact;
        if (remaining > 0 && ExpansionDesire.optionalTagForMaterial(requiredItemId) != null) {
            int movedTag = pullMatchingItemsFromPlayerIntoInbound(
                    inv,
                    village,
                    stack -> !stack.isEmpty()
                            && !requiredItemId.equalsIgnoreCase(MneraIds.itemId(stack))
                            && ExpansionDesire.matchesMaterial(
                                    MneraIds.itemId(stack), requiredItemId, MneraIds.ITEM_TAG_MATCHER),
                    remaining
            );
            return movedExact + movedTag;
        }
        return movedExact;
    }

    private static int pullMatchingItemsFromPlayerIntoInbound(
            Inventory inv,
            VillageRecord village,
            Predicate<ItemStack> matcher,
            int maxNeeded
    ) {
        int moved = 0;
        for (int i = 0; i < inv.getContainerSize() && moved < maxNeeded; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !matcher.test(stack)) {
                continue;
            }
            String actualId = MneraIds.itemId(stack);
            if (actualId.isEmpty()) {
                continue;
            }
            int take = Math.min(stack.getCount(), maxNeeded - moved);
            int remainder = village.getStorage().insertExternal(
                    actualId, take, MneraIds.nbtJson(stack), stack.getMaxStackSize(), false
            );
            int inserted = take - remainder;
            if (inserted > 0) {
                stack.shrink(inserted);
                if (stack.isEmpty()) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                moved += inserted;
            }
        }
        return moved;
    }

    private static boolean isBasicNegotiationFood(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String id = MneraIds.itemId(stack);
        if (REJECTED_NEGOTIATION_FOODS.contains(id)) {
            return false;
        }
        if (BASIC_NEGOTIATION_FOODS.contains(id)) {
            return true;
        }
        Item item = stack.getItem();
        return item.isEdible() && item.getFoodProperties() != null && item.getFoodProperties().getNutrition() >= 3;
    }

    private static Component formatRemainingMcTime(long remainingTicks) {
        long clamped = Math.max(0L, remainingTicks);
        long days = clamped / SupplyCycleClock.TICKS_PER_DAY;
        long hours = (clamped % SupplyCycleClock.TICKS_PER_DAY) / 1_000L;
        if (days > 0L && hours > 0L) {
            return Component.translatable("gui.mnera.hub.refresh_days_hours", days, hours);
        }
        if (days > 0L) {
            return Component.translatable("gui.mnera.hub.refresh_days", days);
        }
        return Component.translatable("gui.mnera.hub.refresh_hours", Math.max(1L, hours));
    }

    private static int countMatchingItems(Inventory inv, java.util.function.Predicate<ItemStack> predicate) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static void consumeMatchingItems(
            Inventory inv,
            java.util.function.Predicate<ItemStack> predicate,
            int count
    ) {
        int rem = count;
        for (int i = 0; i < inv.getContainerSize() && rem > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                int take = Math.min(rem, stack.getCount());
                stack.shrink(take);
                if (stack.isEmpty()) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                rem -= take;
            }
        }
    }

    private static EntityType<?> resolveAnimalType(String hint) {
        ResourceLocation rl = MneraIds.parse(hint);
        if (rl != null && ForgeRegistries.ENTITY_TYPES.containsKey(rl)) {
            EntityType<?> found = ForgeRegistries.ENTITY_TYPES.getValue(rl);
            if (found != null) {
                return found;
            }
        }
        return EntityType.COW;
    }

    @Nullable
    private static UUID parseUuidSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
