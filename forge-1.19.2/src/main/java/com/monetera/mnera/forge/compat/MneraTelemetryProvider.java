package com.monetera.mnera.forge.compat;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Dynamic, loader-agnostic HUD telemetry contract implemented by Monetera or third-party addon
 * {@link BlockEntity} classes (or registered externally via {@link #registerBlockContributor} /
 * {@link #registerEntityContributor}) and automatically surfaced in Jade, WTHIT, and The One Probe
 * with zero compile-time dependency on any HUD mod.
 */
public interface MneraTelemetryProvider {

    /**
     * Appends live server-side HUD telemetry lines for this block entity.
     *
     * @param level current server level
     * @param out mutable output list of localized components
     */
    void appendMneraTelemetry(ServerLevel level, List<Component> out);

    /**
     * Optional hook allowing a block entity to serialize compact custom NBT onto a Jade/WTHIT
     * server payload (default writes serialized JSON components via {@link #appendMneraTelemetry}).
     */
    default void writeMneraTelemetryNbt(ServerLevel level, CompoundTag tag) {
    }

    /** External block telemetry contributor for addons that do not implement {@link MneraTelemetryProvider}. */
    @FunctionalInterface
    interface BlockTelemetryContributor {
        void append(ServerLevel level, BlockEntity blockEntity, List<Component> out);
    }

    /** External entity telemetry contributor for addons extending Mayor/trader HUD overlays. */
    @FunctionalInterface
    interface EntityTelemetryContributor {
        void append(ServerLevel level, Entity entity, List<Component> out);
    }

    /** Shared registry of external HUD telemetry contributors. */
    final class Registry {

        private static final List<BlockTelemetryContributor> BLOCK_CONTRIBUTORS = new CopyOnWriteArrayList<>();
        private static final List<EntityTelemetryContributor> ENTITY_CONTRIBUTORS = new CopyOnWriteArrayList<>();

        private Registry() {
        }

        /** Registers an external block-entity HUD telemetry contributor. */
        public static void registerBlockContributor(BlockTelemetryContributor contributor) {
            Objects.requireNonNull(contributor, "contributor must not be null");
            BLOCK_CONTRIBUTORS.add(contributor);
        }

        /** Registers an external entity HUD telemetry contributor. */
        public static void registerEntityContributor(EntityTelemetryContributor contributor) {
            Objects.requireNonNull(contributor, "contributor must not be null");
            ENTITY_CONTRIBUTORS.add(contributor);
        }

        /** Collects all dynamic block telemetry lines from {@link MneraTelemetryProvider} and contributors. */
        public static void collectBlockTelemetry(ServerLevel level, BlockEntity be, List<Component> out) {
            if (level == null || be == null || out == null) {
                return;
            }
            if (be instanceof MneraTelemetryProvider provider) {
                provider.appendMneraTelemetry(level, out);
            }
            for (BlockTelemetryContributor c : BLOCK_CONTRIBUTORS) {
                c.append(level, be, out);
            }
        }

        /** Collects all dynamic entity telemetry lines from registered contributors. */
        public static void collectEntityTelemetry(ServerLevel level, Entity entity, List<Component> out) {
            if (level == null || entity == null || out == null) {
                return;
            }
            for (EntityTelemetryContributor c : ENTITY_CONTRIBUTORS) {
                c.append(level, entity, out);
            }
        }
    }
}
