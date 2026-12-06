package com.monetera.mnera.api.ledger;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable outcome of executing a {@link LedgerTransaction} via {@link LedgerService}.
 *
 * @param success {@code true} if all legs were validated and atomically committed
 * @param errorKey localized failure key when {@code success == false}, or {@code null} on success
 * @param executedTransaction final committed (or rejected) transaction including any Pre-event extra legs
 * @param resultingBalances resulting balances of every affected account after commit (empty on failure)
 * @param netMoneySupplyDelta exact net delta applied to global money supply {@code M} ({@code 0} for transfers)
 */
public record LedgerReceipt(
        boolean success,
        String errorKey,
        LedgerTransaction executedTransaction,
        Map<AccountId, Long> resultingBalances,
        long netMoneySupplyDelta) {

    /** Defensively freezes {@code resultingBalances}. */
    public LedgerReceipt {
        resultingBalances = resultingBalances == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(resultingBalances));
    }

    /**
     * Creates a successful receipt.
     *
     * @param tx executed transaction
     * @param balances resulting balances
     * @param netMoneySupplyDelta net change to global {@code M}
     * @return success receipt
     */
    public static LedgerReceipt ok(
            LedgerTransaction tx, Map<AccountId, Long> balances, long netMoneySupplyDelta) {
        return new LedgerReceipt(true, null, tx, balances, netMoneySupplyDelta);
    }

    /**
     * Creates a failed receipt (guaranteed zero mutation).
     *
     * @param errorKey localization error key
     * @param tx rejected transaction
     * @return failure receipt
     */
    public static LedgerReceipt fail(String errorKey, LedgerTransaction tx) {
        return new LedgerReceipt(
                false,
                errorKey == null || errorKey.isBlank() ? "status.mnera.ledger.failed" : errorKey,
                tx,
                Collections.emptyMap(),
                0L);
    }
}
