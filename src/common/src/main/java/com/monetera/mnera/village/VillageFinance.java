package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** A village's realized receipts, payroll recovery and acquired goods awaiting public purchase. */
public final class VillageFinance {
    private final ArrayDeque<Long> history = new ArrayDeque<>(4);
    private final Map<String, Long> wages = new LinkedHashMap<>();
    private final Map<String, Stock> inventory = new LinkedHashMap<>();
    private long receipts;
    private long commercial;
    private long lastTax;
    private long lastExport;
    private long lastGrant;
    private boolean closing;
    private Function<UUID, VillageRecord> resolve = id -> null;

    private record Stock(long units, long cost) {}

    /** Resolves a product's place of origin in this save only. */
    public void bind(Function<UUID, VillageRecord> resolver) {
        resolve = resolver;
    }

    VillageFinance origin(VillageRecord buyer, UUID id) {
        VillageRecord source = buyer.getVillageId().equals(id) ? buyer : resolve.apply(id);
        return source == null ? null : source.finance();
    }

    private static long add(long a, long b) {
        return a + Math.min(Math.max(0, b), Long.MAX_VALUE - a);
    }

    /** Tracks money actually received, excluding grants, loans and internal reallocations. */
    public void recordIncome(long amount) {
        receipts = add(receipts, amount);
    }

    /** Only realized commercial receipts may finance a margin on hired goods. */
    public void recordSale(long amount) {
        recordIncome(amount);
        commercial = add(commercial, amount);
    }

    /** Records each successful wage payment once, including the still-undelivered part of a shift. */
    void payroll(String item, long amount) {
        recordIncome(amount);
        wages.merge(item, amount, VillageFinance::add);
    }

    /** Remaining reimbursable wages by origin and actual product, independent of destination. */
    public long recoverable(String item) {
        return wages.getOrDefault(item, 0L);
    }

    void redeem(String item, long amount) {
        long left = Math.subtractExact(recoverable(item), amount);
        if (left < 0) throw new IllegalStateException("Payroll recovery exceeded");
        if (left == 0) wages.remove(item);
        else wages.put(item, left);
    }

    /** Commercial receipts still available for purchases, never including wage or grant deposits. */
    public long commercialBalance() {
        return commercial;
    }

    void spend(long amount) {
        commercial = Math.max(0, commercial - amount);
    }

    /** Reserve room for all variants of one mixed delivery before removing any inventory. */
    boolean canAcquire(Map<String, Integer> items, Map<String, Long> costs) {
        int types = inventory.size();
        for (var entry : items.entrySet()) {
            Stock old = inventory.get(entry.getKey());
            if (old == null) {
                if (++types > 512) return false;
                old = new Stock(0, 0);
            }
            int count = entry.getValue();
            long cost = costs.getOrDefault(entry.getKey(), 0L);
            if (count <= 0 || cost <= 0 || old.units > Long.MAX_VALUE - count
                    || cost > Long.MAX_VALUE - old.cost) return false;
        }
        return true;
    }

    void acquired(String item, int count, long cost) {
        // Inbound has been consumed. This is municipal stock, inaccessible to the player.
        if (count <= 0 || cost <= 0 || inventory.size() >= 512 && !inventory.containsKey(item)) return;
        Stock old = inventory.getOrDefault(item, new Stock(0, 0));
        if (old.units <= Long.MAX_VALUE - count && old.cost <= Long.MAX_VALUE - cost) {
            inventory.put(item, new Stock(old.units + count, old.cost + cost));
        }
    }

    /** Whole items still in municipal stock for external sale. */
    public long held(String item) {
        Stock row = inventory.get(item);
        return row == null ? 0 : row.units;
    }

    /** Closes exactly one completed period. Zero-income periods count toward the average. */
    public void closeWeek() {
        if (history.size() == 4) history.removeFirst();
        history.addLast(receipts);
        receipts = 0;
    }

    /** Mean realized income over the last four complete weeks, or -1 before the first one. */
    public long weeklyIncome() {
        if (history.isEmpty()) return -1;
        long whole = 0, remainder = 0;
        for (long value : history) {
            whole += value / history.size();
            remainder += value % history.size();
        }
        return whole + remainder / history.size();
    }

    /** Last completed week's tax, external sale and residual grant. */
    public record Statement(long tax, long exports, long grant) {}

    /** Returns the last three municipal settlement amounts in UC. */
    public Statement lastWeek() {
        return new Statement(lastTax, lastExport, lastGrant);
    }

    private static long share(long amount, long units, long total) {
        if (units == total) return amount;
        if (amount <= Long.MAX_VALUE / units) return amount * units / total;
        return BigInteger.valueOf(amount).multiply(BigInteger.valueOf(units))
                .divide(BigInteger.valueOf(total)).longValueExact();
    }

    private long export(VillageRecord village, MacroEconomyEngine economy, long budget) {
        long remaining = Math.min(budget, economy.exportPool());
        if (remaining <= 0) return 0L;
        long total = 0;
        var it = inventory.entrySet().iterator();
        while (it.hasNext() && remaining > 0) {
            var entry = it.next();
            Stock stock = entry.getValue();
            // Wholesale price is 70% of paid cost. Split lots only at whole-item boundaries.
            long low = 0, high = stock.units;
            while (low < high) {
                long middle = low + (high - low) / 2 + 1;
                long cost = share(stock.cost, middle, stock.units);
                if (share(cost, 7, 10) <= remaining) low = middle;
                else high = middle - 1;
            }
            if (low == 0) continue;
            long cost = share(stock.cost, low, stock.units);
            long payout = share(cost, 7, 10);
            if (payout == 0 || !economy.payExport(payout)) continue;
            if (low == stock.units) it.remove();
            else entry.setValue(new Stock(stock.units - low, stock.cost - cost));
            village.adjustVillageBalance(payout);
            // Public money pays for the acquired stock but cannot unlock another wage markup.
            recordIncome(payout);
            remaining -= payout;
            total += payout;
        }
        return total;
    }

