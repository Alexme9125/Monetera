package com.monetera.mnera.api.logistics;

/**
 * Immutable freight quotation returned by a {@link LogisticsProvider} for a proposed shipment.
 *
 * @param deliverable {@code true} if the provider can fulfill the shipment route
 * @param providerId quoting provider identifier
 * @param mode transport mode to be used
 * @param freightCostUc freight charge in UC ({@code >= 0})
 * @param estimatedEnergyEu estimated electrical energy expenditure in EU ({@code >= 0})
 * @param estimatedTransitTicks estimated transit time in game ticks ({@code >= 0})
 * @param reasonKey localization key explaining why undeliverable, or empty when deliverable
 */
public record FreightQuote(
        boolean deliverable,
        String providerId,
        TransportMode mode,
        long freightCostUc,
        long estimatedEnergyEu,
        long estimatedTransitTicks,
        String reasonKey) {

    public FreightQuote {
        providerId = providerId == null ? "" : providerId.trim();
        mode = mode == null ? TransportMode.CUSTOM : mode;
        freightCostUc = Math.max(0L, freightCostUc);
        estimatedEnergyEu = Math.max(0L, estimatedEnergyEu);
        estimatedTransitTicks = Math.max(0L, estimatedTransitTicks);
        reasonKey = reasonKey == null ? "" : reasonKey;
    }

    /**
     * Creates a deliverable freight quote.
     *
     * @param providerId provider identifier
     * @param mode transport mode
     * @param freightCostUc UC freight charge
     * @param estimatedEnergyEu estimated EU energy
     * @param estimatedTransitTicks estimated transit ticks
     * @return deliverable quote
     */
    public static FreightQuote deliverable(
            String providerId,
            TransportMode mode,
            long freightCostUc,
            long estimatedEnergyEu,
            long estimatedTransitTicks) {
        return new FreightQuote(true, providerId, mode, freightCostUc, estimatedEnergyEu, estimatedTransitTicks, "");
    }

    /**
     * Creates an undeliverable freight quote.
     *
     * @param providerId provider identifier
     * @param reasonKey localization key explaining why unavailable
     * @return undeliverable quote
     */
    public static FreightQuote undeliverable(String providerId, String reasonKey) {
        return new FreightQuote(
                false,
                providerId,
                TransportMode.CUSTOM,
                0L,
                0L,
                0L,
                reasonKey == null || reasonKey.isBlank() ? "status.mnera.logistics.undeliverable" : reasonKey);
    }
}
