package com.monetera.mnera.api.event;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerLeg;
import com.monetera.mnera.api.ledger.MonetaryFlowKind;
import com.monetera.mnera.api.ledger.TransactionKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Two-phase domain events fired on banking and {@link com.monetera.mnera.api.ledger.LedgerService}
 * accounting operations.
 */
public final class BankTransactionEvent {

    private BankTransactionEvent() {
    }

    /**
     * Mutable, cancellable pre-transaction event enabling compliance checks, fee/tax splitting
     * (via {@link #addExtraLeg(LedgerLeg)}), and amount adjustments prior to ledger commit.
     */
    public static final class Pre extends CancellableEconomyEvent {
        private final String transactionId;
        private final MonetaryFlowKind flowKind;
        private final TransactionKind transactionKind;
        private final AccountId primaryAccount;
        private final AccountId counterpartyAccount;
        private long amountUc;
        private final List<LedgerLeg> baseLegs;
        private final List<LedgerLeg> extraLegs = new ArrayList<>();
        private final String memo;

        /**
         * Creates a pre-transaction event.
         *
         * @param transactionId unique transaction identifier
         * @param flowKind monetary flow classification
         * @param transactionKind primary transaction kind
         * @param primaryAccount primary affected account
         * @param counterpartyAccount optional counterparty account
         * @param amountUc gross transaction amount in UC
         * @param baseLegs initial accounting legs
         * @param memo optional memo
         * @param timestamp world tick
         */
        public Pre(
                String transactionId,
                MonetaryFlowKind flowKind,
                TransactionKind transactionKind,
                AccountId primaryAccount,
                AccountId counterpartyAccount,
                long amountUc,
                List<LedgerLeg> baseLegs,
                String memo,
                long timestamp) {
            super(timestamp);
            this.transactionId = transactionId == null ? "" : transactionId;
            this.flowKind = Objects.requireNonNull(flowKind, "flowKind");
            this.transactionKind = transactionKind == null ? TransactionKind.SYSTEM_ADJUST : transactionKind;
            this.primaryAccount = primaryAccount;
            this.counterpartyAccount = counterpartyAccount;
            this.amountUc = Math.max(0L, amountUc);
            this.baseLegs = baseLegs == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(baseLegs));
            this.memo = memo == null ? "" : memo;
        }

        /** @return unique transaction ID */
        public String transactionId() {
            return transactionId;
        }

        /** @return monetary conservation kind */
        public MonetaryFlowKind flowKind() {
            return flowKind;
        }

        /** @return primary open transaction kind */
        public TransactionKind transactionKind() {
            return transactionKind;
        }

        /** @return primary affected account (nullable for purely multi-leg custom txs) */
        public AccountId primaryAccount() {
            return primaryAccount;
        }

        /** @return optional counterparty account */
        public AccountId counterpartyAccount() {
            return counterpartyAccount;
        }

        /** @return gross amount in UC */
        public long amountUc() {
            return amountUc;
        }

        /**
         * Adjusts {@code amountUc} (honored on direct single-amount banking operations).
         *
         * @param amountUc positive UC amount
         */
        public void setAmountUc(long amountUc) {
            if (amountUc <= 0L) {
                throw new IllegalArgumentException("amountUc must be > 0, got " + amountUc);
            }
            this.amountUc = amountUc;
        }

        /** @return unmodifiable view of initial accounting legs */
        public List<LedgerLeg> baseLegs() {
            return baseLegs;
        }

        /**
         * Appends an additional accounting leg (e.g. a balanced pair of tax/fee legs for
         * {@link MonetaryFlowKind#TRANSFER} transactions).
         *
         * @param leg extra accounting leg
         */
        public void addExtraLeg(LedgerLeg leg) {
            extraLegs.add(Objects.requireNonNull(leg, "leg must not be null"));
        }

        /**
         * Convenience helper adding a zero-sum fee/tax split pair: debits {@code payer} by
         * {@code feeUc} and credits {@code collector} by {@code feeUc}.
         *
         * @param payer account paying the fee/tax
         * @param collector treasury or fee-receiving account
         * @param feeUc positive UC fee amount
         * @param kind open transaction kind (e.g. {@link TransactionKind#TAX} or {@link TransactionKind#FEE})
         * @param memo descriptive note
         */
        public void addFeeSplit(
                AccountId payer, AccountId collector, long feeUc, TransactionKind kind, String memo) {
            TransactionKind k = kind == null ? TransactionKind.FEE : kind;
            addExtraLeg(LedgerLeg.debit(payer, feeUc, k, collector.canonicalString(), memo));
            addExtraLeg(LedgerLeg.credit(collector, feeUc, k, payer.canonicalString(), memo));
        }

        /** @return unmodifiable list of extra legs added by listeners */
        public List<LedgerLeg> extraLegs() {
            return Collections.unmodifiableList(extraLegs);
        }

        /** @return optional memo */
        public String memo() {
            return memo;
        }
    }

    /**
     * Read-only audit event fired after a banking or ledger transaction has committed.
     *
     * @param transactionId unique transaction identifier
     * @param flowKind monetary flow classification
     * @param transactionKind primary transaction kind
     * @param legs all committed accounting legs
     * @param netMoneySupplyDelta exact change in global {@code M} ({@code 0} for transfers)
     * @param memo transaction memo
     * @param timestamp world tick
     */
    public record Post(
            String transactionId,
            MonetaryFlowKind flowKind,
            TransactionKind transactionKind,
            List<LedgerLeg> legs,
            long netMoneySupplyDelta,
            String memo,
            long timestamp) implements EconomyEvent {
        public Post {
            legs = legs == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(legs));
            memo = memo == null ? "" : memo;
        }
    }
}
