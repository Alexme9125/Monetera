package com.monetera.mnera.forge.compat;

import com.monetera.mnera.forge.block.AtmMachineBlock;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.block.MintMachineBlock;
import com.monetera.mnera.forge.block.MintMachineBlockEntity;
import com.monetera.mnera.forge.compat.mhera.MheraLoadedBridge;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;

/**
 * Zero-hard-dependency facade isolating all Machinera ({@code mhera}) interactions.
 *
 * <p>This class intentionally imports ZERO {@code com.machinera.*} classes; it only
 * loads {@link MheraLoadedBridge} when {@code ModList.get().isLoaded("mhera")} is {@code true}.
 */
public final class MheraBridge {

    public static final String MOD_ID = "mhera";

    private MheraBridge() {
    }

    /** Returns {@code true} if Machinera ({@code mhera}) is loaded at runtime. */
    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /**
     * Registers Machinera 3.0.0 native integration hooks (Comm Terminal {@code EuItems} adapter and
     * dynamic coin-cutting recipe filters) during {@code FMLCommonSetupEvent}. Zero Mixins.
     */
    public static void initCommonSetup() {
        if (isLoaded()) {
            MheraLoadedBridge.initCommonSetup();
        }
    }

    /**
     * Invalidates Machinera's cached workshop recipe tables after config/datapack reloads so
     * dynamic filters (such as {@code disableMheraMetalFormerCoinRecipe}) take immediate effect.
     */
    public static void invalidateWorkshopRecipeCache() {
        if (isLoaded()) {
            MheraLoadedBridge.invalidateWorkshopRecipeCache();
        }
    }

    /**
     * Returns {@code true} if Machinera is loaded and {@code be} implements Machinera's
     * {@code EuBuffer} (used by probe/HUD helpers to avoid duplicate EU lines alongside
     * Machinera's built-in {@code MheraProbeData}).
     */
    public static boolean isEuBuffer(BlockEntity be) {
        return isLoaded() && be != null && MheraLoadedBridge.isEuBuffer(be);
    }

    /** Instantiates the Minting Machine block (with Machinera {@code WrenchTarget} when loaded). */
    public static Block createMintBlock() {
        if (isLoaded()) {
            return MheraLoadedBridge.createMintBlock();
        }
        return new MintMachineBlock();
    }

    /** Instantiates the Industrial ATM block (with Machinera {@code WrenchTarget} when loaded). */
    public static Block createAtmBlock() {
        if (isLoaded()) {
            return MheraLoadedBridge.createAtmBlock();
        }
        return new AtmMachineBlock();
    }

    /** Instantiates the Minting Machine BE (with Machinera {@code WorldPowerPort}/{@code EuBuffer} when loaded). */
    public static MintMachineBlockEntity createMintBlockEntity(BlockPos pos, BlockState state) {
        if (isLoaded()) {
            return MheraLoadedBridge.createMintBlockEntity(pos, state);
        }
        return new MintMachineBlockEntity(pos, state);
    }

    /** Instantiates the ATM BE (with Machinera {@code WorldPowerPort}/{@code EuBuffer} when loaded). */
    public static AtmMachineBlockEntity createAtmBlockEntity(BlockPos pos, BlockState state) {
        if (isLoaded()) {
            return MheraLoadedBridge.createAtmBlockEntity(pos, state);
        }
        return new AtmMachineBlockEntity(pos, state);
    }

    /** Connects an EU-capable BlockEntity to the Machinera energy grid when loaded. */
    public static void connectPower(BlockEntity be) {
        if (isLoaded() && be != null) {
            MheraLoadedBridge.connectPower(be);
        }
    }

    /** Disconnects an EU-capable BlockEntity from the Machinera energy grid when loaded. */
    public static void disconnectPower(BlockEntity be) {
        if (isLoaded() && be != null) {
            MheraLoadedBridge.disconnectPower(be);
        }
    }

    /** Checks whether {@code stack} is a Machinera dischargeable battery at or below {@code tier}. */
    public static boolean canDischargeBattery(ItemStack stack, int tier) {
        if (!isLoaded() || stack.isEmpty()) {
            return false;
        }
        return MheraLoadedBridge.canDischargeBattery(stack, tier);
    }

    /** Discharges up to {@code neededEu} from a Machinera battery stack, returning actual EU drawn. */
    public static double dischargeBattery(ItemStack stack, double neededEu, int tier) {
        if (!isLoaded() || stack.isEmpty() || neededEu <= 0.0) {
            return 0.0;
        }
        return MheraLoadedBridge.dischargeBattery(stack, neededEu, tier);
    }

    /**
     * Discharges a Machinera battery stack given the machine's full remaining buffer space and
     * capacity (required by disposable batteries like {@code mhera:single_use_battery} which only
     * discharge when {@code freeSpaceEu >= 1200}; rechargeable batteries clamp to their own
     * transfer rate internally).
     */
    public static double dischargeBattery(ItemStack stack, double freeSpaceEu, double maxCapacityEu, int tier) {
        if (!isLoaded() || stack.isEmpty() || freeSpaceEu <= 0.0) {
            return 0.0;
        }
        return MheraLoadedBridge.dischargeBattery(stack, freeSpaceEu, maxCapacityEu, tier);
    }

    /** Resolves configured faces on a Machinera ejector/pulling upgrade stack (or all faces if absent). */
    public static List<Direction> resolveUpgradeFaces(ItemStack stack) {
        if (isLoaded() && !stack.isEmpty()) {
            return MheraLoadedBridge.resolveUpgradeFaces(stack);
        }
        return Arrays.asList(Direction.values());
    }

    /**
     * Checks whether {@code candidate} passes installed Machinera basic/advanced ejector or pulling
     * upgrade item filters. When Machinera is absent, returns {@code true}.
     */
    public static boolean matchesUpgradeFilter(
            List<ItemStack> upgrades,
            String basicUpgradeId,
            String advancedUpgradeId,
            ItemStack candidate
    ) {
        if (!isLoaded() || upgrades == null || upgrades.isEmpty() || candidate == null || candidate.isEmpty()) {
            return true;
        }
        return MheraLoadedBridge.matchesUpgradeFilter(upgrades, basicUpgradeId, advancedUpgradeId, candidate);
    }

    /** Checks whether {@code candidate} passes installed Machinera ejector upgrades. */
    public static boolean matchesEjectorFilter(List<ItemStack> upgrades, ItemStack candidate) {
        if (!isLoaded() || upgrades == null || upgrades.isEmpty() || candidate == null || candidate.isEmpty()) {
            return true;
        }
        return MheraLoadedBridge.matchesEjectorFilter(upgrades, candidate);
    }

    /** Checks whether {@code candidate} passes installed Machinera pulling upgrades. */
    public static boolean matchesPullingFilter(List<ItemStack> upgrades, ItemStack candidate) {
        if (!isLoaded() || upgrades == null || upgrades.isEmpty() || candidate == null || candidate.isEmpty()) {
            return true;
        }
        return MheraLoadedBridge.matchesPullingFilter(upgrades, candidate);
    }
    /** Accepts intact hardware regardless of stored energy, but rejects damage and reactor use. */
    public static boolean tradeConditionOk(ItemStack stack) {
        return !stack.isEmpty() && stack.getDamageValue() == 0
                && (!isLoaded() || MheraLoadedBridge.unused(stack));
    }

}
