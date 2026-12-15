package com.monetera.mnera.api.currency;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Open, layered registry for minting arbitrage precursor mappings, tag-based precursors, and
 * intrinsic per-unit reference valuations used by
 * {@link com.monetera.mnera.core.MacroEconomyEngine#computeMintingArbitrageFloor(String)}.
 *
 * <p>Precedence follows {@code built-in < SPI/API < datapack < config}.
 */
public final class MintArbitrageRegistry {

    private static final MintArbitrageRegistry GLOBAL = createDefault();

    /**
     * Returns the shared global {@link MintArbitrageRegistry} instance.
     *
     * @return global registry
     */
    public static MintArbitrageRegistry global() {
        return GLOBAL;
    }

    /**
     * Exact item-to-mintable-target precursor mapping (e.g. {@code mhera:iridium_shard} &rarr;
     * {@code mhera:iridium_ore} at ratio {@code 9}).
     *
     * @param precursorItemId precursor item registry ID
     * @param targetItemId resulting mintable item registry ID
     * @param ratio number of precursor units required per 1 target unit ({@code >= 1})
     */
    public record PrecursorSpec(String precursorItemId, String targetItemId, int ratio) {
        public PrecursorSpec {
            if (precursorItemId == null || precursorItemId.isBlank()) {
                throw new IllegalArgumentException("precursorItemId must not be blank");
            }
            if (targetItemId == null || targetItemId.isBlank()) {
                throw new IllegalArgumentException("targetItemId must not be blank");
            }
            if (ratio < 1) {
                throw new IllegalArgumentException("ratio must be >= 1, got " + ratio);
            }
            precursorItemId = precursorItemId.trim().toLowerCase(Locale.ROOT);
            targetItemId = targetItemId.trim().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Tag-to-mintable-target precursor mapping (e.g. {@code #raw_materials/iron} &rarr;
     * {@code minecraft:iron_ingot} at ratio {@code 1}).
     *
     * @param tagSpec normalized tag spec with leading {@code '#'}
     * @param targetItemId resulting mintable item registry ID
     * @param ratio number of precursor units required per 1 target unit ({@code >= 1})
     */
    public record TagPrecursorSpec(String tagSpec, String targetItemId, int ratio) {
        public TagPrecursorSpec {
            if (tagSpec == null || tagSpec.isBlank()) {
                throw new IllegalArgumentException("tagSpec must not be blank");
            }
            if (targetItemId == null || targetItemId.isBlank()) {
                throw new IllegalArgumentException("targetItemId must not be blank");
            }
            if (ratio < 1) {
                throw new IllegalArgumentException("ratio must be >= 1, got " + ratio);
            }
            tagSpec = CommonTagAliases.normalizeTagSpec(tagSpec);
            targetItemId = targetItemId.trim().toLowerCase(Locale.ROOT);
        }
    }

    private final Map<String, PrecursorSpec> builtInPrecursors = new LinkedHashMap<>();
    private final Map<String, PrecursorSpec> spiPrecursors = new LinkedHashMap<>();
    private final Map<String, PrecursorSpec> dataPrecursors = new LinkedHashMap<>();
    private final Map<String, PrecursorSpec> configPrecursors = new LinkedHashMap<>();

    private final Map<String, TagPrecursorSpec> builtInTagPrecursors = new LinkedHashMap<>();
    private final Map<String, TagPrecursorSpec> spiTagPrecursors = new LinkedHashMap<>();
    private final Map<String, TagPrecursorSpec> dataTagPrecursors = new LinkedHashMap<>();
    private final Map<String, TagPrecursorSpec> configTagPrecursors = new LinkedHashMap<>();

    private final Map<String, Double> builtInIntrinsicValues = new LinkedHashMap<>();
    private final Map<String, Double> spiIntrinsicValues = new LinkedHashMap<>();
    private final Map<String, Double> dataIntrinsicValues = new LinkedHashMap<>();
    private final Map<String, Double> configIntrinsicValues = new LinkedHashMap<>();

    /** Creates an empty registry. Use {@link #createDefault()} for built-in precursors and valuations. */
    public MintArbitrageRegistry() {
    }

    /**
     * Creates a registry populated with Monetera's built-in precursors and intrinsic valuations.
     *
     * @return default arbitrage registry
     */
    public static MintArbitrageRegistry createDefault() {
        MintArbitrageRegistry registry = new MintArbitrageRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates all built-in item precursors, tag precursors, and fallback intrinsic unit values. */
    public synchronized void registerBuiltInDefaults() {
        putBuiltInPrecursor("minecraft:ancient_debris", "minecraft:netherite_scrap", 1);
        putBuiltInPrecursor("mhera:iridium_shard", "mhera:iridium_ore", 9);
        putBuiltInPrecursor("ecera:iridium_ingot", "mhera:iridium", 1);
        putBuiltInPrecursor("minecraft:raw_iron", "minecraft:iron_ingot", 1);
        putBuiltInPrecursor("minecraft:raw_gold", "minecraft:gold_ingot", 1);
        putBuiltInPrecursor("minecraft:raw_copper", "minecraft:copper_ingot", 1);
        putBuiltInPrecursor("mhera:raw_tin", "mhera:tin_ingot", 1);
        putBuiltInPrecursor("mhera:raw_silver", "mhera:silver_ingot", 1);
        putBuiltInPrecursor("mhera:raw_lead", "mhera:lead_ingot", 1);

        putBuiltInTagPrecursor("#raw_materials/iron", "minecraft:iron_ingot", 1);
        putBuiltInTagPrecursor("#raw_materials/gold", "minecraft:gold_ingot", 1);
        putBuiltInTagPrecursor("#raw_materials/copper", "minecraft:copper_ingot", 1);
        putBuiltInTagPrecursor("#raw_materials/tin", "mhera:tin_ingot", 1);
        putBuiltInTagPrecursor("#raw_materials/silver", "mhera:silver_ingot", 1);
        putBuiltInTagPrecursor("#raw_materials/lead", "mhera:lead_ingot", 1);
        putBuiltInTagPrecursor("#ingots/iridium", "mhera:iridium", 1);

        builtInIntrinsicValues.put("minecraft:emerald", 100.0);
        builtInIntrinsicValues.put("mhera:iridium", 1_000.0);
        builtInIntrinsicValues.put("mhera:iridium_ore", 1_000.0);
        builtInIntrinsicValues.put("mhera:mixed_metal_ingot", 100.0);
        builtInIntrinsicValues.put("minecraft:netherite_ingot", 1_000.0);
        builtInIntrinsicValues.put("mhera:refined_iron_ingot", 20.0);
    }

    private void putBuiltInPrecursor(String precursor, String target, int ratio) {
        PrecursorSpec spec = new PrecursorSpec(precursor, target, ratio);
        builtInPrecursors.put(spec.precursorItemId(), spec);
    }

    private void putBuiltInTagPrecursor(String tag, String target, int ratio) {
        TagPrecursorSpec spec = new TagPrecursorSpec(tag, target, ratio);
        builtInTagPrecursors.put(spec.tagSpec(), spec);
    }

    /** Registers a precursor mapping in the SPI/API layer. */
    public synchronized void registerPrecursor(String precursorItemId, String targetItemId, int ratio) {
        PrecursorSpec spec = new PrecursorSpec(precursorItemId, targetItemId, ratio);
        spiPrecursors().put(spec.precursorItemId(), spec);
    }

    /** Registers a tag precursor mapping in the SPI/API layer. */
    public synchronized void registerTagPrecursor(String tagSpec, String targetItemId, int ratio) {
        TagPrecursorSpec spec = new TagPrecursorSpec(tagSpec, targetItemId, ratio);
        spiTagPrecursors().put(spec.tagSpec(), spec);
    }

    /** Registers an intrinsic unit valuation (UC) for an item ID or tag spec in the SPI/API layer. */
    public synchronized void registerIntrinsicValue(String itemOrSpec, double unitValueUc) {
        if (itemOrSpec == null || itemOrSpec.isBlank()) {
            throw new IllegalArgumentException("itemOrSpec must not be blank");
        }
        if (!Double.isFinite(unitValueUc) || unitValueUc <= 0.0) {
            throw new IllegalArgumentException("unitValueUc must be finite and > 0");
        }
        spiIntrinsicValues().put(itemOrSpec.trim().toLowerCase(Locale.ROOT), unitValueUc);
    }

    /**
     * Merges precursor mappings and intrinsic values from datapack or config JSON:
     * <pre>{@code
     * {
     *   "replace": false,
     *   "precursors": [
     *     { "item": "mod:raw_mythril", "target": "mod:mythril_ingot", "ratio": 1 },
     *     { "tag": "#raw_materials/mythril", "target": "mod:mythril_ingot", "ratio": 1 }
     *   ],
     *   "intrinsicValues": {
     *     "mod:mythril_ingot": 150.0
     *   }
     * }
     * }</pre>
     *
     * @param json JSON document
     * @return number of entries merged
     */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /**
     * Merges precursor mappings and intrinsic values into either the datapack or config layer.
     *
     * @param json JSON document
     * @param configLayer {@code true} for config layer, {@code false} for datapack layer
     * @return number of entries merged
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Map<String, Object> root = JsonLite.parseObject(json);
        Map<String, PrecursorSpec> targetPrecursors = configLayer ? configPrecursors : dataPrecursors;
        Map<String, TagPrecursorSpec> targetTagPrecursors = configLayer ? configTagPrecursors : dataTagPrecursors;
        Map<String, Double> targetIntrinsic = configLayer ? configIntrinsicValues : dataIntrinsicValues;

        if (JsonLite.getBoolean(root, "replace", false)) {
            targetPrecursors.clear();
            targetTagPrecursors.clear();
            targetIntrinsic.clear();
        }
        int applied = 0;

        List<Object> precursors = JsonLite.asArray(root.get("precursors"));
        if (precursors != null) {
            for (Object obj : precursors) {
                Map<String, Object> m = JsonLite.asObject(obj);
                if (m == null) {
                    continue;
                }
                String target = JsonLite.getString(m, "target", JsonLite.getString(m, "targetItemId", null));
                if (target == null || target.isBlank()) {
                    continue;
                }
                int ratio = Math.max(1, JsonLite.getInt(m, "ratio", 1));
                String tag = JsonLite.getString(m, "tag", JsonLite.getString(m, "tagSpec", null));
                if (tag != null && !tag.isBlank()) {
                    TagPrecursorSpec tp = new TagPrecursorSpec(tag, target, ratio);
                    targetTagPrecursors.put(tp.tagSpec(), tp);
                    applied++;
                    continue;
                }
                String item = JsonLite.getString(m, "item", JsonLite.getString(m, "precursorItemId", null));
                if (item != null && !item.isBlank()) {
                    PrecursorSpec ps = new PrecursorSpec(item, target, ratio);
                    targetPrecursors.put(ps.precursorItemId(), ps);
                    applied++;
                }
            }
        }

        Map<String, Object> intrinsic = JsonLite.asObject(root.get("intrinsicValues"));
        if (intrinsic != null) {
            for (Map.Entry<String, Object> e : intrinsic.entrySet()) {
                if (e.getKey() == null || e.getKey().isBlank() || e.getKey().startsWith("_")) {
                    continue;
                }
                if (e.getValue() instanceof Number) {
                    double val = ((Number) e.getValue()).doubleValue();
                    if (Double.isFinite(val) && val > 0.0) {
                        targetIntrinsic.put(e.getKey().trim().toLowerCase(Locale.ROOT), val);
                        applied++;
                    }
                }
            }
        }
        return applied;
    }

    /** Clears only datapack and config overlays, keeping built-in and SPI/API entries intact. */
    public synchronized void clearReloadableLayers() {
        dataPrecursors.clear();
        configPrecursors.clear();
        dataTagPrecursors.clear();
        configTagPrecursors.clear();
        dataIntrinsicValues.clear();
        configIntrinsicValues.clear();
    }

    /** Resets all layers back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtInPrecursors.clear();
        spiPrecursors().clear();
        dataPrecursors.clear();
        configPrecursors.clear();
        builtInTagPrecursors.clear();
        spiTagPrecursors().clear();
        dataTagPrecursors.clear();
        configTagPrecursors.clear();
        builtInIntrinsicValues.clear();
        spiIntrinsicValues().clear();
        dataIntrinsicValues.clear();
        configIntrinsicValues.clear();
        registerBuiltInDefaults();
    }

    /**
     * Finds a direct precursor mapping for {@code itemId}.
     *
     * @param itemId candidate precursor item ID
     * @return optional precursor spec
     */
    public synchronized Optional<PrecursorSpec> findPrecursor(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        PrecursorSpec found = configPrecursors.get(norm);
        if (found != null) {
            return Optional.of(found);
        }
        found = dataPrecursors.get(norm);
        if (found != null) {
            return Optional.of(found);
        }
        found = spiPrecursors().get(norm);
        if (found != null) {
            return Optional.of(found);
        }
        return Optional.ofNullable(builtInPrecursors.get(norm));
    }

    /**
     * Returns all active direct precursor specs.
     *
     * @return unmodifiable list
     */
    public synchronized List<PrecursorSpec> allPrecursors() {
        Map<String, PrecursorSpec> merged = new LinkedHashMap<>(builtInPrecursors);
        merged.putAll(spiPrecursors());
        merged.putAll(dataPrecursors);
        merged.putAll(configPrecursors);
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /**
     * Returns all active tag-based precursor specs.
     *
     * @return unmodifiable list
     */
    public synchronized List<TagPrecursorSpec> allTagPrecursors() {
        Map<String, TagPrecursorSpec> merged = new LinkedHashMap<>(builtInTagPrecursors);
        merged.putAll(spiTagPrecursors());
        merged.putAll(dataTagPrecursors);
        merged.putAll(configTagPrecursors);
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /**
     * Looks up an explicit intrinsic unit value (UC) for {@code itemOrSpec}.
     *
     * @param itemOrSpec item registry ID or tag spec
     * @return optional intrinsic unit value
     */
    public synchronized Optional<Double> findIntrinsicValue(String itemOrSpec) {
        if (itemOrSpec == null || itemOrSpec.isBlank()) {
            return Optional.empty();
        }
        String norm = itemOrSpec.trim().toLowerCase(Locale.ROOT);
        Double val = configIntrinsicValues.get(norm);
        if (val != null) {
            return Optional.of(val);
        }
        val = dataIntrinsicValues.get(norm);
        if (val != null) {
            return Optional.of(val);
        }
        val = spiIntrinsicValues().get(norm);
        if (val != null) {
            return Optional.of(val);
        }
        return Optional.ofNullable(builtInIntrinsicValues.get(norm));
    }

    /**
     * Returns whether an explicit non-built-in intrinsic value override (SPI/datapack/config) exists
     * for {@code itemOrSpec}, allowing explicit valuations to supersede catalog base prices.
     *
     * @param itemOrSpec item ID or tag spec
     * @return optional explicit override value
     */
    public synchronized Optional<Double> findOverrideIntrinsicValue(String itemOrSpec) {
        if (itemOrSpec == null || itemOrSpec.isBlank()) {
            return Optional.empty();
        }
        String norm = itemOrSpec.trim().toLowerCase(Locale.ROOT);
        Double val = configIntrinsicValues.get(norm);
        if (val != null) {
            return Optional.of(val);
        }
        val = dataIntrinsicValues.get(norm);
        if (val != null) {
            return Optional.of(val);
        }
        return Optional.ofNullable(spiIntrinsicValues().get(norm));
    }

    private Map<String, PrecursorSpec> spiPrecursors() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiPrecursors) : spiPrecursors;
    }

    private Map<String, TagPrecursorSpec> spiTagPrecursors() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiTagPrecursors) : spiTagPrecursors;
    }

    private Map<String, Double> spiIntrinsicValues() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiIntrinsicValues) : spiIntrinsicValues;
    }
}
