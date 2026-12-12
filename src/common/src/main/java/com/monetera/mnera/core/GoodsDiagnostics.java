package com.monetera.mnera.core;

import com.monetera.mnera.api.market.PricingContext;
import com.monetera.mnera.village.VillageRecord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** One read-only view of the server catalog. Never rerolls orders or draws from the village RNG. */
public final class GoodsDiagnostics {
    private final GoodsCatalog catalog;
    private final Predicate<String> exists;
    private final Predicate<String> loaded;
    private final boolean forge;
    private final Function<String, Collection<String>> members;
    private final List<TradeGood> available;

    /** Builds the same live item list as a village refresh, caching tag members only for this invocation. */
    public GoodsDiagnostics(GoodsCatalog catalog, Predicate<String> exists, Predicate<String> loaded,
            Function<String, Optional<String>> first, Function<String, Collection<String>> all, boolean forge) {
        this.catalog = catalog;
        this.exists = exists;
        this.loaded = loaded;
        this.forge = forge;
        Map<String, Collection<String>> cache = new LinkedHashMap<>();
        members = key -> cache.computeIfAbsent(CommonTagAliases.displayTagLabel(key, false), k -> {
            Set<String> ids = new LinkedHashSet<>();
            for (String alias : CommonTagAliases.expandTagCandidates(k)) {
                Collection<String> matches = all.apply(alias);
                if (matches != null) ids.addAll(matches);
            }
            return ids;
        });
        available = catalog.getAvailableGoods(exists, loaded, first, members);
    }

    /** Returns actionable static checks on the active layer, without modifying anyone's prices. */
    public List<GoodsAudit.Finding> audit() {
        return GoodsAudit.review(available, members, catalog);
    }

    /** Bounded chat output, also used on the first server tick with newly bound item tags. */
    public List<String> auditPage(int requested) {
        var findings = audit();
        int pages = Math.max(1, (findings.size() + 5) / 6);
        int page = Math.max(1, Math.min(pages, requested));
        List<String> rows = new ArrayList<>();
        rows.add("[Monetera] 可用商品 " + available.size() + " · 数值提示 " + findings.size()
                + " · 第 " + page + "/" + pages + " 页");
        for (var f : findings.subList((page - 1) * 6, Math.min(page * 6, findings.size()))) {
            rows.add(format(f));
        }
        if (page < pages) rows.add("/mnera goods audit " + (page + 1));
        return rows;
    }

    private static String format(GoodsAudit.Finding f) {
        return "[" + f.code() + "] " + f.goodId() + (f.relatedId().isEmpty() ? "" : " ↔ " + f.relatedId())
                + "  " + f.message();
    }

