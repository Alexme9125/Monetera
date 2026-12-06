package com.monetera.mnera.api.logistics;

import java.util.Locale;

/**
 * High-level transport medium supported by a {@link LogisticsProvider}.
 */
public enum TransportMode {
    MARITIME("maritime"),
    AIR("air"),
    RAIL("rail"),
    ROAD("road"),
    PIPELINE("pipeline"),
    CUSTOM("custom");

    private final String id;

    TransportMode(String id) {
        this.id = id;
    }

    /**
     * @return lowercase transport mode identifier
     */
    public String id() {
        return id;
    }

    /**
     * Parses a transport mode by enum name or lowercase ID, falling back to {@link #CUSTOM}.
     *
     * @param raw raw string
     * @return matching {@link TransportMode}
     */
    public static TransportMode fromIdOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return CUSTOM;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (TransportMode mode : values()) {
            if (mode.id.equals(norm) || mode.name().toLowerCase(Locale.ROOT).equals(norm)) {
                return mode;
            }
        }
        return CUSTOM;
    }
}
