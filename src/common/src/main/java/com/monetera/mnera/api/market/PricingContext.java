package com.monetera.mnera.api.market;

import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable input context supplied to every {@link PricingFactor} in a {@link PricingPipeline}.
 *
 * @param good trade good being quoted
 * @param villageLevel village level ({@code >= 1})
 * @param villageBalance current village balance in UC
 * @param biomeId village biome ID or architectural style key
 * @param currentSeason active calendar season (or {@link Season#NONE})
 * @param isVillageBuying {@code true} for village buy orders, {@code false} for village sell orders
 * @param engine macro-economy engine providing CPI, supply flow, and arbitrage floors
 * @param currentTick current world tick ({@code -1L} when unspecified)
 * @param villageId optional village UUID (nullable)
 * @param companyId optional guild/company account ID (nullable)
 * @param attributes optional custom key-value attributes (e.g. distance, reputation, tariff zone)
 */
public record PricingContext(
        TradeGood good,
        int villageLevel,
        long villageBalance,
        String biomeId,
        Season currentSeason,
        boolean isVillageBuying,
        MacroEconomyEngine engine,
        long currentTick,
        UUID villageId,
        String companyId,
        Map<String, Object> attributes) {

    /** Validates required fields and freezes attributes. */
    public PricingContext {
        Objects.requireNonNull(good, "good must not be null");
        Objects.requireNonNull(engine, "engine must not be null");
        currentSeason = currentSeason == null ? Season.NONE : currentSeason;
        attributes = (attributes == null || attributes.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /**
     * Convenience constructor matching standard {@link MacroEconomyEngine#quotePrice} arguments.
     */
    public PricingContext(
            TradeGood good,
            int villageLevel,
            long villageBalance,
            String biomeId,
            Season currentSeason,
            boolean isVillageBuying,
            MacroEconomyEngine engine) {
        this(good, villageLevel, villageBalance, biomeId, currentSeason, isVillageBuying,
                engine, -1L, null, null, Collections.emptyMap());
    }
}
