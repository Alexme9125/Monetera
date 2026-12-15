package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MintIngredient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Open, layered registry for ATM auxiliary solid fuels (FE yield) and Primitive Minting Machine
 * burnable fuels (burn ticks), freeing {@link com.monetera.mnera.core.TriModePowerMath} from
 * private hardcoded fuel tables.
 */
public final class FuelRegistry {

    private static final FuelRegistry GLOBAL = createDefault();

    /** @return shared global {@link FuelRegistry} instance */
    public static FuelRegistry global() {
        return GLOBAL;
    }

    /** Machine fuel table target. */
    public enum FuelTarget {
        /** Industrial ATM standalone auxiliary fuel slot (value in FE). */
        ATM_AUXILIARY_FE,
        /** Primitive Minting Machine furnace burn slot (value in ticks). */
        PRIMITIVE_MINT_TICKS
    }

    /**
     * Fuel registration entry for either exact item ID or item tag.
     *
     * @param spec exact item ID or {@code #tag} specification
     * @param isTag {@code true} when matched via item tags
     * @param target ATM FE yield or Primitive Mint burn ticks
     * @param value positive FE yield or burn-time ticks ({@code >= 1})
     */
    public record FuelSpec(String spec, boolean isTag, FuelTarget target, int value) {
        public FuelSpec {
            if (spec == null || spec.isBlank()) {
                throw new IllegalArgumentException("FuelSpec spec must not be blank");
            }
            if (value < 1) {
                throw new IllegalArgumentException("FuelSpec value must be >= 1, got " + value);
            }
            String trimmed = spec.trim().toLowerCase(Locale.ROOT);
            isTag = isTag || trimmed.startsWith("#");
            spec = isTag ? CommonTagAliases.normalizeTagSpec(trimmed) : trimmed;
            target = Objects.requireNonNull(target, "target");
        }

        /** Key uniquely identifying {@code (target, spec)}. */
        public String key() {
            return target.name() + "|" + spec;
        }
    }

    private final Map<String, FuelSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, FuelSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, FuelSpec> datapack = new LinkedHashMap<>();
    private final Map<String, FuelSpec> config = new LinkedHashMap<>();
    private final Set<String> disabledKeys = new LinkedHashSet<>();

    /** Creates an empty fuel registry. */
    public FuelRegistry() {
    }

