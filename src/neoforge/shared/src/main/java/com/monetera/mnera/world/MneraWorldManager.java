package com.monetera.mnera.world;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.api.commerce.NegotiationRequirementRegistry;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.api.peripheral.CommercialPeripheralApi;
import com.monetera.mnera.api.service.CommercialServiceModule;
import com.monetera.mnera.api.service.ServiceActionRequest;
import com.monetera.mnera.api.service.ServiceActionResult;
import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServiceMetric;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceRow;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.api.service.ServiceViewContext;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.compat.SeasonSoftBridge;
import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.currency.CashTransactions;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.item.CooperationHubBlockItem;
import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.network.MneraActionRegistry;
import com.monetera.mnera.network.MneraCatalogSyncPayload;
import com.monetera.mnera.network.MneraSyncPayload;
import com.monetera.mnera.platform.MneraChunkTickets;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.progress.CommerceProgress;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.MintOrders;
import com.monetera.mnera.village.MarketDesk;
import com.monetera.mnera.village.DepotInlet;
import com.monetera.mnera.village.BasketSettlement;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.CivicPlanner;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.CooperationHubStorage;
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
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Central server-side orchestrator for Monetera.
 * Manages Overworld {@link MoneteraSavedData}, village & Mayor discovery/elections,
 * virtual economy/demand/upkeep/auto-fulfill timers, collision-safe gradual construction,
 * banking/trade/negotiation execution, and GUI synchronization payloads.
 */
public final class MneraWorldManager {

    /** Server-side physical tender resolver shared with mint commands. */
    public static final CashTransactions CASH = new CashTransactions(
            MneraNative::itemId, id -> MneraNative.stack(id, 1), MneraNative::isModLoaded);

    private static final Logger LOGGER = LoggerFactory.getLogger(MneraWorldManager.class);
    private static final ExpansionPlanner PLANNER = new ExpansionPlanner();
    private static final VillageResources RESOURCES = new VillageResources(MneraNative::itemExists, MneraNative::blockExists);
    private static final Random RNG = new Random();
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

    private record ActiveNegotiation(UUID playerUuid, String dimensionId) {
    }

    /** Maps negotiating Mayor entity UUID -> active negotiating player & dimension. */
    private static final Map<UUID, ActiveNegotiation> ACTIVE_NEGOTIATIONS = new ConcurrentHashMap<>();

    /** Tracks each player's selected CommercialServiceModule ID per host UI surface. */
    private static final Map<String, String> SELECTED_SERVICES = new ConcurrentHashMap<>();

    private static volatile MinecraftServer activeServer;

    private static final String[] VILLAGE_NAME_PREFIXES = {
            "Oak", "Silver", "Iron", "Pine", "Sun", "Frost", "River", "Stone", "Amber", "Green", "High", "Dawn"
    };
    private static final String[] VILLAGE_NAME_SUFFIXES = {
            "vale", "haven", "brook", "stead", "crest", "ford", "field", "watch", "port", "ridge", "shire", "mill"
    };

    private MneraWorldManager() {
    }

