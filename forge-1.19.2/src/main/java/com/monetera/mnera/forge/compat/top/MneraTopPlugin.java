package com.monetera.mnera.forge.compat.top;

import com.monetera.mnera.forge.compat.JadeSoftBridge;
import com.monetera.mnera.forge.util.MneraIds;
import java.util.function.Function;
import mcjty.theoneprobe.api.IProbeHitData;
import mcjty.theoneprobe.api.IProbeHitEntityData;
import mcjty.theoneprobe.api.IProbeInfo;
import mcjty.theoneprobe.api.IProbeInfoEntityProvider;
import mcjty.theoneprobe.api.IProbeInfoProvider;
import mcjty.theoneprobe.api.ITheOneProbe;
import mcjty.theoneprobe.api.ProbeMode;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.InterModComms;

/**
 * Isolated optional The One Probe ({@code theoneprobe}) provider implementation loaded exclusively
 * when {@code theoneprobe} is installed at runtime.
 */
public final class MneraTopPlugin {

    private static final ResourceLocation BLOCK_PROVIDER_ID = MneraIds.id("top_blocks");
    private static final String ENTITY_PROVIDER_ID = MneraIds.MOD_ID + ":top_entities";

    private MneraTopPlugin() {
    }

    /** Enqueues The One Probe IMC provider registration callback. */
    public static void enqueueImc() {
        InterModComms.sendTo(
                "theoneprobe",
                "getTheOneProbe",
                () -> (Function<ITheOneProbe, Void>) MneraTopPlugin::register
        );
    }

    private static Void register(ITheOneProbe probe) {
        if (probe == null) {
            return null;
        }
        probe.registerProvider(new BlockProvider());
        probe.registerEntityProvider(new EntityProvider());
        return null;
    }

    private static final class BlockProvider implements IProbeInfoProvider {
        @Override
        public ResourceLocation getID() {
            return BLOCK_PROVIDER_ID;
        }

        @Override
        public void addProbeInfo(
                ProbeMode mode,
                IProbeInfo info,
                Player player,
                Level level,
                BlockState state,
                IProbeHitData hit
        ) {
            if (level == null || hit == null || hit.getPos() == null) {
                return;
            }
            for (Component line : JadeSoftBridge.buildBlockHudLines(level, hit.getPos())) {
                info.text(line);
            }
        }
    }

    private static final class EntityProvider implements IProbeInfoEntityProvider {
        @Override
        public String getID() {
            return ENTITY_PROVIDER_ID;
        }

        @Override
        public void addProbeEntityInfo(
                ProbeMode mode,
                IProbeInfo info,
                Player player,
                Level level,
                Entity entity,
                IProbeHitEntityData hit
        ) {
            if (level == null || entity == null) {
                return;
            }
            for (Component line : JadeSoftBridge.buildEntityHudLines(level, entity)) {
                info.text(line);
            }
        }
    }
}
