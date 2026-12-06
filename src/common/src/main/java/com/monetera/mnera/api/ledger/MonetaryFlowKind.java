package com.monetera.mnera.api.ledger;

/**
 * Conservation classification required for every monetary operation executed through
 * {@link LedgerService}.
 *
 * <p>Explicitly categorizing every money movement guarantees zero drift in global active money
 * supply {@code M} tracked by {@link com.monetera.mnera.core.MacroEconomyEngine}.
 */
public enum MonetaryFlowKind {
    /**
     * Net creation of new Universal Currency ({@code UC}) into circulation (e.g. minting,
     * credit loan disbursement, municipal stipend, or external currency exchange-in).
     * Every leg must carry a positive credit; global {@code M} increases by the exact sum.
     */
    ISSUANCE,

    /**
     * Closed redistribution of existing {@code UC} between accounts (e.g. payments, trade
     * settlements, taxes, fees, escrow locking/release, dividends).
     * The sum of all legs MUST strictly equal {@code 0}; global {@code M} is invariant.
     */
    TRANSFER,

    /**
     * Net destruction of {@code UC} removed from circulation (e.g. village level-up capital
     * expenditure, municipal upkeep, loan principal repayment, external currency redemption).
     * Every leg must carry a negative debit; global {@code M} decreases by the exact sum.
     */
    SINK
}