    /** Looks up an item, entry, batch rule or tag. A missing village uses a clearly marked reference quote. */
    public List<String> inspect(String raw, VillageRecord village, IndustrialTier ownerTier, Set<String> milestones,
            Season season, MacroEconomyEngine economy, MneraConfig cfg, long tick) {
        String q = raw.trim();
        boolean byTag = q.startsWith("#");
        String label = byTag ? CommonTagAliases.displayTagLabel(q, forge) : "";
        var lines = new ArrayList<String>();
        int level = village == null ? 1 : village.getLevel();
        String biome = village == null ? "plains" : village.getBiomeStyle().id();
        long balance = village == null ? 500L : village.getVillageBalance();
        int tier = IndustrialTier.effectiveUnlockedTier(level, ownerTier, cfg.enforceIndustrialTierCap());
        boolean seasonal = season.isActive() && cfg.enableSeasonalArbitrage();
        String context = village == null ? "附近无村庄，平原参考价" : village.getVillageName() + " · " + biome;
        lines.add("[Monetera] " + q + " · " + context + " Lv." + level + " · " + season.key());
        Set<String> tracked = catalog.knownIds(q);
        Set<String> matched = new LinkedHashSet<>();
        List<TradeGood> found = new ArrayList<>();
        for (var g : available) {
            var rule = catalog.ruleFor(g.id(), g.itemId());
            if (g.itemId().equals(q) || g.id().equals(q) || tracked.contains(g.id())
                    || (rule != null && rule.ruleId().equals(q))
                    || (byTag && (label.equals(CommonTagAliases.displayTagLabel(g.optionalTag(), forge))
                            || rule != null && label.equals(CommonTagAliases.displayTagLabel(rule.tagSpec(), forge))))) {
                found.add(g);
                matched.add(g.id());
            }
        }
        if (!byTag && exists.test(q)) {
            for (var g : available) {
                if (g.isBuyableByVillage() && g.optionalTag() != null && !matched.contains(g.id())
                        && catalog.matchesDelivery(g.id(), g.itemId(), g.optionalTag(), q,
                                (item, tag) -> members.apply(tag).contains(item))) {
                    found.add(g);
                    matched.add(g.id());
                }
            }
        }
        for (var rule : catalog.rules().allRules()) {
            if (lines.size() >= 6) break;
            if (rule.ruleId().equals(q) || byTag && label.equals(CommonTagAliases.displayTagLabel(rule.tagSpec(), forge))
                    || rule.isExcluded(q) && members.apply(rule.tagSpec()).contains(q)) {
                lines.add("规则 " + rule.ruleId() + " · " + rule.tagSpec() + " · "
                        + (rule.isExcluded(q) ? "已排除此物品" : rule.interchangeable() ? "成员通用" : "成员独立")
                        + " · " + members.apply(rule.tagSpec()).size() + " 个注册成员");
                lines.add("来源 " + String.join(" → ", catalog.rules().sources(rule.ruleId())));
            }
        }
        tracked.removeAll(matched);
        for (String id : tracked.stream().limit(4).toList()) {
            var g = catalog.getById(id).orElse(null);
            String reason = g == null ? "已禁用或被替换" : g.requiredModId() != null && !loaded.test(g.requiredModId())
                    ? "缺少模组 " + g.requiredModId() : !exists.test(g.itemId())
                    ? "物品未注册 " + g.itemId() : "当前未激活";
            lines.add(id + " · " + reason + " · " + String.join(" → ", catalog.sources(id, g == null ? q : g.itemId())));
        }
        if (found.isEmpty()) {
            if (lines.size() == 1 && !catalog.rules().sources(q).isEmpty()) {
                lines.add("标签规则已禁用 · " + String.join(" → ", catalog.rules().sources(q)));
            }
            lines.add("无可用商品。请检查注册 ID、前置模组、排除列表、标签成员及重载日志。");
            return lines;
        }
        lines.add("匹配 " + found.size() + " 项" + (found.size() > 4 ? "，仅列前 4 项，请用具体条目 ID 查询" : ""));
        for (var g : found.stream().limit(4).toList()) {
            lines.add(g.id() + " · " + g.itemId() + " · " + g.categoryId() + " · 基价 " + g.basePrice()
                    + " UC · Lv." + g.minLevel() + "–" + g.maxLevel() + " · 工业 " + g.industrialTierRequired().level()
                    + (g.weeklyLimit() == Integer.MAX_VALUE ? "" : " · 每周上限 " + g.weeklyLimit()));
            lines.add("来源 " + String.join(" → ", catalog.sources(g.id(), g.itemId())));
            if (g.optionalTag() != null) {
                var rule = catalog.ruleFor(g.id(), g.itemId());
                List<String> alternatives = members.apply(g.optionalTag()).stream()
                        .filter(i -> !i.equals(g.itemId()) && (rule == null || !rule.isExcluded(i))).limit(5).toList();
                lines.add((g.isBuyableByVillage() ? "可交付标签 " : "供货标签 ")
                        + CommonTagAliases.displayTagLabel(g.optionalTag(), forge)
                        + (alternatives.isEmpty() ? " · 当前无其他成员" : " · " + String.join(", ", alternatives)));
            }
            boolean reserved = village != null && village.projects().reserved(g.itemId(), g.optionalTag(), members);
            boolean offered = village != null && village.projects().offers().stream().anyMatch(o -> o.id().equals(g.id()));
            boolean active = village != null && village.getActiveOrders().stream().anyMatch(o -> o.displayHint().equals(g.id()));
            for (boolean buy : new boolean[]{true, false}) {
                String why = GoodsEligibility.seasonal(g, buy, level, biome, tier, milestones, seasonal, season);
                if ("方向未启用".equals(why)) continue;
                var ctx = new PricingContext(g, level, balance, biome, season, buy, economy, tick, null, null, Map.of());
                long low = economy.pricingPipeline().evaluate(ctx, 1 - cfg.orderPriceVariation()).finalUnitPrice();
                long high = economy.pricingPipeline().evaluate(ctx, 1 + cfg.orderPriceVariation()).finalUnitPrice();
                String stable = GoodsEligibility.longTerm(g, buy, biome);
                String weekly = reserved ? "已有同类长期合同" : !why.isEmpty() ? why
                        : !g.matchesLevel(level) && GoodsEligibility.fallback(g, level) ? "仅补位" : "可抽取";
                lines.add((buy ? "村收" : "村出") + "估价 " + low + "–" + high + " UC · 时令 " + weekly
                        + " · 长期 " + (stable.isEmpty() ? offered ? "已入候选" : "新村或空位可抽取" : stable));
            }
            if (active) {
                for (var o : village.getActiveOrders()) {
                    if (o.displayHint().equals(g.id())) lines.add("本周定价 " + o.unitPrice() + " UC · 剩余 " + o.remainingQty());
                }
            }
        }
        audit().stream().filter(f -> matched.contains(f.goodId()) || matched.contains(f.relatedId()))
                .limit(3).map(GoodsDiagnostics::format).forEach(lines::add);
        return lines;
    }
}
