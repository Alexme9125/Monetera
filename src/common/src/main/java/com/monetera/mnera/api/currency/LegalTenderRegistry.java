package com.monetera.mnera.api.currency;

import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Layered, thread-safe registry of physical legal tender instruments denominated in
 * Universal Currency ({@code UC}).
 *
 * <p>Precedence follows Monetera's standard four-layer hierarchy:
 * {@code built-in < SPI/API < datapack < config}.
 *
 * <p>Pre-populates all 9 built-in {@link CurrencyDenomination} coins (with {@code mhera:coin}
 * aliased to {@code 1 UC}), while allowing addon mods and datapacks to register high-denomination
 * commercial notes, treasury bonds, or convertible tokens.
 */
public final class LegalTenderRegistry {

    private static final LegalTenderRegistry GLOBAL = createDefault();

    /**
     * Returns the shared global {@link LegalTenderRegistry} instance.
     *
     * @return global registry
     */
    public static LegalTenderRegistry global() {
        return GLOBAL;
    }

    private static final Comparator<LegalTenderSpec> DESCENDING_VALUE = Comparator
            .comparingLong(LegalTenderSpec::faceValueUc)
            .reversed()
            .thenComparing(LegalTenderSpec::tenderId);

    private final Map<String, LegalTenderSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, LegalTenderSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, LegalTenderSpec> datapack = new LinkedHashMap<>();
    private final Map<String, LegalTenderSpec> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /**
     * Creates an empty registry. Use {@link #createDefault()} for built-in denominations.
     */
    public LegalTenderRegistry() {
    }

