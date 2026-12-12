package com.monetera.mnera.core;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.MacroMarketEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeeklyPricesTest {
    private static final long WEEK = 168_000;
    private static final String FOOD = "minecraft:bread";

    private MacroEconomyEngine fresh() {
        var e = new MacroEconomyEngine().setMacroEventRegistry(new MacroEventRegistry());
        e.setMarketCapacity(100_000);
        e.recordMinting(100_000);
        e.advanceDemandCycle(0);
        return e;
    }

    @Test
    void moneyIsConservedAndInactiveDepositsHaveLimitedLastingImpact() {
        var e = fresh();
        for (int w = 1; w <= 52; w++) {
            e.recordCashDepositedToBank(50_000);
            e.recordCashWithdrawnFromBank(50_000);
            e.recordCashPaidToVillage(50_000);
            e.recordVillagePaidCash(50_000);
            e.advanceDemandCycle(w * WEEK);
            assertEquals(100_000, e.totalMoneySupply());
            assertEquals(1, e.computeCpi(), 1e-12);
            assertEquals(0, e.marketWeek().netIssuance());
            assertEquals(0, e.marketWeek().tradeBalance());
        }
        e.recordMinting(100_000_000);
        e.recordCashDepositedToBank(100_000_000);
        assertEquals(1, e.computeCpi());
        e.advanceDemandCycle(53 * WEEK);
        double impulse = e.marketWeek().issuancePressure();
        assertEquals(100_000_000, e.marketWeek().netIssuance());
        e.advanceDemandCycle(54 * WEEK);
        e.advanceDemandCycle(55 * WEEK);
        assertEquals(impulse / 2, e.marketWeek().issuancePressure(), 1e-12);
        for (int w = 56; w <= 520; w++) e.advanceDemandCycle(w * WEEK);
        assertEquals(1.09979, e.computeCpi(), 0.00001);
        assertEquals(100_100_000, e.totalMoneySupply());
        assertEquals(48, e.history().size());
        e.recordTrade(FOOD, 30_000, 3, false, 140_000);
        e.advanceDemandCycle(521 * WEEK);
        assertTrue(e.computeCpi() > 1.10);
        assertEquals(-140_000, e.marketWeek().tradeBalance());
    }

    @Test
    void weeklyUpdateRunsOnceAcrossVillagesClockRewindAndReload() {
        var e = fresh();
        e.recordMinting(23_000);
        e.recordTrade(FOOD, 20, 8, true, 71);
        e.recordTrade("minecraft:iron_ingot", 4, 12, false, 55);
        assertTrue(e.advanceDemandCycleIfDue(WEEK-1, WEEK).isEmpty());
        var restored = MacroEconomyEngine.fromJson(e.toJson(), MneraConfig.defaults());
        restored.finishLoadingAccounts();
        for (var model : List.of(e, restored)) {
            assertTrue(model.advanceDemandCycleIfDue(WEEK, WEEK).isPresent());
            assertEquals(16, model.marketWeek().tradeBalance());
            assertEquals(23_000, model.marketWeek().netIssuance());
            assertEquals(100_000, model.marketCapacity());
            assertTrue(model.advanceDemandCycleIfDue(WEEK, WEEK).isEmpty());
            assertTrue(model.advanceDemandCycleIfDue(10, WEEK).isEmpty());
            assertEquals(2, model.history().size());
            assertTrue(model.advanceDemandCycleIfDue(WEEK + 10, WEEK).isPresent());
            assertEquals(0, model.marketWeek().netIssuance());
            assertEquals(0, model.marketWeek().tradeBalance());
        }
        assertEquals(e.marketWeek(), restored.marketWeek());
        assertEquals(e.history(), restored.history());
        var second = MacroEconomyEngine.fromJson(restored.toJson(), MneraConfig.defaults());
        for (int i = 2; i < 12; i++) {
            restored.advanceDemandCycle(WEEK * i + 10);
            second.advanceDemandCycle(WEEK * i + 10);
            assertEquals(restored.marketWeek(), second.marketWeek());
        }
    }

    @Test
    void alternatingAndSameWeekResalesCannotAccumulateADownwardPriceRatchet() {
        var balanced = fresh();
        var alternating = fresh();
        for (int w = 1; w <= 520; w++) {
            balanced.recordTrade(FOOD, 1_000_000, 30, false, 100);
            balanced.recordTrade(FOOD, 1_000_000, 30, true, 105);
            balanced.advanceDemandCycle(w * WEEK);
            assertEquals(5, balanced.marketWeek().tradeBalance());
            assertEquals(1, balanced.computeCpi(), 1e-12);
            double before = alternating.computeCpi();
            alternating.recordTrade(FOOD, 1_000_000, 30, w % 2 == 1);
            alternating.advanceDemandCycle(w * WEEK);
            assertTrue(alternating.computeCpi() / before >= 1.0/1.05 - 1e-12);
            assertTrue(alternating.computeCpi() / before <= 1.05 + 1e-12);
        }
        assertEquals(1, alternating.computeCpi(), 1e-10);
    }

    @Test
    void onlyExplicitWorldEventsOverrideOrdinaryLimitsAndNeverCompound() {
        var e = fresh();
        var registry = e.macroEventRegistry();
        var local = MacroMarketEvent.builder("test:local").scope(MacroMarketEvent.ScopeType.BIOME, "plains")
                .cpiMultiplier(10).priceMultiplier(2).build();
        registry.triggerEvent(local);
        e.refreshMarketEvents(2);
        assertEquals(1, e.computeCpi());
        var boom = MacroMarketEvent.fromDataMap(Map.of("id","test:boom","cpiMultiplier",8.0));
        registry.triggerEvent(boom.activateAt(3, 10));
        assertEquals(boom, MacroMarketEvent.fromDataMap(boom.toDataMap()));
        assertEquals(1.0, boom.priceMultiplierFor(true));
        e.refreshMarketEvents(3);
        assertEquals(4, e.computeCpi());
        e.refreshMarketEvents(4);
        assertEquals(4, e.computeCpi());
        e.advanceDemandCycleIfDue(WEEK, WEEK, 6);
        assertEquals(4, e.computeCpi());
        assertEquals(1, e.marketWeek().ordinary());
        e.refreshMarketEvents(13);
        assertEquals(1, e.computeCpi());
        registry.triggerEvent(MacroMarketEvent.builder("test:shock").cpiMultiplier(0.01).build());
        e.refreshMarketEvents(14);
        assertEquals(0.25, e.computeCpi());
        registry.clearActiveEvents();
        e.refreshMarketEvents(15);
        assertEquals(1, e.computeCpi());
    }

    @Test
    void preUpdateSavesKeepHistoryButDoNotTreatExistingBalancesAsIssuance() {
        var v = fresh().toDataMap();
        v.remove("weeklyPrices");
        v.remove("marketCapacity");
        v.put("history", List.of(new MacroEconomyEngine.PriceSnapshot(0L, 4.0, 100_000, 100).toDataMap()));
        var e = MacroEconomyEngine.fromDataMap(v, MneraConfig.defaults());
        assertEquals(4.0, e.history().get(0).cpiIndex());
        assertEquals(2.0, e.computeCpi());
        // The separate bank and village saves may be newer than the cached summary in an old world.
        e.syncAccountTotals(30_000, 5_000, 1);
        e.finishLoadingAccounts();
        e.advanceDemandCycle(WEEK);
        assertEquals(0, e.marketWeek().netIssuance());
        assertTrue(e.computeCpi() < 2 && e.computeCpi() >= 2.0/1.05);
    }
}