    /** Settles exports, resident tax and means-tested support on the same non-replayable weekly clock. */
    public boolean settleWeek(VillageRecord v, long dayTime, int period, double stipendRatio,
            LedgerService ledger, MacroEconomyEngine economy, long gameTime) {
        return settleWeek(v,dayTime,period,stipendRatio,ledger,economy,gameTime,id -> true);
    }

    /** Both game adapters resolve optional merchandise against the current item registry. */
    public boolean settleWeek(VillageRecord v, long dayTime, int period, double stipendRatio,
            LedgerService ledger, MacroEconomyEngine economy, long gameTime, java.util.function.Predicate<String> available) {
        if (closing || !v.canGenerateOrders() || !v.isWeeklyStipendDue(dayTime, period)) return false;
        closing = true;
        try {
            v.setLastStipendTick(dayTime);
            double reserve = VillageLevelTable.targetReserve(v.getLevel());
            long target = Math.round(reserve);
            long cap = Math.max(150L, Math.round(reserve * 0.30));
            long room = Math.max(0L, target - v.getVillageBalance());
            lastExport = export(v, economy, Math.min(room, Math.min(cap, economy.exportQuota(dayTime, period))));
            long people = Math.max(0, Math.min(v.getPopulation(), VillageLevelTable.get(v.getLevel()).maxPopulationCap()));
            long employed = Math.min(people, Math.max(0, v.getEmploymentStats().employedCount()));
            long tax = Math.min(2 * people + 3 * employed, Math.min(cap, room - lastExport));
            double ratio = Double.isFinite(stipendRatio) ? Math.max(0.0, Math.min(stipendRatio, 1.0)) : 0;
            long shortfall = Math.max(0L, Math.round(reserve * ratio) - v.getVillageBalance() - tax);
            long grant = Math.min(shortfall, cap - tax);
            lastTax = lastGrant = 0;
            if (tax + grant > 0 && ledger.execute(LedgerTransaction.issuance(null,
                    AccountId.village(v.getVillageId()), tax + grant, TransactionKind.SYSTEM_ADJUST,
                    gameTime, "Resident tax " + tax + ", municipal stipend " + grant)).success()) {
                lastTax = tax;
                lastGrant = grant;
                recordIncome(tax);
            }
            v.district().supply.close(v, ledger, gameTime);
            v.district().nextWeek(v, ledger, gameTime, available);
            closeWeek();
            return true;
        } finally {
            closing = false;
        }
    }

    /** Persistent per-village balances. No pending state is inferred from legacy treasury money. */
    public String save() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("income", receipts);
        data.put("commercial", commercial);
        data.put("tax", lastTax);
        data.put("exports", lastExport);
        data.put("grant", lastGrant);
        data.put("weeks", new ArrayList<>(history));
        data.put("wages", wages);
        Map<String, Object> rows = new LinkedHashMap<>();
        inventory.forEach((id, row) -> rows.put(id, Map.of("qty", row.units, "cost", row.cost)));
        data.put("inventory", rows);
        return JsonLite.toJson(data);
    }

    /** Reads a pre-finance save as an empty history. Bound balances fail closed. */
    public void restore(String json, long balance) {
        history.clear();
        wages.clear();
        inventory.clear();
        receipts = commercial = lastTax = lastExport = lastGrant = 0;
        if (json == null || json.isBlank()) return;
        Map<String, Object> data;
        try {
            data = JsonLite.parseObject(json);
        } catch (IllegalArgumentException | JsonLite.JsonParseException ignored) {
            return;
        }
        receipts = Math.max(0L, JsonLite.getLong(data, "income", 0L));
        commercial = Math.min(balance, Math.max(0L, JsonLite.getLong(data, "commercial", 0L)));
        lastTax = Math.max(0L, JsonLite.getLong(data, "tax", 0L));
        lastExport = Math.max(0L, JsonLite.getLong(data, "exports", 0L));
        lastGrant = Math.max(0L, JsonLite.getLong(data, "grant", 0L));
        var weeks = JsonLite.asArray(data.get("weeks"));
        if (weeks != null) for (Object value : weeks) {
            if (value instanceof Number n && n.longValue() >= 0 && history.size() < 4) history.add(n.longValue());
        }
        var payroll = JsonLite.asObject(data.get("wages"));
        if (payroll != null) payroll.forEach((id, value) -> {
            if (value instanceof Number n && n.longValue() > 0 && wages.size() < 512) wages.put(id, n.longValue());
        });
        var stock = JsonLite.asObject(data.get("inventory"));
        if (stock != null) stock.forEach((id, value) -> {
            var row = JsonLite.asObject(value);
            long qty = JsonLite.getLong(row, "qty", 0), cost = JsonLite.getLong(row, "cost", 0);
            if (qty > 0 && cost >= qty && inventory.size() < 512) inventory.put(id, new Stock(qty, cost));
        });
    }
}
