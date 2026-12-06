package com.monetera.mnera.api.currency;

/**
 * SPI enabling third-party economy or currency mods to provide bidirectional exchange rates
 * and optional spread/fees between an external currency unit and Monetera's Universal Currency
 * ({@code UC}).
 *
 * <p>Conversion settlements executed through {@link com.monetera.mnera.api.ledger.LedgerService}
 * automatically maintain global {@code UC} money-supply conservation ({@code ISSUANCE} when
 * converting external currency into {@code UC}, {@code SINK} when redeeming {@code UC} into
 * external currency).
 */
public interface CurrencyExchangeProvider {

    /**
     * Result of quoting a foreign currency conversion to or from {@code UC}.
     *
     * @param currencyId external currency identifier
     * @param inputAmount positive input units
     * @param outputAmount resulting output units after fees ({@code >= 0})
     * @param feeUc fee charged in UC ({@code >= 0})
     * @param effectiveRate effective output-per-input exchange rate
     * @param supported whether this conversion direction and amount is supported
     * @param reasonKey optional localization key when {@code supported == false}
     */
    record ExchangeQuote(
            String currencyId,
            long inputAmount,
            long outputAmount,
            long feeUc,
            double effectiveRate,
            boolean supported,
            String reasonKey) {

        /**
         * Creates an unsupported quote with a diagnostic reason key.
         *
         * @param currencyId external currency ID
         * @param inputAmount requested input amount
         * @param reasonKey localization key explaining refusal
         * @return unsupported quote
         */
        public static ExchangeQuote unsupported(String currencyId, long inputAmount, String reasonKey) {
            return new ExchangeQuote(
                    currencyId == null ? "" : currencyId,
                    Math.max(0L, inputAmount),
                    0L,
                    0L,
                    0.0,
                    false,
                    reasonKey == null ? "status.mnera.exchange.unsupported" : reasonKey);
        }
    }

    /**
     * Unique provider identifier (e.g. {@code "numismatics_bridge"}).
     *
     * @return non-blank provider ID
     */
    String providerId();

    /**
     * Ordering priority (lower runs first when multiple providers handle the same currency).
     *
     * @return priority value (default {@code 0})
     */
    default int priority() {
        return 0;
    }

    /**
     * External currency identifier handled by this provider (e.g. {@code "numismatics:cog"}).
     *
     * @return normalized currency identifier
     */
    String currencyId();

    /**
     * Quotes converting {@code foreignAmount} units of {@link #currencyId()} into {@code UC}.
     *
     * @param foreignAmount positive external currency amount
     * @return exchange quote
     */
    ExchangeQuote quoteToUc(long foreignAmount);

    /**
     * Quotes converting {@code ucAmount} units of {@code UC} into {@link #currencyId()}.
     *
     * @param ucAmount positive UC amount
     * @return exchange quote
     */
    ExchangeQuote quoteFromUc(long ucAmount);
}
