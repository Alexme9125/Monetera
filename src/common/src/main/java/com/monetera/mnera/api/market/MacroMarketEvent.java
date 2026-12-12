package com.monetera.mnera.api.market;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TradeGood;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable macro-economic market event (e.g. bumper harvest, mining collapse, trade route
 * disruption, monetary tightening) with explicit lifecycle ticks, scope targeting, price/demand
 * multipliers, and localization keys for UI banners and CPI trend chart markers.
 */
public final class MacroMarketEvent {

    /** Granularity of goods affected by a {@link MacroMarketEvent}. */
    public enum ScopeType {
        GLOBAL,
        CATEGORY,
        BIOME,
        ITEM
    }

    private final String eventId;
    private final String titleKey;
    private final String descriptionKey;
    private final ScopeType scopeType;
    private final Set<String> scopeTargets;
    private final double cpiMultiplier;
    private final double buyPriceMultiplier;
    private final double sellPriceMultiplier;
    private final double demandWeightMultiplier;
    private final double quantityMultiplier;
    private final long startTick;
    private final long durationTicks;
    private final double triggerWeight;

    private MacroMarketEvent(Builder b) {
        if (b.eventId == null || b.eventId.isBlank()) {
            throw new IllegalArgumentException("MacroMarketEvent eventId must not be blank");
        }
        this.eventId = b.eventId.trim().toLowerCase(Locale.ROOT);
        this.titleKey = (b.titleKey == null || b.titleKey.isBlank())
                ? "event." + this.eventId.replace(':', '.') + ".title"
                : b.titleKey.trim();
        this.descriptionKey = (b.descriptionKey == null || b.descriptionKey.isBlank())
                ? "event." + this.eventId.replace(':', '.') + ".desc"
                : b.descriptionKey.trim();
        this.scopeType = b.scopeType == null ? ScopeType.GLOBAL : b.scopeType;

        Set<String> targets = new LinkedHashSet<>();
        if (b.scopeTargets != null) {
            for (String t : b.scopeTargets) {
                if (t != null && !t.isBlank()) {
                    targets.add(t.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        this.scopeTargets = Collections.unmodifiableSet(targets);
        this.cpiMultiplier = scopeType == ScopeType.GLOBAL ? sanitizePositive(b.cpiMultiplier, 1.0) : 1.0;
        this.buyPriceMultiplier = sanitizePositive(b.buyPriceMultiplier, 1.0);
        this.sellPriceMultiplier = sanitizePositive(b.sellPriceMultiplier, 1.0);
        this.demandWeightMultiplier = sanitizePositive(b.demandWeightMultiplier, 1.0);
        this.quantityMultiplier = sanitizePositive(b.quantityMultiplier, 1.0);
        this.startTick = Math.max(0L, b.startTick);
        this.durationTicks = Math.max(0L, b.durationTicks);
        this.triggerWeight = sanitizePositive(b.triggerWeight, 1.0);
    }

    private static double sanitizePositive(double v, double fallback) {
        return Double.isFinite(v) && v > 0.0 ? v : fallback;
    }

    /**
     * Creates a builder for a {@link MacroMarketEvent}.
     *
     * @param eventId unique event ID (e.g. {@code "mnera:bumper_harvest"})
     * @return builder instance
     */
    public static Builder builder(String eventId) {
        return new Builder(eventId);
    }

    /** @return unique lowercase event identifier */
    public String eventId() {
        return eventId;
    }

    /** @return localization key for event title */
    public String titleKey() {
        return titleKey;
    }

    /** @return localization key for event description */
    public String descriptionKey() {
        return descriptionKey;
    }

    /** @return event targeting scope */
    public ScopeType scopeType() {
        return scopeType;
    }

    /** @return normalized lowercase scope targets (empty for {@link ScopeType#GLOBAL}) */
    public Set<String> scopeTargets() {
        return scopeTargets;
    }

    /** Independent temporary adjustment to global CPI. Ordinary item and regional events leave it at one. */
    public double cpiMultiplier() {
        return cpiMultiplier;
    }

    /** @return price multiplier applied to village buy orders */
    public double buyPriceMultiplier() {
        return buyPriceMultiplier;
    }

    /** @return price multiplier applied to village sell orders */
    public double sellPriceMultiplier() {
        return sellPriceMultiplier;
    }

    /** @return candidate weight multiplier applied during demand order generation */
    public double demandWeightMultiplier() {
        return demandWeightMultiplier;
    }

    /** @return order quantity multiplier applied during demand order generation */
    public double quantityMultiplier() {
        return quantityMultiplier;
    }

    /** @return world tick when this active event started */
    public long startTick() {
        return startTick;
    }

    /** @return duration in ticks ({@code 0} means indefinite until dismissed) */
    public long durationTicks() {
        return durationTicks;
    }

    /** @return end tick exclusive ({@link Long#MAX_VALUE} if indefinite) */
    public long endTick() {
        if (durationTicks <= 0L) {
            return Long.MAX_VALUE;
        }
        return Long.MAX_VALUE - startTick < durationTicks ? Long.MAX_VALUE : startTick + durationTicks;
    }

    /** @return relative selection weight when drawing from the event pool */
    public double triggerWeight() {
        return triggerWeight;
    }

    /**
     * Returns whether this event is active at {@code currentTick}.
     *
     * @param currentTick world tick (negative values treat active events as running)
     * @return {@code true} if active
     */
    public boolean isActiveAt(long currentTick) {
        if (currentTick < 0L) {
            return true;
        }
        if (currentTick < startTick) {
            return false;
        }
        return durationTicks <= 0L || currentTick < endTick();
    }

    /**
     * Checks whether this event applies to {@code good} in a village of {@code biomeId}.
     *
     * @param good trade good (nullable for biome-only checks)
     * @param biomeId village biome ID or style key (nullable)
     * @return {@code true} if affected
     */
    public boolean matches(TradeGood good, String biomeId) {
        return switch (scopeType) {
            case GLOBAL -> true;
            case ITEM -> {
                if (good == null || scopeTargets.isEmpty()) {
                    yield false;
                }
                yield scopeTargets.contains(good.itemId().toLowerCase(Locale.ROOT))
                        || scopeTargets.contains(good.id().toLowerCase(Locale.ROOT));
            }
            case CATEGORY -> {
                if (good == null || scopeTargets.isEmpty()) {
                    yield false;
                }
                String catEnum = good.category().name().toLowerCase(Locale.ROOT);
                String catNs = "mnera:" + catEnum;
                if (scopeTargets.contains(catEnum) || scopeTargets.contains(catNs)) {
                    yield true;
                }
                String openCat = good.categoryId();
                yield openCat != null && scopeTargets.contains(openCat.toLowerCase(Locale.ROOT));
            }
            case BIOME -> {
                if (biomeId == null || biomeId.isBlank() || scopeTargets.isEmpty()) {
                    yield false;
                }
                String lower = biomeId.trim().toLowerCase(Locale.ROOT);
                if (scopeTargets.contains(lower)) {
                    yield true;
                }
                String style = TradeGood.normalizeBiomeStyle(lower);
                yield style != null && scopeTargets.contains(style);
            }
        };
    }

    /**
     * Returns the price multiplier for either village buy or village sell orders.
     *
     * @param isVillageBuying {@code true} for village buy orders, {@code false} for village sell orders
     * @return price multiplier
     */
    public double priceMultiplierFor(boolean isVillageBuying) {
        return isVillageBuying ? buyPriceMultiplier : sellPriceMultiplier;
    }

    /**
     * Instantiates an active copy of this event starting at {@code startTick} with its default duration.
     *
     * @param startTick world tick
     * @return active event copy
     */
    public MacroMarketEvent activateAt(long startTick) {
        return activateAt(startTick, this.durationTicks);
    }

    /**
     * Instantiates an active copy of this event starting at {@code startTick} with an explicit duration.
     *
     * @param startTick world tick
     * @param durationTicks duration in ticks ({@code 0} for indefinite)
     * @return active event copy
     */
    public MacroMarketEvent activateAt(long startTick, long durationTicks) {
        return builder(eventId)
                .titleKey(titleKey)
                .descriptionKey(descriptionKey)
                .scope(scopeType, scopeTargets)
                .cpiMultiplier(cpiMultiplier)
                .buyPriceMultiplier(buyPriceMultiplier)
                .sellPriceMultiplier(sellPriceMultiplier)
                .demandWeightMultiplier(demandWeightMultiplier)
                .quantityMultiplier(quantityMultiplier)
                .startTick(startTick)
                .durationTicks(durationTicks)
                .triggerWeight(triggerWeight)
                .build();
    }

    /**
     * Serializes this event into a JSON-compatible map.
     *
     * @return ordered map
     */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("eventId", eventId);
        map.put("titleKey", titleKey);
        map.put("descriptionKey", descriptionKey);
        map.put("scopeType", scopeType.name());
        if (!scopeTargets.isEmpty()) {
            map.put("scopeTargets", new ArrayList<>(scopeTargets));
        }
        if (cpiMultiplier != 1.0) map.put("cpiMultiplier", cpiMultiplier);
        map.put("buyPriceMultiplier", buyPriceMultiplier);
        map.put("sellPriceMultiplier", sellPriceMultiplier);
        map.put("demandWeightMultiplier", demandWeightMultiplier);
        map.put("quantityMultiplier", quantityMultiplier);
        map.put("startTick", startTick);
        map.put("durationTicks", durationTicks);
        map.put("triggerWeight", triggerWeight);
        return map;
    }

    /**
     * Parses a {@link MacroMarketEvent} from a JSON map (supporting datapack aliases).
     *
     * @param map JSON object map
     * @return parsed market event
     */
    public static MacroMarketEvent fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "MacroMarketEvent map must not be null");
        String id = JsonLite.getString(map, "eventId", JsonLite.getString(map, "id", null));
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("MacroMarketEvent requires 'eventId'");
        }
        String scopeRaw = JsonLite.getString(map, "scopeType", JsonLite.getString(map, "scope", ScopeType.GLOBAL.name()));
        ScopeType scopeType;
        try {
            scopeType = ScopeType.valueOf(scopeRaw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            scopeType = ScopeType.GLOBAL;
        }
        List<String> targets;
        if (map.containsKey("scopeTargets")) {
            targets = JsonLite.getStringList(map, "scopeTargets");
        } else if (map.containsKey("targets")) {
            targets = JsonLite.getStringList(map, "targets");
        } else {
            String single = JsonLite.getString(map, "scopeTarget", JsonLite.getString(map, "target", null));
            targets = (single == null || single.isBlank()) ? List.of() : List.of(single);
        }

        double uniformPrice = JsonLite.getDouble(map, "priceMultiplier", 1.0);
        double buyMult = map.containsKey("buyPriceMultiplier")
                ? JsonLite.getDouble(map, "buyPriceMultiplier", uniformPrice)
                : uniformPrice;
        double sellMult = map.containsKey("sellPriceMultiplier")
                ? JsonLite.getDouble(map, "sellPriceMultiplier", uniformPrice)
                : uniformPrice;
        double demandMult = map.containsKey("demandWeightMultiplier")
                ? JsonLite.getDouble(map, "demandWeightMultiplier", 1.0)
                : JsonLite.getDouble(map, "demandMultiplier", 1.0);
        double qtyMult = JsonLite.getDouble(map, "quantityMultiplier", 1.0);

        return builder(id)
                .titleKey(JsonLite.getString(map, "titleKey", null))
                .descriptionKey(JsonLite.getString(map, "descriptionKey", null))
                .scope(scopeType, targets)
                .cpiMultiplier("GLOBAL".equalsIgnoreCase(scopeRaw.trim()) ? JsonLite.getDouble(map, "cpiMultiplier", 1.0) : 1.0)
                .buyPriceMultiplier(buyMult)
                .sellPriceMultiplier(sellMult)
                .demandWeightMultiplier(demandMult)
                .quantityMultiplier(qtyMult)
                .startTick(JsonLite.getLong(map, "startTick", 0L))
                .durationTicks(JsonLite.getLong(map, "durationTicks", 0L))
                .triggerWeight(JsonLite.getDouble(map, "triggerWeight", 1.0))
                .build();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MacroMarketEvent)) {
            return false;
        }
        MacroMarketEvent that = (MacroMarketEvent) o;
        return Double.compare(that.cpiMultiplier, cpiMultiplier) == 0
                && Double.compare(that.buyPriceMultiplier, buyPriceMultiplier) == 0
                && Double.compare(that.sellPriceMultiplier, sellPriceMultiplier) == 0
                && Double.compare(that.demandWeightMultiplier, demandWeightMultiplier) == 0
                && Double.compare(that.quantityMultiplier, quantityMultiplier) == 0
                && startTick == that.startTick
                && durationTicks == that.durationTicks
                && Double.compare(that.triggerWeight, triggerWeight) == 0
                && eventId.equals(that.eventId)
                && titleKey.equals(that.titleKey)
                && descriptionKey.equals(that.descriptionKey)
                && scopeType == that.scopeType
                && scopeTargets.equals(that.scopeTargets);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                eventId, titleKey, descriptionKey, scopeType, scopeTargets,
                cpiMultiplier, buyPriceMultiplier, sellPriceMultiplier, demandWeightMultiplier,
                quantityMultiplier, startTick, durationTicks, triggerWeight);
    }

    @Override
    public String toString() {
        return "MacroMarketEvent{" + eventId + " [" + scopeType + "], buy=" + buyPriceMultiplier
                + "x, sell=" + sellPriceMultiplier + "x}";
    }

    /** Fluent builder for {@link MacroMarketEvent}. */
    public static final class Builder {
        private final String eventId;
        private String titleKey;
        private String descriptionKey;
        private ScopeType scopeType = ScopeType.GLOBAL;
        private Set<String> scopeTargets = new LinkedHashSet<>();
        private double cpiMultiplier = 1.0;
        private double buyPriceMultiplier = 1.0;
        private double sellPriceMultiplier = 1.0;
        private double demandWeightMultiplier = 1.0;
        private double quantityMultiplier = 1.0;
        private long startTick = 0L;
        private long durationTicks = 0L;
        private double triggerWeight = 1.0;

        Builder(String eventId) {
            this.eventId = eventId;
        }

        public Builder titleKey(String titleKey) {
            this.titleKey = titleKey;
            return this;
        }

        public Builder descriptionKey(String descriptionKey) {
            this.descriptionKey = descriptionKey;
            return this;
        }

        public Builder scope(ScopeType scopeType, String... targets) {
            this.scopeType = scopeType;
            this.scopeTargets = new LinkedHashSet<>();
            if (targets != null) {
                Collections.addAll(this.scopeTargets, targets);
            }
            return this;
        }

        public Builder scope(ScopeType scopeType, Collection<String> targets) {
            this.scopeType = scopeType;
            this.scopeTargets = new LinkedHashSet<>();
            if (targets != null) {
                this.scopeTargets.addAll(targets);
            }
            return this;
        }

        /** Sets an optional CPI shock on a global event, separate from per-item price multipliers. */
        public Builder cpiMultiplier(double multiplier) {
            this.cpiMultiplier = multiplier;
            return this;
        }

        public Builder priceMultiplier(double multiplier) {
            this.buyPriceMultiplier = multiplier;
            this.sellPriceMultiplier = multiplier;
            return this;
        }

        public Builder buyPriceMultiplier(double multiplier) {
            this.buyPriceMultiplier = multiplier;
            return this;
        }

        public Builder sellPriceMultiplier(double multiplier) {
            this.sellPriceMultiplier = multiplier;
            return this;
        }

        public Builder demandWeightMultiplier(double multiplier) {
            this.demandWeightMultiplier = multiplier;
            return this;
        }

        public Builder quantityMultiplier(double multiplier) {
            this.quantityMultiplier = multiplier;
            return this;
        }

        public Builder startTick(long startTick) {
            this.startTick = startTick;
            return this;
        }

        public Builder durationTicks(long durationTicks) {
            this.durationTicks = durationTicks;
            return this;
        }

        public Builder triggerWeight(double triggerWeight) {
            this.triggerWeight = triggerWeight;
            return this;
        }

        public MacroMarketEvent build() {
            return new MacroMarketEvent(this);
        }
    }
}
