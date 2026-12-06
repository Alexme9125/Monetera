package com.monetera.mnera.compat;

import mcp.mobius.waila.api.IBlockAccessor;
import mcp.mobius.waila.api.IBlockComponentProvider;
import mcp.mobius.waila.api.IClientRegistrar;
import mcp.mobius.waila.api.IEntityAccessor;
import mcp.mobius.waila.api.IEntityComponentProvider;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.IWailaClientPlugin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;

/**
 * Shared NeoForge WTHIT client plugin rendering Cooperation Hub, Primitive Minting Machine,
 * Industrial Minting Machine, Industrial ATM, Village Mayor, and dynamic
 * {@link MneraTelemetryProvider} telemetry across 1.21.1, 26.1.2, and 26.2.
 * Loaded exclusively by WTHIT via {@code wthit_plugins.json}.
 */
public final class MneraWthitClientPlugin implements IWailaClientPlugin {

    @Override
    public void register(IClientRegistrar registrar) {
        registrar.body(BlockComponentProvider.INSTANCE, Block.class);
        registrar.body(EntityComponentProvider.INSTANCE, Entity.class);
    }

    private enum BlockComponentProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            for (Component line : MneraProbeHelper.readBlockLines(accessor.getData().raw())) {
                tooltip.addLine(line);
            }
        }
    }

    private enum EntityComponentProvider implements IEntityComponentProvider {
        INSTANCE;

        @Override
        public void appendBody(ITooltip tooltip, IEntityAccessor accessor, IPluginConfig config) {
            for (Component line : MneraProbeHelper.readEntityLines(accessor.getData().raw())) {
                tooltip.addLine(line);
            }
        }
    }
}
