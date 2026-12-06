package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * SPI enabling extensions to inject additional dynamic trade orders (e.g. boss bounty procurement,
 * guild tenders, festival specialties, or cross-village arbitrage requests) into
 * {@link DemandGenerator#generate} alongside built-in village spot orders.
 */
public interface OrderSource {

    /**
     * Context passed to {@link #generateAdditionalOrders(OrderSourceContext)}.
     *
     * @param villageLevel village level ({@code >= 1})
     * @param biomeId village biome ID or architectural style key
     * @param villageBalance village treasury balance in UC
     * @param maxUnlockedTier effective unlocked industrial tier
     * @param season current season
     * @param economy live macro-economy engine
     * @param liveGoods available trade goods for the current world
     * @param baseSellOrders already-generated built-in sell orders
     * @param baseBuyOrders already-generated built-in buy orders
     * @param random deterministic RNG for this generation cycle
     */
    record OrderSourceContext(
            int villageLevel,
            String biomeId,
            long villageBalance,
            int maxUnlockedTier,
            Season season,
            MacroEconomyEngine economy,
            List<TradeGood> liveGoods,
            List<DemandGenerator.GeneratedOrder> baseSellOrders,
            List<DemandGenerator.GeneratedOrder> baseBuyOrders,
            Random random) {
        public OrderSourceContext {
            Objects.requireNonNull(economy, "economy");
            season = season == null ? Season.NONE : season;
            liveGoods = liveGoods == null ? List.of() : Collections.unmodifiableList(liveGoods);
            baseSellOrders = baseSellOrders == null ? List.of() : Collections.unmodifiableList(baseSellOrders);
            baseBuyOrders = baseBuyOrders == null ? List.of() : Collections.unmodifiableList(baseBuyOrders);
            random = random == null ? new Random() : random;
        }
    }

    /** @return unique non-blank order source identifier */
    String sourceId();

    /** @return execution priority (ascending; default {@code 0}) */
    default int priority() {
        return 0;
    }

    /**
     * Produces zero or more extra {@link DemandGenerator.GeneratedOrder}s to append to the
     * village's demand bundle (routed automatically into sell or buy lists by order side).
     *
     * @param context generation context
     * @return additional orders (never null; empty list if none)
     */
    List<DemandGenerator.GeneratedOrder> generateAdditionalOrders(OrderSourceContext context);
}
