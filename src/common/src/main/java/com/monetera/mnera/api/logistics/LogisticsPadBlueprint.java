package com.monetera.mnera.api.logistics;

import java.util.Locale;

/**
 * Pure-Java blueprint metadata describing a village expansion logistics pad (e.g. a port dock,
 * drone cargo pad, or rail freight siding) contributed by a {@link LogisticsProvider}.
 *
 * @param padId unique namespaced pad identifier (e.g. {@code "trera:cargo_drone_pad"})
 * @param providerId owning {@link LogisticsProvider#providerId()}
 * @param mode transport mode served by this pad
 * @param minVillageLevel minimum village level required before this pad may be constructed ({@code >= 1})
 * @param footprintWidth pad width along X in blocks ({@code >= 1})
 * @param footprintDepth pad depth along Z in blocks ({@code >= 1})
 * @param clearanceRadius extra clearance margin in blocks ({@code >= 0})
 * @param requiresWaterEdge whether site placement requires adjacent navigable water
 * @param requiresOpenSky whether site placement requires unobstructed sky access
 * @param defaultBudgetCostUc baseline municipal expansion budget in UC ({@code >= 0})
 * @param linkedProjectTypeId optional project type ID registered in {@code ProjectTypeRegistry}
 */
public record LogisticsPadBlueprint(
        String padId,
        String providerId,
        TransportMode mode,
        int minVillageLevel,
        int footprintWidth,
        int footprintDepth,
        int clearanceRadius,
        boolean requiresWaterEdge,
        boolean requiresOpenSky,
        long defaultBudgetCostUc,
        String linkedProjectTypeId) {

    public LogisticsPadBlueprint {
        if (padId == null || padId.isBlank()) {
            throw new IllegalArgumentException("padId must not be blank");
        }
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        padId = padId.trim().toLowerCase(Locale.ROOT);
        providerId = providerId.trim().toLowerCase(Locale.ROOT);
        mode = mode == null ? TransportMode.CUSTOM : mode;
        minVillageLevel = Math.max(1, minVillageLevel);
        footprintWidth = Math.max(1, footprintWidth);
        footprintDepth = Math.max(1, footprintDepth);
        clearanceRadius = Math.max(0, clearanceRadius);
        defaultBudgetCostUc = Math.max(0L, defaultBudgetCostUc);
        linkedProjectTypeId = linkedProjectTypeId == null ? "" : linkedProjectTypeId.trim().toLowerCase(Locale.ROOT);
    }
}
