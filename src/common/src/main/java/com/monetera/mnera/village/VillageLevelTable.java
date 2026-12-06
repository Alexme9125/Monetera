package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Extensible village level progression table supporting both Monetera's canonical Lv 1–10 curve
 * ({@link #DEFAULT}) and arbitrary-cap custom tables or per-level partial incremental overrides
 * loaded via datapacks, config, or Java SPI.
 *
 * <p>Acts as the single source of truth for level thresholds, order counts, quantity scaling,
 * population caps, expansion radii, and municipal target reserves ({@link #computeTargetReserve(int)}).
 */
public final class VillageLevelTable {

    /** Minimum valid village level. */
    public static final int MIN_LEVEL = 1;

    /** Default built-in maximum village level (custom tables may define any {@link #maxLevel()} {@code >= 1}). */
    public static final int MAX_LEVEL = 10;

    /** Hard cap on default natural villager population growth formula across built-in levels. */
    public static final int ABSOLUTE_MAX_POPULATION_CAP = 40;

    /**
     * Immutable specification for a single village level.
     *
     * @param level level index ({@code >= 1})
     * @param minPopulation minimum living villager population required
     * @param minTradeVolume minimum cumulative trade volume (UC) required
     * @param minVillageBalance minimum village account balance (UC) required
     * @param upgradeCostSink municipal capital expenditure burned from villageBalance upon reaching this level
     * @param sellOrderCount active village sell order slots at this level
     * @param buyOrderCount active village buy order slots at this level
     * @param qtyScale base quantity multiplier for generated orders
     * @param maxPopulationCap maximum natural villager population cap enabled at this level
     * @param expansionRadiusMax maximum concentric expansion radius (blocks) at this level
     */
    public record LevelSpec(
            int level,
            int minPopulation,
            long minTradeVolume,
            long minVillageBalance,
            long upgradeCostSink,
            int sellOrderCount,
            int buyOrderCount,
            double qtyScale,
            int maxPopulationCap,
            int expansionRadiusMax) {

        /**
         * Validates level specification invariants.
         */
        public LevelSpec {
            if (level < MIN_LEVEL) {
                throw new IllegalArgumentException("level must be >= " + MIN_LEVEL + ", got " + level);
            }
            if (minPopulation < 0 || minTradeVolume < 0 || minVillageBalance < 0 || upgradeCostSink < 0) {
                throw new IllegalArgumentException("Thresholds and sink cost must be >= 0");
            }
            if (sellOrderCount < 0 || buyOrderCount < 0) {
                throw new IllegalArgumentException("Order counts must be >= 0");
            }
            if (!Double.isFinite(qtyScale) || qtyScale <= 0.0) {
                throw new IllegalArgumentException("qtyScale must be finite and > 0");
            }
            if (maxPopulationCap < minPopulation) {
                throw new IllegalArgumentException("maxPopulationCap must be >= minPopulation");
            }
            if (expansionRadiusMax < 10) {
                throw new IllegalArgumentException("expansionRadiusMax must be >= 10");
            }
        }

        /**
         * Serializes this level specification to a JSON-compatible map.
         *
         * @return ordered map
         */
        public Map<String, Object> toDataMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("level", level);
            m.put("minPopulation", minPopulation);
            m.put("minTradeVolume", minTradeVolume);
            m.put("minVillageBalance", minVillageBalance);
            m.put("upgradeCostSink", upgradeCostSink);
            m.put("sellOrderCount", sellOrderCount);
            m.put("buyOrderCount", buyOrderCount);
            m.put("qtyScale", qtyScale);
            m.put("maxPopulationCap", maxPopulationCap);
            m.put("expansionRadiusMax", expansionRadiusMax);
            return m;
        }
    }

    /**
     * Diagnostic breakdown of upgrade eligibility from {@code currentLevel} to {@code targetLevel}.
     *
     * @param eligible {@code true} when every requirement is satisfied and not yet at max level
     * @param currentLevel current village level
     * @param targetSpec next level specification (null if already at {@link #maxLevel()})
     * @param populationMet whether population meets {@code targetSpec.minPopulation()}
     * @param tradeVolumeMet whether cumulative trade volume meets {@code targetSpec.minTradeVolume()}
     * @param balanceMet whether village balance meets {@code targetSpec.minVillageBalance()} and sink cost
     */
    public record UpgradeStatus(
            boolean eligible,
            int currentLevel,
            LevelSpec targetSpec,
            boolean populationMet,
            boolean tradeVolumeMet,
            boolean balanceMet) {
    }

    /** Built-in default Lv 1–10 progression table. */
    public static final VillageLevelTable DEFAULT = new VillageLevelTable(List.of(
            new LevelSpec(1, 2, 0L, 0L, 0L, 3, 2, 1.0, 8, 24),
            new LevelSpec(2, 4, 400L, 150L, 100L, 4, 3, 1.3, 12, 30),
            new LevelSpec(3, 6, 1_200L, 400L, 250L, 4, 4, 1.6, 16, 36),
            new LevelSpec(4, 9, 3_000L, 900L, 550L, 5, 4, 2.0, 20, 42),
            new LevelSpec(5, 12, 7_000L, 1_800L, 1_100L, 6, 5, 2.5, 24, 48),
            new LevelSpec(6, 16, 15_000L, 3_500L, 2_000L, 6, 6, 3.2, 28, 54),
            new LevelSpec(7, 20, 32_000L, 7_000L, 4_000L, 7, 6, 4.0, 32, 60),
            new LevelSpec(8, 25, 65_000L, 14_000L, 7_500L, 8, 7, 5.0, 36, 64),
            new LevelSpec(9, 30, 130_000L, 28_000L, 15_000L, 9, 8, 6.5, 40, 68),
            new LevelSpec(10, 36, 250_000L, 55_000L, 30_000L, 10, 9, 8.0, 40, 72)));

    private static volatile VillageLevelTable activeTable = DEFAULT;

    private final List<LevelSpec> levels;

    private VillageLevelTable(List<LevelSpec> specs) {
        Objects.requireNonNull(specs, "specs");
        if (specs.isEmpty()) {
            throw new IllegalArgumentException("VillageLevelTable must contain at least 1 level spec");
        }
        TreeMap<Integer, LevelSpec> byLevel = new TreeMap<>();
        for (LevelSpec spec : specs) {
            Objects.requireNonNull(spec, "spec");
            if (byLevel.put(spec.level(), spec) != null) {
                throw new IllegalArgumentException("Duplicate level spec for level " + spec.level());
            }
        }
        int expectedMax = byLevel.size();
        List<LevelSpec> ordered = new ArrayList<>(expectedMax);
        for (int lv = MIN_LEVEL; lv <= expectedMax; lv++) {
            LevelSpec spec = byLevel.get(lv);
            if (spec == null) {
                throw new IllegalArgumentException(
                        "VillageLevelTable levels must be contiguous 1.." + expectedMax + " (missing level " + lv + ")");
            }
            ordered.add(spec);
        }
        this.levels = Collections.unmodifiableList(ordered);
    }

    /**
     * Returns the currently active runtime {@link VillageLevelTable} (defaults to {@link #DEFAULT}).
     *
     * @return active level table
     */
    public static VillageLevelTable active() {
        return activeTable;
    }

    /**
     * Installs the active runtime {@link VillageLevelTable} consumed dynamically by
     * {@link com.monetera.mnera.core.DemandGenerator}, {@link ExpansionPlanner},
     * {@link VillageRecord}, and {@link com.monetera.mnera.core.MacroEconomyEngine}.
     *
     * @param table active level table (null resets to {@link #DEFAULT})
     */
    public static void setActive(VillageLevelTable table) {
        activeTable = table == null ? DEFAULT : table;
    }

    /** Resets the active runtime level table back to {@link #DEFAULT}. */
    public static void resetActive() {
        activeTable = DEFAULT;
    }

    /**
     * Creates a custom {@link VillageLevelTable} from contiguous level specifications {@code 1..N}
     * (in any order).
     *
     * @param specs contiguous level specifications starting at level 1
     * @return immutable level table instance
     */
    public static VillageLevelTable of(List<LevelSpec> specs) {
        return new VillageLevelTable(specs);
    }

    /**
     * Returns a new {@link VillageLevelTable} with partial per-level overrides applied on top of
     * this table (and optional contiguous higher levels appended beyond {@link #maxLevel()}).
     *
     * @param partialSpecs one or more level specifications to replace or append
     * @return merged immutable table
     */
    public VillageLevelTable mergeOverrides(List<LevelSpec> partialSpecs) {
        if (partialSpecs == null || partialSpecs.isEmpty()) {
            return this;
        }
        TreeMap<Integer, LevelSpec> merged = new TreeMap<>();
        for (LevelSpec spec : levels) {
            merged.put(spec.level(), spec);
        }
        for (LevelSpec override : partialSpecs) {
            Objects.requireNonNull(override, "override spec must not be null");
            merged.put(override.level(), override);
        }
        return new VillageLevelTable(new ArrayList<>(merged.values()));
    }

    /**
     * Merges a datapack/config levels JSON payload onto this table.
     *
     * <p>Supports:
     * <ul>
     *   <li>{@code "replace": true} to build an entirely new {@code 1..N} table from scratch</li>
     *   <li>{@code "replace": false} (default) for <strong>partial per-level incremental overrides</strong>
     *       where omitted fields inherit from this table's existing level spec (or from the previous level
     *       when extending past {@link #maxLevel()})</li>
     * </ul>
     *
     * @param json JSON document containing {@code "levels": [...]} or a top-level array
     * @return updated immutable {@link VillageLevelTable}
     */
    public VillageLevelTable mergeFromJson(String json) {
        Object parsed = JsonLite.parse(json);
        boolean replace = false;
        List<Object> arr;
        if (parsed instanceof List<?>) {
            arr = JsonLite.asArray(parsed);
        } else {
            Map<String, Object> root = JsonLite.asObject(parsed);
            if (root == null) {
                throw new IllegalArgumentException("Levels JSON must be an object or array");
            }
            replace = JsonLite.getBoolean(root, "replace", false);
            arr = JsonLite.asArray(root.get("levels"));
        }
        if (arr == null || arr.isEmpty()) {
            return this;
        }
        TreeMap<Integer, LevelSpec> merged = new TreeMap<>();
        if (!replace) {
            for (LevelSpec spec : levels) {
                merged.put(spec.level(), spec);
            }
        }
        for (Object elem : arr) {
            Map<String, Object> m = JsonLite.asObject(elem);
            if (m == null) {
                continue;
            }
            int lv = JsonLite.getInt(m, "level", -1);
            if (lv < MIN_LEVEL) {
                throw new IllegalArgumentException("Level entry missing valid 'level' >= 1");
            }
            LevelSpec base = merged.get(lv);
            if (base == null && !merged.isEmpty()) {
                base = merged.floorEntry(lv) != null
                        ? merged.floorEntry(lv).getValue()
                        : merged.firstEntry().getValue();
            }
            int defPop = base != null ? base.minPopulation() : 2;
            long defVol = base != null ? base.minTradeVolume() : 0L;
            long defBal = base != null ? base.minVillageBalance() : 0L;
            long defSink = base != null ? base.upgradeCostSink() : 0L;
            int defSell = base != null ? base.sellOrderCount() : 3;
            int defBuy = base != null ? base.buyOrderCount() : 2;
            double defScale = base != null ? base.qtyScale() : 1.0;
            int defCap = base != null ? base.maxPopulationCap() : defaultPopulationCap(lv);
            int defRad = base != null ? base.expansionRadiusMax() : 24;

            int minPop = JsonLite.getInt(m, "minPopulation", defPop);
            int maxPopCap = Math.max(minPop, JsonLite.getInt(m, "maxPopulationCap", Math.max(minPop, defCap)));

            LevelSpec spec = new LevelSpec(
                    lv,
                    minPop,
                    JsonLite.getLong(m, "minTradeVolume", defVol),
                    JsonLite.getLong(m, "minVillageBalance", defBal),
                    JsonLite.getLong(m, "upgradeCostSink", defSink),
                    JsonLite.getInt(m, "sellOrderCount", defSell),
                    JsonLite.getInt(m, "buyOrderCount", defBuy),
                    JsonLite.getDouble(m, "qtyScale", defScale),
                    maxPopCap,
                    JsonLite.getInt(m, "expansionRadiusMax", defRad));
            merged.put(lv, spec);
        }
        return new VillageLevelTable(new ArrayList<>(merged.values()));
    }

    /**
     * Returns the {@link LevelSpec} for an exact level from {@link #active()}.
     *
     * @param level village level in {@code 1..active().maxLevel()}
     * @return level specification
     */
    public static LevelSpec get(int level) {
        return active().getSpec(level);
    }

    /**
     * Returns the {@link LevelSpec} clamped into {@code [1, active().maxLevel()]} from {@link #active()}.
     *
     * @param level arbitrary level value
     * @return clamped level specification
     */
    public static LevelSpec getClamped(int level) {
        return active().getSpecClamped(level);
    }

    /**
     * Returns the next level specification after {@code currentLevel} from {@link #active()},
     * or empty if {@code currentLevel >= active().maxLevel()}.
     *
     * @param currentLevel current village level
     * @return optional next level spec
     */
    public static Optional<LevelSpec> nextLevel(int currentLevel) {
        return active().nextSpec(currentLevel);
    }

    /**
     * Checks whether a village at {@code level} satisfies all upgrade thresholds for {@code level + 1}
     * using {@link #active()}.
     *
     * @param level current village level
     * @param population current living villager count
     * @param tradeVolume cumulative trade volume in UC
     * @param balance current village treasury balance in UC
     * @return {@code true} if eligible to upgrade
     */
    public static boolean canUpgrade(int level, int population, long tradeVolume, long balance) {
        return active().isUpgradeEligible(level, population, tradeVolume, balance);
    }

    /**
     * Canonical single-source-of-truth formula for municipal target treasury reserve:
     * {@code R_target(level) = 350 * max(1, level)^1.8}.
     *
     * @param level village level ({@code >= 1})
     * @return target municipal reserve in UC
     */
    public static double computeTargetReserve(int level) {
        int safeLevel = Math.max(MIN_LEVEL, level);
        return 350.0 * Math.pow(safeLevel, 1.8);
    }

    /**
     * Computes the target municipal treasury reserve for {@code level} clamped to {@link #active()}'s
     * level bounds.
     *
     * @param level village level
     * @return target municipal reserve in UC
     */
    public static double targetReserve(int level) {
        return active().targetReserveFor(level);
    }

    /**
     * Computes the target municipal treasury reserve for {@code level} clamped to this table's
     * {@code [MIN_LEVEL, maxLevel()]} bounds.
     *
     * @param level village level
     * @return target municipal reserve in UC
     */
    public double targetReserveFor(int level) {
        return computeTargetReserve(clampLevel(level));
    }

    /**
     * Computes the natural population cap formula {@code min(40, level * 4 + 4)} for default levels.
     *
     * @param level village level
     * @return population cap
     */
    public static int defaultPopulationCap(int level) {
        int clamped = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
        return Math.min(ABSOLUTE_MAX_POPULATION_CAP, clamped * 4 + 4);
    }

    /**
     * Returns the highest level defined in this table ({@code 10} for {@link #DEFAULT}).
     *
     * @return maximum level ({@code >= 1})
     */
    public int maxLevel() {
        return levels.size();
    }

    /**
     * Returns all level specifications in ascending level order ({@code 1..maxLevel()}).
     *
     * @return unmodifiable list of level specs
     */
    public List<LevelSpec> allLevels() {
        return levels;
    }

    /**
     * Returns the {@link LevelSpec} for an exact level ({@code 1..maxLevel()}).
     *
     * @param level village level
     * @return level specification
     */
    public LevelSpec getSpec(int level) {
        if (level < MIN_LEVEL || level > maxLevel()) {
            throw new IllegalArgumentException(
                    "Village level out of range (" + MIN_LEVEL + ".." + maxLevel() + "): " + level);
        }
        return levels.get(level - MIN_LEVEL);
    }

    /**
     * Returns the {@link LevelSpec} clamped to {@code [1, maxLevel()]}.
     *
     * @param level arbitrary level value
     * @return clamped level specification
     */
    public LevelSpec getSpecClamped(int level) {
        return levels.get(clampLevel(level) - MIN_LEVEL);
    }

    /**
     * Clamps {@code level} into this table's {@code [MIN_LEVEL, maxLevel()]} range.
     *
     * @param level arbitrary level value
     * @return clamped level
     */
    public int clampLevel(int level) {
        return Math.max(MIN_LEVEL, Math.min(maxLevel(), level));
    }

    /**
     * Returns the next level specification after {@code currentLevel}, or empty at max level.
     *
     * @param currentLevel current village level
     * @return optional next level spec
     */
    public Optional<LevelSpec> nextSpec(int currentLevel) {
        if (currentLevel < MIN_LEVEL || currentLevel >= maxLevel()) {
            return Optional.empty();
        }
        return Optional.of(levels.get(currentLevel));
    }

    /**
     * Checks whether a village meets population, cumulative trade volume, and balance requirements
     * for {@code currentLevel + 1}.
     *
     * @param currentLevel current village level
     * @param population living villager count
     * @param tradeVolume cumulative trade volume in UC
     * @param balance current village balance in UC
     * @return {@code true} if upgrade can proceed
     */
    public boolean isUpgradeEligible(int currentLevel, int population, long tradeVolume, long balance) {
        return evaluateUpgrade(currentLevel, population, tradeVolume, balance).eligible();
    }

    /**
     * Evaluates upgrade eligibility with a per-requirement breakdown suitable for UI display.
     *
     * @param currentLevel current village level
     * @param population living villager count
     * @param tradeVolume cumulative trade volume in UC
     * @param balance current village balance in UC
     * @return detailed upgrade status
     */
    public UpgradeStatus evaluateUpgrade(int currentLevel, int population, long tradeVolume, long balance) {
        Optional<LevelSpec> nextOpt = nextSpec(currentLevel);
        if (nextOpt.isEmpty()) {
            return new UpgradeStatus(false, currentLevel, null, false, false, false);
        }
        LevelSpec next = nextOpt.get();
        boolean popOk = population >= next.minPopulation();
        boolean volOk = tradeVolume >= next.minTradeVolume();
        boolean balOk = balance >= next.minVillageBalance() && balance >= next.upgradeCostSink();
        return new UpgradeStatus(popOk && volOk && balOk, currentLevel, next, popOk, volOk, balOk);
    }

    /**
     * Returns the capital cost sink required to upgrade from {@code currentLevel} to {@code currentLevel + 1},
     * or {@code 0} when already at max level.
     *
     * @param currentLevel current village level
     * @return capital sink cost in UC
     */
    public long upgradeCostForNext(int currentLevel) {
        return nextSpec(currentLevel).map(LevelSpec::upgradeCostSink).orElse(0L);
    }
}
