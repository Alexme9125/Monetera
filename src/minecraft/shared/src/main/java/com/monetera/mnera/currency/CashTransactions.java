package com.monetera.mnera.currency;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.CurrencyDenomination;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Server-only physical cash planning shared by the five loaders. */
public final class CashTransactions {
    private final LegalTenderRegistry tenders = LegalTenderRegistry.global();
    private final Function<ItemStack, String> itemId;
    private final Function<String, ItemStack> resolve;
    private final Predicate<String> loaded;

    /** Binds loader-specific registry lookups, never retaining player or world instances. */
    public CashTransactions(Function<ItemStack, String> itemId, Function<String, ItemStack> resolve,
            Predicate<String> loaded) {
        this.itemId = itemId;
        this.resolve = resolve;
        this.loaded = loaded;
    }

    private boolean available(String id) {
        ItemStack stack = resolve.apply(id);
        return !stack.isEmpty() && id.equals(itemId.apply(stack));
    }

    /** Returns a new, fully resolved plan, or an empty list if any UC would be lost. */
    public List<ItemStack> payout(long amount) {
        if (amount <= 0L) return List.of();
        try {
            return materialize(tenders.decomposeToItemIds(amount, loaded, this::available), amount);
        } catch (ArithmeticException unrepresentableCount) {
            return List.of();
        }
    }

    /** Resolves a requested denomination through the live registry, including disabled overrides. */
    public List<ItemStack> payout(LegalTenderSpec spec, int count) {
        if (count < 1 || spec.faceValueUc() > CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC / count)
            return List.of();
        return tenders.payoutItem(spec, loaded, this::available)
                .map(id -> materialize(Map.of(id, count), spec.faceValueUc() * count)).orElse(List.of());
    }

    private List<ItemStack> materialize(Map<String, Integer> counts, long amount) {
        List<ItemStack> result = new ArrayList<>();
        for (var e : counts.entrySet()) {
            ItemStack sample = resolve.apply(e.getKey());
            var spec = tenders.findByItemId(e.getKey()).orElse(null);
            if (sample.isEmpty() || spec == null || !spec.dispensable()) return List.of();
            int limit = Math.min(64, Math.min(spec.maxStackSize(), sample.getMaxStackSize()));
            int left = e.getValue();
            if (limit < 1 || left <= 0 || spec.faceValueUc() > amount / left) return List.of();
            amount -= spec.faceValueUc() * left;
            // Refuse pathological datapacks that would create millions of item entities.
            if ((left + (long) limit - 1) / limit > 4096 - result.size()) return List.of();
            while (left > 0) {
                ItemStack part = sample.copy();
                part.setCount(Math.min(left, limit));
                result.add(part);
                left -= part.getCount();
            }
        }
        return amount == 0 ? result : List.of();
    }

    /** Delivers each planned stack once, dropping only the remainder of a full inventory. */
    public static void give(Player player, List<ItemStack> stacks) {
        for (ItemStack stack : stacks) give(player, stack);
    }

    /** Inventory.add can return true after accepting only part of the stack. */
    public static void give(Player player, ItemStack stack) {
        player.getInventory().add(stack);
        if (!stack.isEmpty()) player.drop(stack, false);
    }

    /** Checked value of eligible cash in one slot. */
    public long value(ItemStack stack) {
        return stack.isEmpty() ? 0 : tenders.depositValue(itemId.apply(stack), stack.getCount());
    }

    /** Non-mutating cash preview. An unrepresentable inventory is never offered as a budget. */
    public long availableCash(Player player, Container box, int slot) {
        try {
            long total = box == null ? 0 : value(box.getItem(slot));
            var inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                total = Math.addExact(total, value(inventory.getItem(i)));
            }
            return total;
        } catch (ArithmeticException overflow) {
            return 0;
        }
    }

    private record Take(Container container, int slot, ItemStack stack, int count) {
        void apply() {
            stack.shrink(count);
            if (stack.isEmpty()) container.setItem(slot, ItemStack.EMPTY);
            container.setChanged();
        }
    }

    /** Result of an ATM operation, including the amount to record as physical cash removed. */
    public record Deposit(long amount, String error) {}

    /** Checks the complete eligible set with exact arithmetic before touching balances or items. */
    public Deposit deposit(Player player, Container atm, int slot, boolean all, BankAccountManager bank, long time) {
        var inventory = player.getInventory();
        List<Take> takes = new ArrayList<>();
        long total = 0;
        try {
            for (int i = -1; i < (all ? inventory.getContainerSize() : 0); i++) {
                Container container = i < 0 ? atm : inventory;
                int index = i < 0 ? slot : i;
                ItemStack stack = container.getItem(index);
                long amount = value(stack);
                if (amount == 0) continue;
                total = Math.addExact(total, amount);
                takes.add(new Take(container, index, stack, stack.getCount()));
            }
            Math.addExact(bank.getActiveBalance(player.getUUID()), total);
        } catch (ArithmeticException overflow) {
            return new Deposit(0, "status.mnera.atm.invalid_amount");
        }
        if (total == 0) return new Deposit(0, "status.mnera.atm.invalid_amount");
        var result = bank.deposit(player.getUUID(), total, time, all ? "ATM Deposit All" : "ATM Deposit");
        if (!result.success()) return new Deposit(0, result.errorKey());
        takes.forEach(Take::apply);
        return new Deposit(total, null);
    }

    /** Selects cash and preflights exact change before shrinking a single stack.
     * A negative slot scans all slots of the optional cash container.
     */
    public boolean collect(Player player, Container box, int slot, long amount) {
        if (amount <= 0) return true;
        var inventory = player.getInventory();
        List<Take> takes = new ArrayList<>();
        List<ItemStack> change = List.of();
        long due = amount;
        int boxSlots = box == null || box == inventory ? 0 : slot < 0 ? box.getContainerSize() : 1;
        for (int pass = 0; pass < 2 && due > 0; pass++) {
            for (int i = -boxSlots; i < inventory.getContainerSize() && due > 0; i++) {
                Container container = i < 0 ? box : inventory;
                int index = i >= 0 ? i : slot < 0 ? i + boxSlots : slot;
                ItemStack stack = container.getItem(index);
                if (stack.isEmpty()) continue;
                long unit = tenders.depositValue(itemId.apply(stack), 1);
                if (unit <= 0) continue;
                if (pass == 0) {
                    int take = (int) Math.min(stack.getCount(), due / unit);
                    if (take > 0) {
                        takes.add(new Take(container, index, stack, take));
                        due -= unit * take;
                    }
                } else if (unit > due) {
                    boolean exhausted = takes.stream().anyMatch(t -> t.stack() == stack && t.count() == stack.getCount());
                    if (exhausted) continue;
                    change = payout(unit - due);
                    if (change.isEmpty()) continue;
                    takes.add(new Take(container, index, stack, 1));
                    due = 0;
                }
            }
        }
        if (due != 0) return false;
        takes.forEach(Take::apply);
        give(player, change);
        return true;
    }
}
