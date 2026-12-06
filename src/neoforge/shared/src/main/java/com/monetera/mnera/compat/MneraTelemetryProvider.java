package com.monetera.mnera.compat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Open, HUD-agnostic telemetry extension interface dynamically queried by
 * {@link MneraProbeHelper} (Jade &amp; WTHIT) and {@link JadeSoftBridge} (The One Probe).
 *
 * <p>Allows Monetera addons to append live server-side commercial/economic HUD lines to any
 * block entity or entity without writing separate Jade, WTHIT, and TOP plugins.
 */
public interface MneraTelemetryProvider {

    /** Unique provider identifier (e.g. {@code "bankmod:vault_telemetry"}). */
    String providerId();

    /** Ordering priority (lower runs first; default {@code 100}). */
    default int priority() {
        return 100;
    }

    /** Appends live block-entity telemetry lines on the server side. */
    default void appendBlockTelemetry(ServerLevel level, BlockPos pos, BlockEntity be, List<Component> lines) {
    }

    /** Appends live entity telemetry lines on the server side. */
    default void appendEntityTelemetry(ServerLevel level, Entity entity, List<Component> lines) {
    }

    /** Thread-safe global registry of dynamic {@link MneraTelemetryProvider} extensions. */
    final class Registry {

        private static final Comparator<MneraTelemetryProvider> ORDER = Comparator
                .comparingInt(MneraTelemetryProvider::priority)
                .thenComparing(p -> p.providerId().toLowerCase(Locale.ROOT));

        private static final List<MneraTelemetryProvider> PROVIDERS = new ArrayList<>();

        private Registry() {
        }

        /** Registers or replaces a telemetry provider by ID. */
        public static synchronized void register(MneraTelemetryProvider provider) {
            Objects.requireNonNull(provider, "provider must not be null");
            String norm = provider.providerId().trim().toLowerCase(Locale.ROOT);
            PROVIDERS.removeIf(p -> p.providerId().trim().toLowerCase(Locale.ROOT).equals(norm));
            PROVIDERS.add(provider);
            PROVIDERS.sort(ORDER);
        }

        /** Unregisters a telemetry provider by ID. */
        public static synchronized boolean unregister(String providerId) {
            if (providerId == null || providerId.isBlank()) {
                return false;
            }
            String norm = providerId.trim().toLowerCase(Locale.ROOT);
            return PROVIDERS.removeIf(p -> p.providerId().trim().toLowerCase(Locale.ROOT).equals(norm));
        }

        /** Returns all registered telemetry providers in deterministic priority order. */
        public static synchronized List<MneraTelemetryProvider> all() {
            return Collections.unmodifiableList(new ArrayList<>(PROVIDERS));
        }

        /** Collects extra server-side telemetry lines for a block entity. */
        public static List<Component> collectBlockLines(ServerLevel level, BlockPos pos, BlockEntity be) {
            List<MneraTelemetryProvider> snapshot = all();
            if (snapshot.isEmpty() || level == null || pos == null) {
                return List.of();
            }
            List<Component> out = new ArrayList<>();
            for (MneraTelemetryProvider p : snapshot) {
                try {
                    p.appendBlockTelemetry(level, pos, be, out);
                } catch (Throwable ignored) {
                    // Never let an external HUD provider break world probing
                }
            }
            return out;
        }

        /** Collects extra server-side telemetry lines for an entity. */
        public static List<Component> collectEntityLines(ServerLevel level, Entity entity) {
            List<MneraTelemetryProvider> snapshot = all();
            if (snapshot.isEmpty() || level == null || entity == null) {
                return List.of();
            }
            List<Component> out = new ArrayList<>();
            for (MneraTelemetryProvider p : snapshot) {
                try {
                    p.appendEntityTelemetry(level, entity, out);
                } catch (Throwable ignored) {
                    // Never let an external HUD provider break world probing
                }
            }
            return out;
        }
    }
}
