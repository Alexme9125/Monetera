package com.monetera.mnera.api;

import com.monetera.mnera.api.event.BankTransactionEvent;
import com.monetera.mnera.api.event.CurrencyMintEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.event.MacroCycleEvent;
import com.monetera.mnera.api.event.PartnershipLifecycleEvent;
import com.monetera.mnera.api.event.TradeSettlementEvent;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerLeg;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.MonetaryFlowKind;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests Layer 2 strong monetary conservation ({@link LedgerService}), concurrent multi-leg
 * operations (taxes, loans, repayments, dividends, escrow, village payouts), two-phase
 * {@link EconomyEventBus} hooks, {@link CompanyPermissionPolicy} RBAC, custom account persistence,
 * and account/village persistent {@code extensions}.
 */
final class LedgerConservationAndEventsTest {

    @AfterEach
    void cleanup() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void strongConservationLedgerHoldsZeroMoneySupplyDriftUnderConcurrentLoad() throws Exception {
        BankAccountManager bank = new BankAccountManager();
        MacroEconomyEngine economy = new MacroEconomyEngine();
        EconomyEventBus bus = new EconomyEventBus();
        economy.setEventBus(bus);
        bank.setEventBus(bus);

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID charlie = UUID.randomUUID();
        bank.getOrCreatePersonal(alice, "Alice");
        bank.getOrCreatePersonal(bob, "Bob");
        bank.getOrCreatePersonal(charlie, "Charlie");
        BankAccountManager.CompanyAccount guild = bank.createCompany(alice, "Alice", "TradeCorp");
        assertTrue(bank.addCompanyMember(alice, guild.companyId(), bob, "Bob").success());

        UUID villageId = UUID.randomUUID();
        VillageRecord village = new VillageRecord(
                villageId, "minecraft:overworld", "Oakton", BlockPos3i.ZERO, BiomeStyle.PLAINS);
        village.setVillageBalance(50_000L);
        Map<UUID, VillageRecord> villages = new LinkedHashMap<>();
        villages.put(villageId, village);
        VillageAccountAdapter villageAdapter = VillageAccountAdapter.fromMap(villages);

        AccountId aliceAcc = AccountId.personal(alice);
        AccountId bobAcc = AccountId.personal(bob);
        AccountId charlieAcc = AccountId.personal(charlie);
        AccountId guildAcc = AccountId.company(guild.companyId());
        AccountId villageAcc = AccountId.village(villageId);
        AccountId treasuryAcc = AccountId.of(AccountId.SCOPE_TREASURY, "federal_tax");
        AccountId escrowAcc = AccountId.of(AccountId.SCOPE_ESCROW, "auction_001");
        AccountId insuranceAcc = AccountId.of(AccountId.SCOPE_INSURANCE, "deposit_pool");

        // Sync initial village balance into economy before starting
        economy.syncAccountTotals(bank.getTotalCombinedBalance(), villageAdapter.totalVillageBalance(), 1);

        LedgerService ledger = new LedgerService(
                bank, economy, villageAdapter, AccountScopeRegistry.global(), bus);

        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // 1. Seed initial capital via ISSUANCE (bank loan / credit creation)
        LedgerReceipt seedAlice = ledger.execute(LedgerTransaction.issuance(
                "loan_1", aliceAcc, 100_000L, TransactionKind.LOAN_DISBURSE, 10L, "startup_loan"));
        assertTrue(seedAlice.success());
        assertEquals(100_000L, seedAlice.netMoneySupplyDelta());

        LedgerReceipt seedGuild = ledger.execute(LedgerTransaction.issuance(
                "loan_2", guildAcc, 200_000L, TransactionKind.LOAN_DISBURSE, 11L, "guild_credit_line"));
        assertTrue(seedGuild.success());
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());
        assertEquals(350_000L, economy.totalMoneySupply());

        // 2. Reject unbalanced TRANSFER (zero mutation guarantee)
        LedgerReceipt unbalanced = ledger.execute(LedgerTransaction.transfer(
                "bad_tx",
                List.of(
                        LedgerLeg.debit(aliceAcc, 500L, TransactionKind.TRANSFER_OUT, "bob", "bad"),
                        LedgerLeg.credit(bobAcc, 600L, TransactionKind.TRANSFER_IN, "alice", "conjured")),
                12L, "unbalanced"));
        assertFalse(unbalanced.success());
        assertEquals("status.mnera.ledger.unbalanced_transfer", unbalanced.errorKey());
        assertEquals(100_000L, ledger.getBalance(aliceAcc));
        assertEquals(0L, ledger.getBalance(bobAcc));

