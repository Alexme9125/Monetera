package com.monetera.mnera.api.event;

/**
 * Base marker interface for all pure-Java domain events published on {@link EconomyEventBus}.
 */
public interface EconomyEvent {

    /**
     * World game tick or epoch timestamp when this event occurred.
     *
     * @return event timestamp
     */
    long timestamp();
}
