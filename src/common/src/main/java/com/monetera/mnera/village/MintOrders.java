package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.*;
import com.monetera.mnera.core.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One numbered bank consignment per person, shared across machines, dimensions and villages. */
public final class MintOrders {
    private MintOrders() {}
    public static final String BLANK = "mnera:bank_blank";
    public static final String CASE = "mnera:mint_case";
    private static final String KEY = "mnera:commission";
    private static final String FIRST = "mnera:first_fee";
    private static final String FUND = "mnera:issue_budget";
    private static final AccountId BANK = new AccountId("mnera:treasury", "mint");

    public enum Kind {
        FIRST(0, 100, 0, 100), ROUTINE(1, 50, 31, 8), DEVELOPMENT(4, 200, 124, 40);
        public final int sets, face, materials, fee;
        Kind(int sets, int face, int materials, int fee) {
            this.sets = sets;
            this.face = face;
            this.materials = materials;
            this.fee = fee;
        }
    }

    public record Order(String serial, String town, Kind kind) {
        public String stamp() { return kind.name() + "/" + serial; }
    }

    public static Order active(BankAccountManager.PersonalAccount customer) {
        var data = JsonLite.asObject(customer.getExtension(KEY));
        if (data == null) return null;
        try {
            return new Order(UUID.fromString(JsonLite.getString(data,"id","")).toString(),
                    JsonLite.getString(data,"town",""), Kind.valueOf(JsonLite.getString(data,"type","")));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static boolean beginner(BankAccountManager.PersonalAccount customer) {
        return customer.getExtension(FIRST) == null;
    }

    public static long cost(BankAccountManager bank, UUID owner, long cost) {
        return bank.getPersonal(owner).map(p -> Boolean.TRUE.equals(p.getExtension(FIRST)) ? 0L : cost).orElse(cost);
    }

    public static void signed(BankAccountManager bank, UUID owner) {
        var p = bank.getOrCreatePersonal(owner, null);
        p.putExtension(FIRST, false);
        var order = active(p);
        if (order != null && order.kind() == Kind.FIRST) p.putExtension(KEY, null);
    }

    /** Pre-commission saves have the signing player only on partnered village records. */
    public static boolean restoreSigners(BankAccountManager bank, Collection<VillageRecord> villages) {
        boolean changed = false;
        for (var village : villages) {
            UUID owner = village.getOwnerPlayerUuid();
            if (!village.isPartnered() || owner == null) continue;
            if (!beginner(bank.getOrCreatePersonal(owner,null))) continue;
            signed(bank,owner);
            changed = true;
        }
        return changed;
    }

    private static BankAccountManager.CustomAccount budget(BankAccountManager bank) {
        return bank.getOrCreateCustomAccount(BANK, "Mint");
    }

    /** A closing advances once, even when players skip several nights. Outstanding work keeps its reservation. */
    public static void close(BankAccountManager bank, MacroEconomyEngine economy) {
        var fund = budget(bank);
        var previous = JsonLite.asObject(fund.getExtension(FUND));
        long pending = previous == null ? 0 : JsonLite.getLong(previous, "pending", 0);
        long gap = (long) economy.marketCapacity() - economy.totalMoneySupply();
        long cap = economy.computeCpi() >= 1.15 ? 0 : Math.max(0, Math.min(gap, (long) (economy.marketCapacity() * .25)));
        fund.putExtension(FUND, Map.of("left", Math.max(0, cap - pending), "pending", pending));
    }

    private static long quota(BankAccountManager bank, int amount, boolean commit) {
        var fund = budget(bank);
        var data = JsonLite.asObject(fund.getExtension(FUND));
        long left = data == null ? 0 : JsonLite.getLong(data, "left", 0);
        long pending = data == null ? 0 : JsonLite.getLong(data, "pending", 0);
        if (amount > left) return left;
        if (commit) fund.putExtension(FUND, Map.of("left", left - Math.max(0, amount), "pending", Math.max(0, pending + amount)));
        return left;
    }

    public static long allowance(BankAccountManager bank) {
        return quota(bank, 0, false);
    }

    /** A replacement invalidates the older blank and every copy of its output. No metal is charged twice. */
    public static Order issue(BankAccountManager bank, UUID owner, VillageRecord village, Kind kind,
                              boolean replace, BooleanSupplier materials) {
        var customer = bank.getOrCreatePersonal(owner, null);
        var current = active(customer);
        String town = village.getVillageId().toString();
        if (replace) {
            if (current == null || current.kind() != kind) return null;
            town = current.town();
        } else {
            if (current != null) return null;
            if (kind == Kind.FIRST) {
                if (!beginner(customer) || village.isPartnered()) return null;
            } else {
                if (!village.isPartnered() || allowance(bank) < kind.face
                        || kind == Kind.DEVELOPMENT && village.district().projects <= 0) return null;
                if (!materials.getAsBoolean()) return null;
                quota(bank, kind.face, true);
                if (kind == Kind.DEVELOPMENT) village.district().projects--;
            }
        }
        var order = new Order(UUID.randomUUID().toString(), town, kind);
        customer.putExtension(KEY, Map.of("id", order.serial(), "town", order.town(), "type", kind.name()));
        return order;
    }

    /** The first box earns a single non-transferable signing credit, never a cash payment. */
    public static boolean redeem(BankAccountManager bank, LedgerService ledger, UUID owner, VillageRecord town,
                                 String stamp, long tick, BooleanSupplier handOver) {
        var customer = bank.getOrCreatePersonal(owner, null);
        var order = active(customer);
        if (order == null || !order.stamp().equals(stamp)) return false;
        var kind = order.kind();
        if (kind == Kind.FIRST) {
            if (!beginner(customer) || !handOver.getAsBoolean()) return false;
            customer.putExtension(FIRST, true);
            customer.putExtension(KEY, null);
            return true;
        }
        if (!order.town().equals(town.getVillageId().toString())) return false;
        int payment = kind.materials + kind.fee;
        var legs = List.of(
                LedgerLeg.credit(AccountId.personal(owner), payment, TransactionKind.SYSTEM_ADJUST, "Mint", order.serial()),
                LedgerLeg.credit(AccountId.village(town.getVillageId()), kind.face - payment, TransactionKind.SYSTEM_ADJUST, "Mint", order.serial()));
        var result = ledger.executeExact(LedgerTransaction.issuance(order.serial(), legs, tick, "Mint consignment"), () -> {
            if (!order.equals(active(customer)) || !handOver.getAsBoolean()) return false;
            customer.putExtension(KEY, null);
            quota(bank, -kind.face, true);
            return true;
        });
        return result.success();
    }

    // A private non-cash display descriptor for the shared press and recipe viewers.
    // It is never added to the legal tender registry and cannot be withdrawn or deposited.
    private static final com.monetera.mnera.api.currency.LegalTenderSpec SEALED =
            new com.monetera.mnera.api.currency.LegalTenderSpec(CASE, CASE, List.of(), 1, false, false, null, null, 1, null);

    private static MintRecipe recipe(String name, boolean large) {
        return new MintRecipe("mnera:commission/" + name, List.of(MintIngredient.ofItem(BLANK,1)),
                SEALED, 1, large ? 19200 : 4800, large ? 480 : 120, null, !large);
    }

    /** Machine viewers show actual bank jobs only. Legacy price tables are not press inputs. */
    public static List<MintRecipe> recipes(boolean primitive) {
        var regular = recipe("routine", false);
        return primitive ? List.of(regular) : List.of(regular, recipe("development", true));
    }

    /** Only the sealed blank is a valid press input. The bank validates the serial at redemption. */
    public static Optional<MintRecipeRegistry.MatchResult> press(String stamp, int slot, boolean primitive) {
        if (stamp == null || stamp.length() > 64) return Optional.empty();
        int slash = stamp.indexOf('/');
        if (slash < 1) return Optional.empty();
        try {
            Kind kind = Kind.valueOf(stamp.substring(0, slash));
            String serial = UUID.fromString(stamp.substring(slash + 1)).toString();
            if (primitive && kind == Kind.DEVELOPMENT) return Optional.empty();
            var recipe = recipe(serial, kind == Kind.DEVELOPMENT);
            return Optional.of(new MintRecipeRegistry.MatchResult(recipe, slot == 0 ? 1 : 0, slot == 1 ? 1 : 0));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
