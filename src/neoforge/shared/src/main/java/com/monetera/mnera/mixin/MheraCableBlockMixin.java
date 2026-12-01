package com.monetera.mnera.mixin;

import com.machinera.mhera.gameplay.CableBlock;
import com.monetera.mnera.block.MneraPowerBlock;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows IC2 cables to visually connect to Mnera tri-mode power blocks ({@link MneraPowerBlock}:
 * Minting Machine and Industrial ATM). Loaded conditionally via {@link MneraMixinPlugin} only when
 * IC2 is installed.
 */
@Mixin(value = CableBlock.class, remap = false)
public abstract class MheraCableBlockMixin {

    @Shadow
    private static Map<Direction, BooleanProperty> CONNECTIONS;

    @Inject(method = "updateConnection", at = @At("HEAD"), cancellable = true)
    private void mnera$connectToMneraPowerBlock(
            BlockState state,
            Direction side,
            BlockState neighbor,
            CallbackInfoReturnable<BlockState> cir
    ) {
        if (neighbor != null && neighbor.getBlock() instanceof MneraPowerBlock && CONNECTIONS != null) {
            BooleanProperty prop = CONNECTIONS.get(side);
            if (prop != null && state.hasProperty(prop)) {
                cir.setReturnValue(state.setValue(prop, true));
            }
        }
    }
}
