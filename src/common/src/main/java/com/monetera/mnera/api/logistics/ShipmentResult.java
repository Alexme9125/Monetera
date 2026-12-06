package com.monetera.mnera.api.logistics;

/**
 * Immutable outcome of dispatching a {@link ShipmentRequest} through a {@link LogisticsProvider}.
 *
 * @param accepted {@code true} if the shipment was accepted for delivery
 * @param trackingId provider-assigned tracking identifier (empty if rejected)
 * @param status lifecycle status of the shipment
 * @param chargedFreightUc actual freight charge billed in UC ({@code >= 0})
 * @param estimatedTransitTicks estimated transit ticks ({@code >= 0})
 * @param messageKey localization key describing the outcome
 */
public record ShipmentResult(
        boolean accepted,
        String trackingId,
        ShipmentStatus status,
        long chargedFreightUc,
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
        estimatedTransitTicks = Math.max(0L, estimatedTransitTicks);
        messageKey = messageKey == null ? "" : messageKey;
    }

    /**
     * Creates an accepted shipment result.
     *
     * @param trackingId tracking identifier
     * @param chargedFreightUc freight charge in UC
     * @param estimatedTransitTicks estimated transit ticks
     * @return accepted result
     */
    public static ShipmentResult accepted(
            String trackingId, long chargedFreightUc, long estimatedTransitTicks) {
        return new ShipmentResult(
                true,
                trackingId,
                ShipmentStatus.ACCEPTED,
                chargedFreightUc,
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
                messageKey == null || messageKey.isBlank() ? "status.mnera.logistics.rejected" : messageKey);
    }
}
