package com.monetera.mnera.core;

import com.monetera.mnera.api.commerce.TagGoodsRule;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.VillageLevelTable;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Read-only checks on the effective catalog after mod gates, tag expansion and overrides.
 * Prices here are base prices. Timing, village-specific demand, price modifiers and custom
 * recipes may change the outcome, so warnings are advice, never a reason to disable a good.
 */
public final class GoodsAudit {
    private static final BigInteger MAX_MONEY = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigInteger NINE = BigInteger.valueOf(9);
    // A full 500-slot zone at 64 per stack. This is a warning threshold, not a trading cap.
    private static final int ZONE_UNITS = CooperationHubStorage.INBOUND_SLOTS * 64;
    // Above the most valuable built-in base order (34,000 UC). Custom packs can exceed this.
    private static final long LARGE_ORDER = 100_000;
    private static final Set<String> METALS = Set.of(
            "iron", "gold", "copper", "tin", "lead", "bronze", "silver", "steel", "iridium",
            "uranium", "nickel", "zinc", "brass", "platinum", "aluminum", "netherite", "osmium",
            "electrum", "invar", "tungsten", "titanium", "chromium", "cobalt", "constantan");

    /** Stable diagnostic code, catalog entry ID, optional second entry ID, and a suggested fix. */
    public record Finding(String code, String goodId, String relatedId, String message) {}

    private record Key(String name, String enchantment) {}
    private record TagKey(String name, String enchantment, TagGoodsRule filter) {
        boolean accepts(String item) { return filter == null || !filter.excludeItemIds().contains(item); }
    }
    private record Pair(String low, String high) {}
    private record Metal(String material, String form) {}

    private GoodsAudit() {}

    /**
     * Reviews the available goods of one loaded world. The tag resolver takes concrete tag IDs
     * without a leading '#', like the resolver used by GoodsCatalog. A null resolver leaves
     * exact-item, numeric and metal checks available.
     */
    public static List<Finding> review(List<TradeGood> available, Function<String, Collection<String>> tagMembers) {
        return review(available, tagMembers, null);
    }

    /** Resolves rule-specific exclusions against the same catalog that expanded the active entries. */
    public static List<Finding> review(List<TradeGood> available, Function<String, Collection<String>> tagMembers,
            GoodsCatalog catalog) {
        if (available == null || available.isEmpty()) return List.of();
        List<Finding> out = new ArrayList<>();
        Map<Key, Quotes> items = new LinkedHashMap<>();
        Map<TagKey, Quotes> tags = new LinkedHashMap<>();
        Map<Metal, Quotes> metals = new LinkedHashMap<>();
        int maxLevel = VillageLevelTable.active().maxLevel();
        for (TradeGood g : available) {
            if (g == null) continue;
            inspect(g, maxLevel, out);
            if ((!g.isBuyableByVillage() && !g.isSellableByVillage()) || g.minLevel() > maxLevel) continue;
            String enchantment = g.optionalEnchantmentSpec();
            items.computeIfAbsent(new Key(g.itemId(), enchantment), ignored -> new Quotes()).record(g);
            if (g.isBuyableByVillage() && g.optionalTag() != null && tagMembers != null) {
                String tag = CommonTagAliases.displayTagLabel(g.optionalTag(), false);
                TagGoodsRule rule = catalog == null ? null : catalog.ruleFor(g.id(), g.itemId());
                if (rule == null || (rule.interchangeable()
                        && tag.equals(CommonTagAliases.displayTagLabel(rule.tagSpec(), false)))) {
                    TagGoodsRule filter = rule == null || rule.excludeItemIds().isEmpty() ? null : rule;
                    tags.computeIfAbsent(new TagKey(tag, enchantment, filter), ignored -> new Quotes()).bid(g);
                }
            }
            Metal metal = enchantment == null ? metal(g) : null;
            if (metal != null) metals.computeIfAbsent(metal, ignored -> new Quotes()).record(g);
        }

        Set<Pair> reported = new HashSet<>();
        for (Map.Entry<Key, Quotes> entry : items.entrySet()) {
            Quotes q = entry.getValue();
            compare(q, q, entry.getKey().name(), out, reported);
        }

        // Group first. Repeated declarations of a tag do not multiply the cost of expanding
        // that tag. Only a village purchase can substitute members for the named item.
        Map<String, Set<String>> members = new HashMap<>();
        for (var entry : tags.entrySet()) {
            TagKey key = entry.getKey();
            Set<String> ids = members.computeIfAbsent(key.name(), tag -> resolve(tag, tagMembers));
            for (String item : ids) {
                if (!key.accepts(item)) continue;
                Quotes target = items.computeIfAbsent(new Key(item, key.enchantment()), ignored -> new Quotes());
                target.bid(entry.getValue().low);
                target.bid(entry.getValue().high);
            }
        }
        // A tag can overlap a different tag on one real item. Compare each tag's own bids to
        // the extrema on its accepted items. A seller must actually supply one of these items.
        for (var entry : tags.entrySet()) {
            TagKey key = entry.getKey();
            Quotes accepted = new Quotes();
            for (String id : members.get(key.name())) {
                if (!key.accepts(id)) continue;
                accepted.merge(items.get(new Key(id, key.enchantment())));
            }
            compare(entry.getValue(), accepted, key.name(), out, reported);
        }
        for (var entry : metals.entrySet()) {
            Metal m = entry.getKey();
            if ("block".equals(m.form())) continue;
            String next = "nugget".equals(m.form()) ? "ingot" : "block";
            Quotes bulk = metals.get(new Metal(m.material(), next));
            if (bulk != null) conversion(entry.getValue(), bulk,
                    "nugget".equals(m.form()) ? "粒" : "锭", "ingot".equals(next) ? "锭" : "块", out);
        }
        return List.copyOf(out);
    }

