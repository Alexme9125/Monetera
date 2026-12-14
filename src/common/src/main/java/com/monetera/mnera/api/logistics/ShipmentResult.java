package com.monetera.mnera.api.logistics;

/**
 * Immutable outcome of dispatching a {@link ShipmentRequest} through a {@link LogisticsProvider}.
 *
 * @param accepted {@code true} if the shipment was accepted for delivery
 * @param trackingId provider-assigned tracking identifier (empty if rejected)
 * @param status lifecycle status of the shipment
 * @param estimatedEnergyFe rated energy per shipment in FE
 * @param chargedFreightUc accepted freight quotation in UC ({@code >= 0})
 * @param estimatedTransitTicks estimated transit ticks ({@code >= 0})
 * @param messageKey localization key describing the outcome
 */
public record ShipmentResult(
        boolean accepted,
        String trackingId,
        ShipmentStatus status,
        long chargedFreightUc,
        long estimatedEnergyFe,
        long estimatedTransitTicks,
        String messageKey) {

    /**
     * Lifecycle state of a logistics shipment.
     */
    public enum ShipmentStatus {
        ACCEPTED,
        IN_TRANSIT,
        DELIVERED,
        REJECTED,
        FAILED
    }

    public ShipmentResult {
        trackingId = trackingId == null ? "" : trackingId.trim();
        status = status == null ? (accepted ? ShipmentStatus.ACCEPTED : ShipmentStatus.REJECTED) : status;
        chargedFreightUc = Math.max(0L, chargedFreightUc);
        estimatedEnergyFe = Math.max(0L, estimatedEnergyFe);
        estimatedTransitTicks = Math.max(0L, estimatedTransitTicks);
        messageKey = messageKey == null ? "" : messageKey;
    }

    /**
     * Creates an accepted shipment result.
     *
     * @param trackingId tracking identifier
     * @param chargedFreightUc freight quotation in UC
     * @param estimatedTransitTicks estimated transit ticks
     * @return accepted result
     */
    public static ShipmentResult accepted(
            String trackingId, long chargedFreightUc, long estimatedTransitTicks) {
        return accepted(trackingId, chargedFreightUc, 0, estimatedTransitTicks);
    }

    /** Returns the accepted route cost and electrical estimate. No ledger transaction occurs. */
    public static ShipmentResult accepted(
            String trackingId, long chargedFreightUc, long estimatedEnergyFe, long estimatedTransitTicks) {
        return new ShipmentResult(
                true,
                trackingId,
                ShipmentStatus.ACCEPTED,
                chargedFreightUc,
                estimatedEnergyFe,
                estimatedTransitTicks,
                "status.mnera.logistics.accepted");
    }

    /**
     * Creates a rejected shipment result.
     *
     * @param messageKey failure localization key
     * @return rejected result
     */
    public static ShipmentResult rejected(String messageKey) {
        return new ShipmentResult(
                false,
                "",
                ShipmentStatus.REJECTED,
                0L,
                0L,
                0L,
                messageKey == null || messageKey.isBlank() ? "status.mnera.logistics.rejected" : messageKey);
    }
}
