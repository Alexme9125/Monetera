package com.monetera.mnera.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Per-save CPI state. One update per complete global market week, regardless of village count. */
final class WeeklyPrices {
    private static final double RETAIN = Math.sqrt(0.5);
    private static final double STOCK = Math.log(1.10);
    private static final double MAX_STEP = 1.05;
    private long opening = -1;
    private double pressure;
    private double pendingDemand;
    private long pendingBalance;
    private double ordinary = 1;
    private double target = 1;
    private double event = 1;
    private long issuance;
    private double trade;
    private long balance;
    private double imbalance;
    private double activity;
    private double change;

    /** Demand uses catalog prices. The player's cash balance uses actual sales less purchases. */
    void trade(long basePrice, int qty, boolean delivered, long settled) {
        pendingDemand += (delivered ? -1.0 : 1.0) * basePrice * qty;
        long delta = delivered ? settled : -settled;
        try {
            pendingBalance = Math.addExact(pendingBalance, delta);
        } catch (ArithmeticException ex) {
            pendingBalance = delta < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
    }

    /** A temporary global event cannot leak into the underlying trend. */
    void event(double multiplier) {
        event = finite(multiplier, 1, 1.0 / 8, 8);
    }

    /** Anchor an opening balance without mistaking old deposits for fresh issuance. */
    void anchor(long money, double initial) {
        opening = money;
        ordinary = target = finite(initial, 1, 0.5, 2);
        pendingDemand = 0;
        pendingBalance = 0;
    }

    void close(long money, double capacity, double elasticity, double previous) {
        if (opening < 0) {
            anchor(money, 1);
            return;
        }
        double k = Math.max(1000.0, capacity);
        issuance = money - opening;
        opening = money;
        double recent = (trade + pendingDemand) * 0.5;
        double gross = (Math.abs(trade) + Math.abs(pendingDemand)) * 0.5;
        trade = pendingDemand;
        pendingDemand = 0;
        balance = pendingBalance;
        pendingBalance = 0;
        double h = (money - k) / (money + k);
        // Bound the new impulse before decay: an enormous mint must also lose half its effect in two weeks.
        pressure = RETAIN * pressure + (1 - RETAIN) * Math.tanh(issuance / (0.20 * k));
        // Average across the reset boundary before smoothing. Repeated reversals raise activity, not net demand.
        imbalance = RETAIN * imbalance + (1 - RETAIN) * recent;
        activity = RETAIN * activity + (1 - RETAIN) * gross;
        double demand = imbalance / (0.50 * k + activity);
        double signal = STOCK * h + elasticity * (0.25 * pressure + 0.35 * demand);
        target = finite(Math.exp(signal), 1, 0.5, 2);
        double factor = Math.pow(target / ordinary, 0.25);
        // Reciprocal limits prevent 1.05 * 0.95 from ratcheting prices down on alternating trades.
        ordinary *= Math.max(1.0 / MAX_STEP, Math.min(MAX_STEP, factor));
        change = index() / previous - 1.0;
    }

    double index() {
        return Math.max(0.25, Math.min(4, ordinary * event));
    }

    MacroEconomyEngine.MarketWeek report() {
        return new MacroEconomyEngine.MarketWeek(issuance, balance, change, target, pressure, ordinary, event);
    }

    Map<String, Object> save() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("opening", opening);
        out.put("pressure", pressure);
        out.put("pendingDemand", pendingDemand);
        out.put("pendingBalance", pendingBalance);
        out.put("ordinary", ordinary);
        out.put("target", target);
        out.put("event", event);
        out.put("issuance", issuance);
        out.put("trade", trade);
        out.put("balance", balance);
        out.put("imbalance", imbalance);
        out.put("activity", activity);
        out.put("change", change);
        return out;
    }

    void restore(Map<String, Object> data) {
        opening = Math.max(-1, JsonLite.getLong(data, "opening", -1));
        pressure = finite(JsonLite.getDouble(data, "pressure", 0), 0, -1, 1);
        pendingDemand = value(data, "pendingDemand");
        pendingBalance = JsonLite.getLong(data, "pendingBalance", 0);
        ordinary = finite(JsonLite.getDouble(data, "ordinary", 1), 1, 0.5, 2);
        target = finite(JsonLite.getDouble(data, "target", 1), 1, 0.5, 2);
        event(JsonLite.getDouble(data, "event", 1));
        issuance = JsonLite.getLong(data, "issuance", 0);
        trade = value(data, "trade");
        balance = JsonLite.getLong(data, "balance", 0);
        activity = Math.max(0, value(data, "activity"));
        imbalance = finite(value(data, "imbalance"), 0, -activity, activity);
        change = finite(JsonLite.getDouble(data, "change", 0), 0, -1, 15);
    }

    private static double value(Map<String, Object> data, String key) {
        return finite(JsonLite.getDouble(data, key, 0), 0, -1e100, 1e100);
    }

    private static double finite(double value, double fallback, double min, double max) {
        return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
    }
}
