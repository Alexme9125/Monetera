package com.monetera.mnera.forge.compat.mhera;

import com.machinera.mhera.content.ProcessingMachine;
import com.machinera.mhera.content.UpgradeIds;
import com.machinera.mhera.industrial.WorkshopOutput;
import com.machinera.mhera.industrial.WorkshopRecipeRegistry;
import com.machinera.mhera.power.EuBuffer;
import com.machinera.mhera.world.MachineAutomation;
import com.machinera.mhera.wrench.WrenchTarget;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.forge.block.AtmMachineBlock;
import com.monetera.mnera.forge.block.MintMachineBlock;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * Isolated Machinera ({@code mhera >= 4.0.0}) runtime adapter for Forge 1.19.2.
 *
 * <p>NEVER classloaded unless {@code ModList.get().isLoaded("mhera")} is {@code true}
 * (strictly gated behind {@link com.monetera.mnera.forge.compat.MheraBridge}). Uses zero Mixins
 * and zero private reflection, binding exclusively to Machinera 4.x public APIs.
 */
public final class MheraLoadedBridge {
    /** Tests the registered reactor wear counter only when Machinera is installed. */
    public static boolean unused(ItemStack stack) {
        return com.machinera.mhera.industrial.PowerPlatform.reactorUse(stack) == 0;
    }


    private static final AtomicBoolean HOOKS_REGISTERED = new AtomicBoolean(false);

    private MheraLoadedBridge() {
    }

    /** Registers the coin recipe filters when Machinera is present. */
    public static void initCommonSetup() {
        if (!HOOKS_REGISTERED.compareAndSet(false, true)) {
            return;
        }

        // Dynamic ProcessingMachine recipe filter (returns true to keep, false to suppress)
        ProcessingMachine.registerRecipeFilter((machinePath, recipe) -> {
            if (!MneraRuntimeData.config().disableMheraMetalFormerCoinRecipe()) {
                return true;
            }
            if (!WorkshopRecipeRegistry.METAL_FORMER_CUTTING.equals(machinePath) || recipe == null) {
                return true;
            }
            return !CurrencyDenomination.MHERA_COIN_ID.equals(recipe.output());
        });

        // Dynamic WorkshopRecipeRegistry filter (returns true to keep, false to suppress)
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
    public static Block createMintBlock() {
        return new MheraMintMachineBlock();
    }

    public static Block createAtmBlock() {
        return new MheraAtmMachineBlock();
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

}