    private static Set<String> resolve(String tag, Function<String, Collection<String>> resolver) {
        Set<String> ids = new HashSet<>();
        for (String alias : CommonTagAliases.expandTagCandidates(tag)) {
            Collection<String> found = resolver.apply(alias);
            if (found == null) continue;
            for (String id : found) {
                if (id == null || id.isBlank()) continue;
                String normalized = id.trim().toLowerCase(Locale.ROOT);
                if (!"minecraft:air".equals(normalized)) ids.add(normalized);
            }
        }
        return ids;
    }

    private static void inspect(TradeGood g, int maxLevel, List<Finding> out) {
        if (!g.isBuyableByVillage() && !g.isSellableByVillage()) {
            out.add(new Finding("disabled", g.id(), "", "常规收购和出售都已关闭，请启用至少一个方向或移除条目。"));
        }
        if (g.minLevel() > maxLevel) {
            out.add(new Finding("level", g.id(), "", "最低等级 " + g.minLevel()
                    + " 超出当前村庄上限 " + maxLevel + "，请下调 minLevel。"));
        }
        if (g.isBiomeExclusive() && g.isSellableByVillage() && g.biomeAffinities().isEmpty()) {
            out.add(new Finding("biome", g.id(), "", "限定产区却没有出售地，请填写 biomeAffinities 或关闭产区限定。"));
        }
        if (g.longTerm()) {
            List<String> issues = new ArrayList<>();
            if (g.minLevel() != 1) issues.add("从 1 级开放");
            if (g.industrialTierRequired().level() != 0) issues.add("工业阶段设为 0");
            if (g.requiredMilestoneId() != null) issues.add("移除里程碑限制");
            if (g.isSeasonalCrop()) issues.add("改为全年供应");
            if (g.isBiomeExclusive() && g.isBuyableByVillage() && g.demandBiomes().isEmpty()) {
                issues.add("补全收购地 demandBiomes");
            }
            // Contract offers carry no enchantment specification.
            if (g.optionalEnchantmentSpec() != null) issues.add("去掉无法保留的附魔条件");
            if (!issues.isEmpty()) out.add(new Finding("long_term", g.id(), "",
                    "长期候选需" + String.join("、", issues) + "，也可关闭 longTerm。"));
        }
        if (g.weeklyLimit() < g.baseMinQty()) {
            out.add(new Finding("weekly_limit", g.id(), "", "周限 " + g.weeklyLimit() + " 低于基础最小量 "
                    + g.baseMinQty() + "，请核对 weeklyLimit 和 baseMinQty。"));
        }
        int units = Math.min(g.baseMaxQty(), g.weeklyLimit());
        if (units > ZONE_UNITS || (g.weeklyLimit() != Integer.MAX_VALUE && g.weeklyLimit() > ZONE_UNITS)) {
            out.add(new Finding("quantity", g.id(), "", "基础批量或显式周限超过 " + ZONE_UNITS
                    + " 件，按每格 64 件已超单区仓容。请下调 baseMaxQty 或 weeklyLimit。"));
        }
        BigInteger total = value(g).multiply(BigInteger.valueOf(units));
        if (total.multiply(BigInteger.valueOf(4)).compareTo(MAX_MONEY) > 0) {
            String reason = total.compareTo(MAX_MONEY) > 0 ? "基础货值已超出" : "按默认最高 4 倍报价，货值可能超出";
            out.add(new Finding("overflow", g.id(), "", reason + "整数金额范围，请降低 basePrice 或周限。"));
        } else if (total.compareTo(BigInteger.valueOf(LARGE_ORDER)) > 0) {
            out.add(new Finding("order_value", g.id(), "", "按基价 " + g.basePrice() + " UC 和 " + units
                    + " 件计，单批达 " + total + " UC。请核对单价、计量单位和周限。"));
        }
    }

    private static BigInteger value(TradeGood g) { return BigInteger.valueOf(g.basePrice()); }

    // Ignore ordinary local premiums such as 3 -> 4 UC. Compare integer products so even
    // Long.MAX_VALUE and exact threshold ties cannot overflow or lose precision.
    private static boolean inverted(BigInteger sell, BigInteger buy) {
        return buy.shiftLeft(1).compareTo(sell.multiply(BigInteger.valueOf(3))) >= 0;
    }