        // 3. Reject overdraft atomically (zero partial debit)
        LedgerReceipt overdraft = ledger.execute(LedgerTransaction.simpleTransfer(
                "overdraft", aliceAcc, bobAcc, 500_000L, TransactionKind.TRANSFER_OUT, 13L, "too_much"));
        assertFalse(overdraft.success());
        assertEquals(100_000L, ledger.getBalance(aliceAcc));
        assertEquals(0L, ledger.getBalance(bobAcc));

        // 4. Concurrent mixed workload: taxes (multi-leg), loan issuance, loan repayment sink,
        //    dividends (1-to-3), escrow lock/release, village transfers, and periodic syncs!
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < 6; t++) {
                final int worker = t;
                tasks.add(() -> {
                    for (int i = 0; i < 40; i++) {
                        long ts = 100L + worker * 1000L + i;
                        switch (i % 6) {
                            case 0 -> {
                                LedgerReceipt r = ledger.execute(LedgerTransaction.transfer(
                                        null,
                                        List.of(
                                                LedgerLeg.debit(guildAcc, 100L, TransactionKind.DIVIDEND, "split", "payroll"),
                                                LedgerLeg.credit(bobAcc, 85L, TransactionKind.DIVIDEND, "guild", "net"),
                                                LedgerLeg.credit(treasuryAcc, 10L, TransactionKind.TAX, "guild", "tax"),
                                                LedgerLeg.credit(insuranceAcc, 5L, TransactionKind.FEE, "guild", "ins")),
                                        ts, "taxed_dividend"));
                                assertTrue(r.success());
                            }
                            case 1 -> {
                                LedgerReceipt r = ledger.execute(LedgerTransaction.issuance(
                                        null, charlieAcc, 200L, TransactionKind.LOAN_DISBURSE, ts, "micro_loan"));
                                assertTrue(r.success());
                            }
                            case 2 -> {
                                LedgerReceipt r = ledger.execute(LedgerTransaction.sink(
                                        null, charlieAcc, 120L, TransactionKind.LOAN_REPAY, ts, "loan_repay"));
                                assertTrue(r.success());
                            }
                            case 3 -> {
                                LedgerReceipt lock = ledger.execute(LedgerTransaction.simpleTransfer(
                                        null, aliceAcc, escrowAcc, 50L, TransactionKind.ESCROW_LOCK, ts, "lock"));
                                assertTrue(lock.success());
                                LedgerReceipt rel = ledger.execute(LedgerTransaction.simpleTransfer(
                                        null, escrowAcc, villageAcc, 50L, TransactionKind.ESCROW_RELEASE, ts, "release"));
                                assertTrue(rel.success());
                            }
                            case 4 -> {
                                LedgerReceipt r = ledger.execute(LedgerTransaction.simpleTransfer(
                                        null, villageAcc, guildAcc, 30L, TransactionKind.CONTRACT_SETTLE, ts, "settle"));
                                assertTrue(r.success());
                            }
                            case 5 -> {
                                synchronized (ledger) {
                                    economy.syncAccountTotals(
                                            bank.getTotalCombinedBalance(),
                                            villageAdapter.totalVillageBalance(),
                                            1);
                                    assertEquals(
                                            economy.totalMoneySupply(),
                                            ledger.computeLiveObservedMoneySupply(),
                                            "Zero money-supply drift invariant violated during concurrent load!");
                                }
                            }
                        }
                    }
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        // Final exact M conservation check
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());
        assertTrue(bank.getTotalCustomAccountsBalance() > 0L);
        assertEquals(
                bank.getBalance(treasuryAcc) + bank.getBalance(insuranceAcc) + bank.getBalance(escrowAcc),
                bank.getTotalCustomAccountsBalance());

        // Custom accounts persist & restore with exact balances and extensions
        bank.getCustomAccount(treasuryAcc).orElseThrow().putExtension("taxmod:rate", 0.10);
        String json = bank.toJson();
        BankAccountManager restored = BankAccountManager.fromJson(json);
        assertEquals(bank.getTotalCustomAccountsBalance(), restored.getTotalCustomAccountsBalance());
        assertEquals(bank.getTotalCombinedBalance(), restored.getTotalCombinedBalance());
        assertEquals(bank.getBalance(treasuryAcc), restored.getBalance(treasuryAcc));
        assertEquals(0.10, ((Number) restored.getCustomAccount(treasuryAcc).orElseThrow()
                .getExtension("taxmod:rate")).doubleValue(), 1e-9);
    }

    @Test
    void economyEventBusHandlesPreCancelPriceOverrideTaxSplitsAndPostAuditAcrossAllFiveEvents() {
        EconomyEventBus bus = new EconomyEventBus();
        BankAccountManager bank = new BankAccountManager();
        bank.setEventBus(bus);
        MacroEconomyEngine economy = new MacroEconomyEngine();
        economy.setEventBus(bus);

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        bank.getOrCreatePersonal(alice, "Alice");
        bank.getOrCreatePersonal(bob, "Bob");
        AccountId aliceAcc = AccountId.personal(alice);
        AccountId bobAcc = AccountId.personal(bob);
        AccountId taxAcc = AccountId.of(AccountId.SCOPE_TREASURY, "vat");

        LedgerService ledger = new LedgerService(bank, economy, null, AccountScopeRegistry.global(), bus);
        ledger.execute(LedgerTransaction.issuance("seed", aliceAcc, 10_000L, TransactionKind.DEPOSIT, 1L, "seed"));

        // 1. BankTransactionEvent.Pre priority ordering + tax fee split + Post audit
        List<String> order = new ArrayList<>();
        AtomicLong postDelta = new AtomicLong(-999L);
        AtomicInteger postLegs = new AtomicInteger();
        bus.subscribe(BankTransactionEvent.Pre.class, 10, e -> {
            order.add("first");
            if (e.flowKind() == MonetaryFlowKind.TRANSFER && e.amountUc() == 1_000L) {
                e.addFeeSplit(aliceAcc, taxAcc, 50L, TransactionKind.TAX, "5% VAT");
            }
        });
        bus.subscribe(BankTransactionEvent.Pre.class, 20, e -> order.add("second"));
        bus.subscribe(BankTransactionEvent.Post.class, 0, e -> {
            postDelta.set(e.netMoneySupplyDelta());
            postLegs.set(e.legs().size());
        });

        LedgerReceipt taxed = ledger.execute(LedgerTransaction.simpleTransfer(
                "tx_taxed", aliceAcc, bobAcc, 1_000L, TransactionKind.TRANSFER_OUT, 2L, "invoice"));
        assertTrue(taxed.success());
        assertEquals(List.of("first", "second"), order);
        assertEquals(8_950L, ledger.getBalance(aliceAcc));
        assertEquals(1_000L, ledger.getBalance(bobAcc));
        assertEquals(50L, ledger.getBalance(taxAcc));
        assertEquals(0L, postDelta.get());
        assertEquals(4, postLegs.get());
        assertEquals(economy.totalMoneySupply(), ledger.computeLiveObservedMoneySupply());

        // 2. CurrencyMintEvent Pre override & cancellation + Post audit
        AtomicLong mintedPost = new AtomicLong();
        EconomyEventBus.Subscription cancelMintSub = bus.subscribe(CurrencyMintEvent.Pre.class, 5, e -> {
            if ("mnera:blocked_coin".equals(e.mintedItemId())) {
                e.cancel("status.test.mint_blocked");
            } else {
                e.setFaceValueTotal(e.faceValueTotal() + 25L);
            }
        });
        bus.subscribe(CurrencyMintEvent.Post.class, 0, e -> mintedPost.set(e.faceValueTotal()));

        assertEquals(0L, economy.recordMinting(null, "mnera:blocked_coin", 1, 100L, false, alice, 3L));
        assertEquals(125L, economy.recordMinting(null, "mnera:coin_100", 1, 100L, false, alice, 4L));
        assertEquals(125L, mintedPost.get());
        cancelMintSub.unsubscribe();

        // 3. TradeSettlementEvent Pre price override & Post audit
        UUID villageId = UUID.randomUUID();
        VillageRecord village = new VillageRecord(
                villageId, "minecraft:overworld", "Riverbend", BlockPos3i.ZERO, BiomeStyle.PLAINS);
        village.setEventBus(bus);
        village.establishPartnership(alice, null, 20_000L);
        assertEquals(0, village.getStorage().insertExternalAtSlot(0, "minecraft:wheat", 20, null, 64, false));
        village.addOrder(new VillageTradeOrder(
                "ord_1", OrderSide.VILLAGE_BUYS, "minecraft:wheat", "wheat", "",
                20, 0, 10L, 0L, 99999L, false, false));

        AtomicLong settledPostTotal = new AtomicLong();
        bus.subscribe(TradeSettlementEvent.Pre.class, 10, e -> {
            e.setUnitPriceUc(15L); // +50% event price override
            e.setQuantity(5);
        });
        bus.subscribe(TradeSettlementEvent.Post.class, 0, e -> settledPostTotal.set(e.totalCurrencyUc()));

        VillageRecord.TradeExecutionResult tradeRes = village.executeBuyOrderFromInbound("ord_1", 10);
        assertTrue(tradeRes.success());
        assertEquals(5, tradeRes.executedQty());
        assertEquals(75L, tradeRes.totalCurrency());
        assertEquals(75L, settledPostTotal.get());

        // 4. PartnershipLifecycleEvent COMPANY_DISSOLVED delivers extensionsSnapshot before clearing
        BankAccountManager.CompanyAccount co = bank.createCompany(alice, "Alice", "ExtGuild");
        co.putExtension("guildmod:level", 7);
        Map<String, Object> capturedExt = new LinkedHashMap<>();
        bus.subscribe(PartnershipLifecycleEvent.Post.class, 0, e -> {
            if (e.phase() == PartnershipLifecycleEvent.Phase.COMPANY_DISSOLVED) {
                capturedExt.putAll(e.extensionsSnapshot());
            }
        });
        assertTrue(bank.leaveCompany(alice, co.companyId(), 10L).success());
        assertEquals(7, capturedExt.get("guildmod:level"));

        // VillageRecord extensions persistence round-trip
        village.putExtension("questmod:reputation", 99);
        String extJson = village.extensionsToJson();
        VillageRecord restoredVillage = new VillageRecord(
                villageId, "minecraft:overworld", "Riverbend", BlockPos3i.ZERO, BiomeStyle.PLAINS);
        restoredVillage.loadExtensionsFromJson(extJson);
        assertEquals(99, ((Number) restoredVillage.getExtension("questmod:reputation")).intValue());

        // 5. MacroCycleEvent Pre decay override & Post audit
        AtomicBoolean macroPostFired = new AtomicBoolean(false);
        bus.subscribe(MacroCycleEvent.Pre.class, 0, e -> e.setGoodsCirculationDecay(0.50));
        bus.subscribe(MacroCycleEvent.Post.class, 0, e -> macroPostFired.set(true));
        economy.recordTrade("minecraft:wheat", 100, 10L, true);
        economy.advanceDemandCycle(5000L);
        assertTrue(macroPostFired.get());
        assertEquals(500.0, economy.rollingGoodsCirculation(), 1e-6);
    }

    @Test
    void companyPermissionPolicyEnforcesCustomRbacAndSpendingLimits() {
        BankAccountManager bank = new BankAccountManager();
        UUID owner = UUID.randomUUID();
        UUID clerk = UUID.randomUUID();
        bank.getOrCreatePersonal(owner, "Owner");
        bank.getOrCreatePersonal(clerk, "Clerk");
        BankAccountManager.CompanyAccount company = bank.createCompany(owner, "Owner", "VaultCorp");
        assertTrue(bank.addCompanyMember(owner, company.companyId(), clerk, "Clerk").success());
        bank.creditAccount(
                BankAccountManager.AccountRef.company(company.companyId()),
                10_000L, BankAccountManager.TransactionType.DEPOSIT, 1L, "seed", "seed");

        // Switch clerk's active settlement account to company so withdraw() goes against company
        assertTrue(bank.setActiveCompany(clerk, company.companyId()).success());

        // Custom RBAC: non-owner members capped at 500 UC per withdrawal/transfer
        bank.setPermissionPolicy((co, actor, action, amountUc) -> {
            if (co.ownerUuid().equals(actor)) {
                return CompanyPermissionPolicy.PermissionDecision.ALLOW;
            }
            if (!co.isMember(actor)) {
                return CompanyPermissionPolicy.PermissionDecision.deny("status.rbac.not_member");
            }
            if ((action == CompanyPermissionPolicy.CompanyAction.WITHDRAW
                    || action == CompanyPermissionPolicy.CompanyAction.TRANSFER)
                    && amountUc > 500L) {
                return CompanyPermissionPolicy.PermissionDecision.deny("status.rbac.over_limit");
            }
            return CompanyPermissionPolicy.PermissionDecision.ALLOW;
        });

        // Clerk blocked above 500 UC
        BankAccountManager.BankResult denied = bank.withdraw(clerk, 1_000L, 2L, "too big");
        assertFalse(denied.success());
        assertEquals("status.rbac.over_limit", denied.errorKey());

        // Clerk allowed at 500 UC
        BankAccountManager.BankResult allowed = bank.withdraw(clerk, 500L, 3L, "petty cash");
        assertTrue(allowed.success());
        assertEquals(9_500L, bank.getBalance(AccountId.company(company.companyId())));
    }
}
