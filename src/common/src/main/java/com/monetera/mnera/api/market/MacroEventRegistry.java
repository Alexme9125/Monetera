package com.monetera.mnera.api.market;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TradeGood;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Thread-safe, layered registry managing both the pool of triggerable {@link MacroMarketEvent}
 * templates (from built-in/SPI/datapack/config) and currently active runtime market events.
 *
 * <p>Integrated into {@link PricingPipeline}, {@link com.monetera.mnera.core.DemandGenerator},
 * and {@link com.monetera.mnera.core.MacroEconomyEngine.PriceSnapshot} historical markers.
 */
public final class MacroEventRegistry {

    private static final MacroEventRegistry GLOBAL = new MacroEventRegistry();

    /** @return shared global {@link MacroEventRegistry} instance */
    public static MacroEventRegistry global() {
        return GLOBAL;
    }

    private final Map<String, MacroMarketEvent> builtInTemplates = new LinkedHashMap<>();
    private final Map<String, MacroMarketEvent> spiTemplates = new LinkedHashMap<>();
    private final Map<String, MacroMarketEvent> datapackTemplates = new LinkedHashMap<>();
    private final Map<String, MacroMarketEvent> configTemplates = new LinkedHashMap<>();
    private final Set<String> disabledTemplateIds = new LinkedHashSet<>();

    private final Map<String, MacroMarketEvent> activeEvents = new LinkedHashMap<>();

    private final MacroEventRegistry templates;

    /** Creates an isolated event registry, including its own template set. */
    public MacroEventRegistry() {
        this(null);
    }

    private MacroEventRegistry(MacroEventRegistry templates) {
        this.templates = templates;
    }

    /** Creates an empty world event set backed by the live global template definitions. */
    public static MacroEventRegistry forWorld() {
        return new MacroEventRegistry(GLOBAL);
    }

    /** Registers a template in the SPI/API layer (survives datapack reload). */
    public synchronized void registerTemplate(MacroMarketEvent template) {
        Objects.requireNonNull(template, "template must not be null");
        spiTemplates().put(template.eventId(), template);
    }

    /** Unregisters a template from the SPI/API layer. */
    public synchronized boolean unregisterTemplate(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        return spiTemplates().remove(eventId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Merges event templates from datapack or config JSON ({@code data/<ns>/mnera/market_events/*.json}).
     *
     * @param json JSON object or array
     * @param configLayer {@code true} for config precedence, {@code false} for datapack precedence
     * @return number of entries applied
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyTemplateList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Market events JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                configTemplates.clear();
            } else {
                datapackTemplates.clear();
            }
        }
        if (obj.containsKey("events")) {
            List<Object> list = JsonLite.asArray(obj.get("events"));
            return list == null ? 0 : applyTemplateList(list, configLayer);
        }
        return applySingleTemplate(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /** Looks up an event template by ID across all precedence layers. */
    public synchronized Optional<MacroMarketEvent> getTemplate(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveTemplates().get(eventId.trim().toLowerCase(Locale.ROOT)));
    }

    /** @return unmodifiable list of all active event pool templates */
    public synchronized List<MacroMarketEvent> allTemplates() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveTemplates().values()));
    }

    /**
     * Activates an explicit {@link MacroMarketEvent} immediately.
     *
     * @param activeEvent event instance to activate
     */
    public synchronized void triggerEvent(MacroMarketEvent activeEvent) {
        Objects.requireNonNull(activeEvent, "activeEvent must not be null");
        activeEvents.put(activeEvent.eventId(), activeEvent);
    }

    /**
     * Activates a registered template by ID at {@code startTick}.
     *
     * @param eventId template ID
     * @param startTick current world tick
     * @return activated event if template exists
     */
    public synchronized Optional<MacroMarketEvent> triggerFromPool(String eventId, long startTick) {
        Optional<MacroMarketEvent> tpl = getTemplate(eventId);
        if (tpl.isEmpty()) {
            return Optional.empty();
        }
        MacroMarketEvent activated = tpl.get().activateAt(startTick);
        activeEvents.put(activated.eventId(), activated);
        return Optional.of(activated);
    }

