package com.monetera.mnera.api.commerce;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Composable progression gate decoupling trade-good and contract unlocks from hardcoded
 * {@code mheraLoaded} boolean switches.
 *
 * <p>Supports classic {@link com.monetera.mnera.core.IndustrialTier} numeric levels, named
 * cross-mod milestones (tech machines, RPG boss seals, magic tiers), village levels, and
 * boolean compositions ({@link #allOf}, {@link #anyOf}).
 */
public interface ProgressionGate {

    /**
     * Evaluation context supplied to {@link ProgressionGate#isSatisfied(ProgressionContext)}.
     *
     * @param villageLevel current village level ({@code >= 1})
     * @param effectiveUnlockedTier effective unlocked industrial tier index ({@code >= 0})
     * @param unlockedMilestones set of milestone IDs achieved by the player or company
     * @param loadedMods optional set of loaded mod IDs
     */
    record ProgressionContext(
            int villageLevel,
            int effectiveUnlockedTier,
            Set<String> unlockedMilestones,
            Set<String> loadedMods) {
        public ProgressionContext {
            unlockedMilestones = normalizeSet(unlockedMilestones);
            loadedMods = normalizeSet(loadedMods);
        }

        private static Set<String> normalizeSet(Set<String> src) {
            if (src == null || src.isEmpty()) {
                return Collections.emptySet();
            }
            Set<String> copy = new LinkedHashSet<>();
            for (String s : src) {
                if (s != null && !s.isBlank()) {
                    copy.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
            return Collections.unmodifiableSet(copy);
        }
    }

    /** @return human/diagnostic gate identifier */
    String gateId();

    /**
     * Evaluates whether {@code context} satisfies this progression gate.
     *
     * @param context live progression context
     * @return {@code true} if unlocked
     */
    boolean isSatisfied(ProgressionContext context);

    /** @return gate that is always satisfied */
    static ProgressionGate alwaysOpen() {
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:open";
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                return true;
            }
        };
    }

    /** Creates a gate requiring {@code effectiveUnlockedTier >= minTierLevel}. */
    static ProgressionGate minTier(int minTierLevel) {
        int safe = Math.max(0, minTierLevel);
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:min_tier/" + safe;
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                return context != null && context.effectiveUnlockedTier() >= safe;
            }
        };
    }

    /** Creates a gate requiring {@code villageLevel >= minLevel}. */
    static ProgressionGate minVillageLevel(int minLevel) {
        int safe = Math.max(1, minLevel);
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:min_village_level/" + safe;
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                return context != null && context.villageLevel() >= safe;
            }
        };
    }

    /** Creates a gate requiring a specific named milestone ID in {@link ProgressionContext#unlockedMilestones()}. */
    static ProgressionGate hasMilestone(String milestoneId) {
        if (milestoneId == null || milestoneId.isBlank()) {
            return alwaysOpen();
        }
        String norm = milestoneId.trim().toLowerCase(Locale.ROOT);
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:milestone/" + norm;
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                return context != null && context.unlockedMilestones().contains(norm);
            }
        };
    }

    /** Creates a conjunction gate requiring ALL supplied gates to pass. */
    static ProgressionGate allOf(ProgressionGate... gates) {
        Objects.requireNonNull(gates, "gates");
        ProgressionGate[] copy = Arrays.copyOf(gates, gates.length);
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:all_of";
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                for (ProgressionGate g : copy) {
                    if (g != null && !g.isSatisfied(context)) {
                        return false;
                    }
                }
                return true;
            }
        };
    }

    /** Creates a disjunction gate passing if ANY supplied gate passes. */
    static ProgressionGate anyOf(ProgressionGate... gates) {
        Objects.requireNonNull(gates, "gates");
        ProgressionGate[] copy = Arrays.copyOf(gates, gates.length);
        return new ProgressionGate() {
            @Override
            public String gateId() {
                return "mnera:any_of";
            }

            @Override
            public boolean isSatisfied(ProgressionContext context) {
                if (copy.length == 0) {
                    return true;
                }
                for (ProgressionGate g : copy) {
                    if (g != null && g.isSatisfied(context)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }
}
