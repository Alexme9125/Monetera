package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.event.BankTransactionEvent;
import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.LedgerTransaction;
import com.monetera.mnera.api.ledger.TransactionKind;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.village.IndustryPanel.Action;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class PayrollReserveTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final AccountId personal = AccountId.personal(owner);
    private final BankAccountManager bank = new BankAccountManager();
    private final EconomyEventBus bus = new EconomyEventBus();
    private final VillageRecord a = village();
    private final VillageRecord b = village();
    private final VillageRecord companySite = village();
    private final LedgerService ledger;
    private final AccountId company;

    PayrollReserveTest() {
        bank.getOrCreatePersonal(owner, "Owner");
        bank.deposit(owner, 200, 0, "");
        String id = bank.createCompany(owner, "Owner", "Company").companyId();
        company = AccountId.company(id);
        assertTrue(bank.addCompanyMember(owner, id, member, "Member").success());
        assertTrue(bank.transferToCompany(owner, id, 100, 0, "").success());
        assertTrue(bank.setActiveCompany(owner, id).success());
        companySite.establishPartnership(member, id, 0);
        var villages = Map.of(a.getVillageId(), a, b.getVillageId(), b, companySite.getVillageId(), companySite);
        var economy = new MacroEconomyEngine();
        economy.syncAccountTotals(bank.getTotalCombinedBalance(), 0L, villages.size());
        ledger = new LedgerService(bank, economy, VillageAccountAdapter.fromMap(villages),
                AccountScopeRegistry.createDefault(), bus);
    }

    private VillageRecord village() {
        VillageRecord v = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Test",
                BlockPos3i.ZERO, BiomeStyle.PLAINS);
        v.establishPartnership(owner, null, 0);
        v.setHubDeployed(true);
        v.setLevel(7);
        v.setEmploymentStats(new VillageEmploymentStats(4, 1, 3, true, Map.of(), 1));
        return v;
    }

    private Map<String, Object> snapshot(VillageRecord v, UUID viewer) {
        return VillageLabor.snapshot(v, true, MneraConfig.defaults(), null, 0, bank,
                List.of(a, b, companySite), viewer);
    }

    private Map<String, Object> details(VillageRecord v, UUID viewer) {
        return JsonLite.asObject(snapshot(v, viewer).get("industry"));
    }

    private String change(VillageRecord v, UUID actor, String terms) {
        return VillageLabor.configure(v, true, v.industry().revision() + "/" + terms, bank,
                ledger, 0, 0, id -> 64, actor);
    }

    private void tick(VillageRecord v, long dayTime) {
        VillageLabor.tick(v, bank, ledger, dayTime, dayTime, id -> 64);
    }

    @Test
    void ownerOnlyIndependentAccountSettingsMigrateFromOldSaves() {
        String old = bank.toJson();
        assertFalse(old.contains("payrollReserveUc"));
        assertEquals(0L, BankAccountManager.fromJson(old).payrollReserve(personal).amount());
        assertEquals("reserve_owner", change(a, member, "reserve/0/22"));
        assertEquals("reserve_owner", change(companySite, member, "reserve/0/22"));
        assertEquals("reserve_owner", change(a, null, "reserve/0/22"));
        assertFalse(details(companySite, member).containsKey("balance"));
        assertFalse(details(a, member).containsKey("reserve"));
        for (String malformed : List.of("-1", "+1", " 1", "3.5", "9223372036854775808", "", "1/2")) {
            assertEquals("stale", change(a, owner, "reserve/0/" + malformed));
        }
        assertEquals("reserve_saved", change(a, owner, "reserve/0/50"));
        assertEquals("stale", change(b, owner, "reserve/0/0"));
        assertEquals(50L, details(b, owner).get("reserve"));
        assertEquals("reserve_saved", change(companySite, owner, "reserve/0/" + Long.MAX_VALUE));
        BankAccountManager restored = BankAccountManager.fromJson(bank.toJson());
        assertEquals(50L, restored.payrollReserve(personal).amount());
        assertEquals(Long.MAX_VALUE, restored.payrollReserve(company).amount());
        assertEquals(200L, restored.getTotalCombinedBalance());
        assertEquals("reserve_saved", change(b, owner, "reserve/1/0"));
        assertEquals(0L, bank.payrollReserve(personal).amount());
        assertEquals(Long.MAX_VALUE, bank.payrollReserve(company).amount());
    }

    @Test
    void companyFloorAppliesAcrossSignersWhileVillageReceiptsStayLocal() {
        b.establishPartnership(owner, company.key(), 0);
        assertEquals("reserve_saved", change(b, owner, "reserve/0/90"));
        assertEquals("reserve", change(companySite, member, "3/0/15"));
        assertEquals("ok", change(companySite, member, "2/0/10"));
        assertEquals(90L, bank.getBalance(company));
        assertEquals(100L, bank.getBalance(personal));
        assertEquals(10L, details(b, owner).get("accountDaily"));
        assertEquals(0L, details(b, owner).get("renewalDays"));
        assertEquals(-1L, details(a, owner).get("renewalDays"));
        b.finance().restore(JsonLite.toJson(Map.of("tax", 12, "exports", 34, "grant", 56)), 0);
        assertEquals(12L, details(b, member).get("lastTax"));
        assertEquals(34L, details(b, member).get("lastExports"));
        assertEquals(56L, details(b, member).get("lastGrant"));
        assertEquals(0L, details(companySite, owner).get("lastTax"));
    }

    @Test
    void sharedForecastAndResumptionDoNotRebillPrepaidStock() {
        assertEquals("ok", change(a, owner, "2/0/10"));
        assertEquals("ok", change(b, owner, "2/1/20"));
        assertEquals("ok", change(companySite, owner, "1/1/10"));
        assertEquals("reserve_saved", change(b, owner, "reserve/0/40"));
        assertEquals(70L, details(a, owner).get("balance"));
        assertEquals(10L, details(a, owner).get("dailyCost"));
        assertEquals(30L, details(a, owner).get("accountDaily"));
        assertEquals(1L, details(b, owner).get("renewalDays"));
        assertEquals(9L, details(companySite, owner).get("renewalDays"));
        assertEquals("reserve_saved", change(a, owner, "reserve/1/70"));
        assertEquals(0L, details(b, owner).get("renewalDays"));
        for (VillageRecord v : List.of(a, b)) {
            int batch = (int) details(v, owner).get("quantity");
            assertTrue(batch > 0);
            tick(v, 24_000);
            assertEquals(batch, v.getStorage().getTotalItemCount(CooperationHubStorage.Zone.OUTBOUND));
            tick(v, 24_001);
            assertEquals("reserve", details(v, owner).get("status"));
            assertTrue(v.industry().hired());
            assertFalse((boolean) details(v, owner).get("paid"));
        }
        assertEquals(70L, bank.getBalance(personal));
        assertTrue(ledger.execute(LedgerTransaction.simpleTransfer(null, company, personal,
                30L, TransactionKind.TRANSFER_OUT, 25_000L, "")).success());
        tick(a, 25_001);
        tick(b, 25_001);
        assertTrue((boolean) details(a, owner).get("paid"));
        assertTrue((boolean) details(b, owner).get("paid"));
        assertEquals(70L, bank.getBalance(personal));
        assertEquals(20L, a.getVillageBalance());
        assertEquals(40L, b.getVillageBalance());
        assertEquals(200L, ledger.computeLiveObservedMoneySupply());
    }

    @Test
    void finalFeeSplitCannotOverdrawTheFloorAndOtherSpendingIsUnaffected() {
        assertEquals("reserve_saved", change(a, owner, "reserve/0/90"));
        assertEquals("reserve", change(a, owner, "3/0/15"));
        AccountId tax = AccountId.of(AccountId.SCOPE_TREASURY, "tax");
        var split = bus.subscribe(BankTransactionEvent.Pre.class, 1,
                e -> e.addFeeSplit(personal, tax, 1, TransactionKind.FEE, "fee"));
        assertEquals("reserve", change(a, owner, "2/0/10"));
        assertEquals(100L, bank.getBalance(personal));
        assertEquals(0L, ledger.getBalance(tax));
        assertFalse(a.industry().hired());
        split.unsubscribe();
        assertEquals("ok", change(a, owner, "2/0/10"));
        assertEquals(90L, bank.getBalance(personal));
        assertTrue(ledger.execute(LedgerTransaction.simpleTransfer(null, personal, company,
                50L, TransactionKind.TRANSFER_OUT, 1L, "")).success());
        assertEquals(40L, bank.getBalance(personal));
        assertEquals(90L, bank.payrollReserve(personal).amount());
    }

    @Test
    void editorRejectsInvalidAmountsAndResetsOnCrossVillageUpdates() {
        IndustryPanel ui = new IndustryPanel();
        ui.sync(snapshot(a, member));
        assertFalse(ui.visible(Action.RESERVE));
        assertNull(ui.click(Action.RESERVE));
        assertFalse(ui.editingReserve());
        ui.sync(snapshot(a, owner));
        assertNull(ui.click(Action.RESERVE));
        assertTrue(ui.editingReserve());
        assertFalse(ui.visible(Action.PLUS));
        assertFalse(ui.enabled(Action.APPLY));
        for (String invalid : List.of("-123", "", "9.9", "abc", "9223372036854775808")) {
            ui.setReserveText(invalid);
            assertFalse(ui.enabled(Action.APPLY));
        }
        ui.setReserveText("10");
        assertNull(ui.click(Action.APPLY));
        ui.setReserveText("20");
        assertNull(ui.click(Action.APPLY));
        assertEquals(a.industry().revision() + "/reserve/0/20", ui.click(Action.APPLY));
        ui.click(Action.RESERVE);
        ui.setReserveText("30");
        ui.click(Action.APPLY);
        assertEquals("reserve_saved", change(b, owner, "reserve/0/50"));
        ui.sync(snapshot(a, owner));
        assertFalse(ui.editingReserve());
        assertNull(ui.click(Action.APPLY));
        assertEquals(50L, details(a, owner).get("reserve"));
    }
}
