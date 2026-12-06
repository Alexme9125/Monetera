package com.monetera.mnera.api.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable atomic multi-leg accounting transaction validated and committed by {@link LedgerService}.
 *
 * @param transactionId unique transaction ID (auto-generated UUID if blank)
 * @param flowKind monetary conservation classification ({@link MonetaryFlowKind})
 * @param legs non-empty list of signed accounting legs
 * @param timestamp world tick or epoch millis
 * @param reason human-readable/audit reason
 * @param metadata optional read-only audit metadata
 */
public record LedgerTransaction(
        String transactionId,
        MonetaryFlowKind flowKind,
        List<LedgerLeg> legs,
        long timestamp,
        String reason,
        Map<String, Object> metadata) {

    /** Validates and defensively copies transaction fields. */
    public LedgerTransaction {
        transactionId = (transactionId == null || transactionId.isBlank())
                ? "tx_" + UUID.randomUUID()
                : transactionId.trim();
        Objects.requireNonNull(flowKind, "flowKind must not be null");
        if (legs == null || legs.isEmpty()) {
            throw new IllegalArgumentException("LedgerTransaction must contain at least one leg");
        }
        for (LedgerLeg leg : legs) {
            Objects.requireNonNull(leg, "LedgerLeg must not be null");
        }
        legs = Collections.unmodifiableList(new ArrayList<>(legs));
        reason = reason == null ? "" : reason;
        metadata = (metadata == null || metadata.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /**
     * Creates a multi-leg zero-sum {@link MonetaryFlowKind#TRANSFER} transaction.
     *
     * @param transactionId optional transaction ID (nullable to auto-generate)
     * @param legs debit and credit legs whose sum must equal {@code 0}
     * @param timestamp world tick
     * @param reason audit reason
     * @return transfer transaction
     */
    public static LedgerTransaction transfer(
            String transactionId, List<LedgerLeg> legs, long timestamp, String reason) {
        return new LedgerTransaction(transactionId, MonetaryFlowKind.TRANSFER, legs, timestamp, reason, Map.of());
    }

    /**
     * Creates a simple two-leg {@link MonetaryFlowKind#TRANSFER} between {@code from} and {@code to}.
     *
     * @param transactionId optional transaction ID
     * @param from source account
     * @param to destination account
     * @param amountUc positive UC amount
     * @param kind transaction kind
     * @param timestamp world tick
     * @param reason audit reason
     * @return two-leg transfer transaction
     */
    public static LedgerTransaction simpleTransfer(
            String transactionId,
            AccountId from,
            AccountId to,
            long amountUc,
            TransactionKind kind,
            long timestamp,
            String reason) {
        TransactionKind effectiveKind = kind == null ? TransactionKind.TRANSFER_OUT : kind;
        TransactionKind creditKind = effectiveKind.equals(TransactionKind.TRANSFER_OUT)
                ? TransactionKind.TRANSFER_IN
                : effectiveKind;
        return transfer(
                transactionId,
                List.of(
                        LedgerLeg.debit(from, amountUc, effectiveKind, to.canonicalString(), reason),
                        LedgerLeg.credit(to, amountUc, creditKind, from.canonicalString(), reason)),
                timestamp,
                reason);
    }

    /**
     * Creates a single-leg {@link MonetaryFlowKind#ISSUANCE} transaction creating new UC into {@code target}.
     *
     * @param transactionId optional transaction ID
     * @param target credited account
     * @param amountUc positive UC issued
     * @param kind issuance kind (e.g. {@link TransactionKind#LOAN_DISBURSE})
     * @param timestamp world tick
     * @param reason audit reason
     * @return issuance transaction
     */
    public static LedgerTransaction issuance(
            String transactionId,
            AccountId target,
            long amountUc,
            TransactionKind kind,
            long timestamp,
            String reason) {
        return new LedgerTransaction(
                transactionId,
                MonetaryFlowKind.ISSUANCE,
                List.of(LedgerLeg.credit(target, amountUc, kind, "Monetary Issuance", reason)),
                timestamp,
                reason,
                Map.of());
    }

    /**
     * Creates a multi-leg {@link MonetaryFlowKind#ISSUANCE} transaction (all legs must be positive).
     *
     * @param transactionId optional transaction ID
     * @param legs positive credit legs
     * @param timestamp world tick
     * @param reason audit reason
     * @return issuance transaction
     */
    public static LedgerTransaction issuance(
            String transactionId, List<LedgerLeg> legs, long timestamp, String reason) {
        return new LedgerTransaction(transactionId, MonetaryFlowKind.ISSUANCE, legs, timestamp, reason, Map.of());
    }

    /**
     * Creates a single-leg {@link MonetaryFlowKind#SINK} transaction burning UC from {@code source}.
     *
     * @param transactionId optional transaction ID
     * @param source debited account
     * @param amountUc positive UC destroyed
     * @param kind sink kind (e.g. {@link TransactionKind#LOAN_REPAY})
     * @param timestamp world tick
     * @param reason audit reason
     * @return sink transaction
     */
    public static LedgerTransaction sink(
            String transactionId,
            AccountId source,
            long amountUc,
            TransactionKind kind,
            long timestamp,
            String reason) {
        return new LedgerTransaction(
                transactionId,
                MonetaryFlowKind.SINK,
                List.of(LedgerLeg.debit(source, amountUc, kind, "Monetary Sink", reason)),
                timestamp,
                reason,
                Map.of());
    }

    /**
     * Creates a multi-leg {@link MonetaryFlowKind#SINK} transaction (all legs must be negative).
     *
     * @param transactionId optional transaction ID
     * @param legs negative debit legs
     * @param timestamp world tick
     * @param reason audit reason
     * @return sink transaction
     */
    public static LedgerTransaction sink(
            String transactionId, List<LedgerLeg> legs, long timestamp, String reason) {
        return new LedgerTransaction(transactionId, MonetaryFlowKind.SINK, legs, timestamp, reason, Map.of());
    }

    /**
     * Computes the exact algebraic sum of all leg deltas (throwing on 64-bit overflow).
     *
     * @return algebraic sum of {@link LedgerLeg#deltaUc()}
     */
    public long sumOfLegs() {
        long sum = 0L;
        for (LedgerLeg leg : legs) {
            sum = Math.addExact(sum, leg.deltaUc());
        }
        return sum;
    }

    /**
     * Returns a copy with additional legs appended (e.g. tax or fee split legs injected during Pre events).
     *
     * @param extraLegs legs to append
     * @return new transaction with combined legs
     */
    public LedgerTransaction withAddedLegs(List<LedgerLeg> extraLegs) {
        if (extraLegs == null || extraLegs.isEmpty()) {
            return this;
        }
        List<LedgerLeg> combined = new ArrayList<>(legs.size() + extraLegs.size());
        combined.addAll(legs);
        combined.addAll(extraLegs);
        return new LedgerTransaction(transactionId, flowKind, combined, timestamp, reason, metadata);
    }
}
