package com.monetera.mnera.api.logistics;

import com.monetera.mnera.village.BlockPos3i;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable descriptor of a discovered logistics station (e.g. Transitera Smart Port, Cargo Station,
 * rail depot, or custom freight terminal) within a dimension.
 *
 * @param stationId unique station identifier within the provider
 * @param providerId owning {@link LogisticsProvider#providerId()}
 * @param displayName human-readable station label or localization key
 * @param dimensionId dimension registry key (e.g. {@code "minecraft:overworld"})
 * @param position world block coordinate of the station anchor
 * @param mode transport mode served by this station
 * @param totalCapacity total cargo slot or stack capacity ({@code >= 0})
 * @param availableCapacity currently free cargo slot or stack capacity ({@code >= 0})
 * @param chunkLoaded whether the station has active chunk-loading protection
 * @param metadata optional provider-specific key/value metadata
 */
public record LogisticsStationInfo(
        String stationId,
        String providerId,
        String displayName,
        String dimensionId,
        BlockPos3i position,
        TransportMode mode,
        int totalCapacity,
        int availableCapacity,
        boolean chunkLoaded,
        Map<String, Object> metadata) {

    public LogisticsStationInfo {
        if (stationId == null || stationId.isBlank()) {
            throw new IllegalArgumentException("stationId must not be blank");
        }
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        stationId = stationId.trim();
        providerId = providerId.trim();
        displayName = displayName == null || displayName.isBlank() ? stationId : displayName.trim();
        dimensionId = dimensionId == null || dimensionId.isBlank() ? "minecraft:overworld" : dimensionId.trim();
        position = Objects.requireNonNull(position, "position must not be null");
        mode = mode == null ? TransportMode.CUSTOM : mode;
        totalCapacity = Math.max(0, totalCapacity);
        availableCapacity = Math.max(0, Math.min(totalCapacity, availableCapacity));
        metadata = metadata == null || metadata.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}
