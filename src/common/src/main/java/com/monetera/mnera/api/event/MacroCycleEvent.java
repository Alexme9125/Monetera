package com.monetera.mnera.api.event;

import com.monetera.mnera.core.MacroEconomyEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Two-phase domain events fired on each global macro-economic demand cycle advance
 * ({@link MacroEconomyEngine#advanceDemandCycle(long)}).
 */
public final class MacroCycleEvent {

    private MacroCycleEvent() {
    }

    /**
     * Mutable, cancellable pre-cycle event allowing extensions to adjust EMA decay parameters
     * or trigger macro policy actions prior to snapshot capture.
     */
    public static final class Pre extends CancellableEconomyEvent {
        private final double goodsCirculationBefore;
        private double goodsCirculationDecay;
        private double itemSupplyFlowDecay;

        /**
         * Creates a pre-cycle event.
         *
         * @param timestamp world tick
         * @param goodsCirculationBefore rolling goods circulation {@code Q} before decay
         * @param goodsCirculationDecay configured {@code Q} decay fraction
         * @param itemSupplyFlowDecay configured per-item supply flow decay fraction
         */
        public Pre(
                long timestamp,
                double goodsCirculationBefore,
                double goodsCirculationDecay,
                double itemSupplyFlowDecay) {
            super(timestamp);
            this.goodsCirculationBefore = goodsCirculationBefore;
            this.goodsCirculationDecay = goodsCirculationDecay;
            this.itemSupplyFlowDecay = itemSupplyFlowDecay;
        }

        /** @return rolling goods circulation {@code Q} before cycle decay */
        public double goodsCirculationBefore() {
            return goodsCirculationBefore;
        }

        /** @return effective {@code Q} decay fraction in {@code [0.0, 1.0]} */
        public double goodsCirculationDecay() {
            return goodsCirculationDecay;
        }

        /**
         * Overrides the {@code Q} decay fraction for this cycle.
         *
         * @param decay fraction clamped to {@code [0.0, 0.99]}
         */
        public void setGoodsCirculationDecay(double decay) {
            if (Double.isFinite(decay)) {
                this.goodsCirculationDecay = Math.max(0.0, Math.min(0.99, decay));
            }
        }

        /** @return effective per-item supply flow decay fraction */
        public double itemSupplyFlowDecay() {
            return itemSupplyFlowDecay;
        }

        /**
         * Overrides the per-item supply flow mean-reversion decay for this cycle.
         *
         * @param decay fraction clamped to {@code [0.0, 0.99]}
         */
        public void setItemSupplyFlowDecay(double decay) {
            if (Double.isFinite(decay)) {
                this.itemSupplyFlowDecay = Math.max(0.0, Math.min(0.99, decay));
            }
        }
    }

    /**
     * Read-only audit event fired after a macro-economic demand cycle completes and records a
     * {@link MacroEconomyEngine.PriceSnapshot}.
     *
     * @param timestamp world tick
     * @param snapshot newly recorded CPI snapshot
     * @param inflationState qualitative inflation state after cycle advance
     * @param activeMarketEventIds IDs of macro market events active at {@code timestamp}
     */
    public record Post(
            long timestamp,
            MacroEconomyEngine.PriceSnapshot snapshot,
            MacroEconomyEngine.InflationState inflationState,
            List<String> activeMarketEventIds) implements EconomyEvent {
        public Post {
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(inflationState, "inflationState");
            activeMarketEventIds = activeMarketEventIds == null
                    ? List.of()
                    : Collections.unmodifiableList(new ArrayList<>(activeMarketEventIds));
        }
    }
}
