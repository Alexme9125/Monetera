package com.monetera.mnera.forge.compat.jade;

import com.monetera.mnera.forge.compat.MneraProbeHelper;
import com.monetera.mnera.forge.util.MneraIds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Optional Forge 1.20.1 Jade ({@code jade}) plugin dynamically probing Monetera Cooperation Hubs,
 * Minting Machines, Industrial ATMs, Village Mayors, and any third-party
 * {@link com.monetera.mnera.forge.compat.MneraTelemetryProvider} blocks or entities.
 *
 * <p>Loaded exclusively by Jade's {@link WailaPlugin} scanner when Jade is installed.
 */
@WailaPlugin
public final class MneraJadePlugin implements IWailaPlugin {

    private static final ResourceLocation BLOCK_UID = MneraIds.id("device_telemetry");
    private static final ResourceLocation ENTITY_UID = MneraIds.id("mayor_telemetry");

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(BlockProvider.INSTANCE, BlockEntity.class);
        registration.registerEntityDataProvider(EntityProvider.INSTANCE, Entity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(BlockProvider.INSTANCE, Block.class);
        registration.registerEntityComponent(EntityProvider.INSTANCE, Entity.class);
    }

    private enum BlockProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return BLOCK_UID;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel && accessor.getBlockEntity() != null) {
                MneraProbeHelper.writeBlockData(data, serverLevel, accessor.getBlockEntity());
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            for (Component line : MneraProbeHelper.readBlockLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }

    private enum EntityProvider implements IEntityComponentProvider, IServerDataProvider<EntityAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return ENTITY_UID;
        }

        @Override
        public void appendServerData(CompoundTag data, EntityAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel && accessor.getEntity() != null) {
                MneraProbeHelper.writeEntityData(data, serverLevel, accessor.getEntity());
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            for (Component line : MneraProbeHelper.readEntityLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }
}
