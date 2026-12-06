package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.village.OrderSide;

import java.util.Objects;

/**
 * SPI allowing addons to adjust candidate selection weights during
 * {@link com.monetera.mnera.core.DemandGenerator} order generation (e.g. guild specialization
 * bonuses, regional trade treaties, RPG reputation, or seasonal festival demand).
 */
public interface OrderWeightModifier {

    /**
     * Context describing a candidate trade good being weighted for order selection.
     *
     * @param good candidate trade good
     * @param side canonical {@link OrderSide} ({@code VILLAGE_SELLS} or {@code VILLAGE_BUYS})
     * @param villageLevel village level ({@code >= 1})
     * @param biomeId village biome ID or architectural style key
     * @param villageBalance current village treasury balance in UC
     * @param season current active season (or {@link Season#NONE})
     * @param maxUnlockedTier effective maximum unlocked industrial tier
     */
    record OrderWeightContext(
            TradeGood good,
            OrderSide side,
            int villageLevel,
            String biomeId,
            long villageBalance,
            Season season,
            int maxUnlockedTier) {
        public OrderWeightContext {
            Objects.requireNonNull(good, "good");
            Objects.requireNonNull(side, "side");
            season = season == null ? Season.NONE : season;
        }
    }

    /** @return unique non-blank modifier identifier */
    String modifierId();

    /** @return ordering priority (ascending; default {@code 0}) */
    default int priority() {
        return 0;
    }

    /**
     * Computes the updated candidate selection weight given {@code currentWeight}.
     * Returning {@code <= 0.0} suppresses the candidate from selection.
     *
     * @param context candidate context
     * @param currentWeight incoming weight ({@code > 0.0})
     * @return adjusted weight
     */
    double modifyWeight(OrderWeightContext context, double currentWeight);
}
