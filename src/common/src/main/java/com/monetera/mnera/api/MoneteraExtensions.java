package com.monetera.mnera.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Idempotent {@link ServiceLoader} discovery coordinator for {@link MoneteraExtensionProvider}
 * implementations.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Providers are sorted deterministically by ascending {@link MoneteraExtensionProvider#priority()}
 *       then {@link MoneteraExtensionProvider#extensionId()}.</li>
 *   <li>Each {@code extensionId} executes at most once across repeated discovery calls and survives
 *       datapack {@code /reload} lifecycles.</li>
 *   <li>Failures in one provider are isolated and routed to the caller-supplied error handler so no
 *       faulty addon can crash startup or prevent sibling extensions from loading.</li>
 * </ul>
 */
public final class MoneteraExtensions {

    private record Candidate(MoneteraExtensionProvider provider, String id, int priority) {}
    private static final Comparator<Candidate> ORDER =
            Comparator.comparingInt(Candidate::priority).thenComparing(Candidate::id);

    private static final Object LOCK = new Object();
    private static final Set<String> LOADED_IDS = new LinkedHashSet<>();
    private static volatile boolean defaultDiscovered = false;
    private static boolean discovering;
    private static final ThreadLocal<String> REGISTERING = new ThreadLocal<>();

    /** Labels catalog registrations made synchronously by a provider, without retaining its class loader. */
    public static String registrationSource() {
        String id = REGISTERING.get();
        return id == null ? "Java API" : "SPI " + id;
    }

    private MoneteraExtensions() {
    }

    /**
     * Performs idempotent default SPI discovery using the API classloader and thread context
     * classloader.
     *
     * @return number of newly registered providers in this call
     */
    public static int discoverOnce() {
        return discoverOnce(null);
    }

    /**
     * Performs idempotent default SPI discovery, routing any provider failure to
     * {@code errorHandler} ({@code (extensionId, throwable)}).
     *
     * @param errorHandler optional failure callback (nullable)
     * @return number of newly registered providers in this call
     */
    public static int discoverOnce(BiConsumer<String, Throwable> errorHandler) {
        synchronized (LOCK) {
            if (defaultDiscovered || discovering) {
                return 0;
            }
            discovering = true;
            try {
                var failures = new boolean[1];
                BiConsumer<String, Throwable> report = (id, error) -> {
                    failures[0] = true;
                    reportError(errorHandler, id, error);
                };
                var candidates = new ArrayList<Candidate>();
                ClassLoader apiLoader = MoneteraExtensionProvider.class.getClassLoader();
                ClassLoader tccl = Thread.currentThread().getContextClassLoader();
                collect(apiLoader, candidates, report);
                if (tccl != null && tccl != apiLoader) collect(tccl, candidates, report);
                int count = install(candidates, report);
                // Retry failed providers on the next explicit discovery. Successful IDs stay guarded.
                defaultDiscovered = !failures[0];
                return count;
            } finally {
                discovering = false;
            }
        }
    }

    /**
     * Discovers and registers {@link MoneteraExtensionProvider} implementations visible to an
     * explicit {@link ClassLoader}. Idempotent per {@code extensionId}.
     *
     * @param classLoader classloader to scan (null defaults to API classloader)
     * @param errorHandler optional failure callback (nullable)
     * @return number of newly registered providers
     */
    public static int loadFrom(ClassLoader classLoader, BiConsumer<String, Throwable> errorHandler) {
        synchronized (LOCK) {
            ClassLoader effective = classLoader != null
                    ? classLoader
                    : MoneteraExtensionProvider.class.getClassLoader();
            var candidates = new ArrayList<Candidate>();
            collect(effective, candidates, errorHandler);
            return install(candidates, errorHandler);
        }
    }

    /**
     * Programmatically invokes and records a single {@link MoneteraExtensionProvider} using the
     * same idempotency guard as {@link ServiceLoader} discovery.
     *
     * @param provider provider instance
     * @param errorHandler optional failure callback (nullable)
     * @return {@code true} if registered during this call, {@code false} if already loaded or failed
     */
    public static boolean registerProvider(
            MoneteraExtensionProvider provider, BiConsumer<String, Throwable> errorHandler) {
        Objects.requireNonNull(provider, "provider must not be null");
        synchronized (LOCK) {
            Candidate candidate = describe(provider, errorHandler);
            return candidate != null && invokeSingle(candidate, errorHandler);
        }
    }

    /**
     * Returns all extension IDs successfully loaded in registration order.
     *
     * @return unmodifiable ordered list of loaded extension IDs
     */
    public static List<String> loadedExtensionIds() {
        synchronized (LOCK) {
            return Collections.unmodifiableList(new ArrayList<>(LOADED_IDS));
        }
    }

    /**
     * Returns whether default SPI discovery has completed.
     *
     * @return {@code true} after a discovery pass with no provider failures
     */
    public static boolean isDiscovered() {
        return defaultDiscovered;
    }

    /**
     * Resets discovery state for isolated unit testing.
     */
    public static void resetForTest() {
        synchronized (LOCK) {
            LOADED_IDS.clear();
            defaultDiscovered = false;
        }
    }

    private static void collect(ClassLoader loader, List<Candidate> candidates,
            BiConsumer<String, Throwable> errorHandler) {
        var iterator = ServiceLoader.load(MoneteraExtensionProvider.class, loader).iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) return;
                Candidate candidate = describe(iterator.next(), errorHandler);
                if (candidate != null) candidates.add(candidate);
            } catch (ServiceConfigurationError | LinkageError | RuntimeException error) {
                reportError(errorHandler, "<service-loader>", error);
            }
        }
    }

    private static Candidate describe(MoneteraExtensionProvider provider,
            BiConsumer<String, Throwable> errorHandler) {
        String id = provider.getClass().getName();
        try {
            String normalized = normalizeId(provider.extensionId());
            if (normalized.isEmpty()) throw new IllegalArgumentException("Blank extension ID");
            id = normalized;
            return LOADED_IDS.contains(id) ? null : new Candidate(provider, id, provider.priority());
        } catch (Throwable error) {
            reportError(errorHandler, id, error);
            return null;
        }
    }

    private static int install(List<Candidate> candidates, BiConsumer<String, Throwable> errorHandler) {
        candidates.sort(ORDER);
        int count = 0;
        for (Candidate candidate : candidates) {
            if (invokeSingle(candidate, errorHandler)) count++;
        }
        return count;
    }

    private static boolean invokeSingle(Candidate candidate, BiConsumer<String, Throwable> errorHandler) {
        String id = candidate.id();
        if (LOADED_IDS.contains(id)) return false;
        String previous = REGISTERING.get();
        REGISTERING.set(id);
        try {
            RegistrationBatch.run(() -> candidate.provider().register(MoneteraExtensionContext.GLOBAL));
            LOADED_IDS.add(id);
            return true;
        } catch (Throwable error) {
            reportError(errorHandler, id, error);
            return false;
        } finally {
            if (previous == null) REGISTERING.remove();
            else REGISTERING.set(previous);
        }
    }

    private static void reportError(
            BiConsumer<String, Throwable> errorHandler, String extensionId, Throwable error) {
        if (errorHandler != null) {
            errorHandler.accept(extensionId, error);
        }
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
