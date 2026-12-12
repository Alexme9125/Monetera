package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

final class VillageIndustryTest {
    private static final long DAY = SupplyCycleClock.TICKS_PER_DAY;
    private static final ToIntFunction<String> VANILLA = id -> id.startsWith("minecraft:") ? 64 : 0;
    private static final LongPredicate NO_PAYMENT = amount -> fail("Unexpected charge " + amount);

    private VillageRecord village(int id, int level) {
        VillageRecord village = new VillageRecord(new UUID(0, id), "minecraft:overworld", "Harbor",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.setLevel(level);
        village.establishPartnership(new UUID(1, 1), null, 100L);
        village.setHubDeployed(true);
        village.setEmploymentStats(new VillageEmploymentStats(5, 2, 3, true, Map.of(), 1));
        return village;
    }

    private Map<String, Object> view(VillageRecord village) {
        return village.industry().snapshot(village, 0);
    }

    private long stock(VillageRecord village) {
        return village.getStorage().getTotalItemCount(CooperationHubStorage.Zone.OUTBOUND);
    }

    @Test
    void originalDrawIsStableAndManufacturingNeverReplacesIt() {
        Set<Object> origins = new HashSet<>();
        for (int id = 0; id < 12; id++) {
            VillageRecord v = village(id, 6);
            VillageIndustry orders = v.industry();
            Object origin = view(v).get("original");
            origins.add(origin);
            assertEquals(origin, view(village(id, 7)).get("original"));
            assertEquals("locked", orders.configure(v, 1, true, 0, VANILLA, NO_PAYMENT));
            assertFalse(orders.hired());
            v.setLevel(7);
            String before = orders.revision();
            assertEquals("ok", orders.configure(v, 0, true, 0, VANILLA, NO_PAYMENT));
            assertNotEquals(before, orders.revision());
            assertEquals("manufacturing", view(v).get("trait"));
            orders.restore(JsonLite.toJson(orders.save()));
            assertEquals(origin, view(v).get("original"));
            assertEquals("manufacturing", view(v).get("trait"));
            assertEquals("ok", orders.configure(v, 0, false, 0, VANILLA, NO_PAYMENT));
            assertEquals(origin, view(v).get("trait"));
            orders.restore("");
            assertEquals(origin, view(v).get("trait"));
        }
        assertEquals(Set.of("mining", "agriculture", "crafts"), origins);
    }

    @Test
    void eligibleResidentsAndOverlappingVillagesNeverDoubleCount() {
        VillageRecord a = village(1, 1);
        VillageRecord b = village(2, 1);
        b.setHubPos(new BlockPos3i(96, 64, 0));
        BlockPos3i tie = new BlockPos3i(48, 64, 0);
        assertTrue(VillageIndustry.belongsTo(a, List.of(b, a), tie));
        assertFalse(VillageIndustry.belongsTo(b, List.of(a, b), tie));
        assertFalse(VillageIndustry.belongsTo(a, List.of(a, b), tie.offset(1, 0, 0)));
        assertTrue(VillageIndustry.belongsTo(b, List.of(b, a), tie.offset(1, 0, 0)));
        a.setDimensionId("minecraft:the_end");
        assertTrue(VillageIndustry.belongsTo(b, List.of(a, b), tie));

        UUID mayor = UUID.randomUUID();
        b.setEmploymentStats(VillageEmploymentStats.computeFromSnapshots(List.of(
                new VillageEmploymentStats.VillagerSnapshot(mayor, true, false, "minecraft:none"),
                new VillageEmploymentStats.VillagerSnapshot(UUID.randomUUID(), false, false, "minecraft:none"),
                new VillageEmploymentStats.VillagerSnapshot(UUID.randomUUID(), true, true, "minecraft:nitwit"),
                new VillageEmploymentStats.VillagerSnapshot(UUID.randomUUID(), true, false, "minecraft:farmer"),
                new VillageEmploymentStats.VillagerSnapshot(UUID.randomUUID(), true, false, "minecraft:none")),
                mayor, 10));
        assertEquals(2, VillageIndustry.capacity(b));
        b.industry().updateWorkforce(1);
        assertEquals(1, b.industry().available(b));
        assertEquals("workforce", b.industry().configure(b, 2, false, 0, VANILLA, NO_PAYMENT));
        assertEquals("workforce", b.industry().configure(b, -1, false, 0, VANILLA, NO_PAYMENT));
    }

    @Test
    void prepaymentPrecedesWorkAndOutputScalesLinearly() {
        for (int id = 0; id < 3; id++) {
            VillageRecord single = village(id, 1);
            VillageRecord crew = village(id, 1);
            assertEquals("ok", single.industry().configure(single, 1, false, 0, VANILLA, cost -> cost == 5));
            assertEquals("ok", crew.industry().configure(crew, 3, false, 0, VANILLA, cost -> {
                assertEquals(0, stock(crew));
                assertFalse(crew.industry().tick(crew, 0, VANILLA, NO_PAYMENT));
                return cost == 15;
            }));
            int each = (int) view(single).get("quantity");
            assertTrue(each >= 4);
            assertEquals(view(single).get("item"), view(crew).get("item"));
            assertEquals(3 * each, view(crew).get("quantity"));
            assertEquals(0, stock(crew));
            String paid = crew.industry().revision();
            for (int quarter = 1; quarter <= 4; quarter++) {
                long at = DAY * quarter / 4;
                assertTrue(crew.industry().tick(crew, at, VANILLA, NO_PAYMENT));
                assertEquals(3L * each * quarter / 4, stock(crew));
                if (quarter < 4) assertFalse(crew.industry().tick(crew, at, VANILLA, NO_PAYMENT));
            }
            assertNotEquals(paid, crew.industry().revision());
            assertEquals(0, crew.getStorage().getTotalItemCount(CooperationHubStorage.Zone.INBOUND));
        }
    }

    @Test
    void changingTheNextOrderAndRestartingCannotRerollOrRechargeTheCurrentBatch() {
        VillageRecord v = village(1, 7);
        VillageIndustry orders = v.industry();
        AtomicLong paid = new AtomicLong();
        LongPredicate transfer = cost -> paid.addAndGet(cost) > 0;
        assertEquals("ok", orders.configure(v, 2, false, 0, VANILLA, transfer));
        Object oldTrait = view(v).get("trait");
        Object item = view(v).get("item");
        int size = (int) view(v).get("quantity");
        orders.tick(v, DAY / 2, VANILLA, NO_PAYMENT);
        assertEquals("ok", orders.configure(v, 3, true, DAY / 2, VANILLA, NO_PAYMENT));
        String revision = orders.revision();
        orders.restore(JsonLite.toJson(orders.save()));
        assertNotEquals(revision, orders.revision());
        assertEquals(oldTrait, view(v).get("batchTrait"));
        assertEquals(10L, view(v).get("batchCost"));
        assertEquals(30L, view(v).get("dailyCost"));
        assertEquals(size / 2, view(v).get("delivered"));
        assertEquals(item, view(v).get("item"));
        orders.tick(v, 0, VANILLA, NO_PAYMENT);
        assertEquals(size / 2, stock(v));
        orders.tick(v, 100 * DAY, VANILLA, NO_PAYMENT);
        assertEquals(size, stock(v));
        assertEquals(10L, paid.get());
        v.industry().updateWorkforce(1);
        assertTrue(orders.tick(v, 100 * DAY + 1, VANILLA, transfer));
        assertEquals(20L, paid.get());
        assertEquals(1, view(v).get("batchWorkers"));
        assertEquals("manufacturing", view(v).get("batchTrait"));
        assertTrue(view(v).get("item").toString().startsWith("minecraft:"));
        assertEquals("ok", orders.configure(v, 0, true, 100 * DAY + 2, VANILLA, NO_PAYMENT));
        assertFalse(orders.hired());
        assertTrue((boolean) view(v).get("paid"));
        orders.tick(v, 102 * DAY, VANILLA, NO_PAYMENT);
        assertFalse((boolean) view(v).get("paid"));
        assertFalse(orders.tick(v, 103 * DAY, VANILLA, NO_PAYMENT));
    }

    @Test
    void fullAfterPaymentKeepsUndeliveredUnitsAcrossRestartAndRelocation() {
        VillageRecord v = village(2, 7);
        VillageIndustry orders = v.industry();
        CooperationHubStorage storage = v.getStorage();
        for (int slot = 500; slot < 1000; slot++) storage.setSlotRaw(slot, SlotStack.of("minecraft:apple", 64));
        ToIntFunction<String> singletons = id -> 1;
        assertEquals("full", orders.configure(v, 3, true, 0, singletons, NO_PAYMENT));
        storage.setSlotRaw(500, null);
        assertEquals("full", orders.configure(v, 3, true, 0, singletons, NO_PAYMENT));
        storage.clearAll();
        assertEquals("ok", orders.configure(v, 3, true, 0, singletons, amount -> amount == 30));
        int total = (int) view(v).get("quantity");
        String item = (String) view(v).get("item");
        assertTrue(item.startsWith("mhera:"));
        for (int slot = 501; slot < 1000; slot++) storage.setSlotRaw(slot, SlotStack.of("minecraft:apple", 64));
        v.setHubDeployed(false);
        assertFalse(orders.tick(v, DAY, singletons, NO_PAYMENT));
        v.setHubDeployed(true);
        assertTrue(orders.tick(v, DAY, singletons, NO_PAYMENT));
        assertEquals(1, storage.countInOutbound(item));
        assertEquals(total - 1, view(v).get("pending"));
        assertEquals("full", view(v).get("status"));
        v.terminatePartnership();
        orders.restore(JsonLite.toJson(orders.save()));
        assertFalse(orders.hired());
        v.establishPartnership(UUID.randomUUID(), null, 0);
        v.setHubDeployed(true);
        for (int slot = 501; slot < 500 + total; slot++) storage.setSlotRaw(slot, null);
        orders.tick(v, 2 * DAY, VANILLA, NO_PAYMENT);
        assertEquals("unavailable", view(v).get("status"));
        orders.tick(v, 2 * DAY, singletons, NO_PAYMENT);
        assertEquals(total, storage.countInOutbound(item));
        for (int slot = 500; slot < 500 + total; slot++) assertEquals(1, storage.getSlot(slot).orElseThrow().count());
        assertFalse(orders.tick(v, 3 * DAY, singletons, NO_PAYMENT));
    }

    @Test
    void failedPaymentOrMissingLaborNeverProducesGoods() {
        VillageRecord v = village(1, 3);
        VillageIndustry orders = v.industry();
        assertEquals("unavailable", orders.configure(v, 3, false, 0, id -> 0, NO_PAYMENT));
        assertEquals("funds", orders.configure(v, 3, false, 0, VANILLA, ignored -> false));
        assertFalse(orders.hired());
        assertFalse(orders.tick(v, DAY, VANILLA, NO_PAYMENT));
        assertEquals(0, stock(v));
        assertEquals("ok", orders.configure(v, 3, false, DAY, VANILLA, amount -> amount == 15));
        orders.tick(v, 2 * DAY, VANILLA, NO_PAYMENT);
        long paidOutput = stock(v);
        orders.updateWorkforce(0);
        orders.tick(v, 3 * DAY, VANILLA, NO_PAYMENT);
        assertEquals("workforce", view(v).get("status"));
        orders.updateWorkforce(3);
        orders.tick(v, 4 * DAY, VANILLA, ignored -> false);
        assertEquals("funds", view(v).get("status"));
        assertEquals(paidOutput, stock(v));
        assertTrue(orders.tick(v, 10 * DAY, VANILLA, amount -> amount == 15));
        assertEquals(paidOutput, stock(v));
    }

    @Test
    void payrollMovesOnlySignedAccountFundsOnceAndRechecksRenewal() {
        for (boolean company : List.of(false, true)) {
            VillageRecord v = village(1, 7);
            UUID owner = v.getOwnerPlayerUuid();
            BankAccountManager bank = new BankAccountManager();
            bank.getOrCreatePersonal(owner, "Harbor");
            String guild = bank.createCompany(owner, "Harbor", "Harbor Guild").companyId();
            assertTrue(bank.deposit(owner, 80L, 1, "test").success());
            assertTrue(bank.transferToCompany(owner, guild, 40L, 2, "test").success());
            // The active wallet must never override the account that signed the village contract.
            assertTrue(bank.setActiveCompany(owner, company ? null : guild).success());
            v.establishPartnership(owner, company ? guild : null, 0L);
            AccountId payer = company ? AccountId.company(guild) : AccountId.personal(owner);
            AccountId other = company ? AccountId.personal(owner) : AccountId.company(guild);
            MacroEconomyEngine economy = new MacroEconomyEngine();
            economy.syncAccountTotals(bank.getTotalCombinedBalance(), v.getVillageBalance(), 1);
            LedgerService ledger = new LedgerService(bank, economy,
                    VillageAccountAdapter.fromMap(Map.of(v.getVillageId(), v)),
                    AccountScopeRegistry.createDefault(), new EconomyEventBus());

            String token = v.industry().revision();
            String hire = token + "/3/1/30";
            assertEquals("not_owner", VillageLabor.configure(v, false, hire, bank, ledger, 0, 0, VANILLA));
            assertEquals("workforce", VillageLabor.configure(v, true, token + "/5/1/50", bank, ledger, 0, 0, VANILLA));
            for (String forged : List.of("/3/1/1", "/3/2/30", "/-3/1/-30", "/3/0/30", "/4/1/30")) {
                assertEquals("stale", VillageLabor.configure(v, true, token + forged, bank, ledger, 0, 0, VANILLA));
            }
            assertEquals(100L, v.getVillageBalance());
            assertEquals(40L, ledger.getBalance(payer));
            assertEquals("ok", VillageLabor.configure(v, true, hire, bank, ledger, 0, 0, VANILLA));
            var history = bank.getTransactionLogs(payer);
            var payroll = history.get(history.size() - 1);
            assertEquals(BankAccountManager.TransactionType.VILLAGE_WAGES, payroll.type());
            assertEquals(-30L, payroll.delta());
            assertEquals(v.getVillageName(), payroll.memo());
            assertEquals("stale", VillageLabor.configure(v, true, hire, bank, ledger, 0, 0, VANILLA));
            assertEquals(130L, v.getVillageBalance());
            assertEquals(10L, ledger.getBalance(payer));
            assertEquals(0L, stock(v));
            assertTrue(VillageLabor.tick(v, bank, ledger, DAY, DAY, VANILLA));
            long firstOutput = stock(v);
            assertTrue(firstOutput > 0);
            assertTrue(VillageLabor.tick(v, bank, ledger, DAY + 1, DAY + 1, VANILLA));
            assertEquals("funds", view(v).get("status"));
            assertEquals(130L, v.getVillageBalance());
            assertEquals(10L, ledger.getBalance(payer));
            assertEquals(40L, ledger.getBalance(other));

            String old = v.industry().revision();
            v.industry().updateWorkforce(1);
            assertTrue(VillageLabor.tick(v, bank, ledger, 2 * DAY, 2 * DAY, VANILLA));
            assertEquals(140L, v.getVillageBalance());
            assertEquals(0L, ledger.getBalance(payer));
            assertEquals(firstOutput, stock(v));
            assertEquals("stale", VillageLabor.configure(v, true, old + "/0/1/0", bank, ledger, 2 * DAY, 2 * DAY, VANILLA));
            String stop = v.industry().revision() + "/0/1/0";
            assertEquals("ok", VillageLabor.configure(v, true, stop, bank, ledger, 2 * DAY, 2 * DAY, VANILLA));
            assertFalse(v.industry().hired());
            assertTrue(VillageLabor.tick(v, bank, ledger, 3 * DAY, 3 * DAY, VANILLA));
            assertTrue(stock(v) > firstOutput);
            assertFalse(VillageLabor.tick(v, bank, ledger, 4 * DAY, 4 * DAY, VANILLA));
            assertEquals(40L, ledger.getBalance(other));
            assertEquals(180L, ledger.computeLiveObservedMoneySupply());
            assertEquals(180L, economy.totalMoneySupply());
        }
    }

    @Test
    void levelRaisesRarityWithoutGrantingEndgameMaterials() {
        Set<String> basic = new HashSet<>(), advanced = new HashSet<>();
        for (int level : List.of(1, 10)) {
            VillageRecord v = village(0, level);
            for (int day = 0; day < 80; day++) {
                assertEquals("ok", v.industry().configure(v, 1, false, day * DAY, VANILLA, fee -> fee == 5L));
                String product = (String) view(v).get("item");
                (level == 1 ? basic : advanced).add(product);
                v.industry().tick(v, (day + 1) * DAY, VANILLA, NO_PAYMENT);
            }
        }
        assertEquals(Set.of("minecraft:gravel", "minecraft:stone", "minecraft:cobblestone"), basic);
        assertTrue(advanced.containsAll(basic));
        assertTrue(advanced.containsAll(Set.of("minecraft:raw_iron", "minecraft:lapis_lazuli", "minecraft:coal")));
        assertFalse(advanced.contains("minecraft:diamond"));
    }
}
