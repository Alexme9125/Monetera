package com.monetera.mnera.api.event;

/**
 * Base class for mutable, cancellable {@code Pre}-phase domain events on {@link EconomyEventBus}.
 */
public abstract class CancellableEconomyEvent implements EconomyEvent {

    private final long timestamp;
    private boolean cancelled;
    private String cancelReason;

    /**
     * Creates a cancellable pre-phase event.
     *
     * @param timestamp world tick or epoch timestamp
     */
    protected CancellableEconomyEvent(long timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public long timestamp() {
        return timestamp;
    }

    /** @return {@code true} if any listener cancelled this operation */
    public boolean isCancelled() {
        return cancelled;
    }

    /** @return optional localization key or diagnostic message explaining cancellation */
    public String cancelReason() {
        return cancelReason;
    }

    /**
     * Cancels this operation with a reason key or message.
     *
     * @param reason localization key or human-readable reason
     */
    public void cancel(String reason) {
        this.cancelled = true;
        this.cancelReason = (reason == null || reason.isBlank()) ? "status.mnera.event.cancelled" : reason;
    }
}