    /** @return registry pre-populated with Monetera's built-in ATM & Primitive Mint fuels */
    public static FuelRegistry createDefault() {
        FuelRegistry reg = new FuelRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all built-in ATM auxiliary fuels and Primitive Mint burnable fuels. */
    public synchronized void registerBuiltInDefaults() {
        // ATM auxiliary FE fuels (exact + common tags)
        putBuiltIn(new FuelSpec("minecraft:coal", false, FuelTarget.ATM_AUXILIARY_FE, 6_400));
        putBuiltIn(new FuelSpec("minecraft:charcoal", false, FuelTarget.ATM_AUXILIARY_FE, 6_400));
        putBuiltIn(new FuelSpec("minecraft:redstone", false, FuelTarget.ATM_AUXILIARY_FE, 3200));
        putBuiltIn(new FuelSpec("minecraft:coal_block", false, FuelTarget.ATM_AUXILIARY_FE, 57_600));
        putBuiltIn(new FuelSpec("minecraft:blaze_rod", false, FuelTarget.ATM_AUXILIARY_FE, 9_600));
        putBuiltIn(new FuelSpec("#storage_blocks/coal", true, FuelTarget.ATM_AUXILIARY_FE, 57_600));
        putBuiltIn(new FuelSpec("#rods/blaze", true, FuelTarget.ATM_AUXILIARY_FE, 9_600));
        putBuiltIn(new FuelSpec("#minecraft:coals", true, FuelTarget.ATM_AUXILIARY_FE, 6_400));
        putBuiltIn(new FuelSpec("#dusts/redstone", true, FuelTarget.ATM_AUXILIARY_FE, 3200));

        // Primitive Mint burn-time fuels (ticks)
        putBuiltIn(new FuelSpec("minecraft:coal", false, FuelTarget.PRIMITIVE_MINT_TICKS, 1_600));
        putBuiltIn(new FuelSpec("minecraft:charcoal", false, FuelTarget.PRIMITIVE_MINT_TICKS, 1_600));
        putBuiltIn(new FuelSpec("minecraft:coal_block", false, FuelTarget.PRIMITIVE_MINT_TICKS, 16_000));
        putBuiltIn(new FuelSpec("minecraft:blaze_rod", false, FuelTarget.PRIMITIVE_MINT_TICKS, 2_400));
        putBuiltIn(new FuelSpec("minecraft:dried_kelp_block", false, FuelTarget.PRIMITIVE_MINT_TICKS, 4_000));
        putBuiltIn(new FuelSpec("minecraft:lava_bucket", false, FuelTarget.PRIMITIVE_MINT_TICKS, 20_000));
        putBuiltIn(new FuelSpec("minecraft:stick", false, FuelTarget.PRIMITIVE_MINT_TICKS, 100));
        putBuiltIn(new FuelSpec("minecraft:bamboo", false, FuelTarget.PRIMITIVE_MINT_TICKS, 50));
        String[] woods = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry"};
        for (String w : woods) {
            putBuiltIn(new FuelSpec("minecraft:" + w + "_planks", false, FuelTarget.PRIMITIVE_MINT_TICKS, 300));
        }
        putBuiltIn(new FuelSpec("minecraft:bamboo_planks", false, FuelTarget.PRIMITIVE_MINT_TICKS, 300));
        for (String w : woods) {
            putBuiltIn(new FuelSpec("minecraft:" + w + "_log", false, FuelTarget.PRIMITIVE_MINT_TICKS, 300));
        }
    }

    private void putBuiltIn(FuelSpec spec) {
        builtIn.put(spec.key(), spec);
    }

    /** Registers a custom fuel in the SPI/API layer (survives datapack reload). */
    public synchronized void register(FuelSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        spiAndApi().put(spec.key(), spec);
    }

    /** Convenience method registering an ATM auxiliary fuel FE yield. */
    public void registerAtmFuel(String itemOrTagSpec, int energyFe) {
        register(new FuelSpec(itemOrTagSpec, itemOrTagSpec != null && itemOrTagSpec.trim().startsWith("#"),
                FuelTarget.ATM_AUXILIARY_FE, energyFe));
    }

    /** Convenience method registering a Primitive Mint fuel burn duration in ticks. */
    public void registerPrimitiveFuel(String itemOrTagSpec, int burnTicks) {
        register(new FuelSpec(itemOrTagSpec, itemOrTagSpec != null && itemOrTagSpec.trim().startsWith("#"),
                FuelTarget.PRIMITIVE_MINT_TICKS, burnTicks));
    }

    /** Unregisters a fuel entry from the SPI/API layer. */
    public synchronized boolean unregister(FuelTarget target, String itemOrTagSpec) {
        if (target == null || itemOrTagSpec == null || itemOrTagSpec.isBlank()) {
            return false;
        }
        String trimmed = itemOrTagSpec.trim().toLowerCase(Locale.ROOT);
        String normSpec = trimmed.startsWith("#") ? CommonTagAliases.normalizeTagSpec(trimmed) : trimmed;
        return spiAndApi().remove(target.name() + "|" + normSpec) != null;
    }

    /** Merges fuel declarations from datapack or config JSON ({@code data/<ns>/mnera/fuels/*.json}). */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Fuels JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("fuels")) {
            List<Object> list = JsonLite.asArray(obj.get("fuels"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /**
     * Resolves the ATM auxiliary fuel yield in FE for {@code itemId}, checking exact item entries
     * first and tag entries second.
     */
    public synchronized int getAtmFuelEnergyFe(String itemId, MintIngredient.TagMatcher tagMatcher) {
        return resolveValue(FuelTarget.ATM_AUXILIARY_FE, itemId, tagMatcher);
    }

    /**
     * Resolves the Primitive Mint burn duration in ticks for {@code itemId}, checking exact entries,
     * registered tag entries, and generic overworld wood naming rules (excluding fireproof Nether woods).
     */
    public synchronized int getPrimitiveBurnTicks(String itemId, MintIngredient.TagMatcher tagMatcher) {
        int resolved = resolveValue(FuelTarget.PRIMITIVE_MINT_TICKS, itemId, tagMatcher);
        if (resolved > 0) {
            return resolved;
        }
        if (itemId == null || itemId.isBlank()) {
            return 0;
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        if (norm.contains("crimson") || norm.contains("warped")) {
            return 0;
        }
        if (norm.endsWith("_planks") || norm.endsWith("_log") || norm.endsWith("_wood")) {
            return 300;
        }
        if (norm.endsWith("_sapling")) {
            return 100;
        }
        return 0;
    }

    /** Returns an unmodifiable map of exact item IDs to values for {@code target}. */
    public synchronized Map<String, Integer> exactFuelTable(FuelTarget target) {
        Map<String, Integer> table = new LinkedHashMap<>();
        for (FuelSpec spec : effectiveMap().values()) {
            if (spec.target() == target && !spec.isTag()) {
                table.put(spec.spec(), spec.value());
            }
        }
        return Collections.unmodifiableMap(table);
    }

    /** @return unmodifiable list of all active fuel specs */
    public synchronized List<FuelSpec> allFuels() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears datapack and config layers while retaining built-in and SPI entries. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledKeys.clear();
    }

    /** Resets all layers back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi().clear();
        datapack.clear();
        config.clear();
        disabledKeys.clear();
        registerBuiltInDefaults();
    }

    private int resolveValue(FuelTarget target, String itemId, MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return 0;
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        Map<String, FuelSpec> merged = effectiveMap();
        FuelSpec exact = merged.get(target.name() + "|" + norm);
        if (exact != null) {
            return exact.value();
        }
        if (tagMatcher != null) {
            for (FuelSpec spec : merged.values()) {
                if (spec.target() == target && spec.isTag()
                        && CommonTagAliases.matchesTagSpec(norm, spec.spec(), tagMatcher)) {
                    return spec.value();
                }
            }
        }
        return 0;
    }

    private Map<String, FuelSpec> effectiveMap() {
        Map<String, FuelSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi());
        merged.putAll(datapack);
        merged.putAll(config);
        for (String disabled : disabledKeys) {
            merged.remove(disabled);
        }
        return merged;
    }

    private int applyList(List<Object> list, boolean configLayer) {
        int count = 0;
        for (Object elem : list) {
            Map<String, Object> m = JsonLite.asObject(elem);
            if (m != null && applySingle(m, configLayer)) {
                count++;
            }
        }
        return count;
    }

    private boolean applySingle(Map<String, Object> map, boolean configLayer) {
        String tag = JsonLite.getString(map, "tag", null);
        String item = JsonLite.getString(map, "item", JsonLite.getString(map, "itemId", null));
        boolean isTag = tag != null && !tag.isBlank();
        String specStr = isTag ? tag : item;
        if (specStr == null || specStr.isBlank()) {
            return false;
        }
        if (map.containsKey("energyEu")) {
            throw new IllegalArgumentException("Legacy energyEu for fuel " + specStr);
        }
        String targetStr = JsonLite.getString(map, "target", FuelTarget.ATM_AUXILIARY_FE.name());
        FuelTarget target;
        try {
            target = FuelTarget.valueOf(targetStr.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown fuel target: " + targetStr, ex);
        }
        String normSpec = isTag
                ? CommonTagAliases.normalizeTagSpec(specStr)
                : specStr.trim().toLowerCase(Locale.ROOT);
        String key = target.name() + "|" + normSpec;
        if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
            disabledKeys.add(key);
            return true;
        }
        int val = Math.max(1, JsonLite.getInt(map, "value", JsonLite.getInt(map, "energyFe", JsonLite.getInt(map, "burnTicks", 100))));
        FuelSpec spec = new FuelSpec(specStr, isTag, target, val);
        disabledKeys.remove(spec.key());
        if (configLayer) {
            config.put(spec.key(), spec);
        } else {
            datapack.put(spec.key(), spec);
        }
        return true;
    }

    private Map<String, FuelSpec> spiAndApi() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiAndApi) : spiAndApi;
    }
}
