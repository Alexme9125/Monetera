package com.monetera.mnera.core;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class GoodsAuditTest {
    private static TradeGood.Builder ask(String name, String item, long price) {
        return TradeGood.builder(name, item, GoodsCategory.METAL, price).sellable(true).buyable(false);
    }

    private static TradeGood.Builder bid(String name, String item, long price) {
        return ask(name, item, price).sellable(false).buyable(true);
    }

    private static Set<String> codes(List<GoodsAudit.Finding> findings) {
        return findings.stream().map(GoodsAudit.Finding::code).collect(Collectors.toSet());
    }

    @Test
    void normalBuiltInsStayQuietIncludingCrossVillagePremiumsAndDeliberateWeeklyCaps() {
        for (boolean full : new boolean[]{false, true}) {
            var catalog = GoodsCatalog.createDefault(mod -> full);
            var available = catalog.getAvailableGoods(id -> full || id.startsWith("minecraft:"), mod -> full);
            assertTrue(available.size() > 50);
            var findings = GoodsAudit.review(available, name -> switch (name) {
                case "minecraft:logs" -> List.of("minecraft:oak_log", "minecraft:acacia_log",
                        "minecraft:jungle_log", "minecraft:spruce_log");
                case "c:crops/wheat" -> List.of("minecraft:wheat");
                case "forge:ingots/iron" -> List.of("minecraft:iron_ingot", "other:iron_ingot");
                default -> List.of();
            });
            assertEquals(List.of(), findings);
        }
    }

    @Test
    void separatesEnchantedVariantsAndOnlyWarnsOnClearBasePriceDifferences() {
        var goods = List.of(ask("crop", "test:crop", 3).build(), bid("demand", "test:crop", 4).build(),
                ask("low", "test:low", 10).build(), bid("high", "test:low", 15).build(),
                ask("sale", "test:sale", 8).build(), ask("another", "test:sale", 16).build(),
                ask("book1", "minecraft:enchanted_book", 50).enchantmentSpec("minecraft:efficiency:1").build(),
                ask("book2", "minecraft:enchanted_book", 500).enchantmentSpec("minecraft:mending:1").build());
        var result = GoodsAudit.review(goods, null);
        assertEquals(2, result.size());
        assertEquals("inverted", result.get(0).code());
        assertEquals("high", result.get(0).goodId());
        assertEquals("low", result.get(0).relatedId());
        assertEquals("spread", result.get(1).code());
        assertEquals("another", result.get(1).goodId());
        assertEquals("sale", result.get(1).relatedId());
    }

    @Test
    void buyerTagsUseActualMembersAndRespectAliasesAndDirection() {
        TradeGood cheap = ask("cheap", "test:granite", 3).build();
        TradeGood expensive = bid("expensive", "test:rock", 20).optionalTag("#forge:stone").build();
        var pair = List.of(cheap, expensive);
        assertTrue(GoodsAudit.review(pair, null).isEmpty());
        assertTrue(GoodsAudit.review(pair, ignored -> null).isEmpty());
        var findings = GoodsAudit.review(pair, id -> id.equals("c:stones")
                ? List.of("  TEST:GRANITE ", "test:granite", "minecraft:air") : List.of());
        assertEquals(1, findings.size());
        assertEquals("inverted", findings.get(0).code());
        assertEquals("cheap", findings.get(0).relatedId());
        assertTrue(findings.get(0).message().contains("#c:stones"));
        // Selling a particular stone does not let the player pick any tagged stone.
        var reverse = List.of(ask("seller", "test:granite", 1).optionalTag("#c:stones").build(),
                bid("buyer", "test:marble", 10).build());
        assertTrue(GoodsAudit.review(reverse, ignored -> List.of("test:granite", "test:marble")).isEmpty());
    }

    @Test
    void sharedTagMemberFindsTheTwoBidsWithoutInventingTransitiveResale() {
        var goods = List.of(ask("cheap", "test:quartz", 4).build(),
                bid("general", "test:mineral", 5).optionalTag("#test:all").build(),
                bid("rare", "test:rare", 70).optionalTag("#test:rare").build());
        var result = GoodsAudit.review(goods, tag -> tag.equals("test:all")
                ? List.of("test:quartz", "test:one_shared_item") : List.of("test:one_shared_item"));
        assertEquals(1, result.size());
        assertEquals("spread", result.get(0).code());
        assertEquals("general", result.get(0).relatedId());
        assertEquals("rare", result.get(0).goodId());
        assertTrue(GoodsAudit.review(goods, ignored -> List.of()).isEmpty());
    }

    @Test
    void theActiveCatalogHonorsRuleExclusionsWithoutMaskingOtherBuyers() {
        var rules = new TagGoodsRegistry();
        rules.mergeFromJson("""
                {"id":"test:metal","tag":"#c:ingots/tin","direction":"buy","price":12,
                 "excludeItems":["test:cheap"]}
                """);
        var catalog = new GoodsCatalog().setTagGoodsRegistry(rules);
        catalog.register(ask("test:offer", "test:cheap", 3).build());
        var members = List.of("test:cheap", "test:tin");
        var available = catalog.getAvailableGoods(id -> true, mod -> true, null, tag -> members);
        assertEquals(2, available.size());
        assertEquals(1, GoodsAudit.review(available, tag -> members).size());
        assertTrue(GoodsAudit.review(available, tag -> members, catalog).isEmpty());
        catalog.register(bid("test:other", "test:expensive", 12).optionalTag("#forge:ingots/tin").build());
        available = catalog.getAvailableGoods(id -> true, mod -> true, null, tag -> members);
        var findings = GoodsAudit.review(available, tag -> members, catalog);
        assertEquals(1, findings.size());
        assertEquals("test:other", findings.get(0).goodId());
        assertEquals("test:offer", findings.get(0).relatedId());
    }

    @Test
    void aLargeExpandedTagHasOneConcreteLookupPerAliasAndOneRepresentativeWarning() {
        List<TradeGood> goods = new ArrayList<>();
        List<String> members = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            String name = "test:offer_" + i;
            members.add(name);
            goods.add(ask("offer/" + i, name, 2).build());
            goods.add(bid("buy/" + i, "test:sample_" + i, 9)
                    .optionalTag(i % 2 == 0 ? "#forge:stones" : "#c:stone").build());
        }
        Map<String, Integer> calls = new HashMap<>();
        var result = GoodsAudit.review(goods, tag -> {
            assertEquals(1, calls.merge(tag, 1, Integer::sum), "duplicate expansion of " + tag);
            return members;
        });
        assertEquals(Set.copyOf(CommonTagAliases.expandTagCandidates("c:stones")), calls.keySet());
        assertEquals(1, result.size());
        assertEquals("inverted", result.get(0).code());
        assertEquals("buy/0", result.get(0).goodId());
        assertEquals("offer/0", result.get(0).relatedId());
    }

    @Test
    void metalHeuristicChecksBothDirectionsButDoesNotAssumeEveryBlockIsNineItems() {
        var goods = List.of(
                ask("tin", "pack:ingot_tin", 2).build(),
                bid("tinBlock", "pack:storage_tin", 27).optionalTag("#forge:storage_blocks/tin").build(),
                ask("iron", "minecraft:iron_ingot", 12).build(),
                bid("nuggets", "minecraft:iron_nugget", 2).build(),
                ask("gold", "minecraft:gold_ingot", 9).build(), bid("goldBlock", "minecraft:gold_block", 81).build(),
                ask("wood", "minecraft:oak_planks", 1).build(), bid("woodBlock", "pack:oak_block", 100).build(),
                ask("shard", "mhera:iridium_shard", 1).build(), bid("ingot", "ecera:iridium_ingot", 70).build(),
                ask("unrelated", "pack:fruit_nugget", 1).build(), bid("dessert", "pack:fruit_ingot", 100).build());
        var result = GoodsAudit.review(goods, null);
        assertEquals(2, result.size());
        assertEquals(Set.of("compress_9", "decompress_9"), codes(result));
        assertTrue(result.stream().allMatch(f -> f.message().contains("启发式") && f.message().contains("配方")));
        assertTrue(result.stream().anyMatch(f -> f.goodId().equals("tinBlock") && f.relatedId().equals("tin")));
        assertTrue(result.stream().anyMatch(f -> f.goodId().equals("nuggets") && f.relatedId().equals("iron")));
    }

    @Test
    void catchesContractGatesAndUnreachableOrContradictoryQuantities() {
        var goods = List.of(bid("locked", "test:gated", 8).longTerm(true).levelRange(2, 9)
                        .industrialTier(IndustrialTier.TIER_2).harvestSeasons(Season.SPRING)
                        .requiredMilestone("pack:advance").biomeExclusive(true).build(),
                ask("closed", "test:closed", 12).sellable(false).build(),
                bid("capped", "test:capped", 1).weeklyLimit(3).build(),
                bid("validCap", "test:cap", 12).quantityRange(1, 8).weeklyLimit(2).build(),
                ask("high", "test:level", 5).levelRange(99, 100).build(),
                ask("badRegion", "test:zone", 1).biomeExclusive(true).build(),
                ask("huge", "test:huge", 1).quantityRange(1, 32001).build(),
                bid("cost", "test:cost", 10001).quantityRange(5, 10).build());
        var result = GoodsAudit.review(goods, null);
        assertEquals(Set.of("long_term", "disabled", "weekly_limit", "level", "biome", "quantity", "order_value"),
                codes(result));
        assertEquals(7, result.size());
        assertTrue(result.stream().allMatch(f -> f.relatedId().isEmpty()));
        String reason = result.stream().filter(f -> f.code().equals("long_term")).findFirst().orElseThrow().message();
        for (String field : List.of("1 级", "阶段", "全年", "里程碑", "demandBiomes")) {
            assertTrue(reason.contains(field), field);
        }
    }

    @Test
    void hugeInputsRetainExactAmountsAndRatios() {
        long max = Long.MAX_VALUE;
        var result = GoodsAudit.review(List.of(ask("bar", "pack:steel_ingot", max).build(),
                bid("pieces", "pack:steel_nugget", max).quantityRange(1, Integer.MAX_VALUE).build(),
                ask("same", "pack:another", max - 1).build(), bid("similar", "pack:another", max).build()), null);
        assertEquals(Set.of("overflow", "quantity", "decompress_9"), codes(result));
        assertTrue(result.stream().filter(f -> f.code().equals("decompress_9")).findFirst().orElseThrow()
                .message().contains(BigInteger.valueOf(max).multiply(BigInteger.valueOf(9)).toString()));
        assertThrows(UnsupportedOperationException.class, result::clear);
    }
}
