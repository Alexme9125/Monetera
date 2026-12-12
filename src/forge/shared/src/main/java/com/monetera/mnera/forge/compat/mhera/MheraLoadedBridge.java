package com.monetera.mnera.forge.compat.mhera;

import com.machinera.mhera.content.ProcessingMachine;
import com.machinera.mhera.content.UpgradeIds;
import com.machinera.mhera.energy.graph.EnergyGraph;
import com.machinera.mhera.forge.equipment.ForgeGear;
import com.machinera.mhera.industrial.WorkshopOutput;
import com.machinera.mhera.industrial.WorkshopRecipeRegistry;
import com.machinera.mhera.platform.CapabilityFacade;
import com.machinera.mhera.power.EuBuffer;
import com.machinera.mhera.power.EuItem;
import com.machinera.mhera.power.EuItems;
import com.machinera.mhera.power.WorldEnergy;
import com.machinera.mhera.power.WorldPowerPort;
import com.machinera.mhera.world.MachineAutomation;
import com.machinera.mhera.wrench.WrenchTarget;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.block.AtmMachineBlock;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.block.MintMachineBlock;
import com.monetera.mnera.forge.block.MintMachineBlockEntity;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Isolated Machinera ({@code mhera >= 3.0.0}) runtime adapter for Forge 1.19.2.
 *
 * <p>NEVER classloaded unless {@code ModList.get().isLoaded("mhera")} is {@code true}
 * (strictly gated behind {@link com.monetera.mnera.forge.compat.MheraBridge}). Uses zero Mixins
 * and zero private reflection, binding exclusively to Machinera 3.0.0 public APIs.
 */
public final class MheraLoadedBridge {
    /** Tests the registered reactor wear counter only when Machinera is installed. */
    public static boolean unused(ItemStack stack) {
        return com.machinera.mhera.industrial.PowerPlatform.reactorUse(stack) == 0;
    }


    private static final EnergyGraph.Ports ALL_FACE_SINK =
            new EnergyGraph.Ports(EnumSet.allOf(CapabilityFacade.Face.class), Set.of(), false);

    private static final AtomicBoolean HOOKS_REGISTERED = new AtomicBoolean(false);

    private MheraLoadedBridge() {
    }

