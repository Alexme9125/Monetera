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

    private static final Comparator<MoneteraExtensionProvider> ORDER = Comparator
            .comparingInt(MoneteraExtensionProvider::priority)
            .thenComparing(p -> normalizeId(p.extensionId()));

    private static final Object LOCK = new Object();
    private static final Set<String> LOADED_IDS = new LinkedHashSet<>();
    private static volatile boolean defaultDiscovered = false;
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
            if (defaultDiscovered) {
                return 0;
            }
            defaultDiscovered = true;
            ClassLoader apiLoader = MoneteraExtensionProvider.class.getClassLoader();
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            int count = loadFromInternal(apiLoader, errorHandler);
            if (tccl != null && tccl != apiLoader) {
                count += loadFromInternal(tccl, errorHandler);
            }
            return count;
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
            return loadFromInternal(effective, errorHandler);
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
            return invokeSingle(provider, errorHandler);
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
     * @return {@code true} if {@link #discoverOnce} has run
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

    private static int loadFromInternal(
            ClassLoader loader, BiConsumer<String, Throwable> errorHandler) {
        List<MoneteraExtensionProvider> discovered = new ArrayList<>();
        ServiceLoader<MoneteraExtensionProvider> serviceLoader =
                ServiceLoader.load(MoneteraExtensionProvider.class, loader);
        var iterator = serviceLoader.iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                MoneteraExtensionProvider provider = iterator.next();
                if (provider != null) {
                    discovered.add(provider);
                }
            } catch (ServiceConfigurationError | LinkageError err) {
                reportError(errorHandler, "<service-loader>", err);
            }
        }
        discovered.sort(ORDER);
        int newlyRegistered = 0;
        for (MoneteraExtensionProvider provider : discovered) {
            if (invokeSingle(provider, errorHandler)) {
                newlyRegistered++;
            }
        }
        return newlyRegistered;
    }

    private static boolean invokeSingle(
            MoneteraExtensionProvider provider, BiConsumer<String, Throwable> errorHandler) {
        String id;
        try {
            id = normalizeId(provider.extensionId());
        } catch (Throwable t) {
            reportError(errorHandler, provider.getClass().getName(), t);
            return false;
        }
        if (id.isEmpty()) {
            reportError(errorHandler, provider.getClass().getName(),
                    new IllegalArgumentException("MoneteraExtensionProvider.extensionId() must not be blank"));
            return false;
        }
        if (LOADED_IDS.contains(id)) {
            return false;
        }
        try {
            String previous = REGISTERING.get();
            REGISTERING.set(id);
            try {
                provider.register(MoneteraExtensionContext.GLOBAL);
            } finally {
                if (previous == null) REGISTERING.remove();
                else REGISTERING.set(previous);
            }
            LOADED_IDS.add(id);
            return true;
        } catch (Throwable t) {
            reportError(errorHandler, id, t);
            return false;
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
