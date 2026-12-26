package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.event.BankTransactionEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.event.TradeSettlementEvent;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MunicipalSettlementTest {
    private static final int WEEK = 168_000;
    private static final String FOOD = "minecraft:wheat";
    private static final String LOG = "minecraft:oak_log";
    private final UUID player = UUID.randomUUID();
    private final EconomyEventBus events = new EconomyEventBus();
    private final BankAccountManager bank = new BankAccountManager();
    private final MacroEconomyEngine economy = new MacroEconomyEngine();
    private final VillageRecord farm = village();
    private final VillageRecord port = village();
    private final LedgerService ledger;
    private final AtomicInteger power = new AtomicInteger();

    MunicipalSettlementTest() {
        var villages = Map.of(farm.getVillageId(), farm, port.getVillageId(), port);
        villages.values().forEach(v -> v.finance().bind(villages::get));
        bank.getOrCreatePersonal(player, "Tester");
        ledger = new LedgerService(bank, economy, VillageAccountAdapter.fromMap(villages),
                AccountScopeRegistry.createDefault(), events);
        economy.syncAccountTotals(0, 0, 2);
    }

    private VillageRecord village() {
        var v = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "City",
                new BlockPos3i(0,64,0), BiomeStyle.PLAINS);
        v.establishPartnership(player, null, 0);
        v.setHubDeployed(true);
        v.setPopulation(5);
        v.setEmploymentStats(new VillageEmploymentStats(5, 3, 2, true, Map.of(), 0));
        v.anchorStipendIfUnset(0);
        v.setEventBus(events);
        v.addOrder(new VillageTradeOrder("in", OrderSide.VILLAGE_BUYS, FOOD, "in",
                "", 100, 0, 10L, 0, WEEK, false, false));
        v.addOrder(new VillageTradeOrder("out", OrderSide.VILLAGE_SELLS, LOG, "out",
                "", 100, 0, 6L, 0, WEEK, false, false));
        return v;
    }

    private String basket(int supply, int want) {
        return JsonLite.toJson(Map.of("village", port.getVillageId().toString(), "deliver", "in", "qty", supply,
                "prices", Map.of("in", 10, "out", 6), "buy", Map.of("out", want), "net", 10L*supply - 6L*want));
    }

    private BasketSettlement.Result commit(String request) {
        return BasketSettlement.settle(port, player, request, bank, ledger, economy, new GoodsCatalog(),
                1, 1, o -> slot -> slot.matchesItem(o.itemId()), o -> new BasketSettlement.Product("", 64),
                () -> power.incrementAndGet() > 0);
    }

    private String cart(Map<String, Integer> sell, Map<String, Integer> buy) {
        Map<String, Object> purchases = new LinkedHashMap<>(), deliveries = new LinkedHashMap<>();
        long net = 0;
        for (var order : port.getActiveOrders()) {
            String id = order.orderId();
            if (!sell.containsKey(id) && !buy.containsKey(id)) continue;
            int n = sell.getOrDefault(id, buy.getOrDefault(id, 0));
            (sell.containsKey(id) ? deliveries : purchases).put(id,
                    Map.of("qty", n, "price", order.unitPrice(), "left", order.remainingQty()));
            net += order.unitPrice() * (sell.containsKey(id) ? n : -n);
        }
        return JsonLite.toJson(Map.of("village", port.getVillageId().toString(), "buy", purchases,
                "sell", deliveries, "net", net));
    }

    @Test
    void oneSidedCartsShipOnlyAfterSettlementAndRejectTheSameReceiptTwice() {
        port.setVillageBalance(0);
        String checkout = cart(Map.of(), Map.of("out", 4));
        assertEquals("bank", commit(checkout).status());
        assertEquals(0, port.getStorage().countInOutbound(LOG));
        assertTrue(bank.deposit(player, 24, 1, "test").success());
        var purchase = commit(checkout);
        assertTrue(purchase.purchased());
        assertFalse(purchase.delivered());
        assertEquals(-24, purchase.net());
        assertEquals("changed", commit(checkout).status());
        assertEquals(4, port.getStorage().countInOutbound(LOG));
        port.getStorage().insertExternal(FOOD, 3, "");
        assertEquals("village", commit(cart(Map.of("in", 3), Map.of())).status());
        var delivery = commit(cart(Map.of("in", 2), Map.of()));
        assertTrue(delivery.delivered());
        assertFalse(delivery.purchased());
        assertEquals(20, delivery.net());
        assertEquals(20, bank.getActiveBalance(player));
        assertEquals(4, port.getVillageBalance());
        assertEquals(1, port.getStorage().countInInbound(FOOD));
        assertEquals(2, power.get());
    }

    @Test
    void multipleDeliveriesShareInventoryAndOneEnergyChargeWithNoWorkingCapital() {
        port.setVillageBalance(0);
        port.addOrder(new VillageTradeOrder("in2", OrderSide.VILLAGE_BUYS, FOOD, "in2",
                "", 5, 0, 8L, 0, WEEK, false, false));
        String checkout = cart(Map.of("in", 1, "in2", 1), Map.of("out", 3));
        port.getStorage().insertExternal(FOOD, 1, "");
        assertEquals("inbound", commit(checkout).status());
        assertEquals(0, power.get());
        assertEquals(1, port.getStorage().countInInbound(FOOD));
        assertEquals(0, port.getStorage().countInOutbound(LOG));
        port.getStorage().insertExternal(FOOD, 1, "");
        var result = commit(checkout);
        assertTrue(result.success());
        assertTrue(result.purchased() && result.delivered());
        assertEquals(0, result.net());
        assertEquals(1, power.get());
        assertEquals(0, bank.getActiveBalance(player));
        assertEquals(0, port.getVillageBalance());
        assertEquals(2, port.finance().held(FOOD));
        assertEquals(0, port.getStorage().countInInbound(FOOD));
        assertEquals(3, port.getStorage().countInOutbound(LOG));
        assertEquals(36, port.getCumulativeTradeVolume());
    }

    @Test
    void fullCartRechecksAllThirtyTwoQuotesEvenIfTheNetAmountIsUnchanged() {
        port.setVillageBalance(0);
        Map<String, Integer> deliveries = new LinkedHashMap<>(), purchases = new LinkedHashMap<>();
        for (int i = 0; i < 16; i++) {
            String sale = "contract_" + UUID.randomUUID(), purchase = "contract_" + UUID.randomUUID();
            port.addOrder(new VillageTradeOrder(sale, OrderSide.VILLAGE_BUYS, FOOD, sale,
                    "", 10, 0, 12L, 0, WEEK, false, false));
            port.addOrder(new VillageTradeOrder(purchase, OrderSide.VILLAGE_SELLS, LOG, purchase,
                    "", 10, 0, 12L, 0, WEEK, false, false));
            deliveries.put(sale, 1);
            purchases.put(purchase, 1);
        }
        port.getStorage().insertExternal(FOOD, 16, "");
        String request = cart(deliveries, purchases);
        assertTrue(request.length() <= 4096);
        var changed = JsonLite.parseObject(request);
        for (String side : new String[]{"buy", "sell"}) {
            var quotes = JsonLite.asObject(changed.get(side));
            JsonLite.asObject(quotes.values().iterator().next()).put("price", 13L);
        }
        assertEquals("changed", commit(JsonLite.toJson(changed)).status());
        assertEquals(16, port.getStorage().countInInbound(FOOD));
        assertEquals(0, port.getStorage().countInOutbound(LOG));
        assertEquals(0, power.get());
        assertTrue(commit(request).success());
        assertEquals(0, port.getStorage().countInInbound(FOOD));
        assertEquals(16, port.getStorage().countInOutbound(LOG));
        assertEquals(384, port.getCumulativeTradeVolume());
        assertEquals(1, power.get());
        assertEquals("changed", commit(request).status());
        assertEquals(1, power.get());
    }

    @Test
    void multipleDeliveriesCannotRecoverTheSamePayrollTwice() {
        port.setVillageBalance(100);
        port.addOrder(new VillageTradeOrder("in2", OrderSide.VILLAGE_BUYS, FOOD, "in2",
                "", 5, 0, 10L, 0, WEEK, false, false));
        port.getStorage().insertExternal(FOOD, 2, PayrollDelivery.marker(farm.getVillageId()));
        farm.finance().payroll(FOOD, 10);
        String request = cart(Map.of("in", 1, "in2", 1), Map.of("out", 1));
        assertEquals("payroll", commit(request).status());
        assertEquals(10, farm.finance().recoverable(FOOD));
        assertEquals(2, port.getStorage().countInInbound(FOOD));
        assertEquals(0, power.get());
        farm.finance().payroll(FOOD, 4);
        assertTrue(commit(request).success());
        assertEquals(0, farm.finance().recoverable(FOOD));
        assertEquals(0, port.finance().commercialBalance());
        assertEquals(1, power.get());
    }

    @Test
    void weeklyTaxesAreCappedTogetherWithGrantsAndRecordedExactlyOnce() {
        var f = farm.finance();
        assertEquals(-1, f.weeklyIncome());
        assertFalse(f.settleWeek(farm, WEEK-1, WEEK, .45, ledger, economy, 50));
        assertTrue(f.settleWeek(farm, WEEK, WEEK, .45, ledger, economy, 100));
        assertEquals(new VillageFinance.Statement(19, 0, 131), f.lastWeek());
        assertEquals(150, farm.getVillageBalance());
        assertEquals(19, f.weeklyIncome());
        assertEquals(150, economy.totalMoneySupply());
        assertEquals(0, f.commercialBalance());
        assertFalse(f.settleWeek(farm, WEEK, WEEK, .45, ledger, economy, 200));
        assertTrue(f.settleWeek(farm, 10L*WEEK, WEEK, .45, ledger, economy, 300));
        assertEquals(169, farm.getVillageBalance());
        assertEquals(169, ledger.computeLiveObservedMoneySupply());
        farm.setVillageBalance(350);
        f.settleWeek(farm, 11L*WEEK, WEEK, .45, ledger, economy, 400);
        assertEquals(0, f.lastWeek().tax());
        assertEquals(350, farm.getVillageBalance());
    }

    @Test
    void exportsConsumeMunicipalStockAndReleaseOnlyDesignatedSinksAcrossRestarts() {
        port.setVillageBalance(100);
        port.getStorage().insertExternal(FOOD, 10, "");
        assertTrue(port.executeBuyOrderFromInbound("in", 10).success());
        assertEquals(10, port.finance().held(FOOD));
        assertEquals(0, port.getStorage().countInInbound(FOOD));
        port.finance().settleWeek(port, WEEK, WEEK, 0, ledger, economy, 0);
        assertEquals(0, port.finance().lastWeek().exports());
        assertEquals(10, port.finance().held(FOOD));
        economy.syncAccountTotals(0, 219, 2);
        economy.recordExternalSink(200, 0, 200, "upkeep");
        economy.reserveForExports(100, false);
        var restoredEconomy = MacroEconomyEngine.fromJson(economy.toJson(), MneraConfig.defaults());
        var restoredLedger = new LedgerService(bank, restoredEconomy,
                VillageAccountAdapter.fromMap(Map.of(port.getVillageId(), port)));
        String state = port.finance().save();
        port.finance().restore(state, port.getVillageBalance());
        assertEquals(100, restoredEconomy.exportPool());
        assertTrue(port.finance().settleWeek(port, 2L*WEEK, WEEK, 0, restoredLedger, restoredEconomy, 0));
        assertEquals(49, port.finance().lastWeek().exports());
        assertEquals(3, port.finance().held(FOOD));
        assertEquals(51, restoredEconomy.exportPool());
        assertEquals(0, port.finance().commercialBalance(), "Public export proceeds cannot finance a payroll markup");
        port.getStorage().insertExternal(FOOD, 1, PayrollDelivery.marker(farm.getVillageId()));
        assertFalse(port.executeBuyOrderFromInbound("in", 1).success());
        assertEquals(151, restoredEconomy.cumulativeExternalSinks());
        assertEquals(151, restoredEconomy.cumulativeSinks());
        assertEquals(87, restoredEconomy.totalMoneySupply());
        assertFalse(port.finance().settleWeek(port, 2L*WEEK, WEEK, 0, restoredLedger, restoredEconomy, 0));
        port.finance().settleWeek(port, 3L*WEEK, WEEK, 0, restoredLedger, restoredEconomy, 0);
        assertEquals(0, port.finance().held(FOOD));
        assertEquals(30, restoredEconomy.exportPool());
        assertEquals(restoredEconomy.totalMoneySupply(), restoredLedger.computeLiveObservedMoneySupply());
        assertFalse(restoredEconomy.payExport(31));
        assertEquals(30, restoredEconomy.exportPool());
    }

    @Test
    void issuedSupportCannotFundLaborProfitAcrossVillagesOrAfterSave() {
        String marked = PayrollDelivery.marker(farm.getVillageId());
        farm.finance().payroll(FOOD, 25);
        port.setVillageBalance(200);
        port.getStorage().insertExternal(FOOD, 8, marked);
        assertEquals(2, port.executeBuyOrderFromInbound("in", 6).executedQty());
        assertEquals(5, farm.finance().recoverable(FOOD));
        assertEquals(6, port.getStorage().countInInbound(FOOD));
        farm.finance().restore(farm.finance().save(), farm.getVillageBalance());
        assertFalse(port.executeBuyOrderFromInbound("in", 6).success());
        farm.setVillageBalance(50);
        farm.getStorage().insertExternal(FOOD, 1, marked);
        assertFalse(farm.executeBuyOrderFromInbound("in", 1).success());
        port.getStorage().insertExternal(FOOD, 1, "");
        assertEquals(1, port.executeBuyOrderFromInbound("in", 7).executedQty());
        assertEquals(6, port.getStorage().countInInbound(FOOD));
        assertTrue(port.executeSellOrderToOutbound("out", 1, "", 64).success());
        assertEquals(1, port.executeBuyOrderFromInbound("in", 6).executedQty());
        assertEquals(0, farm.finance().recoverable(FOOD));
        assertEquals(1, port.finance().commercialBalance());
        assertFalse(port.executeBuyOrderFromInbound("in", 6).success());
    }

    @Test
    void fullNetExchangeHandlesEitherSignAndCountsEachGrossAmountOnce() {
        port.setVillageBalance(4);
        economy.syncAccountTotals(0, 4, 2);
        economy.advanceDemandCycle(0);
        port.getStorage().insertExternal(FOOD, 2, "");
        var receipt = commit(basket(1,1));
        assertTrue(receipt.success(), receipt.status());
        assertEquals(4, receipt.net());
        assertEquals(4, bank.getActiveBalance(player));
        assertEquals(0, port.getVillageBalance());
        var bill = commit(basket(1,2));
        assertTrue(bill.success(), bill.status());
        assertEquals(-2, bill.net());
        assertEquals(2, bank.getActiveBalance(player));
        assertEquals(2, port.getVillageBalance());
        assertEquals(4, economy.totalMoneySupply());
        assertEquals(4, ledger.computeLiveObservedMoneySupply());
        assertEquals(38, port.getCumulativeTradeVolume());
        assertEquals(3, port.getStorage().countInOutbound(LOG));
        assertEquals(2, port.finance().held(FOOD));
        assertEquals(2, power.get());
        economy.advanceDemandCycle(WEEK);
        assertEquals(0, economy.marketWeek().netIssuance());
        assertEquals(2, economy.marketWeek().tradeBalance());
    }

    @Test
    void basketMayUseNewSalesButMayNotCashOutSubsidiesAsProfit() {
        port.setVillageBalance(100);
        port.getStorage().insertExternal(FOOD, 2, PayrollDelivery.marker(farm.getVillageId()));
        assertEquals("payroll", commit(basket(1,1)).status());
        assertEquals(0, power.get());
        assertEquals(0, port.finance().held(FOOD));
        farm.finance().payroll(FOOD, 5);
        assertTrue(commit(basket(1,1)).success());
        assertEquals(0, farm.finance().recoverable(FOOD));
        assertEquals(1, port.finance().commercialBalance());
        assertEquals("payroll", commit(basket(1,1)).status());
        assertEquals(1, power.get());
    }

    @Test
    void invalidQuotesOrChangedTermsLeaveInventoryOrdersEnergyAndBankUntouched() {
        port.setVillageBalance(4);
        port.getStorage().insertExternal(FOOD, 2, "");
        var original = port.getStorage().exportSnapshot();
        String request = basket(1,1);
        assertEquals("bank", commit(basket(1,2)).status());
        assertEquals("village", commit(basket(2,1)).status());
        assertEquals("changed", commit(request.replace("\"net\":4","\"net\":99")).status());
        assertEquals("changed", commit(request.replace("\"qty\":1","\"qty\":1.1")).status());
        assertEquals("changed", commit(request.replace("\"out\":6","\"out\":11")).status());
        assertEquals("changed", commit(request.replace(port.getVillageId().toString(), player.toString())).status());
        assertEquals("changed", commit("[".repeat(4000)).status());
        events.subscribe(TradeSettlementEvent.Pre.class, e -> e.setUnitPriceUc(1));
        assertEquals("changed", commit(request).status());
        events.clear();
        events.subscribe(BankTransactionEvent.Pre.class, e -> e.setAmountUc(2));
        assertEquals("changed", commit(request).status());
        events.clear();
        assertEquals(0, power.get());
        power.set(-1);
        assertEquals("power", commit(request).status());
        assertEquals(original, port.getStorage().exportSnapshot());
        assertEquals(4, port.getVillageBalance());
        assertEquals(0, port.getCumulativeTradeVolume());
        assertEquals(0, bank.getActiveBalance(player));
        assertTrue(port.getActiveOrders().stream().allMatch(o -> o.fulfilledQty() == 0));
    }

    @Test
    void noLoneDeliveryWhenOutboundFillsOrInboundIsShort() {
        port.setVillageBalance(4);
        assertEquals("inbound", commit(basket(1,1)).status());
        port.getStorage().insertExternal(FOOD, 1, "");
        for (int i = 500; i < 1000; i++) port.getStorage().setSlotRaw(i, SlotStack.of(FOOD, 64));
        assertEquals("outbound", commit(basket(1,1)).status());
        assertEquals(1, port.getStorage().countInInbound(FOOD));
        assertEquals(0, port.finance().held(FOOD));
        assertEquals(0, power.get());
    }
}
