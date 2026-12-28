package com.monetera.mnera.qa;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.market.MacroMarketEvent;
import com.monetera.mnera.block.MintMachineBlock;
import com.monetera.mnera.block.PrimitiveMintMachineBlock;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.blockentity.MintMachineBlockEntity;
import com.monetera.mnera.blockentity.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.compat.JadeSoftBridge;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.compat.TreraSoftBridge;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.network.MneraActionPayload;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.village.Aabb3i;
import com.monetera.mnera.village.AidConstructionProject;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.CivicPlanner;
import com.monetera.mnera.village.CivicProject;
import com.monetera.mnera.village.ConstructionJob;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.Facing2D;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.ProjectPicker;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.SpawnMarker;
import com.monetera.mnera.village.StructureBlueprint;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageLabor;
import com.monetera.mnera.village.VillageProjects;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceArchitectureCatalog;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSize;
import com.monetera.mnera.village.WorkplaceSpec;
import com.monetera.mnera.village.WorldBlockPlacement;
import com.monetera.mnera.world.BlockStateSpecParser;
import com.monetera.mnera.world.LevelTerrainProbe;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import com.monetera.mnera.world.MoneteraSavedData;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Live dedicated-server end-to-end QA harness mod ({@code mnera_qa}) for NeoForge 1.21.1, 26.1.2, and 26.2.
 * Supports BOTH {@code standalone} (NO IC2, NO LC2) and {@code enhanced} (IC2 1.0.5 + LC2 1.1.0)
 * profiles with full {@code write} + cold-restart {@code read} persistence verification.
 */
@Mod("mnera_qa")
public final class MneraQaHarness {

    private static final Logger LOGGER = LoggerFactory.getLogger("mnera_qa");

    private static final UUID PLAYER_A_UUID = UUID.fromString("11111111-2222-3333-4444-555555555551");
    private static final UUID PLAYER_B_UUID = UUID.fromString("11111111-2222-3333-4444-555555555552");

    private static final UUID PRODUCTION_OWNER = UUID.fromString("bc15bd83-9ab2-4ad6-a585-11dad81f6a1f");
    private static final UUID PRODUCTION_VILLAGE = UUID.fromString("27b4761b-dd4f-456b-9ab4-5834ea99278b");

    private final String mode = System.getProperty("mnera.qa.mode", "flat");
    private final String profile = System.getProperty("mnera.qa.profile", "standalone");
    private final String phase = System.getProperty("mnera.qa.phase", "write");
    private final MneraQaChecks checks = new MneraQaChecks();
    private final CommerceTrial commerce = new CommerceTrial(checks);
    private final MneraClientLiveServer clientLiveServer = new MneraClientLiveServer();

    private int ticks = 0;
    private int stage = 0;
    private int stageStartTick = 0;
    private boolean finished = false;

    private int surfaceY;
    private FakePlayer playerA;
    private FakePlayer playerB;

    // Standalone state tracking
    private BlockPos primMintPos;
    private BlockPos mintPos;
    private BlockPos atmPos;
    private BlockPos bellPos;
    private BlockPos protectedChestPos;
    private List<BlockPos> protectedRoadPositions = List.of();
    private UUID villageId;
    private String companyId;
    private boolean primMintSawActive = false;
    private boolean mintSawActive = false;
    private boolean mintCoalChecked = false;
    private int expansionInitialPlaced = -1;
    private int expansionMaxIntermediatePlaced = -1;
    private int expansionTotalBlocks = 0;
    private int expansionObservedSteps = 0;
    private int autoFulfillInitialBank = 0;
    private String autoFulfillOrderId;

    // Aid construction & low-unemployment bonus state tracking
    private String aidProjectId;
    private double aidFirstObservedGathered = -1.0;
    private double aidExpectedGatherSpeed = 1.0;
    private boolean aidBuildingStarted = false;
    private long treasuryBeforeAidWork;
    private List<BlockPos> aidWorkstationPositions = List.of();
    private List<UUID> aidUnemployedUuids = List.of();
    private double aidUnemploymentBefore = 0.0;

    // Enhanced state tracking
    private BlockPos ic2GenMintPos;
    private BlockPos ic2CableMintPos;
    private BlockPos ic2MintPos;
    private BlockPos ic2GenBatPos;
    private BlockPos ic2CableBatPos;
    private BlockPos ic2BatBoxPos;
    private BlockPos enhPrimGenPos;
    private BlockPos enhPrimCablePos;
    private BlockPos enhPrimPos;
    private BlockPos enhPrimBlockedPos;
    private BlockPos enhBatteryMintPos;
    private BlockPos enhIridiumMintPos;
    private int batBoxChargeSlot = 0;
    private BlockPos enhancedHubPos;
    private BlockPos enhancedTreraStationPos;

