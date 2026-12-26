package com.monetera.mnera.village;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.CompanyPermissionPolicy;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.MneraConfig;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Shared payroll and confirmation rules for local and remote managers on both loaders. */
public final class VillageLabor {
    private VillageLabor() {}

    /** Includes employment settings in the same per-village update as the contract shortlist. */
    public static Map<String, Object> snapshot(VillageRecord village, boolean manager, MneraConfig config,
            Function<String, Collection<String>> tags, long dayTime) {
        return snapshot(village, manager, config, tags, dayTime, null, null, null);
    }

    /** Includes the signed account's payroll details only when its owner is viewing the village. */
    public static Map<String, Object> snapshot(VillageRecord village, boolean manager, MneraConfig config,
            Function<String, Collection<String>> tags, long dayTime, BankAccountManager bank,
            Collection<VillageRecord> villages, UUID actor) {
        Map<String, Object> view = new LinkedHashMap<>(village.projects().snapshot(village, manager, config, tags));
        Map<String, Object> industry = new LinkedHashMap<>(village.industry().snapshot(village, dayTime));
        industry.put("manager", manager && village.isPartnered() && village.isHubDeployed());
        industry.put("level", village.getLevel());
        industry.put("company", village.getCompanyAccountId() != null);
        VillageFinance.Statement lastWeek = village.finance().lastWeek();
        industry.put("lastTax", lastWeek.tax());
        industry.put("lastExports", lastWeek.exports());
        industry.put("lastGrant", lastWeek.grant());
        AccountId account = payer(village);
        if (manager && village.isPartnered() && village.isHubDeployed()
                && bank != null && bank.canManagePayrollReserve(account, actor)) {
            long otherDaily = 0;
            for (VillageRecord other : villages) {
                if (village.getVillageId().equals(other.getVillageId()) || !other.industry().hired()
                        || !account.equals(payer(other))) continue;
                otherDaily = addCost(otherDaily, other.industry().estimatedDailyCost(other));
            }
            BankAccountManager.PayrollReserve reserve = bank.payrollReserve(account);
            long balance = bank.getBalance(account);
            long daily = addCost(otherDaily, village.industry().estimatedDailyCost(village));
            industry.put("canReserve", true);
            industry.put("reserve", reserve.amount());
            industry.put("reserveRevision", reserve.revision());
            industry.put("balance", balance);
            industry.put("otherDaily", otherDaily);
            industry.put("accountDaily", daily);
            industry.put("renewalDays", renewalDays(balance, reserve.amount(), daily));
        }
        view.put("industry", industry);
        view.put("planning", village.planning().snapshot(village, actor, manager));
        return view;
    }

    static long addCost(long existing, long added) {
        return existing + Math.min(Long.MAX_VALUE - existing, added);
    }

    /** Number of whole future shifts affordable across this account. A negative value means no payroll. */
    public static long renewalDays(long balance, long reserve, long daily) {
        if (daily <= 0L) return -1L;
        return Math.max(0L, balance - reserve) / daily;
    }

    private static AccountId payer(VillageRecord v) {
        if (v.getCompanyAccountId() != null) return AccountId.company(v.getCompanyAccountId());
        return v.getOwnerPlayerUuid() == null ? null : AccountId.personal(v.getOwnerPlayerUuid());
    }

    /** Validates a hire. A caller without an authenticated actor cannot edit account settings. */
    public static String configure(VillageRecord v, boolean manager, String request,
            BankAccountManager bank, LedgerService ledger, long dayTime, long now, ToIntFunction<String> stackLimit) {
        return configure(v, manager, request, bank, ledger, dayTime, now, stackLimit, null);
    }

    /** Processes a confirmed order or a separate account-level reserve edit. The actor is server supplied. */
    public static String configure(VillageRecord v, boolean manager, String request,
            BankAccountManager bank, LedgerService ledger, long dayTime, long now,
            ToIntFunction<String> stackLimit, UUID actor) {
        if (!manager || !v.isPartnered() || !v.isHubDeployed()) return "not_owner";
        if (request == null || request.length() > 96) return "stale";
        String[] parts = request.split("/", -1);
        if (parts.length != 4 || !v.industry().revision().equals(parts[0])) return "stale";
        if ("reserve".equals(parts[1])) {
            AccountId account = payer(v);
            if (!bank.canManagePayrollReserve(account, actor)) return "reserve_owner";
            if (!parts[2].matches("[0-9]{1,19}") || !parts[3].matches("[0-9]{1,19}")) return "stale";
            try {
                return bank.setPayrollReserve(account, actor, Long.parseLong(parts[2]), Long.parseLong(parts[3]))
                        ? "reserve_saved" : "stale";
            } catch (NumberFormatException ex) {
                return "stale";
            }
        }
        if (!"1".equals(parts[2]) && !"0".equals(parts[2])) return "stale";
        int workers;
        try {
            workers = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return "stale";
        }
        boolean manufacturing = "1".equals(parts[2]);
        if (workers < 0 || !Long.toString(workers * VillageIndustry.wage(manufacturing)).equals(parts[3])) return "stale";
        if (workers > 0 && (!v.canGenerateOrders() || workers > v.industry().available(v))) return "workforce";
        return v.industry().configureWithPayroll(v, workers, manufacturing, dayTime, stackLimit,
                amount -> pay(v, bank, ledger, now, amount));
    }

    /** Advances paid work even after automatic renewal was disabled. */
    public static boolean tick(VillageRecord v, BankAccountManager bank, LedgerService ledger, long dayTime,
            long now, ToIntFunction<String> stackLimit) {
        if (!v.isPartnered() || !v.isHubDeployed()) return false;
        return v.industry().tickWithPayroll(v, dayTime, stackLimit, amount -> pay(v, bank, ledger, now, amount));
    }

    private static String pay(VillageRecord v, BankAccountManager bank, LedgerService ledger, long now, long amount) {
        AccountId payer = payer(v);
        if (amount <= 0 || !v.canGenerateOrders() || !v.isHubDeployed() || payer == null) return "unavailable";
        String companyId = v.getCompanyAccountId();
        if (companyId != null) {
            var company = bank.getCompany(companyId).orElse(null);
            if (company == null || !CompanyPermissionPolicy.Holder.evaluate(null, company, company.ownerUuid(),
                    CompanyPermissionPolicy.CompanyAction.TRADE, amount).allowed()) return "unavailable";
        }
        long balance = ledger.getBalance(payer);
        if (balance < amount) return "funds";
        if (balance - amount < bank.payrollReserve(payer).amount()) return "reserve";
        var receipt = ledger.execute(LedgerTransaction.simpleTransfer(null, payer, AccountId.village(v.getVillageId()),
                amount, TransactionKind.VILLAGE_WAGES, now, v.getVillageName()));
        if (receipt.success()) return "ok";
        return "status.mnera.industry.reserve".equals(receipt.errorKey()) ? "reserve" : "funds";
    }
}
