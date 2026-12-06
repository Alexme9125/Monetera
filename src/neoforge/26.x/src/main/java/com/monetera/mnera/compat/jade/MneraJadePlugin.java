package com.monetera.mnera.compat.jade;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.compat.MneraProbeHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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
 * NeoForge 26.x (26.1.2 &amp; 26.2) Jade ({@code @WailaPlugin}) integration for Monetera machines,
 * Cooperation Hubs, Village Mayors, and custom {@link com.monetera.mnera.compat.MneraTelemetryProvider}s.
 */
@WailaPlugin
public final class MneraJadePlugin implements IWailaPlugin {

    public static final Identifier BLOCK_UID =
            Identifier.fromNamespaceAndPath(MneraConstants.MOD_ID, "block_telemetry");
    public static final Identifier ENTITY_UID =
            Identifier.fromNamespaceAndPath(MneraConstants.MOD_ID, "entity_telemetry");

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(BlockServerProvider.INSTANCE, BlockEntity.class);
        registration.registerEntityDataProvider(EntityServerProvider.INSTANCE, Entity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(BlockClientProvider.INSTANCE, Block.class);
        registration.registerEntityComponent(EntityClientProvider.INSTANCE, Entity.class);
    }

    private enum BlockServerProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return BLOCK_UID;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel) {
                MneraProbeHelper.writeBlockData(tag, serverLevel, accessor.getBlockEntity());
            }
        }
    }

    private enum BlockClientProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return BLOCK_UID;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            CompoundTag data = accessor.getServerData();
            if (data == null || data.isEmpty()) {
                return;
            }
            for (Component line : MneraProbeHelper.readBlockLines(data)) {
                tooltip.add(line);
            }
        }
    }

    private enum EntityServerProvider implements IServerDataProvider<EntityAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return ENTITY_UID;
        }

        @Override
        public void appendServerData(CompoundTag tag, EntityAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel) {
                MneraProbeHelper.writeEntityData(tag, serverLevel, accessor.getEntity());
            }
        }
    }

    private enum EntityClientProvider implements IEntityComponentProvider {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return ENTITY_UID;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            CompoundTag data = accessor.getServerData();
            if (data == null || data.isEmpty()) {
                return;
            }
            for (Component line : MneraProbeHelper.readEntityLines(data)) {
                tooltip.add(line);
            }
        }
    }
}
