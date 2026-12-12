package com.monetera.mnera.village;

import com.monetera.mnera.api.event.TradeSettlementEvent;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

/** One confirmed delivery against up to sixteen selected village sales, paid by a single net transfer. */
public final class BasketSettlement {
    private BasketSettlement() {}

    /** Metadata and stack limit derived from a server-created sample of a village sale. */
    public record Product(String metadata, int limit) {}

    /** Positive net is the player's receipt, negative net is the player's charge. */
    public record Result(String status, long net) {
        /** Whether the entire basket committed. */
        public boolean success() {
            return "ok".equals(status);
        }
    }

    private record Line(VillageTradeOrder order, int count, long total) {}

    private static Result fail(String reason) {
        return new Result(reason, 0);
    }

    private static Line line(VillageRecord v, String id, Object amount, OrderSide side,
            Map<String, Object> prices, long dayTime) {
        VillageTradeOrder order = v.findOrder(id).orElse(null);
        if (order == null || order.side() != side || order.isExpired(dayTime)
                || !(amount instanceof Long count) || count <= 0 || count > order.remainingQty()
                || !Long.valueOf(order.unitPrice()).equals(prices.get(id))) return null;
        return new Line(order, count.intValue(), order.totalPriceFor(count.intValue()));
    }

    /** The caller checks hub access and terminal binding. No automatic purchases are stored. */
    public static Result settle(VillageRecord village, UUID player, String request,
            BankAccountManager bank, LedgerService ledger, MacroEconomyEngine economy, GoodsCatalog goods,
            long dayTime, long gameTime, Function<VillageTradeOrder, Predicate<SlotStack>> matcher,
            Function<VillageTradeOrder, Product> product, BooleanSupplier power) {
        if (!village.canGenerateOrders() || !village.isHubDeployed() || player == null
                || request == null || request.length() > 4096) return fail("changed");
        // This protocol only needs two levels of objects and no arrays.
        if (request.indexOf('[') >= 0 || request.chars().filter(c -> c == '{').count() != 3) return fail("changed");
        List<Line> lines = new ArrayList<>();
        long purchases = 0;
        long net;
        long balance = village.getVillageBalance();
        long volume = village.getCumulativeTradeVolume();
        long revision = village.getStorage().getRevision();
        Line delivery;
        try {
            var input = JsonLite.parseObject(request);
            var buy = JsonLite.asObject(input.get("buy"));
            var prices = JsonLite.asObject(input.get("prices"));
            if (!village.getVillageId().toString().equals(input.get("village")) || buy == null
                    || buy.isEmpty() || buy.size() > 16 || prices == null || prices.size() != buy.size() + 1) {
                return fail("changed");
            }
            delivery = line(village, JsonLite.getString(input, "deliver", ""), input.get("qty"),
                    OrderSide.VILLAGE_BUYS, prices, dayTime);
            if (delivery == null) return fail("changed");
            lines.add(delivery);
            for (var entry : buy.entrySet()) {
                Line sale = line(village, entry.getKey(), entry.getValue(), OrderSide.VILLAGE_SELLS, prices, dayTime);
                if (sale == null) return fail("changed");
                purchases = Math.addExact(purchases, sale.total);
                lines.add(sale);
            }
            net = delivery.total - purchases;
            if (!Long.valueOf(net).equals(input.get("net"))) return fail("changed");
            Math.addExact(balance, purchases);
            Math.addExact(Math.addExact(volume, purchases), delivery.total);
        } catch (IllegalArgumentException | JsonLite.JsonParseException | ArithmeticException ex) {
            return fail("changed");
        }
        if (net > balance) return fail("village");
        var account = bank.resolveSettlementAccount(player).toAccountId();
        if (account.isCompany()) {
            var company = bank.getCompany(account.key()).orElse(null);
            if (company == null || !CompanyPermissionPolicy.Holder.evaluate(null, company, player,
                    CompanyPermissionPolicy.CompanyAction.TRADE, Math.max(purchases, delivery.total)).allowed()) {
                return fail("denied");
            }
        }
        long wallet = bank.getBalance(account);
        if (wallet < -net || net > Long.MAX_VALUE - wallet) return fail("bank");
        var staged = village.getStorage().copy();
        var inbound = matcher.apply(delivery.order);
        if (staged.countInInbound(inbound) < delivery.count) return fail("inbound");
        PayrollDelivery plan = PayrollDelivery.plan(village, inbound, delivery.count, delivery.order.unitPrice(), purchases);
        if (plan.quantity() != delivery.count) return fail("payroll");
        for (int i = 1; i < lines.size(); i++) {
            var row = lines.get(i);
            Product sample = product.apply(row.order);
            if (sample == null || sample.limit <= 0 || staged.depositToOutbound(row.order.itemId(), row.count,
                    sample.metadata, sample.limit, false) != 0) return fail("outbound");
        }
        var bus = village.eventBus();
        if (bus.hasListeners(TradeSettlementEvent.Pre.class)) {
            for (Line row : lines) {
                var o = row.order;
                var pre = bus.post(new TradeSettlementEvent.Pre(village.getVillageId(), o.orderId(), o.side(),
                        o.itemId(), row.count, o.unitPrice(), account, gameTime));
                if (pre.isCancelled() || !pre.extraLegs().isEmpty() || pre.quantity() != row.count
                        || pre.unitPriceUc() != o.unitPrice()) return fail("changed");
            }
        }
        final long sales = purchases;
        String[] failure = {"changed"};
        BooleanSupplier exchange = () -> {
            if (village.getVillageBalance() != balance || village.getStorage().getRevision() != revision
                    || village.getCumulativeTradeVolume() != volume || !village.canGenerateOrders()
                    || !village.isHubDeployed() || !plan.valid(village, sales)
                    || !account.equals(bank.resolveSettlementAccount(player).toAccountId())) return false;
            for (Line row : lines) {
                if (!row.order.equals(village.findOrder(row.order.orderId()).orElse(null))) return false;
            }
            if (!power.getAsBoolean()) {
                failure[0] = "power";
                return false;
            }
            // After validation, no item conversion or event callback can fail in this section.
            if (!plan.commit(village, sales)) throw new IllegalStateException("Changed inbound delivery");
            var storage = village.getStorage();
            for (int i = CooperationHubStorage.OUTBOUND_START; i < CooperationHubStorage.TOTAL_SLOTS; i++) {
                var stack = staged.getSlot(i);
                if (!stack.equals(storage.getSlot(i))) storage.setSlotRaw(i, stack.orElse(null));
            }
            for (Line row : lines) village.updateOrder(row.order.withAddedFulfillment(row.count));
            village.addTradeVolume(sales + delivery.total);
            return true;
        };
        if (net == 0) {
            if (!exchange.getAsBoolean()) return fail(failure[0]);
        } else {
            var treasury = AccountId.village(village.getVillageId());
            var transfer = LedgerTransaction.simpleTransfer(null, net > 0 ? treasury : account,
                    net > 0 ? account : treasury, Math.abs(net),
                    net > 0 ? TransactionKind.TRADE_SELL : TransactionKind.TRADE_BUY, gameTime,
                    "Net trade " + village.getVillageName());
            if (!ledger.executeExact(transfer, exchange).success()) return fail(failure[0]);
        }
        for (Line row : lines) {
            var o = row.order;
            boolean buying = o.side() == OrderSide.VILLAGE_BUYS;
            long base = goods.findOrderGood(o.displayHint(), o.itemId(), buying)
                    .map(g -> g.basePrice()).orElse(o.unitPrice());
            if (buying) plan.recordTrade(economy, base);
            else economy.recordTrade(o.itemId(), row.count, base, false, row.total);
            if (bus.hasListeners(TradeSettlementEvent.Post.class)) {
                bus.post(new TradeSettlementEvent.Post(village.getVillageId(), o.orderId(), o.side(), o.itemId(),
                        row.count, o.unitPrice(), row.total, List.of(), account, gameTime));
            }
        }
        return new Result("ok", net);
    }
}
