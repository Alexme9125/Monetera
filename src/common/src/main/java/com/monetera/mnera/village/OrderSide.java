package com.monetera.mnera.village;

import com.monetera.mnera.core.DemandGenerator;

/**
 * Canonical direction of a trade order from the village's perspective.
 */
public enum OrderSide {
    /**
     * Village sells goods to the player/company: player pays UC, purchased goods deposit into
     * Cooperation Hub Outbound slots ({@code 500..999}).
     */
    VILLAGE_SELLS,

    /**
     * Village buys goods from the player/company: goods are consumed from Cooperation Hub
     * Inbound slots ({@code 0..499}), and village pays UC from {@code villageBalance}.
     */
    VILLAGE_BUYS;

    /**
     * Converts this canonical side to the legacy {@link DemandGenerator.OrderSide} enum.
     *
     * @return legacy demand generator side
     */
    @SuppressWarnings("deprecation")
    public DemandGenerator.OrderSide toDemandOrderSide() {
        return this == VILLAGE_SELLS
                ? DemandGenerator.OrderSide.VILLAGE_SELLS
                : DemandGenerator.OrderSide.VILLAGE_BUYS;
    }

    /**
     * Converts a legacy {@link DemandGenerator.OrderSide} into the canonical {@link OrderSide}.
     *
     * @param legacySide legacy side
     * @return canonical side
     */
    @SuppressWarnings("deprecation")
    public static OrderSide fromDemandOrderSide(DemandGenerator.OrderSide legacySide) {
        return legacySide == DemandGenerator.OrderSide.VILLAGE_SELLS ? VILLAGE_SELLS : VILLAGE_BUYS;
    }
}