    /**
     * Randomly draws and activates one event from the template pool weighted by {@link MacroMarketEvent#triggerWeight()}.
     *
     * @param startTick current world tick
     * @param random RNG source
     * @return activated event, or empty if pool is empty
     */
    public synchronized Optional<MacroMarketEvent> triggerRandomFromPool(long startTick, Random random) {
        List<MacroMarketEvent> pool = new ArrayList<>(effectiveTemplates().values());
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        Random rng = random == null ? new Random() : random;
        double totalWeight = 0.0;
        for (MacroMarketEvent e : pool) {
            totalWeight += Math.max(0.001, e.triggerWeight());
        }
        double roll = rng.nextDouble() * totalWeight;
        double acc = 0.0;
        MacroMarketEvent chosen = pool.get(pool.size() - 1);
        for (MacroMarketEvent e : pool) {
            acc += Math.max(0.001, e.triggerWeight());
            if (roll <= acc) {
                chosen = e;
                break;
            }
        }
        MacroMarketEvent activated = chosen.activateAt(startTick);
        activeEvents.put(activated.eventId(), activated);
        return Optional.of(activated);
    }

    /**
     * Dismisses an active running market event by ID.
     *
     * @param eventId event ID
     * @return {@code true} if removed
     */
    public synchronized boolean dismissEvent(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        return activeEvents.remove(eventId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Removes all active events whose duration has elapsed at {@code currentTick}.
     *
     * @param currentTick current world tick
     * @return number of expired events pruned
     */
    public synchronized int pruneExpired(long currentTick) {
        if (currentTick < 0L) {
            return 0;
        }
        int removed = 0;
        Iterator<MacroMarketEvent> it = activeEvents.values().iterator();
        while (it.hasNext()) {
            MacroMarketEvent ev = it.next();
            if (ev.durationTicks() > 0L && currentTick >= ev.endTick()) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    /** @return unmodifiable list of all currently registered active events */
    public synchronized List<MacroMarketEvent> activeEvents() {
        return Collections.unmodifiableList(new ArrayList<>(activeEvents.values()));
    }

    /**
     * Returns all active events live at {@code currentTick}.
     *
     * @param currentTick world tick (negative treats all registered active events as live)
     * @return unmodifiable list of live events
     */
    public synchronized List<MacroMarketEvent> activeEventsAt(long currentTick) {
        if (activeEvents.isEmpty()) {
            return List.of();
        }
        List<MacroMarketEvent> live = new ArrayList<>();
        for (MacroMarketEvent ev : activeEvents.values()) {
            if (ev.isActiveAt(currentTick)) {
                live.add(ev);
            }
        }
        return Collections.unmodifiableList(live);
    }

    /** Only specifically declared global shocks move the world index. Never reapply item price factors. */
    public synchronized double cpiMultiplierAt(long tick) {
        double log = 0;
        for (MacroMarketEvent event : activeEvents.values()) {
            if (event.cpiMultiplier() != 1.0 && event.isActiveAt(tick)) log += Math.log(event.cpiMultiplier());
        }
        return Math.exp(Math.max(-Math.log(8), Math.min(Math.log(8), log)));
    }

    /**
     * Returns IDs of all active events live at {@code currentTick} (used for {@code PriceSnapshot} markers).
     *
     * @param currentTick world tick
     * @return unmodifiable list of active event IDs
     */
    public synchronized List<String> activeEventIdsAt(long currentTick) {
        if (activeEvents.isEmpty()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (MacroMarketEvent ev : activeEvents.values()) {
            if (ev.isActiveAt(currentTick)) {
                ids.add(ev.eventId());
            }
        }
        return Collections.unmodifiableList(ids);
    }

    /**
     * Computes the combined price multiplier from all live events matching {@code good} and {@code biomeId}.
     * Returns {@code 1.0} when no matching events are active.
     */
    public synchronized double effectivePriceMultiplier(
            TradeGood good, String biomeId, boolean isVillageBuying, long currentTick) {
        if (activeEvents.isEmpty()) {
            return 1.0;
        }
        double mult = 1.0;
        for (MacroMarketEvent ev : activeEvents.values()) {
            if (ev.isActiveAt(currentTick) && ev.matches(good, biomeId)) {
                mult *= ev.priceMultiplierFor(isVillageBuying);
            }
        }
        return Double.isFinite(mult) && mult > 0.0 ? mult : 1.0;
    }

    /**
     * Computes the combined demand candidate weight multiplier from all live matching events.
     */
    public synchronized double effectiveDemandWeightMultiplier(
            TradeGood good, String biomeId, long currentTick) {
        if (activeEvents.isEmpty()) {
            return 1.0;
        }
        double mult = 1.0;
        for (MacroMarketEvent ev : activeEvents.values()) {
            if (ev.isActiveAt(currentTick) && ev.matches(good, biomeId)) {
                mult *= ev.demandWeightMultiplier();
            }
        }
        return Double.isFinite(mult) && mult > 0.0 ? mult : 1.0;
    }

    /**
     * Computes the combined order quantity multiplier from all live matching events.
     */
    public synchronized double effectiveQuantityMultiplier(
            TradeGood good, String biomeId, long currentTick) {
        if (activeEvents.isEmpty()) {
            return 1.0;
        }
        double mult = 1.0;
        for (MacroMarketEvent ev : activeEvents.values()) {
            if (ev.isActiveAt(currentTick) && ev.matches(good, biomeId)) {
                mult *= ev.quantityMultiplier();
            }
        }
        return Double.isFinite(mult) && mult > 0.0 ? mult : 1.0;
    }

    /** Exports currently active events for world persistence. */
    public synchronized List<Map<String, Object>> toActiveEventsDataList() {
        List<Map<String, Object>> list = new ArrayList<>(activeEvents.size());
        for (MacroMarketEvent ev : activeEvents.values()) {
            list.add(ev.toDataMap());
        }
        return list;
    }

    /** Restores active events from persisted world data. */
    public synchronized void loadActiveEventsFromDataList(List<Object> list) {
        Map<String, MacroMarketEvent> restored = new LinkedHashMap<>();
        for (Object item : list == null ? List.of() : list) {
            Map<String, Object> m = JsonLite.asObject(item);
            if (m != null) {
                MacroMarketEvent ev = MacroMarketEvent.fromDataMap(m);
                restored.put(ev.eventId(), ev);
            }
        }
        activeEvents.clear();
        activeEvents.putAll(restored);
    }

    /** Clears datapack and config template layers while preserving SPI templates and running events. */
    public synchronized void clearReloadableLayers() {
        datapackTemplates.clear();
        configTemplates.clear();
        disabledTemplateIds.clear();
    }

    /** Clears all active events. */
    public synchronized void clearActiveEvents() {
        activeEvents.clear();
    }

    /** Resets all layers and active events (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtInTemplates.clear();
        spiTemplates().clear();
        datapackTemplates.clear();
        configTemplates.clear();
        disabledTemplateIds.clear();
        activeEvents.clear();
    }

    private synchronized Map<String, MacroMarketEvent> effectiveTemplates() {
        Map<String, MacroMarketEvent> merged = templates == null
                ? new LinkedHashMap<>() : templates.effectiveTemplates();
        merged.putAll(builtInTemplates);
        merged.putAll(spiTemplates());
        merged.putAll(datapackTemplates);
        merged.putAll(configTemplates);
        for (String disabled : disabledTemplateIds) {
            merged.remove(disabled);
        }
        return merged;
    }

    private int applyTemplateList(List<Object> list, boolean configLayer) {
        int count = 0;
        for (Object elem : list) {
            Map<String, Object> m = JsonLite.asObject(elem);
            if (m != null && applySingleTemplate(m, configLayer)) {
                count++;
            }
        }
        return count;
    }

    private boolean applySingleTemplate(Map<String, Object> map, boolean configLayer) {
        if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
            String id = JsonLite.getString(map, "eventId", JsonLite.getString(map, "id", null));
            if (id != null && !id.isBlank()) {
                disabledTemplateIds.add(id.trim().toLowerCase(Locale.ROOT));
                return true;
            }
            return false;
        }
        MacroMarketEvent ev = MacroMarketEvent.fromDataMap(map);
        disabledTemplateIds.remove(ev.eventId());
        if (configLayer) {
            configTemplates.put(ev.eventId(), ev);
        } else {
            datapackTemplates.put(ev.eventId(), ev);
        }
        return true;
    }

    private Map<String, MacroMarketEvent> spiTemplates() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiTemplates) : spiTemplates;
    }
}
