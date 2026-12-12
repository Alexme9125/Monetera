package com.monetera.mnera.api.ledger;

import com.monetera.mnera.api.event.BankTransactionEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.MacroEconomyEngine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Strong-conservation accounting engine governing all multi-leg monetary operations across
 * personal, company, village, and custom external accounts ({@code escrow}, {@code insurance},
 * {@code treasury}, {@code exchange}, etc.).
 *
 * <p>Conservation guarantees enforced atomically on every {@link #execute(LedgerTransaction)} call:
 * <ul>
 *   <li>{@link MonetaryFlowKind#TRANSFER}: exact algebraic sum of all legs MUST equal {@code 0};
 *       global money supply {@code M} is strictly invariant.</li>
 *   <li>{@link MonetaryFlowKind#ISSUANCE}: every leg MUST be positive ({@code > 0}); credits
 *       accounts atomically and synchronizes {@link MacroEconomyEngine#recordExternalIssuance}.</li>
 *   <li>{@link MonetaryFlowKind#SINK}: every leg MUST be negative ({@code < 0}); debits accounts
 *       atomically and synchronizes {@link MacroEconomyEngine#recordExternalSink}.</li>
 * </ul>
 *
 * <p>Solvency, account existence, and 64-bit overflow bounds are validated across aggregated
 * per-account net deltas BEFORE any single balance is mutated, making failures 100% side-effect-free.
 */
public final class LedgerService {

    private final BankAccountManager bank;
    private final MacroEconomyEngine economy;
    private final VillageAccountAdapter villageAdapter;
    private final AccountScopeRegistry scopeRegistry;
    private final EconomyEventBus eventBus;

    /**
     * Creates a ledger service wired to live bank and macro-economy engines with optional village
     * account support and default global registries.
     *
     * @param bank bank account manager
     * @param economy macro-economy engine
     * @param villageAdapter optional village balance adapter (nullable if no village legs are used)
     */
    public LedgerService(
            BankAccountManager bank,
            MacroEconomyEngine economy,
            VillageAccountAdapter villageAdapter) {
        this(bank, economy, villageAdapter, AccountScopeRegistry.global(), EconomyEventBus.global());
    }

    /**
     * Creates a ledger service with explicit isolated registries (ideal for unit testing).
     *
     * @param bank bank account manager
     * @param economy macro-economy engine
     * @param villageAdapter optional village adapter (nullable)
     * @param scopeRegistry account scope registry (defaults to {@link AccountScopeRegistry#global()})
     * @param eventBus event bus (defaults to {@link EconomyEventBus#global()})
     */
    public LedgerService(
            BankAccountManager bank,
            MacroEconomyEngine economy,
            VillageAccountAdapter villageAdapter,
            AccountScopeRegistry scopeRegistry,
            EconomyEventBus eventBus) {
        this.bank = Objects.requireNonNull(bank, "bank must not be null");
        this.economy = Objects.requireNonNull(economy, "economy must not be null");
        this.villageAdapter = villageAdapter;
        this.scopeRegistry = scopeRegistry == null ? AccountScopeRegistry.global() : scopeRegistry;
        this.eventBus = eventBus == null ? EconomyEventBus.global() : eventBus;
    }

    /**
     * Executes a {@link LedgerTransaction} atomically with strict monetary conservation,
     * pre-commit solvency/overflow validation, two-phase {@link BankTransactionEvent} dispatch,
     * and automatic {@link MacroEconomyEngine} synchronization.
     *
     * @param transaction transaction to commit
     * @return immutable {@link LedgerReceipt}
     */
    public synchronized LedgerReceipt execute(LedgerTransaction transaction) {
        return executeExact(transaction, null);
    }

    /**
     * Commits a quoted exchange only after all bank checks succeed. When present, the
     * server-thread gate accepts the goods exactly once or returns false without mutation.
     * A changed amount or additional fee requires a new quote.
     */
    public synchronized LedgerReceipt executeExact(LedgerTransaction transaction,
            java.util.function.BooleanSupplier acceptGoods) {
        if (transaction == null) {
            return LedgerReceipt.fail("status.mnera.ledger.invalid_transaction", null);
        }

        // Phase 1: Dispatch BankTransactionEvent.Pre (allows cancellation or extra tax/fee legs)
        LedgerTransaction effectiveTx = transaction;
        if (eventBus.hasListeners(BankTransactionEvent.Pre.class)) {
            LedgerLeg firstLeg = transaction.legs().get(0);
            AccountId counterparty = transaction.legs().size() > 1 ? transaction.legs().get(1).accountId() : null;
            long grossAmount = computeGrossAmount(transaction.legs());
            BankTransactionEvent.Pre pre = eventBus.post(new BankTransactionEvent.Pre(
                    transaction.transactionId(),
                    transaction.flowKind(),
                    firstLeg.kind(),
                    firstLeg.accountId(),
                    counterparty,
                    grossAmount,
                    transaction.legs(),
                    transaction.reason(),
                    transaction.timestamp()));
            if (pre.isCancelled()) {
                return LedgerReceipt.fail(pre.cancelReason(), transaction);
            }
            if (acceptGoods != null && (pre.amountUc() != grossAmount || !pre.extraLegs().isEmpty())) {
                return LedgerReceipt.fail("status.mnera.basket.changed", transaction);
            }
            if (!pre.extraLegs().isEmpty()) {
                effectiveTx = transaction.withAddedLegs(pre.extraLegs());
            }
        }

        // Phase 2: Enforce monetary flow conservation invariants
        List<LedgerLeg> legs = effectiveTx.legs();
        long legSum;
        try {
            legSum = effectiveTx.sumOfLegs();
        } catch (ArithmeticException ex) {
            return LedgerReceipt.fail("status.mnera.ledger.overflow", effectiveTx);
        }

        switch (effectiveTx.flowKind()) {
            case TRANSFER -> {
                if (legSum != 0L) {
                    return LedgerReceipt.fail("status.mnera.ledger.unbalanced_transfer", effectiveTx);
                }
            }
            case ISSUANCE -> {
                for (LedgerLeg leg : legs) {
                    if (leg.deltaUc() <= 0L) {
                        return LedgerReceipt.fail("status.mnera.ledger.invalid_issuance_leg", effectiveTx);
                    }
                }
                if (legSum <= 0L) {
                    return LedgerReceipt.fail("status.mnera.ledger.invalid_issuance_leg", effectiveTx);
                }
            }
            case SINK -> {
                for (LedgerLeg leg : legs) {
                    if (leg.deltaUc() >= 0L) {
                        return LedgerReceipt.fail("status.mnera.ledger.invalid_sink_leg", effectiveTx);
                    }
                }
                if (legSum >= 0L) {
                    return LedgerReceipt.fail("status.mnera.ledger.invalid_sink_leg", effectiveTx);
                }
            }
        }

        // Phase 3: Aggregate per-account net deltas and validate existence, solvency, and overflow
        Map<AccountId, Long> netDeltas = new LinkedHashMap<>();
        long bankNetDelta = 0L;
        long villageNetDelta = 0L;
        try {
            for (LedgerLeg leg : legs) {
                netDeltas.merge(leg.accountId(), leg.deltaUc(), Math::addExact);
                if (leg.accountId().isVillage()) {
                    villageNetDelta = Math.addExact(villageNetDelta, leg.deltaUc());
                } else {
                    bankNetDelta = Math.addExact(bankNetDelta, leg.deltaUc());
                }
            }
        } catch (ArithmeticException ex) {
            return LedgerReceipt.fail("status.mnera.ledger.overflow", effectiveTx);
        }

        for (Map.Entry<AccountId, Long> entry : netDeltas.entrySet()) {
            AccountId accId = entry.getKey();
            long delta = entry.getValue();
            if (accId.isVillage()) {
                Optional<UUID> vid = accId.keyAsUuid();
                if (villageAdapter == null || vid.isEmpty() || !villageAdapter.exists(vid.get())) {
                    return LedgerReceipt.fail("status.mnera.ledger.account_not_found", effectiveTx);
                }
                long current = villageAdapter.getBalance(vid.get());
                if (delta < 0L && current < Math.negateExact(delta)) {
                    return LedgerReceipt.fail("status.mnera.atm.insufficient_balance", effectiveTx);
                }
                if (delta > 0L && Long.MAX_VALUE - current < delta) {
                    return LedgerReceipt.fail("status.mnera.ledger.overflow", effectiveTx);
                }
            } else {
                if (!bank.accountExists(accId)) {
                    boolean canAutoCreate = accId.isCustomScope()
                            && delta > 0L
                            && scopeRegistry.get(accId.scope())
                                    .map(AccountScopeRegistry.AccountScopeSpec::autoCreateOnCredit)
                                    .orElse(true);
                    if (!canAutoCreate) {
                        return LedgerReceipt.fail("status.mnera.ledger.account_not_found", effectiveTx);
                    }
                } else {
                    long current = bank.getBalance(accId);
                    if (delta < -current) {
                        return LedgerReceipt.fail("status.mnera.atm.insufficient_balance", effectiveTx);
                    }
                    // Validate the wage payer after extensions have added any taxes or fees.
                    if (delta < 0L && TransactionKind.VILLAGE_WAGES.equals(legs.get(0).kind())
                            && legs.get(0).accountId().equals(accId)
                            && current + delta < bank.payrollReserve(accId).amount()) {
                        return LedgerReceipt.fail("status.mnera.industry.reserve", effectiveTx);
                    }
                    if (delta > 0L && Long.MAX_VALUE - current < delta) {
                        return LedgerReceipt.fail("status.mnera.ledger.overflow", effectiveTx);
                    }
                }
            }
        }

        if (acceptGoods != null && !acceptGoods.getAsBoolean()) {
            return LedgerReceipt.fail("status.mnera.basket.changed", transaction);
        }

        // Phase 4: Commit all balance mutations atomically
        for (Map.Entry<AccountId, Long> entry : netDeltas.entrySet()) {
            AccountId accId = entry.getKey();
            if (accId.isCustomScope() && !bank.accountExists(accId)) {
                bank.getOrCreateCustomAccount(accId, accId.canonicalString());
            }
        }

        Map<AccountId, Long> resultingBalances = new LinkedHashMap<>(netDeltas.size());
        for (LedgerLeg leg : legs) {
            AccountId accId = leg.accountId();
            if (accId.isVillage()) {
                UUID vid = accId.keyAsUuid().orElseThrow();
                villageAdapter.adjustBalance(vid, leg.deltaUc());
                resultingBalances.put(accId, villageAdapter.getBalance(vid));
            } else {
                long nextBal = bank.applyLedgerDeltaInternal(
                        accId,
                        leg.deltaUc(),
                        leg.kind(),
                        effectiveTx.timestamp(),
                        leg.counterparty(),
                        leg.memo());
                resultingBalances.put(accId, nextBal);
            }
        }

        // Phase 5: Synchronize MacroEconomyEngine so M stays 100% conserved
        long moneySupplyDelta = 0L;
        switch (effectiveTx.flowKind()) {
            case TRANSFER -> {
                if (bankNetDelta != 0L || villageNetDelta != 0L) {
                    economy.recordInternalTransferRebalance(bankNetDelta, villageNetDelta);
                }
            }
            case ISSUANCE -> {
                moneySupplyDelta = legSum;
                economy.recordExternalIssuance(legSum, bankNetDelta, villageNetDelta, effectiveTx.reason());
            }
            case SINK -> {
                long burned = Math.negateExact(legSum);
                moneySupplyDelta = legSum;
                economy.recordExternalSink(
                        burned,
                        Math.negateExact(bankNetDelta),
                        Math.negateExact(villageNetDelta),
                        effectiveTx.reason());
            }
        }

        // Phase 6: Dispatch read-only BankTransactionEvent.Post audit
        if (eventBus.hasListeners(BankTransactionEvent.Post.class)) {
            eventBus.post(new BankTransactionEvent.Post(
                    effectiveTx.transactionId(),
                    effectiveTx.flowKind(),
                    legs.get(0).kind(),
                    legs,
                    moneySupplyDelta,
                    effectiveTx.reason(),
                    effectiveTx.timestamp()));
        }

        return LedgerReceipt.ok(effectiveTx, Collections.unmodifiableMap(resultingBalances), moneySupplyDelta);
    }

    /**
     * Reads the current balance of any account ({@code personal}, {@code company}, {@code village},
     * or custom external scope).
     *
     * @param accountId account identifier
     * @return balance in UC ({@code 0L} if absent)
     */
    public synchronized long getBalance(AccountId accountId) {
        if (accountId == null) {
            return 0L;
        }
        if (accountId.isVillage()) {
            if (villageAdapter == null) {
                return 0L;
            }
            return accountId.keyAsUuid().map(villageAdapter::getBalance).orElse(0L);
        }
        return bank.getBalance(accountId);
    }

    /**
     * Computes the exact live total money supply across unbanked cash + all personal/company/custom
     * accounts + all village treasuries for conservation audits.
     *
     * @return live sum of {@code totalMintedNet + bank.getTotalCombinedBalance() + villageTotal}
     */
    public synchronized long computeLiveObservedMoneySupply() {
        long cash = economy.totalMintedNet();
        long bankTotal = bank.getTotalCombinedBalance();
        long villageTotal = villageAdapter != null ? villageAdapter.totalVillageBalance() : economy.villageBankTotal();
        return saturatedAdd(saturatedAdd(cash, bankTotal), villageTotal);
    }

    private static long computeGrossAmount(List<LedgerLeg> legs) {
        long pos = 0L;
        long neg = 0L;
        for (LedgerLeg leg : legs) {
            if (leg.deltaUc() > 0L) {
                pos = saturatedAdd(pos, leg.deltaUc());
            } else {
                neg = saturatedAdd(neg, Math.abs(leg.deltaUc()));
            }
        }
        return Math.max(pos, neg);
    }

    private static long saturatedAdd(long a, long b) {
        if (b <= 0L) {
            return Math.max(0L, a + b);
        }
        if (a <= 0L) {
            return b;
        }
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }
}
