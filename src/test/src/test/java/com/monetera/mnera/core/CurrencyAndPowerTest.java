package com.monetera.mnera.core;

import com.monetera.mnera.api.logistics.CargoItem;
import com.monetera.mnera.api.logistics.FreightTariff;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.monetera.mnera.village.BlockPos3i;
import java.util.List;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CurrencyAndPowerTest {

    @Test
    void inputLedgerSharesBudgetAcrossFacesAndBatteryAndRollsBack() {
        long[] balance = {0};
        FeInput input = new FeInput(() -> balance[0], n -> balance[0] = n, () -> 64_000, () -> 128);
        FeInput.State initial = input.snapshot();
        assertEquals(128, input.receive(1, 500, true));
        assertEquals(initial, input.snapshot());
        assertEquals(99, input.receive(1, 99, false));
        assertEquals(20, input.pull(1, request -> Math.min(20, request)));
        assertEquals(9, input.receive(1, 90, false));
        assertEquals(0, input.receive(1, 90, false));
        assertEquals(128, input.stored());
        input.restore(initial);
        assertEquals(0, input.stored());
        assertEquals(128, input.receive(1, 500, false));
        assertEquals(1, input.receive(2, 1, false));
    }

    private static ShipmentRequest shipment(int count, long budget) {
        return new ShipmentRequest("trip", null, "minecraft:overworld",
                new BlockPos3i(0, 64, 0), new BlockPos3i(200, 64, 0),
                null, null, null, List.of(new CargoItem("minecraft:iron_ingot", count)), budget, 20);
    }

    @Test
    void freightPricesAndMintRemaindersArePerTripAndPerBatch() {
        for (int count : new int[] {1, 64, 65, 640}) {
            ShipmentRequest request = shipment(count, 15);
            assertTrue(request.fitsSingleTrip(54, ignored -> 64));
            assertEquals(count <= 64, request.fitsSingleTrip(1, ignored -> 64));
            long trip = FreightTariff.oneWayUc(12_000);
            assertEquals(15L, trip);
            assertTrue(request.withinBudget(trip));
            assertFalse(shipment(count, 14).withinBudget(trip));
        }
        assertFalse(shipment(54 * 64 + 1, 100).fitsSingleTrip(54, ignored -> 64));
        assertFalse(shipment(55, 100).fitsSingleTrip(54, ignored -> 1));
        assertFalse(shipment(1, 100).fitsSingleTrip(54, ignored -> 0));
        assertTrue(shipment(54 * 64, 15).fitsSingleTrip(54, ignored -> 64));
        assertEquals(4L, FreightTariff.oneWayUc(3_200));
        assertEquals(10L, FreightTariff.oneWayUc(8_000));
        assertEquals(35L, FreightTariff.oneWayUc(28_000));
        assertEquals(70L, FreightTariff.oneWayUc(56_000));
        assertEquals(30L, FreightTariff.totalUc(12_000, 12_000));
        assertEquals(1L, FreightTariff.oneWayUc(1199));
        assertEquals(2L, FreightTariff.oneWayUc(1200));
        assertThrows(IllegalArgumentException.class,
                () -> FreightTariff.oneWayUc(-1));
        int paid = 0;
        for (int i = 0; i < 140; i++) {
            paid += TriModePowerMath.mintCharge(7200, 140, 0, i);
        }
        assertEquals(7200, paid);
    }

    @Test
    void currencyDenominationsAndMheraUnification() {
        assertEquals(9, CurrencyDenomination.values().length);
        assertEquals("mhera:coin", CurrencyDenomination.X1.canonicalItemId(true));
        assertEquals("mnera:coin_1", CurrencyDenomination.X1.canonicalItemId(false));
        assertEquals("mhera:coin", CurrencyDenomination.X1.mheraCompatId());

        for (CurrencyDenomination denom : CurrencyDenomination.values()) {
            if (denom != CurrencyDenomination.X1) {
                assertNull(denom.mheraCompatId());
                assertEquals(denom.mneraItemId(), denom.canonicalItemId(true));
                assertEquals(denom.mneraItemId(), denom.canonicalItemId(false));
            }
            assertEquals(Optional.of(denom), CurrencyDenomination.valueOfItemId(denom.mneraItemId()));
            assertEquals(Optional.of(denom), CurrencyDenomination.fromValue(denom.value()));
        }

        // Mutual acceptance of ic2:coin and mnera:coin_1 as 1x legal tender
        assertEquals(Optional.of(CurrencyDenomination.X1), CurrencyDenomination.valueOfItemId("mhera:coin"));
        assertEquals(Optional.of(CurrencyDenomination.X1), CurrencyDenomination.valueOfItemId("mnera:coin_1"));
        assertTrue(CurrencyDenomination.isLegalTender("mhera:coin"));
        assertTrue(CurrencyDenomination.isLegalTender("mnera:coin_1000"));
        assertFalse(CurrencyDenomination.isLegalTender("minecraft:emerald"));
    }

    @Test
    void greedyChangeDecompositionIsOptimalAndExact() {
        assertTrue(CurrencyDenomination.decompose(0L).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CurrencyDenomination.decompose(-5L));

        Map<CurrencyDenomination, Integer> d1888 = CurrencyDenomination.decompose(1888L);
        assertEquals(1888L, CurrencyDenomination.totalValue(d1888));
        assertEquals(1, d1888.get(CurrencyDenomination.X1000));
        assertEquals(1, d1888.get(CurrencyDenomination.X500));
        assertEquals(1, d1888.get(CurrencyDenomination.X200));
        assertEquals(1, d1888.get(CurrencyDenomination.X100));
        assertEquals(1, d1888.get(CurrencyDenomination.X50));
        assertEquals(1, d1888.get(CurrencyDenomination.X20));
        assertEquals(1, d1888.get(CurrencyDenomination.X10));
        assertEquals(1, d1888.get(CurrencyDenomination.X5));
        assertEquals(3, d1888.get(CurrencyDenomination.X1));

        long[] samples = {1, 4, 5, 9, 10, 19, 49, 99, 150, 499, 777, 2543, 123_456L};
        for (long sample : samples) {
            Map<CurrencyDenomination, Integer> coins = CurrencyDenomination.decompose(sample);
            assertEquals(sample, CurrencyDenomination.totalValue(coins));
            assertFalse(coins.containsValue(0));
        }

        Map<CurrencyDenomination, Integer> neg = new EnumMap<>(CurrencyDenomination.class);
        neg.put(CurrencyDenomination.X10, -1);
        assertThrows(IllegalArgumentException.class, () -> CurrencyDenomination.totalValue(neg));
    }

    @Test
    void triModePowerMathConversionsUpgradesFuelAndTerminal() {
        assertEquals(64_000L, TriModePowerMath.MINT_BASE_CAPACITY_FE);
        assertEquals(80_000L, TriModePowerMath.TERMINAL_MAX_CAPACITY_FE);
        assertEquals(1, TriModePowerMath.computeChargeTransferFe(1, 0, 80_000, 512));
        assertEquals(32_768, TriModePowerMath.computeMintUpgradeStats(0, 99, 0).maxInputFePerTick());

        // Base stats
        TriModePowerMath.MintUpgradeStats base = TriModePowerMath.computeMintUpgradeStats(0, 0, 0);
        assertEquals(64_000, base.maxCapacityFe());
        assertEquals(128, base.maxInputFePerTick());
        assertEquals(0, base.transformerCount());

        // Upgraded stats (2 overclockers, 2 I/O upgrades and 3 storage upgrades)
        TriModePowerMath.MintUpgradeStats upgraded = TriModePowerMath.computeMintUpgradeStats(2, 2, 3);
        assertEquals(184_000, upgraded.maxCapacityFe());
        assertEquals(2048, upgraded.maxInputFePerTick());
        assertEquals(2, upgraded.transformerCount());

        // Overclocker speed up & energy scaling
        int baseTicks = TriModePowerMath.effectiveMintDurationTicks(80, 0);
        int oc2Ticks = TriModePowerMath.effectiveMintDurationTicks(80, 2);
        assertEquals(80, baseTicks);
        assertTrue(oc2Ticks < baseTicks && oc2Ticks >= 1);
        assertEquals(400, TriModePowerMath.effectiveMintTotalFe(400, 80, 0));
        assertTrue(TriModePowerMath.effectiveMintTotalFe(400, 80, 2) > 400);

        // Vanilla fuel fallback table
        assertEquals(6_400, TriModePowerMath.getFuelEnergyFe("minecraft:coal"));
        assertEquals(6_400, TriModePowerMath.getFuelEnergyFe("minecraft:charcoal"));
        assertEquals(3200, TriModePowerMath.getFuelEnergyFe("minecraft:redstone"));
        assertEquals(57_600, TriModePowerMath.getFuelEnergyFe("minecraft:coal_block"));
        assertEquals(9_600, TriModePowerMath.getFuelEnergyFe("minecraft:blaze_rod"));
        assertFalse(TriModePowerMath.isFuelItem("minecraft:cobblestone"));
        assertEquals(64, TriModePowerMath.computeFuelTickGenerationFe(1_600, 0, 16_000));

        // Terminal power costs & charging
        assertEquals(512L, TriModePowerMath.computeChargeTransferFe(
                5_000L, 1_000L, TriModePowerMath.TERMINAL_MAX_CAPACITY_FE, TriModePowerMath.TERMINAL_CHARGE_RATE_FE_PER_TICK));
        assertEquals(79_920L, TriModePowerMath.consumeTerminalAction(80_000L, TriModePowerMath.TerminalAction.OPEN_REMOTE_UI));
        assertEquals(79_800L, TriModePowerMath.consumeTerminalAction(80_000L, TriModePowerMath.TerminalAction.REMOTE_TRADE));
        assertEquals(79_600L, TriModePowerMath.consumeTerminalAction(80_000L, TriModePowerMath.TerminalAction.REMOTE_UPGRADE_OR_EXPANSION));
        assertFalse(TriModePowerMath.canAffordTerminalAction(10L, TriModePowerMath.TerminalAction.OPEN_REMOTE_UI));
        assertEquals(-1L, TriModePowerMath.consumeTerminalAction(49L, TriModePowerMath.TerminalAction.REMOTE_TRADE));
    }

    @Test
    void primitiveMintDurationFuelAndElectricOnlyIndustrialMintMath() {
        assertEquals(1.5, TriModePowerMath.PRIMITIVE_MINT_TIME_MULTIPLIER, 1e-9);
        assertFalse(TriModePowerMath.MINT_ACCEPTS_SOLID_FUEL);
        assertFalse(TriModePowerMath.mintAcceptsSolidFuel());

        MintRecipeRegistry registry = MintRecipeRegistry.createDefault();
        MintRecipe copper = registry.getById("mnera:mint_copper_1").orElseThrow();
        MintRecipe iron = registry.getById("mnera:mint_iron_5").orElseThrow();
        MintRecipe emerald100 = registry.getById("mnera:mint_gold_emerald_100").orElseThrow();
        assertEquals(90, TriModePowerMath.primitiveMintDurationTicks(copper));     // 60 * 1.5
        assertEquals(120, TriModePowerMath.primitiveMintDurationTicks(iron));      // 80 * 1.5
        assertEquals(210, TriModePowerMath.primitiveMintDurationTicks(emerald100)); // 140 * 1.5
        assertEquals(17, TriModePowerMath.primitiveMintDurationTicks(11));         // ceil(11 * 1.5) = 17

        // Standard furnace burn ticks for Primitive Minting Machine
        assertEquals(1_600, TriModePowerMath.primitiveBurnTicks("minecraft:coal"));
        assertEquals(1_600, TriModePowerMath.primitiveBurnTicks("minecraft:charcoal"));
        assertEquals(16_000, TriModePowerMath.primitiveBurnTicks("minecraft:coal_block"));
        assertEquals(2_400, TriModePowerMath.primitiveBurnTicks("minecraft:blaze_rod"));
        assertEquals(300, TriModePowerMath.primitiveBurnTicks("minecraft:oak_planks"));
        assertEquals(300, TriModePowerMath.primitiveBurnTicks("minecraft:spruce_log"));
        assertEquals(300, TriModePowerMath.primitiveBurnTicks("minecraft:birch_wood"));
        assertEquals(300, TriModePowerMath.primitiveBurnTicks("mhera:rubber_wood"));
        assertEquals(100, TriModePowerMath.primitiveBurnTicks("minecraft:stick"));
        assertEquals(0, TriModePowerMath.primitiveBurnTicks("minecraft:crimson_planks"));
        assertEquals(0, TriModePowerMath.primitiveBurnTicks("minecraft:redstone"));
        assertTrue(TriModePowerMath.isPrimitiveFuelItem("minecraft:coal"));
        assertFalse(TriModePowerMath.isPrimitiveFuelItem("minecraft:stone"));

        // ATM solid fuel table still retained
        assertEquals(3200, TriModePowerMath.getFuelEnergyFe("minecraft:redstone"));
        assertEquals(57_600, TriModePowerMath.getFuelEnergyFe("minecraft:coal_block"));

        // Pure-electric Industrial Mint battery discharge helper
        assertEquals(32L, TriModePowerMath.computeBatteryDischargeTransferFe(10_000L, 0L, 16_000L, 32L));
        assertEquals(10L, TriModePowerMath.computeBatteryDischargeTransferFe(10L, 0L, 16_000L, 32L));
        assertEquals(0L, TriModePowerMath.computeBatteryDischargeTransferFe(10_000L, 16_000L, 16_000L, 32L));
    }
}
