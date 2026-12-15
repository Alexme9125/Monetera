package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.StructureBlueprint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Open, thread-safe registry of village construction project types generalizing {@link ProjectType}.
 *
 * <p>Pre-populates all 10 built-in {@link ProjectType} entries and allows logistics, railway,
 * civic, or industry addons to register custom expansion project specs without modifying enums.
 */
public final class ProjectTypeRegistry {

    private static final ProjectTypeRegistry GLOBAL = createDefault();

    /** @return shared global {@link ProjectTypeRegistry} instance */
    public static ProjectTypeRegistry global() {
        return GLOBAL;
    }

    /**
     * Extensible descriptor for a village construction project type.
     *
     * @param id normalized lowercase namespaced project ID (e.g. {@code "mnera:small_cottage"}, {@code "create:train_depot"})
     * @param minVillageLevel minimum village level required ({@code >= 1})
     * @param villagerSpawnCount villagers spawned on completion ({@code >= 0})
     * @param animalSpawnCount livestock animals spawned on completion ({@code >= 0})
     * @param logisticsPad {@code true} if this project reserves a logistics pad clearance corridor
     * @param requiresWaterEdge {@code true} if site must straddle shore + water
     * @param requiresOpenSky {@code true} if unobstructed sky clearance is required
     * @param aidWorkplace {@code true} for player-funded aided workplaces
     * @param defaultBudgetCostUc default municipal budget sink cost in UC ({@code >= 0})
     * @param legacyType optional matching built-in {@link ProjectType} enum (nullable for custom projects)
     * @param blueprintProvider optional north-facing custom layout, using the resolved biome and palette
     * @param materialsProvider function returning bill of quantities for a {@link BiomeStyle} (nullable -> empty)
     */
    public record ProjectTypeSpec(
            String id,
            int minVillageLevel,
            int villagerSpawnCount,
            int animalSpawnCount,
            boolean logisticsPad,
            boolean requiresWaterEdge,
            boolean requiresOpenSky,
            boolean aidWorkplace,
            long defaultBudgetCostUc,
            ProjectType legacyType,
            Function<BiomeStyle, Map<String, Integer>> materialsProvider,
            Function<BiomeStyleRegistry.BiomeStyleSpec, StructureBlueprint> blueprintProvider) {

        /** Compatibility constructor for descriptors reusing an existing layout. */
        public ProjectTypeSpec(String id, int minVillageLevel, int villagerSpawnCount, int animalSpawnCount,
                boolean logisticsPad, boolean requiresWaterEdge, boolean requiresOpenSky, boolean aidWorkplace,
                long defaultBudgetCostUc, ProjectType legacyType,
                Function<BiomeStyle, Map<String, Integer>> materialsProvider) {
            this(id, minVillageLevel, villagerSpawnCount, animalSpawnCount, logisticsPad, requiresWaterEdge,
                    requiresOpenSky, aidWorkplace, defaultBudgetCostUc, legacyType, materialsProvider, null);
        }

        public ProjectTypeSpec {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("ProjectTypeSpec id must not be blank");
            }
            String lower = id.trim().toLowerCase(Locale.ROOT);
            id = lower.contains(":") ? lower : ("mnera:" + lower);
            minVillageLevel = Math.max(1, minVillageLevel);
            villagerSpawnCount = Math.max(0, villagerSpawnCount);
            animalSpawnCount = Math.max(0, animalSpawnCount);
            defaultBudgetCostUc = Math.max(0L, defaultBudgetCostUc);
        }

        /** @return {@code true} if residential housing */
        public boolean isResidential() {
            return villagerSpawnCount > 0;
        }

        /** Computes required materials for {@code style}. */
        public Map<String, Integer> requiredMaterials(BiomeStyle style) {
            if (materialsProvider != null) {
                Map<String, Integer> res = materialsProvider.apply(style);
                return res == null ? Map.of() : Collections.unmodifiableMap(res);
            }
            return legacyType != null ? legacyType.defaultRequiredMaterials(style) : Map.of();
        }

        private record LegacyMaterials(ProjectType type) implements Function<BiomeStyle, Map<String, Integer>> {
            @Override
            public Map<String, Integer> apply(BiomeStyle style) {
                return type.defaultRequiredMaterials(style);
            }
        }

        /** Applies a registered theme to layouts whose bill is derived from the built-in geometry. */
        public Map<String, Integer> materialsForStyle(BiomeStyleRegistry.BiomeStyleSpec style) {
            return legacyType != null && (materialsProvider == null || materialsProvider instanceof LegacyMaterials)
                    ? legacyType.materialsForPalette(style.palette()) : requiredMaterials(style.legacyFallback());
        }

        /** Wraps a built-in {@link ProjectType} enum value. */
        public static ProjectTypeSpec fromLegacy(ProjectType type) {
            Objects.requireNonNull(type, "type");
            return new ProjectTypeSpec(
                    "mnera:" + type.name().toLowerCase(Locale.ROOT),
                    type.minVillageLevel(),
                    type.villagerSpawnCount(),
                    type.animalSpawnCount(),
                    type.isTreraLogisticsPad(),
                    type.requiresWaterEdge(),
                    type.requiresOpenSky(),
                    type.isAidWorkplace(),
                    type.defaultBudgetCost(),
                    type,
                    new LegacyMaterials(type));
        }
    }

    private final Map<String, ProjectTypeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, ProjectTypeSpec> custom = new LinkedHashMap<>();

    /** Creates an empty project registry. */
    public ProjectTypeRegistry() {
    }

    /** @return registry pre-populated with all 10 built-in {@link ProjectType} entries */
    public static ProjectTypeRegistry createDefault() {
        ProjectTypeRegistry reg = new ProjectTypeRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all built-in {@link ProjectType} entries. */
    public synchronized void registerBuiltInDefaults() {
        for (ProjectType type : ProjectType.values()) {
            ProjectTypeSpec spec = ProjectTypeSpec.fromLegacy(type);
            builtIn.put(spec.id(), spec);
        }
    }

    /** Registers or replaces a project type in the extension layer. */
    public synchronized void register(ProjectTypeSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        custom().put(spec.id(), spec);
    }

    /** Unregisters a custom project type by ID. */
    public synchronized boolean unregister(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        norm = norm.contains(":") ? norm : ("mnera:" + norm);
        return custom().remove(norm) != null;
    }

    /** Looks up a project type by ID (accepts enum name or namespaced ID). */
    public synchronized Optional<ProjectTypeSpec> getById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        norm = norm.contains(":") ? norm : ("mnera:" + norm);
        ProjectTypeSpec found = custom().get(norm);
        return found != null ? Optional.of(found) : Optional.ofNullable(builtIn.get(norm));
    }

    /** @return unmodifiable list of all registered project types */
    public synchronized List<ProjectTypeSpec> allProjectTypes() {
        Map<String, ProjectTypeSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(custom());
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /** Resets custom entries back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        custom().clear();
    }

    private Map<String, ProjectTypeSpec> custom() {
        return this == GLOBAL ? RegistrationBatch.view(this, custom) : custom;
    }
}
