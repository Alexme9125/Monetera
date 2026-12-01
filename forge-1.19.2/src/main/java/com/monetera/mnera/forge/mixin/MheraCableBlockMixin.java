package com.monetera.mnera.forge.mixin;

import com.machinera.mhera.forge.content.CableBlock;
import com.monetera.mnera.forge.block.MneraPowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows IC2 cables to visually connect arms to Mnera powered machines ({@link MneraPowerBlock}).
 * Only applied when {@code ic2} is loaded (gated by {@link MneraForgeMixinPlugin}).
 */
@Mixin(value = CableBlock.class, remap = false)
public class MheraCableBlockMixin {

    @Inject(method = "connects", at = @At("RETURN"), cancellable = true, remap = false)
    private void mnera$connectsToPowerBlock(
            BlockState state,
            BlockState neighbor,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!cir.getReturnValueZ() && neighbor.getBlock() instanceof MneraPowerBlock) {
            cir.setReturnValue(true);
        }
    }
}
