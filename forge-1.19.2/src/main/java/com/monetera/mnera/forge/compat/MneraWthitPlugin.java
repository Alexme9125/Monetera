package com.monetera.mnera.forge.compat;

import mcp.mobius.waila.api.IBlockAccessor;
import mcp.mobius.waila.api.IBlockComponentProvider;
import mcp.mobius.waila.api.IClientRegistrar;
import mcp.mobius.waila.api.ICommonRegistrar;
import mcp.mobius.waila.api.IDataProvider;
import mcp.mobius.waila.api.IDataWriter;
import mcp.mobius.waila.api.IEntityAccessor;
import mcp.mobius.waila.api.IEntityComponentProvider;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.IServerAccessor;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.IWailaClientPlugin;
import mcp.mobius.waila.api.IWailaCommonPlugin;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Optional soft integration with WTHIT ({@code wthit}) on Forge 1.19.2, registered via
 * {@code wthit_plugins.json} and loaded exclusively when WTHIT is installed.
 *
 * <p>Dynamically probes Monetera machines, Cooperation Hubs, Village Mayors, and any third-party
 * {@link MneraTelemetryProvider} block entities or contributors.
 */
public final class MneraWthitPlugin implements IWailaCommonPlugin, IWailaClientPlugin {

    @Override
    public void register(ICommonRegistrar registrar) {
        registrar.blockData(BlockDataProvider.INSTANCE, BlockEntity.class);
        registrar.entityData(EntityDataProvider.INSTANCE, Entity.class);
    }

    @Override
    public void register(IClientRegistrar registrar) {
        registrar.body(BlockComponentProvider.INSTANCE, Block.class);
        registrar.body(EntityComponentProvider.INSTANCE, Entity.class);
    }

    private enum BlockDataProvider implements IDataProvider<BlockEntity> {
        INSTANCE;

        @Override
        public void appendData(
                IDataWriter data,
                IServerAccessor<BlockEntity> accessor,
                IPluginConfig config
        ) {
            BlockEntity be = accessor.getTarget();
            ServerLevel serverLevel = accessor.getLevel();
            if (be != null && serverLevel != null) {
                MneraProbeHelper.writeBlockData(data.raw(), serverLevel, be);
            }
        }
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

    private enum EntityDataProvider implements IDataProvider<Entity> {
        INSTANCE;

        @Override
        public void appendData(
                IDataWriter data,
                IServerAccessor<Entity> accessor,
                IPluginConfig config
        ) {
            Entity entity = accessor.getTarget();
            ServerLevel serverLevel = accessor.getLevel();
            if (entity != null && serverLevel != null) {
                MneraProbeHelper.writeEntityData(data.raw(), serverLevel, entity);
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