    public MneraQaHarness(IEventBus modBus, Dist side) {
        if (side == Dist.CLIENT) {
            ClientEntry.install();
        }
        if ("client_only".equals(mode)) {
            return;
        }
        if ("client_live".equals(mode)) {
            clientLiveServer.install();
        }
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, this::onServerTick);
    }

    private static final class ClientEntry {
        private static void install() {
            MneraClientDriver.install();
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        checks.putMeta("mcVersion", System.getProperty("mnera.qa.mcVersion", "unknown"));
        checks.putMeta("profile", profile);
        try {
            if ("client_live".equals(mode)) {
                clientLiveServer.onServerStarted(server);
                return;
            }
            MneraQaChecks.setChunkRangeForced(level, -2, 10, -2, 5, true);
            int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 20, 20) - 1;
            this.surfaceY = groundY + 1;
            this.primMintPos = new BlockPos(5, surfaceY, 8);
            this.mintPos = new BlockPos(8, surfaceY, 8);
            this.atmPos = new BlockPos(12, surfaceY, 8);
            this.bellPos = new BlockPos(21, surfaceY, 21); // Deliberately odd coords relative to (20, y, 20)!
            this.protectedChestPos = new BlockPos(bellPos.getX() + 12, surfaceY, bellPos.getZ());
            this.protectedRoadPositions = List.of(
                    new BlockPos(bellPos.getX() + 10, surfaceY - 1, bellPos.getZ() - 2),
                    new BlockPos(bellPos.getX() + 10, surfaceY - 1, bellPos.getZ() - 1),
                    new BlockPos(bellPos.getX() + 10, surfaceY - 1, bellPos.getZ()),
                    new BlockPos(bellPos.getX() + 10, surfaceY - 1, bellPos.getZ() + 1),
                    new BlockPos(bellPos.getX() + 10, surfaceY - 1, bellPos.getZ() + 2)
            );
            this.ic2GenMintPos = new BlockPos(8, surfaceY, 8);
            this.ic2CableMintPos = new BlockPos(9, surfaceY, 8);
            this.ic2MintPos = new BlockPos(10, surfaceY, 8);
            this.ic2GenBatPos = new BlockPos(8, surfaceY, 14);
            this.ic2CableBatPos = new BlockPos(9, surfaceY, 14);
            this.ic2BatBoxPos = new BlockPos(10, surfaceY, 14);
            this.enhPrimGenPos = new BlockPos(8, surfaceY, 18);
            this.enhPrimCablePos = new BlockPos(9, surfaceY, 18);
            this.enhPrimPos = new BlockPos(10, surfaceY, 18);
            this.enhPrimBlockedPos = new BlockPos(13, surfaceY, 18);
            this.enhBatteryMintPos = new BlockPos(14, surfaceY, 8);
            this.enhIridiumMintPos = new BlockPos(17, surfaceY, 8);
            this.enhancedHubPos = new BlockPos(24, surfaceY, 24);
            this.enhancedTreraStationPos = new BlockPos(30, surfaceY, 24);

            verifyLoadedArtifacts();
            server.tickRateManager().requestGameToSprint(8_000);
        } catch (Throwable t) {
            complete(server, t);
        }
    }

    private void verifyLoadedArtifacts() throws IOException {
        Path mneraJar = ModList.get().getModContainerById("mnera").orElseThrow()
                .getModInfo().getOwningFile().getFile().getFilePath();
        String expectedMnera = System.getProperty("mnera.qa.expectedMneraJar", mneraJar.getFileName().toString());
        checks.putMeta("mneraArtifact", mneraJar.getFileName().toString());
        checks.check("boot.jar.mnera_from_mods",
                Files.isSameFile(mneraJar, Path.of("mods", expectedMnera)), mneraJar.getFileName().toString());

        if ("standalone".equals(profile)) {
            checks.check("boot.standalone.no_ic2", !ModList.get().isLoaded("mhera") && !MheraSoftBridge.isMheraLoaded());
            checks.check("boot.standalone.no_trera", !ModList.get().isLoaded("trera") && !TreraSoftBridge.isTreraLoaded());
        } else {
            checks.check("boot.enhanced.ic2_loaded", ModList.get().isLoaded("mhera") && MheraSoftBridge.isMheraLoaded());
            checks.check("boot.enhanced.trera_loaded", ModList.get().isLoaded("trera") && TreraSoftBridge.isTreraLoaded());
            Path ic2Jar = ModList.get().getModContainerById("mhera").orElseThrow()
                    .getModInfo().getOwningFile().getFile().getFilePath();
            Path lc2Jar = ModList.get().getModContainerById("trera").orElseThrow()
                    .getModInfo().getOwningFile().getFile().getFilePath();
            checks.putMeta("mheraArtifact", ic2Jar.getFileName().toString());
            checks.putMeta("treraArtifact", lc2Jar.getFileName().toString());
        }
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (finished) {
            return;
        }
        MinecraftServer server = event.getServer();
        if ("client_live".equals(mode)) {
            clientLiveServer.onServerTick(server);
            return;
        }
        ServerLevel level = server.overworld();
        ticks++;
        try {
            if ("commission".equals(phase)) {
                if (commerce.step(level,bellPos,primMintPos,ticks)) complete(server,null);
                return;
            }
            if (ticks > 5_000) {
                throw new AssertionError("Mnera QA tick budget exceeded at profile=" + profile + " phase=" + phase + " stage=" + stage);
            }
            if ("read".equals(phase)) {
                if ("standalone".equals(profile)) {
                    runStandaloneRead(server, level);
                } else {
                    runEnhancedRead(server, level);
                }
            } else {
                if ("standalone".equals(profile)) {
                    runStandaloneWrite(server, level);
                } else {
                    runEnhancedWrite(server, level);
                }
            }
        } catch (Throwable t) {
            complete(server, t);
        }
    }

    // =========================================================================
    // STANDALONE WRITE SUITE (Pure Vanilla + Mnera ONLY)
    // =========================================================================

    private void checkTagDeliveries(ServerLevel level, MoneteraSavedData data, VillageRecord village)
            throws ReflectiveOperationException {
        var orders = List.copyOf(village.getActiveOrders());
        var storage = village.getStorage();
        var previous = storage.copy();
        var inventory = playerA.getInventory();
        List<ItemStack> saved = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) saved.add(inventory.getItem(i).copy());
        try {
            inventory.clearContent();
            for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE; i++) storage.setSlotRaw(i, null);
            String oak = "minecraft:oak_log", birch = "minecraft:birch_log", spruce = "minecraft:spruce_log";
            var goods = MneraDataLoader.goodsCatalog();
            var good = goods.findOrderGood("mnera:oak_log_demand", oak, true).orElseThrow();
            checks.check("trade.tags.bound_registry", MneraNative.itemTradeTags(birch).contains("minecraft:logs")
                    && MneraNative.itemTradeTags("mnera:missing_qa_item").isEmpty()
                    && "#minecraft:logs".equals(goods.deliveryTagLabel(good.id(), oak, "", false)));
            village.setActiveOrders(List.of(new VillageTradeOrder("qa_logs", OrderSide.VILLAGE_BUYS, oak,
                    "qa:retired_good", "", 12, 0, 3L, 0L, 168000L, false, false, false, "#minecraft:logs")));
            long bank = data.bank().getActiveBalance(PLAYER_A_UUID);
            long balance = village.getVillageBalance();
            var economy = data.economy();
            double units = economy.rollingGoodsCirculation();
            double oakFlow = economy.getNetSupplyFlow(oak);
            double birchFlow = economy.getNetSupplyFlow(birch);
            double spruceFlow = economy.getNetSupplyFlow(spruce);
            long oaks = village.finance().held(oak), birches = village.finance().held(birch);
            long spruces = village.finance().held(spruce);
            inventory.setItem(0, new ItemStack(Items.BIRCH_LOG, 3));
            inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 4));
            MneraWorldManager.handleActionPayload(playerA, level,
                    new MneraActionPayload("HUB", bellPos, "WAREHOUSE_DEPOSIT_INV", "{}"));
            checks.check("trade.tags.bulk_deposit", storage.countInInbound(birch) == 3
                    && inventory.getItem(0).isEmpty() && inventory.getItem(1).getCount() == 4);
            storage.insertExternal(spruce, 2, "");
            inventory.setItem(2, new ItemStack(Items.OAK_LOG));
            MneraWorldManager.handleActionPayload(playerA, level, new MneraActionPayload("HUB", bellPos, "SELL_ORDER",
                    JsonLite.toJson(Map.of("orderId", "qa_logs", "qty", 6, "cashMode", false))));
            checks.check("trade.tags.mixed_manual", village.findOrder("qa_logs").orElseThrow().fulfilledQty() == 6
                    && inventory.getItem(2).isEmpty() && inventory.getItem(1).getCount() == 4
                    && storage.countInInbound(birch) + storage.countInInbound(oak) + storage.countInInbound(spruce) == 0
                    && village.finance().held(oak) == oaks + 1 && village.finance().held(birch) == birches + 3
                    && village.finance().held(spruce) == spruces + 2 && village.getVillageBalance() == balance - 18
                    && data.bank().getActiveBalance(PLAYER_A_UUID) == bank + 18);
            checks.check("trade.tags.actual_flow", economy.rollingGoodsCirculation() == units + 6 * good.basePrice()
                    && economy.getNetSupplyFlow(oak) == oakFlow + 1.0 / 32
                    && economy.getNetSupplyFlow(birch) == birchFlow + 3.0 / 32
                    && economy.getNetSupplyFlow(spruce) == spruceFlow + 2.0 / 32);

            // Legacy orders have no tag in their serialized row. Resolve it from the good.
            village.setActiveOrders(List.of(new VillageTradeOrder("qa_old", OrderSide.VILLAGE_BUYS, oak,
                    good.id(), "", 5, 0, 3L, 0L, 168000L, true, false)));
            storage.setSlotRaw(499, SlotStack.of("minecraft:oak_planks", 2));
            storage.setSlotRaw(498, new SlotStack(birch, 1, "{invalid"));
            var api = data.peripheralApi();
            var refused = api.executeVillageOrder(PLAYER_A_UUID, villageId, "qa_old", 1, level.getGameTime());
            checks.check("trade.tags.reject_other_and_invalid", !refused.success()
                    && storage.getSlot(498).isPresent() && storage.getSlot(499).isPresent()
                    && village.getVillageBalance() == balance - 18);
            storage.insertExternal(spruce, 1, "");
            var delivered = api.executeVillageOrder(PLAYER_A_UUID, villageId, "qa_old", 1, level.getGameTime());
            checks.check("trade.tags.peripheral_legacy", delivered.success() && village.finance().held(spruce) == spruces + 3
                    && economy.getNetSupplyFlow(spruce) == spruceFlow + 3.0 / 32);
            storage.insertExternal(birch, 2, "");
            Method auto = MneraWorldManager.class.getDeclaredMethod("processAutoFulfill",
                    ServerLevel.class, MoneteraSavedData.class, VillageRecord.class, long.class);
            auto.setAccessible(true);
            auto.invoke(null, level, data, village, level.getGameTime());
            checks.check("trade.tags.auto_legacy", village.findOrder("qa_old").orElseThrow().fulfilledQty() == 3
                    && storage.getSlot(498).isPresent() && storage.getSlot(499).isPresent()
                    && village.finance().held(birch) == birches + 5 && village.getVillageBalance() == balance - 27
                    && data.bank().getActiveBalance(PLAYER_A_UUID) == bank + 27
                    && economy.getNetSupplyFlow(birch) == birchFlow + 5.0 / 32
                    && economy.rollingGoodsCirculation() == units + 9 * good.basePrice());

            ItemStack box = new ItemStack(Items.SHULKER_BOX);
            box.set(net.minecraft.core.component.DataComponents.CONTAINER,
                    net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(new ItemStack(Items.EMERALD))));
            var packed = MneraNative.toSlotStack(box, level.registryAccess());
            storage.setSlotRaw(497, packed);
            village.addOrder(new VillageTradeOrder("qa_box", OrderSide.VILLAGE_BUYS, "minecraft:shulker_box",
                    "", "", 1, 0, 1L, 0L, 168000L, false, false));
            var protectedBox = api.executeVillageOrder(PLAYER_A_UUID, villageId, "qa_box", 1, level.getGameTime());
            checks.check("trade.tags.protect_filled_box", !protectedBox.success() && packed != null
                    && packed.equals(storage.getSlot(497).orElse(null)) && village.getVillageBalance() == balance - 27);
        } finally {
            village.setActiveOrders(orders);
            for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE; i++)
                storage.setSlotRaw(i, previous.getSlot(i).orElse(null));
            for (int i = 0; i < saved.size(); i++) inventory.setItem(i, saved.get(i));
        }
    }

    private void checkCash(ServerLevel level, AtmMachineBlockEntity atm, BankAccountManager bank) {
        var tenders = LegalTenderRegistry.global();
        var inventory = playerA.getInventory();
        var items = new ArrayList<ItemStack>();
        for (int i = 0; i < inventory.getContainerSize(); i++) items.add(inventory.getItem(i).copy());
        int in = AtmMachineBlockEntity.SLOT_DEPOSIT;
        int out = AtmMachineBlockEntity.SLOT_WITHDRAW;
        long before = bank.getActiveBalance(PLAYER_A_UUID);
        try {
            inventory.clearContent();
            tenders.register(LegalTenderSpec.of("qa:gift", "minecraft:cookie", 111, true, false));
            var gift = new ItemStack(Items.COOKIE, 2);
            checks.check("atm.rejected_slot", !atm.canPlaceItem(in, gift));
            atm.setItem(in, gift);
            inventory.setItem(0, gift.copy());
            for (String action : List.of("DEPOSIT_SLOT", "DEPOSIT_ALL")) {
                MneraWorldManager.handleActionPayload(playerA, level, new MneraActionPayload("ATM", atmPos, action, "{}"));
            }
            checks.check("atm.rejected_commit", bank.getActiveBalance(PLAYER_A_UUID) == before
                    && gift.getCount() == 2 && inventory.getItem(0).getCount() == 2);
            atm.setItem(in, ItemStack.EMPTY);
            inventory.clearContent();
            tenders.unregister("qa:gift");
            tenders.mergeFromJson("{\"tenderId\":\"mnera:coin_1\",\"disabled\":true}", false);
            MneraWorldManager.handleActionPayload(playerA, level,
                    new MneraActionPayload("ATM", atmPos, "WITHDRAW_AMOUNT", "{\"amount\":7}"));
            MneraWorldManager.handleActionPayload(playerA, level,
                    new MneraActionPayload("ATM", atmPos, "WITHDRAW_DENOM", "{\"denom\":\"X1\"}"));
            checks.check("atm.reject_partial", bank.getActiveBalance(PLAYER_A_UUID) == before
                    && atm.getItem(out).isEmpty() && inventory.isEmpty());
            inventory.setItem(0, new ItemStack(MneraRegistries.COIN_100.get()));
            checks.check("atm.reject_partial_change", !MneraWorldManager.CASH.collect(playerA, null, 0, 93)
                    && inventory.getItem(0).getCount() == 1);
            inventory.clearContent();
            tenders.clearReloadableLayers();

            tenders.register(LegalTenderSpec.of("qa:absent", "minecraft:absent_item_for_qa", 125, true, true));
            MneraWorldManager.handleActionPayload(playerA, level,
                    new MneraActionPayload("ATM", atmPos, "WITHDRAW_AMOUNT", "{\"amount\":125}"));
            var cash = MneraWorldManager.CASH;
            checks.check("atm.missing_item", bank.getActiveBalance(PLAYER_A_UUID) == before - 125
                    && cash.availableCash(playerA, atm, out) == 125);
            atm.setItem(in, atm.removeItemNoUpdate(out));
            MneraWorldManager.handleActionPayload(playerA, level,
                    new MneraActionPayload("ATM", atmPos, "DEPOSIT_ALL", "{}"));
            checks.check("atm.deposit_all", bank.getActiveBalance(PLAYER_A_UUID) == before && inventory.isEmpty());
        } finally {
            tenders.clearReloadableLayers();
            tenders.unregister("qa:gift");
            tenders.unregister("qa:absent");
            for (int i = 0; i < items.size(); i++) inventory.setItem(i, items.get(i));
        }
    }

    private void checkSavedData(ServerLevel level) {
        var world = new MoneteraSavedData(level.registryAccess());
        var village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "QA",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.setBiomeStyleId("qa:cherry");
        village.setActiveExpansion(new ExpansionDesire("exp", ProjectType.CROP_FARM, Map.of(),
                Map.of(), 17, false, false, "qa:orchard"));
        village.enqueueConstruction(new ConstructionJob("job", ProjectType.CROP_FARM, BiomeStyle.PLAINS,
                Facing2D.NORTH, village.getHubPos(), Aabb3i.of(0, 64, 0, 1, 65, 1),
                List.of(new WorldBlockPlacement(village.getHubPos(), "minecraft:stone")), List.of())
                .withRegistryIds("qa:grove", "qa:cherry"));
        var spec = WorkplaceSpec.fromDataMap(Map.of("professionId", "qa:farmer", "archetype", "qa:garden",
                "workstationBlockId", "minecraft:composter"));
        village.addAidProject(AidConstructionProject.create("aid", spec, WorkplaceSize.SMALL,
                BiomeStyle.PLAINS, 10, 100, null, null, null, false));
        world.putVillage(village);
        world.economy().macroEventRegistry().triggerEvent(MacroMarketEvent.builder("qa:scarcity")
                .cpiMultiplier(1.2).durationTicks(5000).build());
        var saved = world.saveToTag(level.registryAccess());
        var fresh = new MoneteraSavedData(level.registryAccess());
        var loaded = MoneteraSavedData.loadFromTag(saved, level.registryAccess());
        var restored = loaded.getVillage(village.getVillageId()).orElseThrow();
        var job = restored.getActiveConstructionJob().orElseThrow();
        checks.check("world.addon_keys", restored.getBiomeStyleId().equals("qa:cherry")
                && restored.getActiveExpansion().projectTypeId().equals("qa:orchard")
                && restored.getAidProjects().get(0).archetypeId().equals("qa:garden")
                && job.getProjectTypeId().equals("qa:grove") && job.getBiomeStyleId().equals("qa:cherry")
                && !job.definitionsAvailable(), "NBT retains missing IDs");
        checks.check("world.market_isolation", fresh.economy().macroEventRegistry().activeEvents().isEmpty()
                && loaded.economy().macroEventRegistry().cpiMultiplierAt(1) == 1.2, "save, fresh, restore");
    }

    private void runStandaloneWrite(MinecraftServer server, ServerLevel level) throws Exception {
        switch (stage) {
            case 0 -> {
                // Stage 0: Configs, Datapacks, Registries, Crafting Recipes, Commands
                checks.check("config.general_created", Files.isRegularFile(Path.of("config/mnera/general.json")));
                checks.check("config.custom_goods_created", Files.isRegularFile(Path.of("config/mnera/custom_goods.json")));
                checks.check("config.custom_mint_created", Files.isRegularFile(Path.of("config/mnera/custom_mint_recipes.json")));
                checks.check("config.custom_workplaces_created", Files.isRegularFile(Path.of("config/mnera/custom_workplaces.json")));

                checks.check("datapack.mint_recipes_loaded",
                        MneraDataLoader.mintRecipes().allRecipes().size() >= 18,
                        "count=" + MneraDataLoader.mintRecipes().allRecipes().size());
                checks.check("datapack.goods_loaded",
                        MneraDataLoader.goodsCatalog().allGoods().size() >= 100,
                        "count=" + MneraDataLoader.goodsCatalog().allGoods().size());
                checks.check("datapack.levels_loaded",
                        MneraDataLoader.levelTable().allLevels().size() == 10,
                        "levels=" + MneraDataLoader.levelTable().allLevels().size());

                // (a) Workplace datapack loading (all 13 vanilla professions + JUNGLE & SWAMP biome styles valid)
                List<String> expectedVanillaProfs = List.of(
                        "minecraft:farmer", "minecraft:fisherman", "minecraft:shepherd", "minecraft:fletcher",
                        "minecraft:butcher", "minecraft:leatherworker", "minecraft:mason", "minecraft:cartographer",
                        "minecraft:toolsmith", "minecraft:weaponsmith", "minecraft:armorer", "minecraft:cleric",
                        "minecraft:librarian"
                );
                Set<String> availableProfs = MneraDataLoader.workplaceCatalog()
                        .getAvailableWorkplaces(MneraNative::blockExists)
                        .stream().map(WorkplaceSpec::professionId).collect(Collectors.toSet());
                List<String> missingProfs = expectedVanillaProfs.stream()
                        .filter(p -> !availableProfs.contains(p)).toList();
                checks.check("datapack.workplaces_all_13_vanilla",
                        missingProfs.isEmpty() && availableProfs.size() >= 13,
                        "available=" + availableProfs.size() + ", missing=" + missingProfs);

                Set<String> civic = Set.of("mnera:lighting", "mnera:road_repair", "mnera:grading", "mnera:house_extension",
                        "mnera:townhouse", "mnera:villa", "mnera:factory", "mnera:office",
                        "mnera:asphalt", "mnera:road_widening", "mnera:streetlights");
                List<String> aidOptions = MneraDataLoader.workplaceCatalog().getAvailableAidProjects(MneraNative::blockExists)
                        .stream().map(WorkplaceSpec::professionId).toList();
                checks.check("aid.civic_available_only_as_projects",
                        aidOptions.containsAll(civic) && civic.stream().noneMatch(availableProfs::contains)
                                && aidOptions.size() == availableProfs.size() + civic.size()
                                && MneraDataLoader.config().maxQueuedAidProjects() == 3,
                        "aid=" + aidOptions.size() + ", professions=" + availableProfs.size());

                checks.check("biome.seven_styles_incl_jungle_swamp",
                        BiomeStyle.values().length == 7
                                && BiomeStyle.fromBiomeId("minecraft:bamboo_jungle") == BiomeStyle.JUNGLE
                                && BiomeStyle.fromBiomeId("minecraft:mangrove_swamp") == BiomeStyle.SWAMP,
                        "count=" + BiomeStyle.values().length);
                WorkplaceSpec libSpec = MneraDataLoader.workplaceCatalog()
                        .getByProfessionId("minecraft:librarian").orElseThrow();
                boolean jungleSwampBlocksValid = true;
                for (BiomeStyle style : List.of(BiomeStyle.JUNGLE, BiomeStyle.SWAMP)) {
                    StructureBlueprint bp = WorkplaceArchitectureCatalog.getBlueprint(libSpec, WorkplaceSize.SMALL, style);
                    boolean hasWsMarker = bp.spawnMarkers().stream()
                            .anyMatch(m -> m.kind() == SpawnMarker.MarkerKind.WORKSTATION
                                    && "minecraft:librarian".equals(m.hint()));
                    boolean allBlocksExist = bp.placements().stream()
                            .map(p -> {
                                String specStr = p.blockStateSpec();
                                int br = specStr.indexOf('[');
                                return br >= 0 ? specStr.substring(0, br) : specStr;
                            })
                            .filter(id -> !"minecraft:air".equals(id))
                            .allMatch(MneraNative::blockExists);
                    if (!hasWsMarker || !allBlocksExist) {
                        jungleSwampBlocksValid = false;
                    }
                }
                checks.check("biome.jungle_swamp_workplace_blueprints_valid", jungleSwampBlocksValid,
                        "JUNGLE & SWAMP blueprint blocks & WORKSTATION markers verified");

                for (String b : List.of(
                        "mnera:primitive_mint_machine", "mnera:mint_machine", "mnera:atm_machine", "mnera:cooperation_hub")) {
                    checks.check("reg.block." + b, MneraQaChecks.hasBlock(b));
                    checks.check("reg.be." + b, MneraQaChecks.hasBlockEntity(b));
                }
                for (String beacon : List.of("mnera:construction_beacon", "mnera:relocation_beacon")) {
                    checks.check("reg.block." + beacon, MneraQaChecks.hasBlock(beacon));
                    checks.check("reg.item." + beacon, MneraQaChecks.hasItem(beacon));
                }
                for (String it : List.of(
                        "mnera:primitive_mint_machine", "mnera:mint_machine", "mnera:atm_machine",
                        "mnera:cooperation_hub", "mnera:comm_terminal",
                        "mnera:coin_1", "mnera:coin_5", "mnera:coin_10", "mnera:coin_20", "mnera:coin_50",
                        "mnera:coin_100", "mnera:coin_200", "mnera:coin_500", "mnera:coin_1000")) {
                    checks.check("reg.item." + it, MneraQaChecks.hasItem(it));
                }
                for (String m : List.of(
                        "mnera:primitive_mint_machine", "mnera:mint_machine", "mnera:atm_machine",
                        "mnera:cooperation_hub", "mnera:comm_terminal", "mnera:construction_beacon", "mnera:mayor_negotiation")) {
                    checks.check("reg.menu." + m, MneraQaChecks.hasMenu(m));
                }

                Set<String> recipes = MneraQaPlatform.allRecipeIds(server);
                for (String r : List.of(
                        "mnera:primitive_mint_machine", "mnera:mint_machine_standalone",
                        "mnera:atm_machine", "mnera:comm_terminal",
                        "mnera:construction_beacon", "mnera:relocation_beacon")) {
                    checks.check("recipe.present." + r, recipes.contains(r), "in RecipeManager");
                }
                checks.check("recipe.absent.mnera:mint_machine_mhera",
                        !recipes.contains("mnera:mint_machine_mhera"),
                        "IC2 conditional recipe skipped standalone");

                checks.check("cmd.mnera_status", MneraQaPlatform.executeCommand(server, "mnera status") >= 1);
                checks.check("cmd.mnera_cpi", MneraQaPlatform.executeCommand(server, "mnera cpi") >= 1);
                checks.check("cmd.mnera_season", MneraQaPlatform.executeCommand(server, "mnera season") >= 1);

                playerA = MneraQaPlatform.createFakePlayer(level, PLAYER_A_UUID, "TycoonAlice");
                playerB = MneraQaPlatform.createFakePlayer(level, PLAYER_B_UUID, "TycoonBob");

                var terminalProbe = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                checks.check("terminal.shared_charge_budget",
                        MneraQaPlatform.terminalReceive(terminalProbe, 999, true) == 512
                                && CommTerminalItem.getEnergyFe(terminalProbe) == 0
                                && CommTerminalItem.chargeFe(terminalProbe, 123) == 123
                                && MneraQaPlatform.terminalReceive(terminalProbe, 999, false) == 389
                                && CommTerminalItem.chargeFe(terminalProbe, 1) == 0
                                && CommTerminalItem.getEnergyFe(terminalProbe) == 512);
                // 1. Place Primitive Minting Machine (fuel-fired, NO FE capability, 1x..100x Vanilla at 1.5x)
                level.setBlockAndUpdate(primMintPos, MneraRegistries.PRIMITIVE_MINT_MACHINE_BLOCK.get().defaultBlockState());
                PrimitiveMintMachineBlockEntity primMint =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(primMintPos);
                checks.check("primitive_mint.be_created", primMint != null);
                int primFe = MneraQaPlatform.injectFeIntoBlock(level, primMintPos, 400);
                checks.check("primitive_mint.no_fe_capability", primFe < 0, "feResult=" + primFe);
                primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 4));
                primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.COPPER_INGOT, 1));

                // 2. Place Pure-Electric Industrial Minting Machine (rejects coal/redstone in slot 3!)
                level.setBlockAndUpdate(mintPos, MneraRegistries.MINT_MACHINE_BLOCK.get().defaultBlockState());
                MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(mintPos);
                checks.check("mint.be_created", mint != null);
                checks.check("mint.rejects_solid_fuel_slot3",
                        !mint.canPlaceItem(MintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL))
                                && !mint.canPlaceItem(MintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.REDSTONE)),
                        "coal & redstone rejected in battery slot");
                // Briefly force coal into slot 3 for 5 ticks to prove coal burns 0 FE on pure-electric Mint
                mint.setItem(MintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 4));
                mint.setItem(MintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.COPPER_INGOT, 1));
                mint.setItem(MintMachineBlockEntity.SLOT_TERMINAL, new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get()));

                stage = 1;
                stageStartTick = ticks;
            }
            case 1 -> {
                // Stage 1: Verify pure-electric Mint burns 0 FE from coal, then power it via FE alongside Primitive Mint!
                PrimitiveMintMachineBlockEntity primMint =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(primMintPos);
                MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(mintPos);
                BlockState primState = level.getBlockState(primMintPos);
                if (primState.hasProperty(PrimitiveMintMachineBlock.ACTIVE)
                        && primState.getValue(PrimitiveMintMachineBlock.ACTIVE)) {
                    primMintSawActive = true;
                }
                BlockState state = level.getBlockState(mintPos);
                if (state.hasProperty(MintMachineBlock.ACTIVE) && state.getValue(MintMachineBlock.ACTIVE)) {
                    mintSawActive = true;
                }

                if (!mintCoalChecked) {
                    if (ticks - stageStartTick >= 5) {
                        checks.check("mint.coal_produces_zero_eu",
                                mint.storedFe() == 0.0 && mint.progress() == 0,
                                "fe=" + mint.storedFe() + ", prog=" + mint.progress());
                        mint.setItem(MintMachineBlockEntity.SLOT_FUEL, ItemStack.EMPTY);
                        int feAccepted = MneraQaPlatform.injectFeIntoBlock(level, mintPos, 400);
                        checks.check("mint.fe_capability_accepts", feAccepted > 0, "acceptedFe=" + feAccepted);
                        mintCoalChecked = true;
                    }
                    return;
                }

                // Feed 128 FE/t into pure-electric Industrial Minting Machine
                MneraQaPlatform.injectFeIntoBlock(level, mintPos, 128);

                ItemStack primOut = primMint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT);
                ItemStack out = mint.getItem(MintMachineBlockEntity.SLOT_OUTPUT);
                if (!primOut.isEmpty() && !out.isEmpty()) {
                    checks.check("primitive_mint.active_blockstate_seen", primMintSawActive);
                    checks.check("primitive_mint.duration_1_5x", primMint.maxProgress() == 90,
                            "maxProgress=" + primMint.maxProgress());
                    checks.check("primitive_mint.coal_burned", primMint.burnTimeRemaining() > 0,
                            "burnRem=" + primMint.burnTimeRemaining());
                    checks.check("primitive_mint.coin1_output",
                            "mnera:coin_1".equals(MneraNative.itemId(primOut)) && primOut.getCount() == 2,
                            "out=" + MneraNative.itemId(primOut) + " x" + primOut.getCount());

                    checks.check("mint.active_blockstate_seen", mintSawActive);
                    checks.check("mint.standalone_coin1_output",
                            "mnera:coin_1".equals(MneraNative.itemId(out)) && out.getCount() == 2,
                            "out=" + MneraNative.itemId(out) + " x" + out.getCount());
                    checks.check("mint.money_supply_injected",
                            MneraWorldManager.getData(level).economy().totalMintedNet() >= 4L,
                            "mintedNet=" + MneraWorldManager.getData(level).economy().totalMintedNet());
                    ItemStack term = mint.getItem(MintMachineBlockEntity.SLOT_TERMINAL);
                    checks.check("mint.terminal_charged_pure_electric",
                            CommTerminalItem.getEnergyFe(term) > 0,
                            "terminalEu=" + CommTerminalItem.getEnergyFe(term));

                    // Stage 2: Primitive Mint runs Vanilla 100x (2x Gold + Emerald, 210 ticks) while
                    // Industrial Mint runs 1000x (Netherite + Diamond, 240 ticks) via FE!
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT, ItemStack.EMPTY);
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.GOLD_INGOT, 2));
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_1, new ItemStack(Items.EMERALD, 1));

                    mint.setItem(MintMachineBlockEntity.SLOT_OUTPUT, ItemStack.EMPTY);
                    mint.setItem(MintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.NETHERITE_INGOT, 1));
                    mint.setItem(MintMachineBlockEntity.SLOT_INPUT_1, new ItemStack(Items.DIAMOND, 1));
                    stage = 2;
                    stageStartTick = ticks;
                } else if (ticks - stageStartTick > 250) {
                    throw new AssertionError("Stage 1 minting timed out; primOut=" + primOut
                            + " primProg=" + primMint.progress() + " burn=" + primMint.burnTimeRemaining()
                            + "; mintOut=" + out + " fe=" + mint.storedFe() + " prog=" + mint.progress());
                }
            }
            case 2 -> {
                // Stage 2: Feed FE to Industrial Mint until both Primitive 100x & Industrial 1000x finish!
                MneraQaPlatform.injectFeIntoBlock(level, mintPos, 128);
                PrimitiveMintMachineBlockEntity primMint =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(primMintPos);
                MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(mintPos);
                ItemStack primOut = primMint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT);
                ItemStack out = mint.getItem(MintMachineBlockEntity.SLOT_OUTPUT);
                if (!primOut.isEmpty() && !out.isEmpty()) {
                    checks.check("primitive_mint.coin100_vanilla_allowed",
                            "mnera:coin_100".equals(MneraNative.itemId(primOut)) && primOut.getCount() == 1
                                    && primMint.maxProgress() == 210,
                            "out=" + MneraNative.itemId(primOut) + " x" + primOut.getCount()
                                    + ", maxProgress=" + primMint.maxProgress());
                    checks.check("mint.coin_1000_dual_input",
                            "mnera:coin_1000".equals(MneraNative.itemId(out)) && out.getCount() == 1,
                            "out=" + MneraNative.itemId(out) + " x" + out.getCount());
                    checks.check("mint.coin_1000_injected_supply",
                            MneraWorldManager.getData(level).economy().totalMintedNet() >= 1104L,
                            "mintedNet=" + MneraWorldManager.getData(level).economy().totalMintedNet());

                    // Load high-tier 200x (Diamond + 2x Gold) into Primitive Mint -> MUST BLOCK!
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT, ItemStack.EMPTY);
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.DIAMOND, 1));
                    primMint.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_1, new ItemStack(Items.GOLD_INGOT, 2));

                    // Setup ATM + test personal/company accounts, deposit, withdraw, transfer, and terminal charging
                    level.setBlockAndUpdate(atmPos, MneraRegistries.ATM_MACHINE_BLOCK.get().defaultBlockState());
                    AtmMachineBlockEntity atm = (AtmMachineBlockEntity) level.getBlockEntity(atmPos);
                    checks.check("atm.be_created", atm != null);
                    playerA.setPos(atmPos.getX() + 1.0, atmPos.getY(), atmPos.getZ());
                    playerB.setPos(atmPos.getX() + 1.0, atmPos.getY(), atmPos.getZ() + 1.0);

                    MoneteraSavedData data = MneraWorldManager.getData(level);
                    BankAccountManager bank = data.bank();

                    // Deposit 1x coin_1000 into Alice's personal account via live ATM action handler (open ATM menu first)
                    playerA.containerMenu = new AtmMachineMenu(
                            10, playerA.getInventory(), atm, new SimpleContainerData(AtmMachineBlockEntity.DATA_COUNT)
                    );
                    playerB.containerMenu = new AtmMachineMenu(
                            11, playerB.getInventory(), atm, new SimpleContainerData(AtmMachineBlockEntity.DATA_COUNT)
                    );
                    atm.setItem(AtmMachineBlockEntity.SLOT_DEPOSIT, new ItemStack(MneraRegistries.COIN_1000.get(), 1));
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "DEPOSIT_SLOT", "{}"));
                    checks.check("atm.personal_deposit",
                            bank.getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance() == 1000L,
                            "aliceBal=" + bank.getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance());

                    checkCash(level, atm, bank);
                    checkSavedData(level);

                    // Create Guild/Company account via ATM action
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "CREATE_COMPANY", "{\"name\":\"IronGuild\"}"));
                    List<BankAccountManager.CompanyAccount> cos = bank.getCompaniesForPlayer(PLAYER_A_UUID);
                    checks.check("atm.company_created", cos.size() == 1 && "IronGuild".equals(cos.get(0).name()),
                            "companies=" + cos.size());
                    BankAccountManager.CompanyAccount guild = cos.get(0);
                    this.companyId = guild.companyId();

                    // Bob joins IronGuild via invite code
                    MneraWorldManager.handleActionPayload(playerB, level,
                            new MneraActionPayload("ATM", atmPos, "JOIN_COMPANY",
                                    "{\"code\":\"" + guild.inviteCode() + "\"}"));
                    checks.check("atm.company_member_joined",
                            bank.getCompany(companyId).orElseThrow().memberUuids().contains(PLAYER_B_UUID));

                    // Switch Alice back to personal, transfer 300 IC to IronGuild, transfer 150 IC to Bob
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "SWITCH_ACCOUNT", "{\"companyId\":\"\"}"));
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "TRANSFER",
                                    "{\"recipient\":\"IronGuild\",\"amount\":300}"));
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "TRANSFER",
                                    "{\"recipient\":\"TycoonBob\",\"amount\":150}"));

                    checks.check("atm.transfer_balances_exact",
                            bank.getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance() == 550L
                                    && bank.getCompany(companyId).orElseThrow().balance() == 300L
                                    && bank.getOrCreatePersonal(PLAYER_B_UUID, "TycoonBob").balance() == 150L,
                            "alice=550, guild=300, bob=150");

                    // Greedy withdraw 75 IC from Alice personal (50 + 20 + 5)
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("ATM", atmPos, "WITHDRAW_AMOUNT", "{\"amount\":75}"));
                    checks.check("atm.withdraw_balance_updated",
                            bank.getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance() == 475L);

                    // ATM vanilla fuel terminal charging (MUST STILL WORK standalone!)
                    atm.setItem(AtmMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 2));
                    atm.setItem(AtmMachineBlockEntity.SLOT_TERMINAL, new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get()));

                    stage = 3;
                    stageStartTick = ticks;
                } else if (ticks - stageStartTick > 500) {
                    throw new AssertionError("Stage 2 timed out; primOut=" + primOut + " primProg=" + primMint.progress()
                            + "; mintOut=" + out + " fe=" + mint.storedFe() + " prog=" + mint.progress());
                }
            }
            case 3 -> {
                // Stage 3: Wait 15 ticks for ATM terminal charge + Primitive Mint high-tier block, then Bell/Mayor/Hub!
                if (ticks - stageStartTick < 15) {
                    return;
                }
                PrimitiveMintMachineBlockEntity primMint =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(primMintPos);
                checks.check("primitive_mint.blocks_high_tier_200x",
                        primMint.isBlockedByIndustrialTier()
                                && primMint.progress() == 0
                                && primMint.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT).isEmpty(),
                        "blocked=" + primMint.isBlockedByIndustrialTier() + ", prog=" + primMint.progress());
                AtmMachineBlockEntity atm = (AtmMachineBlockEntity) level.getBlockEntity(atmPos);
                checks.check("atm.terminal_charged_vanilla_fuel",
                        CommTerminalItem.getEnergyFe(atm.getItem(AtmMachineBlockEntity.SLOT_TERMINAL)) > 0,
                        "fe=" + CommTerminalItem.getEnergyFe(atm.getItem(AtmMachineBlockEntity.SLOT_TERMINAL)));

                // Place Bell at ODD coordinate (21, surfaceY, 21) relative to player at (20, surfaceY, 20)
                level.setBlockAndUpdate(bellPos, Blocks.BELL.defaultBlockState());

                // Verify findNearbyBell discovers bells at odd coordinate offsets!
                Method findBell = MneraWorldManager.class.getDeclaredMethod(
                        "findNearbyBell", ServerLevel.class, BlockPos.class, int.class
                );
                findBell.setAccessible(true);
                BlockPos discoveredBell = (BlockPos) findBell.invoke(null, level, new BlockPos(20, surfaceY, 20), 32);
                checks.check("village.bell_discovery_odd_coords",
                        bellPos.equals(discoveredBell),
                        "expected=" + bellPos + ", found=" + discoveredBell);

                // Create village record around Bell and test 1-villager rule vs 2+ villager rule
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = new VillageRecord(
                        UUID.randomUUID(),
                        MneraNative.dimensionId(level),
                        "QaPlainsville",
                        new BlockPos3i(bellPos.getX(), bellPos.getY(), bellPos.getZ()),
                        BiomeStyle.PLAINS
                );
                this.villageId = village.getVillageId();
                data.putVillage(village);

                Method evalMayor = MneraWorldManager.class.getDeclaredMethod(
                        "evaluateVillageMayorAndPop",
                        ServerLevel.class, MoneteraSavedData.class, VillageRecord.class, BlockPos.class, long.class
                );
                evalMayor.setAccessible(true);

                // A. 1 Villager -> MUST NOT elect Mayor!
                Entity v1 = MneraQaPlatform.spawnAdultVillager(level, bellPos.getX() + 2.5, surfaceY, bellPos.getZ() + 0.5);
                evalMayor.invoke(null, level, data, village, bellPos, level.getGameTime());
                checks.check("mayor.no_election_with_1_villager",
                        village.getMayorState().getMayorEntityUuid() == null
                                && !MneraNbt.getBoolean(v1.getPersistentData(), MneraConstants.TAG_MAYOR, false),
                        "pop=" + village.getPopulation() + ", mayor=" + village.getMayorState().getMayorEntityUuid());

                // B. 3 Villagers -> MUST elect Mayor!
                Entity v2 = MneraQaPlatform.spawnAdultVillager(level, bellPos.getX() + 3.5, surfaceY, bellPos.getZ() + 0.5);
                Entity v3 = MneraQaPlatform.spawnAdultVillager(level, bellPos.getX() + 4.5, surfaceY, bellPos.getZ() + 0.5);
                evalMayor.invoke(null, level, data, village, bellPos, level.getGameTime());
                UUID firstMayorUuid = village.getMayorState().getMayorEntityUuid();
                checks.check("mayor.elected_with_2plus_villagers",
                        firstMayorUuid != null && village.getPopulation() == 3,
                        "mayor=" + firstMayorUuid + ", pop=" + village.getPopulation());
                Entity firstMayor = List.of(v1, v2, v3).stream()
                        .filter(e -> e.getUUID().equals(firstMayorUuid)).findFirst().orElseThrow();
                checks.check("mayor.persistent_tag_and_custom_name",
                        MneraNbt.getBoolean(firstMayor.getPersistentData(), MneraConstants.TAG_MAYOR, false)
                                && firstMayor.hasCustomName());

                // C. Mayor death -> MUST immediately elect a different living villager!
                MneraQaPlatform.killEntity(level, firstMayor);
                UUID secondMayorUuid = village.getMayorState().getMayorEntityUuid();
                checks.check("mayor.death_triggers_reelection",
                        secondMayorUuid != null && !secondMayorUuid.equals(firstMayorUuid),
                        "old=" + firstMayorUuid + ", new=" + secondMayorUuid);

                // C2. Nitwit Disqualification Regression (separate Bell >96 blocks away at x=140)
                BlockPos nitwitBellPos = new BlockPos(140, surfaceY, 21);
                level.setBlockAndUpdate(nitwitBellPos, Blocks.BELL.defaultBlockState());
                VillageRecord nitwitVillage = new VillageRecord(
                        UUID.randomUUID(),
                        MneraNative.dimensionId(level),
                        "NitwitTestHamlet",
                        new BlockPos3i(nitwitBellPos.getX(), nitwitBellPos.getY(), nitwitBellPos.getZ()),
                        BiomeStyle.PLAINS
                );
                data.putVillage(nitwitVillage);
                Entity nitwit1 = MneraQaPlatform.spawnAdultNitwitVillager(
                        level, nitwitBellPos.getX() + 2.5, surfaceY, nitwitBellPos.getZ() + 0.5, 500);
                Entity nitwit2 = MneraQaPlatform.spawnAdultNitwitVillager(
                        level, nitwitBellPos.getX() + 3.5, surfaceY, nitwitBellPos.getZ() + 0.5, 300);
                evalMayor.invoke(null, level, data, nitwitVillage, nitwitBellPos, level.getGameTime());
                checks.check("nitwit.no_mayor_with_two_nitwits",
                        nitwitVillage.getMayorState().getMayorEntityUuid() == null
                                && !MneraNbt.getBoolean(nitwit1.getPersistentData(), MneraConstants.TAG_MAYOR, false)
                                && !MneraNbt.getBoolean(nitwit2.getPersistentData(), MneraConstants.TAG_MAYOR, false),
                        "mayor=" + nitwitVillage.getMayorState().getMayorEntityUuid());

                // Simulate legacy save with Nitwit tagged as Mayor + add 1 non-nitwit adult -> MUST disqualify & strip Nitwit!
                nitwit1.getPersistentData().putBoolean(MneraConstants.TAG_MAYOR, true);
                nitwit1.getPersistentData().putString(MneraConstants.TAG_MAYOR_VILLAGE_ID, nitwitVillage.getVillageId().toString());
                nitwit1.setCustomName(Component.literal("[Mayor] LegacyNitwit"));
                nitwit1.setGlowingTag(true);
                nitwitVillage.getMayorState().setMayorEntityUuid(nitwit1.getUUID());
                Entity nonNitwit = MneraQaPlatform.spawnAdultVillager(
                        level, nitwitBellPos.getX() - 2.5, surfaceY, nitwitBellPos.getZ() + 0.5);
                evalMayor.invoke(null, level, data, nitwitVillage, nitwitBellPos, level.getGameTime());
                checks.check("nitwit.legacy_nitwit_disqualified_and_stripped",
                        nonNitwit.getUUID().equals(nitwitVillage.getMayorState().getMayorEntityUuid())
                                && !MneraNbt.getBoolean(nitwit1.getPersistentData(), MneraConstants.TAG_MAYOR, false)
                                && !nitwit1.hasCustomName()
                                && !nitwit1.hasGlowingTag()
                                && MneraNbt.getBoolean(nonNitwit.getPersistentData(), MneraConstants.TAG_MAYOR, false),
                        "newMayor=" + nitwitVillage.getMayorState().getMayorEntityUuid()
                                + ", expected=" + nonNitwit.getUUID());

                // C3. Mayor Negotiation Hold (stop + face + tradingPlayer) & Plaza Tether (MEETING_POINT + return nav)
                Entity liveMayor = List.of(v1, v2, v3).stream()
                        .filter(e -> e.isAlive() && e.getUUID().equals(secondMayorUuid)).findFirst().orElseThrow();
                MneraQaPlatform.setVillagerAiEnabled(liveMayor, true);
                MneraQaPlatform.moveEntityTo(liveMayor, bellPos.getX() + 1.5, surfaceY, bellPos.getZ() + 1.5, 0.0F);
                liveMayor.setDeltaMovement(0.35, 0.0, 0.25);
                playerA.setPos(bellPos.getX() + 5.5, surfaceY, bellPos.getZ() + 1.5);
                MayorNegotiationMenu negMenu = new MayorNegotiationMenu(
                        1, playerA.getInventory(), villageId, bellPos, liveMayor.getUUID()
                );
                playerA.containerMenu = negMenu;
                MneraWorldManager.startMayorNegotiation(playerA, level, liveMayor);
                double expectedYaw = Math.toDegrees(Math.atan2(
                        playerA.getZ() - liveMayor.getZ(), playerA.getX() - liveMayor.getX())) - 90.0;
                float yawDiff = Math.abs(Mth.wrapDegrees(liveMayor.getYRot() - (float) expectedYaw));
                Vec3 mayorVel = liveMayor.getDeltaMovement();
                checks.check("mayor.negotiation_holds_trading_player",
                        MneraQaPlatform.villagerTradingPlayer(liveMayor) == playerA,
                        "tradingPlayer=" + MneraQaPlatform.villagerTradingPlayer(liveMayor));
                checks.check("mayor.negotiation_halts_motion_and_nav",
                        MneraQaPlatform.villagerNavigationDone(liveMayor)
                                && Math.abs(mayorVel.x) < 1.0E-4 && Math.abs(mayorVel.z) < 1.0E-4,
                        "navDone=" + MneraQaPlatform.villagerNavigationDone(liveMayor) + ", vel=" + mayorVel);
                checks.check("mayor.negotiation_faces_player", yawDiff < 5.0F,
                        "yaw=" + liveMayor.getYRot() + ", expected=" + expectedYaw + ", diff=" + yawDiff);
                negMenu.removed(playerA);
                playerA.containerMenu = playerA.inventoryMenu;
                checks.check("mayor.negotiation_close_releases_trading_player",
                        MneraQaPlatform.villagerTradingPlayer(liveMayor) == null);

                // Plaza tether: move non-negotiating Mayor >18 blocks away during daytime -> MEETING_POINT + return nav!
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), "time set 5500");
                MneraQaPlatform.moveEntityTo(liveMayor, bellPos.getX() + 20.5, surfaceY, bellPos.getZ() + 0.5, 0.0F);
                liveMayor.setOnGround(true);
                MneraNative.anchorMayorToPlaza(level, liveMayor, bellPos);
                BlockPos meetingPos = MneraQaPlatform.villagerMeetingPoint(liveMayor);
                checks.check("mayor.plaza_meeting_point_set",
                        bellPos.equals(meetingPos),
                        "expected=" + bellPos + ", meetingPoint=" + meetingPos);
                checks.check("mayor.plaza_tether_navigates_back",
                        MneraQaPlatform.villagerHasNavPath(liveMayor),
                        "hasNavPath=" + MneraQaPlatform.villagerHasNavPath(liveMayor)
                                + ", onGround=" + liveMayor.onGround()
                                + ", isDay=" + MneraNative.isDaytime(level));
                MneraQaPlatform.moveEntityTo(liveMayor, bellPos.getX() + 2.5, surfaceY, bellPos.getZ() + 0.5, 0.0F);
                MneraQaPlatform.setVillagerAiEnabled(liveMayor, false);

                // Spawn 2 more villagers so village reaches 4 villagers (for Lv 2 upgrade test later)
                Entity nonMayor = List.of(v1, v2, v3).stream()
                        .filter(e -> e.isAlive() && !e.getUUID().equals(secondMayorUuid)).findFirst().orElseThrow();
                MneraQaPlatform.spawnAdultVillager(level, bellPos.getX() - 2.5, surfaceY, bellPos.getZ() + 0.5);
                MneraQaPlatform.spawnAdultVillager(level, bellPos.getX() - 3.5, surfaceY, bellPos.getZ() + 0.5);
                evalMayor.invoke(null, level, data, village, bellPos, level.getGameTime());

                // D. Partnership negotiation -> replaces Bell with blast-proof cooperation_hub!
                playerA.setPos(bellPos.getX() + 1.0, surfaceY, bellPos.getZ());
                playerA.getInventory().add(new ItemStack(Items.OAK_LOG, 32));
                playerA.getInventory().add(new ItemStack(Items.IRON_INGOT, 16));
                playerA.getInventory().add(new ItemStack(Items.BREAD, 32));
                // Re-open MayorNegotiationMenu before SIGN_PARTNERSHIP (server validates active menu + proximity)
                MayorNegotiationMenu signMenu = new MayorNegotiationMenu(
                        2, playerA.getInventory(), villageId, bellPos, liveMayor.getUUID()
                );
                playerA.containerMenu = signMenu;
                MneraWorldManager.startMayorNegotiation(playerA, level, liveMayor);
                // Alice has 475 IC in personal bank account (covers 100 IC startup cost)
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("MAYOR", bellPos, "SIGN_PARTNERSHIP",
                                "{\"villageId\":\"" + villageId + "\"}"));

                BlockState hubState = level.getBlockState(bellPos);
                checks.check("partnership.bell_replaced_with_hub",
                        hubState.is(MneraRegistries.COOPERATION_HUB_BLOCK.get()),
                        "block=" + MneraNative.blockId(hubState));
                checks.check("partnership.hub_blast_proof_and_unbreakable",
                        hubState.getDestroySpeed(level, bellPos) < 0.0F
                                && hubState.getBlock().getExplosionResistance() >= 3_600_000.0F,
                        "hardness=" + hubState.getDestroySpeed(level, bellPos)
                                + ", blastRes=" + hubState.getBlock().getExplosionResistance());
                long expectedStartBal = Math.max(
                        MneraDataLoader.config().negotiationCostUc(),
                        MneraDataLoader.config().initialVillageWorkingCapital()
                );
                checks.check("partnership.village_partnered_and_orders_generated",
                        village.isPartnered() && village.getVillageBalance() == expectedStartBal && !village.getActiveOrders().isEmpty(),
                        "partnered=" + village.isPartnered() + ", bal=" + village.getVillageBalance()
                                + " (expected=" + expectedStartBal + "), orders=" + village.getActiveOrders().size());

                var existing = List.copyOf(village.getActiveOrders());
                ItemStack wornTool = new ItemStack(Items.IRON_PICKAXE);
                wornTool.setDamageValue(3);
                village.getStorage().setSlotRaw(499, MneraNative.toSlotStack(wornTool, level.registryAccess()));
                village.addOrder(new VillageTradeOrder("tool", OrderSide.VILLAGE_BUYS, "minecraft:iron_pickaxe",
                        "", "", 1, 0, 1L, 0L, 168000L, false, false));
                var delivery = data.peripheralApi().executeVillageOrder(PLAYER_A_UUID, villageId, "tool", 1, level.getGameTime());
                checks.check("projects.peripheral_rejects_worn_tool", !delivery.success()
                        && village.getStorage().getSlot(499).isPresent() && village.getVillageBalance() == expectedStartBal);
                village.setActiveOrders(existing);
                village.getStorage().setSlotRaw(499, null);

                // E. Normal villagers blocked from vanilla emerald trading inside partnered village!
                boolean tradeBlocked = MneraQaPlatform.fireVillagerInteract(level, playerA, nonMayor);
                checks.check("partnership.normal_villager_emerald_trade_blocked", tradeBlocked);

                // F. Survival player breaking Cooperation Hub is canceled!
                boolean breakBlocked = MneraQaPlatform.fireSurvivalBreakBlock(level, playerA, bellPos);
                checks.check("partnership.hub_survival_break_blocked", breakBlocked);

                // G. Real ServerPlayerGameMode.useItemOn Sneak+Right-Click binds & unbinds CommTerminal (even with offhand item!)
                ItemStack qaTerm = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                CommTerminalItem.setEnergyFe(qaTerm, 5_000);
                playerA.setItemInHand(InteractionHand.MAIN_HAND, qaTerm);
                playerA.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BREAD, 1));
                playerA.setShiftKeyDown(true);
                BlockHitResult hubHit = new BlockHitResult(
                        Vec3.atCenterOf(bellPos), Direction.NORTH, bellPos, false
                );
                InteractionResult bindRes = playerA.gameMode.useItemOn(
                        playerA, level, qaTerm, InteractionHand.MAIN_HAND, hubHit
                );
                boolean boundOk = bindRes != InteractionResult.PASS
                        && bindRes != InteractionResult.FAIL
                        && CommTerminalItem.getBoundVillages(qaTerm).containsKey(villageId)
                        && CommTerminalItem.getEnergyFe(qaTerm) == 5_000;
                checks.check("partnership.terminal_sneak_bind_via_useItemOn", boundOk,
                        "res=" + bindRes + ", bound=" + CommTerminalItem.getBoundVillages(qaTerm).size()
                                + ", fe=" + CommTerminalItem.getEnergyFe(qaTerm));
                InteractionResult unbindRes = playerA.gameMode.useItemOn(
                        playerA, level, qaTerm, InteractionHand.MAIN_HAND, hubHit
                );
                boolean unboundOk = unbindRes != InteractionResult.PASS
                        && unbindRes != InteractionResult.FAIL
                        && !CommTerminalItem.getBoundVillages(qaTerm).containsKey(villageId);
                checks.check("partnership.terminal_sneak_unbind_via_useItemOn", unboundOk,
                        "res=" + unbindRes + ", bound=" + CommTerminalItem.getBoundVillages(qaTerm).size());
                playerA.setShiftKeyDown(false);
                playerA.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                playerA.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

                // Stage 4: Test 1000-slot Inbound/Outbound pipe isolation, Sell->Outbound extract, Buy Auto-Fulfill
                MneraQaPlatform.verifyHubCapabilityIsolation(level, bellPos, checks);

                // Execute a Village Sell Order -> item lands in Outbound 500..999 -> external extract succeeds!
                CooperationHubBlockEntity liveHub = (CooperationHubBlockEntity) level.getBlockEntity(bellPos);
                playerA.containerMenu = new CooperationHubMenu(20, playerA.getInventory(), liveHub);
                checkTagDeliveries(level, data, village);
                ProjectPicker picker = new ProjectPicker();
                picker.togglePicker();
                picker.sync(village.projects().snapshot(village, true, MneraDataLoader.config()));
                checks.check("projects.ten_each", picker.rows(true).size() == 10 && picker.rows(false).size() == 10);
                var sellCandidate = village.projects().offers().stream().filter(o -> !o.buying()
                        && village.getActiveOrders().stream().noneMatch(a -> a.itemId().equals(o.itemId())))
                        .findFirst().orElseThrow();
                picker.click(sellCandidate.id());
                String sign = picker.click(sellCandidate.id());
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "SELECT_PROJECT", JsonLite.toJson(Map.of("request", sign))));
                checks.check("projects.hub_signed", village.getActiveOrders().size() == 6);
                VillageTradeOrder sellOrder = village.getActiveOrders().stream()
                        .filter(o -> VillageProjects.isLongTerm(o.orderId()))
                        .filter(o -> o.side() == OrderSide.VILLAGE_SELLS && !o.isCompleted())
                        .findFirst().orElseThrow(() -> new AssertionError("No Lv 1 VILLAGE_SELLS order generated"));
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "BUY_ORDER",
                                "{\"orderId\":\"" + sellOrder.orderId() + "\",\"qty\":1,\"cashMode\":false}"));
                int outSlotFound = -1;
                for (int s = CooperationHubStorage.OUTBOUND_START; s < CooperationHubStorage.OUTBOUND_END_EXCLUSIVE; s++) {
                    if (village.getStorage().getSlot(s).isPresent()) {
                        outSlotFound = s;
                        break;
                    }
                }
                checks.check("hub.sell_order_lands_in_outbound", outSlotFound >= 500, "slot=" + outSlotFound);
                ItemStack extractedOut = MneraQaPlatform.extractFromHubOutboundSlot(level, bellPos, outSlotFound, 1);
                checks.check("hub.cap.outbound_extract_ok", !extractedOut.isEmpty(), "extracted=" + extractedOut);

                // Test Buy-Order Delivery & Accurate Village-Funds / Missing-Goods Error Messages!
                ItemStack signingTerminal = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                CommTerminalItem.setEnergyFe(signingTerminal, 5_000);
                CommTerminalItem.toggleBindVillage(signingTerminal, villageId, village.getVillageName());
                playerA.setItemInHand(InteractionHand.MAIN_HAND, signingTerminal);
                playerA.containerMenu = new CommTerminalMenu(25, playerA.getInventory(), false);
                picker.sync(village.projects().snapshot(village, true, MneraDataLoader.config()));
                var buyCandidate = village.projects().offers().stream().filter(o -> o.buying()
                        && village.getActiveOrders().stream().noneMatch(a -> a.itemId().equals(o.itemId())))
                        .findFirst().orElseThrow();
                picker.click(buyCandidate.id());
                String remoteSign = picker.click(buyCandidate.id());
                MneraWorldManager.handleActionPayload(playerA, level, new MneraActionPayload(
                        "TERMINAL", BlockPos.ZERO, "SELECT_PROJECT", JsonLite.toJson(Map.of("request", remoteSign))));
                checks.check("projects.terminal_signed", village.getActiveOrders().size() == 7
                        && CommTerminalItem.getEnergyFe(signingTerminal) == 5_000);
                VillageTradeOrder buyOrder = village.getActiveOrders().stream()
                        .filter(o -> VillageProjects.isLongTerm(o.orderId()))
                        .filter(o -> o.side() == OrderSide.VILLAGE_BUYS && !o.isCompleted())
                        .findFirst().orElseThrow(() -> new AssertionError("No Lv 1 VILLAGE_BUYS order generated"));
                this.autoFulfillOrderId = buyOrder.orderId();
                village.adjustVillageBalance(500L); // Ensure village has ample liquidity

                // (a) Comm Terminal SELL_ORDER with 0 matching Inbound items while village has plenty of funds ->
                //     MUST fail with status.mnera.terminal.insufficient_goods (NOT village_low_funds) & NOT deduct 50 FE!
                int existingIn = village.getStorage().countInInbound(buyOrder.itemId());
                if (existingIn > 0) {
                    village.getStorage().consumeFromInbound(buyOrder.itemId(), existingIn);
                }
                ItemStack errTerm = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                CommTerminalItem.setEnergyFe(errTerm, 5_000);
                CommTerminalItem.toggleBindVillage(errTerm, villageId, village.getVillageName());
                playerA.setItemInHand(InteractionHand.MAIN_HAND, errTerm);
                playerA.containerMenu = new CommTerminalMenu(21, playerA.getInventory(), false);
                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("TERMINAL", BlockPos.ZERO, "SELL_ORDER",
                                "{\"villageId\":\"" + villageId + "\",\"orderId\":\"" + buyOrder.orderId() + "\",\"qty\":1}"));
                checks.check("order.terminal_missing_goods_exact_key",
                        "status.mnera.terminal.insufficient_goods".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                        "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                checks.check("order.terminal_missing_goods_no_eu_drain",
                        CommTerminalItem.getEnergyFe(errTerm) == 5_000,
                        "fe=" + CommTerminalItem.getEnergyFe(errTerm));
                playerA.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

                // (b) Hub SELL_ORDER when villageBalance < order.unitPrice() ->
                //     MUST fail with status.mnera.hub.village_low_funds_detail & NOT drain player inventory into Inbound!
                playerA.containerMenu = new CooperationHubMenu(22, playerA.getInventory(), liveHub);
                long savedVillageBal = village.getVillageBalance();
                village.adjustVillageBalance(-savedVillageBal);
                playerA.getInventory().clearContent();
                playerA.getInventory().add(MneraNative.stack(buyOrder.itemId(), 4));
                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "SELL_ORDER",
                                "{\"orderId\":\"" + buyOrder.orderId() + "\",\"qty\":2,\"cashMode\":false}"));
                int invCountAfterLowFunds = 0;
                for (int i = 0; i < playerA.getInventory().getContainerSize(); i++) {
                    ItemStack st = playerA.getInventory().getItem(i);
                    if (buyOrder.itemId().equals(MneraNative.itemId(st))) {
                        invCountAfterLowFunds += st.getCount();
                    }
                }
                checks.check("order.hub_low_funds_exact_key",
                        "status.mnera.hub.village_low_funds_detail".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                        "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                checks.check("order.hub_low_funds_preserves_player_inv",
                        invCountAfterLowFunds == 4 && village.getStorage().countInInbound(buyOrder.itemId()) == 0,
                        "invCount=" + invCountAfterLowFunds
                                + ", inboundCount=" + village.getStorage().countInInbound(buyOrder.itemId()));
                village.adjustVillageBalance(savedVillageBal);

                // (c) Hub SELL_ORDER with sufficient village funds succeeds from player inventory!
                long bankBeforeManualSell = data.bank().getActiveBalance(PLAYER_A_UUID);
                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "SELL_ORDER",
                                "{\"orderId\":\"" + buyOrder.orderId() + "\",\"qty\":2,\"cashMode\":false}"));
                VillageTradeOrder afterManualSell = village.findOrder(buyOrder.orderId()).orElseThrow();
                checks.check("order.hub_sell_order_delivers_and_pays",
                        afterManualSell.fulfilledQty() >= 2
                                && data.bank().getActiveBalance(PLAYER_A_UUID) > bankBeforeManualSell
                                && "status.mnera.hub.order_fulfilled".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                        "fulfilled=" + afterManualSell.fulfilledQty()
                                + ", bank=" + bankBeforeManualSell + "->" + data.bank().getActiveBalance(PLAYER_A_UUID)
                                + ", key=" + MneraQaPlatform.lastActionBarKey(playerA));
                playerA.getInventory().clearContent();

                // Test Auto-Fulfill on remaining qty of the Village Buy Order via piped Inbound items
                int preAutoFulfilled = afterManualSell.fulfilledQty();
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "TOGGLE_ORDER_AUTO",
                                "{\"orderId\":\"" + autoFulfillOrderId + "\"}"));
                this.autoFulfillInitialBank = (int) data.bank().getActiveBalance(PLAYER_A_UUID);
                ItemStack deliverStack = MneraNative.stack(buyOrder.itemId(), Math.min(4, Math.max(1, afterManualSell.remainingQty())));
                ItemStack pipeRem = MneraQaPlatform.insertIntoHubInbound(level, bellPos, deliverStack);
                checks.check("hub.auto_fulfill_piped_inbound", pipeRem.isEmpty(),
                        "item=" + buyOrder.itemId() + ", preFulfilled=" + preAutoFulfilled);

                stage = 4;
                stageStartTick = ticks;
            }
            case 4 -> {
                // Stage 4: Wait for Auto-Fulfill tick (40 ticks), then test CPI Inflation/Deflation + Lv 1->2 Upgrade + Expansion setup
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                VillageTradeOrder order = village.findOrder(autoFulfillOrderId).orElse(null);
                if (order != null && data.bank().getActiveBalance(PLAYER_A_UUID) > autoFulfillInitialBank) {
                    long bankAfter = data.bank().getActiveBalance(PLAYER_A_UUID);
                    checks.check("hub.auto_fulfill_executed_and_paid",
                            bankAfter > autoFulfillInitialBank,
                            "fulfilled=" + order.fulfilledQty() + ", bank=" + autoFulfillInitialBank + "->" + bankAfter);

                    // Macro-Economy CPI inflation on minting & deflation on sinks
                    MacroEconomyEngine econ = data.economy();
                    double cpiBase = econ.computeCpi();
                    MneraWorldManager.recordCoinsMinted(level, 25_000L);
                    checks.check("macro.quote_stable_midweek", econ.computeCpi() == cpiBase);
                    econ.advanceDemandCycle(level.getGameTime());
                    double cpiInflated = econ.computeCpi();
                    checks.check("macro.cpi_rises_on_minting",
                            cpiInflated > cpiBase && cpiInflated <= cpiBase * 1.05,
                            String.format("base=%.4f -> inflated=%.4f", cpiBase, cpiInflated));

                    // Village Upgrade Lv 1 -> 2 (requires pop>=4, vol>=400, bal>=150; burns 100 IC sink)
                    village.setPopulation(Math.max(4, village.getPopulation()));
                    village.addTradeVolume(500L);
                    village.adjustVillageBalance(500L);
                    long cycleBeforeUpgrade = village.getLastDemandRefreshTick();
                    List<VillageTradeOrder> ordersBeforeUpgrade = List.copyOf(village.getActiveOrders());
                    long balBeforeUpgrade = village.getVillageBalance();
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("HUB", bellPos, "UPGRADE_VILLAGE", "{}"));
                    checks.check("village.upgrade_lv1_to_lv2",
                            village.getLevel() == 2 && village.getVillageBalance() == balBeforeUpgrade - 100L,
                            "level=" + village.getLevel() + ", bal=" + balBeforeUpgrade + "->" + village.getVillageBalance());

                    checks.check("projects.upgrade_retains_week",
                            village.getLastDemandRefreshTick() == cycleBeforeUpgrade
                                    && village.getActiveOrders().equals(ordersBeforeUpgrade));

                    // Verify deflationary response to heavy money sinks & goods circulation
                    econ.recordMoneySink(24_000L);
                    econ.recordTrade("minecraft:iron_ingot", 400, 10L, true);
                    econ.advanceDemandCycle(level.getGameTime());
                    double cpiAfterDeflation = econ.computeCpi();
                    checks.check("macro.cpi_responds_to_deflation_sinks",
                            cpiAfterDeflation < cpiInflated,
                            String.format("inflated=%.4f -> afterSinks=%.4f", cpiInflated, cpiAfterDeflation));

                    // Stage 5 Setup: Place protected Chest (BlockEntity with Diamond!) and player-placed Road strip
                    level.setBlockAndUpdate(protectedChestPos, Blocks.CHEST.defaultBlockState());
                    ChestBlockEntity chestBe = (ChestBlockEntity) level.getBlockEntity(protectedChestPos);
                    checks.check("expansion.protected_chest_placed", chestBe != null);
                    chestBe.setItem(0, new ItemStack(Items.DIAMOND, 3));
                    data.recordPlayerPlaced(MneraNative.dimensionId(level), protectedChestPos);
                    for (BlockPos rp : protectedRoadPositions) {
                        level.setBlockAndUpdate(rp, Blocks.COBBLESTONE.defaultBlockState());
                        data.recordPlayerPlaced(MneraNative.dimensionId(level), rp);
                    }

                    // Create ExpansionDesire (SMALL_COTTAGE: 5 materials including minecraft:white_wool x3) with autoFulfill=false!
                    ExpansionDesire desire = ExpansionDesire.createDefault(
                            "qa_exp_1", ProjectType.SMALL_COTTAGE, village.getBiomeStyle(), false
                    );
                    village.setActiveExpansion(desire);
                    // Clear any leftover matching items in Inbound & player inventory so partial-delivery assertions are deterministic
                    playerA.getInventory().clearContent();
                    for (String reqId : desire.requiredMaterials().keySet()) {
                        int existing = village.getStorage().countInInbound(reqId);
                        if (existing > 0) {
                            village.getStorage().consumeFromInbound(reqId, existing);
                        }
                    }
                    checks.check("expansion.small_cottage_five_materials",
                            desire.requiredMaterials().size() == 5
                                    && desire.requiredMaterials().getOrDefault("minecraft:white_wool", 0) == 3,
                            "req=" + desire.requiredMaterials());

                    // (a) Deliver only the first 4 materials (leaving minecraft:white_wool 0/3 missing) via Hub DELIVER_EXPANSION ->
                    //     MUST report status.mnera.expansion.delivered_partial and NOT launch construction!
                    for (Map.Entry<String, Integer> req : desire.requiredMaterials().entrySet()) {
                        if (!"minecraft:white_wool".equals(req.getKey())) {
                            village.getStorage().insertExternal(req.getKey(), req.getValue(), "", 64, false);
                        }
                    }
                    MneraQaPlatform.clearActionBarKey(playerA);
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("HUB", bellPos, "DELIVER_EXPANSION", "{}"));
                    ExpansionDesire afterPartial = village.getActiveExpansion();
                    checks.check("expansion.partial_delivery_exact_key",
                            "status.mnera.expansion.delivered_partial".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                    && afterPartial != null
                                    && !afterPartial.allMaterialsDelivered()
                                    && afterPartial.remainingFor("minecraft:white_wool") == 3
                                    && village.getActiveConstructionJob().isEmpty(),
                            "key=" + MneraQaPlatform.lastActionBarKey(playerA)
                                    + ", remaining=" + (afterPartial == null ? "null" : afterPartial.remainingMaterials()));

                    // Clicking Hub DELIVER_EXPANSION again with 0 new items -> MUST report status.mnera.expansion.missing_materials!
                    MneraQaPlatform.clearActionBarKey(playerA);
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("HUB", bellPos, "DELIVER_EXPANSION", "{}"));
                    checks.check("expansion.hub_missing_materials_exact_key",
                            "status.mnera.expansion.missing_materials".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                    && village.getActiveConstructionJob().isEmpty(),
                            "key=" + MneraQaPlatform.lastActionBarKey(playerA));

                    // (b) Comm Terminal DELIVER_EXPANSION while Inbound has 0 white_wool ->
                    //     MUST fail with status.mnera.expansion.missing_materials AND deduct 0 FE!
                    ItemStack expTerm = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                    CommTerminalItem.setEnergyFe(expTerm, 5_000);
                    CommTerminalItem.toggleBindVillage(expTerm, villageId, village.getVillageName());
                    playerA.setItemInHand(InteractionHand.MAIN_HAND, expTerm);
                    playerA.containerMenu = new CommTerminalMenu(23, playerA.getInventory(), false);
                    MneraQaPlatform.clearActionBarKey(playerA);
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("TERMINAL", BlockPos.ZERO, "DELIVER_EXPANSION",
                                    "{\"villageId\":\"" + villageId + "\"}"));
                    checks.check("expansion.terminal_missing_materials_exact_key",
                            "status.mnera.expansion.missing_materials".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                            "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                    checks.check("expansion.terminal_missing_materials_no_eu_drain",
                            CommTerminalItem.getEnergyFe(expTerm) == 5_000,
                            "fe=" + CommTerminalItem.getEnergyFe(expTerm));
                    playerA.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

                    // (c) Deliver the 5th material (minecraft:white_wool x3) while village balance < budget ->
                    //     MUST fail with status.mnera.expansion.low_funds, record all 5 materials delivered, keep autoFulfill=false!
                    playerA.containerMenu = new CooperationHubMenu(
                            24, playerA.getInventory(), (CooperationHubBlockEntity) level.getBlockEntity(bellPos)
                    );
                    long savedExpBal = village.getVillageBalance();
                    village.adjustVillageBalance(-savedExpBal);
                    village.getStorage().insertExternal("minecraft:white_wool", 3, "", 64, false);
                    MneraQaPlatform.clearActionBarKey(playerA);
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("HUB", bellPos, "DELIVER_EXPANSION", "{}"));
                    ExpansionDesire afterAllDelivered = village.getActiveExpansion();
                    checks.check("expansion.low_funds_exact_key",
                            "status.mnera.expansion.low_funds".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                    && afterAllDelivered != null
                                    && afterAllDelivered.allMaterialsDelivered()
                                    && !afterAllDelivered.autoFulfill()
                                    && village.getActiveConstructionJob().isEmpty(),
                            "key=" + MneraQaPlatform.lastActionBarKey(playerA)
                                    + ", allDelivered=" + (afterAllDelivered != null && afterAllDelivered.allMaterialsDelivered())
                                    + ", autoFulfill=" + (afterAllDelivered != null && afterAllDelivered.autoFulfill()));

                    // Comm Terminal DELIVER_EXPANSION while allMaterialsDelivered() && villageBalance < budget ->
                    //     MUST fail with status.mnera.expansion.low_funds AND deduct 0 FE!
                    playerA.setItemInHand(InteractionHand.MAIN_HAND, expTerm);
                    playerA.containerMenu = new CommTerminalMenu(25, playerA.getInventory(), false);
                    MneraQaPlatform.clearActionBarKey(playerA);
                    MneraWorldManager.handleActionPayload(playerA, level,
                            new MneraActionPayload("TERMINAL", BlockPos.ZERO, "DELIVER_EXPANSION",
                                    "{\"villageId\":\"" + villageId + "\"}"));
                    checks.check("expansion.terminal_low_funds_no_eu_drain",
                            "status.mnera.expansion.low_funds".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                    && CommTerminalItem.getEnergyFe(expTerm) == 5_000,
                            "key=" + MneraQaPlatform.lastActionBarKey(playerA)
                                    + ", fe=" + CommTerminalItem.getEnergyFe(expTerm));
                    playerA.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    playerA.containerMenu = new CooperationHubMenu(
                            26, playerA.getInventory(), (CooperationHubBlockEntity) level.getBlockEntity(bellPos)
                    );

                    // Verify LevelTerrainProbe treats new natural clutter (moss carpet, sweet berry bush) as replaceable
                    // while still strictly protecting player-placed Chests!
                    BlockPos clutterA = bellPos.offset(14, 0, -14);
                    BlockPos clutterB = bellPos.offset(15, 0, -14);
                    level.setBlockAndUpdate(clutterA, Blocks.MOSS_CARPET.defaultBlockState());
                    level.setBlockAndUpdate(clutterB, Blocks.SWEET_BERRY_BUSH.defaultBlockState());
                    LevelTerrainProbe probe = new LevelTerrainProbe(level, data);
                    boolean mossOk = probe.isNaturalReplaceable(clutterA.getX(), clutterA.getY(), clutterA.getZ());
                    boolean berryOk = probe.isNaturalReplaceable(clutterB.getX(), clutterB.getY(), clutterB.getZ());
                    boolean chestProtected = !probe.isNaturalReplaceable(
                            protectedChestPos.getX(), protectedChestPos.getY(), protectedChestPos.getZ());
                    level.setBlockAndUpdate(clutterA, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(clutterB, Blocks.AIR.defaultBlockState());
                    checks.check("expansion.terrain_probe_clutter_and_protection",
                            mossOk && berryOk && chestProtected,
                            "moss=" + mossOk + ", berry=" + berryOk + ", chestProtected=" + chestProtected);

                    // (d) Restore village balance >= budget WITHOUT clicking DELIVER_EXPANSION again ->
                    //     periodic village tick MUST auto-launch SMALL_COTTAGE even with autoFulfill=false!
                    village.adjustVillageBalance(savedExpBal + 1_000L);
                    stage = 45;
                    stageStartTick = ticks;
                } else if (ticks - stageStartTick > 120) {
                    throw new AssertionError("Auto-fulfill did not trigger within 120 ticks for order " + autoFulfillOrderId);
                }
            }
            case 45 -> {
                // Stage 4.5: Wait for periodic village tick to auto-launch all-delivered SMALL_COTTAGE (autoFulfill=false)!
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                Optional<ConstructionJob> activeJob = village.getActiveConstructionJob();
                if (activeJob.isPresent()) {
                    checks.check("expansion.auto_launch_without_auto_fulfill",
                            activeJob.get().getTotalBlocks() > 10
                                    && (village.getActiveExpansion() == null || !village.getActiveExpansion().autoFulfill()),
                            "totalBlocks=" + activeJob.get().getTotalBlocks()
                                    + ", waitedTicks=" + (ticks - stageStartTick));
                    checks.check("expansion.construction_job_launched",
                            activeJob.get().getTotalBlocks() > 10,
                            "totalBlocks=" + activeJob.get().getTotalBlocks());
                    expansionTotalBlocks = activeJob.get().getTotalBlocks();
                    expansionInitialPlaced = activeJob.get().getPlacedCount();
                    stage = 5;
                    stageStartTick = ticks;
                } else if (ticks - stageStartTick > 120) {
                    throw new AssertionError("All-delivered SMALL_COTTAGE did not auto-launch within 120 ticks (autoFulfill=false)");
                }
            }
            case 5 -> {
                // Stage 5: Observe gradual bottom-up construction until completion & verify zero griefing
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                Optional<ConstructionJob> jobOpt = village.getActiveConstructionJob();
                if (jobOpt.isPresent()) {
                    int placed = jobOpt.get().getPlacedCount();
                    if (placed > expansionMaxIntermediatePlaced && placed < expansionTotalBlocks) {
                        expansionMaxIntermediatePlaced = placed;
                        expansionObservedSteps++;
                    }
                    if (ticks - stageStartTick > 2_000) {
                        throw new AssertionError("Gradual construction timed out at " + placed + "/" + expansionTotalBlocks);
                    }
                } else {
                    checks.check("expansion.gradual_multi_tick_build",
                            expansionObservedSteps >= 5,
                            "observedSteps=" + expansionObservedSteps + ", totalBlocks=" + expansionTotalBlocks);
                    checks.check("expansion.occupied_zone_registered",
                            village.getOccupiedZones().size() >= 2,
                            "zones=" + village.getOccupiedZones().size());

                    // Verify protected Chest (BlockEntity + 3 diamonds) is 100% intact!
                    BlockEntity beAfter = level.getBlockEntity(protectedChestPos);
                    boolean chestIntact = level.getBlockState(protectedChestPos).is(Blocks.CHEST)
                            && beAfter instanceof ChestBlockEntity c
                            && c.getItem(0).is(Items.DIAMOND)
                            && c.getItem(0).getCount() == 3;
                    checks.check("expansion.protected_chest_unharmed", chestIntact);

                    // Verify every player-placed road block is 100% intact!
                    boolean roadIntact = protectedRoadPositions.stream()
                            .allMatch(p -> level.getBlockState(p).is(Blocks.COBBLESTONE));
                    checks.check("expansion.protected_road_unharmed", roadIntact);

                    // Advance to Aid Construction & Low-Unemployment Bonus live QA stages!
                    stage = 6;
                    stageStartTick = ticks;
                }
            }
            case 6 -> {
                // Stage 6: Aid Construction funding (CPI + bank debit + M sink + pre-reserved zone),
                //          Cancel while COLLECTING (full refund + zone release + M conservation),
                //          and Pause-Independent Aid launch setup + Jade/TOP HUD checks!
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                MneraConfig cfg = MneraDataLoader.config();
                BankAccountManager bank = data.bank();

                // Ensure deterministic unemployment >= 25% (exact 2 unemployed adult villagers alongside >=4 employed)
                Method evalMayor = MneraWorldManager.class.getDeclaredMethod(
                        "evaluateVillageMayorAndPop",
                        ServerLevel.class, MoneteraSavedData.class, VillageRecord.class, BlockPos.class, long.class
                );
                evalMayor.setAccessible(true);
                evalMayor.invoke(null, level, data, village, bellPos, level.getGameTime());

                List<Entity> nearbyVillagers = MneraNative.findVillagersInRadius(
                        level, bellPos, village.effectiveVillagerScanRadius()
                );
                UUID mayorUuid = village.getMayorState().getMayorEntityUuid();
                List<UUID> trackedUnemployed = new ArrayList<>();
                for (Entity e : nearbyVillagers) {
                    if (mayorUuid != null && mayorUuid.equals(e.getUUID())) {
                        continue;
                    }
                    if (MneraNative.isAdultVillager(e) && !MneraNative.isNitwitVillager(e)
                            && VillageEmploymentStats.isUnemployedProfession(MneraNative.villagerProfessionId(e))) {
                        trackedUnemployed.add(e.getUUID());
                    }
                }
                int spawnIdx = 0;
                while (trackedUnemployed.size() < 2) {
                    Entity u = MneraQaPlatform.spawnUnemployedAdultVillager(
                            level, bellPos.getX() - 2.5 - spawnIdx, surfaceY, bellPos.getZ() - 2.5
                    );
                    trackedUnemployed.add(u.getUUID());
                    spawnIdx++;
                }
                this.aidUnemployedUuids = List.copyOf(trackedUnemployed);
                evalMayor.invoke(null, level, data, village, bellPos, level.getGameTime());

                VillageEmploymentStats statsBefore = village.getEmploymentStats();
                this.aidUnemploymentBefore = statsBefore.unemploymentRate();
                this.aidExpectedGatherSpeed = statsBefore.gatherSpeedMultiplier(cfg);
                checks.check("aid.initial_unemployment_ge_25pct",
                        statsBefore.workforceCount() >= 5
                                && statsBefore.unemployedCount() >= 2
                                && statsBefore.unemploymentRate() >= cfg.lowUnemploymentThreshold()
                                && !statsBefore.isLowUnemploymentBonusActive(cfg)
                                && aidExpectedGatherSpeed > 1.0,
                        String.format("workforce=%d, unemployed=%d, rate=%.3f, gatherSpeed=%.3f",
                                statsBefore.workforceCount(), statsBefore.unemployedCount(),
                                statsBefore.unemploymentRate(), aidExpectedGatherSpeed));

                // Credit Alice's personal bank & sync macro totals so M is strictly exact before START_AID / CANCEL_AID
                BankAccountManager.AccountRef aliceRef = BankAccountManager.AccountRef.personal(PLAYER_A_UUID);
                bank.setActiveCompany(PLAYER_A_UUID, null);
                bank.creditAccount(aliceRef, 4_000L, BankAccountManager.TransactionType.SYSTEM_ADJUST,
                        level.getGameTime(), "QA", "Aid funding capital");
                long villageBalSum = 0L;
                int partneredCnt = 0;
                for (VillageRecord vr : data.allVillages()) {
                    if (vr.isPartnered()) {
                        villageBalSum += vr.getVillageBalance();
                        partneredCnt++;
                    }
                }
                data.economy().syncAccountTotals(
                        bank.getTotalCombinedBalance(), villageBalSum, Math.max(1, partneredCnt)
                );

                // (b) Fund Aid Construction (START_AID small minecraft:librarian) via real HUB action
                WorkplaceSpec libSpec = MneraDataLoader.workplaceCatalog()
                        .getByProfessionId("minecraft:librarian").orElseThrow();
                long expectedCost = WorkplaceCatalog.quoteCostUc(
                        libSpec, WorkplaceSize.SMALL, data.economy().computeCpi(), cfg
                );
                treasuryBeforeAidWork = village.getVillageBalance();
                long bankBeforeStart = bank.getBalance(aliceRef);
                long supplyBeforeStart = data.economy().totalMoneySupply();
                long sinksBeforeStart = data.economy().cumulativeSinks();
                int zonesBeforeStart = village.getOccupiedZones().size();

                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "START_AID",
                                "{\"professionId\":\"minecraft:librarian\",\"size\":\"small\",\"cashMode\":false}"));

                checks.check("aid.start_action_key",
                        "status.mnera.aid.started".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                        "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                checks.check("aid.start_queued_and_cpi_priced",
                        village.getAidProjects().size() == 1
                                && village.getAidProjects().get(0).paidIc() == expectedCost
                                && village.getAidProjects().get(0).status() == AidConstructionProject.Status.COLLECTING,
                        "count=" + village.getAidProjects().size()
                                + ", expectedCost=" + expectedCost
                                + ", paid=" + (village.getAidProjects().isEmpty() ? -1 : village.getAidProjects().get(0).paidIc()));
                AidConstructionProject firstAid = village.getAidProjects().get(0);
                Aabb3i firstZone = firstAid.reservedZone();
                checks.check("aid.start_bank_debited_exact",
                        bank.getBalance(aliceRef) == bankBeforeStart - expectedCost,
                        "before=" + bankBeforeStart + ", after=" + bank.getBalance(aliceRef) + ", cost=" + expectedCost);
                checks.check("aid.start_pre_reserved_zone_in_occupied",
                        firstZone != null
                                && village.getOccupiedZones().contains(firstZone)
                                && village.getOccupiedZones().size() == zonesBeforeStart + 1,
                        "zone=" + firstZone + ", zones=" + zonesBeforeStart + "->" + village.getOccupiedZones().size());
                checks.check("aid.start_money_supply_m_sink_exact",
                        data.economy().totalMoneySupply() == supplyBeforeStart - expectedCost
                                && data.economy().cumulativeSinks() == sinksBeforeStart + expectedCost,
                        "M=" + supplyBeforeStart + "->" + data.economy().totalMoneySupply()
                                + ", sinks=" + sinksBeforeStart + "->" + data.economy().cumulativeSinks());

                // (c) Cancel Aid Construction (CANCEL_AID) while COLLECTING -> full refund, zone released, M conserved!
                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "CANCEL_AID",
                                "{\"projectId\":\"" + firstAid.projectId() + "\"}"));

                checks.check("aid.cancel_action_key",
                        "status.mnera.aid.cancelled".equals(MneraQaPlatform.lastActionBarKey(playerA)),
                        "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                checks.check("aid.cancel_removed_and_full_refund",
                        village.getAidProjects().isEmpty()
                                && village.getVillageBalance() == treasuryBeforeAidWork
                                && bank.getBalance(aliceRef) == bankBeforeStart,
                        "remaining=" + village.getAidProjects().size()
                                + ", bankAfterCancel=" + bank.getBalance(aliceRef) + " (expected=" + bankBeforeStart + ")");
                checks.check("aid.cancel_released_reserved_zone",
                        !village.getOccupiedZones().contains(firstZone)
                                && village.getOccupiedZones().size() == zonesBeforeStart,
                        "zonesAfterCancel=" + village.getOccupiedZones().size() + " (expected=" + zonesBeforeStart + ")");
                checks.check("aid.cancel_money_supply_m_exact_conservation",
                        data.economy().totalMoneySupply() == supplyBeforeStart
                                && data.economy().cumulativeSinks() == sinksBeforeStart,
                        "M=" + data.economy().totalMoneySupply() + " (expected=" + supplyBeforeStart + ")"
                                + ", sinks=" + data.economy().cumulativeSinks() + " (expected=" + sinksBeforeStart + ")");

                // (d-setup) Pause regular expansion (expansionPaused = true), then fund Aid Construction!
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "TOGGLE_PAUSE_EXPANSION", "{}"));
                checks.check("aid.expansion_paused_enabled", village.isExpansionPaused(),
                        "expansionPaused=" + village.isExpansionPaused());

                MneraQaPlatform.clearActionBarKey(playerA);
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "START_AID",
                                "{\"professionId\":\"minecraft:librarian\",\"size\":\"small\",\"cashMode\":false}"));
                checks.check("aid.start_while_paused_succeeds",
                        "status.mnera.aid.started".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                && village.getAidProjects().size() == 1,
                        "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                AidConstructionProject activeAid = village.getAidProjects().get(0);
                this.aidProjectId = activeAid.projectId();
                this.aidFirstObservedGathered = -1.0;
                this.aidBuildingStarted = false;
                this.aidWorkstationPositions = List.of();

                // (f-1) Jade/TOP HUD bridge lines while Aid is COLLECTING (unemployment + active aid + mayor)
                List<Component> hubHudCollecting = JadeSoftBridge.buildBlockHudLines(level, bellPos);
                verifyHudContainsValidKey("hud.hub_unemployment_collecting", hubHudCollecting, "hud.mnera.hub.unemployment");
                verifyHudContainsValidKey("hud.hub_aid_active_collecting", hubHudCollecting, "hud.mnera.hub.aid_active");
                Entity mayorEntity = nearbyVillagers.stream()
                        .filter(e -> mayorUuid != null && mayorUuid.equals(e.getUUID()))
                        .findFirst().orElseThrow(() -> new AssertionError("Mayor entity missing for HUD check"));
                List<Component> mayorHud = JadeSoftBridge.buildEntityHudLines(level, mayorEntity);
                verifyHudContainsValidKey("hud.mayor_unemployment", mayorHud, "hud.mnera.mayor.unemployment");

                stage = 61;
                stageStartTick = ticks;
            }
            case 61 -> {
                // Stage 61: Verify background gathering advances while expansionPaused=true at unemployed-accelerated rate,
                //           then advance virtual gathering to final tick so live server transitions to BUILDING!
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                AidConstructionProject proj = village.findAidProject(aidProjectId)
                        .orElseThrow(() -> new AssertionError("Aid project missing during gathering: " + aidProjectId));
                double gathered = proj.gatheredProgressTicks();
                if (aidFirstObservedGathered < 0.0) {
                    if (gathered > 0.0) {
                        aidFirstObservedGathered = gathered;
                    } else if (ticks - stageStartTick > 40) {
                        throw new AssertionError("Aid background gathering did not tick within 40 ticks");
                    }
                    return;
                }
                if (gathered > aidFirstObservedGathered + 0.01) {
                    double stepDelta = gathered - aidFirstObservedGathered;
                    double expectedStep = 20.0 * aidExpectedGatherSpeed;
                    checks.check("aid.gathering_advances_accelerated_while_paused",
                            village.isExpansionPaused()
                                    && proj.status() == AidConstructionProject.Status.COLLECTING
                                    && stepDelta > 20.0
                                    && Math.abs(stepDelta - expectedStep) < 0.05,
                            String.format("paused=%s, stepDelta=%.2f, expected=%.2f (speed=%.3fx)",
                                    village.isExpansionPaused(), stepDelta, expectedStep, aidExpectedGatherSpeed));

                    // Fast-forward remaining virtual gathering ticks to just 1 live cycle before WAITING_SITE
                    double advanceBy = Math.max(0.0, (proj.requiredTicks() - 10.0) - proj.gatheredProgressTicks());
                    AidConstructionProject nearComplete = proj.advanceGathering(advanceBy);
                    village.updateAidProject(nearComplete);
                    data.setDirty();
                    stage = 62;
                    stageStartTick = ticks;
                } else if (ticks - stageStartTick > 80) {
                    throw new AssertionError("Aid gathering did not take a second 20-tick step within 80 ticks (gathered=" + gathered + ")");
                }
            }
            case 62 -> {
                // Stage 62: Live transition to BUILDING with priority, gradual workstation build, job assignment,
                //           unemployment < 25%, low-unemployment bonus & Jade/TOP bonus HUD, then persist & save!
                MoneteraSavedData data = MneraWorldManager.getData(level);
                VillageRecord village = data.getVillage(villageId).orElseThrow();
                MneraConfig cfg = MneraDataLoader.config();
                Optional<AidConstructionProject> aidOpt = village.findAidProject(aidProjectId);
                Optional<ConstructionJob> activeJobOpt = village.getActiveConstructionJob();

                if (!aidBuildingStarted) {
                    if (aidOpt.isPresent()
                            && aidOpt.get().status() == AidConstructionProject.Status.BUILDING
                            && activeJobOpt.isPresent()
                            && activeJobOpt.get().getPlacedCount() > 0) {
                        aidBuildingStarted = true;
                        AidConstructionProject buildingProj = aidOpt.get();
                        ConstructionJob job = activeJobOpt.get();
                        checks.check("aid.transitioned_to_building_with_priority_while_paused",
                                village.isExpansionPaused()
                                        && job.getProjectType() == ProjectType.AID_WORKPLACE_SMALL
                                        && job.getJobId().equals(buildingProj.plannedJobId()),
                                "jobId=" + job.getJobId() + ", type=" + job.getProjectType()
                                        + ", blocks=" + job.getTotalBlocks());

                        List<BlockPos> wsPosList = new ArrayList<>();
                        for (SpawnMarker.WorldSpawnMarker m : job.getSpawnMarkers()) {
                            if (m.kind() == SpawnMarker.MarkerKind.WORKSTATION) {
                                wsPosList.add(new BlockPos(m.pos().x(), m.pos().y(), m.pos().z()));
                            }
                        }
                        this.aidWorkstationPositions = List.copyOf(wsPosList);
                        checks.check("aid.job_has_workstation_marker", !aidWorkstationPositions.isEmpty(),
                                "markers=" + aidWorkstationPositions);

                        // Reservations remain refundable until the first successful placement.
                        long share = buildingProj.paidIc() * 3L / 10L;
                        checks.check("aid.first_placement_credits_treasury_once",
                                share > 0 && village.getVillageBalance() == treasuryBeforeAidWork + share
                                        && !village.canCancelAid(buildingProj),
                                "paid=" + buildingProj.paidIc() + ", share=" + share
                                        + ", received=" + (village.getVillageBalance() - treasuryBeforeAidWork));
                        MneraQaPlatform.clearActionBarKey(playerA);
                        MneraWorldManager.handleActionPayload(playerA, level,
                                new MneraActionPayload("HUB", bellPos, "CANCEL_AID",
                                        "{\"projectId\":\"" + aidProjectId + "\"}"));
                        checks.check("aid.cancel_rejected_while_building",
                                "status.mnera.aid.cannot_cancel".equals(MneraQaPlatform.lastActionBarKey(playerA))
                                        && village.findAidProject(aidProjectId).isPresent(),
                                "key=" + MneraQaPlatform.lastActionBarKey(playerA));
                    } else if (ticks - stageStartTick > 80) {
                        throw new AssertionError("Aid project did not transition to BUILDING within 80 ticks (aid="
                                + aidOpt + ", activeJob=" + activeJobOpt + ")");
                    }
                    return;
                }

                // Wait for gradual aid construction to complete
                if (activeJobOpt.isPresent()) {
                    if (ticks - stageStartTick > 1_500) {
                        throw new AssertionError("Aid construction timed out at "
                                + activeJobOpt.get().getPlacedCount() + "/" + activeJobOpt.get().getTotalBlocks());
                    }
                    return;
                }

                // Aid construction completed! Verify workstation block placed, protected blocks intact, job assigned!
                checks.check("aid.completed_removed_from_queue", village.findAidProject(aidProjectId).isEmpty(),
                        "remainingAid=" + village.getAidProjects().size());
                boolean allWorkstationsPlaced = !aidWorkstationPositions.isEmpty()
                        && aidWorkstationPositions.stream()
                        .allMatch(p -> "minecraft:lectern".equals(MneraNative.blockId(level.getBlockState(p))));
                checks.check("aid.workstation_block_placed_exact", allWorkstationsPlaced,
                        "positions=" + aidWorkstationPositions + ", blocks=" + aidWorkstationPositions.stream()
                                .map(p -> MneraNative.blockId(level.getBlockState(p))).toList());

                // Protected player chest & road STILL 100% intact after aid construction!
                BlockEntity beAfterAid = level.getBlockEntity(protectedChestPos);
                boolean chestStillIntact = level.getBlockState(protectedChestPos).is(Blocks.CHEST)
                        && beAfterAid instanceof ChestBlockEntity c
                        && c.getItem(0).is(Items.DIAMOND)
                        && c.getItem(0).getCount() == 3;
                boolean roadStillIntact = protectedRoadPositions.stream()
                        .allMatch(p -> level.getBlockState(p).is(Blocks.COBBLESTONE));
                checks.check("aid.protected_blocks_unharmed", chestStillIntact && roadStillIntact,
                        "chest=" + chestStillIntact + ", road=" + roadStillIntact);

                // Verify automatic villager job assignment & unemployment drop < 25%!
                List<Entity> postVillagers = MneraNative.findVillagersInRadius(
                        level, bellPos, village.effectiveVillagerScanRadius()
                );
                long newlyAssignedLibrarians = postVillagers.stream()
                        .filter(e -> aidUnemployedUuids.contains(e.getUUID())
                                && "minecraft:librarian".equals(MneraNative.villagerProfessionId(e)))
                        .count();
                VillageEmploymentStats statsAfter = village.getEmploymentStats();
                checks.check("aid.auto_assigned_unemployed_villager",
                        newlyAssignedLibrarians >= 1,
                        "newlyAssignedLibrarians=" + newlyAssignedLibrarians);
                checks.check("aid.unemployment_dropped_below_25pct",
                        statsAfter.unemploymentRate() < aidUnemploymentBefore
                                && statsAfter.unemploymentRate() < cfg.lowUnemploymentThreshold()
                                && statsAfter.isLowUnemploymentBonusActive(cfg),
                        String.format("before=%.3f -> after=%.3f (unemployed=%d/%d)",
                                aidUnemploymentBefore, statsAfter.unemploymentRate(),
                                statsAfter.unemployedCount(), statsAfter.workforceCount()));

                // (e) Low-unemployment (<25%) bonus: fixed weekly refresh interval + boosted trade quantity!
                int effectiveRefresh = statsAfter.effectiveDemandRefreshTicks(cfg);
                checks.check("employment_bonus.refresh_interval_fixed_weekly",
                        effectiveRefresh == Math.max(200, cfg.demandRefreshTicks()),
                        "effective=" + effectiveRefresh + " == base=" + cfg.demandRefreshTicks());

                DemandGenerator dg = MneraDataLoader.demandGenerator();
                int baselineQtySum = 0;
                int boostedQtySum = 0;
                for (int seed = 101; seed <= 108; seed++) {
                    DemandGenerator.GeneratedDemand baseDem = dg.generate(
                            village.getLevel(), village.getBiomeStyle().id(), village.getVillageBalance(),
                            IndustrialTier.TIER_0, Season.NONE, data.economy(),
                            MneraNative::itemExists, VillageEmploymentStats.EMPTY,
                            MneraDataLoader.workplaceCatalog(), new Random(seed)
                    );
                    DemandGenerator.GeneratedDemand boostDem = dg.generate(
                            village.getLevel(), village.getBiomeStyle().id(), village.getVillageBalance(),
                            IndustrialTier.TIER_0, Season.NONE, data.economy(),
                            MneraNative::itemExists, statsAfter,
                            MneraDataLoader.workplaceCatalog(), new Random(seed)
                    );
                    baselineQtySum += baseDem.allOrders().stream().mapToInt(DemandGenerator.GeneratedOrder::quantity).sum();
                    boostedQtySum += boostDem.allOrders().stream().mapToInt(DemandGenerator.GeneratedOrder::quantity).sum();
                }
                checks.check("employment_bonus.trade_quantity_boosted",
                        statsAfter.tradeQuantityMultiplier(cfg) >= cfg.lowUnempQtyMinMult()
                                && boostedQtySum > (int) Math.round(baselineQtySum * 1.15),
                        String.format("qtyMult=%.3f, baseQtySum=%d -> boostedQtySum=%d (ratio=%.2fx)",
                                statsAfter.tradeQuantityMultiplier(cfg), baselineQtySum, boostedQtySum,
                                baselineQtySum > 0 ? (double) boostedQtySum / baselineQtySum : 0.0));

                // Live order refresh on the village uses fixed weekly interval & boosted quantities
                long refreshNow = MneraNative.dayTime(level);
                MneraWorldManager.refreshVillageOrders(level, data, village, refreshNow);
                boolean liveOrdersFixedWeekly = !village.getActiveOrders().isEmpty()
                        && village.getActiveOrders().stream()
                        .allMatch(o -> (o.expiresTick() - refreshNow) == effectiveRefresh);
                checks.check("employment_bonus.live_refresh_uses_fixed_weekly_expiry",
                        liveOrdersFixedWeekly,
                        "orders=" + village.getActiveOrders().size() + ", effectiveRefresh=" + effectiveRefresh);

                // (f-2) Jade/TOP HUD bridge lines AFTER unemployment < 25% now emit employment_bonus!
                List<Component> hubHudAfter = JadeSoftBridge.buildBlockHudLines(level, bellPos);
                verifyHudContainsValidKey("hud.hub_unemployment_after_aid", hubHudAfter, "hud.mnera.hub.unemployment");
                verifyHudContainsValidKey("hud.hub_employment_bonus_active", hubHudAfter, "hud.mnera.hub.employment_bonus");

                // Queue 1 small mason aid project right before shutdown to test cold-restart NBT persistence
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("HUB", bellPos, "START_AID",
                                "{\"professionId\":\"minecraft:mason\",\"size\":\"small\",\"cashMode\":false}"));
                checks.check("aid.persist_sentinel_queued",
                        village.getAidProjects().size() == 1
                                && "minecraft:mason".equals(village.getAidProjects().get(0).professionId()),
                        "queued=" + village.getAidProjects().size());
                AidConstructionProject persistAid = village.getAidProjects().get(0);
                checks.putMeta("aidPersistProjectId", persistAid.projectId());
                checks.putMeta("aidPersistPaidIc", Long.toString(persistAid.paidIc()));

                // Place persistence sentinels in Hub Inbound slot 10 and Outbound slot 510
                village.getStorage().setSlotRaw(10, new SlotStack("minecraft:emerald", 13, ""));
                village.getStorage().setSlotRaw(510, new SlotStack("minecraft:gold_ingot", 7, ""));
                long aliceFinalBal = data.bank().getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance();
                checks.putMeta("aliceFinalBalance", Long.toString(aliceFinalBal));
                data.setDirty();

                verifyCivicWorks(level);
                writeIndustryFixture(level);
                checks.check("standalone.write.world_saved", server.saveEverything(false, true, true));
                complete(server, null);
            }
            default -> complete(server, null);
        }
    }

    private void verifyHudContainsValidKey(String checkName, List<Component> lines, String expectedKey) {
        Component matched = null;
        for (Component c : lines) {
            if (expectedKey.equals(MneraQaPlatform.translationKeyOf(c))) {
                matched = c;
                break;
            }
        }
        String rendered = matched == null ? "<missing>" : matched.getString();
        boolean hasLang = Language.getInstance().has(expectedKey);
        boolean noRawSubkeys = matched != null && !rendered.isBlank() && !rendered.contains(".mnera.");
        checks.check(checkName, matched != null && hasLang && noRawSubkeys,
                "key=" + expectedKey + ", hasLang=" + hasLang + ", rendered=" + rendered);
    }

    // =========================================================================
    // STANDALONE COLD-RESTART READ SUITE
    // =========================================================================

    private void runStandaloneRead(MinecraftServer server, ServerLevel level) throws IOException {
        if (ticks < 5) {
            return;
        }
        MoneteraSavedData data = MneraWorldManager.getData(level);
        checks.check("read.config_present", Files.isRegularFile(Path.of("config/mnera/general.json")));
        checks.check("read.custom_workplaces_present", Files.isRegularFile(Path.of("config/mnera/custom_workplaces.json")));
        long expectedAliceBal = -1L;
        String expectedAidId = "";
        long expectedAidPaid = -1L;
        Path writeReport = Path.of("qa-report-standalone-write.properties");
        if (Files.isRegularFile(writeReport)) {
            var p = new java.util.Properties();
            try (var r = Files.newBufferedReader(writeReport)) {
                p.load(r);
            }
            expectedAliceBal = Long.parseLong(p.getProperty("aliceFinalBalance", "-1"));
            expectedAidId = p.getProperty("aidPersistProjectId", "");
            expectedAidPaid = Long.parseLong(p.getProperty("aidPersistPaidIc", "-1"));
        }
        long aliceBal = data.bank().getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance();
        checks.check("read.bank_alice_preserved",
                expectedAliceBal > 0L ? aliceBal == expectedAliceBal : aliceBal >= 250L,
                "aliceBal=" + aliceBal + " (expected=" + expectedAliceBal + ")");
        checks.check("read.bank_bob_preserved",
                data.bank().getOrCreatePersonal(PLAYER_B_UUID, "TycoonBob").balance() == 150L,
                "bobBal=" + data.bank().getOrCreatePersonal(PLAYER_B_UUID, "TycoonBob").balance());
        checks.check("read.bank_company_preserved",
                data.bank().getCompaniesForPlayer(PLAYER_A_UUID).stream()
                        .anyMatch(co -> "IronGuild".equals(co.name()) && co.balance() == 300L));
        checks.check("read.economy_history_preserved",
                !data.economy().history().isEmpty() && data.economy().totalMintedNet() > 0L,
                "history=" + data.economy().history().size() + ", minted=" + data.economy().totalMintedNet());

        VillageRecord village = data.allVillages().stream()
                .filter(v -> "QaPlainsville".equals(v.getVillageName()))
                .findFirst().orElseThrow(() -> new AssertionError("Saved village QaPlainsville missing after restart"));
        checks.check("read.village_lv2_partnered_preserved",
                village.isPartnered() && village.getLevel() == 2,
                "lv=" + village.getLevel() + ", partnered=" + village.isPartnered());
        checks.check("read.projects_survive_restart", village.projects().offers().size() == 20
                && village.getActiveOrders().stream().filter(o -> VillageProjects.isLongTerm(o.orderId())).count() == 2
                && village.getActiveOrders().stream().anyMatch(o -> VillageProjects.isLongTerm(o.orderId()) && o.autoFulfill()));
        checks.check("read.village_mayor_preserved",
                village.getMayorState().getMayorEntityUuid() != null);
        checks.check("read.hub_block_and_be_preserved",
                level.getBlockState(bellPos).is(MneraRegistries.COOPERATION_HUB_BLOCK.get())
                        && level.getBlockEntity(bellPos) instanceof CooperationHubBlockEntity);
        checks.check("read.hub_inbound_sentinel_preserved",
                village.getStorage().getSlot(10)
                        .map(s -> "minecraft:emerald".equals(s.itemId()) && s.count() == 13).orElse(false));
        checks.check("read.hub_outbound_sentinel_preserved",
                village.getStorage().getSlot(510)
                        .map(s -> "minecraft:gold_ingot".equals(s.itemId()) && s.count() == 7).orElse(false));
        checks.check("read.occupied_zones_preserved", village.getOccupiedZones().size() >= 3);
        checks.check("read.employment_stats_preserved",
                village.getEmploymentStats().workforceCount() >= 5
                        && village.getEmploymentStats().unemploymentRate() < 0.25,
                "workforce=" + village.getEmploymentStats().workforceCount()
                        + ", rate=" + village.getEmploymentStats().unemploymentRate());
        final long expectedAidPaidFinal = expectedAidPaid;
        checks.check("read.aid_project_preserved",
                !expectedAidId.isBlank()
                        && village.findAidProject(expectedAidId)
                        .map(ap -> "minecraft:mason".equals(ap.professionId())
                                && ap.paidIc() == expectedAidPaidFinal
                                && ap.reservedZone() != null)
                        .orElse(false),
                "expectedAidId=" + expectedAidId + ", count=" + village.getAidProjects().size());
        checks.check("read.player_placed_tracker_preserved",
                data.isPlayerPlaced(MneraNative.dimensionId(level),
                        protectedChestPos.getX(), protectedChestPos.getY(), protectedChestPos.getZ()));

        readIndustryFixture(level);
        checks.check("standalone.read.world_saved", server.saveEverything(false, true, true));
        complete(server, null);
    }

    // =========================================================================
    // ENHANCED WRITE SUITE (Mnera + IC2 1.0.5 + LC2 1.1.0)
    // =========================================================================

    private void runEnhancedWrite(MinecraftServer server, ServerLevel level) throws Exception {
        switch (stage) {
            case 0 -> {
                playerA = MneraQaPlatform.createFakePlayer(level, PLAYER_A_UUID, "TycoonAlice");

                var trading = MneraDataLoader.goodsCatalog();
                var missing = trading.allGoods().stream()
                        .filter(g -> g.requiredModId() != null && MneraNative.isModLoaded(g.requiredModId()))
                        .filter(g -> !MneraNative.itemExists(g.itemId())).map(g -> g.itemId()).toList();
                checks.check("projects.registered_items", missing.isEmpty(), "missing=" + missing);
                long active = trading.getAvailableGoods(MneraNative::itemExists, MneraNative::isModLoaded)
                        .stream().filter(g -> !g.itemId().startsWith("minecraft:")).count();
                boolean expanded = MneraNative.isModLoaded("avera") && MneraNative.isModLoaded("ecera");
                checks.check("projects.ecosystem_goods", active >= (expanded ? 82 : 56), "active=" + active);
                if (expanded) {
                    checks.check("projects.conditional_prices",
                            trading.getById("mnera:golden_carrot").orElseThrow().basePrice() == 12
                                    && trading.getById("mnera:white_wool").orElseThrow().weeklyLimit() == 32);
                }

                // 0. Verify conditional crafting recipes in Enhanced (IC2 loaded) mode!
                Set<String> recipes = MneraQaPlatform.allRecipeIds(server);
                checks.check("recipe.enhanced.present.mnera:primitive_mint_machine",
                        recipes.contains("mnera:primitive_mint_machine"), "unconditional Vanilla recipe loaded");
                checks.check("recipe.enhanced.present.mnera:mint_machine_mhera",
                        recipes.contains("mnera:mint_machine_mhera"), "IC2 conditional recipe loaded");
                checks.check("recipe.enhanced.absent.mnera:mint_machine_standalone",
                        !recipes.contains("mnera:mint_machine_standalone"), "Standalone conditional recipe skipped");

                // 1. Verify IC2 ProcessingRecipesMixin & WorkshopRecipesMixin disabled metal_former_cutting -> ic2:coin!
                Class<?> procClass = Class.forName("com.machinera.mhera.content.ProcessingRecipes");
                Field builtinField = procClass.getDeclaredField("BUILTIN");
                builtinField.setAccessible(true);
                Object builtin = builtinField.get(null);
                Method findMethod = procClass.getDeclaredMethod("find", String.class, String.class, Predicate.class);
                findMethod.setAccessible(true);
                Predicate<String> noTags = t -> false;
                Object blockedCoinRecipe = findMethod.invoke(builtin, "metal_former_cutting", "mhera:iron_casing", noTags);
                Object allowedOtherRecipe = findMethod.invoke(builtin, "metal_former_cutting", "mhera:copper_plate", noTags);
                checks.check("mixin.ic2_processing_coin_recipe_disabled",
                        blockedCoinRecipe == null,
                        "iron_casing->coin=" + blockedCoinRecipe + ", copper_plate=" + allowedOtherRecipe);

                Class<?> wsClass = Class.forName("com.machinera.mhera.industrial.WorkshopRecipes");
                Method forType = wsClass.getDeclaredMethod("forType", String.class);
                forType.setAccessible(true);
                List<?> cuttingRecipes = (List<?>) forType.invoke(null, "metal_former_cutting");
                boolean anyMheraCoinWorkshop = cuttingRecipes != null && cuttingRecipes.stream()
                        .anyMatch(r -> r != null && r.toString().contains("mhera:coin"));
                checks.check("mixin.ic2_workshop_coin_recipe_disabled",
                        !anyMheraCoinWorkshop,
                        "cuttingCount=" + (cuttingRecipes == null ? -1 : cuttingRecipes.size()));

                // 2. Verify IC2 items (alloys, iridium, crops) appear in live GoodsCatalog!
                Set<String> availableIds = MneraDataLoader.goodsCatalog()
                        .getAvailableGoods(MneraNative::itemExists)
                        .stream().map(TradeGood::itemId).collect(Collectors.toSet());
                for (String ic2Good : List.of(
                        "mhera:resin", "mhera:terra_wart",
                        "mhera:tin_ingot", "mhera:alloy", "mhera:iridium_shard")) {
                    checks.check("catalog.ic2_good_active." + ic2Good, availableIds.contains(ic2Good));
                }

                // 3. Test MheraCableBlockMixin + Real IC2 FE delivery: Generator -> Cable -> MintMachine
                MneraQaChecks.survivalPlace(level, playerA, "mhera:generator", ic2GenMintPos);
                level.setBlockAndUpdate(ic2MintPos, MneraRegistries.MINT_MACHINE_BLOCK.get().defaultBlockState());
                MneraQaChecks.survivalPlace(level, playerA, "mhera:insulated_copper_cable", ic2CableMintPos);
                BlockState cableState = level.getBlockState(ic2CableMintPos);
                checks.check("mixin.ic2_cable_connects_to_mint",
                        cableState.hasProperty(BlockStateProperties.EAST)
                                && cableState.getValue(BlockStateProperties.EAST),
                        "cableState=" + cableState);

                // Prime Generator with coal & insert copper_ingot (NO battery in Mint!) -> must run strictly on IC2 FE!
                Container genMint = (Container) level.getBlockEntity(ic2GenMintPos);
                checks.check("ic2.generator_for_mint_present", genMint != null);
                genMint.setItem(0, new ItemStack(Items.COAL, 8));
                MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(ic2MintPos);
                mint.setItem(MintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.COPPER_INGOT, 1));

                // 3b. Verify IC2 cable does NOT visually connect to Primitive Minting Machine!
                MneraQaChecks.survivalPlace(level, playerA, "mhera:generator", enhPrimGenPos);
                level.setBlockAndUpdate(enhPrimPos, MneraRegistries.PRIMITIVE_MINT_MACHINE_BLOCK.get().defaultBlockState());
                MneraQaChecks.survivalPlace(level, playerA, "mhera:insulated_copper_cable", enhPrimCablePos);
                BlockState primCableState = level.getBlockState(enhPrimCablePos);
                checks.check("ic2.cable_does_not_connect_to_primitive_mint",
                        primCableState.hasProperty(BlockStateProperties.EAST)
                                && !primCableState.getValue(BlockStateProperties.EAST),
                        "primCableState=" + primCableState);
                PrimitiveMintMachineBlockEntity enhPrim =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(enhPrimPos);
                enhPrim.setItem(PrimitiveMintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 4));
                enhPrim.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0, new ItemStack(Items.COPPER_INGOT, 1));

                // 3c. Verify Primitive Mint BLOCKS IC2 Alloy (ic2:alloy + gold_ingot) while Industrial Mint mints IC2 Tin & Iridium 1000x!
                level.setBlockAndUpdate(enhPrimBlockedPos, MneraRegistries.PRIMITIVE_MINT_MACHINE_BLOCK.get().defaultBlockState());
                PrimitiveMintMachineBlockEntity enhPrimBlocked =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(enhPrimBlockedPos);
                enhPrimBlocked.setItem(PrimitiveMintMachineBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 4));
                enhPrimBlocked.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_0, MneraNative.stack("mhera:alloy", 1));
                enhPrimBlocked.setItem(PrimitiveMintMachineBlockEntity.SLOT_INPUT_1, new ItemStack(Items.GOLD_INGOT, 1));

                // 3d. Verify pure-electric Mint discharges IC2 single_use_battery in Slot 3 & mints IC2 tin_ingot -> ic2:coin!
                level.setBlockAndUpdate(enhBatteryMintPos, MneraRegistries.MINT_MACHINE_BLOCK.get().defaultBlockState());
                MintMachineBlockEntity battMint = (MintMachineBlockEntity) level.getBlockEntity(enhBatteryMintPos);
                battMint.setItem(MintMachineBlockEntity.SLOT_BATTERY, MneraNative.stack("mhera:single_use_battery", 1));
                battMint.setItem(MintMachineBlockEntity.SLOT_INPUT_0, MneraNative.stack("mhera:tin_ingot", 1));

                // 3e. Verify pure-electric Mint mints IC2 Endgame 1000x (ic2:iridium + ic2:alloy -> mnera:coin_1000)!
                level.setBlockAndUpdate(enhIridiumMintPos, MneraRegistries.MINT_MACHINE_BLOCK.get().defaultBlockState());
                MintMachineBlockEntity iridMint = (MintMachineBlockEntity) level.getBlockEntity(enhIridiumMintPos);
                iridMint.setItem(MintMachineBlockEntity.SLOT_INPUT_0, MneraNative.stack("mhera:iridium", 1));
                iridMint.setItem(MintMachineBlockEntity.SLOT_INPUT_1, MneraNative.stack("mhera:alloy", 1));

                // 4. Test MheraPortableGearMixin: Generator -> Cable -> BatBox charging empty mnera:comm_terminal!
                MneraQaChecks.survivalPlace(level, playerA, "mhera:generator", ic2GenBatPos);
                MneraQaChecks.survivalPlace(level, playerA, "mhera:batbox", ic2BatBoxPos);
                MneraQaChecks.survivalPlace(level, playerA, "mhera:insulated_copper_cable", ic2CableBatPos);
                Container genBat = (Container) level.getBlockEntity(ic2GenBatPos);
                Container batBox = (Container) level.getBlockEntity(ic2BatBoxPos);
                checks.check("ic2.batbox_present", genBat != null && batBox != null);
                genBat.setItem(0, new ItemStack(Items.COAL, 8));

                ItemStack emptyTerminal = new ItemStack(MneraRegistries.COMM_TERMINAL_ITEM.get());
                int foundSlot = -1;
                for (int s = 0; s < batBox.getContainerSize(); s++) {
                    if (batBox.canPlaceItem(s, emptyTerminal)) {
                        foundSlot = s;
                        break;
                    }
                }
                checks.check("mixin.ic2_batbox_accepts_comm_terminal", foundSlot >= 0, "slot=" + foundSlot);
                this.batBoxChargeSlot = foundSlot;
                batBox.setItem(batBoxChargeSlot, emptyTerminal);

                // 5. Test LC2 chunk_loading_upgrade in Cooperation Hub + nearby LC2 station detection!
                level.setBlockAndUpdate(enhancedHubPos, MneraRegistries.COOPERATION_HUB_BLOCK.get().defaultBlockState());
                VillageRecord hubVillage = MneraWorldManager.getOrCreateVillageForHub(level, enhancedHubPos, PLAYER_A_UUID);
                CooperationHubBlockEntity hub = (CooperationHubBlockEntity) level.getBlockEntity(enhancedHubPos);
                hub.setVillageId(hubVillage.getVillageId());
                var originalOrders = List.copyOf(hubVillage.getActiveOrders());
                String cell = "mhera:reactor_coolant_cell";
                SlotStack hot = new SlotStack(cell, 1,
                        "{id:\"mhera:reactor_coolant_cell\",count:1,components:{\"mhera:reactor_use\":15}}");
                ItemStack restoredCell = MneraNative.fromSlotStack(hot, level.registryAccess());
                checks.check("projects.heat_decoded", !restoredCell.isEmpty()
                        && !MheraSoftBridge.tradeConditionOk(restoredCell)
                        && MheraSoftBridge.tradeConditionOk(MneraNative.stack(cell, 1)));
                hubVillage.getStorage().setSlotRaw(499, hot);
                hubVillage.addOrder(new VillageTradeOrder("heat", OrderSide.VILLAGE_BUYS, cell,
                        "", "", 1, 0, 1L, 0L, 168000L, false, false));
                checks.check("projects.hot_cell_not_consumed",
                        !hubVillage.executeBuyOrderFromInbound("heat", 1).success()
                                && hubVillage.getStorage().getSlot(499).isPresent());
                hubVillage.getStorage().setSlotRaw(499, null);
                hubVillage.setActiveOrders(originalOrders);
                hub.localContainer().setItem(
                        CooperationHubBlockEntity.LOCAL_SLOT_UPGRADE_0,
                        MneraNative.stack(MneraConstants.ITEM_TRERA_CHUNK_LOADER, 1)
                );
                level.setBlockAndUpdate(enhancedTreraStationPos, MneraQaChecks.block("trera:cargo_station").defaultBlockState());

                // 6. Test ATM accepts BOTH ic2:coin AND mnera:coin_1 at 1:1!
                level.setBlockAndUpdate(atmPos, MneraRegistries.ATM_MACHINE_BLOCK.get().defaultBlockState());
                AtmMachineBlockEntity atm = (AtmMachineBlockEntity) level.getBlockEntity(atmPos);
                playerA.setPos(atmPos.getX() + 1.0, surfaceY, atmPos.getZ());
                playerA.containerMenu = new AtmMachineMenu(
                        30, playerA.getInventory(), atm, new SimpleContainerData(AtmMachineBlockEntity.DATA_COUNT)
                );
                atm.setItem(AtmMachineBlockEntity.SLOT_DEPOSIT, MneraNative.stack("mhera:coin", 5));
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("ATM", atmPos, "DEPOSIT_SLOT", "{}"));
                atm.setItem(AtmMachineBlockEntity.SLOT_DEPOSIT, new ItemStack(MneraRegistries.COIN_1.get(), 3));
                MneraWorldManager.handleActionPayload(playerA, level,
                        new MneraActionPayload("ATM", atmPos, "DEPOSIT_SLOT", "{}"));
                long bal = MneraWorldManager.getData(level).bank().getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance();
                checks.check("ic2.atm_accepts_ic2_coin_and_mnera_coin1_1to1", bal == 8L, "bal=" + bal);

                stage = 1;
                stageStartTick = ticks;
            }
            case 1 -> {
                // Feed FE into Iridium 1000x Minting Machine so it completes alongside the cable-powered Mint
                MneraQaPlatform.injectFeIntoBlock(level, enhIridiumMintPos, 128);

                MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(ic2MintPos);
                PrimitiveMintMachineBlockEntity enhPrim =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(enhPrimPos);
                PrimitiveMintMachineBlockEntity enhPrimBlocked =
                        (PrimitiveMintMachineBlockEntity) level.getBlockEntity(enhPrimBlockedPos);
                MintMachineBlockEntity battMint = (MintMachineBlockEntity) level.getBlockEntity(enhBatteryMintPos);
                MintMachineBlockEntity iridMint = (MintMachineBlockEntity) level.getBlockEntity(enhIridiumMintPos);
                Container batBox = (Container) level.getBlockEntity(ic2BatBoxPos);
                CooperationHubBlockEntity hub = (CooperationHubBlockEntity) level.getBlockEntity(enhancedHubPos);

                ItemStack mintedOut = mint.getItem(MintMachineBlockEntity.SLOT_OUTPUT);
                ItemStack primOut = enhPrim.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT);
                ItemStack battOut = battMint.getItem(MintMachineBlockEntity.SLOT_OUTPUT);
                ItemStack iridOut = iridMint.getItem(MintMachineBlockEntity.SLOT_OUTPUT);
                int termEu = CommTerminalItem.getEnergyFe(batBox.getItem(batBoxChargeSlot));
                boolean chunkActive = hub.isChunkLoaderActive();

                if (!mintedOut.isEmpty() && !primOut.isEmpty() && !battOut.isEmpty() && !iridOut.isEmpty()
                        && termEu > 0 && chunkActive) {
                    checks.check("ic2.mint_received_eu_over_cable", true, "storedFe=" + mint.storedFe());
                    checks.check("ic2.mint_outputs_canonical_ic2_coin",
                            "mhera:coin".equals(MneraNative.itemId(mintedOut)) && mintedOut.getCount() == 2,
                            "out=" + MneraNative.itemId(mintedOut) + " x" + mintedOut.getCount());
                    checks.check("ic2.primitive_mint_outputs_canonical_ic2_coin",
                            "mhera:coin".equals(MneraNative.itemId(primOut)) && primOut.getCount() == 2,
                            "out=" + MneraNative.itemId(primOut) + " x" + primOut.getCount());
                    checks.check("ic2.primitive_mint_blocks_ic2_alloy",
                            enhPrimBlocked.isBlockedByIndustrialTier()
                                    && enhPrimBlocked.progress() == 0
                                    && enhPrimBlocked.getItem(PrimitiveMintMachineBlockEntity.SLOT_OUTPUT).isEmpty(),
                            "blocked=" + enhPrimBlocked.isBlockedByIndustrialTier()
                                    + ", prog=" + enhPrimBlocked.progress());
                    checks.check("ic2.mint_battery_discharge_and_tin_recipe",
                            "mhera:coin".equals(MneraNative.itemId(battOut)) && battOut.getCount() == 2,
                            "out=" + MneraNative.itemId(battOut) + " x" + battOut.getCount()
                                    + ", storedFe=" + battMint.storedFe());
                    checks.check("ic2.mint_iridium_alloy_1000x",
                            "mnera:coin_1000".equals(MneraNative.itemId(iridOut)) && iridOut.getCount() == 1,
                            "out=" + MneraNative.itemId(iridOut) + " x" + iridOut.getCount());
                    checks.check("mixin.ic2_portable_gear_charges_comm_terminal",
                            termEu > 0, "terminalEu=" + termEu);
                    checks.check("lc2.hub_chunk_loading_upgrade_active", chunkActive);
                    List<String> nearbyTrera = TreraSoftBridge.findNearbyLogisticsStations(level, enhancedHubPos, 32);
                    checks.check("lc2.nearby_station_detected", !nearbyTrera.isEmpty(), "stations=" + nearbyTrera);

                    verifyCivicWorks(level);
                    writeIndustryFixture(level);
                    checks.check("enhanced.write.world_saved", server.saveEverything(false, true, true));
                    complete(server, null);
                } else if (ticks - stageStartTick > 450) {
                    throw new AssertionError("Enhanced stage 1 timed out: mintEu=" + mint.storedFe()
                            + ", mintedOut=" + mintedOut
                            + ", primOut=" + primOut
                            + ", battOut=" + battOut + " (battEu=" + battMint.storedFe() + ")"
                            + ", iridOut=" + iridOut + " (iridEu=" + iridMint.storedFe() + ")"
                            + ", termEu=" + termEu
                            + ", hubChunkActive=" + chunkActive);
                }
            }
            default -> complete(server, null);
        }
    }

    // =========================================================================
    // ENHANCED COLD-RESTART READ SUITE
    // =========================================================================

    private void runEnhancedRead(MinecraftServer server, ServerLevel level) {
        if (ticks < 10) {
            return;
        }
        CooperationHubBlockEntity hub = (CooperationHubBlockEntity) level.getBlockEntity(enhancedHubPos);
        MintMachineBlockEntity mint = (MintMachineBlockEntity) level.getBlockEntity(ic2MintPos);
        checks.check("enhanced.read.hub_chunk_loader_rearmed",
                hub != null && hub.hasChunkLoadingUpgrade() && hub.isChunkLoaderActive());
        checks.check("enhanced.read.mint_output_preserved",
                mint != null && "mhera:coin".equals(MneraNative.itemId(mint.getItem(MintMachineBlockEntity.SLOT_OUTPUT))));
        checks.check("enhanced.read.bank_preserved",
                MneraWorldManager.getData(level).bank().getOrCreatePersonal(PLAYER_A_UUID, "TycoonAlice").balance() == 8L);
        readIndustryFixture(level);
        checks.check("enhanced.read.world_saved", server.saveEverything(false, true, true));
        complete(server, null);
    }

    // Remote corner of the forced flat test area. The temporary record is never added to SavedData.
    private void verifyCivicWorks(ServerLevel level) throws ReflectiveOperationException {
        MoneteraSavedData data = MneraWorldManager.getData(level);
        BlockPos ground = new BlockPos(88, surfaceY - 1, 68);
        VillageRecord v = new VillageRecord(UUID.randomUUID(), MneraNative.dimensionId(level), "PublicWorks",
                new BlockPos3i(ground.getX(), surfaceY, ground.getZ()), BiomeStyle.PLAINS);
        LevelTerrainProbe terrain = new LevelTerrainProbe(level, data);
        Method tick = MneraWorldManager.class.getDeclaredMethod(
                "tickVillageConstruction", ServerLevel.class, MoneteraSavedData.class, VillageRecord.class);
        tick.setAccessible(true);

        ConstructionJob lamp = runCivic(level, v, terrain, tick, CivicProject.LIGHTING);
        BlockPos3i post = lamp.getOrigin();
        BlockPos light = new BlockPos(post.x(), post.y() + 3, post.z());
        checks.check("civic.lighting", level.getBlockState(light).is(Blocks.LANTERN)
                && level.getBlockState(light).canSurvive(level, light));

        BlockPos road = ground.east(7);
        level.setBlockAndUpdate(road, Blocks.DIRT_PATH.defaultBlockState());
        level.setBlockAndUpdate(road.east(3), Blocks.DIRT_PATH.defaultBlockState());
        runCivic(level, v, terrain, tick, CivicProject.ROAD_REPAIR);
        checks.check("civic.road_connected", level.getBlockState(road.east()).is(Blocks.DIRT_PATH)
                && level.getBlockState(road.east(2)).is(Blocks.DIRT_PATH));

        BlockPos hole = ground.west(8);
        BlockState rim = level.getBlockState(hole.north());
        level.setBlockAndUpdate(hole, Blocks.AIR.defaultBlockState());
        runCivic(level, v, terrain, tick, CivicProject.GRADING);
        checks.check("civic.shallow_hole_filled", level.getBlockState(hole).is(Blocks.DIRT)
                && level.getBlockState(hole.north()).equals(rim));

        BlockPos door = ground.south(8).above();
        for (BlockPos frame : List.of(door.east(), door.west(), door.above(2), door.north().below(), door.north().above(2))) {
            level.setBlockAndUpdate(frame, Blocks.OAK_PLANKS.defaultBlockState());
        }
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(door, BlockStateSpecParser.parse("minecraft:oak_door[facing=south,half=lower]"), flags);
        level.setBlock(door.above(), BlockStateSpecParser.parse("minecraft:oak_door[facing=south,half=upper]"), flags);
        runCivic(level, v, terrain, tick, CivicProject.HOUSE_EXTENSION);
        boolean open = true;
        for (int i = 1; i <= 3; i++) {
            BlockPos cell = door.south(i);
            open &= level.getBlockState(cell).isAir() && level.getBlockState(cell.above()).isAir()
                    && terrain.isWalkableSurface(cell.getX(), cell.getY() - 1, cell.getZ());
        }
        checks.check("civic.porch_accessible", open && level.getBlockState(door).is(Blocks.OAK_DOOR)
                && level.getBlockState(door.above()).is(Blocks.OAK_DOOR)
                && level.getBlockState(door.south(2).above(2)).is(Blocks.OAK_SLAB));
    }

    private ConstructionJob runCivic(ServerLevel level, VillageRecord v, LevelTerrainProbe terrain,
                                     Method tick, CivicProject kind) throws ReflectiveOperationException {
        String id = kind.offer().professionId();
        WorkplaceSpec spec = MneraDataLoader.workplaceCatalog().getAidById(id).orElseThrow();
        ExpansionPlanner planner = new ExpansionPlanner();
        var plan = CivicPlanner.planAid(planner, v, spec, WorkplaceSize.SMALL, terrain, "test", null);
        if (!planner.commitPlanWithPriority(v, plan, level.getGameTime(), true)) {
            throw new AssertionError("No live site for " + id + ": " + plan.failureReason());
        }
        ConstructionJob job = plan.job();
        int budget = (job.getTotalBlocks() + 1) * job.getTicksPerStep();
        while (!job.isCompleted() && !job.isBlocked() && budget-- > 0) {
            tick.invoke(null, level, MneraWorldManager.getData(level), v);
        }
        checks.check("civic.placed_" + id.substring(6), job.isCompleted() && job.getSpawnMarkers().isEmpty()
                        && job.getPlacements().stream().allMatch(p -> p.blockId().equals(
                                terrain.blockId(p.pos().x(), p.pos().y(), p.pos().z()))),
                id + " blocks=" + job.getPlacedCount() + "/" + job.getTotalBlocks() + ", blocked=" + job.isBlocked());
        return job;
    }

    private static int industryStackLimit(String id) {
        return MneraNative.itemExists(id) ? MneraNative.stack(id, 1).getMaxStackSize() : 0;
    }

    // A separate unloaded settlement uses the live registry, bank, ledger and native SavedData.
    // Only its production clock advances, leaving other fixtures and the global calendar unchanged.
    private void writeIndustryFixture(ServerLevel level) {
        MoneteraSavedData data = MneraWorldManager.getData(level);
        VillageRecord v = new VillageRecord(PRODUCTION_VILLAGE, MneraNative.dimensionId(level), "Foundry",
                new BlockPos3i(12_000, surfaceY, 12_000), BiomeStyle.PLAINS);
        v.establishPartnership(PRODUCTION_OWNER, null, 100L);
        v.setHubDeployed(true);
        v.setLevel(6);
        v.setPopulation(5);
        v.setEmploymentStats(new VillageEmploymentStats(5, 1, 4, true, Map.of(), level.getGameTime()));
        v.industry().updateWorkforce(4);
        v.setExpansionPaused(true);
        data.putVillage(v);
        BankAccountManager bank = data.bank();
        bank.getOrCreatePersonal(PRODUCTION_OWNER, "Foundry");
        checks.check("industry.seed", bank.deposit(PRODUCTION_OWNER, 100L, level.getGameTime(), "QA").success());
        data.syncMacroAccountTotals();
        long supply = data.economy().totalMoneySupply();
        String request = v.industry().revision() + "/4/1/40";
        String locked = VillageLabor.configure(v, true, request, bank, data.ledgerService(),
                0L, level.getGameTime(), MneraQaHarness::industryStackLimit);
        checks.check("industry.locked_at_six", "locked".equals(locked) && bank.getActiveBalance(PRODUCTION_OWNER) == 100);
        v.setLevel(7);
        if (MheraSoftBridge.isMheraLoaded()) {
            List<String> missing = List.of("fluid_cell", "copper_cable", "tin_plate", "iron_plate", "copper_plate",
                    "bronze_plate", "insulated_copper_cable").stream()
                    .filter(id -> industryStackLimit("mhera:" + id) < 1).toList();
            checks.check("industry.manufacturing_registry", missing.isEmpty(), "missing=" + missing);
        }
        String reserve = v.industry().revision() + "/reserve/";
        String saved = VillageLabor.configure(v, true, reserve + "0/61", bank, data.ledgerService(),
                0L, level.getGameTime(), MneraQaHarness::industryStackLimit, PRODUCTION_OWNER);
        String denied = VillageLabor.configure(v, true, request, bank, data.ledgerService(),
                0L, level.getGameTime(), MneraQaHarness::industryStackLimit, PRODUCTION_OWNER);
        checks.check("industry.reserve_rejects_low_balance",
                "reserve_saved".equals(saved) && "reserve".equals(denied)
                        && bank.getActiveBalance(PRODUCTION_OWNER) == 100 && v.getVillageBalance() == 100,
                saved + ", " + denied);
        checks.check("industry.reserve_allows_exact_floor", "reserve_saved".equals(VillageLabor.configure(
                v, true, reserve + "1/60", bank, data.ledgerService(), 0L, level.getGameTime(),
                MneraQaHarness::industryStackLimit, PRODUCTION_OWNER)));
        String hired = VillageLabor.configure(v, true, request, bank, data.ledgerService(),
                0L, level.getGameTime(), MneraQaHarness::industryStackLimit);
        String replay = VillageLabor.configure(v, true, request, bank, data.ledgerService(),
                0L, level.getGameTime(), MneraQaHarness::industryStackLimit);
        var order = v.industry().snapshot(v, 0L);
        String item = (String) order.get("item");
        int total = (int) order.get("quantity");
        checks.check("industry.paid_once_before_work", "ok".equals(hired) && "stale".equals(replay)
                        && bank.getActiveBalance(PRODUCTION_OWNER) == 60L && v.getVillageBalance() == 140L
                        && data.economy().totalMoneySupply() == supply && total >= 4
                        && v.getStorage().countInOutbound(item) == 0, hired + ", " + replay + ", total=" + total);
        checks.check("industry.manufacturing_at_seven", "manufacturing".equals(order.get("trait"))
                        && item.startsWith(MheraSoftBridge.isMheraLoaded() ? "mhera:" : "minecraft:")
                        && industryStackLimit(item) > 0, item);
        for (long at : List.of(6_000L, 12_000L)) {
            VillageLabor.tick(v, bank, data.ledgerService(), at, level.getGameTime(), MneraQaHarness::industryStackLimit);
            int count = v.getStorage().countInOutbound(item);
            checks.check("industry.gradual_" + at, count == total * at / 24_000L
                            && v.getStorage().countInInbound(item) == 0, item + " x" + count);
        }
        // Keep a closed period and an unfinished receipt in the actual server save.
        var macro = data.economy();
        macro.advanceDemandCycle(level.getGameTime());
        macro.recordTrade("minecraft:carrot", 3, 6, true, 19);
        macro.advanceDemandCycle(level.getGameTime());
        macro.recordTrade("minecraft:potato", 2, 5, false, 13);
        checks.check("market.write_closed_week", macro.marketWeek().tradeBalance() == 19);
        data.setDirty();
    }

    private void readIndustryFixture(ServerLevel level) {
        MoneteraSavedData data = MneraWorldManager.getData(level);
        VillageRecord v = data.getVillage(PRODUCTION_VILLAGE).orElseThrow();
        var macro = data.economy();
        var history = macro.history();
        checks.check("market.read_closed_week", macro.marketWeek().tradeBalance() == 19 && !history.isEmpty()
                && Math.abs(macro.computeCpi() - history.get(history.size() - 1).cpiIndex()) < 1e-10);
        macro.advanceDemandCycle(level.getGameTime());
        checks.check("market.read_pending_trade", macro.marketWeek().tradeBalance() == -13);
        var progress = v.industry().snapshot(v, 12_000L);
        var account = JsonLite.asObject(VillageLabor.snapshot(v, true, MneraDataLoader.config(), null, 12_000L,
                data.bank(), data.allVillages(), PRODUCTION_OWNER).get("industry"));
        checks.check("industry.read_reserve", JsonLite.getLong(account, "reserve", -1L) == 60L
                && JsonLite.getLong(account, "accountDaily", -1L) == 40L
                && JsonLite.getLong(account, "renewalDays", -1L) == 0L, account.toString());
        String item = (String) progress.get("item");
        int total = (int) progress.get("quantity");
        checks.check("industry.read_paid_shift", v.industry().workers() == 4 && total >= 4
                        && "manufacturing".equals(progress.get("batchTrait"))
                        && (int) progress.get("delivered") == total / 2
                        && v.getStorage().countInOutbound(item) == total / 2
                        && data.bank().getActiveBalance(PRODUCTION_OWNER) == 60L && v.getVillageBalance() == 140L,
                progress.toString());
        var first = v.getStorage().getSlot(CooperationHubStorage.OUTBOUND_START).orElseThrow();
        var liveProduct = MneraNative.fromSlotStack(first, level.registryAccess());
        var resold = MneraNative.toSlotStack(liveProduct, level.registryAccess());
        checks.check("industry.payroll_tag_persists", resold != null
                && PRODUCTION_VILLAGE.equals(com.monetera.mnera.village.PayrollDelivery.source(resold.nbtJson()))
                && v.finance().recoverable(item) == 40L, String.valueOf(resold));
        String stop = VillageLabor.configure(v, true, v.industry().revision() + "/0/0/0", data.bank(),
                data.ledgerService(), 12_000L, level.getGameTime(), MneraQaHarness::industryStackLimit);
        checks.check("industry.stop_preserves_prepaid_work", "ok".equals(stop) && !v.industry().hired()
                && progress.get("original").equals(v.industry().snapshot(v, 12_000L).get("trait")));
        for (long at : List.of(12_000L, 24_000L, 168_000L)) {
            VillageLabor.tick(v, data.bank(), data.ledgerService(), at, level.getGameTime(),
                    MneraQaHarness::industryStackLimit);
        }
        checks.check("industry.delivered_once_after_restart", v.getStorage().countInOutbound(item) == total
                        && data.bank().getActiveBalance(PRODUCTION_OWNER) == 60L && v.getVillageBalance() == 140L,
                item + " x" + v.getStorage().countInOutbound(item));
        checkCrossVillageSettlement(level, data, v, item);
        data.setDirty();
    }

    private void checkCrossVillageSettlement(ServerLevel level, MoneteraSavedData data,
            VillageRecord origin, String item) {
        VillageRecord buyer = new VillageRecord(UUID.randomUUID(), MneraNative.dimensionId(level), "Merchant",
                new BlockPos3i(15_000, surfaceY, 15_000), BiomeStyle.PLAINS);
        buyer.establishPartnership(PRODUCTION_OWNER, null, 0L);
        buyer.setHubDeployed(true);
        buyer.setPopulation(5);
        buyer.setEmploymentStats(new VillageEmploymentStats(5, 3, 2, true, Map.of(), 0));
        buyer.setLastStipendTick(0L);
        buyer.addOrder(new VillageTradeOrder("origin", OrderSide.VILLAGE_BUYS, item, "", "",
                10, 0, 20, 0, 2_000_000, false, false));
        data.putVillage(buyer);
        data.syncMacroAccountTotals();
        var finance = buyer.finance();
        finance.settleWeek(buyer, 168_000, 168_000, .45, data.ledgerService(), data.economy(), level.getGameTime());
        checks.check("finance.first_week", buyer.getVillageBalance() == 150 && finance.lastWeek().tax() == 19
                && finance.lastWeek().grant() == 131 && finance.weeklyIncome() == 19);
        checks.check("finance.no_duplicate_week", !finance.settleWeek(buyer, 168_000, 168_000, .45,
                data.ledgerService(), data.economy(), level.getGameTime()));
        for (int i = 0; i < 3; i++) {
            var taken = origin.getStorage().extractExternal(CooperationHubStorage.OUTBOUND_START, 1).orElseThrow();
            var live = MneraNative.fromSlotStack(taken, level.registryAccess());
            var inbound = MneraNative.toSlotStack(live, level.registryAccess());
            buyer.getStorage().insertExternal(inbound.itemId(), inbound.count(), inbound.nbtJson());
        }
        var api = data.peripheralApi();
        long supply = data.economy().totalMoneySupply();
        var sale = api.executeVillageOrder(PRODUCTION_OWNER, buyer.getVillageId(), "origin", 3, level.getGameTime());
        checks.check("finance.native_transfer_limited_to_cost", sale.success() && sale.totalUc() == 40
                && sale.executedQty() == 2 && finance.held(item) == 2 && origin.finance().recoverable(item) == 0,
                sale.toString());
        var retry = api.executeVillageOrder(PRODUCTION_OWNER, buyer.getVillageId(), "origin", 1, level.getGameTime());
        checks.check("finance.peripheral_cannot_cash_support", !retry.success()
                && buyer.getStorage().countInInbound(item) == 1 && buyer.getVillageBalance() == 110
                && data.bank().getActiveBalance(PRODUCTION_OWNER) == 100
                && data.economy().totalMoneySupply() == supply, retry.toString());
        data.setDirty();
    }

    private void complete(MinecraftServer server, Throwable failure) {
        if (finished) {
            return;
        }
        finished = true;
        if (failure != null) {
            LOGGER.error("[MNERA-QA] FAILED ({}/{} at tick {}): {}", profile, phase, ticks, failure.toString(), failure);
        } else {
            LOGGER.info("[MNERA-QA] PASSED ({}/{}) {} checks in {} ticks", profile, phase, checks.passedCount(), ticks);
        }
        try {
            checks.writeReports(profile, phase, ticks, failure);
        } catch (IOException e) {
            LOGGER.error("[MNERA-QA] Failed writing QA report", e);
        } finally {
            server.halt(false);
        }
    }
}