    /**
     * Creates a registry pre-populated with all 9 built-in {@link CurrencyDenomination} tiers.
     *
     * @return default legal tender registry
     */
    public static LegalTenderRegistry createDefault() {
        LegalTenderRegistry registry = new LegalTenderRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /**
     * Populates all 9 standard Monetera coin denominations and the {@code mhera:coin} alias.
     */
    public synchronized void registerBuiltInDefaults() {
        for (CurrencyDenomination denom : CurrencyDenomination.values()) {
            LegalTenderSpec spec = LegalTenderSpec.fromDenomination(denom);
            builtIn.put(spec.tenderId(), spec);
        }
    }

    /**
     * Registers or replaces a legal tender spec in the SPI/API layer (survives datapack reload).
     *
     * @param spec legal tender specification
     */
    public synchronized void register(LegalTenderSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        spiAndApi.put(spec.tenderId(), spec);
    }

    /**
     * Removes a tender from the SPI/API layer.
     *
     * @param tenderId tender ID
     * @return {@code true} if removed
     */
    public synchronized boolean unregister(String tenderId) {
        if (tenderId == null || tenderId.isBlank()) {
            return false;
        }
        return spiAndApi.remove(tenderId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Registers or replaces a legal tender spec in the datapack layer.
     *
     * @param spec legal tender specification
     */
    public synchronized void registerDatapack(LegalTenderSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        disabledIds.remove(spec.tenderId());
        datapack.put(spec.tenderId(), spec);
    }

    /**
     * Registers or replaces a legal tender spec in the external config layer (highest precedence).
     *
     * @param spec legal tender specification
     */
    public synchronized void registerConfig(LegalTenderSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        disabledIds.remove(spec.tenderId());
        config.put(spec.tenderId(), spec);
    }

    /**
     * Clears only datapack and config overlays, preserving built-in and SPI/API registrations.
     */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /**
     * Resets all layers back to built-in defaults (for test isolation).
     */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi.clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
        registerBuiltInDefaults();
    }

    /**
     * Merges legal tender specs from datapack or config JSON.
     *
     * @param json JSON object or array
     * @param configLayer {@code true} for config precedence, {@code false} for datapack precedence
     * @return number of entries applied
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Legal tender JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("tenders")) {
            List<Object> list = JsonLite.asArray(obj.get("tenders"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /**
     * Looks up a legal tender specification by its tender ID.
     *
     * @param tenderId tender ID
     * @return matching spec if active
     */
    public synchronized Optional<LegalTenderSpec> getById(String tenderId) {
        if (tenderId == null || tenderId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(tenderId.trim().toLowerCase(Locale.ROOT)));
    }

    /**
     * Resolves a legal tender specification matching the given item registry ID (or alias).
     *
     * @param itemId item registry ID or bare coin path
     * @return matching spec if recognized
     */
    public synchronized Optional<LegalTenderSpec> findByItemId(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        for (LegalTenderSpec spec : effectiveListDescending()) {
            if (spec.matchesItemId(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the UC face value of {@code itemId}, or {@code 0L} if not recognized as legal tender.
     *
     * @param itemId item registry ID or alias
     * @return UC face value ({@code > 0}), or {@code 0L} if unrecognized
     */
    public long valueOf(String itemId) {
        return findByItemId(itemId).map(LegalTenderSpec::faceValueUc).orElse(0L);
    }

    /**
     * Checks whether {@code itemId} is recognized as legal tender.
     *
     * @param itemId item registry ID or alias
     * @return {@code true} if legal tender
     */
    public boolean isLegalTender(String itemId) {
        return valueOf(itemId) > 0L;
    }

    /**
     * Returns all active legal tender specifications sorted descending by {@link LegalTenderSpec#faceValueUc()}.
     *
     * @return unmodifiable list of active legal tender specs
     */
    public synchronized List<LegalTenderSpec> allTenders() {
        return Collections.unmodifiableList(effectiveListDescending());
    }

    /**
     * Decomposes a non-negative UC amount into a minimum-count ordered map of dispensable
     * {@link LegalTenderSpec} entries using greedy high-to-low change-making.
     *
     * @param uc non-negative amount in UC
     * @return ordered map from highest to lowest tender count
     */
    public Map<LegalTenderSpec, Integer> decompose(long uc) {
        return decompose(uc, LegalTenderSpec::dispensable);
    }

    /**
     * Decomposes a non-negative UC amount using only tenders accepted by {@code filter}.
     *
     * @param uc non-negative amount in UC
     * @param filter eligibility filter (e.g. {@link LegalTenderSpec#dispensable()} or mod-loaded filter)
     * @return ordered map from highest to lowest tender count
     */
    public synchronized Map<LegalTenderSpec, Integer> decompose(long uc, Predicate<LegalTenderSpec> filter) {
        if (uc < 0L) {
            throw new IllegalArgumentException("Currency amount must be non-negative: " + uc);
        }
        Predicate<LegalTenderSpec> effectiveFilter = filter == null ? LegalTenderSpec::dispensable : filter;
        Map<LegalTenderSpec, Integer> result = new LinkedHashMap<>();
        long remaining = uc;
        for (LegalTenderSpec spec : effectiveListDescending()) {
            if (!effectiveFilter.test(spec)) {
                continue;
            }
            if (remaining >= spec.faceValueUc()) {
                long countLong = remaining / spec.faceValueUc();
                if (countLong > Integer.MAX_VALUE) {
                    throw new ArithmeticException("Tender count overflow for " + spec.tenderId() + ": " + countLong);
                }
                result.put(spec, (int) countLong);
                remaining %= spec.faceValueUc();
            }
            if (remaining == 0L) {
                break;
            }
        }
        return result;
    }

    /**
     * Decomposes {@code uc} directly into canonical item registry IDs and counts.
     *
     * @param uc non-negative UC amount
     * @param modLoaded optional mod-loaded predicate for preferred output aliases (e.g. {@code mhera:coin})
     * @return ordered map of {@code itemId -> count}
     */
    public Map<String, Integer> decomposeToItemIds(long uc, Predicate<String> modLoaded) {
        Map<LegalTenderSpec, Integer> decomposed = decompose(uc);
        Map<String, Integer> out = new LinkedHashMap<>(decomposed.size());
        for (Map.Entry<LegalTenderSpec, Integer> entry : decomposed.entrySet()) {
            String itemId = entry.getKey().canonicalItemId(modLoaded);
            out.merge(itemId, entry.getValue(), Integer::sum);
        }
        return out;
    }

    /**
     * Computes the total UC value of a map of item IDs to stack counts (ignoring non-tender items
     * if {@code strict == false}, or throwing if {@code strict == true}).
     *
     * @param itemCounts map of {@code itemId -> count}
     * @param strict if {@code true}, throws on unrecognized items
     * @return total UC value
     */
    public long totalValueByItemIds(Map<String, Integer> itemCounts, boolean strict) {
        if (itemCounts == null || itemCounts.isEmpty()) {
            return 0L;
        }
        long sum = 0L;
        for (Map.Entry<String, Integer> entry : itemCounts.entrySet()) {
            Integer count = entry.getValue();
            if (entry.getKey() == null || count == null || count == 0) {
                continue;
            }
            if (count < 0) {
                throw new IllegalArgumentException("Negative count for " + entry.getKey() + ": " + count);
            }
            Optional<LegalTenderSpec> spec = findByItemId(entry.getKey());
            if (spec.isEmpty() || !spec.get().depositable()) {
                if (strict) {
                    throw new IllegalArgumentException("Not depositable legal tender: " + entry.getKey());
                }
                continue;
            }
            sum = Math.addExact(sum, Math.multiplyExact(spec.get().faceValueUc(), count.longValue()));
        }
        return sum;
    }

    private Map<String, LegalTenderSpec> effectiveMap() {
        Map<String, LegalTenderSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi);
        merged.putAll(datapack);
        merged.putAll(config);
        for (String disabled : disabledIds) {
            merged.remove(disabled);
        }
        return merged;
    }

    private List<LegalTenderSpec> effectiveListDescending() {
        List<LegalTenderSpec> list = new ArrayList<>(effectiveMap().values());
        list.sort(DESCENDING_VALUE);
        return list;
    }

    private int applyList(List<Object> list, boolean configLayer) {
        int count = 0;
        for (Object item : list) {
            Map<String, Object> m = JsonLite.asObject(item);
            if (m != null && applySingle(m, configLayer)) {
                count++;
            }
        }
        return count;
    }

    private boolean applySingle(Map<String, Object> map, boolean configLayer) {
        if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
            String id = JsonLite.getString(map, "tenderId", JsonLite.getString(map, "id", null));
            if (id != null && !id.isBlank()) {
                disabledIds.add(id.trim().toLowerCase(Locale.ROOT));
                return true;
            }
            return false;
        }
        LegalTenderSpec spec = LegalTenderSpec.fromDataMap(map);
        if (configLayer) {
            registerConfig(spec);
        } else {
            registerDatapack(spec);
        }
        return true;
    }
}