    /**
     * Registers Monetera's Comm Terminal {@link EuItem} adapter and dynamic Metal Former coin
     * recipe filters with Machinera 3.0.0 public registries.
     */
    public static void initCommonSetup() {
        if (!HOOKS_REGISTERED.compareAndSet(false, true)) {
            return;
        }

        // 1. Register CommTerminalItem as an external EuItem adapter (zero subclassing -> 100% standalone safe)
        EuItems.registerAdapter(MneraForgeRegistries.COMM_TERMINAL.get(), new EuItem() {
            @Override
            public double getStoredEu(ItemStack stack) {
                return CommTerminalItem.getStoredEu(stack);
            }

            @Override
            public void setStoredEu(ItemStack stack, double eu) {
                CommTerminalItem.setStoredEu(stack, (int) Math.floor(Math.max(0.0, eu)));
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
                return 2;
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
            public double chargeEu(ItemStack stack, double offer, int tier) {
                if (stack == null || stack.isEmpty() || stack.getCount() != 1 || offer <= 0.0 || tier < 1) {
                    return 0.0;
                }
                int stored = CommTerminalItem.getStoredEu(stack);
                int space = TriModePowerMath.TERMINAL_MAX_CAPACITY_EU - stored;
                if (space <= 0) {
                    return 0.0;
                }
                int maxTransfer = Math.min(space, TriModePowerMath.TERMINAL_CHARGE_RATE_EU_PER_TICK);
                int accepted = (int) Math.min(maxTransfer, Math.floor(offer));
                if (accepted > 0) {
                    CommTerminalItem.setStoredEu(stack, stored + accepted);
                }
                return accepted;
            }
        });

        // 2. Dynamic ProcessingMachine recipe filter (returns true to keep, false to suppress)
        ProcessingMachine.registerRecipeFilter((machinePath, recipe) -> {
            if (!MneraRuntimeData.config().disableMheraMetalFormerCoinRecipe()) {
                return true;
            }
            if (!WorkshopRecipeRegistry.METAL_FORMER_CUTTING.equals(machinePath) || recipe == null) {
                return true;
            }
            return !CurrencyDenomination.MHERA_COIN_ID.equals(recipe.output());
        });

        // 3. Dynamic WorkshopRecipeRegistry filter (returns true to keep, false to suppress)
        WorkshopRecipeRegistry.registerFilter((machineType, recipe) -> {
            if (!MneraRuntimeData.config().disableMheraMetalFormerCoinRecipe()) {
                return true;
            }
            if (!WorkshopRecipeRegistry.METAL_FORMER_CUTTING.equals(machineType) || recipe == null) {
                return true;
            }
            List<WorkshopOutput> outputs = recipe.outputs();
            if (outputs != null) {
                for (WorkshopOutput out : outputs) {
                    if (out != null && CurrencyDenomination.MHERA_COIN_ID.equals(out.id())) {
                        return false;
                    }
                }
            }
            return true;
        });

        WorkshopRecipeRegistry.invalidateCache();
    }

    /** Invalidates Machinera's cached workshop recipes so live config changes apply immediately. */
    public static void invalidateWorkshopRecipeCache() {
        WorkshopRecipeRegistry.invalidateCache();
    }

    /** Returns {@code true} if {@code be} implements Machinera's {@link EuBuffer}. */
    public static boolean isEuBuffer(BlockEntity be) {
        return be instanceof EuBuffer;
    }

    public static Block createMintBlock() {
        return new MheraMintMachineBlock();
    }

    public static Block createAtmBlock() {
        return new MheraAtmMachineBlock();
    }

    public static MintMachineBlockEntity createMintBlockEntity(BlockPos pos, BlockState state) {
        return new MheraMintMachineBlockEntity(pos, state);
    }

    public static AtmMachineBlockEntity createAtmBlockEntity(BlockPos pos, BlockState state) {
        return new MheraAtmMachineBlockEntity(pos, state);
    }

    public static void connectPower(BlockEntity be) {
        WorldEnergy.connect(be);
    }

    public static void disconnectPower(BlockEntity be) {
        WorldEnergy.disconnect(be);
    }

    public static boolean canDischargeBattery(ItemStack stack, int tier) {
        return ForgeGear.canDischarge(stack, tier);
    }

    public static double dischargeBattery(ItemStack stack, double neededEu, int tier) {
        return ForgeGear.discharge(stack, neededEu, tier);
    }

    public static double dischargeBattery(ItemStack stack, double freeSpaceEu, double maxCapacityEu, int tier) {
        return ForgeGear.discharge(stack, freeSpaceEu, maxCapacityEu, tier);
    }

    public static List<Direction> resolveUpgradeFaces(ItemStack stack) {
        return MachineAutomation.faces(stack);
    }

    public static boolean matchesEjectorFilter(List<ItemStack> upgrades, ItemStack candidate) {
        return matchesUpgradeFilter(upgrades, UpgradeIds.EJECTOR, UpgradeIds.ADVANCED_EJECTOR, candidate);
    }

    public static boolean matchesPullingFilter(List<ItemStack> upgrades, ItemStack candidate) {
        return matchesUpgradeFilter(upgrades, UpgradeIds.PULLING, UpgradeIds.ADVANCED_PULLING, candidate);
    }

    public static boolean matchesUpgradeFilter(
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
            String id = MneraIds.itemId(s);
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

    /** Machinera Wrench-enabled Minting Machine block subclass (instantiated only when Machinera is loaded). */
    public static final class MheraMintMachineBlock extends MintMachineBlock implements WrenchTarget {
        @Override
        public boolean wrenchUsesLoot() {
            return true;
        }
    }

    /** Machinera Wrench-enabled ATM block subclass (instantiated only when Machinera is loaded). */
    public static final class MheraAtmMachineBlock extends AtmMachineBlock implements WrenchTarget {
        @Override
        public boolean wrenchUsesLoot() {
            return true;
        }
    }

    /** Machinera EU-enabled Minting Machine BlockEntity subclass (instantiated only when Machinera is loaded). */
    public static final class MheraMintMachineBlockEntity extends MintMachineBlockEntity
            implements WorldPowerPort, EuBuffer {

        public MheraMintMachineBlockEntity(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        public boolean ranThisTick(ServerLevel level) {
            return didRunThisTick(level);
        }

        @Override
        public EnergyGraph.Ports energyPorts() {
            return ALL_FACE_SINK;
        }

        @Override
        public double packetLimit() {
            return getMaxInputEuPerTick();
        }

        @Override
        public double receive(double offered) {
            return receiveEu(offered);
        }

        @Override
        public EuBuffer.Reading bufferedEu() {
            return new EuBuffer.Reading(getStoredEu(), getMaxCapacityEu());
        }
    }

    /** Machinera EU-enabled ATM BlockEntity subclass (instantiated only when Machinera is loaded). */
    public static final class MheraAtmMachineBlockEntity extends AtmMachineBlockEntity
            implements WorldPowerPort, EuBuffer {

        public MheraAtmMachineBlockEntity(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        public boolean ranThisTick(ServerLevel level) {
            return didRunThisTick(level);
        }

        @Override
        public EnergyGraph.Ports energyPorts() {
            return ALL_FACE_SINK;
        }

        @Override
        public double packetLimit() {
            return TriModePowerMath.ATM_BASE_MAX_INPUT_EU_PER_TICK;
        }

        @Override
        public double receive(double offered) {
            return receiveEu(offered);
        }

        @Override
        public EuBuffer.Reading bufferedEu() {
            return new EuBuffer.Reading(getStoredEu(), TriModePowerMath.ATM_BASE_CAPACITY_EU);
        }
    }
}
