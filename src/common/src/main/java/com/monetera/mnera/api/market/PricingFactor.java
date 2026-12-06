package com.monetera.mnera.api.market;

/**
 * Pluggable pricing factor participating in {@link PricingPipeline}.
 *
 * <p>Monetera's 6 built-in pricing factors occupy well-spaced priority bands ({@code 100..550} and
 * {@code 1000}), leaving generous room for extensions to insert tariffs, guild discounts, freight
 * surcharges, or sector index adjustments cleanly in deterministic priority order.
 */
public interface PricingFactor {

    /**
     * Unique namespaced factor ID (e.g. {@code "mnera:cpi"}, {@code "trera:freight_surcharge"}).
     *
     * @return non-blank factor ID
     */
    String factorId();

    /**
     * Execution priority (ascending: lower values run earlier).
     *
     * @return priority integer
     */
    default int priority() {
        return 600;
    }

    /**
     * Applies this factor's multiplier, flat adjustment, floor, or ceiling to {@code state}.
     *
     * @param context immutable quote context
     * @param state mutable pricing accumulator
     */
    void apply(PricingContext context, PricingState state);
}