    private static void compare(Quotes bids, Quotes supply, String key, List<Finding> out, Set<Pair> reported) {
        if (supply.low == null) return;
        TradeGood ask = supply.cheapestSale;
        TradeGood bid = bids.highestBid;
        if (ask != null && bid != null && inverted(value(ask), value(bid))) {
            if (reported.add(new Pair(ask.id(), bid.id()))) {
                out.add(new Finding("inverted", bid.id(), ask.id(), key + " 的出售基价为 " + ask.basePrice()
                        + " UC，收购基价却为 " + bid.basePrice() + " UC。请调低收购价或收窄可交付标签。"));
            }
        }
        spread(supply.low, bids.high, key, out, reported);
        if (bids != supply) spread(bids.low, supply.high, key, out, reported);
    }

    private static void spread(TradeGood low, TradeGood high, String key, List<Finding> out, Set<Pair> reported) {
        if (high.basePrice() / 2 < low.basePrice() || !reported.add(new Pair(low.id(), high.id()))) return;
        out.add(new Finding("spread", high.id(), low.id(), key + " 对应基价为 " + low.basePrice() + " 和 "
                + high.basePrice() + " UC，请统一同物报价或拆分可交付标签。"));
    }

    private static Metal metal(TradeGood g) {
        String item = g.itemId().substring(g.itemId().indexOf(':') + 1);
        for (String form : List.of("nugget", "ingot", "block")) {
            String material = null;
            if (item.endsWith("_" + form)) material = item.substring(0, item.length() - form.length() - 1);
            else if (item.startsWith(form + "_")) material = item.substring(form.length() + 1);
            Metal m = knownMetal(material, form);
            if (m != null) return m;
        }
        if (g.optionalTag() == null) return null;
        String tag = CommonTagAliases.displayTagLabel(g.optionalTag(), false);
        if (!tag.startsWith("#c:")) return null;
        String[] pair = tag.substring(3).split("/", 2);
        if (pair.length != 2) return null;
        return switch (pair[0]) {
            case "nuggets" -> knownMetal(pair[1], "nugget");
            case "ingots" -> knownMetal(pair[1], "ingot");
            case "storage_blocks" -> knownMetal(pair[1], "block");
            default -> null;
        };
    }

    private static Metal knownMetal(String material, String form) {
        if (material == null) return null;
        if ("aluminium".equals(material)) material = "aluminum";
        return METALS.contains(material) ? new Metal(material, form) : null;
    }

    private static void conversion(Quotes small, Quotes large, String unit, String bulk, List<Finding> out) {
        TradeGood low = small.cheapestSale, high = large.highestBid;
        if (low != null && high != null && inverted(value(low).multiply(NINE), value(high))) {
            out.add(new Finding("compress_9", high.id(), low.id(), "启发式估算，9 " + unit + " 成本 "
                    + value(low).multiply(NINE) + " UC，合成 1 " + bulk + " 的收购基价为 " + high.basePrice()
                    + " UC。请核实配方，并下调压缩品收购价。"));
        }
        low = large.cheapestSale;
        high = small.highestBid;
        if (low != null && high != null && inverted(value(low), value(high).multiply(NINE))) {
            out.add(new Finding("decompress_9", high.id(), low.id(), "启发式估算，1 " + bulk + " 成本 "
                    + low.basePrice() + " UC，拆成 9 " + unit + " 按收购基价共 " + value(high).multiply(NINE)
                    + " UC。请核实配方，并下调散件收购价。"));
        }
    }

    /** Only the extreme quotes can maximize a price disparity. No Cartesian product of goods. */
    private static final class Quotes {
        private TradeGood low;
        private TradeGood high;
        private TradeGood cheapestSale;
        private TradeGood highestBid;

        void record(TradeGood g) {
            include(g);
            if (g.isSellableByVillage()) cheapestSale = cheaper(cheapestSale, g);
            if (g.isBuyableByVillage()) highestBid = dearer(highestBid, g);
        }

        void bid(TradeGood g) {
            include(g);
            highestBid = dearer(highestBid, g);
        }

        private void include(TradeGood g) {
            low = cheaper(low, g);
            high = dearer(high, g);
        }

        void merge(Quotes other) {
            include(other.low);
            include(other.high);
            if (other.cheapestSale != null) cheapestSale = cheaper(cheapestSale, other.cheapestSale);
        }

        private static TradeGood cheaper(TradeGood a, TradeGood b) {
            return a == null || b.basePrice() < a.basePrice()
                    || (b.basePrice() == a.basePrice() && b.id().compareTo(a.id()) < 0) ? b : a;
        }

        private static TradeGood dearer(TradeGood a, TradeGood b) {
            return a == null || b.basePrice() > a.basePrice()
                    || (b.basePrice() == a.basePrice() && b.id().compareTo(a.id()) < 0) ? b : a;
        }
    }
}
