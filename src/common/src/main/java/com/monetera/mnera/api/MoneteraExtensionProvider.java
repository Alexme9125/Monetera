package com.monetera.mnera.api;

/**
 * Pure-Java {@link java.util.ServiceLoader} SPI for third-party addons and ecosystem mods
 * integrating with Monetera's five-layer commercial operating system.
 *
 * <p>Implementations declare their fully qualified class name inside
 * {@code META-INF/services/com.monetera.mnera.api.MoneteraExtensionProvider}. Providers are
 * discovered idempotently once by {@link MoneteraExtensions}, sorted by ascending
 * {@link #priority()} then {@link #extensionId()}, and their SPI registrations persist across
 * datapack {@code /reload} cycles ({@code built-in < SPI/API < datapack < config}).
 */
public interface MoneteraExtensionProvider {

    /**
     * Unique namespaced identifier for this extension (e.g. {@code "trera:logistics_bridge"} or
     * {@code "myaddon:banking_suite"}).
     *
     * @return non-blank extension ID
     */
    String extensionId();

    /**
     * Execution priority order (lower values register earlier). Defaults to {@code 0}.
     *
     * @return priority integer
     */
    default int priority() {
        return 0;
    }

    /**
     * Registers all Layer 1–5 commercial extensions provided by this addon into {@code context}.
     *
     * @param context extension registration context
     */
    void register(MoneteraExtensionContext context);
}
