package com.monetera.mnera.api.event;

import com.monetera.mnera.core.MintRecipe;

import java.util.UUID;

/**
 * Two-phase domain events fired whenever physical currency is minted into circulation.
 */
public final class CurrencyMintEvent {

    private CurrencyMintEvent() {
    }

    /**
     * Mutable, cancellable pre-minting event allowing extensions to block minting or adjust
     * net face value (e.g. seigniorage caps or minting permits).
     */
    public static final class Pre extends CancellableEconomyEvent {
        private final MintRecipe recipe;
        private final String mintedItemId;
        private final int outputCount;
        private long faceValueTotal;
        private final boolean primitiveMachine;
        private final UUID actorUuid;

        /**
         * Creates a pre-minting event.
         *
         * @param recipe optional mint recipe (nullable for raw mint recording)
         * @param mintedItemId minted output item ID (nullable)
         * @param outputCount minted item count
         * @param faceValueTotal gross face value entering circulation in UC
         * @param primitiveMachine {@code true} for Primitive Minting Machine
         * @param actorUuid optional acting player UUID (nullable)
         * @param timestamp world tick
         */
        public Pre(
                MintRecipe recipe,
                String mintedItemId,
                int outputCount,
                long faceValueTotal,
                boolean primitiveMachine,
                UUID actorUuid,
                long timestamp) {
            super(timestamp);
            this.recipe = recipe;
            this.mintedItemId = mintedItemId == null ? "" : mintedItemId;
            this.outputCount = Math.max(0, outputCount);
            this.faceValueTotal = Math.max(0L, faceValueTotal);
            this.primitiveMachine = primitiveMachine;
            this.actorUuid = actorUuid;
        }

        /** @return matched mint recipe, or {@code null} */
        public MintRecipe recipe() {
            return recipe;
        }

        /** @return minted physical item ID */
        public String mintedItemId() {
            return mintedItemId;
        }

        /** @return output stack count */
        public int outputCount() {
            return outputCount;
        }

        /** @return effective total UC face value to record */
        public long faceValueTotal() {
            return faceValueTotal;
        }

        /**
         * Overrides the total UC face value recorded into global money supply.
         *
         * @param faceValueTotal non-negative UC face value
         */
        public void setFaceValueTotal(long faceValueTotal) {
            this.faceValueTotal = Math.max(0L, faceValueTotal);
        }

        /** @return {@code true} if minted on a Primitive Minting Machine */
        public boolean primitiveMachine() {
            return primitiveMachine;
        }

        /** @return optional acting player UUID */
        public UUID actorUuid() {
            return actorUuid;
        }
    }

    /**
     * Read-only audit event fired after minted currency has been recorded into {@code M}.
     *
     * @param recipe optional mint recipe
     * @param mintedItemId minted output item ID
     * @param outputCount minted item count
     * @param faceValueTotal final UC face value recorded into {@code M}
     * @param primitiveMachine {@code true} for Primitive Minting Machine
     * @param actorUuid optional player UUID
     * @param timestamp world tick
     */
    public record Post(
            MintRecipe recipe,
            String mintedItemId,
            int outputCount,
            long faceValueTotal,
            boolean primitiveMachine,
            UUID actorUuid,
            long timestamp) implements EconomyEvent {
    }
}
