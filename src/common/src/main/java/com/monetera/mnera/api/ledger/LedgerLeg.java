package com.monetera.mnera.api.ledger;

import java.util.Objects;

/**
 * Single signed accounting entry belonging to a {@link LedgerTransaction}.
 *
 * @param accountId affected account identifier
 * @param deltaUc signed balance change in UC ({@code > 0} credit, {@code < 0} debit; must be non-zero)
 * @param kind open transaction kind identifier
 * @param counterparty human-readable counterparty label (normalized to {@code ""})
 * @param memo optional descriptive memo (normalized to {@code ""})
 */
public record LedgerLeg(
        AccountId accountId,
        long deltaUc,
        TransactionKind kind,
        String counterparty,
        String memo) {

    /** Validates leg invariants. */
    public LedgerLeg {
        Objects.requireNonNull(accountId, "accountId must not be null");
        if (deltaUc == 0L) {
            throw new IllegalArgumentException("LedgerLeg deltaUc must be non-zero");
        }
        kind = kind == null ? TransactionKind.SYSTEM_ADJUST : kind;
        counterparty = counterparty == null ? "" : counterparty;
        memo = memo == null ? "" : memo;
    }

    /**
     * Creates a positive credit leg ({@code +amountUc}).
     *
     * @param accountId credited account
     * @param amountUc positive UC amount ({@code > 0})
     * @param kind transaction kind
     * @param counterparty counterparty label
     * @param memo optional memo
     * @return credit leg
     */
    public static LedgerLeg credit(
            AccountId accountId, long amountUc, TransactionKind kind, String counterparty, String memo) {
        if (amountUc <= 0L) {
            throw new IllegalArgumentException("Credit amountUc must be > 0, got " + amountUc);
        }
        return new LedgerLeg(accountId, amountUc, kind, counterparty, memo);
    }

    /**
     * Creates a negative debit leg ({@code -amountUc}).
     *
     * @param accountId debited account
     * @param amountUc positive UC amount to debit ({@code > 0})
     * @param kind transaction kind
     * @param counterparty counterparty label
     * @param memo optional memo
     * @return debit leg
     */
    public static LedgerLeg debit(
            AccountId accountId, long amountUc, TransactionKind kind, String counterparty, String memo) {
        if (amountUc <= 0L) {
            throw new IllegalArgumentException("Debit amountUc must be > 0, got " + amountUc);
        }
        return new LedgerLeg(accountId, Math.negateExact(amountUc), kind, counterparty, memo);
    }
}
