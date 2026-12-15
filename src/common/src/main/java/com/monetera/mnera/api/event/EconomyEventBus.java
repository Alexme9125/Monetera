package com.monetera.mnera.api.event;

import com.monetera.mnera.api.RegistrationBatch;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Thread-safe, deterministic priority-ordered two-phase domain event bus for Monetera's commercial
 * operating system.
 *
 * <p>Listeners execute in ascending {@code priority} order (tie-broken by registration order).
 * Supports both mutable/cancellable {@code Pre} events and immutable read-only {@code Post}
 * audit events.
 */
public final class EconomyEventBus {

    private static final EconomyEventBus GLOBAL = new EconomyEventBus();

    /** @return shared global {@link EconomyEventBus} instance */
    public static EconomyEventBus global() {
        return GLOBAL;
    }

    /**
     * Handle returned by {@link #subscribe} allowing clean listener unregistration.
     */
    @FunctionalInterface
    public interface Subscription {
        /** Unregisters the associated listener from its event bus. */
        void unsubscribe();
    }

    private record Entry<T extends EconomyEvent>(
            long id,
            int priority,
            Consumer<T> listener) {
    }

    private static final Comparator<Entry<?>> ENTRY_ORDER = Comparator
            .<Entry<?>>comparingInt(Entry::priority)
            .thenComparingLong(Entry::id);

    private final Map<Class<?>, CopyOnWriteArrayList<Entry<?>>> listenersByType = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1L);
    private volatile BiConsumer<EconomyEvent, Throwable> errorHandler;

    /** Creates an isolated event bus instance. */
    public EconomyEventBus() {
    }

    /**
     * Installs an optional error sink invoked when a listener throws an uncaught exception.
     *
     * @param errorHandler error handler (nullable)
     */
    public void setErrorHandler(BiConsumer<EconomyEvent, Throwable> errorHandler) {
        if (this == GLOBAL) {
            RegistrationBatch.publish(() -> this.errorHandler = errorHandler);
        } else this.errorHandler = errorHandler;
    }

    /**
     * Subscribes a listener for {@code eventType} at default priority {@code 0}.
     *
     * @param eventType exact event class
     * @param listener event callback
     * @param <T> event type
     * @return subscription handle
     */
    public <T extends EconomyEvent> Subscription subscribe(Class<T> eventType, Consumer<T> listener) {
        return subscribe(eventType, 0, listener);
    }

    /**
     * Subscribes a listener for {@code eventType} at the specified {@code priority}
     * (lower numbers run earlier).
     *
     * @param eventType exact event class
     * @param priority ordering priority
     * @param listener event callback
     * @param <T> event type
     * @return subscription handle
     */
    public <T extends EconomyEvent> Subscription subscribe(
            Class<T> eventType, int priority, Consumer<T> listener) {
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        Entry<T> entry = new Entry<>(nextId.getAndIncrement(), priority, listener);
        var cancelled = new AtomicBoolean();
        Runnable install = () -> {
            if (!cancelled.get()) install(eventType, entry);
        };
        if (this == GLOBAL) RegistrationBatch.publish(install);
        else install.run();
        return () -> {
            cancelled.set(true);
            var bucket = listenersByType.get(eventType);
            if (bucket != null) bucket.remove(entry);
        };
    }

    private void install(Class<?> eventType, Entry<?> entry) {
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.computeIfAbsent(
                eventType, k -> new CopyOnWriteArrayList<>());
        synchronized (bucket) {
            List<Entry<?>> sorted = new ArrayList<>(bucket);
            sorted.add(entry);
            sorted.sort(ENTRY_ORDER);
            bucket.clear();
            bucket.addAll(sorted);
        }
    }

    /**
     * Dispatches {@code event} synchronously to all listeners subscribed to {@code event.getClass()}
     * in deterministic priority order.
     *
     * @param event event instance
     * @param <T> event type
     * @return the same {@code event} instance after all listeners have run
     */
    @SuppressWarnings("unchecked")
    public <T extends EconomyEvent> T post(T event) {
        Objects.requireNonNull(event, "event must not be null");
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.get(event.getClass());
        if (bucket == null || bucket.isEmpty()) {
            return event;
        }
        for (Entry<?> raw : bucket) {
            try {
                ((Consumer<T>) raw.listener()).accept(event);
            } catch (Throwable err) {
                BiConsumer<EconomyEvent, Throwable> handler = this.errorHandler;
                if (handler != null) {
                    handler.accept(event, err);
                }
            }
        }
        return event;
    }

    /**
     * Checks whether any listener is currently registered for {@code eventType}.
     *
     * @param eventType event class
     * @return {@code true} if at least one listener is registered
     */
    public boolean hasListeners(Class<? extends EconomyEvent> eventType) {
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.get(eventType);
        return bucket != null && !bucket.isEmpty();
    }

    /**
     * Removes all registered listeners and resets the error handler (for test isolation).
     */
    public void clear() {
        listenersByType.clear();
        errorHandler = null;
    }
}
