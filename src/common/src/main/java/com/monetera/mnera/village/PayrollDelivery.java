package com.monetera.mnera.village;

import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Plans exact inbound slots and attributable wage reimbursements before touching any inventory. */
public final class PayrollDelivery {
    private static final Pattern SOURCE = Pattern.compile(
            "[\"']?mnera_work[\"']?\\s*:\\s*[\"']([0-9a-fA-F-]{36})[\"']");
    private record Cost(VillageFinance source, String item) {}
    private record Take(int slot, SlotStack stack, int count) {}

    private final Map<Cost, Long> refunds = new LinkedHashMap<>();
    private final List<Take> takes = new ArrayList<>();
    private final Map<String, Integer> received = new LinkedHashMap<>();
    private final long price;
    private int quantity;
    private long margin;
    private long ordinary;
    private long reimbursed;

    private PayrollDelivery(long price) {
        this.price = price;
    }

    /** Small portable marker. The server resolves every monetary amount from saved payroll. */
    public static String marker(UUID village) {
        return "{mnera_work:\"" + village + "\"}";
    }

    /** Recognizes both native stack tag and component SNBT, including modified stacks. */
    public static UUID source(String meta) {
        if (meta == null || !meta.contains("mnera_work")) return null;
        var match = SOURCE.matcher(meta);
        if (!match.find()) return null;
        try {
            return UUID.fromString(match.group(1));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static PayrollDelivery plan(VillageRecord village, Predicate<SlotStack> matcher, int requested,
            long unitPrice, long simultaneousSales) {
        PayrollDelivery result = new PayrollDelivery(unitPrice);
        long commercial = Math.addExact(village.finance().commercialBalance(), simultaneousSales);
        for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE && result.quantity < requested; i++) {
            SlotStack stack = village.getStorage().getSlot(i).orElse(null);
            if (stack == null || !matcher.test(stack)) continue;
            int count = Math.min(stack.count(), requested - result.quantity);
            UUID origin = source(stack.nbtJson());
            if (origin == null) {
                result.ordinary += unitPrice * count;
            } else {
                VillageFinance source = village.finance().origin(village, origin);
                Cost cost = new Cost(source, stack.itemId());
                long credit = source == null ? 0 : source.recoverable(stack.itemId()) - result.refunds.getOrDefault(cost, 0L);
                long budget = credit + Math.min(Long.MAX_VALUE - credit, commercial - result.margin);
                count = (int) Math.min(count, budget / unitPrice);
                if (count == 0) continue;
                long value = count * unitPrice;
                long payroll = Math.min(credit, value);
                if (payroll > 0) result.refunds.merge(cost, payroll, Long::sum);
                result.margin += value - payroll;
                result.reimbursed += payroll;
            }
            result.takes.add(new Take(i, stack, count));
            result.received.merge(stack.itemId(), count, Math::addExact);
            result.quantity += count;
        }
        return result;
    }

    int quantity() {
        return quantity;
    }

    /** Use the order's base price for every variant and the actual settlement price for cash. */
    void recordTrade(MacroEconomyEngine economy, long basePrice) {
        received.forEach((item, count) -> economy.recordTrade(item, count, basePrice, true, price * count));
    }

    boolean valid(VillageRecord v, long additionalSales) {
        if (v.finance().commercialBalance() < margin - additionalSales
                || !v.finance().canAcquire(received, price)) return false;
        for (var entry : refunds.entrySet()) {
            Cost cost = entry.getKey();
            if (cost.source.recoverable(cost.item) < entry.getValue()) return false;
        }
        for (Take take : takes) {
            if (!take.stack.equals(v.getStorage().getSlot(take.slot).orElse(null))) return false;
        }
        return true;
    }

    boolean commit(VillageRecord village) {
        return commit(village, 0);
    }

    boolean commit(VillageRecord village, long simultaneousSales) {
        if (!valid(village, simultaneousSales)) return false;
        if (simultaneousSales > 0) village.finance().recordSale(simultaneousSales);
        for (Take take : takes) {
            int left = take.stack.count() - take.count;
            village.getStorage().setSlotRaw(take.slot, left == 0 ? null : take.stack.withCount(left));
        }
        received.forEach((item, count) -> village.finance().acquired(item, count, price * count));
        refunds.forEach((cost, amount) -> cost.source.redeem(cost.item, amount));
        village.finance().spend(ordinary + margin);
        // Reimbursed wages can have been spent elsewhere before the goods arrived.
        long cashAfter = village.getVillageBalance() + simultaneousSales - ordinary - margin - reimbursed;
        if (village.finance().commercialBalance() > cashAfter) {
            village.finance().spend(village.finance().commercialBalance() - cashAfter);
        }
        return true;
    }
}
