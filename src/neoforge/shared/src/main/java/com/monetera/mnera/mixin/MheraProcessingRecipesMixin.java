package com.monetera.mnera.mixin;

import com.machinera.mhera.content.ProcessingMachine;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents IC2's Metal Former (Cutting mode) from minting {@code ic2:coin} directly from iron
 * casings when {@code disableMheraMetalFormerCoinRecipe} is enabled in Mnera's config, preserving
 * macro-economic money-supply accounting through the Industrial Minting Machine.
 */
@Mixin(targets = "com.machinera.mhera.content.ProcessingRecipes", remap = false)
public abstract class MheraProcessingRecipesMixin {

    @Inject(method = "find", at = @At("RETURN"), cancellable = true)
    private void mnera$blockMetalFormerCoinRecipe(
            String machine,
            String itemId,
            Predicate<String> hasTag,
            CallbackInfoReturnable<ProcessingMachine.Recipe> cir
    ) {
        if (!MneraDataLoader.config().disableMheraMetalFormerCoinRecipe()) {
            return;
        }
        ProcessingMachine.Recipe recipe = cir.getReturnValue();
        if (recipe != null && "mhera:coin".equals(recipe.output())) {
            cir.setReturnValue(null);
        }
    }
}
