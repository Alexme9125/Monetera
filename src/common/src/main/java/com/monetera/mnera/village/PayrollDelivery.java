package com.monetera.mnera.village;

import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.LinkedHashMap;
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
    private final Map<Integer, Take> takes = new LinkedHashMap<>();
    private final Map<String, Integer> received = new LinkedHashMap<>();
    private final Map<String, Long> costs = new LinkedHashMap<>();
    private long margin;
    private long ordinary;
    private long reimbursed;

    PayrollDelivery() {}

    /** Actual tag variants supplied for one line, priced independently of other lines. */
    record Part(int quantity, long price, Map<String, Integer> items) {
        void recordTrade(MacroEconomyEngine economy, long base) {
            items.forEach((item, count) -> economy.recordTrade(item, count, base, true, price * count));
        }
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

    /** Remaining matching stock after earlier lines have reserved their inputs. */
    boolean available(VillageRecord village, Predicate<SlotStack> matcher, int needed) {
        for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE; i++) {
            SlotStack stack = village.getStorage().getSlot(i).orElse(null);
            if (stack == null || !matcher.test(stack)) continue;
            Take prior = takes.get(i);
            needed -= stack.count() - (prior == null ? 0 : prior.count);
            if (needed <= 0) return true;
        }
        return false;
    }

    // All cart lines share the same reservations, wage credits and realized commercial receipts.
    Part reserve(VillageRecord village, Predicate<SlotStack> matcher, int requested,
                 long unitPrice, long simultaneousSales) {
        long commercial = Math.addExact(village.finance().commercialBalance(), simultaneousSales);
        var items = new LinkedHashMap<String, Integer>();
        int quantity = 0;
        for (int i = 0; i < CooperationHubStorage.INBOUND_END_EXCLUSIVE && quantity < requested; i++) {
            SlotStack stack = village.getStorage().getSlot(i).orElse(null);
            if (stack == null || !matcher.test(stack)) continue;
            Take prior = takes.get(i);
            int reserved = prior == null ? 0 : prior.count;
            int count = Math.min(stack.count() - reserved, requested - quantity);
            if (count <= 0) continue;
            UUID origin = source(stack.nbtJson());
            if (origin == null) {
                ordinary += unitPrice * count;
            } else {
                VillageFinance source = village.finance().origin(village, origin);
                Cost cost = new Cost(source, stack.itemId());
                long credit = source == null ? 0 : source.recoverable(stack.itemId()) - refunds.getOrDefault(cost, 0L);
                long budget = credit + Math.min(Long.MAX_VALUE - credit, commercial - margin);
                count = (int) Math.min(count, budget / unitPrice);
                if (count == 0) continue;
                long value = count * unitPrice;
                long payroll = Math.min(credit, value);
                if (payroll > 0) refunds.merge(cost, payroll, Long::sum);
                margin += value - payroll;
                reimbursed += payroll;
            }
            takes.put(i, new Take(i, stack, reserved + count));
            received.merge(stack.itemId(), count, Math::addExact);
            costs.merge(stack.itemId(), Math.multiplyExact(unitPrice, count), Math::addExact);
            items.merge(stack.itemId(), count, Math::addExact);
            quantity += count;
        }
        return new Part(quantity, unitPrice, items);
    }

    boolean valid(VillageRecord v, long additionalSales) {
        if (v.finance().commercialBalance() < margin - additionalSales
                || !v.finance().canAcquire(received, costs)) return false;
        for (var entry : refunds.entrySet()) {
            Cost cost = entry.getKey();
            if (cost.source.recoverable(cost.item) < entry.getValue()) return false;
        }
        for (Take take : takes.values()) {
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
        for (Take take : takes.values()) {
            int left = take.stack.count() - take.count;
            village.getStorage().setSlotRaw(take.slot, left == 0 ? null : take.stack.withCount(left));
        }
        received.forEach((item, count) -> village.finance().acquired(item, count, costs.get(item)));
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
