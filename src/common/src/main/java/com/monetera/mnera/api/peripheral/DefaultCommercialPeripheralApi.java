package com.monetera.mnera.api.peripheral;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Default pure-Java implementation of {@link CommercialPeripheralApi} backed by
 * {@link MacroEconomyEngine}, {@link GoodsCatalog}, {@link BankAccountManager},
 * {@link LedgerService}, and live {@link VillageRecord} storage.
 */
public final class DefaultCommercialPeripheralApi implements CommercialPeripheralApi {

    private final MacroEconomyEngine economy;
    private final GoodsCatalog goodsCatalog;
    private final BankAccountManager bank;
    private final LedgerService ledger;
    private final Supplier<Map<UUID, VillageRecord>> villageSupplier;
    private final CompanyPermissionPolicy permissionPolicyOverride;

    /**
     * Creates a peripheral API bound directly to a village map.
     *
     * @param economy macro-economy engine
     * @param goodsCatalog active goods catalog
     * @param bank bank account manager
     * @param ledger strong-conservation ledger service
     * @param villages map of villages keyed by UUID
     */
    public DefaultCommercialPeripheralApi(
            MacroEconomyEngine economy,
            GoodsCatalog goodsCatalog,
            BankAccountManager bank,
            LedgerService ledger,
            Map<UUID, VillageRecord> villages) {
        this(economy, goodsCatalog, bank, ledger, () -> villages == null ? Collections.emptyMap() : villages, null);
    }

    /**
     * Creates a peripheral API with a dynamic village supplier and optional custom RBAC policy.
     *
     * @param economy macro-economy engine
     * @param goodsCatalog active goods catalog
     * @param bank bank account manager
     * @param ledger strong-conservation ledger service
     * @param villageSupplier supplier returning live villages
     * @param permissionPolicyOverride optional RBAC override (nullable uses {@link CompanyPermissionPolicy.Holder#get()})
     */
    public DefaultCommercialPeripheralApi(
            MacroEconomyEngine economy,
            GoodsCatalog goodsCatalog,
            BankAccountManager bank,
            LedgerService ledger,
            Supplier<Map<UUID, VillageRecord>> villageSupplier,
            CompanyPermissionPolicy permissionPolicyOverride) {
        this.economy = Objects.requireNonNull(economy, "economy must not be null");
        this.goodsCatalog = Objects.requireNonNull(goodsCatalog, "goodsCatalog must not be null");
        this.bank = Objects.requireNonNull(bank, "bank must not be null");
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.villageSupplier = Objects.requireNonNull(villageSupplier, "villageSupplier must not be null");
        this.permissionPolicyOverride = permissionPolicyOverride;
    }

    @Override
    public MacroSnapshot getMacroSnapshot(long currentTick) {
        return new MacroSnapshot(
                economy.computeCpi(),
                economy.getInflationState(),
                economy.totalMoneySupply(),
                economy.totalMintedNet(),
                economy.playerAndGuildBankTotal(),
                economy.villageBankTotal(),
                economy.rollingGoodsCirculation(),
                economy.partneredVillageCount(),
                economy.macroEventRegistry().activeEventIdsAt(currentTick));
    }

    @Override
    public List<MacroEconomyEngine.PriceSnapshot> getPriceHistory(int maxEntries) {
        List<MacroEconomyEngine.PriceSnapshot> all = economy.history();
        if (maxEntries <= 0 || all.size() <= maxEntries) {
            return all;
        }
        return Collections.unmodifiableList(new ArrayList<>(all.subList(all.size() - maxEntries, all.size())));
    }

    @Override
    public Optional<MarketQuoteView> quoteGood(String goodIdOrItemId, UUID villageId, Season season) {
        if (goodIdOrItemId == null || goodIdOrItemId.isBlank()) {
            return Optional.empty();
        }
        Optional<TradeGood> goodOpt = goodsCatalog.getById(goodIdOrItemId);
        if (goodOpt.isEmpty()) {
            goodOpt = goodsCatalog.findByItemId(goodIdOrItemId);
        }
        if (goodOpt.isEmpty()) {
            return Optional.empty();
        }
        VillageRecord village = findVillage(villageId);
        return Optional.of(buildQuote(goodOpt.get(), village, season == null ? Season.NONE : season));
    }

