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
import java.util.Optional;
import java.util.Set;

/**
 * Open, layered registry of accepted machine upgrades for Monetera's Minting Machine, Cooperation
 * Hub, and Industrial ATM (generalizing the former private hardcoded sets in
 * {@link com.monetera.mnera.core.TriModePowerMath}).
 *
 * <p>Supports exact item IDs AND item tags (such as {@code "#mnera:hub_chunk_loader_upgrades"})
 * via Java SPI/API and datapacks ({@code data/<ns>/mnera/upgrades/*.json}).
 */
public final class HubUpgradeRegistry {

    private static final HubUpgradeRegistry GLOBAL = createDefault();

    /** @return shared global {@link HubUpgradeRegistry} instance */
    public static HubUpgradeRegistry global() {
        return GLOBAL;
    }

    /** Target Monetera machine receiving an upgrade. */
    public enum MachineTarget {
        MINT_MACHINE,
        COOPERATION_HUB,
        ATM_MACHINE,
        CUSTOM
    }

    /** Functional role fulfilled by an installed machine upgrade. */
    public enum UpgradeRole {
        OVERCLOCKER,
        TRANSFORMER,
        ENERGY_STORAGE,
        EJECTOR,
        ADVANCED_EJECTOR,
        PULLING,
        ADVANCED_PULLING,
        CHUNK_LOADER,
        STORAGE_EXPANSION,
        CUSTOM
    }

    /**
     * Specification of a recognized machine upgrade item or tag.
     *
     * @param id unique lowercase registration key
     * @param itemOrTagSpec exact item ID or {@code #tag} spec
     * @param isTag {@code true} when matched via item tag
     * @param target target machine type
     * @param role functional role
     * @param customRoleId optional custom role ID when {@code role == CUSTOM}
     * @param maxStack maximum effective stack count ({@code >= 1})
     * @param effectValue optional numeric parameter (e.g. bonus slots or FE bonus)
     */
    public record MachineUpgradeSpec(
            String id,
            String itemOrTagSpec,
            boolean isTag,
            MachineTarget target,
            UpgradeRole role,
            String customRoleId,
            int maxStack,
            double effectValue) {

        public MachineUpgradeSpec {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("MachineUpgradeSpec id must not be blank");
            }
            if (itemOrTagSpec == null || itemOrTagSpec.isBlank()) {
                throw new IllegalArgumentException("MachineUpgradeSpec itemOrTagSpec must not be blank");
            }
            id = id.trim().toLowerCase(Locale.ROOT);
            String trimmed = itemOrTagSpec.trim().toLowerCase(Locale.ROOT);
            isTag = isTag || trimmed.startsWith("#");
            itemOrTagSpec = isTag ? CommonTagAliases.normalizeTagSpec(trimmed) : trimmed;
            target = Objects.requireNonNull(target, "target");
            role = Objects.requireNonNull(role, "role");
            customRoleId = customRoleId == null ? "" : customRoleId.trim().toLowerCase(Locale.ROOT);
            maxStack = Math.max(1, maxStack);
            effectValue = Double.isFinite(effectValue) ? effectValue : 0.0;
        }

        /** Tests whether {@code itemId} matches this upgrade spec. */
        public boolean matchesItem(String itemId, MintIngredient.TagMatcher tagMatcher) {
            if (itemId == null || itemId.isBlank()) {
                return false;
            }
            String norm = itemId.trim().toLowerCase(Locale.ROOT);
            if (!isTag) {
                return itemOrTagSpec.equals(norm);
            }
            return tagMatcher != null && CommonTagAliases.matchesTagSpec(norm, itemOrTagSpec, tagMatcher);
        }

