package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MneraConfig;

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
 * Data-driven registry of Mayor partnership negotiation material requirements
 * ({@code data/<ns>/mnera/negotiation/*.json}), decoupling initial village partnership admission
 * from hardcoded logs/iron/food counts while preserving 100% compatibility with {@link MneraConfig}.
 */
public final class NegotiationRequirementRegistry {

    private static final NegotiationRequirementRegistry GLOBAL = createDefault();

    /** @return shared global {@link NegotiationRequirementRegistry} instance */
    public static NegotiationRequirementRegistry global() {
        return GLOBAL;
    }

    /**
     * Single material or tag deliverable required to establish a village partnership.
     *
     * @param id unique requirement ID (e.g. {@code "mnera:logs"}, {@code "modpack:charter_seal"})
     * @param spec exact item ID or {@code #tag} specification
     * @param isTag {@code true} when {@code spec} matches via item tags
     * @param count required item quantity ({@code >= 1})
     * @param biomeFilter optional biome style key restricting this requirement (null = all biomes)
     * @param requiredModId optional mod gate (null = always active)
     */
    public record NegotiationRequirement(
            String id,
            String spec,
            boolean isTag,
            int count,
            String biomeFilter,
            String requiredModId) {

        public NegotiationRequirement {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("NegotiationRequirement id must not be blank");
            }
            if (spec == null || spec.isBlank()) {
                throw new IllegalArgumentException("NegotiationRequirement spec must not be blank");
            }
            if (count < 1) {
                throw new IllegalArgumentException("NegotiationRequirement count must be >= 1");
            }
            id = id.trim().toLowerCase(Locale.ROOT);
            String trimmedSpec = spec.trim().toLowerCase(Locale.ROOT);
            isTag = isTag || trimmedSpec.startsWith("#");
            spec = isTag ? CommonTagAliases.normalizeTagSpec(trimmedSpec) : trimmedSpec;
            biomeFilter = (biomeFilter == null || biomeFilter.isBlank())
                    ? null : biomeFilter.trim().toLowerCase(Locale.ROOT);
            requiredModId = (requiredModId == null || requiredModId.isBlank())
                    ? null : requiredModId.trim().toLowerCase(Locale.ROOT);
        }

        /** Serializes this requirement to a JSON-compatible map. */
        public Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", id);
            map.put(isTag ? "tag" : "item", spec);
            map.put("count", count);
            if (biomeFilter != null) {
                map.put("biome", biomeFilter);
            }
            if (requiredModId != null) {
                map.put("requiredModId", requiredModId);
            }
            return map;
        }

        /** Parses a {@link NegotiationRequirement} from JSON. */
        public static NegotiationRequirement fromDataMap(Map<String, Object> map) {
            Objects.requireNonNull(map, "NegotiationRequirement map must not be null");
            String tag = JsonLite.getString(map, "tag", null);
            String item = JsonLite.getString(map, "item", JsonLite.getString(map, "spec", null));
            boolean isTag = tag != null && !tag.isBlank();
            String spec = isTag ? tag : item;
            String id = JsonLite.getString(map, "id", spec);
            int count = Math.max(1, JsonLite.getInt(map, "count", 1));
            String biome = JsonLite.getString(map, "biome", JsonLite.getString(map, "biomeFilter", null));
            String reqMod = JsonLite.getString(map, "requiredModId", JsonLite.getString(map, "requiredMod", null));
            return new NegotiationRequirement(id, spec, isTag, count, biome, reqMod);
        }
    }

    private final Map<String, NegotiationRequirement> builtIn = new LinkedHashMap<>();
    private final Map<String, NegotiationRequirement> spiAndApi = new LinkedHashMap<>();
    private final Map<String, NegotiationRequirement> datapack = new LinkedHashMap<>();
    private final Map<String, NegotiationRequirement> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /** Creates an empty negotiation requirement registry. */
    public NegotiationRequirementRegistry() {
    }

    /** @return registry pre-populated with Monetera's default logs/iron/food requirements */
    public static NegotiationRequirementRegistry createDefault() {
        NegotiationRequirementRegistry reg = new NegotiationRequirementRegistry();
        reg.registerBuiltInDefaults(MneraConfig.defaults());
        return reg;
    }

    /** Populates built-in default negotiation requirements from {@code cfg}. */
    public synchronized void registerBuiltInDefaults(MneraConfig cfg) {
        MneraConfig c = cfg == null ? MneraConfig.defaults() : cfg;
        builtIn.clear();
        if (c.negotiationRequiredLogs() > 0) {
            builtIn.put("mnera:logs", new NegotiationRequirement(
                    "mnera:logs", "#minecraft:logs", true, c.negotiationRequiredLogs(), null, null));
        }
        if (c.negotiationRequiredIron() > 0) {
            builtIn.put("mnera:iron", new NegotiationRequirement(
                    "mnera:iron", "#ingots/iron", true, c.negotiationRequiredIron(), null, null));
        }
        if (c.negotiationRequiredFood() > 0) {
            builtIn.put("mnera:food", new NegotiationRequirement(
                    "mnera:food", "#foods/bread", true, c.negotiationRequiredFood(), null, null));
        }
    }

    /** Registers a requirement in the SPI/API layer (survives datapack reload). */
    public synchronized void register(NegotiationRequirement req) {
        Objects.requireNonNull(req, "req must not be null");
        spiAndApi().put(req.id(), req);
    }

    /** Unregisters a requirement from the SPI/API layer. */
    public synchronized boolean unregister(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        return spiAndApi().remove(id.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Merges negotiation requirements from datapack or config JSON
     * ({@code data/<ns>/mnera/negotiation/*.json}).
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Negotiation requirements JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
            disabledIds.addAll(builtIn.keySet());
        }
        if (obj.containsKey("requirements")) {
            List<Object> list = JsonLite.asArray(obj.get("requirements"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /**
     * Returns all active negotiation requirements applicable to {@code biomeStyle} (nullable for all).
     */
    public synchronized List<NegotiationRequirement> requirementsForBiome(String biomeStyle) {
        String normBiome = (biomeStyle == null || biomeStyle.isBlank())
                ? null : biomeStyle.trim().toLowerCase(Locale.ROOT);
        Map<String, NegotiationRequirement> merged = effectiveMap();
        List<NegotiationRequirement> out = new ArrayList<>();
        for (NegotiationRequirement req : merged.values()) {
            if (req.biomeFilter() == null || (normBiome != null && req.biomeFilter().equals(normBiome))) {
                out.add(req);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** @return unmodifiable list of all active negotiation requirements */
    public synchronized List<NegotiationRequirement> allRequirements() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears datapack and config layers while retaining built-in and SPI entries. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /** Resets all layers back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        spiAndApi().clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
        registerBuiltInDefaults(MneraConfig.defaults());
    }

    private Map<String, NegotiationRequirement> effectiveMap() {
        Map<String, NegotiationRequirement> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi());
        merged.putAll(datapack);
        merged.putAll(config);
        for (String disabled : disabledIds) {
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
        if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
            String id = JsonLite.getString(map, "id", null);
            if (id != null && !id.isBlank()) {
                disabledIds.add(id.trim().toLowerCase(Locale.ROOT));
                return true;
            }
            return false;
        }
        NegotiationRequirement req = NegotiationRequirement.fromDataMap(map);
        disabledIds.remove(req.id());
        if (configLayer) {
            config.put(req.id(), req);
        } else {
            datapack.put(req.id(), req);
        }
        return true;
    }

    private Map<String, NegotiationRequirement> spiAndApi() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiAndApi) : spiAndApi;
    }
}
