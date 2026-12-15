package com.monetera.mnera.api;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stages the persistent registry layers during one synchronous SPI callback. Reads by the
 * registering provider see its own writes. Other readers keep the live layers until success.
 * Local registries created by addons do not participate.
 */
public final class RegistrationBatch {
    private static final ThreadLocal<RegistrationBatch> CURRENT = new ThreadLocal<>();
    private final Map<Object, Object> copies = new IdentityHashMap<>();
    private final List<Runnable> publication = new ArrayList<>();

    private RegistrationBatch() {}

    static void run(Runnable callback) {
        if (CURRENT.get() != null) throw new IllegalStateException("Nested extension registration");
        var batch = new RegistrationBatch();
        CURRENT.set(batch);
        try {
            callback.run();
        } finally {
            CURRENT.remove();
        }
        batch.publication.forEach(Runnable::run);
    }

    /** Queues a validated, callback-free write to a global registry. */
    public static void publish(Runnable write) {
        RegistrationBatch batch = CURRENT.get();
        if (batch == null) write.run();
        else batch.publication.add(write);
    }

    /** Returns the current provider's private view, publishing only changed keys on success. */
    @SuppressWarnings("unchecked")
    public static <K, V> Map<K, V> view(Object lock, Map<K, V> live) {
        RegistrationBatch batch = CURRENT.get();
        if (batch == null) return live;
        return (Map<K, V>) batch.copies.computeIfAbsent(live, ignored -> {
            var before = new LinkedHashMap<>(live);
            var staged = new LinkedHashMap<>(before);
            batch.publication.add(() -> {
                synchronized (lock) {
                    for (K key : before.keySet()) {
                        if (!staged.containsKey(key)) live.remove(key);
                    }
                    staged.forEach((key, value) -> {
                        if (before.get(key) != value) live.put(key, value);
                    });
                }
            });
            return staged;
        });
    }

    /** Sort and validate lists in isolation so a failing priority callback cannot corrupt them. */
    @SuppressWarnings("unchecked")
    public static <T> List<T> view(Object lock, List<T> live) {
        RegistrationBatch batch = CURRENT.get();
        if (batch == null) return live;
        return (List<T>) batch.copies.computeIfAbsent(live, ignored -> {
            var before = new ArrayList<>(live);
            var staged = new ArrayList<>(before);
            batch.publication.add(() -> {
                if (sameEntries(before, staged)) return;
                synchronized (lock) {
                    live.clear();
                    live.addAll(staged);
                }
            });
            return staged;
        });
    }

    // Provider-defined equals methods must not run during publication.
    private static boolean sameEntries(List<?> before, List<?> after) {
        if (before.size() != after.size()) return false;
        for (int i = 0; i < before.size(); i++) {
            if (before.get(i) != after.get(i)) return false;
        }
        return true;
    }
}
