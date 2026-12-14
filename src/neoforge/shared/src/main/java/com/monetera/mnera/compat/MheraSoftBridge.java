package com.monetera.mnera.compat;

import com.machinera.mhera.content.ProcessingMachine;
import com.machinera.mhera.content.UpgradeIds;
import com.machinera.mhera.industrial.WorkshopOutput;
import com.machinera.mhera.industrial.WorkshopRecipe;
import com.machinera.mhera.industrial.WorkshopRecipeRegistry;
import com.machinera.mhera.power.EuItems;
import com.machinera.mhera.world.MachineAutomation;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

/**
 * Isolated zero-Mixin, zero-reflection soft-dependency bridge to Machinera ({@code mhera >= 4.0.0}).
 *
 * <p>ALL direct references to {@code com.machinera.mhera.*} live exclusively inside the private
 * nested class {@link Loaded}, which the JVM never loads unless {@link #isMheraLoaded()} returns
 * {@code true}. This guarantees Monetera runs 100% standalone without Machinera installed.
 */
public final class MheraSoftBridge {

    /** Electric wrench FE cost for rotating a machine face (matches Machinera {@code WrenchUse}). */
    public static final int ELECTRIC_WRENCH_ROTATE_FE = 400;

    /** Electric wrench FE cost for dismantling a machine block (matches Machinera {@code WrenchUse}). */
    public static final int ELECTRIC_WRENCH_DISMANTLE_FE = 4000;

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

    /** Registers recipe filters without registering any energy adapters. */
    public static void install(IEventBus modBus) {
        if (isMheraLoaded()) {
            Loaded.registerRecipeFilters();
        }
    }

    /** Invalidates Machinera's cached workshop recipe lists after config or datapack reloads. */
    public static void invalidateWorkshopRecipeCache() {
        if (isMheraLoaded()) {
            Loaded.invalidateWorkshopRecipeCache();
        }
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
     * rotation (400 FE) and shift-right-click dismantling (4,000 FE) on Monetera machines,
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
        boolean isElectric = "mhera:electric_wrench".equals(id);
        boolean creative = player != null && player.isCreative();
        EquipmentSlot slot = (player != null && player.getOffhandItem() == held)
                ? EquipmentSlot.OFFHAND
                : EquipmentSlot.MAINHAND;
        if (player != null && player.isShiftKeyDown()) {
            if (!consumeWrenchCost(held, isElectric, ELECTRIC_WRENCH_DISMANTLE_FE, creative, player, slot)) {
                return false;
            }
            level.destroyBlock(pos, true, player);
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.1f);
            return true;
        }
        if (state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            if (!consumeWrenchCost(held, isElectric, ELECTRIC_WRENCH_ROTATE_FE, creative, player, slot)) {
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
            int electricCostFe,
            boolean creative,
            Player player,
            EquipmentSlot slot
    ) {
        if (creative) {
            return true;
        }
        if (isElectric) {
            return isMheraLoaded() && Loaded.spendElectricWrench(held, electricCostFe);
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


        private static volatile boolean filtersRegistered = false;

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

        private static boolean spendElectricWrench(ItemStack stack, int fe) {
            return EuItems.spend(stack, fe);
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