    @Override
    public List<MarketQuoteView> listMarketQuotes(UUID villageId, Season season) {
        VillageRecord village = findVillage(villageId);
        Season effectiveSeason = season == null ? Season.NONE : season;
        List<TradeGood> goods = goodsCatalog.allGoods();
        List<MarketQuoteView> out = new ArrayList<>(goods.size());
        for (TradeGood good : goods) {
            out.add(buildQuote(good, village, effectiveSeason));
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public Optional<AccountBalanceView> getAccountBalance(UUID actorUuid, AccountId accountId) {
        if (actorUuid == null || accountId == null) {
            return Optional.empty();
        }
        if (!canReadAccount(actorUuid, accountId)) {
            return Optional.empty();
        }
        boolean exists;
        if (accountId.isVillage()) {
            exists = accountId.keyAsUuid().map(this::findVillage).isPresent();
        } else {
            exists = bank.accountExists(accountId);
        }
        long bal = ledger.getBalance(accountId);
        return Optional.of(new AccountBalanceView(accountId, bal, exists));
    }

    @Override
    public List<VillageSummaryView> listVillages(boolean partneredOnly) {
        Map<UUID, VillageRecord> map = safeVillages();
        List<VillageSummaryView> out = new ArrayList<>(map.size());
        for (VillageRecord v : map.values()) {
            if (partneredOnly && !v.isPartnered()) {
                continue;
            }
            out.add(new VillageSummaryView(
                    v.getVillageId(),
                    v.getVillageName(),
                    v.getDimensionId(),
                    v.getHubPos(),
                    v.getLevel(),
                    v.getPopulation(),
                    v.isPartnered(),
                    v.getVillageBalance(),
                    v.getCumulativeTradeVolume(),
                    v.getActiveOrders().size()));
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public List<VillageTradeOrder> getVillageOrders(UUID villageId) {
        VillageRecord village = findVillage(villageId);
        return village == null ? List.of() : village.getActiveOrders();
    }

    @Override
    public LedgerReceipt transferFunds(
            UUID actorUuid,
            AccountId from,
            AccountId to,
            long amountUc,
            String memo,
            long timestamp) {
        if (actorUuid == null || from == null || to == null || amountUc <= 0L) {
            return LedgerReceipt.fail("status.mnera.ledger.invalid_transaction", null);
        }
        String denial = authorizeDebit(actorUuid, from, CompanyPermissionPolicy.CompanyAction.TRANSFER, amountUc);
        if (denial != null) {
            return LedgerReceipt.fail(denial, null);
        }
        LedgerTransaction tx = LedgerTransaction.simpleTransfer(
                null,
                from,
                to,
                amountUc,
                TransactionKind.TRANSFER_OUT,
                timestamp,
                memo == null || memo.isBlank() ? "peripheral_transfer" : memo);
        return ledger.execute(tx);
    }

    @Override
    public PeripheralTradeResult executeVillageOrder(
            UUID actorUuid,
            UUID villageId,
            String orderId,
            int quantity,
            long timestamp) {
        if (actorUuid == null || villageId == null || orderId == null || orderId.isBlank() || quantity < 1) {
            return new PeripheralTradeResult(false, 0, 0L, "status.mnera.peripheral.invalid_request");
        }
        VillageRecord village = findVillage(villageId);
        if (village == null || !village.isPartnered()) {
            return new PeripheralTradeResult(false, 0, 0L, "status.mnera.peripheral.village_not_partnered");
        }
        Optional<VillageTradeOrder> orderOpt = village.findOrder(orderId);
        if (orderOpt.isEmpty()) {
            return new PeripheralTradeResult(false, 0, 0L, "status.mnera.peripheral.order_not_found");
        }

        // Resolve counterparty settlement account and enforce strict authorization
        AccountId settlementAccount;
        if (village.getCompanyAccountId() != null) {
            Optional<BankAccountManager.CompanyAccount> companyOpt =
                    bank.getCompany(village.getCompanyAccountId());
            if (companyOpt.isEmpty()) {
                return new PeripheralTradeResult(false, 0, 0L, "status.mnera.ledger.account_not_found");
            }
            CompanyPermissionPolicy.PermissionDecision decision = CompanyPermissionPolicy.Holder.evaluate(
                    permissionPolicyOverride,
                    companyOpt.get(),
                    actorUuid,
                    CompanyPermissionPolicy.CompanyAction.TRADE,
                    Math.multiplyExact(orderOpt.get().unitPrice(), (long) Math.min(quantity, orderOpt.get().remainingQty())));
            if (!decision.allowed()) {
                return new PeripheralTradeResult(false, 0, 0L, decision.denialReasonKey());
            }
            settlementAccount = AccountId.company(village.getCompanyAccountId());
        } else {
            if (!actorUuid.equals(village.getOwnerPlayerUuid())) {
                return new PeripheralTradeResult(false, 0, 0L, "status.mnera.hub.not_owner");
            }
            bank.getOrCreatePersonal(actorUuid, actorUuid.toString());
            settlementAccount = AccountId.personal(actorUuid);
        }

        VillageTradeOrder order = orderOpt.get();
        long baseUnitPrice = goodsCatalog.findByItemId(order.itemId())
                .map(TradeGood::basePrice)
                .orElse(order.unitPrice());

        if (order.side() == OrderSide.VILLAGE_BUYS) {
            VillageRecord.TradeExecutionResult exec = village.executeBuyOrderFromInbound(orderId, quantity);
            if (!exec.success()) {
                return new PeripheralTradeResult(false, 0, 0L, "status.mnera.peripheral.trade_failed."
                        + exec.failureCode().name().toLowerCase(java.util.Locale.ROOT));
            }
            long payout = exec.totalCurrency();
            bank.applyLedgerDeltaInternal(
                    settlementAccount,
                    payout,
                    TransactionKind.TRADE_SELL,
                    timestamp,
                    AccountId.village(villageId).canonicalString(),
                    "peripheral:" + order.itemId());
            economy.recordInternalTransferRebalance(payout, -payout);
            economy.recordTrade(order.itemId(), exec.executedQty(), baseUnitPrice, true);
            return new PeripheralTradeResult(true, exec.executedQty(), payout, "status.mnera.peripheral.trade_ok");
        } else {
            long availableBalance = bank.getBalance(settlementAccount);
            VillageRecord.TradeExecutionResult exec =
                    village.executeSellOrderToOutbound(orderId, quantity, null, 64, availableBalance);
            if (!exec.success()) {
                return new PeripheralTradeResult(false, 0, 0L, "status.mnera.peripheral.trade_failed."
                        + exec.failureCode().name().toLowerCase(java.util.Locale.ROOT));
            }
            long cost = exec.totalCurrency();
            bank.applyLedgerDeltaInternal(
                    settlementAccount,
                    -cost,
                    TransactionKind.TRADE_BUY,
                    timestamp,
                    AccountId.village(villageId).canonicalString(),
                    "peripheral:" + order.itemId());
            economy.recordInternalTransferRebalance(-cost, cost);
            economy.recordTrade(order.itemId(), exec.executedQty(), baseUnitPrice, false);
            return new PeripheralTradeResult(true, exec.executedQty(), cost, "status.mnera.peripheral.trade_ok");
        }
    }

    private MarketQuoteView buildQuote(TradeGood good, VillageRecord village, Season season) {
        int level = village != null ? village.getLevel() : 1;
        long balance = village != null ? village.getVillageBalance() : Math.round(VillageLevelTable.targetReserve(1));
        String biome = village != null ? village.getBiomeStyle().id() : "plains";
        MacroEconomyEngine.PriceQuote buyQuote = economy.quotePrice(good, level, balance, biome, season, true);
        MacroEconomyEngine.PriceQuote sellQuote = economy.quotePrice(good, level, balance, biome, season, false);
        return new MarketQuoteView(
                good.id(),
                good.itemId(),
                good.categoryId(),
                good.basePrice(),
                buyQuote.finalUnitPrice(),
                sellQuote.finalUnitPrice(),
                economy.getNetSupplyFlow(good.itemId()));
    }

    private boolean canReadAccount(UUID actorUuid, AccountId accountId) {
        if (accountId.isPersonal()) {
            return accountId.keyAsUuid().map(actorUuid::equals).orElse(false);
        }
        if (accountId.isCompany()) {
            return bank.getCompany(accountId.key())
                    .map(c -> c.isMember(actorUuid))
                    .orElse(false);
        }
        if (accountId.isVillage()) {
            return accountId.keyAsUuid()
                    .map(this::findVillage)
                    .map(v -> isAuthorizedForVillage(actorUuid, v))
                    .orElse(false);
        }
        // Custom external accounts (escrow/insurance/treasury/exchange) are readable if present
        return bank.accountExists(accountId);
    }

    private String authorizeDebit(
            UUID actorUuid,
            AccountId accountId,
            CompanyPermissionPolicy.CompanyAction action,
            long amountUc) {
        if (accountId.isPersonal()) {
            boolean owns = accountId.keyAsUuid().map(actorUuid::equals).orElse(false);
            return owns ? null : "status.mnera.hub.not_owner";
        }
        if (accountId.isCompany()) {
            Optional<BankAccountManager.CompanyAccount> companyOpt = bank.getCompany(accountId.key());
            if (companyOpt.isEmpty()) {
                return "status.mnera.ledger.account_not_found";
            }
            CompanyPermissionPolicy.PermissionDecision decision = CompanyPermissionPolicy.Holder.evaluate(
                    permissionPolicyOverride, companyOpt.get(), actorUuid, action, amountUc);
            return decision.allowed() ? null : decision.denialReasonKey();
        }
        if (accountId.isVillage()) {
            VillageRecord village = accountId.keyAsUuid().map(this::findVillage).orElse(null);
            if (village == null) {
                return "status.mnera.ledger.account_not_found";
            }
            return isAuthorizedForVillage(actorUuid, village) ? null : "status.mnera.hub.not_owner";
        }
        // Custom accounts cannot be arbitrarily debited by unprivileged player peripheral scripts
        return "status.mnera.hub.not_owner";
    }

    private boolean isAuthorizedForVillage(UUID actorUuid, VillageRecord village) {
        if (village == null || !village.isPartnered()) {
            return false;
        }
        if (actorUuid.equals(village.getOwnerPlayerUuid())) {
            return true;
        }
        if (village.getCompanyAccountId() != null) {
            return bank.getCompany(village.getCompanyAccountId())
                    .map(c -> c.isMember(actorUuid))
                    .orElse(false);
        }
        return false;
    }

    private VillageRecord findVillage(UUID villageId) {
        if (villageId == null) {
            return null;
        }
        return safeVillages().get(villageId);
    }

    private Map<UUID, VillageRecord> safeVillages() {
        Map<UUID, VillageRecord> map = villageSupplier.get();
        return map == null ? Collections.emptyMap() : map;
    }
}
