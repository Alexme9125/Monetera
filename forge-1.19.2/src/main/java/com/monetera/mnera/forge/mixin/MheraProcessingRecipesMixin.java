package com.monetera.mnera.forge.mixin;

import com.machinera.mhera.content.ProcessingMachine;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Filters out IC2's {@code metal_former_cutting -> ic2:coin} recipe when
 * {@code config.disableMheraMetalFormerCoinRecipe} is enabled so players use the
 * Industrial Minting Machine. Only applied when {@code ic2} is loaded.
 */
@Mixin(targets = "com.machinera.mhera.content.ProcessingRecipes", remap = false)
public class MheraProcessingRecipesMixin {

    @Inject(method = "find", at = @At("RETURN"), cancellable = true, remap = false)
    private void mnera$filterCoinCutting(
            String machine,
            String item,
            Predicate<String> tagTest,
            CallbackInfoReturnable<ProcessingMachine.Recipe> cir
    ) {
        if (!MneraRuntimeData.config().disableMheraMetalFormerCoinRecipe()) {
            return;
        }
        ProcessingMachine.Recipe recipe = cir.getReturnValue();
        if (recipe != null
                && "metal_former_cutting".equals(machine)
                && CurrencyDenomination.MHERA_COIN_ID.equals(recipe.output())) {
            cir.setReturnValue(null);
        }
    }
}
