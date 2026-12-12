package com.monetera.mnera.compat;

import com.machinera.mhera.content.ProcessingMachine;
import com.machinera.mhera.content.UpgradeIds;
import com.machinera.mhera.energy.graph.EnergyGraph;
import com.machinera.mhera.gameplay.EnergyNetwork;
import com.machinera.mhera.gameplay.PortableGear;
import com.machinera.mhera.industrial.WorkshopOutput;
import com.machinera.mhera.industrial.WorkshopRecipe;
import com.machinera.mhera.industrial.WorkshopRecipeRegistry;
import com.machinera.mhera.platform.CapabilityFacade;
import com.machinera.mhera.power.EuBuffer;
import com.machinera.mhera.power.EuItem;
import com.machinera.mhera.power.EuItems;
import com.machinera.mhera.power.WorldPowerPort;
import com.machinera.mhera.world.MachineAutomation;
import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.blockentity.MneraEuSink;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Isolated zero-Mixin, zero-reflection soft-dependency bridge to Machinera ({@code mhera >= 3.0.0}).
 *
 * <p>ALL direct references to {@code com.machinera.mhera.*} live exclusively inside the private
 * nested class {@link Loaded}, which the JVM never loads unless {@link #isMheraLoaded()} returns
 * {@code true}. This guarantees Monetera runs 100% standalone without Machinera installed.
 */
public final class MheraSoftBridge {

    /** Electric wrench EU cost for rotating a machine face (matches Machinera {@code WrenchUse}). */
    public static final double ELECTRIC_WRENCH_ROTATE_EU = 100.0;

    /** Electric wrench EU cost for dismantling a machine block (matches Machinera {@code WrenchUse}). */
    public static final double ELECTRIC_WRENCH_DISMANTLE_EU = 1000.0;

    private static Boolean cachedLoaded;

    private MheraSoftBridge() {
    }

    /** Returns {@code true} if {@code mhera} is loaded at runtime. */
    public static boolean isMheraLoaded() {
        if (cachedLoaded == null) {
            try {
                cachedLoaded = ModList.get() != null && ModList.get().isLoaded("mhera");
            } catch (Throwable ignored) {
                cachedLoaded = false;
            }
        }
        return cachedLoaded;
    }

    /**
     * Installs zero-Mixin Machinera 3.0.0 hooks: recipe filters (Metal Former Cutting coin filter)
     * immediately during mod construction, and external {@code EuItems.registerAdapter} for
     * {@link CommTerminalItem} during {@link FMLCommonSetupEvent}.
     */
    public static void install(IEventBus modBus) {
        if (!isMheraLoaded()) {
            return;
        }
        Loaded.registerRecipeFilters();
        if (modBus != null) {
            modBus.addListener(FMLCommonSetupEvent.class, event ->
                    event.enqueueWork(() -> Loaded.registerTerminalAdapter(MneraRegistries.COMM_TERMINAL_ITEM.get()))
            );
        }
    }

    /** Invalidates Machinera's cached workshop recipe lists after config or datapack reloads. */
    public static void invalidateWorkshopRecipeCache() {
        if (isMheraLoaded()) {
            Loaded.invalidateWorkshopRecipeCache();
        }
    }

    /**
     * Returns {@code true} if Machinera is loaded and {@code be} natively implements Machinera's
     * {@code EuBuffer} (so Monetera HUD plugins can avoid duplicating Machinera's EU probe line).
     */
    public static boolean isEuBufferBlockEntity(BlockEntity be) {
        return isMheraLoaded() && be != null && Loaded.isEuBuffer(be);
    }

    /** Registers a {@link MneraEuSink} on Machinera's {@code EnergyNetwork} if Machinera is loaded. */
    public static void connectEuSink(ServerLevel level, MneraEuSink sink) {
        if (isMheraLoaded() && level != null && sink != null) {
            Loaded.connect(level, sink);
        }
    }

    /** Unregisters a {@link MneraEuSink} from Machinera's {@code EnergyNetwork} if Machinera is loaded. */
    public static void disconnectEuSink(ServerLevel level, MneraEuSink sink) {
        if (isMheraLoaded() && level != null && sink != null) {
            Loaded.disconnect(level, sink);
        }
    }

    /** Returns {@code true} if {@code stack} is a Machinera portable battery dischargeable at {@code tier}. */
    public static boolean canDischargeBattery(ItemStack stack, int tier) {
        if (!isMheraLoaded() || stack == null || stack.isEmpty()) {
            return false;
        }
        return Loaded.canDischarge(stack, tier);
    }

    /** Discharges up to {@code requestedEu} from a Machinera battery stack, returning accepted EU. */
    public static double dischargeBattery(ItemStack stack, double requestedEu, int tier) {
        if (!isMheraLoaded() || stack == null || stack.isEmpty() || requestedEu <= 0.0) {
            return 0.0;
        }
        return Loaded.discharge(stack, requestedEu, requestedEu, tier);
    }

    /**
     * Discharges a Machinera battery (rechargeable or {@code mhera:single_use_battery}) using the
     * machine's full free buffer room and total capacity so single-use 1,200 EU batteries
     * discharge cleanly whenever {@code freeSpaceEu >= 1200} while rechargeable batteries
     * transfer at their own Machinera tier rate.
     */
    public static double dischargeBattery(
            ItemStack stack,
            double freeSpaceEu,
            double machineCapacityEu,
            int tier
    ) {
        if (!isMheraLoaded() || stack == null || stack.isEmpty() || freeSpaceEu <= 0.0) {
            return 0.0;
        }
        return Loaded.discharge(stack, freeSpaceEu, Math.max(freeSpaceEu, machineCapacityEu), tier);
    }

    /** Resolves configured ejector faces from installed Machinera ejector or advanced ejector upgrades. */
    public static List<Direction> resolveEjectorFaces(List<ItemStack> upgrades) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty()) {
            return List.of();
        }
        return Loaded.resolveEjectorFaces(upgrades);
    }

    /** Resolves configured pulling faces from installed Machinera pulling or advanced pulling upgrades. */
    public static List<Direction> resolvePullingFaces(List<ItemStack> upgrades) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty()) {
            return List.of();
        }
        return Loaded.resolvePullingFaces(upgrades);
    }

    /** Returns {@code true} if {@code candidate} passes installed ejector/pulling upgrade filters. */
    public static boolean matchesUpgradeFilter(List<ItemStack> upgrades, boolean ejector, ItemStack candidate) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty() || candidate == null || candidate.isEmpty()) {
            return true;
        }
        return Loaded.matchesFilter(upgrades, ejector, candidate);
    }

    /**
     * Handles Machinera Wrench / Electric Wrench and any standard common-tagged wrench
     * ({@code #c:tools/wrench}, {@code #c:wrenches}, {@code #forge:tools/wrench}) right-click
     * rotation (100 EU) and shift-right-click dismantling (1,000 EU) on Monetera machines,
     * aligned with Forge / Machinera {@code WrenchUse} permissions and power costs.
     * Safe even when Machinera is absent.
     */
    public static boolean handleWrenchInteraction(
            Level level,
            BlockPos pos,
            BlockState state,
            Player player,
            ItemStack held,
            Direction hitFace
    ) {
        if (held == null || held.isEmpty()) {
            return false;
        }
        String id = MneraNative.itemId(held);
        boolean isWrench = "mhera:electric_wrench".equals(id)
                || "mhera:wrench".equals(id)
                || CommonTagAliases.isWrenchTag(id, MneraNative::itemIdHasTag);
        if (!isWrench) {
            return false;
        }
        if (player != null && (player.isSpectator()
                || !player.mayBuild()
                || !level.mayInteract(player, pos))) {
            return false;
        }
        if (MneraNative.isClientSide(level)) {
            return true;
        }
        boolean isElectric = "mhera:electric_wrench".equals(id)
                || (isMheraLoaded() && Loaded.isElectricWrench(held));
        boolean creative = player != null && player.isCreative();
        EquipmentSlot slot = (player != null && player.getOffhandItem() == held)
                ? EquipmentSlot.OFFHAND
                : EquipmentSlot.MAINHAND;
        if (player != null && player.isShiftKeyDown()) {
            if (!consumeWrenchCost(held, isElectric, ELECTRIC_WRENCH_DISMANTLE_EU, creative, player, slot)) {
                return false;
            }
            level.destroyBlock(pos, true, player);
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.1f);
            return true;
        }
        if (state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            if (!consumeWrenchCost(held, isElectric, ELECTRIC_WRENCH_ROTATE_EU, creative, player, slot)) {
                return false;
            }
            Direction target = hitFace.getAxis().isHorizontal()
                    ? hitFace
                    : state.getValue(HorizontalDirectionalBlock.FACING).getClockWise();
            if (target == state.getValue(HorizontalDirectionalBlock.FACING)) {
                target = target.getClockWise();
            }
            level.setBlock(pos, state.setValue(HorizontalDirectionalBlock.FACING, target), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6f, 1.2f);
            return true;
        }
        return false;
    }

    private static boolean consumeWrenchCost(
            ItemStack held,
            boolean isElectric,
            double electricCostEu,
            boolean creative,
            Player player,
            EquipmentSlot slot
    ) {
        if (creative) {
            return true;
        }
        if (isElectric) {
            return isMheraLoaded() && Loaded.spendElectricWrench(held, electricCostEu);
        }
        if (player != null && held.isDamageableItem()) {
            held.hurtAndBreak(1, player, slot);
        }
        return true;
    }

    /**
     * Lazy inner holder loaded ONLY when {@code mhera} is confirmed present in {@link ModList}.
     */
    private static final class Loaded {
        private static boolean unused(ItemStack stack) {
            return com.machinera.mhera.industrial.PowerPlatform.reactorUse(stack) == 0;
        }


        private static final EnergyGraph.Ports ALL_SINK_PORTS = new EnergyGraph.Ports(
                EnumSet.allOf(CapabilityFacade.Face.class),
                Set.of(),
                false
        );

        private static final Map<MneraEuSink, WorldPowerPort> PORTS =
                Collections.synchronizedMap(new WeakHashMap<>());

        private static volatile boolean filtersRegistered = false;
        private static volatile boolean terminalAdapterRegistered = false;

        private static synchronized void registerRecipeFilters() {
            if (filtersRegistered) {
                return;
            }
            filtersRegistered = true;

            ProcessingMachine.registerRecipeFilter((machine, recipe) -> {
                if (!MneraDataLoader.config().disableMheraMetalFormerCoinRecipe()) {
                    return true;
                }
                return !(WorkshopRecipeRegistry.METAL_FORMER_CUTTING.equals(machine)
                        && recipe != null
                        && CurrencyDenomination.MHERA_COIN_ID.equals(recipe.output()));
            });

            WorkshopRecipeRegistry.registerFilter((machineType, recipe) -> {
                if (!MneraDataLoader.config().disableMheraMetalFormerCoinRecipe()) {
                    return true;
                }
                if (!WorkshopRecipeRegistry.METAL_FORMER_CUTTING.equals(machineType) || recipe == null) {
                    return true;
                }
                return !producesMheraCoin(recipe);
            });
            WorkshopRecipeRegistry.invalidateCache();
        }

        private static boolean producesMheraCoin(WorkshopRecipe recipe) {
            for (WorkshopOutput out : recipe.outputs()) {
                if (out != null && CurrencyDenomination.MHERA_COIN_ID.equals(out.id())) {
                    return true;
                }
            }
            return false;
        }

        private static void invalidateWorkshopRecipeCache() {
            WorkshopRecipeRegistry.invalidateCache();
        }

        private static synchronized void registerTerminalAdapter(Item terminalItem) {
            if (terminalAdapterRegistered || terminalItem == null) {
                return;
            }
            terminalAdapterRegistered = true;
            EuItems.registerAdapter(terminalItem, new EuItem() {
                @Override
                public double getStoredEu(ItemStack stack) {
                    return CommTerminalItem.getEnergyEu(stack);
                }

                @Override
                public void setStoredEu(ItemStack stack, double eu) {
                    CommTerminalItem.setEnergyEu(stack, (int) Math.floor(Math.max(0.0, eu)));
                }

                @Override
                public double getMaxEu(ItemStack stack) {
                    return TriModePowerMath.TERMINAL_MAX_CAPACITY_EU;
                }

                @Override
                public double getTransferLimit(ItemStack stack) {
                    return TriModePowerMath.TERMINAL_CHARGE_RATE_EU_PER_TICK;
                }

                @Override
                public int getEuTier(ItemStack stack) {
                    return TriModePowerMath.TERMINAL_MIN_CHARGE_TIER;
                }

                @Override
                public boolean canProvideEu(ItemStack stack) {
                    return false;
                }

                @Override
                public boolean acceptsEuCharge(ItemStack stack) {
                    return true;
                }

                @Override
                public int euPowerSlotLimit(ItemStack stack) {
                    return 1;
                }

                @Override
                public double chargeEu(ItemStack stack, double offered, int tier) {
                    if (stack == null || stack.isEmpty() || offered <= 0.0
                            || tier < TriModePowerMath.TERMINAL_MIN_CHARGE_TIER) {
                        return 0.0;
                    }
                    int floored = (int) Math.min(
                            Math.floor(offered),
                            TriModePowerMath.TERMINAL_CHARGE_RATE_EU_PER_TICK
                    );
                    if (floored <= 0) {
                        return 0.0;
                    }
                    return CommTerminalItem.chargeEu(stack, floored);
                }

                @Override
                public boolean spendEu(ItemStack stack, double eu) {
                    if (stack == null || stack.isEmpty()) {
                        return false;
                    }
                    if (eu <= 0.0) {
                        return true;
                    }
                    int cost = (int) Math.ceil(eu);
                    int current = CommTerminalItem.getEnergyEu(stack);
                    if (current < cost) {
                        return false;
                    }
                    CommTerminalItem.setEnergyEu(stack, current - cost);
                    return true;
                }
            });
        }

        private static boolean isEuBuffer(BlockEntity be) {
            return be instanceof EuBuffer;
        }

        private static boolean isElectricWrench(ItemStack stack) {
            return EuItems.resolve(stack) != null;
        }

        private static void connect(ServerLevel level, MneraEuSink sink) {
            WorldPowerPort port = PORTS.computeIfAbsent(sink, Loaded::wrapSink);
            EnergyNetwork.load(level, port);
        }

        private static void disconnect(ServerLevel level, MneraEuSink sink) {
            WorldPowerPort port = PORTS.remove(sink);
            if (port != null) {
                EnergyNetwork.unload(level, port);
            }
        }

        private static final class EuSinkAdapter implements WorldPowerPort, EuBuffer {
            private final MneraEuSink sink;

            private EuSinkAdapter(MneraEuSink sink) {
                this.sink = sink;
            }

            @Override
            public BlockPos getBlockPos() {
                return sink.getBlockPos();
            }

            @Override
            public boolean isRemoved() {
                return sink.isRemoved();
            }

            @Override
            public boolean ranThisTick(ServerLevel level) {
                return sink.ranThisTick(level);
            }

            @Override
            public EnergyGraph.Ports energyPorts() {
                return ALL_SINK_PORTS;
            }

            @Override
            public boolean source() {
                return false;
            }

            @Override
            public double receive(double offered) {
                return sink.receiveEu(offered);
            }

            @Override
            public double packetLimit() {
                return sink.packetLimitEu();
            }

            @Override
            public EuBuffer.Reading bufferedEu() {
                return new EuBuffer.Reading(sink.storedEu(), sink.maxCapacityEu());
            }
        }

        private static WorldPowerPort wrapSink(MneraEuSink sink) {
            return new EuSinkAdapter(sink);
        }

        private static boolean spendElectricWrench(ItemStack stack, double eu) {
            return EuItems.spend(stack, eu);
        }

        private static boolean canDischarge(ItemStack stack, int tier) {
            return PortableGear.canDischarge(stack, Math.max(1, tier));
        }

        private static double discharge(ItemStack stack, double freeSpaceEu, double capacityEu, int tier) {
            int clampedTier = Math.max(1, tier);
            if (!PortableGear.canDischarge(stack, clampedTier)) {
                return 0.0;
            }
            return PortableGear.discharge(stack, freeSpaceEu, capacityEu, clampedTier);
        }

        private static List<Direction> resolveEjectorFaces(List<ItemStack> upgrades) {
            return resolveFaces(upgrades, UpgradeIds.EJECTOR, UpgradeIds.ADVANCED_EJECTOR);
        }

        private static List<Direction> resolvePullingFaces(List<ItemStack> upgrades) {
            return resolveFaces(upgrades, UpgradeIds.PULLING, UpgradeIds.ADVANCED_PULLING);
        }

        private static List<Direction> resolveFaces(
                List<ItemStack> upgrades,
                String basicUpgradeId,
                String advancedUpgradeId
        ) {
            Set<Direction> result = new LinkedHashSet<>();
            for (ItemStack s : upgrades) {
                if (s == null || s.isEmpty()) {
                    continue;
                }
                String id = MneraNative.itemId(s);
                if (basicUpgradeId.equals(id) || advancedUpgradeId.equals(id)) {
                    List<Direction> configured = MachineAutomation.faces(s);
                    if (configured != null && !configured.isEmpty()) {
                        result.addAll(configured);
                    } else {
                        Collections.addAll(result, Direction.values());
                    }
                }
            }
            return new ArrayList<>(result);
        }

        private static boolean matchesFilter(
                List<ItemStack> upgrades,
                boolean ejector,
                ItemStack candidate
        ) {
            String basicUpgradeId = ejector ? UpgradeIds.EJECTOR : UpgradeIds.PULLING;
            String advancedUpgradeId = ejector ? UpgradeIds.ADVANCED_EJECTOR : UpgradeIds.ADVANCED_PULLING;
            boolean hasAdvanced = false;
            for (ItemStack s : upgrades) {
                if (s == null || s.isEmpty()) {
                    continue;
                }
                String id = MneraNative.itemId(s);
                if (basicUpgradeId.equals(id)) {
                    return true;
                }
                if (advancedUpgradeId.equals(id)) {
                    hasAdvanced = true;
                    if (MachineAutomation.matchesFilter(s, candidate)) {
                        return true;
                    }
                }
            }
            return !hasAdvanced;
        }
    }
    /** Accepts intact hardware regardless of stored energy, but rejects damage and reactor use. */
    public static boolean tradeConditionOk(ItemStack stack) {
        return !stack.isEmpty() && stack.getDamageValue() == 0
                && (!isMheraLoaded() || Loaded.unused(stack));
    }

}
