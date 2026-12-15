package com.monetera.mnera.api.currency;

import com.monetera.mnera.api.RegistrationBatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic priority-ordered registry of {@link CurrencyExchangeProvider} implementations.
 */
public final class CurrencyExchangeRegistry {

    private static final CurrencyExchangeRegistry GLOBAL = new CurrencyExchangeRegistry();

    /**
     * Returns the shared global {@link CurrencyExchangeRegistry} instance.
     *
     * @return global registry
     */
    public static CurrencyExchangeRegistry global() {
        return GLOBAL;
    }

    private static final Comparator<CurrencyExchangeProvider> PROVIDER_ORDER = Comparator
            .comparingInt(CurrencyExchangeProvider::priority)
            .thenComparing(CurrencyExchangeProvider::providerId);

    private final List<CurrencyExchangeProvider> providers = new ArrayList<>();

    /** Creates an empty exchange registry. */
    public CurrencyExchangeRegistry() {
    }

    /**
     * Registers or replaces a {@link CurrencyExchangeProvider} by {@link CurrencyExchangeProvider#providerId()}.
     *
     * @param provider exchange provider
     */
    public synchronized void register(CurrencyExchangeProvider provider) {
        Objects.requireNonNull(provider, "provider must not be null");
        String id = normalize(provider.providerId(), "providerId");
        normalize(provider.currencyId(), "currencyId");
        providers().removeIf(existing -> normalize(existing.providerId(), "providerId").equals(id));
        providers().add(provider);
        providers().sort(PROVIDER_ORDER);
    }

    /**
     * Unregisters a provider by ID.
     *
     * @param providerId provider identifier
     * @return {@code true} if removed
     */
    public synchronized boolean unregister(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return false;
        }
        String norm = providerId.trim().toLowerCase(Locale.ROOT);
        return providers().removeIf(p -> p.providerId().trim().toLowerCase(Locale.ROOT).equals(norm));
    }

    /**
     * Finds the highest-priority provider handling {@code currencyId}.
     *
     * @param currencyId external currency identifier
     * @return matching provider if any
     */
    public synchronized Optional<CurrencyExchangeProvider> findForCurrency(String currencyId) {
        if (currencyId == null || currencyId.isBlank()) {
            return Optional.empty();
        }
        String norm = currencyId.trim().toLowerCase(Locale.ROOT);
        for (CurrencyExchangeProvider provider : providers()) {
            if (provider.currencyId().trim().toLowerCase(Locale.ROOT).equals(norm)) {
                return Optional.of(provider);
            }
        }
        return Optional.empty();
    }

    /**
     * Quotes converting {@code foreignAmount} units of {@code currencyId} into {@code UC}.
     *
     * @param currencyId external currency identifier
     * @param foreignAmount amount of external currency ({@code > 0})
     * @return exchange quote (unsupported if no provider exists or amount {@code <= 0})
     */
    public CurrencyExchangeProvider.ExchangeQuote quoteToUc(String currencyId, long foreignAmount) {
        if (foreignAmount <= 0L) {
            return CurrencyExchangeProvider.ExchangeQuote.unsupported(
                    currencyId, foreignAmount, "status.mnera.exchange.invalid_amount");
        }
        return findForCurrency(currencyId)
                .map(p -> p.quoteToUc(foreignAmount))
                .orElseGet(() -> CurrencyExchangeProvider.ExchangeQuote.unsupported(
                        currencyId, foreignAmount, "status.mnera.exchange.unknown_currency"));
    }

    /**
     * Quotes converting {@code ucAmount} units of {@code UC} into {@code currencyId}.
     *
     * @param currencyId external currency identifier
     * @param ucAmount amount of UC ({@code > 0})
     * @return exchange quote (unsupported if no provider exists or amount {@code <= 0})
     */
    public CurrencyExchangeProvider.ExchangeQuote quoteFromUc(String currencyId, long ucAmount) {
        if (ucAmount <= 0L) {
            return CurrencyExchangeProvider.ExchangeQuote.unsupported(
                    currencyId, ucAmount, "status.mnera.exchange.invalid_amount");
        }
        return findForCurrency(currencyId)
                .map(p -> p.quoteFromUc(ucAmount))
                .orElseGet(() -> CurrencyExchangeProvider.ExchangeQuote.unsupported(
                        currencyId, ucAmount, "status.mnera.exchange.unknown_currency"));
    }

    /**
     * Returns all registered providers in deterministic priority order.
     *
     * @return unmodifiable list of providers
     */
    public synchronized List<CurrencyExchangeProvider> allProviders() {
        return Collections.unmodifiableList(new ArrayList<>(providers()));
    }

    /** Clears all registered exchange providers (for test isolation). */
    public synchronized void clear() {
        providers().clear();
    }

    private static String normalize(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private List<CurrencyExchangeProvider> providers() {
        return this == GLOBAL ? RegistrationBatch.view(this, providers) : providers;
    }
}
