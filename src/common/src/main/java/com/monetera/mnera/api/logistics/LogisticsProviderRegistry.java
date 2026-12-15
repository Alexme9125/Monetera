package com.monetera.mnera.api.logistics;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.village.BlockPos3i;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, priority-ordered registry of {@link LogisticsProvider} integrations.
 */
public final class LogisticsProviderRegistry {

    private static final LogisticsProviderRegistry GLOBAL = new LogisticsProviderRegistry();
    private static final Comparator<LogisticsProvider> ORDER = Comparator
            .comparingInt(LogisticsProvider::priority)
            .thenComparing(p -> p.providerId().toLowerCase(Locale.ROOT));

    private final Map<String, LogisticsProvider> providers = new ConcurrentHashMap<>();

    /**
     * Creates an isolated logistics provider registry.
     */
    public LogisticsProviderRegistry() {
    }

    /**
     * Returns the global singleton registry.
     *
     * @return global logistics provider registry
     */
    public static LogisticsProviderRegistry global() {
        return GLOBAL;
    }

    /**
     * Registers or replaces a {@link LogisticsProvider}.
     *
     * @param provider provider instance
     */
    public void register(LogisticsProvider provider) {
        Objects.requireNonNull(provider, "provider must not be null");
        String id = normalize(provider.providerId());
        if (id.isEmpty()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        providers().put(id, provider);
    }

    /** Installs a discovery-only fallback without displacing the actual carrier. */
    public void registerFallback(LogisticsProvider provider) {
        String id = normalize(Objects.requireNonNull(provider).providerId());
        if (id.isEmpty()) {
            throw new IllegalArgumentException("providerId must not be blank");
        }
        providers().putIfAbsent(id, provider);
    }

    /**
     * Unregisters a provider by ID.
     *
     * @param providerId provider identifier
     * @return {@code true} if removed
     */
    public boolean unregister(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return false;
        }
        return providers().remove(normalize(providerId)) != null;
    }

    /**
     * Looks up a registered provider by ID.
     *
     * @param providerId provider identifier
     * @return optional provider
     */
    public Optional<LogisticsProvider> getById(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(providers().get(normalize(providerId)));
    }

    /**
     * Returns all registered providers sorted by ascending priority then provider ID.
     *
     * @return unmodifiable ordered list
     */
    public List<LogisticsProvider> allProviders() {
        List<LogisticsProvider> list = new ArrayList<>(providers().values());
        list.sort(ORDER);
        return Collections.unmodifiableList(list);
    }

    /**
     * Aggregates discovered stations across all registered providers near {@code center}.
     *
     * @param dimensionId dimension registry key
     * @param center center block coordinate
     * @param radiusBlocks horizontal search radius
     * @return unmodifiable list of discovered stations
     */
    public List<LogisticsStationInfo> findAllStations(String dimensionId, BlockPos3i center, int radiusBlocks) {
        Objects.requireNonNull(center, "center must not be null");
        List<LogisticsStationInfo> results = new ArrayList<>();
        for (LogisticsProvider provider : allProviders()) {
            List<LogisticsStationInfo> found = provider.findStations(dimensionId, center, radiusBlocks);
            if (found != null) {
                results.addAll(found);
            }
        }
        return Collections.unmodifiableList(results);
    }

    /**
     * Collects freight quotes across matching providers and selects the lowest-cost deliverable quote
     * within {@link ShipmentRequest#maxFreightBudgetUc()} (tie-breaking by transit ticks, then priority).
     *
     * @param request shipment request
     * @return optional best deliverable {@link FreightQuote}
     */
    public Optional<FreightQuote> quoteBestFreight(ShipmentRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        List<LogisticsProvider> candidates;
        if (request.providerId() != null) {
            Optional<LogisticsProvider> specific = getById(request.providerId());
            if (specific.isEmpty()) {
                return Optional.empty();
            }
            candidates = List.of(specific.get());
        } else {
            candidates = allProviders();
        }

        FreightQuote best = null;
        for (LogisticsProvider provider : candidates) {
            FreightQuote quote = provider.quoteFreight(request);
            if (quote == null || !quote.deliverable()) {
                continue;
            }
            if (quote.freightCostUc() > request.maxFreightBudgetUc()) {
                continue;
            }
            if (best == null
                    || quote.freightCostUc() < best.freightCostUc()
                    || (quote.freightCostUc() == best.freightCostUc()
                            && quote.estimatedTransitTicks() < best.estimatedTransitTicks())) {
                best = quote;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Dispatches a shipment via the explicitly requested provider or the provider selected by
     * {@link #quoteBestFreight(ShipmentRequest)}.
     *
     * @param request shipment request
     * @return dispatch {@link ShipmentResult}
     */
    public ShipmentResult dispatchShipment(ShipmentRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.providerId() != null) {
            Optional<LogisticsProvider> provider = getById(request.providerId());
            if (provider.isEmpty()) {
                return ShipmentResult.rejected("status.mnera.logistics.provider_not_found");
            }
            FreightQuote quote = provider.get().quoteFreight(request);
            if (quote == null || !quote.deliverable()) {
                return ShipmentResult.rejected(quote == null ? "status.mnera.logistics.undeliverable" : quote.reasonKey());
            }
            if (quote.freightCostUc() > request.maxFreightBudgetUc()) {
                return ShipmentResult.rejected("status.mnera.logistics.over_budget");
            }
            ShipmentResult res = provider.get().dispatchShipment(request);
            return res == null ? ShipmentResult.rejected("status.mnera.logistics.rejected") : res;
        }

        Optional<FreightQuote> best = quoteBestFreight(request);
        if (best.isEmpty()) {
            return ShipmentResult.rejected("status.mnera.logistics.undeliverable");
        }
        Optional<LogisticsProvider> provider = getById(best.get().providerId());
        if (provider.isEmpty()) {
            return ShipmentResult.rejected("status.mnera.logistics.provider_not_found");
        }
        ShipmentResult res = provider.get().dispatchShipment(request);
        return res == null ? ShipmentResult.rejected("status.mnera.logistics.rejected") : res;
    }

    /**
     * Aggregates all village logistics pad blueprints contributed by registered providers.
     *
     * @return unmodifiable list of pad blueprints
     */
    public List<LogisticsPadBlueprint> allPadBlueprints() {
        List<LogisticsPadBlueprint> blueprints = new ArrayList<>();
        for (LogisticsProvider provider : allProviders()) {
            List<LogisticsPadBlueprint> contributed = provider.padBlueprints();
            if (contributed != null) {
                blueprints.addAll(contributed);
            }
        }
        return Collections.unmodifiableList(blueprints);
    }

    /**
     * Clears all registered providers (for test isolation).
     */
    public void clear() {
        providers().clear();
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private Map<String, LogisticsProvider> providers() {
        return this == GLOBAL ? RegistrationBatch.view(this, providers) : providers;
    }
}
