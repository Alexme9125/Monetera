package com.monetera.mnera.compat;

import com.machinera.mhera.energy.graph.EnergyGraph;
import com.machinera.mhera.gameplay.EnergyNetwork;
import com.machinera.mhera.gameplay.PortableGear;
import com.machinera.mhera.platform.CapabilityFacade;
import com.machinera.mhera.power.EuBuffer;
import com.machinera.mhera.power.WorldPowerPort;
import com.machinera.mhera.world.MachineAutomation;
import com.monetera.mnera.blockentity.MneraEuSink;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.platform.MneraNative;
import java.lang.reflect.Method;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * Isolated soft-dependency bridge to Machinera ({@code ic2}).
 *
 * <p>ALL direct references to {@code com.machinera.mhera.*} live exclusively inside the private
 * nested class {@link Loaded}, which the JVM never loads unless {@link #isMheraLoaded()} returns
 * {@code true}. This guarantees Mnera runs cleanly without IC2 installed.
 */
public final class MheraSoftBridge {

    private static Boolean cachedLoaded;

    private MheraSoftBridge() {
    }

    /** Returns {@code true} if {@code ic2} is loaded at runtime. */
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

    /** Registers a {@link MneraEuSink} on IC2's {@code EnergyNetwork} if IC2 is loaded. */
    public static void connectEuSink(ServerLevel level, MneraEuSink sink) {
        if (isMheraLoaded() && level != null && sink != null) {
            Loaded.connect(level, sink);
        }
    }

    /** Unregisters a {@link MneraEuSink} from IC2's {@code EnergyNetwork} if IC2 is loaded. */
    public static void disconnectEuSink(ServerLevel level, MneraEuSink sink) {
        if (isMheraLoaded() && level != null && sink != null) {
            Loaded.disconnect(level, sink);
        }
    }

    /** Returns {@code true} if {@code stack} is an IC2 portable battery dischargeable at {@code tier}. */
    public static boolean canDischargeBattery(ItemStack stack, int tier) {
        if (!isMheraLoaded() || stack == null || stack.isEmpty()) {
            return false;
        }
        return Loaded.canDischarge(stack, tier);
    }

    /** Discharges up to {@code requestedEu} from an IC2 battery stack, returning accepted EU. */
    public static double dischargeBattery(ItemStack stack, double requestedEu, int tier) {
        if (!isMheraLoaded() || stack == null || stack.isEmpty() || requestedEu <= 0.0) {
            return 0.0;
        }
        return Loaded.discharge(stack, requestedEu, requestedEu, tier);
    }

    /**
     * Discharges an IC2 battery (rechargeable or {@code ic2:single_use_battery}) using the
     * machine's full free buffer room and total capacity so single-use 1,200 EU batteries
     * discharge cleanly whenever {@code freeSpaceEu >= 1200} while rechargeable batteries
     * transfer at their own IC2 tier rate.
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

    /** Resolves configured ejector faces from installed IC2 ejector or advanced ejector upgrades. */
    public static List<Direction> resolveEjectorFaces(List<ItemStack> upgrades) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty()) {
            return List.of();
        }
        return Loaded.resolveFaces(upgrades, "mhera:ejector_upgrade", "mhera:advanced_ejector_upgrade");
    }

    /** Resolves configured pulling faces from installed IC2 pulling or advanced pulling upgrades. */
    public static List<Direction> resolvePullingFaces(List<ItemStack> upgrades) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty()) {
            return List.of();
        }
        return Loaded.resolveFaces(upgrades, "mhera:pulling_upgrade", "mhera:advanced_pulling_upgrade");
    }

    /** Returns {@code true} if {@code candidate} passes installed ejector/pulling upgrade filters. */
    public static boolean matchesUpgradeFilter(List<ItemStack> upgrades, boolean ejector, ItemStack candidate) {
        if (!isMheraLoaded() || upgrades == null || upgrades.isEmpty() || candidate == null || candidate.isEmpty()) {
            return true;
        }
        return Loaded.matchesFilter(
                upgrades,
                ejector ? "mhera:ejector_upgrade" : "mhera:pulling_upgrade",
                ejector ? "mhera:advanced_ejector_upgrade" : "mhera:advanced_pulling_upgrade",
                candidate
        );
    }

    /**
     * Handles IC2 Wrench / Electric Wrench and any standard common-tagged wrench
     * ({@code #c:tools/wrench}, {@code #c:wrenches}, {@code #forge:tools/wrench}) right-click
     * rotation and shift-right-click dismantling on Mnera machines, properly deducting wrench
     * durability or electric wrench EU charge in Survival mode. Safe even if IC2 is absent.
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
        boolean isElectric = "mhera:electric_wrench".equals(id);
        boolean isWrench = isElectric
                || "mhera:wrench".equals(id)
                || CommonTagAliases.isWrenchTag(id, MneraNative::itemIdHasTag);
        if (!isWrench) {
            return false;
        }
        if (level.isClientSide()) {
            return true;
        }
        boolean creative = player != null && player.isCreative();
        EquipmentSlot slot = (player != null && player.getOffhandItem() == held)
                ? EquipmentSlot.OFFHAND
                : EquipmentSlot.MAINHAND;
        if (player != null && player.isShiftKeyDown()) {
            if (!consumeWrenchCost(held, isElectric, creative, player, slot)) {
                return false;
            }
            level.destroyBlock(pos, true, player);
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.1f);
            return true;
        }
        if (state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            if (!consumeWrenchCost(held, isElectric, creative, player, slot)) {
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
            boolean creative,
            Player player,
            EquipmentSlot slot
    ) {
        if (creative) {
            return true;
        }
        if (isElectric) {
            return isMheraLoaded() && Loaded.spendElectricWrench(held, 100.0);
        }
        if (player != null && held.isDamageableItem()) {
            held.hurtAndBreak(1, player, slot);
        }
        return true;
    }

    /**
     * Lazy inner holder loaded ONLY when {@code ic2} is confirmed present in {@link ModList}.
     */
    private static final class Loaded {

        private static final EnergyGraph.Ports ALL_SINK_PORTS = new EnergyGraph.Ports(
                EnumSet.allOf(CapabilityFacade.Face.class),
                Set.of(),
                false
        );

        private static final Map<MneraEuSink, WorldPowerPort> PORTS =
                Collections.synchronizedMap(new WeakHashMap<>());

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

        private static volatile Method automationMatchesFilterMethod;
        private static volatile boolean automationMatchesFilterResolved;
        private static volatile Method automationSettingsMethod;
        private static volatile Method settingsMatchesMethod;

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
            return PortableGear.spend(stack, eu);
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
                String basicUpgradeId,
                String advancedUpgradeId,
                ItemStack candidate
        ) {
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
                    if (matchesAdvancedUpgrade(s, candidate)) {
                        return true;
                    }
                }
            }
            return !hasAdvanced;
        }

        private static boolean matchesAdvancedUpgrade(ItemStack upgrade, ItemStack candidate) {
            try {
                if (!automationMatchesFilterResolved) {
                    try {
                        automationMatchesFilterMethod = MachineAutomation.class.getMethod(
                                "matchesFilter", ItemStack.class, ItemStack.class
                        );
                    } catch (NoSuchMethodException ignored) {
                        automationMatchesFilterMethod = null;
                    }
                    automationMatchesFilterResolved = true;
                }
                if (automationMatchesFilterMethod != null) {
                    Object res = automationMatchesFilterMethod.invoke(null, upgrade, candidate);
                    return !(res instanceof Boolean b) || b;
                }
                if (automationSettingsMethod == null) {
                    Method m = MachineAutomation.class.getDeclaredMethod("settings", ItemStack.class);
                    m.setAccessible(true);
                    automationSettingsMethod = m;
                }
                Object settings = automationSettingsMethod.invoke(null, upgrade);
                if (settings == null) {
                    return true;
                }
                if (settingsMatchesMethod == null) {
                    Method m = settings.getClass().getDeclaredMethod("matches", ItemStack.class);
                    m.setAccessible(true);
                    settingsMatchesMethod = m;
                }
                Object res = settingsMatchesMethod.invoke(settings, candidate);
                return !(res instanceof Boolean b) || b;
            } catch (Throwable ignored) {
                return true;
            }
        }
    }
}