    /** Subscribes all server gameplay event listeners on the NeoForge game event bus. */
    public static void install(IEventBus gameBus) {
        registerBuiltInActionHandlers();
        MneraDataLoader.registerPostReloadHook(() -> broadcastCatalogSync(activeServer));

        gameBus.addListener(LevelTickEvent.Post.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                tickServerLevel(serverLevel);
            }
        });

        gameBus.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                MneraChunkTickets.clearLevel(serverLevel);
            }
        });

        gameBus.addListener(BlockEvent.EntityPlaceEvent.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel
                    && event.getEntity() instanceof ServerPlayer player) {
                MoneteraSavedData data = getData(serverLevel);
                String dimensionId = MneraNative.dimensionId(serverLevel);
                data.recordPlayerPlaced(dimensionId, event.getPos());
                if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
                    for (var part : multi.getReplacedBlockSnapshots()) {
                        data.recordPlayerPlaced(dimensionId, part.getPos());
                    }
                }
                if (event.getPlacedBlock().is(MneraRegistries.BEACON.get()))
                    readBeacon(player,serverLevel,event.getPos(),null,"open");
                if (DepotInlet.placed(serverLevel,dimensionId,player,event.getPos(),data.allVillages(),data.bank())) data.setDirty();
                String placedId = MneraNative.blockId(event.getPlacedBlock());
                if (data.industrialTiers().recordItemMilestone(
                        player.getUUID(), placedId, MneraNative::isModLoaded, MneraNative::itemIdHasTag)) {
                    data.setDirty();
                }
            }
        });

        MneraNative.registerBreakBlockListener(gameBus, (serverLevel, pos, state, player) -> {
            if (state.is(MneraRegistries.COOPERATION_HUB_BLOCK.get())) {
                if (!(player instanceof ServerPlayer sp) || (!sp.isCreative() || !MneraNative.hasOpPermission(sp))) {
                    if (player != null) {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable("status.mnera.hub.protected").withStyle(ChatFormatting.RED)
                        );
                    }
                    return true;
                }
                findVillageByHubPos(serverLevel, pos).ifPresent(v -> {
                    v.setHubDeployed(false);
                    getData(serverLevel).setDirty();
                });
            }
            getData(serverLevel).removePlayerPlaced(MneraNative.dimensionId(serverLevel), pos);
            return false;
        });

        gameBus.addListener(PlayerInteractEvent.RightClickBlock.class, MneraWorldManager::onBeaconUse);
        gameBus.addListener(PlayerInteractEvent.EntityInteract.class, MneraWorldManager::onEntityInteract);
        gameBus.addListener(LivingDeathEvent.class, MneraWorldManager::onLivingDeath);
        gameBus.addListener(PlayerTickEvent.Post.class, MneraWorldManager::onPlayerTick);
        gameBus.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer sp && sp.level() instanceof ServerLevel sl) {
                sendCatalogSync(sp, sl);
            }
        });
        gameBus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer sp) {
                endAllNegotiationsForPlayer(sp);
                String prefix = sp.getUUID() + "|";
                SELECTED_SERVICES.keySet().removeIf(k -> k.startsWith(prefix));
            }
        });

        gameBus.addListener(ExplosionEvent.Detonate.class, event -> {
            Level lvl = event.getLevel();
            event.getAffectedBlocks().removeIf(
                    bp -> lvl.getBlockState(bp).is(MneraRegistries.COOPERATION_HUB_BLOCK.get())
            );
        });

        gameBus.addListener(ServerStartedEvent.class, event -> {
            MinecraftServer server = event.getServer();
            activeServer = server;
            TreraSoftBridge.setActiveServer(server);
            ServerLevel overworld = server.overworld();
            if (overworld == null) {
                return;
            }
            MoneteraSavedData data = getData(overworld);
            for (VillageRecord v : data.allVillages()) {
                if (v.inTransit()) continue;
                if (v.isPartnered() && v.isChunkLoaderInstalled()) {
                    ServerLevel targetLevel = resolveDimensionLevel(server, v.getDimensionId(), overworld);
                    ChunkPos cp = new ChunkPos(v.getHubPos().x() >> 4, v.getHubPos().z() >> 4);
                    MneraChunkTickets.holdArea3x3(targetLevel, cp);
                }
            }
        });

        gameBus.addListener(ServerStoppedEvent.class, event -> {
            activeServer = null;
            TreraSoftBridge.setActiveServer(null);
            ACTIVE_NEGOTIATIONS.clear();
            SELECTED_SERVICES.clear();
        });
    }

    public static void onBeaconUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(player.level() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!level.hasChunkAt(pos)) return;
        Block block = level.getBlockState(pos).getBlock();
        if (player.isShiftKeyDown() && !player.isSpectator()) {
            var data = getData(level);
            MarketDesk desk = MarketDesk.find(pos, MneraNative.blockId(block), MneraNative.dimensionId(level), data.allVillages());
            if (desk != null) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                var provider = new SimpleMenuProvider(
                        (id, inv, user) -> new BeaconMenu(MneraRegistries.BEACON_MENU.get(), id, level, pos, block).merchant(desk),
                        Component.translatable("gui.mnera.shop.title"));
                player.openMenu(provider, buf -> buf.writeBlockPos(pos));
                return;
            }
        }
        boolean moving = block == MneraRegistries.MOVE_BEACON.get();
        if (!moving && block != MneraRegistries.BEACON.get()) return;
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
                                        MneraRegistries.BEACON_MENU.get(), id, level, pos, block),
                        Component.translatable(
                                moving
                                        ? "block.mnera.relocation_beacon"
                                        : "block.mnera.construction_beacon"));
        player.openMenu(provider, buf -> buf.writeBlockPos(pos));
    }

    private static String readBeacon(
            ServerPlayer player, ServerLevel level, BlockPos pos, BeaconMenu menu, String cmd) {
        var data = getData(level);
        if (menu != null && menu.market != null) {
            return menu.market.run(player, level, data.allVillages(), v -> canManageVillage(player, data, v),
                    new LevelTerrainProbe(level, data), data.bank(), data.ledgerService(), data.economy(), cmd, data::setDirty);
        }
        if (menu != null && level.getBlockState(pos).is(MneraRegistries.MOVE_BEACON.get())) {
            String dim = MneraNative.dimensionId(level);
            var world =
                    new com.monetera.mnera.village.RelocationService.World(
                            dim,
                            MneraNative.biomeId(level, pos),
                            data.allVillages(),
                            v -> canManageVillage(player, data, v),
                            v -> {
                                var where = v.getHubPos();
                                return level.getBlockEntity(
                                                        new BlockPos(
                                                                where.x(), where.y(), where.z()))
                                                instanceof CooperationHubBlockEntity hub
                                        && v.getVillageId().equals(hub.getVillageId())
                                        && hub.localContainer().isEmpty();
                            },
                            data.bank(),
                            data.ledgerService(),
                            new LevelTerrainProbe(level, data),
                            MneraDataLoader.workplaceCatalog(),
                            stack -> MneraNative.toSlotStack(stack, level.registryAccess()),
                            MneraNative::itemIdHasTag,
                            BlockStateSpecParser::parse,
                            MneraNative::blockId,
                            MneraNative.villageHouses(level),
                            MneraRegistries.MOVE_BEACON.get(),
                            MneraRegistries.COOPERATION_HUB_BLOCK.get(),
                            (p, id) -> {
                                if (!(level.getBlockEntity(p)
                                        instanceof CooperationHubBlockEntity hub)) return false;
                                hub.setVillageId(id);
                                return true;
                            },
                            p -> data.removePlayerPlaced(dim, p),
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
                MneraNative.dimensionId(level),
                v -> canManageVillage(player, data, v),
                cmd,
                new LevelTerrainProbe(level, data),
                MneraDataLoader.workplaceCatalog(),
                MneraNative::blockExists,
                level.getGameTime());
    }

    /** Handle a physical construction or relocation beacon. */
    public static void beaconAction(ServerPlayer player, BeaconMenu menu, String command) {
        if (player.containerMenu != menu
                || !menu.stillValid(player)
                || !(player.level() instanceof ServerLevel level)) return;
        if (!menu.inLevel(level)) return;
        var json = readBeacon(player, level, menu.pos, menu, command);
        MneraNative.sendToPlayer(player, new MneraSyncPayload("BEACON", menu.pos, json));
    }

    private static void drawSites(ServerPlayer player, ServerLevel level) {
        var data = getData(level);
        boolean holding =
                player.getMainHandItem().is(MneraRegistries.BEACON_ITEM.get())
                        || player.getOffhandItem().is(MneraRegistries.BEACON_ITEM.get());
        String frame =
                ServerSurvey.project(
                        player,
                        level,
                        MneraNative.dimensionId(level),
                        holding,
                        data.allVillages(),
                        v -> canManageVillage(player, data, v));
        if (!frame.isEmpty())
            MneraNative.sendToPlayer(player, new MneraSyncPayload("OUTLINE", BlockPos.ZERO, frame));
    }

    private static void registerBuiltInActionHandlers() {
        MneraActionRegistry.register("BEACON","PLAN", ctx -> {
            if (ctx.player().containerMenu instanceof BeaconMenu menu && menu.pos.equals(ctx.blockPos()))
                beaconAction(ctx.player(),menu,JsonLite.getString(ctx.args(),"request",""));
        });
        MneraActionRegistry.registerScreenFallback("ATM", ctx ->
                handleAtmAction(ctx.player(), ctx.level(), ctx.blockPos(), ctx.action(), ctx.args()));
        MneraActionRegistry.registerScreenFallback("HUB", ctx ->
                handleHubAction(ctx.player(), ctx.level(), ctx.blockPos(), ctx.action(), ctx.args()));
        MneraActionRegistry.registerScreenFallback("TERMINAL", ctx ->
                handleTerminalAction(ctx.player(), ctx.level(), ctx.action(), ctx.args()));
        MneraActionRegistry.registerScreenFallback("MAYOR", ctx ->
                handleMayorAction(ctx.player(), ctx.level(), ctx.action(), ctx.args()));
    }

    /** Retrieves the single world-wide {@link MoneteraSavedData} stored on the Overworld. */
    public static MoneteraSavedData getData(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        return MoneteraSavedData.getOrCreate(overworld != null ? overworld : level);
    }

    /**
     * Exposes the world's {@link CommercialPeripheralApi} facade for Computera ({@code cpera})
     * and third-party automation/peripheral mods.
     */
    public static CommercialPeripheralApi commercialPeripheralApi(ServerLevel level) {
        return getData(level).peripheralApi();
    }

    /**
     * Exposes the world's strong-conservation {@link LedgerService} for financial extensions.
     */
    public static LedgerService ledgerService(ServerLevel level) {
        return getData(level).ledgerService();
    }

    /** Broadcasts active goods, mint recipes, categories, legal tenders, and active market events to all clients. */
    public static void broadcastCatalogSync(MinecraftServer server) {
        if (server == null) {
            return;
        }
        ServerLevel overworld = server.overworld();
        long tick = overworld != null ? overworld.getGameTime() : 0L;
        String json = MneraDataLoader.buildCatalogSyncJson(tick, overworld == null ? List.of()
                : getData(overworld).economy().macroEventRegistry().activeEventsAt(tick));
        MneraNative.sendToAllPlayers(server, new MneraCatalogSyncPayload(json));
    }

    /** Sends active catalog and macro market event metadata to a single joining player. */
    public static void sendCatalogSync(ServerPlayer player, ServerLevel level) {
        if (player == null || level == null) {
            return;
        }
        ServerLevel overworld = level.getServer() != null ? level.getServer().overworld() : level;
        long tick = overworld != null ? overworld.getGameTime() : level.getGameTime();
        String json = MneraDataLoader.buildCatalogSyncJson(tick, overworld == null ? List.of()
                : getData(overworld).economy().macroEventRegistry().activeEventsAt(tick));
        MneraNative.sendToPlayer(player, new MneraCatalogSyncPayload(json));
    }

    /** Marks world economy data dirty for disk persistence. */
    public static void markDirty(ServerLevel level) {
        getData(level).setDirty();
    }

    /** Records newly minted coins in {@link MacroEconomyEngine}. */
    public static void recordCoinsMinted(ServerLevel level, long faceValueTotal) {
        MoneteraSavedData data = getData(level);
        data.economy().recordMinting(faceValueTotal);
        data.setDirty();
    }

    /**
     * Records newly minted coins with full recipe and machine metadata, firing two-phase
     * {@link com.monetera.mnera.api.event.CurrencyMintEvent} hooks on {@link com.monetera.mnera.api.event.EconomyEventBus}.
     */
    public static long recordCoinsMinted(
            ServerLevel level,
            MintRecipe recipe,
            String mintedItemId,
            int outputCount,
            boolean primitiveMachine,
            UUID actorUuid
    ) {
        MoneteraSavedData data = getData(level);
        long faceValue = recipe != null ? recipe.totalFaceValue() : 0L;
        long recorded = data.economy().recordMinting(
                recipe,
                mintedItemId,
                outputCount,
                faceValue,
                primitiveMachine,
                actorUuid,
                level.getGameTime()
        );
        if (recorded > 0L) {
            data.setDirty();
        }
        return recorded;
    }

    /** Looks up a village by UUID. */
    public static Optional<VillageRecord> getVillage(ServerLevel level, UUID villageId) {
        return getData(level).getVillage(villageId);
    }

    /** Looks up a village whose Hub position matches {@code pos} in {@code level}. */
    public static Optional<VillageRecord> findVillageByHubPos(ServerLevel level, BlockPos pos) {
        String dim = MneraNative.dimensionId(level);
        for (VillageRecord v : getData(level).allVillages()) {
            if (v.inTransit()) continue;
            if (dim.equals(v.getDimensionId())
                    && v.getHubPos().x() == pos.getX()
                    && v.getHubPos().y() == pos.getY()
                    && v.getHubPos().z() == pos.getZ()) {
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }

    /** Finds the nearest tracked village within {@code maxHorizontalDist} blocks of {@code pos}. */
    public static Optional<VillageRecord> findNearestVillage(ServerLevel level, BlockPos pos, int maxHorizontalDist) {
        String dim = MneraNative.dimensionId(level);
        long maxDistSq = (long) maxHorizontalDist * maxHorizontalDist;
        VillageRecord best = null;
        long bestDistSq = Long.MAX_VALUE;
        for (VillageRecord v : getData(level).allVillages()) {
            if (v.inTransit()) continue;
            if (!dim.equals(v.getDimensionId())) {
                continue;
            }
            long dx = v.getHubPos().x() - pos.getX();
            long dz = v.getHubPos().z() - pos.getZ();
            long d2 = dx * dx + dz * dz;
            if (d2 <= maxDistSq && d2 < bestDistSq) {
                bestDistSq = d2;
                best = v;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Creates or returns an existing VillageRecord for a newly placed Hub (e.g. Creative placement). */
    public static VillageRecord getOrCreateVillageForHub(ServerLevel level, BlockPos pos, UUID ownerUuid) {
        Optional<VillageRecord> existing = findVillageByHubPos(level, pos);
        if (existing.isPresent()) {
            VillageRecord rec = existing.get();
            if (rec.isPartnered() && !rec.isHubDeployed()) {
                rec.setHubDeployed(true);
                getData(level).setDirty();
            }
            return rec;
        }
        MoneteraSavedData data = getData(level);
        var style = VillageIds.biome(MneraNative.biomeId(level, pos));
        String name = generateVillageName(pos);
        VillageRecord v = new VillageRecord(
                UUID.randomUUID(),
                MneraNative.dimensionId(level),
                name,
                new BlockPos3i(pos.getX(), pos.getY(), pos.getZ()),
                style.legacyFallback()
        );
        v.setBiomeStyleId(style.id());
        if (ownerUuid != null) {
            MneraConfig cfg = MneraDataLoader.config();
            String activeCo = data.bank().getPersonal(ownerUuid)
                    .map(BankAccountManager.PersonalAccount::activeCompanyId)
                    .orElse(null);
            long extraWc = v.establishPartnershipWithWorkingCapital(
                    ownerUuid,
                    activeCo,
                    cfg.negotiationCostUc(),
                    cfg.initialVillageWorkingCapital()
            );
            if (extraWc > 0L) {
                data.economy().recordExternalIssuance(extraWc, 0L, extraWc, "Village Working Capital");
            }
            v.setHubDeployed(true);
            long dayTime = overworldDayTime(level);
            v.anchorStipendIfUnset(dayTime);
            refreshVillageOrders(level, data, v, dayTime);
        }
        data.putVillage(v);
        if (ownerUuid != null) {
            syncMacroAccountTotals(data);
        }
        return v;
    }

    private static long overworldDayTime(ServerLevel level) {
        return MneraNative.dayTime(level);
    }

    private static void syncMacroAccountTotals(MoneteraSavedData data) {
        data.syncMacroAccountTotals();
    }

    /**
     * Restores a partnered village's Cooperation Hub block and block entity at its canonical
     * coordinates (used by OP recovery command {@code /mnera restore_hub}).
     */
    public static BlockPos restoreHubBlock(ServerLevel fallbackLevel, VillageRecord v) {
        if (v.inTransit()) throw new IllegalStateException("Village in transit");
        ServerLevel targetLevel = resolveDimensionLevel(fallbackLevel.getServer(), v.getDimensionId(), fallbackLevel);
        BlockPos hubPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
        targetLevel.setBlock(hubPos, MneraRegistries.COOPERATION_HUB_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
        if (targetLevel.getBlockEntity(hubPos) instanceof CooperationHubBlockEntity be) {
            be.setVillageId(v.getVillageId());
        }
        v.setHubDeployed(true);
        v.anchorStipendIfUnset(overworldDayTime(targetLevel));
        getData(targetLevel).setDirty();
        return hubPos;
    }

    // =========================================================================
    // Server Tick Loop (Virtual Economy + Loaded Village Scans + Construction)
    // =========================================================================

    private static void tickServerLevel(ServerLevel level) {
        long gameTime = level.getGameTime();
        boolean isOverworld = level.dimension() == Level.OVERWORLD;
        MoneteraSavedData data = getData(level);
        MneraConfig cfg = MneraDataLoader.config();

        if (isOverworld) {
            MneraDataLoader.runPendingGoodsAudit();
            tickOverworldVirtualEconomy(level, data, cfg, gameTime);
        }

        // Gradual construction ticker for villages belonging to this dimension
        String dimId = MneraNative.dimensionId(level);
        for (VillageRecord v : data.allVillages()) {
            if (v.inTransit()) continue;
            if (!dimId.equals(v.getDimensionId())) {
                continue;
            }
            tickVillageConstruction(level, data, v);
        }

        // Every tick: keep negotiating Mayors halted and facing the negotiating player
        tickActiveNegotiations(level, dimId);

        // Every 20 ticks: keep non-negotiating Mayors anchored to their village Bell / Hub plaza
        if (gameTime % 20L == 0L) {
            tickMayorPlazaAnchors(level, data, dimId);
        }

        // Periodic Bell/Hub village scan & Mayor election near online players (every 80 ticks)
        if (gameTime % 80L == 0L) {
            scanLoadedVillagesAndMayors(level, data, gameTime);
        }
    }

    /** Starts an active negotiation lock so {@code mayor} halts and faces {@code player}. */
    public static void startMayorNegotiation(ServerPlayer player, ServerLevel level, Entity mayor) {
        if (player == null || level == null || mayor == null) {
            return;
        }
        ACTIVE_NEGOTIATIONS.put(mayor.getUUID(), new ActiveNegotiation(player.getUUID(), MneraNative.dimensionId(level)));
        MneraNative.holdMayorForNegotiation(mayor, player);
    }

    /** Releases a specific Mayor from active negotiation tracking. */
    public static void endMayorNegotiation(ServerPlayer player, UUID mayorUuid) {
        if (mayorUuid == null) {
            return;
        }
        ActiveNegotiation removed = ACTIVE_NEGOTIATIONS.remove(mayorUuid);
        if (player != null && player.level() instanceof ServerLevel level) {
            Entity e = level.getEntity(mayorUuid);
            if (e != null) {
                MneraNative.setVillagerTradingPlayer(e, null);
            } else if (removed != null && level.getServer() != null) {
                ServerLevel target = resolveDimensionLevel(level.getServer(), removed.dimensionId(), level);
                Entity other = target.getEntity(mayorUuid);
                if (other != null) {
                    MneraNative.setVillagerTradingPlayer(other, null);
                }
            }
        }
    }

    /** Releases all Mayors currently negotiating with {@code player} (logout / menu close / sign). */
    public static void endAllNegotiationsForPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID pid = player.getUUID();
        List<UUID> toRelease = new ArrayList<>();
        for (Map.Entry<UUID, ActiveNegotiation> entry : ACTIVE_NEGOTIATIONS.entrySet()) {
            if (pid.equals(entry.getValue().playerUuid())) {
                toRelease.add(entry.getKey());
            }
        }
        for (UUID mayorUuid : toRelease) {
            endMayorNegotiation(player, mayorUuid);
        }
    }

    private static void tickActiveNegotiations(ServerLevel level, String dimId) {
        if (ACTIVE_NEGOTIATIONS.isEmpty()) {
            return;
        }
        MinecraftServer server = level.getServer();
        for (Map.Entry<UUID, ActiveNegotiation> entry : new ArrayList<>(ACTIVE_NEGOTIATIONS.entrySet())) {
            ActiveNegotiation neg = entry.getValue();
            if (!dimId.equals(neg.dimensionId())) {
                continue;
            }
            UUID mayorUuid = entry.getKey();
            Entity mayor = level.getEntity(mayorUuid);
            ServerPlayer player = server != null ? server.getPlayerList().getPlayer(neg.playerUuid()) : null;
            boolean valid = mayor != null
                    && mayor.isAlive()
                    && player != null
                    && player.isAlive()
                    && player.level() == level
                    && player.containerMenu instanceof MayorNegotiationMenu
                    && mayor.distanceToSqr(player) <= 16.0 * 16.0;
            if (!valid) {
                ACTIVE_NEGOTIATIONS.remove(mayorUuid);
                if (mayor != null) {
                    MneraNative.setVillagerTradingPlayer(mayor, null);
                }
            } else {
                MneraNative.holdMayorForNegotiation(mayor, player);
            }
        }
    }

    private static void tickMayorPlazaAnchors(ServerLevel level, MoneteraSavedData data, String dimId) {
        for (VillageRecord v : data.allVillages()) {
            if (v.inTransit()) continue;
            if (!dimId.equals(v.getDimensionId())) {
                continue;
            }
            UUID mayorUuid = v.getMayorState().getMayorEntityUuid();
            if (mayorUuid == null || ACTIVE_NEGOTIATIONS.containsKey(mayorUuid)) {
                continue;
            }
            BlockPos hubPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
            if (!level.hasChunkAt(hubPos)) {
                continue;
            }
            Entity mayor = level.getEntity(mayorUuid);
            if (mayor != null && mayor.isAlive()) {
                MneraNative.anchorMayorToPlaza(level, mayor, hubPos);
            }
        }
    }

    private static void tickOverworldVirtualEconomy(
            ServerLevel overworld,
            MoneteraSavedData data,
            MneraConfig cfg,
            long gameTime
    ) {
        // 1. Sync bank + village balances into MacroEconomyEngine & prune expired macro market events periodically
        if (gameTime % 40L == 0L) {
            int prunedEvents = data.economy().macroEventRegistry().pruneExpired(gameTime);
            syncMacroAccountTotals(data);
            if (prunedEvents > 0) {
                data.setDirty();
                broadcastCatalogSync(overworld.getServer());
            }
        }

        // 2. Daily municipal upkeep deflationary sink via LedgerService (runs on ALL villages with remaining treasury)
        long currentDay = overworld.getGameTime() / 24_000L;
        if (data.lastUpkeepDay() < 0L) {
            data.setLastUpkeepDay(currentDay);
        } else if (currentDay > data.lastUpkeepDay()) {
            data.setLastUpkeepDay(currentDay);
            long totalUpkeep = 0L;
            double rate = cfg.municipalUpkeepRate();
            if (Double.isFinite(rate) && rate > 0.0) {
                double clampedRate = Math.min(0.25, rate);
                for (VillageRecord v : data.allVillages()) {
                    if (v.inTransit()) continue;
                    long bal = v.getVillageBalance();
                    double target = VillageLevelTable.targetReserve(v.getLevel());
                    if (bal > target) {
                        long excess = (long) Math.floor(bal - target);
                        long upkeep = Math.min(bal, (long) Math.floor(excess * clampedRate));
                        if (upkeep > 0L) {
                            LedgerReceipt receipt = data.ledgerService().execute(LedgerTransaction.sink(
                                    null,
                                    AccountId.village(v.getVillageId()),
                                    upkeep,
                                    TransactionKind.TAX,
                                    gameTime,
                                    "Municipal Upkeep (" + v.getVillageName() + ")"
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
                syncMacroAccountTotals(data);
                data.setDirty();
            }
        }

        // 3. Per-village virtual timers (run even when Hub chunks are unloaded!)
        long dayTime = MneraNative.dayTime(overworld);
        var market = data.economy();
        int marketWeek = Math.max(200, cfg.demandRefreshTicks());
        market.refreshMarketEvents(gameTime);
        if (gameTime % 40L != 0L && market.demandCycleDue(dayTime, marketWeek)) {
            syncMacroAccountTotals(data);
        }
        if (market.advanceDemandCycleIfDue(dayTime, marketWeek, gameTime).isPresent()) {
            MintOrders.close(data.bank(), data.economy());
            data.setDirty();
        }
        boolean runAutoFulfill = (gameTime % cfg.autoFulfillIntervalTicks()) == 0L;
        boolean runAidTick = (gameTime % 20L) == 0L;

        for (VillageRecord v : data.allVillages()) {
            if (v.district().arrivals(v, data.ledgerService(), data.economy(), gameTime)) data.setDirty();
            if (v.inTransit()) continue;
            if (!v.isPartnered()) {
                continue;
            }

            // Re-anchor backward /time set jumps or legacy saves so weekly refreshes never stall
            if (v.normalizeDemandRefreshAnchor(dayTime)) {
                data.setDirty();
            }

            // 3a. Auto-fulfill Buy Orders & Expansion Desire from Inbound 0..499
            if (runAutoFulfill) {
                processAutoFulfill(overworld, data, v, gameTime);
                if (v.district().hasInlet()) {
                    var districtLevel = resolveDimensionLevel(overworld.getServer(),v.getDimensionId(),null);
                    if (districtLevel != null && DepotInlet.dispatch(districtLevel,v,
                            new LevelTerrainProbe(districtLevel,data),data.ledgerService(),data.economy(),data.bank())) data.setDirty();
                }
            }

            // 3b. Fixed weekly calendar dayTime demand order refresh (never early-reset on all-orders-completed)
            if (v.canGenerateOrders()) {
                int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
                boolean neverInitialized = !v.hasInitialOrdersGenerated();
                if (SupplyCycleClock.isRefreshDue(
                        dayTime, v.getLastDemandRefreshTick(), refreshTicks, neverInitialized)) {
                    if (neverInitialized) {
                        v.anchorStipendIfUnset(dayTime);
                    } else if (v.finance().settleWeek(v, dayTime, refreshTicks,
                            cfg.weeklyMunicipalStipendRatio(), data.ledgerService(), data.economy(), gameTime, MneraNative::itemExists)) {
                        data.setDirty();
                    }
                    refreshVillageOrders(overworld, data, v, dayTime);
                }
            }

            // 3c. Periodic Expansion Desire generation (paused when expansionPaused == true)
            if (!v.isExpansionPaused()
                    && v.canGenerateOrders()
                    && v.style().isPresent()
                    && v.getActiveExpansion() == null
                    && v.getActiveConstructionJob().isEmpty()
                    && (gameTime - v.getLastExpansionTick()) >= cfg.expansionIntervalTicks()) {
                boolean hasWater = isWaterNearVillage(overworld, v);
                RESOURCES.propose(PLANNER, v, hasWater,
                        "exp_" + gameTime + "_" + v.getOccupiedZones().size()).ifPresent(v::setActiveExpansion);
                v.setLastExpansionTick(gameTime);
                data.setDirty();
            }

            // 3d. Aid construction background gathering & site planning (NEVER paused by expansionPaused!)
            if (runAidTick && !v.getAidProjects().isEmpty()) {
                tickVillageAidProjects(overworld, data, cfg, v, gameTime);
            }
        }

    }

    private static void processAutoFulfill(
            ServerLevel overworld,
            MoneteraSavedData data,
            VillageRecord v,
            long gameTime
    ) {
        BankAccountManager.AccountRef payoutAccount = resolveVillageOwnerAccount(data, v);

        // Auto-fulfill Village Buy Orders
        List<VillageTradeOrder> snapshot = new ArrayList<>(v.getActiveOrders());
        for (VillageTradeOrder order : snapshot) {
            if (order.side() != OrderSide.VILLAGE_BUYS || !order.autoFulfill() || order.isCompleted()) {
                continue;
            }
            if (payoutAccount == null) continue;
            VillageRecord.TradeExecutionResult res = v.executeBuyOrderAndRecord(
                    order.orderId(), order.remainingQty(), buildOrderSlotMatcher(order, overworld.registryAccess()),
                    data.economy(), MneraDataLoader.goodsCatalog());
            if (res.success() && res.executedQty() > 0) {
                data.bank().creditAccount(
                        payoutAccount,
                        res.totalCurrency(),
                        BankAccountManager.TransactionType.TRADE_SELL,
                        gameTime,
                        v.getVillageName(),
                        "Auto-fulfill " + order.itemId()
                );
                data.economy().recordInternalTransferRebalance(res.totalCurrency(), -res.totalCurrency());
                data.setDirty();
            }
        }

        // Auto-fulfill Expansion Desire & auto-launch ready desires once funds/site are available
        ExpansionDesire desire = v.getActiveExpansion();
        if (desire != null && !desire.completed() && !v.isExpansionPaused()
                && RESOURCES.supports(v, desire)) {
            ExpansionDesire current = desire;
            if (current.autoFulfill()) {
                ExpansionDesire updated = current.pullAvailableFromInbound(v.getStorage(), MneraNative::itemIdHasTag);
                if (!updated.equals(current)) {
                    v.setActiveExpansion(updated);
                    data.setDirty();
                    current = updated;
                }
            }
            if (current.allMaterialsDelivered() && gameTime >= v.getNextAutoExpansionRetryTick()) {
                boolean launched = tryLaunchExpansionFromDesire(overworld, data, v, gameTime, null);
                if (!launched && v.getVillageBalance() >= current.constructionBudgetCost()) {
                    v.setNextAutoExpansionRetryTick(gameTime + 400L);
                }
            }
        }
    }

    private static void tickVillageAidProjects(
            ServerLevel overworld,
            MoneteraSavedData data,
            MneraConfig cfg,
            VillageRecord v,
            long gameTime
    ) {
        // 1. Advance the head COLLECTING aid project (works even while village chunks are unloaded)
        double gatherSpeed = v.getEmploymentStats().gatherSpeedMultiplier(cfg);
        double delta = 20.0 * gatherSpeed;
        for (AidConstructionProject proj : v.getAidProjects()) {
            if (proj.status() == AidConstructionProject.Status.COLLECTING && RESOURCES.supports(v, proj)) {
                AidConstructionProject updated = proj.advanceGathering(delta);
                if (!updated.equals(proj)) {
                    v.updateAidProject(updated);
                    data.setDirty();
                }
                break;
            }
        }

        // 2. Plan & launch any WAITING_SITE or (every 400 ticks) NO_SITE project once Hub chunk is loaded
        boolean retryNoSite = (gameTime % 400L) == 0L;
        ServerLevel targetLevel = null;
        boolean hubLoaded = false;
        boolean checkedLoaded = false;

        for (AidConstructionProject proj : new ArrayList<>(v.getAidProjects())) {
            if (!RESOURCES.supports(v, proj)) {
                continue;
            }
            boolean shouldAttempt = proj.status() == AidConstructionProject.Status.WAITING_SITE
                    || (proj.status() == AidConstructionProject.Status.NO_SITE && retryNoSite);
            if (!shouldAttempt) {
                continue;
            }
            if (!checkedLoaded) {
                targetLevel = resolveDimensionLevel(overworld.getServer(), v.getDimensionId(), overworld);
                BlockPos hubPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
                hubLoaded = targetLevel.hasChunkAt(hubPos);
                checkedLoaded = true;
            }
            if (!hubLoaded) {
                break;
            }

            String jobId = "aid_job_" + proj.projectId();
            LevelTerrainProbe probe = new LevelTerrainProbe(targetLevel, data);
            ExpansionPlanner.PlanResult plan = CivicPlanner.planAid(
                    PLANNER, v, proj.toWorkplaceSpec(), proj.size(), probe, jobId, proj.reservedZone()
            );
            if (plan.success()) {
                if (proj.reservedZone() != null && !proj.reservedZone().equals(plan.reservedZone())) {
                    v.removeOccupiedZone(proj.reservedZone());
                }
                PLANNER.commitPlanWithPriority(v, plan, gameTime, true);
                AidConstructionProject building = proj
                        .withReservedZone(plan.reservedZone())
                        .withBuilding(plan.job().getJobId());
                v.updateAidProject(building);
                data.setDirty();
                notifyVillageOwnerOrNearby(
                        targetLevel,
                        v,
                        Component.translatable(
                                "status.mnera.aid.building",
                                v.getVillageName(),
                                workplaceDisplayComponent(building)
                        ).withStyle(ChatFormatting.AQUA)
                );
            } else if (proj.status() == AidConstructionProject.Status.WAITING_SITE) {
                v.updateAidProject(proj.withStatus(AidConstructionProject.Status.NO_SITE));
                data.setDirty();
                notifyVillageOwnerOrNearby(
                        targetLevel,
                        v,
                        Component.translatable(
                                "status.mnera.aid.no_site_waiting",
                                v.getVillageName(),
                                workplaceDisplayComponent(proj)
                        ).withStyle(ChatFormatting.YELLOW)
                );
            }
        }
    }

    private static void tickVillageConstruction(ServerLevel level, MoneteraSavedData data, VillageRecord v) {
        if (v.getConstructionQueue().isEmpty()) return;
        var probe = v.planning().terrain(v, new LevelTerrainProbe(level, data));
        ConstructionJob job = ConstructionJob.runnable(v, probe, level.getGameTime()).orElse(null);
        if (job == null) return;
        boolean wasBlocked = job.isBlocked();
        int previous = job.getPlacedCount();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        ConstructionJob.StepResult step = job.tickChecked(probe, wp -> {
            BlockPos pos = new BlockPos(wp.pos().x(), wp.pos().y(), wp.pos().z());
            BlockState target = BlockStateSpecParser.parse(wp.blockStateSpec());
            if (target.isAir() || !wp.blockId().equals(MneraNative.blockId(target))
                    || !level.setBlock(pos, target, flags)) return false;
            level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    3, 0.25, 0.25, 0.25, 0.01);
            level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.45F, 1.0F);
            return true;
        });
        if (previous == 0 && !step.placedBlocks().isEmpty()) {
            if (v.creditAidOnStart(job, data.economy()) > 0L) data.syncMacroAccountTotals();
        }
        if (job.isBlocked() && !wasBlocked) {
            AidConstructionProject aid = v.findAidProjectByJobId(job.getJobId()).orElse(null);
            Component message = aid != null && job.retryUnstartedAid(v)
                    ? Component.translatable("status.mnera.aid.no_site_waiting", v.getVillageName(),
                            workplaceDisplayComponent(aid))
                    : Component.translatable("status.mnera.construction.blocked", v.getVillageName());
            notifyVillageOwnerOrNearby(level, v, message.copy().withStyle(ChatFormatting.YELLOW));
            data.setDirty();
        }
        if (step.completedNow()) {
            handleConstructionCompleted(level, data, v, job, step.spawnMarkersToTrigger());
            v.pruneCompletedConstructionJobs();
        }
        if (!step.placedBlocks().isEmpty()) data.setDirty();
    }

    private static void handleConstructionCompleted(
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord v,
            ConstructionJob job,
            List<SpawnMarker.WorldSpawnMarker> markers
    ) {
        BlockPos hub = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
        int popCap = MneraDataLoader.levelTable().getSpecClamped(v.getLevel()).maxPopulationCap();
        int spawnedVillagers = 0;
        if (markers.stream().anyMatch(m -> m.kind() == SpawnMarker.MarkerKind.VILLAGER)) {
            // A second house may have finished since the last scheduled village census.
            v.setPopulation(MneraNative.findVillagersInRadius(level, hub, v.effectiveVillagerScanRadius()).size());
        }

        // Collect unemployed non-nitwit non-mayor adult villagers for any WORKSTATION markers
        boolean hasWorkstations = markers.stream().anyMatch(m -> m.kind() == SpawnMarker.MarkerKind.WORKSTATION);
        List<Entity> unemployedCandidates = List.of();
        Set<UUID> assignedVillagers = new HashSet<>();
        if (hasWorkstations) {
            UUID mayorUuid = v.getMayorState().getMayorEntityUuid();
            List<Entity> allNearby = MneraNative.findVillagersInRadius(level, hub, v.effectiveVillagerScanRadius());
            List<Entity> eligible = new ArrayList<>();
            for (Entity e : allNearby) {
                if (mayorUuid != null && mayorUuid.equals(e.getUUID())) {
                    continue;
                }
                if (!MneraNative.isAdultVillager(e) || MneraNative.isNitwitVillager(e)) {
                    continue;
                }
                if (VillageEmploymentStats.isUnemployedProfession(MneraNative.villagerProfessionId(e))) {
                    eligible.add(e);
                }
            }
            unemployedCandidates = eligible;
        }

        for (SpawnMarker.WorldSpawnMarker marker : markers) {
            BlockPos pos = new BlockPos(marker.pos().x(), marker.pos().y(), marker.pos().z());
            if (marker.kind() == SpawnMarker.MarkerKind.VILLAGER) {
                if (v.getPopulation() + spawnedVillagers < popCap && MneraNative.trySpawnVillager(level, pos)) {
                    spawnedVillagers++;
                }
            } else if (marker.kind() == SpawnMarker.MarkerKind.ANIMAL) {
                MneraNative.spawnAnimal(level, pos, marker.hint());
            } else if (marker.kind() == SpawnMarker.MarkerKind.WORKSTATION) {
                Entity best = null;
                double bestDistSq = Double.MAX_VALUE;
                for (Entity candidate : unemployedCandidates) {
                    if (assignedVillagers.contains(candidate.getUUID())) {
                        continue;
                    }
                    double d2 = candidate.blockPosition().distSqr(pos);
                    if (d2 < bestDistSq) {
                        bestDistSq = d2;
                        best = candidate;
                    }
                }
                if (best != null
                        && MneraNative.assignVillagerToWorkstation(level, best, pos, marker.hint())) {
                    assignedVillagers.add(best.getUUID());
                }
            }
        }

        if (spawnedVillagers > 0) {
            v.setPopulation(v.getPopulation() + spawnedVillagers);
            int desiredGolems = v.getPopulation() / 10;
            MneraNative.spawnIronGolemIfNeeded(level, hub, 36.0, desiredGolems);
        }

        // Aid construction completion: remove completed aid record, refresh employment stats immediately, notify
        Optional<AidConstructionProject> completedAid = v.findAidProjectByJobId(job.getJobId());
        if (completedAid.isPresent() || job.getProjectType().isAidWorkplace()) {
            Component wpTitle;
            if (completedAid.isPresent()) {
                AidConstructionProject aidProj = completedAid.get();
                if (CivicProject.releaseSiteOnCompletion(aidProj.professionId()) && aidProj.reservedZone() != null) {
                    v.removeOccupiedZone(aidProj.reservedZone());
                }
                v.incrementCompletedAidCount(aidProj.professionId());
                v.removeAidProject(aidProj.projectId());
                wpTitle = workplaceDisplayComponent(aidProj);
            } else {
                wpTitle = Component.translatable(
                        VillageIds.projectLabel(job.getProjectTypeId())
                );
            }
            if (level.hasChunkAt(hub)) {
                evaluateVillageMayorAndPop(level, data, v, hub, level.getGameTime());
            }
            notifyVillageOwnerOrNearby(
                    level,
                    v,
                    Component.translatable("status.mnera.aid.completed", v.getVillageName(), wpTitle)
                            .withStyle(ChatFormatting.GREEN)
            );
            data.setDirty();
            return;
        }

        // Regular expansion completion: notify owner if online
        if (v.getOwnerPlayerUuid() != null) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(v.getOwnerPlayerUuid());
            if (owner != null) {
                Component projectTitle = Component.translatable(
                        VillageIds.projectLabel(job.getProjectTypeId())
                );
                owner.sendSystemMessage(Component.translatable(
                        "status.mnera.expansion.completed", v.getVillageName(), projectTitle
                ).withStyle(ChatFormatting.GREEN));
            }
        }
    }

    private static void scanLoadedVillagesAndMayors(ServerLevel level, MoneteraSavedData data, long gameTime) {
        String dimId = MneraNative.dimensionId(level);

        // 1. Update already-tracked villages whose hub chunk is loaded
        for (VillageRecord v : new ArrayList<>(data.allVillages())) {
            if (v.inTransit()) continue;
            if (!dimId.equals(v.getDimensionId())) {
                continue;
            }
            BlockPos hubPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
            if (!level.hasChunkAt(hubPos)) {
                continue;
            }
            evaluateVillageMayorAndPop(level, data, v, hubPos, gameTime);
        }

        // 2. Discover new vanilla villages around Bells near online players
        for (ServerPlayer player : level.players()) {
            BlockPos pPos = player.blockPosition();
            List<Entity> nearbyVillagers = MneraNative.findVillagersInRadius(level, pPos, 48.0);
            if (nearbyVillagers.size() < MayorElectionRules.MIN_VILLAGERS_FOR_MAYOR) {
                continue;
            }
            if (findNearestVillage(level, pPos, MneraConstants.MIN_VILLAGE_SEPARATION).isPresent()) {
                continue;
            }
            BlockPos bellPos = findNearbyBell(level, pPos, 32);
            if (bellPos == null) {
                continue;
            }
            if (findNearestVillage(level, bellPos, MneraConstants.MIN_VILLAGE_SEPARATION).isPresent()) {
                continue;
            }
            List<Entity> villageVillagers = MneraNative.findVillagersInRadius(
                    level, bellPos, MneraConstants.VILLAGE_SCAN_RADIUS
            );
            if (villageVillagers.size() < MayorElectionRules.MIN_VILLAGERS_FOR_MAYOR) {
                continue;
            }
            var style = VillageIds.biome(MneraNative.biomeId(level, bellPos));
            VillageRecord discovered = new VillageRecord(
                    UUID.randomUUID(),
                    dimId,
                    generateVillageName(bellPos),
                    new BlockPos3i(bellPos.getX(), bellPos.getY(), bellPos.getZ()),
                    style.legacyFallback()
            );
            discovered.setBiomeStyleId(style.id());
            data.putVillage(discovered);
            evaluateVillageMayorAndPop(level, data, discovered, bellPos, gameTime);
        }
    }

    private static BlockPos findNearbyBell(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        int minY = Math.max(MneraNative.minBuildY(level), center.getY() - 16);
        int maxY = Math.min(MneraNative.maxBuildY(level) - 1, center.getY() + 20);
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        long maxDistSq = (long) radius * (long) radius;

        // 1. Fast O(BE) scan over chunk BlockEntities (vanilla Bells always hold a BellBlockEntity)
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (var entry : level.getChunk(cx, cz).getBlockEntities().entrySet()) {
                    BlockPos bp = entry.getKey();
                    if (bp.getY() < minY || bp.getY() > maxY) {
                        continue;
                    }
                    if (!entry.getValue().getBlockState().is(Blocks.BELL)) {
                        continue;
                    }
                    double d = bp.distSqr(center);
                    if (d <= maxDistSq && d < bestDist) {
                        bestDist = d;
                        best = bp.immutable();
                    }
                }
            }
        }
        if (best != null) {
            return best;
        }

        // 2. Fallback exact 1-block step scan (covers both odd and even coordinates)
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if ((long) dx * dx + (long) dz * dz > maxDistSq) {
                    continue;
                }
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    BlockState st = level.getBlockState(cursor);
                    if (st.is(Blocks.BELL)) {
                        double d = cursor.distSqr(center);
                        if (d < bestDist) {
                            bestDist = d;
                            best = cursor.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private static void evaluateVillageMayorAndPop(
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord v,
            BlockPos hubPos,
            long gameTime
    ) {
        List<Entity> villagers = MneraNative.findVillagersInRadius(level, hubPos, v.effectiveVillagerScanRadius());
        int count = villagers.size();
        v.setPopulation(count);

        List<MayorElectionRules.MayorCandidate> candidates = new ArrayList<>(villagers.size());
        List<VillageEmploymentStats.VillagerSnapshot> snapshots = new ArrayList<>(villagers.size());
        Map<UUID, Entity> entityById = new LinkedHashMap<>();
        for (Entity e : villagers) {
            entityById.put(e.getUUID(), e);
            boolean adult = MneraNative.isAdultVillager(e);
            boolean nitwit = MneraNative.isNitwitVillager(e);
            String profId = MneraNative.villagerProfessionId(e);
            candidates.add(new MayorElectionRules.MayorCandidate(
                    e.getUUID(),
                    v.getVillageName(),
                    adult,
                    nitwit,
                    e.isAlive(),
                    MneraNative.villagerXp(e),
                    e.tickCount
            ));
            snapshots.add(new VillageEmploymentStats.VillagerSnapshot(
                    e.getUUID(),
                    adult,
                    nitwit,
                    profId
            ));
        }

        boolean wasPaused = v.getMayorState().isPausedDueToDepopulation();
        MayorElectionRules.ElectionOutcome outcome = MayorElectionRules.evaluate(
                v.getMayorState(), count, candidates, gameTime
        );
        VillageEmploymentStats prevStats = v.getEmploymentStats();
        VillageEmploymentStats nextStats = VillageEmploymentStats.computeFromSnapshots(
                snapshots, outcome.mayorUuid(), gameTime
        );
        v.setEmploymentStats(nextStats);
        if (v.isPartnered() && v.isHubDeployed()) {
            countWorkers(data, v, villagers);
            if (VillageLabor.tick(v, data.bank(), data.ledgerService(), overworldDayTime(level), gameTime,
                    MneraWorldManager::industryStackLimit)) data.setDirty();
        }
        if (prevStats.workforceCount() != nextStats.workforceCount()
                || prevStats.employedCount() != nextStats.employedCount()
                || prevStats.unemployedCount() != nextStats.unemployedCount()
                || prevStats.mayorCountedEmployed() != nextStats.mayorCountedEmployed()
                || !prevStats.activeProfessionCounts().equals(nextStats.activeProfessionCounts())) {
            data.setDirty();
        }
        // Strip legacy/disqualified Mayor tags (e.g. Nitwit Mayors from older saves) from any non-mayor villager
        for (Entity e : villagers) {
            if (outcome.mayorUuid() == null || !e.getUUID().equals(outcome.mayorUuid())) {
                if (MneraNbt.getBoolean(e.getPersistentData(), MneraConstants.TAG_MAYOR, false)) {
                    stripMayorVisuals(e);
                    data.setDirty();
                }
            }
        }
        if (outcome.mayorUuid() != null) {
            Entity mayor = entityById.get(outcome.mayorUuid());
            if (mayor != null) {
                applyMayorVisuals(mayor, v);
            }
        }
        if (outcome.action() == MayorElectionRules.Action.ELECTED_NEW_MAYOR) {
            notifyVillageOwnerOrNearby(level, v, Component.translatable("mayor.mnera.elected", v.getVillageName())
                    .withStyle(ChatFormatting.GOLD));
            data.setDirty();
        } else if (outcome.action() == MayorElectionRules.Action.RESUMED_AND_ELECTED) {
            notifyVillageOwnerOrNearby(level, v, Component.translatable("mayor.mnera.resumed", v.getVillageName())
                    .withStyle(ChatFormatting.GREEN));
            data.setDirty();
        } else if (outcome.action() == MayorElectionRules.Action.PAUSED_DEPOPULATED && !wasPaused) {
            notifyVillageOwnerOrNearby(level, v, Component.translatable("mayor.mnera.paused_depopulated", v.getVillageName())
                    .withStyle(ChatFormatting.RED));
            data.setDirty();
        }
    }

    private static void applyMayorVisuals(Entity villager, VillageRecord v) {
        villager.getPersistentData().putBoolean(MneraConstants.TAG_MAYOR, true);
        villager.getPersistentData().putString(MneraConstants.TAG_MAYOR_VILLAGE_ID, v.getVillageId().toString());
        villager.setCustomName(
                Component.translatable("mayor.mnera.name_format", v.getVillageName()).withStyle(ChatFormatting.GOLD)
        );
        villager.setCustomNameVisible(true);
        villager.setGlowingTag(true);
    }

    private static void stripMayorVisuals(Entity villager) {
        villager.getPersistentData().remove(MneraConstants.TAG_MAYOR);
        villager.getPersistentData().remove(MneraConstants.TAG_MAYOR_VILLAGE_ID);
        villager.setCustomName(null);
        villager.setCustomNameVisible(false);
        villager.setGlowingTag(false);
        MneraNative.setVillagerTradingPlayer(villager, null);
    }

    private static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Entity target = event.getTarget();
        if (!MneraNative.isExactVanillaVillager(target)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        MoneteraSavedData data = getData(serverLevel);
        boolean taggedMayor = MneraNbt.getBoolean(target.getPersistentData(), MneraConstants.TAG_MAYOR, false);
        VillageRecord village = null;
        if (taggedMayor) {
            String vidStr = MneraNbt.getString(target.getPersistentData(), MneraConstants.TAG_MAYOR_VILLAGE_ID, "");
            if (!vidStr.isBlank()) {
                try {
                    village = data.getVillage(UUID.fromString(vidStr)).orElse(null);
                } catch (IllegalArgumentException ignored) {
                    // Fall through
                }
            }
        }
        if (village == null) {
            village = findNearestVillage(
                    serverLevel,
                    target.blockPosition(),
                    Math.max(MneraConstants.VILLAGE_SCAN_RADIUS + 8, VillageRecord.MAX_CONFIGURABLE_RADIUS + 12)
            ).orElse(null);
        }
        if (village == null) {
            return;
        }

        boolean isMayor = taggedMayor || target.getUUID().equals(village.getMayorState().getMayorEntityUuid());
        if (!isMayor && Math.abs(target.blockPosition().getY() - village.getHubPos().y()) > 24) {
            return;
        }

        if (village.isPartnered()) {
            // Cancel vanilla emerald trading inside ALL partnered villages!
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (isMayor) {
                player.sendSystemMessage(Component.translatable(
                        "mayor.mnera.partnered_status",
                        village.getVillageName(),
                        village.getLevel(),
                        village.getVillageBalance(),
                        village.getActiveOrders().size()
                ).withStyle(ChatFormatting.GOLD));
            } else {
                MneraNative.sendActionBar(
                        player,
                        Component.translatable("mayor.mnera.villager_redirect").withStyle(ChatFormatting.YELLOW)
                );
            }
            return;
        }

        if (isMayor) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            UUID villageId = village.getVillageId();
            UUID mayorUuid = target.getUUID();
            BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
            if (MarketDesk.mayor(player, village, data.bank(), data.ledgerService(), serverLevel.getGameTime(), data::setDirty)) return;
            startMayorNegotiation(player, serverLevel, target);
            player.openMenu(
                    new SimpleMenuProvider(
                            (syncId, inv, p) -> new MayorNegotiationMenu(syncId, inv, villageId, hubPos, mayorUuid),
                            Component.translatable("container.mnera.mayor_negotiation")
                    ),
                    buf -> {
                        buf.writeUUID(villageId);
                        buf.writeBlockPos(hubPos);
                        buf.writeBoolean(true);
                        buf.writeUUID(mayorUuid);
                    }
            );
            sendMayorSync(player, serverLevel, village);
        }
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        Entity entity = event.getEntity();
        if (!MneraNative.isVillager(entity)) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        MoneteraSavedData data = getData(level);
        VillageRecord village = null;
        String vidStr = MneraNbt.getString(entity.getPersistentData(), MneraConstants.TAG_MAYOR_VILLAGE_ID, "");
        if (!vidStr.isBlank()) {
            try {
                village = data.getVillage(UUID.fromString(vidStr)).orElse(null);
            } catch (IllegalArgumentException ignored) {
                // Fall through
            }
        }
        if (village == null) {
            for (VillageRecord v : data.allVillages()) {
                if (v.inTransit()) continue;
                if (entity.getUUID().equals(v.getMayorState().getMayorEntityUuid())) {
                    village = v;
                    break;
                }
            }
        }
        if (village == null) {
            return;
        }

        BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
        List<Entity> others = new ArrayList<>();
        List<MayorElectionRules.MayorCandidate> candidates = new ArrayList<>();
        List<VillageEmploymentStats.VillagerSnapshot> snapshots = new ArrayList<>();
        Map<UUID, Entity> byId = new LinkedHashMap<>();
        for (Entity e : MneraNative.findVillagersInRadius(level, hubPos, village.effectiveVillagerScanRadius())) {
            if (e.getUUID().equals(entity.getUUID())) {
                continue;
            }
            others.add(e);
            byId.put(e.getUUID(), e);
            boolean adult = MneraNative.isAdultVillager(e);
            boolean nitwit = MneraNative.isNitwitVillager(e);
            candidates.add(new MayorElectionRules.MayorCandidate(
                    e.getUUID(),
                    village.getVillageName(),
                    adult,
                    nitwit,
                    e.isAlive(),
                    MneraNative.villagerXp(e),
                    e.tickCount
            ));
            snapshots.add(new VillageEmploymentStats.VillagerSnapshot(
                    e.getUUID(),
                    adult,
                    nitwit,
                    MneraNative.villagerProfessionId(e)
            ));
        }

        notifyVillageOwnerOrNearby(
                level,
                village,
                Component.translatable("mayor.mnera.died", village.getVillageName()).withStyle(ChatFormatting.RED)
        );
        MayorElectionRules.ElectionOutcome outcome = MayorElectionRules.onMayorDeathAndReelect(
                village.getMayorState(),
                entity.getUUID(),
                others.size(),
                candidates,
                level.getGameTime()
        );
        village.setPopulation(others.size());
        village.setEmploymentStats(VillageEmploymentStats.computeFromSnapshots(
                snapshots, outcome.mayorUuid(), level.getGameTime()
        ));
        if (outcome.mayorUuid() != null) {
            Entity newMayor = byId.get(outcome.mayorUuid());
            if (newMayor != null) {
                applyMayorVisuals(newMayor, village);
                notifyVillageOwnerOrNearby(
                        level,
                        village,
                        Component.translatable("mayor.mnera.elected", village.getVillageName())
                                .withStyle(ChatFormatting.GOLD)
                );
            }
        }
        data.setDirty();
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.tickCount % 10 == 0 && player.level() instanceof ServerLevel current) drawSites(player,current);
        if (player.tickCount % 100 != 0) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        MoneteraSavedData data = getData(level);
        boolean changed = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty()) {
                if (data.industrialTiers().recordItemMilestone(
                        player.getUUID(), MneraNative.itemId(s), MneraNative::isModLoaded, MneraNative::itemIdHasTag)) {
                    changed = true;
                }
            }
        }
        if (changed) {
            data.setDirty();
        }
    }

    // =========================================================================
    // Demand Generation & Expansion Launch Helpers
    // =========================================================================

    /** Regenerates fresh Sell & Buy orders for {@code v} using DemandGenerator + Season + CPI + Tier + Milestones + Market Events. */
    public static void refreshVillageOrders(
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord v,
            long dayTime
    ) {
        Season season = SeasonSoftBridge.currentSeason(level);
        IndustrialTier tier = resolveVillageIndustrialTier(data, v);
        Set<String> milestones = resolveVillageUnlockedMilestones(data, v);
        MneraDataLoader.demandGenerator().refresh(v, tier, season, data.economy(),
                MneraNative::itemExists, MneraNative::isModLoaded, MneraNative::findFirstItemIdForTag,
                MneraNative::findAllItemIdsForTag, MneraDataLoader.workplaceCatalog(), milestones,
                level.getGameTime(), dayTime, RNG);
        data.setDirty();
    }

    /** Attempts to launch a collision-safe expansion build immediately from {@code v}'s active desire. */
    public static boolean tryLaunchExpansionFromDesire(
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord v,
            long gameTime,
            ServerPlayer feedbackPlayer
    ) {
        if (v.inTransit()) return false;
        ExpansionDesire desire = v.getActiveExpansion();
        if (desire == null || !RESOURCES.supports(v, desire) || !desire.allMaterialsDelivered()) {
            return false;
        }
        ServerLevel targetLevel = resolveDimensionLevel(level.getServer(), v.getDimensionId(), level);
        BlockPos hubPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
        if (!targetLevel.hasChunkAt(hubPos)) {
            return false;
        }
        if (v.getVillageBalance() < desire.constructionBudgetCost()) {
            if (feedbackPlayer != null) {
                MneraNative.sendActionBar(
                        feedbackPlayer,
                        Component.translatable(
                                "status.mnera.expansion.low_funds",
                                desire.constructionBudgetCost(),
                                v.getVillageBalance()
                        ).withStyle(ChatFormatting.RED)
                );
            }
            return false;
        }

        LevelTerrainProbe probe = new LevelTerrainProbe(targetLevel, data);
        ExpansionPlanner.PlanResult plan = PLANNER.planRegistered(
                v, desire.projectTypeId(), probe, "job_" + gameTime + "_" + v.getOccupiedZones().size()
        );
        if (!plan.success()) {
            if (feedbackPlayer != null) {
                MneraNative.sendActionBar(
                        feedbackPlayer,
                        Component.translatable("status.mnera.expansion.no_site").withStyle(ChatFormatting.RED)
                );
            }
            return false;
        }

        if (Long.MAX_VALUE - desire.constructionBudgetCost() < plan.job().earthworksCost()) return false;
        long totalCost = desire.constructionBudgetCost() + plan.job().earthworksCost();
        if (totalCost > 0L) {
            LedgerReceipt receipt = data.ledgerService().execute(LedgerTransaction.sink(
                    null,
                    AccountId.village(v.getVillageId()),
                    totalCost,
                    TransactionKind.SYSTEM_ADJUST,
                    gameTime,
                    "Village Expansion: " + desire.projectTypeId()
            ));
            if (!receipt.success()) {
                if (feedbackPlayer != null) {
                    MneraNative.sendActionBar(
                            feedbackPlayer,
                            Component.translatable(
                                    "status.mnera.expansion.low_funds",
                                    totalCost,
                                    v.getVillageBalance()
                            ).withStyle(ChatFormatting.RED)
                    );
                }
                return false;
            }
        }
        PLANNER.commitPlan(v, plan, gameTime);
        v.setActiveExpansion(null);
        data.setDirty();

        Component projectTitle = Component.translatable(
                VillageIds.projectLabel(desire.projectTypeId())
        );
        notifyVillageOwnerOrNearby(
                targetLevel,
                v,
                Component.translatable("status.mnera.expansion.started", v.getVillageName(), projectTitle)
                        .withStyle(ChatFormatting.AQUA)
        );
        return true;
    }

    /** Forces a collision-safe expansion build immediately (used by {@code /mnera expand}). */
    public static ExpansionPlanner.PlanResult forcePlanAndBuild(
            ServerLevel level,
            VillageRecord v,
            ProjectType explicitType
    ) {
        return forcePlanAndBuildRegistered(level, v, explicitType == null ? null : explicitType.name());
    }

    /** Plans a registered project by stable ID, or selects an eligible one if omitted. */
    public static ExpansionPlanner.PlanResult forcePlanAndBuildRegistered(
            ServerLevel level, VillageRecord v, String explicitType
    ) {
        MoneteraSavedData data = getData(level);
        String type = explicitType != null ? explicitType
                : PLANNER.selectNextProject(v, isWaterNearVillage(level, v)).id();
        LevelTerrainProbe probe = new LevelTerrainProbe(level, data);
        ExpansionPlanner.PlanResult res = PLANNER.planRegistered(
                v, type, probe, "cmd_job_" + level.getGameTime() + "_" + v.getOccupiedZones().size()
        );
        if (res.success()) {
            PLANNER.commitPlan(v, res, level.getGameTime());
            data.setDirty();
        }
        return res;
    }

    // =========================================================================
    // C2S Action Routing (ATM, HUB, TERMINAL, MAYOR)
    // =========================================================================

    public static void handleActionPayload(ServerPlayer player, ServerLevel level, MneraActionPayload payload) {
        MneraActionRegistry.dispatch(player, level, payload);
    }

    private static void handleAtmAction(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            String action,
            Map<String, Object> args
    ) {
        if (!(player.containerMenu instanceof AtmMachineMenu atmMenu) || !pos.equals(atmMenu.blockPos())) {
            return;
        }
        if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof AtmMachineBlockEntity atm)) {
            return;
        }
        if (!atm.stillValid(player)) {
            return;
        }
        MoneteraSavedData data = getData(level);
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(player.getUUID(), player.getName().getString());
        long now = level.getGameTime();
        MutableComponent statusComp = null;

        switch (action) {
            case "DEPOSIT_SLOT", "DEPOSIT_ALL" -> {
                var result = CASH.deposit(player, atm, AtmMachineBlockEntity.SLOT_DEPOSIT,
                        action.equals("DEPOSIT_ALL"), bank, now);
                if (result.amount() > 0) {
                    data.economy().recordCashDepositedToBank(result.amount());
                    data.setDirty();
                    CommerceProgress.deposit(player);
                    statusComp = Component.translatable("status.mnera.atm.deposited", result.amount(),
                            activeAccountLabelComponent(bank, player.getUUID()));
                } else statusComp = Component.translatable(result.error());
            }
            case "WITHDRAW_AMOUNT", "WITHDRAW_DENOM" -> {
                long amount = JsonLite.getLong(args, "amount", 0L);
                List<ItemStack> payout;
                if (action.equals("WITHDRAW_DENOM")) {
                    String requested = JsonLite.getString(args, "denom", "X1");
                    int count = Math.max(1, Math.min(64, JsonLite.getInt(args, "count", 1)));
                    String id = CurrencyDenomination.parse(requested)
                            .map(CurrencyDenomination::mneraItemId).orElse(requested);
                    var registry = LegalTenderRegistry.global();
                    var spec = registry.getById(id).or(() -> registry.findByItemId(id)).orElse(null);
                    payout = spec == null ? List.of() : CASH.payout(spec, count);
                    amount = payout.isEmpty() ? 0 : spec.faceValueUc() * count;
                } else {
                    payout = CurrencyDenomination.isWithinSingleWithdrawalLimit(amount)
                            ? CASH.payout(amount) : List.of();
                }
                if (amount > CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC) {
                    statusComp = Component.translatable("status.mnera.atm.withdraw_limit",
                            CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC);
                } else if (payout.isEmpty()) {
                    statusComp = Component.translatable("status.mnera.atm.invalid_amount");
                } else {
                    var result = bank.withdraw(player.getUUID(), amount, now, "ATM Withdraw");
                    if (result.success()) {
                        dispenseTenderItems(player, atm, payout);
                        data.economy().recordCashWithdrawnFromBank(amount);
                        data.setDirty();
                        statusComp = Component.translatable("status.mnera.atm.withdrawn", amount);
                    } else if (result.errorKey() != null) {
                        statusComp = Component.translatable(result.errorKey());
                    }
                }
            }
            case "CREATE_COMPANY" -> {
                String name = JsonLite.getString(args, "name", "").trim();
                if (name.length() > BankAccountManager.MAX_COMPANY_NAME_LENGTH) {
                    name = name.substring(0, BankAccountManager.MAX_COMPANY_NAME_LENGTH).trim();
                }
                if (!name.isEmpty()) {
                    if (!bank.canJoinAnotherCompany(player.getUUID())) {
                        statusComp = Component.translatable("status.mnera.atm.company_limit");
                    } else {
                        try {
                            BankAccountManager.CompanyAccount co = bank.createCompany(
                                    player.getUUID(), player.getName().getString(), name
                            );
                            bank.setActiveCompany(player.getUUID(), co.companyId());
                            data.setDirty();
                            CommerceProgress.company(player);
                            statusComp = Component.translatable("status.mnera.atm.company_created", co.name(), co.inviteCode());
                        } catch (IllegalStateException ex) {
                            statusComp = Component.translatable("status.mnera.atm.company_limit");
                        }
                    }
                }
            }
            case "JOIN_COMPANY" -> {
                String code = JsonLite.getString(args, "code", "").trim();
                BankAccountManager.BankResult res = bank.joinCompanyByInviteCode(
                        player.getUUID(), player.getName().getString(), code
                );
                if (res.success() && res.accountRef() != null) {
                    bank.setActiveCompany(player.getUUID(), res.accountRef().accountId());
                    data.setDirty();
                    String coName = bank.getCompany(res.accountRef().accountId())
                            .map(BankAccountManager.CompanyAccount::name).orElse(code);
                    statusComp = Component.translatable("status.mnera.atm.company_joined", coName);
                } else if (res.errorKey() != null) {
                    statusComp = Component.translatable(res.errorKey());
                }
            }
            case "LEAVE_COMPANY" -> {
                String coId = JsonLite.getString(args, "companyId", "");
                if (coId.isBlank()) {
                    coId = bank.getPersonal(player.getUUID())
                            .map(BankAccountManager.PersonalAccount::activeCompanyId).orElse("");
                }
                if (!coId.isBlank()) {
                    String coName = bank.getCompany(coId).map(BankAccountManager.CompanyAccount::name).orElse(coId);
                    BankAccountManager.BankResult res = bank.leaveCompany(player.getUUID(), coId, now);
                    if (res.success()) {
                        data.setDirty();
                        statusComp = Component.translatable("status.mnera.atm.company_left", coName);
                    } else if (res.errorKey() != null) {
                        statusComp = Component.translatable(res.errorKey());
                    }
                }
            }
            case "SWITCH_ACCOUNT" -> {
                String coId = JsonLite.getString(args, "companyId", "");
                BankAccountManager.BankResult res = bank.setActiveCompany(
                        player.getUUID(), coId.isBlank() ? null : coId
                );
                if (res.success()) {
                    data.setDirty();
                } else if (res.errorKey() != null) {
                    statusComp = Component.translatable(res.errorKey());
                }
            }
            case "TRANSFER" -> {
                String recipient = JsonLite.getString(args, "recipient", "").trim();
                long amount = JsonLite.getLong(args, "amount", 0L);
                BankAccountManager.BankResult res = executeNamedTransfer(data, player.getUUID(), recipient, amount, now);
                if (res.success()) {
                    data.setDirty();
                    statusComp = Component.translatable("status.mnera.atm.transferred", amount, recipient);
                } else if (res.errorKey() != null) {
                    statusComp = Component.translatable(res.errorKey());
                }
            }
            case "SELECT_SERVICE" -> selectServiceForPlayer(player.getUUID(), ServiceTarget.ATM, JsonLite.getString(args, "serviceId", ""));
            case "SERVICE_ACTION" -> statusComp = dispatchCommercialServiceAction(
                    player, level, data, ServiceTarget.ATM, null, ItemStack.EMPTY, args
            );
            default -> {
            }
        }

        if (statusComp != null) {
            MneraNative.sendActionBar(player, statusComp.withStyle(ChatFormatting.AQUA));
        }
        sendAtmSync(player, level, pos, atm);
    }

    private static BankAccountManager.BankResult executeNamedTransfer(
            MoneteraSavedData data,
            UUID senderUuid,
            String recipient,
            long amount,
            long now
    ) {
        BankAccountManager bank = data.bank();
        if (recipient == null || recipient.isBlank()) {
            return new BankAccountManager.BankResult(false, "status.mnera.atm.invalid_recipient", null, 0L);
        }
        if (amount <= 0L) {
            return new BankAccountManager.BankResult(false, "status.mnera.atm.invalid_amount", null, 0L);
        }
        // Support open namespaced AccountId targets (e.g. "mnera:escrow/lot_1") via LedgerService
        if (recipient.indexOf('/') > 0) {
            try {
                AccountId targetId = AccountId.parse(recipient);
                BankAccountManager.AccountRef senderRef = bank.resolveSettlementAccount(senderUuid);
                if (senderRef.scope() == BankAccountManager.AccountScope.COMPANY) {
                    Optional<BankAccountManager.CompanyAccount> coOpt = bank.getCompany(senderRef.accountId());
                    if (coOpt.isEmpty()) {
                        return new BankAccountManager.BankResult(false, "status.mnera.ledger.account_not_found", senderRef, 0L);
                    }
                    CompanyPermissionPolicy.PermissionDecision decision = CompanyPermissionPolicy.Holder.evaluate(
                            null, coOpt.get(), senderUuid, CompanyPermissionPolicy.CompanyAction.TRANSFER, amount);
                    if (!decision.allowed()) {
                        return new BankAccountManager.BankResult(false, decision.denialReasonKey(), senderRef, coOpt.get().balance());
                    }
                }
                LedgerReceipt receipt = data.ledgerService().execute(LedgerTransaction.simpleTransfer(
                        null,
                        senderRef.toAccountId(),
                        targetId,
                        amount,
                        TransactionKind.TRANSFER_OUT,
                        now,
                        "ATM Transfer"
                ));
                if (receipt.success()) {
                    return new BankAccountManager.BankResult(true, null, senderRef, bank.getBalance(senderRef));
                }
                return new BankAccountManager.BankResult(false, receipt.errorKey(), senderRef, bank.getBalance(senderRef));
            } catch (IllegalArgumentException ignored) {
                // Fall through to named company/player resolution
            }
        }
        // Match company ID or company name first, then player display name
        if (bank.getCompany(recipient).isPresent()) {
            return bank.transferToCompany(senderUuid, recipient, amount, now, "ATM Transfer");
        }
        for (BankAccountManager.CompanyAccount co : bank.allCompanyAccounts().values()) {
            if (co.name().equalsIgnoreCase(recipient)) {
                return bank.transferToCompany(senderUuid, co.companyId(), amount, now, "ATM Transfer");
            }
        }
        Optional<BankAccountManager.PersonalAccount> targetPlayer = bank.findPersonalByName(recipient);
        if (targetPlayer.isPresent()) {
            return bank.transferToPlayer(senderUuid, targetPlayer.get().playerUuid(), amount, now, "ATM Transfer");
        }
        return new BankAccountManager.BankResult(false, "status.mnera.atm.invalid_recipient", null, 0L);
    }

    private static void dispenseTenderItems(ServerPlayer player, AtmMachineBlockEntity atm,
            List<ItemStack> payout) {
        for (ItemStack stack : payout) {
            ItemStack existing = atm.getItem(AtmMachineBlockEntity.SLOT_WITHDRAW);
            if (existing.isEmpty()) {
                atm.setItem(AtmMachineBlockEntity.SLOT_WITHDRAW, stack);
            } else if (ItemStack.isSameItemSameComponents(existing, stack)
                    && existing.getCount() + stack.getCount() <= existing.getMaxStackSize()) {
                existing.grow(stack.getCount());
                atm.setChanged();
            } else {
                CashTransactions.give(player, stack);
            }
        }
    }

    private static void handleHubAction(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            String action,
            Map<String, Object> args
    ) {
        if (!(player.containerMenu instanceof CooperationHubMenu hubMenu) || !pos.equals(hubMenu.blockPos())) {
            return;
        }
        if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof CooperationHubBlockEntity hub)) {
            return;
        }
        if (!hub.stillValid(player)) {
            return;
        }
        VillageRecord village = hub.resolveVillage(level);
        if (village == null) {
            return;
        }
        MoneteraSavedData data = getData(level);
        boolean useCash = JsonLite.getBoolean(args, "cashMode", false);

        if (!"REQUEST_SYNC".equals(action) && !canAccessVillage(player, data, village)) {
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED));
            sendHubSync(player, level, pos, hub, args, "SETTLE_BASKET".equals(action) ? "denied" : "");
            return;
        }

        if ("SETTLE_BASKET".equals(action)) {
            String result = settleBasket(player, level, data, village, JsonLite.getString(args, "request", ""),
                    false, ItemStack.EMPTY);
            sendHubSync(player, level, pos, hub, args, result);
            return;
        }
        if ("WAREHOUSE_CLICK".equals(action)) {
            int slot = JsonLite.getInt(args, "slot", -1);
            boolean shift = JsonLite.getBoolean(args, "shift", false);
            if (slot >= 0 && slot < CooperationHubStorage.TOTAL_SLOTS) {
                handleWarehouseSlotClick(player, level, data, village, slot, shift);
            }
            sendHubSync(player, level, pos, hub, args);
            return;
        }
        if ("WAREHOUSE_DEPOSIT_INV".equals(action)) {
            depositPlayerMatchingToInbound(player, level, data, village);
            sendHubSync(player, level, pos, hub, args);
            return;
        }
        if ("RELOCATE_HUB".equals(action)) {
            if (!canManageVillage(player, data, village)) {
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED));
                return;
            }
            if (!MneraNative.dimensionId(level).equals(village.getDimensionId())) {
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.wrong_dimension").withStyle(ChatFormatting.RED));
                return;
            }
            if (!level.getBlockState(pos).is(MneraRegistries.COOPERATION_HUB_BLOCK.get())
                    || !level.removeBlock(pos, false)) {
                return;
            }
            village.setHubDeployed(false);
            data.setDirty();
            ItemStack packed = new ItemStack(MneraRegistries.COOPERATION_HUB_ITEM.get());
            CooperationHubBlockItem.setBoundVillage(packed, village.getVillageId(), village.getVillageName());
            if (!player.getInventory().add(packed)) {
                player.drop(packed, false);
            }
            player.closeContainer();
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.relocated").withStyle(ChatFormatting.GREEN));
            return;
        }
        if ("TERMINATE_PARTNERSHIP".equals(action)) {
            if (!canManageVillage(player, data, village)) {
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED));
                return;
            }
            String vName = village.getVillageName();
            BankAccountManager bank = data.bank();
            BankAccountManager.AccountRef fallbackRef = bank.resolveSettlementAccount(player.getUUID());
            long now = level.getGameTime();
            for (AidConstructionProject proj : new ArrayList<>(village.getAidProjects())) {
                if (proj.reservedZone() != null) {
                    village.removeOccupiedZone(proj.reservedZone());
                }
                if (village.canCancelAid(proj) && proj.paidIc() > 0L) {
                    BankAccountManager.AccountRef refundRef = resolveAidRefundAccount(bank, proj, fallbackRef);
                    bank.creditAccount(
                            refundRef,
                            proj.paidIc(),
                            BankAccountManager.TransactionType.SYSTEM_ADJUST,
                            now,
                            vName,
                            "Aid Refund (Termination)"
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
            long overworldGameTime = level.getServer().overworld().getGameTime();
            village.terminatePartnership(overworldGameTime);
            village.district().endPartnership(village,data.ledgerService(),overworldGameTime);
            syncMacroAccountTotals(data);
            data.setDirty();
            if (level.getBlockState(pos).is(MneraRegistries.COOPERATION_HUB_BLOCK.get())) {
                BlockState bell = Blocks.BELL.defaultBlockState();
                if (bell.canSurvive(level, pos)) {
                    level.setBlock(pos, bell, Block.UPDATE_ALL);
                } else {
                    level.removeBlock(pos, false);
                }
            }
            player.closeContainer();
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.partnership_terminated", vName).withStyle(ChatFormatting.YELLOW));
            return;
        }

        if ("SELECT_SERVICE".equals(action)) {
            selectServiceForPlayer(player.getUUID(), ServiceTarget.COOPERATION_HUB, JsonLite.getString(args, "serviceId", ""));
            sendHubSync(player, level, pos, hub, args);
            return;
        }
        if ("SERVICE_ACTION".equals(action)) {
            MutableComponent msg = dispatchCommercialServiceAction(
                    player, level, data, ServiceTarget.COOPERATION_HUB, village.getVillageId(), ItemStack.EMPTY, args
            );
            if (msg != null) {
                MneraNative.sendActionBar(player, msg);
            }
            sendHubSync(player, level, pos, hub, args);
            return;
        }

        executeVillageAction(player, level, data, village, hub, action, args, useCash, false, ItemStack.EMPTY);
        sendHubSync(player, level, pos, hub, args);
    }

    private static void handleTerminalAction(
            ServerPlayer player,
            ServerLevel level,
            String action,
            Map<String, Object> args
    ) {
        if (!(player.containerMenu instanceof CommTerminalMenu termMenu)) {
            return;
        }
        ItemStack term = termMenu.isOffhand() ? player.getOffhandItem() : player.getMainHandItem();
        if (!(term.getItem() instanceof CommTerminalItem)) {
            return;
        }
        MoneteraSavedData data = getData(level);

        if ("SELECT_VILLAGE".equals(action)) {
            String vid = JsonLite.getString(args, "villageId", "");
            if (!vid.isBlank()) {
                try {
                    CommTerminalItem.setSelectedVillage(term, UUID.fromString(vid));
                } catch (IllegalArgumentException ignored) {
                    // Ignore invalid UUID
                }
            }
            sendTerminalSync(player, level, term);
            return;
        }
        if ("UNBIND_VILLAGE".equals(action)) {
            String vid = JsonLite.getString(args, "villageId", "");
            if (!vid.isBlank()) {
                try {
                    CommTerminalItem.unbindVillage(term, UUID.fromString(vid));
                } catch (IllegalArgumentException ignored) {
                    // Ignore invalid UUID
                }
            }
            sendTerminalSync(player, level, term);
            return;
        }
        if ("SELECT_SERVICE".equals(action)) {
            selectServiceForPlayer(player.getUUID(), ServiceTarget.COMM_TERMINAL, JsonLite.getString(args, "serviceId", ""));
            sendTerminalSync(player, level, term);
            return;
        }
        if ("SERVICE_ACTION".equals(action)) {
            UUID boundSelected = CommTerminalItem.getSelectedVillage(term);
            MutableComponent msg = dispatchCommercialServiceAction(
                    player, level, data, ServiceTarget.COMM_TERMINAL, boundSelected, term, args
            );
            if (msg != null) {
                MneraNative.sendActionBar(player, msg);
            }
            sendTerminalSync(player, level, term);
            return;
        }

        UUID selectedId = CommTerminalItem.getSelectedVillage(term);
        if (selectedId == null) {
            sendTerminalSync(player, level, term);
            return;
        }
        Optional<VillageRecord> villageOpt = data.getVillage(selectedId);
        if (villageOpt.isEmpty()) {
            sendTerminalSync(player, level, term);
            return;
        }
        if ("SETTLE_BASKET".equals(action)) {
            String result = CommTerminalItem.getBoundVillageIds(term).contains(selectedId)
                    ? settleBasket(player, level, data, villageOpt.get(), JsonLite.getString(args, "request", ""), true, term)
                    : "denied";
            sendTerminalSync(player, level, term, result);
            return;
        }
        if (!"REQUEST_SYNC".equals(action) && !canAccessVillage(player, data, villageOpt.get())) {
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED));
            sendTerminalSync(player, level, term);
            return;
        }

        executeVillageAction(player, level, data, villageOpt.get(), null, action, args, false, true, term);
        sendTerminalSync(player, level, term);
    }

    private static int industryStackLimit(String id) {
        if (!MneraNative.itemExists(id)) return 0;
        ItemStack item = MneraNative.stack(id, 1);
        return item.isEmpty() ? 0 : item.getMaxStackSize();
    }

    private static void countWorkers(MoneteraSavedData data, VillageRecord v, List<Entity> residents) {
        UUID mayor = v.getMayorState().getMayorEntityUuid();
        int eligible = 0;
        var villages = data.allVillages();
        for (Entity e : residents) {
            if (!e.isAlive() || !MneraNative.isAdultVillager(e) || MneraNative.isNitwitVillager(e)
                    || e.getUUID().equals(mayor)) continue;
            BlockPos p = e.blockPosition();
            if (VillageIndustry.belongsTo(v, villages, new BlockPos3i(p.getX(), p.getY(), p.getZ()))) eligible++;
        }
        v.industry().updateWorkforce(eligible);
    }

    private static String settleBasket(ServerPlayer player, ServerLevel level, MoneteraSavedData data,
            VillageRecord village, String request, boolean remote, ItemStack terminal) {
        if (!canAccessVillage(player, data, village)) {
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner"));
            return "denied";
        }
        var result = BasketSettlement.settle(village, player.getUUID(), request, data.bank(), data.ledgerService(),
                data.economy(), MneraDataLoader.goodsCatalog(), overworldDayTime(level), level.getGameTime(),
                order -> buildOrderSlotMatcher(order, level.registryAccess()), order -> {
                    ItemStack sample = MneraNative.stack(order.itemId(), 1);
                    if (sample.isEmpty()) return null;
                    return order.enchantSpec().isBlank() ? new BasketSettlement.Product("", sample.getMaxStackSize())
                            : new BasketSettlement.Product("enchant:" + order.enchantSpec(), 1);
                }, () -> !remote || CommTerminalItem.consumeActionFe(terminal, player,
                        TriModePowerMath.TerminalAction.REMOTE_TRADE));
        if (result.success()) {
            syncMacroAccountTotals(data);
            data.setDirty();
            CommerceProgress.cart(player, remote, result);
        }
        MneraNative.sendActionBar(player, Component.translatable("status.mnera.basket." + result.status(), result.net())
                .withStyle(result.success() ? ChatFormatting.GREEN : ChatFormatting.RED));
        return result.status();
    }

    private static void executeVillageAction(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord village,
            CooperationHubBlockEntity hub,
            String action,
            Map<String, Object> args,
            boolean useCash,
            boolean isTerminal,
            ItemStack terminalStack
    ) {
        long now = level.getGameTime();
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(player.getUUID(), player.getName().getString());
        BankAccountManager.AccountRef activeRef = bank.resolveSettlementAccount(player.getUUID());

        switch (action) {
            case "PLAN" -> {
                if (!canManageVillage(player,data,village) || isTerminal &&
                        !CommTerminalItem.getBoundVillageIds(terminalStack).contains(village.getVillageId())) return;
                ServerLevel target = resolveDimensionLevel(level.getServer(),village.getDimensionId(),null);
                if (target != null && SurveyDesk.action(village,player.getUUID(),JsonLite.getString(args,"request",""),
                        new LevelTerrainProbe(target,data),MneraDataLoader.workplaceCatalog(),
                        MneraNative::blockExists,target.getGameTime(),false)) data.setDirty();
            }
            case "SET_INDUSTRY" -> {
                boolean authorized = canManageVillage(player, data, village)
                        && (!isTerminal || CommTerminalItem.getBoundVillageIds(terminalStack).contains(village.getVillageId()));
                if (authorized) {
                    ServerLevel target = resolveDimensionLevel(level.getServer(), village.getDimensionId(), null);
                    BlockPos3i pos = village.getHubPos();
                    BlockPos center = new BlockPos(pos.x(), pos.y(), pos.z());
                    countWorkers(data, village, target != null && target.hasChunkAt(center)
                            ? MneraNative.findVillagersInRadius(target, center, village.effectiveVillagerScanRadius()) : List.of());
                }
                String status = VillageLabor.configure(village, authorized, JsonLite.getString(args, "request", ""),
                        bank, data.ledgerService(), overworldDayTime(level), now, MneraWorldManager::industryStackLimit,
                        player.getUUID());
                data.setDirty();
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.industry." + status));
            }
            case "SELECT_PROJECT" -> {
                boolean authorized = canManageVillage(player, data, village)
                        && (!isTerminal || CommTerminalItem.getBoundVillageIds(terminalStack).contains(village.getVillageId()));
                String status = village.projects().select(village, authorized, JsonLite.getString(args, "request", ""),
                        bank, data.economy(), MneraDataLoader.config(), now, MneraNative::findAllItemIdsForTag);
                data.setDirty();
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.projects." + status));
            }
            case "BUY_ORDER" -> {
                // Player buys from Village Sell Order -> player pays IC, goods go to Outbound 500..999
                String orderId = JsonLite.getString(args, "orderId", "");
                int qty = Math.max(1, JsonLite.getInt(args, "qty", 1));
                Optional<VillageTradeOrder> orderOpt = village.findOrder(orderId);
                if (orderOpt.isEmpty() || orderOpt.get().side() != OrderSide.VILLAGE_SELLS || orderOpt.get().isCompleted()) {
                    return;
                }
                VillageTradeOrder order = orderOpt.get();
                int actualQty = Math.min(qty, order.remainingQty());
                long totalCost = order.totalPriceFor(actualQty);
                String nbtMeta = order.enchantSpec().isBlank() ? "" : ("enchant:" + order.enchantSpec());
                int maxStack = order.enchantSpec().isBlank()
                        ? Math.max(1, MneraNative.stack(order.itemId(), 1).getMaxStackSize())
                        : 1;

                // Validate Outbound capacity & player funds BEFORE deducting Comm Terminal 200 FE
                if (!village.getStorage().canFitInOutbound(order.itemId(), actualQty, nbtMeta, maxStack)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.outbound_full").withStyle(ChatFormatting.RED));
                    return;
                }
                if (useCash && hub != null) {
                    if (!canAffordCash(player, hub, totalCost)) {
                        MneraNative.sendActionBar(player, Component.translatable("status.mnera.atm.insufficient_balance").withStyle(ChatFormatting.RED));
                        return;
                    }
                } else if (bank.getBalance(activeRef) < totalCost) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.atm.insufficient_balance").withStyle(ChatFormatting.RED));
                    return;
                }
                if (isTerminal && !CommTerminalItem.consumeActionFe(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_TRADE)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED));
                    return;
                }
                long maxBuyerBudget = (useCash && hub != null) ? totalCost : bank.getBalance(activeRef);
                VillageRecord.TradeExecutionResult res = village.executeSellOrderToOutbound(
                        orderId, actualQty, nbtMeta, maxStack, maxBuyerBudget,
                        amount -> !useCash || hub == null || consumeCashPayment(player, hub, amount)
                );
                if (!res.success()) {
                    String errKey = res.failureCode() == VillageRecord.TradeFailureCode.INSUFFICIENT_VILLAGE_FUNDS
                            ? "status.mnera.atm.insufficient_balance"
                            : "status.mnera.hub.outbound_full";
                    MneraNative.sendActionBar(player, Component.translatable(errKey).withStyle(ChatFormatting.RED));
                    return;
                }
                if (useCash && hub != null) {
                    data.economy().recordCashPaidToVillage(res.totalCurrency());
                } else {
                    bank.debitAccount(activeRef, res.totalCurrency(), BankAccountManager.TransactionType.TRADE_BUY, now, village.getVillageName(), order.itemId());
                    data.economy().recordInternalTransferRebalance(-res.totalCurrency(), res.totalCurrency());
                }
                long basePrice = MneraDataLoader.goodsCatalog()
                        .findOrderGood(order.displayHint(), order.itemId(), false)
                        .map(g -> g.basePrice())
                        .orElse(order.unitPrice());
                data.economy().recordTrade(order.itemId(), res.executedQty(), basePrice, false, res.totalCurrency());
                data.setDirty();
                CommerceProgress.purchase(player, isTerminal);
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.order_fulfilled", res.totalCurrency()).withStyle(ChatFormatting.GREEN));
            }
            case "SELL_ORDER" -> {
                // Player delivers to Village Buy Order -> consumes from Inbound 0..499 (or player inv at Hub), pays player!
                String orderId = JsonLite.getString(args, "orderId", "");
                int qty = Math.max(1, JsonLite.getInt(args, "qty", 64));
                Optional<VillageTradeOrder> orderOpt = village.findOrder(orderId);
                if (orderOpt.isEmpty() || orderOpt.get().side() != OrderSide.VILLAGE_BUYS || orderOpt.get().isCompleted()) {
                    return;
                }
                VillageTradeOrder order = orderOpt.get();

                // 1. Check village affordability FIRST before pulling player items or deducting Terminal FE
                long unitPrice = Math.max(1L, order.unitPrice());
                int affordableQty = (int) Math.min(Integer.MAX_VALUE, village.getVillageBalance() / unitPrice);
                if (affordableQty <= 0) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable(
                                    "status.mnera.hub.village_low_funds_detail",
                                    village.getVillageBalance(),
                                    order.unitPrice()
                            ).withStyle(ChatFormatting.RED)
                    );
                    return;
                }

                // 2. Cap delivery to what the village can afford & still needs, with tag-aware item matching
                int targetQty = Math.min(Math.min(qty, order.remainingQty()), affordableQty);
                Predicate<SlotStack> slotMatcher = buildOrderSlotMatcher(order, level.registryAccess());
                Predicate<String> idMatcher = buildOrderIdMatcher(order);

                if (!isTerminal) {
                    int currentIn = village.getStorage().countInInbound(slotMatcher);
                    if (currentIn < targetQty) {
                        transferMatchingFromPlayerToInbound(player, level, village, idMatcher, targetQty - currentIn,
                                MneraWorldManager::tradeConditionOk);
                    }
                }

                // 3. Verify matching Inbound stock > 0 BEFORE deducting Terminal 200 FE
                if (village.getStorage().countInInbound(slotMatcher) <= 0) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable(
                                    isTerminal ? "status.mnera.terminal.insufficient_goods" : "status.mnera.hub.insufficient_goods"
                            ).withStyle(ChatFormatting.RED)
                    );
                    return;
                }

                // A delivery can be blocked by payroll provenance even with cash and inventory available.
                if (isTerminal && !player.isCreative() && !TriModePowerMath.canAffordTerminalAction(
                        CommTerminalItem.getEnergyFe(terminalStack), TriModePowerMath.TerminalAction.REMOTE_TRADE)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED));
                    return;
                }

                List<ItemStack> payout = new ArrayList<>();
                VillageRecord.TradeExecutionResult res = village.executeBuyOrderAndRecord(
                        orderId, targetQty, slotMatcher, data.economy(), MneraDataLoader.goodsCatalog(),
                        amount -> !useCash || hub == null || payout.addAll(CASH.payout(amount)));
                if (!res.success()) {
                    if ("status.mnera.basket.payroll".equals(res.failureReason())
                            || "status.mnera.atm.invalid_amount".equals(res.failureReason())) {
                        MneraNative.sendActionBar(player, Component.translatable(res.failureReason()));
                        return;
                    }
                    if (res.failureCode() == VillageRecord.TradeFailureCode.INSUFFICIENT_INBOUND_ITEMS) {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable(
                                        isTerminal ? "status.mnera.terminal.insufficient_goods" : "status.mnera.hub.insufficient_goods"
                                ).withStyle(ChatFormatting.RED)
                        );
                    } else if (res.failureCode() == VillageRecord.TradeFailureCode.INSUFFICIENT_VILLAGE_FUNDS) {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable(
                                        "status.mnera.hub.village_low_funds_detail",
                                        village.getVillageBalance(),
                                        order.unitPrice()
                                ).withStyle(ChatFormatting.RED)
                        );
                    }
                    return;
                }
                if (isTerminal) {
                    CommTerminalItem.consumeActionFe(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_TRADE);
                }
                if (useCash && hub != null) {
                    CashTransactions.give(player, payout);
                    data.economy().recordVillagePaidCash(res.totalCurrency());
                } else {
                    bank.creditAccount(activeRef, res.totalCurrency(), BankAccountManager.TransactionType.TRADE_SELL, now, village.getVillageName(), order.itemId());
                    data.economy().recordInternalTransferRebalance(res.totalCurrency(), -res.totalCurrency());
                }
                data.setDirty();
                CommerceProgress.delivery(player, isTerminal);
                MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.order_fulfilled", res.totalCurrency()).withStyle(ChatFormatting.GREEN));
            }
            case "TOGGLE_ORDER_AUTO" -> {
                String orderId = JsonLite.getString(args, "orderId", "");
                village.findOrder(orderId).ifPresent(o -> {
                    village.updateOrder(o.withAutoFulfill(!o.autoFulfill()));
                    data.setDirty();
                });
            }
            case "DELIVER_EXPANSION" -> {
                ExpansionDesire desire = village.getActiveExpansion();
                if (desire == null || !RESOURCES.supports(village, desire)) {
                    return;
                }
                if (desire.allMaterialsDelivered() && village.getVillageBalance() < desire.constructionBudgetCost()) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable(
                                    "status.mnera.expansion.low_funds",
                                    desire.constructionBudgetCost(),
                                    village.getVillageBalance()
                            ).withStyle(ChatFormatting.RED)
                    );
                    return;
                }
                if (isTerminal && !desire.allMaterialsDelivered()) {
                    boolean anyInboundMatch = false;
                    for (Map.Entry<String, Integer> rem : desire.remainingMaterials().entrySet()) {
                        if (rem.getValue() > 0 && ExpansionDesire.countAvailableInInbound(
                                village.getStorage(), rem.getKey(), MneraNative::itemIdHasTag) > 0) {
                            anyInboundMatch = true;
                            break;
                        }
                    }
                    if (!anyInboundMatch) {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable(
                                        "status.mnera.expansion.missing_materials",
                                        buildMissingMaterialsComponent(desire)
                                ).withStyle(ChatFormatting.RED)
                        );
                        return;
                    }
                }
                if (isTerminal && !CommTerminalItem.consumeActionFe(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED));
                    return;
                }
                if (!isTerminal) {
                    for (Map.Entry<String, Integer> rem : desire.remainingMaterials().entrySet()) {
                        transferExpansionMaterialFromPlayerToInbound(player, level, village, rem.getKey(), rem.getValue());
                    }
                }
                ExpansionDesire updated = desire.pullAvailableFromInbound(village.getStorage(), MneraNative::itemIdHasTag);
                boolean deliveredAny = !updated.equals(desire);
                if (deliveredAny) {
                    village.setActiveExpansion(updated);
                    data.setDirty();
                }
                if (updated.allMaterialsDelivered()) {
                    tryLaunchExpansionFromDesire(level, data, village, now, player);
                } else {
                    MutableComponent missingComp = buildMissingMaterialsComponent(updated);
                    if (deliveredAny) {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable("status.mnera.expansion.delivered_partial", missingComp)
                                        .withStyle(ChatFormatting.YELLOW)
                        );
                    } else {
                        MneraNative.sendActionBar(
                                player,
                                Component.translatable("status.mnera.expansion.missing_materials", missingComp)
                                        .withStyle(ChatFormatting.RED)
                        );
                    }
                }
            }
            case "TOGGLE_EXPANSION_AUTO" -> {
                ExpansionDesire desire = village.getActiveExpansion();
                if (desire != null) {
                    village.setActiveExpansion(desire.withAutoFulfill(!desire.autoFulfill()));
                    data.setDirty();
                }
            }
            case "UPGRADE_VILLAGE" -> {
                if (isTerminal && !CommTerminalItem.consumeActionFe(terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED));
                    return;
                }
                long sink = village.tryUpgrade(MneraDataLoader.levelTable());
                if (sink > 0L) {
                    data.economy().recordVillageMoneySink(sink);
                    data.setDirty();
                    CommerceProgress.upgrade(player);
                    Component lvlName = Component.translatable("level.mnera." + village.getLevel());
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.upgraded", village.getVillageName(), village.getLevel(), lvlName).withStyle(ChatFormatting.GOLD));
                } else {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.upgrade_failed").withStyle(ChatFormatting.RED));
                }
            }
            case "TOGGLE_PAUSE_EXPANSION" -> {
                village.setExpansionPaused(!village.isExpansionPaused());
                data.setDirty();
            }
            case "RENAME_VILLAGE" -> {
                if (!canManageVillage(player, data, village)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED));
                    return;
                }
                String newName = JsonLite.getString(args, "name", "").trim();
                if (!newName.isBlank() && newName.length() <= 32) {
                    village.setVillageName(newName);
                    data.setDirty();
                }
            }
            case "START_AID" -> handleStartAid(
                    player, level, data, village, hub, args, useCash, isTerminal, terminalStack, now, bank, activeRef
            );
            case "CANCEL_AID" -> handleCancelAid(
                    player, data, village, args, isTerminal, now, bank, activeRef
            );
            default -> {
            }
        }
    }

    private static void handleStartAid(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord village,
            CooperationHubBlockEntity hub,
            Map<String, Object> args,
            boolean useCash,
            boolean isTerminal,
            ItemStack terminalStack,
            long now,
            BankAccountManager bank,
            BankAccountManager.AccountRef activeRef
    ) {
        if (!village.isPartnered()) {
            return;
        }
        if (village.getMayorState().isPausedDueToDepopulation()) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("gui.mnera.hub.paused_depopulated").withStyle(ChatFormatting.RED)
            );
            return;
        }
        MneraConfig cfg = MneraDataLoader.config();
        if (village.getAidProjects().size() >= cfg.maxQueuedAidProjects()) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.aid.queue_full", cfg.maxQueuedAidProjects())
                            .withStyle(ChatFormatting.RED)
            );
            return;
        }

        String professionId = JsonLite.getString(args, "professionId", "").trim();
        Optional<WorkplaceSpec> specOpt = MneraDataLoader.workplaceCatalog().getAidById(professionId);
        if (specOpt.isEmpty()
                || !specOpt.get().enabled()
                || !specOpt.get().hasArchetype() || !RESOURCES.supports(village)
                || !MneraNative.blockExists(specOpt.get().workstationBlockId())) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.aid.unknown_profession", professionId)
                            .withStyle(ChatFormatting.RED)
            );
            return;
        }
        WorkplaceSpec spec = specOpt.get();
        WorkplaceSize size = WorkplaceSize.fromNameOrDefault(
                JsonLite.getString(args, "size", "small"), WorkplaceSize.SMALL
        );
        if (!spec.isUnlockedAtLevel(village.getLevel(), size)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.aid.level_locked", spec.minVillageLevel(size))
                            .withStyle(ChatFormatting.RED)
            );
            return;
        }
        if (!village.canStartAidForProfession(spec.professionId())) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable(
                            "status.mnera.aid.profession_limit",
                            WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION
                    ).withStyle(ChatFormatting.RED)
            );
            return;
        }

        int priorBuilds = village.getTotalAidCountForProfession(spec.professionId());
        long costIc = WorkplaceCatalog.quoteCostUc(spec, size, data.economy().computeCpi(), cfg, priorBuilds);
        boolean payCash = useCash && hub != null && !isTerminal;

        // Verify funds BEFORE site preview / Terminal 400 FE deduction
        if (payCash) {
            if (!canAffordCash(player, hub, costIc)) {
                MneraNative.sendActionBar(
                        player,
                        Component.translatable("status.mnera.atm.insufficient_balance").withStyle(ChatFormatting.RED)
                );
                return;
            }
        } else if (bank.getBalance(activeRef) < costIc) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.atm.insufficient_balance").withStyle(ChatFormatting.RED)
            );
            return;
        }

        // If target village Hub chunk IS loaded, validate & pre-reserve site BEFORE charging IC or Terminal FE!
        ServerLevel targetLevel = resolveDimensionLevel(level.getServer(), village.getDimensionId(), level);
        BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
        Aabb3i reservedZone = null;
        if (targetLevel.hasChunkAt(hubPos)) {
            LevelTerrainProbe probe = new LevelTerrainProbe(targetLevel, data);
            ExpansionPlanner.PlanResult preview = CivicPlanner.planAid(
                    PLANNER, village, spec, size, probe, "aid_preview", null);
            if (!preview.success()) {
                MneraNative.sendActionBar(
                        player,
                        Component.translatable("status.mnera.aid.no_site").withStyle(ChatFormatting.RED)
                );
                return;
            }
            reservedZone = preview.reservedZone();
        }

        String projectId = "aid_" + now + "_" + (village.getAidProjects().size() + 1) + "_" + Math.abs(RNG.nextInt(10000));
        String payerCo = (!payCash && activeRef.scope() == BankAccountManager.AccountScope.COMPANY)
                ? activeRef.accountId()
                : null;
        var zone = reservedZone;
        var project = RESOURCES.prepareAid(village, () -> AidConstructionProject.create(
                projectId, spec, size, village.getBiomeStyle(), costIc, size.gatherTicks(cfg),
                zone, player.getUUID(), payerCo, payCash, village.palette())).orElse(null);
        if (project == null) {
            MneraNative.sendActionBar(player,
                    Component.translatable("status.mnera.aid.no_site").withStyle(ChatFormatting.RED));
            return;
        }

        // Deduct Terminal 400 FE only after all preconditions & loaded-site check succeeded
        if (isTerminal && !CommTerminalItem.consumeActionFe(
                terminalStack, player, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED)
            );
            return;
        }

        // Deduct UC and record matching bank (via LedgerService) vs cash deflationary money sink so M stays exact
        if (payCash) {
            if (!consumeCashPayment(player, hub, costIc)) {
                MneraNative.sendActionBar(
                        player,
                        Component.translatable("status.mnera.atm.insufficient_balance").withStyle(ChatFormatting.RED)
                );
                return;
            }
            data.economy().recordMoneySink(costIc);
        } else {
            if (activeRef.scope() == BankAccountManager.AccountScope.COMPANY) {
                Optional<BankAccountManager.CompanyAccount> coOpt = bank.getCompany(activeRef.accountId());
                if (coOpt.isEmpty()) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable("status.mnera.ledger.account_not_found").withStyle(ChatFormatting.RED)
                    );
                    return;
                }
                CompanyPermissionPolicy.PermissionDecision decision = CompanyPermissionPolicy.Holder.evaluate(
                        null, coOpt.get(), player.getUUID(), CompanyPermissionPolicy.CompanyAction.TRADE, costIc);
                if (!decision.allowed()) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable(decision.denialReasonKey()).withStyle(ChatFormatting.RED)
                    );
                    return;
                }
            }
            LedgerReceipt receipt = data.ledgerService().execute(LedgerTransaction.sink(
                    null,
                    activeRef.toAccountId(),
                    costIc,
                    TransactionKind.TRADE_BUY,
                    now,
                    "Aid " + spec.professionId() + " (" + village.getVillageName() + ")"
            ));
            if (!receipt.success()) {
                MneraNative.sendActionBar(
                        player,
                        Component.translatable(
                                receipt.errorKey() == null || receipt.errorKey().isBlank()
                                        ? "status.mnera.atm.insufficient_balance"
                                        : receipt.errorKey()
                        ).withStyle(ChatFormatting.RED)
                );
                return;
            }
        }

        if (reservedZone != null) {
            village.addOccupiedZone(reservedZone);
        }
        village.addAidProject(project);
        syncMacroAccountTotals(data);
        data.setDirty();

        MneraNative.sendActionBar(
                player,
                Component.translatable(
                        "status.mnera.aid.started",
                        village.getVillageName(),
                        workplaceDisplayComponent(spec, size),
                        costIc
                ).withStyle(ChatFormatting.GREEN)
        );
    }

    private static void handleCancelAid(
            ServerPlayer player,
            MoneteraSavedData data,
            VillageRecord village,
            Map<String, Object> args,
            boolean isTerminal,
            long now,
            BankAccountManager bank,
            BankAccountManager.AccountRef activeRef
    ) {
        String projectId = JsonLite.getString(args, "projectId", "").trim();
        Optional<AidConstructionProject> projOpt = village.findAidProject(projectId);
        if (projOpt.isEmpty()) {
            return;
        }
        AidConstructionProject proj = projOpt.get();
        boolean isPayer = player.getUUID().equals(proj.payerPlayerUuid());
        if (!isPayer && !canManageVillage(player, data, village)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.hub.not_owner").withStyle(ChatFormatting.RED)
            );
            return;
        }
        if (!village.canCancelAid(proj)) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.aid.cannot_cancel").withStyle(ChatFormatting.RED)
            );
            return;
        }

        long refundIc = proj.paidIc();
        boolean refundToCash = proj.paidWithCash() && !isTerminal && isPayer;
        var refund = refundToCash ? CASH.payout(refundIc) : List.<ItemStack>of();
        if (refundToCash && refundIc > 0 && refund.isEmpty()) {
            MneraNative.sendActionBar(player, Component.translatable("status.mnera.atm.invalid_amount"));
            return;
        }
        if (proj.reservedZone() != null) {
            village.removeOccupiedZone(proj.reservedZone());
        }
        village.discardUnstartedAidJob(proj);
        village.removeAidProject(proj.projectId());

        if (refundIc > 0L) {
            if (refundToCash) {
                CashTransactions.give(player, refund);
            } else {
                BankAccountManager.AccountRef refundRef = resolveAidRefundAccount(bank, proj, activeRef);
                bank.creditAccount(
                        refundRef,
                        refundIc,
                        BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        now,
                        village.getVillageName(),
                        "Aid Refund " + proj.professionId()
                );
            }
            data.economy().refundAid(refundIc, proj.paidWithCash(), refundToCash);
        }
        syncMacroAccountTotals(data);
        data.setDirty();

        MneraNative.sendActionBar(
                player,
                Component.translatable(
                        "status.mnera.aid.cancelled",
                        workplaceDisplayComponent(proj),
                        refundIc
                ).withStyle(ChatFormatting.YELLOW)
        );
    }

    private static BankAccountManager.AccountRef resolveAidRefundAccount(
            BankAccountManager bank,
            AidConstructionProject proj,
            BankAccountManager.AccountRef fallbackRef
    ) {
        if (proj.payerCompanyId() != null && bank.getCompany(proj.payerCompanyId()).isPresent()) {
            return BankAccountManager.AccountRef.company(proj.payerCompanyId());
        }
        if (proj.payerPlayerUuid() != null) {
            bank.getOrCreatePersonal(proj.payerPlayerUuid(), null);
            return BankAccountManager.AccountRef.personal(proj.payerPlayerUuid());
        }
        return fallbackRef;
    }

    /**
     * OP command helper ({@code /mnera aid <profession> [small|large]}) that queues an aid workplace
     * directly on {@code village} without charging player currency (money supply remains unchanged).
     *
     * @return empty on success, or localized/plain failure message
     */
    public static Optional<Component> forceStartAid(
            ServerLevel level,
            VillageRecord village,
            String professionArg,
            WorkplaceSize size,
            UUID actorUuid
    ) {
        if (!village.isPartnered()) {
            return Optional.of(Component.literal("Village " + village.getVillageName() + " is not partnered."));
        }
        MneraConfig cfg = MneraDataLoader.config();
        if (village.getAidProjects().size() >= cfg.maxQueuedAidProjects()) {
            return Optional.of(Component.translatable("status.mnera.aid.queue_full", cfg.maxQueuedAidProjects()));
        }
        WorkplaceCatalog catalog = MneraDataLoader.workplaceCatalog();
        String norm = professionArg == null ? "" : professionArg.trim().toLowerCase(Locale.ROOT);
        Optional<WorkplaceSpec> specOpt = catalog.getAidById(norm);
        if (specOpt.isEmpty() && !norm.contains(":")) {
            specOpt = catalog.getAidById("minecraft:" + norm);
        }
        if (specOpt.isEmpty()
                || !specOpt.get().enabled()
                || !specOpt.get().hasArchetype() || !RESOURCES.supports(village)
                || !MneraNative.blockExists(specOpt.get().workstationBlockId())) {
            return Optional.of(Component.translatable("status.mnera.aid.unknown_profession", professionArg));
        }
        WorkplaceSpec spec = specOpt.get();
        if (!village.canStartAidForProfession(spec.professionId())) {
            return Optional.of(Component.translatable(
                    "status.mnera.aid.profession_limit", WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION));
        }
        MoneteraSavedData data = getData(level);
        ServerLevel targetLevel = resolveDimensionLevel(level.getServer(), village.getDimensionId(), level);
        BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
        Aabb3i reservedZone = null;
        if (targetLevel.hasChunkAt(hubPos)) {
            LevelTerrainProbe probe = new LevelTerrainProbe(targetLevel, data);
            ExpansionPlanner.PlanResult preview = CivicPlanner.planAid(
                    PLANNER, village, spec, size, probe, "aid_cmd_preview", null);
            if (!preview.success()) {
                return Optional.of(Component.translatable("status.mnera.aid.no_site"));
            }
            reservedZone = preview.reservedZone();
        }
        if (reservedZone != null) {
            village.addOccupiedZone(reservedZone);
        }
        long now = level.getGameTime();
        String projectId = "aid_cmd_" + now + "_" + (village.getAidProjects().size() + 1) + "_" + Math.abs(RNG.nextInt(10000));
        AidConstructionProject project = AidConstructionProject.create(
                projectId,
                spec,
                size,
                village.getBiomeStyle(),
                0L,
                size.gatherTicks(cfg),
                reservedZone,
                actorUuid,
                null,
                false,
                village.palette()
        );
        village.addAidProject(project);
        syncMacroAccountTotals(data);
        data.setDirty();
        return Optional.empty();
    }

    /** Returns a localized display Component for a workplace spec and size. */
    public static Component workplaceDisplayComponent(WorkplaceSpec spec, WorkplaceSize size) {
        return workplaceDisplayComponent(spec.professionId(), spec.archetype(), spec.displayNameFallback(), size);
    }

    /** Returns a localized display Component for an active aid construction project. */
    public static Component workplaceDisplayComponent(AidConstructionProject proj) {
        return workplaceDisplayComponent(proj.professionId(), proj.archetype(), proj.displayNameFallback(), proj.size());
    }

    private static Component workplaceDisplayComponent(
            String professionId,
            WorkplaceArchetype archetype,
            String displayNameFallback,
            WorkplaceSize size
    ) {
        String civic = CivicProject.langKey(professionId);
        MutableComponent profComp;
        if (!civic.isEmpty()) {
            return Component.translatable(civic).append(size == WorkplaceSize.LARGE ? " [L]" : " [S]");
        } else if (archetype != null && archetype != WorkplaceArchetype.GENERIC) {
            profComp = Component.translatable(archetype.langKey());
        } else if (displayNameFallback != null && !displayNameFallback.isBlank()) {
            profComp = Component.literal(displayNameFallback);
        } else {
            profComp = Component.translatable(WorkplaceArchetype.GENERIC.langKey());
        }
        Component sizeComp = Component.translatable(
                size == WorkplaceSize.LARGE ? "gui.mnera.aid.size.large" : "gui.mnera.aid.size.small"
        );
        return profComp.append(" ").append(sizeComp);
    }

    /** Returns a localized status Component for {@code proj} (shared by HUD bridges & commands). */
    public static Component aidStatusComponent(VillageRecord v, AidConstructionProject proj) {
        if ("BLOCKED".equals(v.aidState(proj))) return Component.translatable("gui.mnera.aid.status.blocked");
        return switch (proj.status()) {
            case COLLECTING -> Component.translatable(
                    "gui.mnera.aid.status.collecting",
                    (int) Math.round(proj.completionRatio() * 100.0)
            );
            case WAITING_SITE -> Component.translatable("gui.mnera.aid.status.waiting_site");
            case NO_SITE -> Component.translatable("gui.mnera.aid.status.no_site");
            case BUILDING -> {
                int pct = v.getConstructionQueue().stream()
                        .filter(j -> proj.plannedJobId().equals(j.getJobId()))
                        .findFirst()
                        .map(j -> (int) Math.round(j.getProgressRatio() * 100.0))
                        .orElse(0);
                yield Component.translatable("gui.mnera.aid.status.building", pct);
            }
        };
    }

    private static void handleMayorAction(
            ServerPlayer player,
            ServerLevel level,
            String action,
            Map<String, Object> args
    ) {
        String vidStr = JsonLite.getString(args, "villageId", "");
        if (vidStr.isBlank()) {
            return;
        }
        UUID villageId;
        try {
            villageId = UUID.fromString(vidStr);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        if (!(player.containerMenu instanceof MayorNegotiationMenu negMenu)
                || !villageId.equals(negMenu.villageId())) {
            return;
        }
        MoneteraSavedData data = getData(level);
        Optional<VillageRecord> villageOpt = data.getVillage(villageId);
        if (villageOpt.isEmpty()) {
            return;
        }
        VillageRecord village = villageOpt.get();
        if ("REQUEST_SYNC".equals(action)) {
            sendMayorSync(player, level, village);
            return;
        }
        if (!"SIGN_PARTNERSHIP".equals(action) || village.isPartnered()) {
            return;
        }
        if (!MneraNative.dimensionId(level).equals(village.getDimensionId())) {
            return;
        }
        UUID mayorUuid = negMenu.mayorEntityUuid() != null
                ? negMenu.mayorEntityUuid()
                : village.getMayorState().getMayorEntityUuid();
        Entity mayorEntity = mayorUuid != null ? level.getEntity(mayorUuid) : null;
        if (mayorEntity == null || !mayorEntity.isAlive() || mayorEntity.distanceToSqr(player) > 100.0) {
            return;
        }

        MneraConfig cfg = MneraDataLoader.config();
        long dayTime = overworldDayTime(level);
        if (village.normalizeDemandRefreshAnchor(dayTime)) {
            data.setDirty();
        }
        int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
        long overworldGameTime = level.getServer().overworld().getGameTime();
        long resignCooldown = village.remainingResignCooldownTicks(overworldGameTime, refreshTicks);
        if (resignCooldown > 0L) {
            Component cooldownMsg = Component.translatable(
                    "status.mnera.negotiation.resign_cooldown",
                    formatRemainingMcTime(resignCooldown)
            ).withStyle(ChatFormatting.RED);
            MneraNative.sendActionBar(player, cooldownMsg);
            player.sendSystemMessage(cooldownMsg);
            sendMayorSync(player, level, village);
            return;
        }

        NegotiationCheck check = evaluateNegotiation(player, data, cfg, village);
        if (!check.allMet()) {
            MneraNative.sendActionBar(
                    player,
                    Component.translatable("status.mnera.negotiation.missing_requirements").withStyle(ChatFormatting.RED)
            );
            sendMayorSync(player, level, village);
            return;
        }

        // 1. Deduct startup currency (prefer bank account, else physical cash in inventory with exact change)
        long costIc = MintOrders.cost(data.bank(), player.getUUID(), cfg.negotiationCostUc());
        boolean paidByBank = false;
        var ref = data.bank().resolveSettlementAccount(player.getUUID());
        List<ItemStack> refund = List.of();
        if (costIc > 0L) {
            if (data.bank().getBalance(ref) >= costIc) {
                BankAccountManager.BankResult deb = data.bank().debitAccount(
                        ref, costIc, BankAccountManager.TransactionType.NEGOTIATION,
                        level.getGameTime(), village.getVillageName(), "Village Partnership"
                );
                if (!deb.success()) {
                    MneraNative.sendActionBar(
                            player,
                            Component.translatable(deb.errorKey() != null ? deb.errorKey() : "status.mnera.atm.insufficient_balance")
                                    .withStyle(ChatFormatting.RED)
                    );
                    sendMayorSync(player, level, village);
                    return;
                }
                paidByBank = true;
            } else {
                refund = CASH.payout(costIc);
                if (refund.isEmpty() || !CASH.collect(player, null, 0, costIc)) {
                    MneraNative.sendActionBar(player, Component.translatable("status.mnera.atm.invalid_amount"));
                    return;
                }
            }
        }

        // A cancelled partnership must leave the supplies and the payment intact.
        String activeCo = data.bank().getPersonal(player.getUUID())
                .map(BankAccountManager.PersonalAccount::activeCompanyId)
                .orElse(null);
        long extraWc = village.establishPartnershipWithWorkingCapital(
                player.getUUID(),
                activeCo,
                costIc,
                cfg.initialVillageWorkingCapital()
        );
        if (!village.isPartnered()) {
            if (paidByBank) {
                data.bank().creditAccount(ref, costIc, BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        level.getGameTime(), village.getVillageName(), "Partnership Cancelled Refund");
            } else {
                CashTransactions.give(player, refund);
            }
            sendMayorSync(player, level, village);
            return;
        }
        MintOrders.signed(data.bank(), player.getUUID());
        if (costIc > 0L && !paidByBank) data.economy().recordCashPaidToVillage(costIc);
        // 2. Consume all active startup supplies from NegotiationRequirementRegistry
        for (NegotiationRequirementStatus reqStatus : check.items()) {
            consumeTagOrPredicateFromPlayer(player, reqStatus.requirement().count(), reqStatus.matcher());
        }

        if (paidByBank && costIc > 0L) {
            data.economy().recordInternalTransferRebalance(-costIc, costIc);
        }
        if (extraWc > 0L) {
            data.economy().recordExternalIssuance(extraWc, 0L, extraWc, "Village Working Capital");
        }
        village.setHubDeployed(true);
        village.anchorStipendIfUnset(dayTime);

        ServerLevel targetLevel = resolveDimensionLevel(level.getServer(), village.getDimensionId(), level);
        BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
        targetLevel.setBlock(hubPos, MneraRegistries.COOPERATION_HUB_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
        if (targetLevel.getBlockEntity(hubPos) instanceof CooperationHubBlockEntity be) {
            be.setVillageId(village.getVillageId());
        }

        // Register initial Hub core zone & existing village houses so expansion stays cleanly outside
        village.addOccupiedZone(Aabb3i.singleBlock(village.getHubPos()).padHorizontal(4));
        registerExistingVillageZones(targetLevel, village, hubPos);
        if (SupplyCycleClock.isRefreshDue(
                dayTime, village.getLastDemandRefreshTick(), refreshTicks, !village.hasInitialOrdersGenerated())) {
            refreshVillageOrders(targetLevel, data, village, dayTime);
        }
        syncMacroAccountTotals(data);
        data.setDirty();

        endAllNegotiationsForPlayer(player);
        player.closeContainer();
        CommerceProgress.partnership(player);
        player.sendSystemMessage(
                Component.translatable("status.mnera.hub.partnership_signed", village.getVillageName())
                        .withStyle(ChatFormatting.GREEN)
        );
    }

    // =========================================================================
    // Warehouse Direct Slot Click & Helpers
    // =========================================================================

    private static void handleWarehouseSlotClick(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord village,
            int slot,
            boolean shift
    ) {
        CooperationHubStorage storage = village.getStorage();
        ItemStack carried = player.containerMenu.getCarried();
        var registries = level.registryAccess();

        if (!carried.isEmpty() && CooperationHubStorage.Zone.INBOUND.containsSlot(slot)) {
            SlotStack ss = MneraNative.toSlotStack(carried, registries);
            if (ss != null) {
                int remainder = storage.playerInsertIntoInbound(
                        slot, ss.itemId(), ss.count(), ss.nbtJson(), carried.getMaxStackSize()
                );
                if (remainder <= 0) {
                    player.containerMenu.setCarried(ItemStack.EMPTY);
                } else {
                    carried.setCount(remainder);
                }
                data.setDirty();
            }
            return;
        }

        Optional<SlotStack> existing = storage.getSlot(slot);
        if (existing.isEmpty()) {
            return;
        }
        int takeCount = shift ? existing.get().count() : Math.min(existing.get().count(), 64);
        Optional<SlotStack> taken = storage.playerExtract(slot, takeCount);
        if (taken.isPresent()) {
            ItemStack out = MneraNative.fromSlotStack(taken.get(), registries);
            if (shift || !carried.isEmpty()) {
                if (!player.getInventory().add(out)) {
                    // Inventory.add mutates 'out' in-place on partial insertion; return ONLY leftovers!
                    if (!out.isEmpty()) {
                        SlotStack remaining = MneraNative.toSlotStack(out, registries);
                        if (remaining != null) {
                            storage.setSlotRaw(slot, remaining);
                        }
                    }
                    data.setDirty();
                    return;
                }
            } else {
                player.containerMenu.setCarried(out);
            }
            data.setDirty();
        }
    }

    private static void depositPlayerMatchingToInbound(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord village
    ) {
        var registries = level.registryAccess();
        CooperationHubStorage storage = village.getStorage();
        boolean movedAny = false;
        // Deposit items that match active buy orders or active expansion materials
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty()) {
                continue;
            }
            String id = MneraNative.itemId(s);
            if (!tradeConditionOk(s)) continue;
            boolean needed = village.getActiveOrders().stream()
                    .anyMatch(o -> o.side() == OrderSide.VILLAGE_BUYS && !o.isCompleted() && buildOrderIdMatcher(o).test(id));
            if (!needed && village.getActiveExpansion() != null) {
                needed = village.getActiveExpansion().remainingMaterials().keySet().stream()
                        .anyMatch(reqId -> ExpansionDesire.matchesMaterial(id, reqId, MneraNative::itemIdHasTag));
            }
            if (!needed) {
                continue;
            }
            SlotStack ss = MneraNative.toSlotStack(s, registries);
            if (ss != null && ItemStack.isSameItemSameComponents(s, MneraNative.deliveryStack(ss, registries))) {
                int rem = storage.insertExternal(ss.itemId(), ss.count(), ss.nbtJson(), s.getMaxStackSize(), false);
                if (rem < s.getCount()) {
                    if (rem <= 0) {
                        player.getInventory().setItem(i, ItemStack.EMPTY);
                    } else {
                        s.setCount(rem);
                    }
                    movedAny = true;
                }
            }
        }
        if (movedAny) {
            data.setDirty();
        }
    }

    private static void transferExpansionMaterialFromPlayerToInbound(
            ServerPlayer player,
            ServerLevel level,
            VillageRecord village,
            String requiredItemId,
            int maxCount
    ) {
        // Exact item ID first, then controlled common-tag substitutes for any remaining shortfall
        int movedExact = transferMatchingFromPlayerToInbound(
                player, level, village, id -> requiredItemId.equals(id), maxCount
        );
        int remaining = maxCount - movedExact;
        if (remaining > 0 && ExpansionDesire.optionalTagForMaterial(requiredItemId) != null) {
            transferMatchingFromPlayerToInbound(
                    player,
                    level,
                    village,
                    id -> !requiredItemId.equals(id)
                            && ExpansionDesire.matchesMaterial(id, requiredItemId, MneraNative::itemIdHasTag),
                    remaining
            );
        }
    }

    private static int transferMatchingFromPlayerToInbound(
            ServerPlayer player,
            ServerLevel level,
            VillageRecord village,
            Predicate<String> itemIdMatcher,
            int maxCount
    ) {
        return transferMatchingFromPlayerToInbound(player, level, village, itemIdMatcher, maxCount, stack -> true);
    }

    private static int transferMatchingFromPlayerToInbound(
            ServerPlayer player, ServerLevel level, VillageRecord village, Predicate<String> itemIdMatcher,
            int maxCount, Predicate<ItemStack> condition
    ) {
        int remaining = maxCount;
        var registries = level.registryAccess();
        for (int i = 0; i < player.getInventory().getContainerSize() && remaining > 0; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty() || !itemIdMatcher.test(MneraNative.itemId(s)) || !condition.test(s)) {
                continue;
            }
            int take = Math.min(remaining, s.getCount());
            SlotStack ss = MneraNative.toSlotStack(s.copyWithCount(take), registries);
            // Never strip unencodable components or payroll provenance while moving a live stack.
            if (ss != null && ItemStack.isSameItemSameComponents(s, MneraNative.deliveryStack(ss, registries))) {
                int notInserted = village.getStorage().insertExternal(
                        ss.itemId(), ss.count(), ss.nbtJson(), s.getMaxStackSize(), false
                );
                int moved = take - notInserted;
                if (moved > 0) {
                    s.shrink(moved);
                    if (s.isEmpty()) {
                        player.getInventory().setItem(i, ItemStack.EMPTY);
                    }
                    remaining -= moved;
                }
            }
        }
        return maxCount - remaining;
    }

    private static Predicate<String> buildOrderIdMatcher(VillageTradeOrder order) {
        var goods = MneraDataLoader.goodsCatalog();
        return candidate -> goods.matchesDelivery(order.displayHint(), order.itemId(), order.optionalTag(),
                candidate, MneraNative::itemIdHasTag);
    }

    private static boolean tradeConditionOk(ItemStack stack) {
        return MheraSoftBridge.tradeConditionOk(stack) && !MneraNative.hasTradeCargo(stack);
    }

    static Predicate<SlotStack> buildOrderSlotMatcher(
            VillageTradeOrder order, net.minecraft.core.HolderLookup.Provider registries) {
        Predicate<String> idMatcher = buildOrderIdMatcher(order);
        return ss -> ss != null && ss.count() > 0 && idMatcher.test(ss.itemId())
                && tradeConditionOk(MneraNative.deliveryStack(ss, registries));
    }

    private static Container resolveHubCashBox(ServerPlayer player, CooperationHubBlockEntity hub) {
        if (player != null && player.containerMenu instanceof CooperationHubMenu hubMenu) {
            return hubMenu.cashContainer();
        }
        return hub.localContainer();
    }

    private static int resolveHubCashSlotIndex(ServerPlayer player) {
        return (player != null && player.containerMenu instanceof CooperationHubMenu)
                ? 0
                : CooperationHubBlockEntity.LOCAL_SLOT_CASH;
    }

    private static boolean canAffordCash(ServerPlayer player, CooperationHubBlockEntity hub, long requiredIc) {
        return CASH.availableCash(player, resolveHubCashBox(player, hub), resolveHubCashSlotIndex(player)) >= requiredIc;
    }

    // =========================================================================
    // S2C Sync Payload Builders
    // =========================================================================

    public static void sendAtmSync(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            AtmMachineBlockEntity atm
    ) {
        MoneteraSavedData data = getData(level);
        BankAccountManager bank = data.bank();
        BankAccountManager.PersonalAccount personal = bank.getOrCreatePersonal(
                player.getUUID(), player.getName().getString()
        );
        BankAccountManager.AccountRef activeRef = bank.resolveSettlementAccount(player.getUUID());

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("personalBalance", personal.balance());
        root.put("activeScope", activeRef.scope().name());
        root.put("activeBalance", bank.getBalance(activeRef));
        root.put("activeLabel", activeAccountLabel(bank, player.getUUID()));
        root.put("activeCompanyId", personal.activeCompanyId() == null ? "" : personal.activeCompanyId());
        root.put("storedFe", (int) Math.floor(atm.storedFe()));
        root.put("maxFe", (int) atm.maxCapacityFe());

        List<Map<String, Object>> companies = new ArrayList<>();
        for (BankAccountManager.CompanyAccount co : bank.getCompaniesForPlayer(player.getUUID())) {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("id", co.companyId());
            cm.put("name", co.name());
            cm.put("inviteCode", co.inviteCode());
            cm.put("balance", co.balance());
            cm.put("members", co.memberUuids().size());
            companies.add(cm);
        }
        root.put("companies", companies);

        List<Map<String, Object>> logs = new ArrayList<>();
        List<BankAccountManager.BankTransactionLog> rawLogs = bank.getTransactionLogs(activeRef);
        for (int i = rawLogs.size() - 1; i >= 0; i--) {
            logs.add(rawLogs.get(i).toDataMap());
        }
        root.put("logs", logs);

        attachServicesSnapshot(root, ServiceTarget.ATM, player, data, null, level.getGameTime());

        MneraNative.sendToPlayer(player, new MneraSyncPayload("ATM", pos, JsonLite.toJson(root)));
    }

    public static void sendHubSync(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            CooperationHubBlockEntity hub
    ) {
        sendHubSync(player, level, pos, hub, Map.of());
    }

    public static void sendHubSync(
            ServerPlayer player,
            ServerLevel level,
            BlockPos pos,
            CooperationHubBlockEntity hub,
            Map<String, Object> clientViewArgs
    ) {
        sendHubSync(player, level, pos, hub, clientViewArgs, "");
    }

    private static void sendHubSync(ServerPlayer player, ServerLevel level, BlockPos pos,
            CooperationHubBlockEntity hub, Map<String, Object> clientViewArgs, String cartResult) {
        VillageRecord village = hub.resolveVillage(level);
        if (village == null) {
            return;
        }
        MoneteraSavedData data = getData(level);
        String zoneStr = JsonLite.getString(clientViewArgs, "zone", "INBOUND");
        CooperationHubStorage.Zone zone = "OUTBOUND".equalsIgnoreCase(zoneStr)
                ? CooperationHubStorage.Zone.OUTBOUND : CooperationHubStorage.Zone.INBOUND;
        int page = Math.max(0, JsonLite.getInt(clientViewArgs, "page", 0));
        String search = JsonLite.getString(clientViewArgs, "search", "");

        Map<String, Object> root = buildVillageSnapshotMap(player, level, data, village, zone, page, search);
        if (!cartResult.isEmpty()) root.put("cartResult", cartResult);
        root.put("chunkLoaderActive", hub.isChunkLoaderActive());
        root.put("canManage", canManageVillage(player, data, village));
        root.put("treraStations", TreraSoftBridge.findNearbyLogisticsStations(level, pos, 64));
        attachServicesSnapshot(root, ServiceTarget.COOPERATION_HUB, player, data, village.getVillageId(), level.getGameTime());

        MneraNative.sendToPlayer(player, new MneraSyncPayload("HUB", pos, JsonLite.toJson(root)));
    }

    public static void sendTerminalSync(ServerPlayer player, ServerLevel level, ItemStack terminalStack) {
        sendTerminalSync(player, level, terminalStack, "");
    }

    private static void sendTerminalSync(ServerPlayer player, ServerLevel level, ItemStack terminalStack, String cartResult) {
        MoneteraSavedData data = getData(level);
        Map<UUID, String> bound = CommTerminalItem.getBoundVillages(terminalStack);
        UUID selected = CommTerminalItem.getSelectedVillage(terminalStack);

        Map<String, Object> root = new LinkedHashMap<>();
        if (!cartResult.isEmpty()) root.put("cartResult", cartResult);
        root.put("energyFe", CommTerminalItem.getEnergyFe(terminalStack));
        root.put("maxFe", TriModePowerMath.TERMINAL_MAX_CAPACITY_FE);
        root.put("selectedId", selected == null ? "" : selected.toString());
        root.put("activeBalance", data.bank().getActiveBalance(player.getUUID()));
        root.put("activeAccount", activeAccountLabel(data.bank(), player.getUUID()));

        List<Map<String, Object>> villageSummaries = new ArrayList<>();
        for (Map.Entry<UUID, String> e : bound.entrySet()) {
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("id", e.getKey().toString());
            Optional<VillageRecord> recOpt = data.getVillage(e.getKey());
            if (recOpt.isPresent()) {
                VillageRecord rec = recOpt.get();
                vm.put("name", rec.getVillageName());
                vm.put("level", rec.getLevel());
                vm.put("biome", rec.getBiomeStyle().id());
                vm.put("partnered", rec.isPartnered());
                ServerLevel vLvl = resolveDimensionLevel(level.getServer(), rec.getDimensionId(), level);
                BlockPos hp = new BlockPos(rec.getHubPos().x(), rec.getHubPos().y(), rec.getHubPos().z());
                vm.put("loaded", vLvl.hasChunkAt(hp));
                if (!rec.getVillageName().equals(e.getValue())) {
                    CommTerminalItem.refreshBoundVillageName(terminalStack, e.getKey(), rec.getVillageName());
                }
            } else {
                vm.put("name", e.getValue().isBlank() ? e.getKey().toString().substring(0, 8) : e.getValue());
                vm.put("level", 1);
                vm.put("biome", "plains");
                vm.put("partnered", false);
                vm.put("loaded", false);
            }
            villageSummaries.add(vm);
        }
        root.put("boundVillages", villageSummaries);

        if (selected != null) {
            data.getVillage(selected).ifPresent(v -> {
                Map<String, Object> detail = buildVillageSnapshotMap(
                        player, level, data, v, CooperationHubStorage.Zone.INBOUND, 0, ""
                );
                ServerLevel vLvl = resolveDimensionLevel(level.getServer(), v.getDimensionId(), level);
                BlockPos hp = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
                detail.put("treraStations", vLvl.hasChunkAt(hp)
                        ? TreraSoftBridge.findNearbyLogisticsStations(vLvl, hp, 64)
                        : List.of());
                detail.put("inboundSummary", new LinkedHashMap<>(v.getStorage().getItemSummary(CooperationHubStorage.Zone.INBOUND)));
                detail.put("outboundSummary", new LinkedHashMap<>(v.getStorage().getItemSummary(CooperationHubStorage.Zone.OUTBOUND)));
                root.put("selectedVillage", detail);
            });
        }
        attachActiveMarketEvents(root, level.getGameTime(), data.economy().macroEventRegistry());
        attachServicesSnapshot(root, ServiceTarget.COMM_TERMINAL, player, data, selected, level.getGameTime());

        MneraNative.sendToPlayer(player, new MneraSyncPayload("TERMINAL", BlockPos.ZERO, JsonLite.toJson(root)));
    }

    public static void sendMayorSync(ServerPlayer player, ServerLevel level, VillageRecord village) {
        MoneteraSavedData data = getData(level);
        MneraConfig cfg = MneraDataLoader.config();
        NegotiationCheck check = evaluateNegotiation(player, data, cfg, village);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("villageId", village.getVillageId().toString());
        root.put("villageName", village.getVillageName());
        root.put("biome", village.getBiomeStyle().id());
        root.put("originalTrait", village.industry().originalTrait());
        root.put("population", village.getPopulation());
        root.put("reqIc", MintOrders.cost(data.bank(), player.getUUID(), cfg.negotiationCostUc()));
        root.put("haveIc", check.availableIc());
        root.put("icOk", check.icOk());
        root.put("reqLogs", check.reqLogs());
        root.put("haveLogs", check.logsCount());
        root.put("logsOk", check.logsOk());
        root.put("reqIron", check.reqIron());
        root.put("haveIron", check.ironCount());
        root.put("ironOk", check.ironOk());
        root.put("reqFood", check.reqFood());
        root.put("haveFood", check.foodCount());
        root.put("foodOk", check.foodOk());

        List<Map<String, Object>> reqList = new ArrayList<>(check.items().size());
        for (NegotiationRequirementStatus st : check.items()) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("id", st.requirement().id());
            rm.put("spec", st.requirement().spec());
            rm.put("isTag", st.requirement().isTag());
            rm.put("required", st.requirement().count());
            rm.put("have", st.haveCount());
            rm.put("met", st.met());
            reqList.add(rm);
        }
        root.put("requirements", reqList);
        root.put("canSign", check.allMet());

        BlockPos hubPos = new BlockPos(village.getHubPos().x(), village.getHubPos().y(), village.getHubPos().z());
        MneraNative.sendToPlayer(player, new MneraSyncPayload("MAYOR", hubPos, JsonLite.toJson(root)));
    }

    private static Map<String, Object> buildVillageSnapshotMap(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            VillageRecord v,
            CooperationHubStorage.Zone zone,
            int page,
            String search
    ) {
        Map<String, Object> root = new LinkedHashMap<>();
        MacroEconomyEngine econ = data.economy();
        VillageLevelTable levels = MneraDataLoader.levelTable();
        VillageLevelTable.UpgradeStatus upStatus = v.evaluateUpgrade(levels);
        Season season = SeasonSoftBridge.currentSeason(level);
        IndustrialTier tier = resolveVillageIndustrialTier(data, v);

        root.put("villageId", v.getVillageId().toString());
        root.put("villageName", v.getVillageName());
        root.put("biome", v.getBiomeStyle().id());
        root.put("level", v.getLevel());
        root.put("population", v.getPopulation());
        root.put("tradeVolume", v.getCumulativeTradeVolume());
        root.put("villageBalance", v.getVillageBalance());
        root.put("partnered", v.isPartnered());
        root.put("depopPaused", v.getMayorState().isPausedDueToDepopulation());
        root.put("expansionPaused", v.isExpansionPaused());
        root.put("minRadius", v.getMinExpansionRadius());
        root.put("maxRadius", v.getMaxExpansionRadius());
        root.put("playerBankBalance", data.bank().getActiveBalance(player.getUUID()));
        root.put("playerAccountLabel", activeAccountLabel(data.bank(), player.getUUID()));

        // Macro Economy & 48-point CPI history
        root.put("cpi", econ.computeCpi());
        root.put("inflationState", econ.getInflationState().name());
        root.put("moneySupply", econ.totalMoneySupply());
        root.put("goodsCirculation", Math.round(econ.rollingGoodsCirculation()));
        root.put("season", season.name());
        root.put("industrialTier", tier.level());
        root.put("villageLiquidity", econ.computeVillageLiquidityFactor(v.getLevel(), v.getVillageBalance(), false));

        List<Double> cpiHistory = new ArrayList<>();
        for (MacroEconomyEngine.PriceSnapshot snap : econ.history()) {
            cpiHistory.add(snap.cpiIndex());
        }
        root.put("cpiHistory", cpiHistory);
        attachActiveMarketEvents(root, level.getGameTime(), data.economy().macroEventRegistry());

        // Upgrade requirements
        root.put("canUpgrade", upStatus.eligible());
        if (upStatus.targetSpec() != null) {
            root.put("nextMinPop", upStatus.targetSpec().minPopulation());
            root.put("nextMinVol", upStatus.targetSpec().minTradeVolume());
            root.put("nextMinBal", upStatus.targetSpec().minVillageBalance());
            root.put("nextUpgradeCost", upStatus.targetSpec().upgradeCostSink());
        }

        VillageEmploymentStats es = v.getEmploymentStats();
        MneraConfig cfg = MneraDataLoader.config();
        int refreshTicks = Math.max(200, cfg.demandRefreshTicks());
        long refreshRemainingTicks = SupplyCycleClock.remainingRefreshTicks(
                overworldDayTime(level), v.getLastDemandRefreshTick(), refreshTicks
        );
        root.put("refreshRemainingTicks", refreshRemainingTicks);
        root.put("refreshTotalTicks", refreshTicks);
        root.put("marketBoard", com.monetera.mnera.village.MarketBoard.snapshot(
                econ, v, cfg, season.key(), tier.level(), level.getGameTime()));

        if (!v.projects().initialized() && MneraDataLoader.demandGenerator().initializeProjects(
                v, econ, MneraNative::itemExists, MneraNative::isModLoaded, MneraNative::findFirstItemIdForTag,
                MneraNative::findAllItemIdsForTag, season, level.getGameTime(), RNG)) {
            data.setDirty();
        }
        var projects = VillageLabor.snapshot(v, canManageVillage(player, data, v), cfg,
                MneraNative::findAllItemIdsForTag, overworldDayTime(level), data.bank(), data.allVillages(), player.getUUID());
        for (Object entry : JsonLite.asArray(projects.get("rows"))) {
            var row = JsonLite.asObject(entry);
            if (OrderSide.VILLAGE_BUYS.name().equals(row.get("side"))) {
                row.put("optionalTag", MneraDataLoader.goodsCatalog().deliveryTagLabel(JsonLite.getString(row, "id", ""),
                        JsonLite.getString(row, "itemId", ""), JsonLite.getString(row, "optionalTag", ""), false));
            }
        }
        root.put("projects", projects);

        // Active Orders
        List<Map<String, Object>> orders = new ArrayList<>();
        for (VillageTradeOrder o : v.getActiveOrders()) {
            Map<String, Object> om = new LinkedHashMap<>();
            om.put("id", o.orderId());
            om.put("side", o.side().name());
            om.put("itemId", o.itemId());
            om.put("enchantSpec", o.enchantSpec());
            om.put("totalQty", o.totalQty());
            om.put("fulfilledQty", o.fulfilledQty());
            om.put("unitPrice", o.unitPrice());
            om.put("autoFulfill", o.autoFulfill());
            om.put("seasonalBonus", o.seasonalBonus());
            om.put("biomeSpecialty", o.biomeSpecialty());
            om.put("optionalTag", o.side() == OrderSide.VILLAGE_BUYS
                    ? MneraDataLoader.goodsCatalog().deliveryTagLabel(o.displayHint(), o.itemId(), o.optionalTag(), false)
                    : "");
            orders.add(om);
        }
        root.put("orders", orders);

        // Warehouse pagination
        CooperationHubStorage storage = v.getStorage();
        root.put("inboundUsed", storage.getUsedSlotCount(CooperationHubStorage.Zone.INBOUND));
        root.put("outboundUsed", storage.getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND));
        CooperationHubStorage.PageResult pageRes = storage.getPage(zone, page, 64, search);
        root.put("whZone", zone.name());
        root.put("whPage", pageRes.pageIndex());
        root.put("whTotalPages", pageRes.totalPages());
        List<Map<String, Object>> whSlots = new ArrayList<>();
        for (int absSlot : pageRes.slotIndices()) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("slot", absSlot);
            Optional<SlotStack> st = storage.getSlot(absSlot);
            if (st.isPresent()) {
                sm.put("itemId", st.get().itemId());
                sm.put("count", st.get().count());
                String nbt = st.get().nbtJson();
                if (nbt != null && !nbt.isBlank()) {
                    String hint = nbt.startsWith("enchant:") ? nbt.substring("enchant:".length()) : "NBT";
                    if (hint.length() > 48) {
                        hint = hint.substring(0, 48);
                    }
                    sm.put("metaHint", hint);
                }
            } else {
                sm.put("itemId", "");
                sm.put("count", 0);
            }
            whSlots.add(sm);
        }
        root.put("whSlots", whSlots);

        // Expansion Desire & Active Construction
        if (v.getActiveExpansion() != null) {
            ExpansionDesire ed = v.getActiveExpansion();
            Map<String, Object> edm = new LinkedHashMap<>();
            edm.put("projectType", VillageIds.displayKey(ed.projectTypeId()));
            edm.put("budget", ed.constructionBudgetCost());
            edm.put("autoFulfill", ed.autoFulfill());
            edm.put("required", new LinkedHashMap<>(ed.requiredMaterials()));
            edm.put("delivered", new LinkedHashMap<>(ed.deliveredMaterials()));
            root.put("expansionDesire", edm);
        }
        v.getActiveConstructionJob().ifPresent(job -> {
            Map<String, Object> jm = new LinkedHashMap<>();
            jm.put("projectType", v.buildKey(job));
            jm.put("progressPct", (int) Math.round(job.getProgressRatio() * 100.0));
            root.put("activeBuild", jm);
        });

        // Employment stats & low-unemployment bonus (order quantity boost only; weekly refresh interval stays fixed)
        int unempPct = (int) Math.round(es.unemploymentRate() * 100.0);
        boolean bonusActive = es.isLowUnemploymentBonusActive(cfg);
        int restockBonusPct = 0;
        int qtyBonusPct = bonusActive
                ? (int) Math.round((es.tradeQuantityMultiplier(cfg) - 1.0) * 100.0)
                : 0;
        root.put("workforceCount", es.workforceCount());
        root.put("employedCount", es.employedCount());
        root.put("unemployedCount", es.unemployedCount());
        root.put("unemploymentPct", unempPct);
        root.put("bonusActive", bonusActive);
        root.put("restockBonusPct", restockBonusPct);
        root.put("qtyBonusPct", qtyBonusPct);
        root.put("gatherSpeedMult", es.gatherSpeedMultiplier(cfg));
        root.put("lowUnempThresholdPct", (int) Math.round(cfg.lowUnemploymentThreshold() * 100.0));
        root.put("maxAidQueue", cfg.maxQueuedAidProjects());

        // Available workplaces (with live CPI pricing, repeat surcharge, and profession build cap)
        double cpi = econ.computeCpi();
        List<Map<String, Object>> workplaces = new ArrayList<>();
        for (WorkplaceSpec spec : MneraDataLoader.workplaceCatalog().getAvailableAidProjects(MneraNative::blockExists)) {
            int priorBuilds = v.getTotalAidCountForProfession(spec.professionId());
            boolean limitReached = !v.canStartAidForProfession(spec.professionId());
            Map<String, Object> wm = new LinkedHashMap<>();
            wm.put("professionId", spec.professionId());
            wm.put("workstationBlockId", spec.workstationBlockId());
            wm.put("archetype", spec.archetype().name());
            wm.put("displayNameFallback", spec.displayNameFallback());
            wm.put("costSmallUc", WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.SMALL, cpi, cfg, priorBuilds));
            wm.put("costLargeUc", WorkplaceCatalog.quoteCostUc(spec, WorkplaceSize.LARGE, cpi, cfg, priorBuilds));
            wm.put("smallUnlocked", spec.isUnlockedAtLevel(v.getLevel(), WorkplaceSize.SMALL));
            wm.put("minLevelSmall", spec.minVillageLevelSmall());
            wm.put("largeUnlocked", spec.isUnlockedAtLevel(v.getLevel(), WorkplaceSize.LARGE));
            wm.put("minLevelLarge", spec.minVillageLevelLarge());
            wm.put("aidCount", priorBuilds);
            wm.put("aidMax", CivicProject.isCivic(spec.professionId())
                    ? cfg.maxQueuedAidProjects() : WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION);
            wm.put("aidLimitReached", limitReached);
            workplaces.add(wm);
        }
        root.put("workplaces", workplaces);

        // Active & queued aid projects
        List<Map<String, Object>> aidProjects = new ArrayList<>();
        for (AidConstructionProject proj : v.getAidProjects()) {
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("projectId", proj.projectId());
            am.put("professionId", proj.professionId());
            am.put("workstationBlockId", proj.workstationBlockId());
            am.put("archetype", proj.archetype().name());
            am.put("displayNameFallback", proj.displayNameFallback());
            am.put("size", proj.size().name());
            am.put("status", v.aidState(proj));
            int pct;
            if (proj.status() == AidConstructionProject.Status.BUILDING) {
                pct = v.getConstructionQueue().stream()
                        .filter(j -> proj.plannedJobId().equals(j.getJobId()))
                        .findFirst()
                        .map(j -> (int) Math.round(j.getProgressRatio() * 100.0))
                        .orElse(0);
            } else {
                pct = (int) Math.round(proj.completionRatio() * 100.0);
            }
            am.put("progressPct", pct);
            am.put("paidIc", proj.paidIc());
            am.put("canCancel", v.canCancelAid(proj));
            am.put("requiredMaterials", new LinkedHashMap<>(proj.requiredMaterials()));
            am.put("gatheredMaterials", new LinkedHashMap<>(proj.displayedGatheredMaterials()));
            aidProjects.add(am);
        }
        root.put("aidProjects", aidProjects);

        return root;
    }

    // =========================================================================
    // Declarative Commercial Services & Active Market Events Sync Helpers
    // =========================================================================

    private static String serviceSelectionKey(UUID playerUuid, ServiceTarget target) {
        return playerUuid + "|" + target.name();
    }

    private static void selectServiceForPlayer(UUID playerUuid, ServiceTarget target, String serviceId) {
        if (playerUuid == null || target == null) {
            return;
        }
        String key = serviceSelectionKey(playerUuid, target);
        if (serviceId == null || serviceId.isBlank()) {
            SELECTED_SERVICES.remove(key);
        } else {
            SELECTED_SERVICES.put(key, serviceId.trim().toLowerCase(Locale.ROOT));
        }
    }

    private static MutableComponent dispatchCommercialServiceAction(
            ServerPlayer player,
            ServerLevel level,
            MoneteraSavedData data,
            ServiceTarget target,
            UUID villageId,
            ItemStack terminalStack,
            Map<String, Object> args
    ) {
        String serviceId = JsonLite.getString(args, "serviceId", "").trim();
        String actionId = JsonLite.getString(args, "actionId", "").trim();
        if (serviceId.isEmpty() || actionId.isEmpty()) {
            return Component.translatable("status.mnera.service.failed").withStyle(ChatFormatting.RED);
        }
        Optional<CommercialServiceModule> modOpt = MoneteraApi.services().getById(serviceId);
        if (modOpt.isEmpty()) {
            return Component.translatable("status.mnera.service.unknown", serviceId).withStyle(ChatFormatting.RED);
        }
        CommercialServiceModule mod = modOpt.get();
        if (target == ServiceTarget.COMM_TERMINAL && !terminalStack.isEmpty()) {
            int costFe = Math.max(0, mod.terminalActionCostFe(actionId));
            if (costFe > 0 && !CommTerminalItem.consumeCustomFe(terminalStack, player, costFe)) {
                return Component.translatable("status.mnera.terminal.low_power").withStyle(ChatFormatting.RED);
            }
        }

        Map<String, String> inputs = new LinkedHashMap<>();
        Map<String, Object> rawInputs = JsonLite.asObject(args.get("inputs"));
        if (rawInputs != null) {
            for (Map.Entry<String, Object> e : rawInputs.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    inputs.put(e.getKey(), String.valueOf(e.getValue()));
                }
            }
        }
        BankAccountManager.AccountRef activeRef = data.bank().resolveSettlementAccount(player.getUUID());
        ServiceActionRequest req = new ServiceActionRequest(
                serviceId,
                actionId,
                target,
                player.getUUID(),
                activeRef.toAccountId(),
                villageId,
                level.getGameTime(),
                inputs
        );
        ServiceActionResult result = MoneteraApi.services().dispatchAction(req);
        selectServiceForPlayer(player.getUUID(), target, serviceId);
        syncMacroAccountTotals(data);
        data.setDirty();

        String msgKey = result.messageKey();
        if (msgKey == null || msgKey.isBlank()) {
            return null;
        }
        Object[] msgArgs = result.messageArgs().toArray();
        return Component.translatable(msgKey, msgArgs)
                .withStyle(result.success() ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private static void attachServicesSnapshot(
            Map<String, Object> root,
            ServiceTarget target,
            ServerPlayer player,
            MoneteraSavedData data,
            UUID villageId,
            long currentTick
    ) {
        BankAccountManager.AccountRef activeRef = data.bank().resolveSettlementAccount(player.getUUID());
        ServiceViewContext ctx = new ServiceViewContext(
                target,
                player.getUUID(),
                activeRef.toAccountId(),
                villageId,
                currentTick,
                Map.of()
        );
        List<CommercialServiceModule> visible = MoneteraApi.services().visibleServicesFor(ctx);
        List<Map<String, Object>> serviceList = new ArrayList<>(visible.size());
        for (CommercialServiceModule mod : visible) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("id", mod.serviceId());
            sm.put("nameKey", mod.displayNameKey());
            sm.put("iconItemId", mod.iconItemId());
            sm.put("priority", mod.priority());
            serviceList.add(sm);
        }
        root.put("services", serviceList);

        if (visible.isEmpty()) {
            root.put("activeServiceId", "");
            return;
        }
        String preferredId = SELECTED_SERVICES.get(serviceSelectionKey(player.getUUID(), target));
        CommercialServiceModule activeMod = visible.get(0);
        if (preferredId != null && !preferredId.isBlank()) {
            for (CommercialServiceModule mod : visible) {
                if (mod.serviceId().equalsIgnoreCase(preferredId)) {
                    activeMod = mod;
                    break;
                }
            }
        }
        root.put("activeServiceId", activeMod.serviceId());
        ServicePanelView view = activeMod.renderView(ctx);
        if (view != null) {
            root.put("activeServiceView", serializeServicePanelView(view));
        }
    }

    private static Map<String, Object> serializeServicePanelView(ServicePanelView view) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("serviceId", view.serviceId());
        map.put("titleKey", view.titleKey());
        map.put("subtitleText", view.subtitleText());
        map.put("bannerMessageKey", view.bannerMessageKey());
        map.put("bannerIsError", view.bannerIsError());

        List<Map<String, Object>> sectionList = new ArrayList<>(view.sections().size());
        for (ServiceSection sec : view.sections()) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("sectionId", sec.sectionId());
            sm.put("titleKey", sec.titleKey());

            List<Map<String, Object>> metricList = new ArrayList<>(sec.metrics().size());
            for (ServiceMetric m : sec.metrics()) {
                Map<String, Object> mm = new LinkedHashMap<>();
                mm.put("id", m.id());
                mm.put("labelKey", m.labelKey());
                mm.put("valueText", m.valueText());
                mm.put("accentColorHex", m.accentColorHex());
                mm.put("tooltipKey", m.tooltipKey());
                metricList.add(mm);
            }
            sm.put("metrics", metricList);

            List<Map<String, Object>> rowList = new ArrayList<>(sec.rows().size());
            for (ServiceRow r : sec.rows()) {
                Map<String, Object> rm = new LinkedHashMap<>();
                rm.put("id", r.id());
                rm.put("titleKey", r.titleKey());
                rm.put("subtitleText", r.subtitleText());
                rm.put("rightBadgeText", r.rightBadgeText());
                rm.put("highlight", r.highlight());
                if (!r.payload().isEmpty()) {
                    rm.put("payload", new LinkedHashMap<>(r.payload()));
                }
                rowList.add(rm);
            }
            sm.put("rows", rowList);

            List<Map<String, Object>> inputList = new ArrayList<>(sec.inputs().size());
            for (ServiceInput inp : sec.inputs()) {
                Map<String, Object> im = new LinkedHashMap<>();
                im.put("fieldId", inp.fieldId());
                im.put("labelKey", inp.labelKey());
                im.put("inputType", inp.inputType().name());
                im.put("defaultValue", inp.defaultValue());
                im.put("placeholderKey", inp.placeholderKey());
                if (!inp.options().isEmpty()) {
                    im.put("options", new ArrayList<>(inp.options()));
                }
                im.put("required", inp.required());
                inputList.add(im);
            }
            sm.put("inputs", inputList);

            List<Map<String, Object>> buttonList = new ArrayList<>(sec.buttons().size());
            for (ServiceButton btn : sec.buttons()) {
                Map<String, Object> bm = new LinkedHashMap<>();
                bm.put("actionId", btn.actionId());
                bm.put("labelKey", btn.labelKey());
                bm.put("style", btn.style().name());
                bm.put("enabled", btn.enabled());
                bm.put("tooltipKey", btn.tooltipKey());
                if (!btn.parameters().isEmpty()) {
                    bm.put("parameters", new LinkedHashMap<>(btn.parameters()));
                }
                buttonList.add(bm);
            }
            sm.put("buttons", buttonList);
            sectionList.add(sm);
        }
        map.put("sections", sectionList);
        return map;
    }

    private static void attachActiveMarketEvents(Map<String, Object> root, long currentTick, MacroEventRegistry events) {
        List<MacroMarketEvent> active = events.activeEventsAt(currentTick);
        List<Map<String, Object>> list = new ArrayList<>(active.size());
        for (MacroMarketEvent ev : active) {
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("eventId", ev.eventId());
            em.put("titleKey", ev.titleKey());
            em.put("descriptionKey", ev.descriptionKey());
            em.put("scopeType", ev.scopeType().name());
            em.put("buyPriceMultiplier", ev.buyPriceMultiplier());
            em.put("sellPriceMultiplier", ev.sellPriceMultiplier());
            long remaining = ev.durationTicks() <= 0L ? -1L : Math.max(0L, ev.endTick() - currentTick);
            em.put("remainingTicks", remaining);
            list.add(em);
        }
        root.put("activeMarketEvents", list);
    }

    // =========================================================================
    // Negotiation, Payment & Ownership Utilities
    // =========================================================================

    private record NegotiationRequirementStatus(
            NegotiationRequirementRegistry.NegotiationRequirement requirement,
            Predicate<ItemStack> matcher,
            int haveCount,
            boolean met
    ) {
    }

    private record NegotiationCheck(
            long availableIc, boolean icOk,
            List<NegotiationRequirementStatus> items,
            int reqLogs, int logsCount, boolean logsOk,
            int reqIron, int ironCount, boolean ironOk,
            int reqFood, int foodCount, boolean foodOk
    ) {
        boolean allMet() {
            if (!icOk) {
                return false;
            }
            for (NegotiationRequirementStatus st : items) {
                if (!st.met()) {
                    return false;
                }
            }
            return true;
        }
    }

    private static NegotiationCheck evaluateNegotiation(
            ServerPlayer player, MoneteraSavedData data, MneraConfig cfg, VillageRecord village) {
        long bankBal = data.bank().getActiveBalance(player.getUUID());
        long invCash = countCoinsInInventory(player);
        long availIc = Math.max(bankBal, invCash);

        String biomeId = village != null ? village.getBiomeStyle().id() : null;
        List<NegotiationRequirementRegistry.NegotiationRequirement> reqs =
                NegotiationRequirementRegistry.global().requirementsForBiome(biomeId);
        List<NegotiationRequirementStatus> statuses = new ArrayList<>(reqs.size());

        int reqLogs = 0;
        int logsCount = 0;
        boolean logsOk = true;
        int reqIron = 0;
        int ironCount = 0;
        boolean ironOk = true;
        int reqFood = 0;
        int foodCount = 0;
        boolean foodOk = true;

        for (NegotiationRequirementRegistry.NegotiationRequirement req : reqs) {
            if (req.requiredModId() != null && !MneraNative.isModLoaded(req.requiredModId())) {
                continue;
            }
            Predicate<ItemStack> matcher = buildNegotiationMatcher(req);
            int have = countMatchingInInventory(player, matcher);
            boolean met = have >= req.count();
            statuses.add(new NegotiationRequirementStatus(req, matcher, have, met));

            if ("mnera:logs".equals(req.id())) {
                reqLogs = req.count();
                logsCount = have;
                logsOk = met;
            } else if ("mnera:iron".equals(req.id())) {
                reqIron = req.count();
                ironCount = have;
                ironOk = met;
            } else if ("mnera:food".equals(req.id())) {
                reqFood = req.count();
                foodCount = have;
                foodOk = met;
            }
        }
        return new NegotiationCheck(
                availIc, availIc >= MintOrders.cost(data.bank(), player.getUUID(), cfg.negotiationCostUc()),
                statuses,
                reqLogs, logsCount, logsOk,
                reqIron, ironCount, ironOk,
                reqFood, foodCount, foodOk
        );
    }

    private static Predicate<ItemStack> buildNegotiationMatcher(
            NegotiationRequirementRegistry.NegotiationRequirement req) {
        if ("mnera:food".equals(req.id())) {
            return stack -> isBasicFood(stack)
                    || CommonTagAliases.matchesTagSpec(MneraNative.itemId(stack), req.spec(), MneraNative::itemIdHasTag);
        }
        if ("mnera:iron".equals(req.id())) {
            return stack -> isIronIngot(stack)
                    || CommonTagAliases.matchesTagSpec(MneraNative.itemId(stack), req.spec(), MneraNative::itemIdHasTag);
        }
        if (req.isTag()) {
            String spec = req.spec();
            return stack -> !stack.isEmpty()
                    && CommonTagAliases.matchesTagSpec(MneraNative.itemId(stack), spec, MneraNative::itemIdHasTag);
        }
        String exactItem = req.spec();
        return stack -> !stack.isEmpty() && exactItem.equals(MneraNative.itemId(stack));
    }

    private static boolean isIronIngot(ItemStack stack) {
        String id = MneraNative.itemId(stack);
        return "minecraft:iron_ingot".equals(id)
                || MneraNative.itemHasTag(stack, "c:ingots/iron")
                || MneraNative.itemHasTag(stack, "forge:ingots/iron");
    }

    private static boolean isBasicFood(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String id = MneraNative.itemId(stack);
        if (REJECTED_NEGOTIATION_FOODS.contains(id)) {
            return false;
        }
        if (BASIC_NEGOTIATION_FOODS.contains(id)) {
            return true;
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        return food != null && food.nutrition() >= 3;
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

    private static long countCoinsInInventory(Player player) {
        return CASH.availableCash(player, null, 0);
    }

    private static boolean consumeCashPayment(ServerPlayer player, CooperationHubBlockEntity hub, long amount) {
        return CASH.collect(player, resolveHubCashBox(player, hub), resolveHubCashSlotIndex(player), amount);
    }

    private static int countMatchingInInventory(Player player, java.util.function.Predicate<ItemStack> pred) {
        int sum = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && pred.test(s)) {
                sum += s.getCount();
            }
        }
        return sum;
    }

    private static void consumeTagOrPredicateFromPlayer(
            Player player,
            int required,
            java.util.function.Predicate<ItemStack> pred
    ) {
        int rem = required;
        for (int i = 0; i < player.getInventory().getContainerSize() && rem > 0; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && pred.test(s)) {
                int take = Math.min(rem, s.getCount());
                s.shrink(take);
                if (s.isEmpty()) {
                    player.getInventory().setItem(i, ItemStack.EMPTY);
                }
                rem -= take;
            }
        }
    }

    /**
     * Checks whether {@code player} is permitted to operate {@code village}'s Cooperation Hub,
     * warehouse, orders, aid queue, or remote terminal bindings (owner, partner company member,
     * server OP, or any player while unpartnered).
     */
    public static boolean canAccessVillage(ServerPlayer player, MoneteraSavedData data, VillageRecord village) {
        if (village != null && village.inTransit()) return false;
        if (player == null || village == null) {
            return false;
        }
        if (!village.isPartnered() || MneraNative.hasOpPermission(player)) {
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

    private static void registerExistingVillageZones(ServerLevel level, VillageRecord village, BlockPos center) {
        int r = 32;
        int minY = Math.max(MneraNative.minBuildY(level), center.getY() - 8);
        int maxY = Math.min(MneraNative.maxBuildY(level) - 1, center.getY() + 14);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int registered = 0;
        for (int dx = -r; dx <= r && registered < 24; dx += 2) {
            for (int dz = -r; dz <= r && registered < 24; dz += 2) {
                int wx = center.getX() + dx;
                int wz = center.getZ() + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                for (int y = minY; y <= maxY && registered < 24; y++) {
                    cursor.set(wx, y, wz);
                    Block b = level.getBlockState(cursor).getBlock();
                    if (b instanceof BedBlock || b instanceof DoorBlock) {
                        Aabb3i zone = new Aabb3i(wx - 4, y - 1, wz - 4, wx + 4, y + 5, wz + 4);
                        boolean overlapsExisting = village.getOccupiedZones().stream().anyMatch(z -> z.intersects(zone));
                        if (!overlapsExisting) {
                            village.addOccupiedZone(zone);
                            registered++;
                        }
                    }
                }
            }
        }
    }

    private static boolean canManageVillage(ServerPlayer player, MoneteraSavedData data, VillageRecord village) {
        if (MneraNative.hasOpPermission(player)) {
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

    private static BankAccountManager.AccountRef resolveVillageOwnerAccount(MoneteraSavedData data, VillageRecord v) {
        if (v.getCompanyAccountId() != null && data.bank().getCompany(v.getCompanyAccountId()).isPresent()) {
            return BankAccountManager.AccountRef.company(v.getCompanyAccountId());
        }
        if (v.getOwnerPlayerUuid() != null) {
            data.bank().getOrCreatePersonal(v.getOwnerPlayerUuid(), null);
            return BankAccountManager.AccountRef.personal(v.getOwnerPlayerUuid());
        }
        return null;
    }

    /** Resolves the current industrial tier using the same ownership rules as demand generation. */
    public static IndustrialTier resolveVillageIndustrialTier(MoneteraSavedData data, VillageRecord v) {
        if (v.getCompanyAccountId() != null) {
            Optional<BankAccountManager.CompanyAccount> co = data.bank().getCompany(v.getCompanyAccountId());
            if (co.isPresent()) {
                return data.industrialTiers().getMaxTier(co.get().memberUuids());
            }
        }
        return data.industrialTiers().getTier(v.getOwnerPlayerUuid());
    }

    /** Returns the owner's or company members' milestones used to gate village goods. */
    public static Set<String> resolveVillageUnlockedMilestones(MoneteraSavedData data, VillageRecord v) {
        if (v.getCompanyAccountId() != null) {
            Optional<BankAccountManager.CompanyAccount> co = data.bank().getCompany(v.getCompanyAccountId());
            if (co.isPresent()) {
                return data.industrialTiers().getCombinedMilestones(co.get().memberUuids());
            }
        }
        return data.industrialTiers().getUnlockedMilestones(v.getOwnerPlayerUuid());
    }

    private static String activeAccountLabel(BankAccountManager bank, UUID playerUuid) {
        BankAccountManager.AccountRef ref = bank.resolveSettlementAccount(playerUuid);
        if (ref.scope() == BankAccountManager.AccountScope.COMPANY) {
            return bank.getCompany(ref.accountId()).map(BankAccountManager.CompanyAccount::name).orElse(ref.accountId());
        }
        return "";
    }

    private static MutableComponent buildMissingMaterialsComponent(ExpansionDesire desire) {
        MutableComponent out = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> rem : desire.remainingMaterials().entrySet()) {
            if (rem.getValue() <= 0) {
                continue;
            }
            if (!first) {
                out.append(", ");
            }
            first = false;
            ItemStack st = MneraNative.stack(rem.getKey(), 1);
            Component itemComp = st.isEmpty()
                    ? Component.literal(rem.getKey())
                    : Component.translatable(st.getItem().getDescriptionId());
            out.append(itemComp).append(" ×" + rem.getValue());
        }
        return out;
    }

    private static Component activeAccountLabelComponent(BankAccountManager bank, UUID playerUuid) {
        String label = activeAccountLabel(bank, playerUuid);
        return label.isEmpty() ? Component.translatable("gui.mnera.account.personal") : Component.literal(label);
    }

    private static boolean isWaterNearVillage(ServerLevel overworld, VillageRecord v) {
        ServerLevel target = resolveDimensionLevel(overworld.getServer(), v.getDimensionId(), overworld);
        BlockPos hub = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
        if (!target.hasChunkAt(hub)) {
            return false;
        }
        LevelTerrainProbe probe = new LevelTerrainProbe(target, getData(target));
        for (int dx = -36; dx <= 36; dx += 6) {
            for (int dz = -36; dz <= 36; dz += 6) {
                if (probe.isWaterSurface(hub.getX() + dx, hub.getZ() + dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static ServerLevel resolveDimensionLevel(MinecraftServer server, String dimId, ServerLevel fallback) {
        if (server == null || dimId == null) {
            return fallback;
        }
        for (ServerLevel lvl : server.getAllLevels()) {
            if (dimId.equals(MneraNative.dimensionId(lvl))) {
                return lvl;
            }
        }
        return fallback;
    }

    private static void notifyVillageOwnerOrNearby(ServerLevel level, VillageRecord v, Component msg) {
        if (v.getOwnerPlayerUuid() != null) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(v.getOwnerPlayerUuid());
            if (owner != null) {
                owner.sendSystemMessage(msg);
                return;
            }
        }
        BlockPos hub = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(hub) <= 64.0 * 64.0) {
                p.sendSystemMessage(msg);
            }
        }
    }

    private static String generateVillageName(BlockPos pos) {
        int hash = Math.abs(pos.getX() * 73856093 ^ pos.getZ() * 19349663);
        String prefix = VILLAGE_NAME_PREFIXES[hash % VILLAGE_NAME_PREFIXES.length];
        String suffix = VILLAGE_NAME_SUFFIXES[(hash / VILLAGE_NAME_PREFIXES.length) % VILLAGE_NAME_SUFFIXES.length];
        return prefix + suffix;
    }
}
