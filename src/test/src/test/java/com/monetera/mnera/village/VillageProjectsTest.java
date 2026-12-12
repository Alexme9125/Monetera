package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

final class VillageProjectsTest {
    private final MneraConfig config = MneraConfig.defaults();
    private final GoodsCatalog catalog = GoodsCatalog.createDefault();
    private final MacroEconomyEngine economy = new MacroEconomyEngine(config);
    private final DemandGenerator generator = new DemandGenerator(catalog, config);
    private final BankAccountManager bank = new BankAccountManager();
    private final UUID owner = UUID.randomUUID();
    private final Random random = new Random(20261212L);
    private final VillageRecord village = makeVillage();

    private VillageRecord makeVillage() {
        return makeVillage(BiomeStyle.PLAINS);
    }

    private VillageRecord makeVillage(BiomeStyle biome) {
        VillageRecord v = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Harbor",
                new BlockPos3i(0, 64, 0), biome);
        v.establishPartnership(owner, null, 500);
        v.setHubDeployed(true);
        bank.getOrCreatePersonal(owner, "owner");
        return v;
    }

    private void refresh(VillageRecord v, long week) {
        generator.refresh(v, IndustrialTier.TIER_0, Season.NONE, economy, id -> id.startsWith("minecraft:"),
                mod -> false, null, tag -> List.of(), null, Set.of(), week * 168000, week * 168000, random);
    }

    private String request(VillageRecord v, int next, int old) {
        Map<String, Object> view = v.projects().snapshot(v, true, config);
        return view.get("revision") + "/" + view.get("fee") + "/" + next + "/" + old;
    }

    private String apply(VillageRecord v, String request, boolean manager) {
        return v.projects().select(v, manager, request, bank, economy, config, 0, tag -> List.of());
    }

    private List<String> ids(VillageRecord v) {
        return v.projects().offers().stream().map(VillageProjects.Offer::id).toList();
    }

    @Test
    void permanentPoolAndIndependentUnlocksAcrossEveryLevel() {
        refresh(village, 0);
        List<String> original = ids(village);
        assertEquals(20, new HashSet<>(original).size());
        assertEquals(10, village.projects().offers().stream().filter(VillageProjects.Offer::buying).count());
        assertEquals(5, village.getActiveOrders().size());
        for (var offer : village.projects().offers()) {
            assertTrue(village.findOrder(offer.id()).isEmpty());
            assertTrue(catalog.getById(offer.id()).orElseThrow().longTerm());
        }
        VillageRecord second = makeVillage();
        refresh(second, 0);
        assertNotEquals(original, ids(second));
        assertEquals("not_owner", apply(village, request(village, 0, -1), false));
        int selected = 0;
        for (int level = 1; level <= 10; level++) {
            village.setLevel(level);
            int limit = 3 + (level >= 3 ? 1 : 0) + (level >= 5 ? 1 : 0) + (level >= 7 ? 1 : 0);
            assertEquals(limit, VillageProjects.slots(level));
            for (int side : List.of(0, 10)) {
                for (int i = selected; i < limit; i++) {
                    assertTrue(Set.of("signed", "deferred").contains(apply(village, request(village, side + i, -1), true)));
                }
                assertEquals("full", apply(village, request(village, side + limit, -1), true));
            }
            selected = limit;
            assertEquals((level - 1) * 168000L, village.getLastDemandRefreshTick());
            refresh(village, level);
            assertEquals(original, ids(village));
            var active = village.getActiveOrders();
            assertEquals(limit * 2L, active.stream().filter(o -> VillageProjects.isLongTerm(o.orderId())).count());
            assertEquals(VillageLevelTable.get(level).sellOrderCount() + limit,
                    active.stream().filter(o -> o.side() == OrderSide.VILLAGE_SELLS).count());
            assertEquals(VillageLevelTable.get(level).buyOrderCount() + limit,
                    active.stream().filter(o -> o.side() == OrderSide.VILLAGE_BUYS).count());
            for (var o : active) {
                if (VillageProjects.isLongTerm(o.orderId())) {
                    assertEquals(1, active.stream().filter(a -> a.itemId().equals(o.itemId())).count());
                }
                assertEquals(0, o.fulfilledQty());
                assertEquals(168000L, o.expiresTick() - o.createdTick());
            }
        }
    }

    @Test
    void allVillageStylesKeepBothListsFullInEverySeasonWithAndWithoutAddons() {
        for (boolean mods : new boolean[]{false, true}) {
            GoodsCatalog goods = GoodsCatalog.createDefault(id -> mods);
            DemandGenerator demand = new DemandGenerator(goods, config);
            for (BiomeStyle biome : BiomeStyle.values()) {
                VillageRecord v = makeVillage(biome);
                long dayTime = 0;
                int signed = 0;
                for (int level = 1; level <= 10; level++) {
                    v.setLevel(level);
                    for (Season season : Season.values()) {
                        String where = biome + "/" + level + "/" + season + "/mods=" + mods;
                        demand.refresh(v, mods ? IndustrialTier.TIER_5 : IndustrialTier.TIER_0,
                                season, economy, id -> mods || id.startsWith("minecraft:"), id -> mods,
                                null, tag -> List.of(), null, Set.of(), dayTime, dayTime, random);
                        dayTime += 168000L;
                        assertEquals(20, v.projects().offers().size(), where);
                        var orders = v.getActiveOrders();
                        assertEquals(VillageLevelTable.get(level).buyOrderCount() + signed,
                                orders.stream().filter(o -> o.side() == OrderSide.VILLAGE_BUYS).count(), where);
                        assertEquals(VillageLevelTable.get(level).sellOrderCount() + signed,
                                orders.stream().filter(o -> o.side() == OrderSide.VILLAGE_SELLS).count(), where);
                        for (var order : orders) {
                            TradeGood good = goods.getById(order.displayHint()).orElseThrow();
                            assertTrue(order.totalQty() <= good.weeklyLimit(), where + "/" + good.id());
                            if (!VillageProjects.isLongTerm(order.orderId())) {
                                assertFalse(v.projects().reserved(order.itemId(), order.optionalTag(), null), where);
                            }
                        }
                        while (signed < VillageProjects.slots(level)) {
                            for (int offset : List.of(0, 10)) {
                                String status = apply(v, request(v, offset + signed, -1), true);
                                assertTrue(Set.of("signed", "deferred").contains(status), where);
                            }
                            signed++;
                        }
                    }
                }
            }
        }
    }

    @Test
    void replacementFeeUsesCurrentLevelAndRejectsOldConfirmations() {
        assertEquals(0.10, config.orderPriceVariation());
        assertEquals(100L, config.contractChangeCostUc());
        MneraConfig custom = MneraConfig.fromDataMap(Map.of("contractChangeCostUc", 37L));
        assertEquals(259L, custom.contractChangeFeeUc(7));
        assertEquals(Long.MAX_VALUE, MneraConfig.fromDataMap(Map.of("contractChangeCostUc", Long.MAX_VALUE))
                .contractChangeFeeUc(10));

        assertTrue(bank.deposit(owner, 5500L, 1, "test").success());
        for (int level = 1; level <= 10; level++) {
            VillageRecord v = makeVillage();
            refresh(v, 0);
            long balance = bank.getActiveBalance(owner);
            assertTrue(Set.of("signed", "deferred").contains(apply(v, request(v, 0, -1), true)));
            assertEquals(balance, bank.getActiveBalance(owner));
            refresh(v, 1);
            String oldQuote = request(v, 1, 0);
            String from = ids(v).get(0);
            String to = ids(v).get(1);
            ProjectPicker picker = new ProjectPicker();
            picker.togglePicker();
            picker.sync(v.projects().snapshot(v, true, config));
            assertNull(picker.click(from));
            assertNull(picker.click(to));
            v.setLevel(level);
            var view = v.projects().snapshot(v, true, config);
            assertEquals(100L * level, view.get("fee"));
            picker.sync(view);
            if (level > 1) {
                assertEquals("gui.mnera.projects.sign", picker.buttonKey(to));
                assertEquals("stale", apply(v, oldQuote, true));
                assertEquals(balance, bank.getActiveBalance(owner));
                assertNull(picker.click(from));
                assertNull(picker.click(to));
            }
            assertArrayEquals(new Object[]{level * 100L}, picker.hintArgs(true));
            assertEquals("scheduled", apply(v, picker.click(to), true));
            assertEquals(balance - 100L * level, bank.getActiveBalance(owner));
        }
        assertEquals(0, bank.getActiveBalance(owner));
    }

    @Test
    void replacementRequiresConfirmationAndOnePaymentAndSurvivesRestart() {
        refresh(village, 0);
        ProjectPicker picker = new ProjectPicker();
        picker.togglePicker();
        picker.sync(village.projects().snapshot(village, true, config));
        String from = ids(village).get(0);
        String to = ids(village).get(1);
        assertNull(picker.click(from));
        String sign = picker.click(from);
        assertTrue(Set.of("signed", "deferred").contains(apply(village, sign, true)));
        assertEquals("stale", apply(village, sign, true));
        refresh(village, 1);
        var orders = List.copyOf(village.getActiveOrders());
        picker.sync(village.projects().snapshot(village, true, config));
        assertNull(picker.click(from));
        assertNull(picker.click(to));
        assertEquals("gui.mnera.projects.pay", picker.buttonKey(to));
        String swap = picker.click(to);
        assertEquals("funds", apply(village, swap, true));
        assertEquals("stale", apply(village, request(village, 10, 0), true));
        assertEquals("stale", apply(village, request(village, 20, 0), true));
        assertTrue(bank.deposit(owner, 109L, 1, "test").success());
        assertEquals("scheduled", apply(village, swap, true));
        assertEquals("stale", apply(village, swap, true));
        assertEquals(9, bank.getActiveBalance(owner));
        assertEquals(orders, village.getActiveOrders());
        picker.sync(village.projects().snapshot(village, true, config));
        assertEquals("gui.mnera.projects.leaving", picker.buttonKey(from));
        assertEquals("gui.mnera.projects.incoming", picker.buttonKey(to));
        assertFalse(picker.enabled(from));
        assertFalse(picker.enabled(to));

        VillageRecord restored = makeVillage();
        restored.projects().restore(JsonLite.toJson(village.projects().save()));
        restored.setActiveOrders(orders);
        assertEquals(village.projects().save(), restored.projects().save());
        restored.terminatePartnership(1);
        restored.establishPartnership(owner, null, 0);
        restored.setHubDeployed(true);
        refresh(restored, 2);
        assertEquals(ids(village), ids(restored));
        List<String> active = restored.getActiveOrders().stream().filter(o -> VillageProjects.isLongTerm(o.orderId()))
                .map(VillageTradeOrder::displayHint).toList();
        assertEquals(List.of(to), active);
        assertEquals(9, bank.getActiveBalance(owner));
    }

    @Test
    void overlapWarningPrecedesConfirmationAndRespectsTagAliases() {
        refresh(village, 0);
        var next = village.projects().offers().get(0);
        VillageTradeOrder legacy = new VillageTradeOrder("old", OrderSide.VILLAGE_BUYS, "test:other",
                "old", "", 16, 5, 1, 0, 168000, false, false, false, "#test:equivalent");
        village.setActiveOrders(List.of(legacy));
        Function<String, Collection<String>> tags =
                tag -> tag.equals("#test:equivalent") ? List.of(next.itemId()) : List.of();
        ProjectPicker picker = new ProjectPicker();
        picker.togglePicker();
        picker.sync(village.projects().snapshot(village, true, config, tags));
        assertNull(picker.click(next.id()));
        assertEquals("gui.mnera.projects.overlap", picker.hintKey());
        assertEquals("deferred", village.projects().select(village, true, picker.click(next.id()),
                bank, economy, config, 1000L, tags));
        assertEquals(List.of(legacy), village.getActiveOrders());
        refresh(village, 1);
        assertTrue(village.getActiveOrders().stream().anyMatch(o ->
                VillageProjects.isLongTerm(o.orderId()) && next.id().equals(o.displayHint())));
    }

    @Test
    void legacyWeekSurvivesAndExhaustedTreasuryDoesNotCancelDemand() {
        village.setLevel(7);
        village.setLastDemandRefreshTick(12000);
        VillageTradeOrder old = new VillageTradeOrder("legacy", OrderSide.VILLAGE_BUYS, "minecraft:stone",
                "mnera:stone", "", 90, 17, 2, 12000, 180000, true, false);
        village.addOrder(old);
        assertTrue(generator.initializeProjects(village, economy, s -> s.startsWith("minecraft:"),
                mod -> false, null, null, Season.NONE, 15000, random));
        assertFalse(generator.initializeProjects(village, economy, s -> true,
                mod -> true, null, null, Season.NONE, 16000, random));
        assertEquals(List.of(old), village.getActiveOrders());
        assertEquals(12000, village.getLastDemandRefreshTick());
        assertEquals(6, village.projects().snapshot(village, true, config).get("slots"));
        assertTrue(Set.of("signed", "deferred").contains(apply(village, request(village, 0, -1), true)));
        refresh(village, 1);
        var order = village.getActiveOrders().stream().filter(o -> VillageProjects.isLongTerm(o.orderId()))
                .findFirst().orElseThrow();
        village.updateOrder(order.withAutoFulfill(true));
        village.getStorage().insertExternal(order.itemId(), 20, "");
        village.setVillageBalance(order.unitPrice());
        assertEquals(1, village.executeBuyOrderFromInbound(order.orderId(), 20).executedQty());
        assertEquals(0, village.executeBuyOrderFromInbound(order.orderId(), 20).executedQty());
        assertEquals(19, village.getStorage().countInInbound(order.itemId()));
        village.adjustVillageBalance(order.unitPrice() * 10);
        assertEquals(10, village.executeBuyOrderFromInbound(order.orderId(), 20).executedQty());
        refresh(village, 2);
        var renewed = village.getActiveOrders().stream().filter(o -> VillageProjects.isLongTerm(o.orderId()))
                .findFirst().orElseThrow();
        assertTrue(renewed.autoFulfill());
        assertEquals(0, renewed.fulfilledQty());
        assertEquals(order.totalQty(), renewed.totalQty());
        assertTrue(village.findOrder(order.orderId()).isEmpty());
    }

    @Test
    void catalogVariantsAndCapsAndRandomQuotesRespectMintFloor() {
        assertEquals(244, catalog.allGoods().size());
        var full = GoodsCatalog.createDefault(mod -> true);
        assertEquals(12, full.getById("mnera:golden_carrot").orElseThrow().basePrice());
        assertEquals(26, catalog.getById("mnera:golden_carrot").orElseThrow().basePrice());
        assertEquals(32, full.getById("mnera:white_wool").orElseThrow().weeklyLimit());
        var dust = full.getById("mnera:avera_divine_crystal_dust").orElseThrow();
        assertTrue(dust.isBuyableByVillage() && !dust.isSellableByVillage());
        assertEquals(8, dust.basePrice());
        assertEquals(190, catalog.getById(dust.id()).orElseThrow().basePrice());
        var seals = full.allGoods().stream().filter(g -> g.itemId().endsWith("_seal")).toList();
        assertEquals(11, seals.size());
        assertTrue(seals.stream().allMatch(g -> g.isBuyableByVillage() && !g.isSellableByVillage()));
        assertTrue(full.getAvailableGoods(id -> true, "avera"::equals).stream()
                .noneMatch(g -> g.itemId().endsWith("_seal")));
        assertEquals(7, full.allGoods().stream().filter(g -> "trera".equals(g.requiredModId())).count());
        assertEquals(18, full.allGoods().stream().filter(g -> "cvera".equals(g.requiredModId())).count());

        GoodsCatalog sample = new GoodsCatalog();
        TradeGood iridium = catalog.getById("mnera:ecera_iridium_ingot").orElseThrow();
        assertTrue(iridium.isBuyableByVillage() && iridium.isSellableByVillage());
        sample.register(iridium);
        sample.register(catalog.getById("mnera:mhera_energy_crystal").orElseThrow());
        DemandGenerator quotes = new DemandGenerator(sample, config);
        Set<Long> prices = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            var demand = quotes.generate(10, "plains", 25000, IndustrialTier.TIER_5,
                    Season.NONE, economy, id -> true, random);
            var sell = demand.sellOrders().get(0);
            assertTrue(sell.unitPrice() >= 1100);
            prices.add(sell.unitPrice());
            assertTrue(sell.quantity() <= 2);
            assertTrue(demand.buyOrders().get(0).quantity() <= 4);
        }
        assertTrue(prices.size() > 1);
    }
}
