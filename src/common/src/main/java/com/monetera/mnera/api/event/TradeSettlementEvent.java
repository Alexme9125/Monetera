package com.monetera.mnera.api.event;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerLeg;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.village.OrderSide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Two-phase domain events fired whenever a village trade order settles.
 */
public final class TradeSettlementEvent {

    private TradeSettlementEvent() {
    }

    /**
     * Mutable, cancellable pre-settlement event allowing extensions to block trades, override
     * unit price (e.g. commercial discounts or tariffs), or attach tax/commission split legs.
     */
    public static final class Pre extends CancellableEconomyEvent {
        private final UUID villageId;
        private final String orderId;
        private final OrderSide side;
        private final String itemId;
        private int quantity;
        private long unitPriceUc;
        private final AccountId counterpartyAccount;
        private final List<LedgerLeg> extraLegs = new ArrayList<>();

        /**
         * Creates a pre-settlement event.
         *
         * @param villageId village UUID
         * @param orderId order ID
         * @param side canonical {@link OrderSide}
         * @param itemId traded item registry ID
         * @param quantity planned execution quantity ({@code >= 1})
         * @param unitPriceUc planned unit price in UC ({@code >= 1})
         * @param counterpartyAccount optional player/company settlement account (nullable)
         * @param timestamp world tick
         */
        public Pre(
                UUID villageId,
                String orderId,
                OrderSide side,
                String itemId,
                int quantity,
                long unitPriceUc,
                AccountId counterpartyAccount,
                long timestamp) {
            super(timestamp);
            this.villageId = Objects.requireNonNull(villageId, "villageId");
            this.orderId = orderId == null ? "" : orderId;
            this.side = Objects.requireNonNull(side, "side");
            this.itemId = itemId == null ? "" : itemId;
            this.quantity = Math.max(1, quantity);
            this.unitPriceUc = Math.max(1L, unitPriceUc);
            this.counterpartyAccount = counterpartyAccount;
        }

        /** @return village UUID */
        public UUID villageId() {
            return villageId;
        }

        /** @return active trade order ID */
        public String orderId() {
            return orderId;
        }

        /** @return canonical order side */
        public OrderSide side() {
            return side;
        }

        /** @return traded item ID */
        public String itemId() {
            return itemId;
        }

        /** @return planned trade quantity */
        public int quantity() {
            return quantity;
        }

        /**
         * Caps or adjusts planned trade quantity (clamped to {@code >= 1}).
         *
         * @param quantity adjusted quantity
         */
        public void setQuantity(int quantity) {
            this.quantity = Math.max(1, quantity);
        }

        /** @return effective unit price in UC */
        public long unitPriceUc() {
            return unitPriceUc;
        }

        /**
         * Overrides the settlement unit price in UC (clamped to {@code >= 1}).
         *
         * @param unitPriceUc adjusted unit price in UC
         */
        public void setUnitPriceUc(long unitPriceUc) {
            this.unitPriceUc = Math.max(1L, unitPriceUc);
        }

        /** @return effective gross currency value ({@code quantity * unitPriceUc}) */
        public long totalCurrencyUc() {
            return Math.multiplyExact(unitPriceUc, (long) quantity);
        }

        /** @return optional player or company counterparty account */
        public AccountId counterpartyAccount() {
            return counterpartyAccount;
        }

        /**
         * Attaches an auxiliary accounting leg (e.g. brokerage commission, customs tax, or freight fee).
         *
         * @param leg accounting leg
         */
        public void addExtraLeg(LedgerLeg leg) {
            extraLegs.add(Objects.requireNonNull(leg, "leg must not be null"));
        }

        /**
         * Convenience helper appending a zero-sum tax/commission split leg pair.
         *
         * @param payer payer account
         * @param collector collector account
         * @param amountUc positive UC amount
         * @param kind transaction kind
         * @param memo note
         */
        public void addSplitFee(
                AccountId payer, AccountId collector, long amountUc, TransactionKind kind, String memo) {
            TransactionKind k = kind == null ? TransactionKind.TAX : kind;
            addExtraLeg(LedgerLeg.debit(payer, amountUc, k, collector.canonicalString(), memo));
            addExtraLeg(LedgerLeg.credit(collector, amountUc, k, payer.canonicalString(), memo));
        }

        /** @return unmodifiable list of auxiliary split legs attached by listeners */
        public List<LedgerLeg> extraLegs() {
            return Collections.unmodifiableList(extraLegs);
        }
    }

    /**
     * Read-only audit event fired after a village trade order has executed.
     *
     * @param villageId village UUID
     * @param orderId order ID
     * @param side canonical order side
     * @param itemId traded item ID
     * @param executedQty quantity actually traded
     * @param unitPriceUc effective unit price in UC
     * @param totalCurrencyUc total currency exchanged in UC
     * @param extraLegs auxiliary tax/fee legs attached during Pre phase
     * @param counterpartyAccount optional player/company account
     * @param timestamp world tick
     */
    public record Post(
            UUID villageId,
            String orderId,
            OrderSide side,
            String itemId,
            int executedQty,
            long unitPriceUc,
            long totalCurrencyUc,
            List<LedgerLeg> extraLegs,
            AccountId counterpartyAccount,
            long timestamp) implements EconomyEvent {
        public Post {
            extraLegs = extraLegs == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(extraLegs));
        }
    }
}
