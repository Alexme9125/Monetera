package com.monetera.mnera.api.service;

/**
 * Host commercial UI surface onto which a {@link CommercialServiceModule} can mount.
 */
public enum ServiceTarget {
    /** Industrial ATM block screen. */
    ATM,
    /** Handheld Commercial Communication Terminal screen. */
    COMM_TERMINAL,
    /** Village Cooperation Hub management screen. */
    COOPERATION_HUB,
    /** Mounted on all Monetera commercial terminals. */
    ALL;

    /**
     * Checks whether this target declaration matches a concrete host surface.
     *
     * @param surface concrete UI surface
     * @return {@code true} if compatible
     */
    public boolean matches(ServiceTarget surface) {
        if (surface == null) {
            return false;
        }
        return this == ALL || surface == ALL || this == surface;
    }
}