        /** Parses a {@link MachineUpgradeSpec} from datapack/config JSON. */
        public static MachineUpgradeSpec fromDataMap(Map<String, Object> map) {
            Objects.requireNonNull(map, "MachineUpgradeSpec map must not be null");
            String tag = JsonLite.getString(map, "tag", null);
            String item = JsonLite.getString(map, "item", JsonLite.getString(map, "itemId", null));
            boolean isTag = tag != null && !tag.isBlank();
            String spec = isTag ? tag : item;
            String targetStr = JsonLite.getString(map, "target", MachineTarget.COOPERATION_HUB.name());
            MachineTarget target;
            try {
                target = MachineTarget.valueOf(targetStr.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                target = MachineTarget.CUSTOM;
            }
            String roleStr = JsonLite.getString(map, "role", UpgradeRole.CUSTOM.name());
            UpgradeRole role;
            try {
                role = UpgradeRole.valueOf(roleStr.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                role = UpgradeRole.CUSTOM;
            }
            String id = JsonLite.getString(map, "id", target.name().toLowerCase(Locale.ROOT) + "/" + spec);
            String customRole = JsonLite.getString(map, "customRoleId", "");
            int maxStack = Math.max(1, JsonLite.getInt(map, "maxStack", 16));
            double effectValue = JsonLite.getDouble(map, "effectValue", 0.0);
            return new MachineUpgradeSpec(id, spec, isTag, target, role, customRole, maxStack, effectValue);
        }
    }

    private final Map<String, MachineUpgradeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, MachineUpgradeSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, MachineUpgradeSpec> datapack = new LinkedHashMap<>();
    private final Map<String, MachineUpgradeSpec> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /** Creates an empty upgrade registry. */
    public HubUpgradeRegistry() {
    }

    /** @return registry pre-populated with all built-in Minting Machine and Cooperation Hub upgrades */
    public static HubUpgradeRegistry createDefault() {
        HubUpgradeRegistry reg = new HubUpgradeRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all built-in Machinera & Transitera upgrades plus the open chunk-loader tag. */
    public synchronized void registerBuiltInDefaults() {
        // Minting Machine upgrades
        putBuiltIn(new MachineUpgradeSpec("mint:overclocker", "mhera:overclocker_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.OVERCLOCKER, "", 16, 0.70));
        putBuiltIn(new MachineUpgradeSpec("mint:transformer", "mhera:transformer_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.TRANSFORMER, "", 4, 1.0));
        putBuiltIn(new MachineUpgradeSpec("mint:energy_storage", "mhera:energy_storage_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.ENERGY_STORAGE, "", 64, 40_000.0));
        putBuiltIn(new MachineUpgradeSpec("mint:ejector", "mhera:ejector_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.EJECTOR, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("mint:advanced_ejector", "mhera:advanced_ejector_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.ADVANCED_EJECTOR, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("mint:pulling", "mhera:pulling_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.PULLING, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("mint:advanced_pulling", "mhera:advanced_pulling_upgrade", false, MachineTarget.MINT_MACHINE, UpgradeRole.ADVANCED_PULLING, "", 1, 1.0));

        // Cooperation Hub upgrades
        putBuiltIn(new MachineUpgradeSpec("hub:trera_chunk_loader", "trera:chunk_loading_upgrade", false, MachineTarget.COOPERATION_HUB, UpgradeRole.CHUNK_LOADER, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("hub:chunk_loader_tag", "#mnera:hub_chunk_loader_upgrades", true, MachineTarget.COOPERATION_HUB, UpgradeRole.CHUNK_LOADER, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("hub:ejector", "mhera:ejector_upgrade", false, MachineTarget.COOPERATION_HUB, UpgradeRole.EJECTOR, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("hub:advanced_ejector", "mhera:advanced_ejector_upgrade", false, MachineTarget.COOPERATION_HUB, UpgradeRole.ADVANCED_EJECTOR, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("hub:pulling", "mhera:pulling_upgrade", false, MachineTarget.COOPERATION_HUB, UpgradeRole.PULLING, "", 1, 1.0));
        putBuiltIn(new MachineUpgradeSpec("hub:advanced_pulling", "mhera:advanced_pulling_upgrade", false, MachineTarget.COOPERATION_HUB, UpgradeRole.ADVANCED_PULLING, "", 1, 1.0));
    }

    private void putBuiltIn(MachineUpgradeSpec spec) {
        builtIn.put(spec.id(), spec);
    }

    /** Registers an upgrade in the SPI/API layer (survives datapack reload). */
    public synchronized void register(MachineUpgradeSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        spiAndApi().put(spec.id(), spec);
    }

    /** Unregisters an upgrade from the SPI/API layer. */
    public synchronized boolean unregister(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        return spiAndApi().remove(id.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Merges machine upgrade declarations from datapack or config JSON
     * ({@code data/<ns>/mnera/upgrades/*.json}).
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Upgrades JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("upgrades")) {
            List<Object> list = JsonLite.asArray(obj.get("upgrades"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /** Checks whether {@code itemId} is accepted by {@code target}. */
    public synchronized boolean isSupported(
            MachineTarget target, String itemId, MintIngredient.TagMatcher tagMatcher) {
        return findMatching(target, itemId, tagMatcher).isPresent();
    }

    /** Checks whether {@code itemId} matches a specific {@code target} and {@code role}. */
    public synchronized boolean hasRole(
            MachineTarget target, UpgradeRole role, String itemId, MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        for (MachineUpgradeSpec spec : effectiveMap().values()) {
            if (spec.target() == target && spec.role() == role && spec.matchesItem(itemId, tagMatcher)) {
                return true;
            }
        }
        return false;
    }

    /** Finds the first matching {@link MachineUpgradeSpec} for {@code target} and {@code itemId}. */
    public synchronized Optional<MachineUpgradeSpec> findMatching(
            MachineTarget target, String itemId, MintIngredient.TagMatcher tagMatcher) {
        if (target == null || itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        for (MachineUpgradeSpec spec : effectiveMap().values()) {
            if (spec.target() == target && spec.matchesItem(itemId, tagMatcher)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /** @return unmodifiable list of all active machine upgrades */
    public synchronized List<MachineUpgradeSpec> allUpgrades() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears datapack and config layers while retaining built-in and SPI upgrades. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /** Resets all layers back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi().clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
        registerBuiltInDefaults();
    }

    private Map<String, MachineUpgradeSpec> effectiveMap() {
        Map<String, MachineUpgradeSpec> merged = new LinkedHashMap<>(builtIn);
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
        MachineUpgradeSpec spec = MachineUpgradeSpec.fromDataMap(map);
        disabledIds.remove(spec.id());
        if (configLayer) {
            config.put(spec.id(), spec);
        } else {
            datapack.put(spec.id(), spec);
        }
        return true;
    }

    private Map<String, MachineUpgradeSpec> spiAndApi() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiAndApi) : spiAndApi;
    }
}
