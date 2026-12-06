package com.monetera.mnera.api.event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Two-phase lifecycle events for village partnerships (establish, upgrade, terminate) and
 * commercial companies (create, dissolve), delivering extension attachment snapshots so addons
 * can cleanly tear down loans, licenses, tax records, or escrow bindings on dissolution.
 */
public final class PartnershipLifecycleEvent {

    private PartnershipLifecycleEvent() {
    }

    /** Lifecycle transition phase. */
    public enum Phase {
        ESTABLISH,
        UPGRADE,
        TERMINATE,
        COMPANY_CREATED,
        COMPANY_DISSOLVED
    }

    /**
     * Mutable, cancellable pre-lifecycle event.
     */
    public static final class Pre extends CancellableEconomyEvent {
        private final Phase phase;
        private final UUID villageId;
        private final UUID ownerPlayerUuid;
        private final String companyId;
        private long amountUc;
        private final int fromLevel;
        private final int toLevel;
        private final Map<String, Object> extensionsSnapshot;

        /**
         * Creates a pre-lifecycle event.
         *
         * @param phase lifecycle phase
         * @param villageId village UUID (nullable for company-only lifecycle events)
         * @param ownerPlayerUuid owning/acting player UUID (nullable)
         * @param companyId company account ID (nullable)
         * @param amountUc associated capital, upgrade sink, or dissolution refund in UC
         * @param fromLevel previous village level (0 for non-upgrade events)
         * @param toLevel target village level (0 for non-upgrade events)
         * @param extensionsSnapshot snapshot of persisted namespaced extensions prior to transition
         * @param timestamp world tick
         */
        public Pre(
                Phase phase,
                UUID villageId,
                UUID ownerPlayerUuid,
                String companyId,
                long amountUc,
                int fromLevel,
                int toLevel,
                Map<String, Object> extensionsSnapshot,
                long timestamp) {
            super(timestamp);
            this.phase = Objects.requireNonNull(phase, "phase");
            this.villageId = villageId;
            this.ownerPlayerUuid = ownerPlayerUuid;
            this.companyId = companyId;
            this.amountUc = Math.max(0L, amountUc);
            this.fromLevel = fromLevel;
            this.toLevel = toLevel;
            this.extensionsSnapshot = extensionsSnapshot == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(extensionsSnapshot));
        }

        /** @return lifecycle phase */
        public Phase phase() {
            return phase;
        }

        /** @return village UUID (nullable) */
        public UUID villageId() {
            return villageId;
        }

        /** @return owner or acting player UUID */
        public UUID ownerPlayerUuid() {
            return ownerPlayerUuid;
        }

        /** @return linked company ID (nullable) */
        public String companyId() {
            return companyId;
        }

        /** @return effective UC amount (seed capital, upgrade cost sink, or dissolution refund) */
        public long amountUc() {
            return amountUc;
        }

        /**
         * Adjusts the associated UC amount (e.g. subsidizing an upgrade sink or seed fee).
         *
         * @param amountUc non-negative UC amount
         */
        public void setAmountUc(long amountUc) {
            this.amountUc = Math.max(0L, amountUc);
        }

        /** @return previous village level */
        public int fromLevel() {
            return fromLevel;
        }

        /** @return target village level */
        public int toLevel() {
            return toLevel;
        }

        /** @return unmodifiable snapshot of persisted entity extensions */
        public Map<String, Object> extensionsSnapshot() {
            return extensionsSnapshot;
        }
    }

    /**
     * Read-only post-lifecycle audit and cleanup notification event.
     *
     * @param phase lifecycle phase
     * @param villageId village UUID (nullable)
     * @param ownerPlayerUuid owner or acting player UUID
     * @param companyId company ID (nullable)
     * @param amountUc final UC amount applied
     * @param fromLevel previous village level
     * @param toLevel new village level
     * @param extensionsSnapshot snapshot of persisted extensions (for dissolution/termination cleanup)
     * @param timestamp world tick
     */
    public record Post(
            Phase phase,
            UUID villageId,
            UUID ownerPlayerUuid,
            String companyId,
            long amountUc,
            int fromLevel,
            int toLevel,
            Map<String, Object> extensionsSnapshot,
            long timestamp) implements EconomyEvent {
        public Post {
            Objects.requireNonNull(phase, "phase");
            extensionsSnapshot = extensionsSnapshot == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(extensionsSnapshot));
        }
    }
}
