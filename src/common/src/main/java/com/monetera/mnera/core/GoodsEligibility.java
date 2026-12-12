package com.monetera.mnera.core;

import java.util.Set;

/** Eligibility before weighting and budget checks. Used by the market and its read-only inspector. */
final class GoodsEligibility {
    private GoodsEligibility() {}

    static String longTerm(TradeGood g, boolean buying, String biome) {
        if (!g.longTerm()) return "未启用长期合作";
        if (g.isSeasonalCrop()) return "仅限全年供应";
        if (g.industrialTierRequired().level() != 0 || g.requiredMilestoneId() != null || g.minLevel() != 1)
            return "需要 1 级开放、工业 0 级且无里程碑";
        if (buying ? !g.isBuyableByVillage() : !g.isSellableByVillage()) return "方向未启用";
        if (g.isBiomeExclusive() && !(buying ? g.hasDemandBiome(biome) : g.hasBiomeAffinity(biome)))
            return "不符合限定群系";
        return "";
    }

    static boolean fallback(TradeGood good, int level) {
        return level > good.maxLevel() && good.industrialTierRequired().level() == 0
                && good.minLevel() == 1 && !good.isSeasonalCrop() && !good.isBiomeExclusive()
                && (good.longTerm() || good.category() == GoodsCategory.FOOD_BASIC
                        || good.category() == GoodsCategory.AGRICULTURE);
    }

    static boolean offSeasonBuy(TradeGood good, int level, String biome, boolean seasonal, Season season) {
        return seasonal && good.isSeasonalCrop() && good.isOffSeason(season) && good.minLevel() <= level
                && (!good.isBiomeExclusive() || good.hasBiomeAffinity(biome));
    }

    static String seasonal(TradeGood good, boolean buying, int level, String biome, int tier,
            Set<String> milestones, boolean seasonal, Season season) {
        if (good.industrialTierRequired().level() > tier) return "当前可用工业等级 " + tier;
        if (good.requiredMilestoneId() != null && !milestones.contains(good.requiredMilestoneId()))
            return "未达里程碑 " + good.requiredMilestoneId();
        if (buying && offSeasonBuy(good, level, biome, seasonal, season)) return "";
        if (buying ? !good.isBuyableByVillage() : !good.isSellableByVillage()) return "方向未启用";
        if (!good.matchesLevel(level) && !fallback(good, level)) return "村庄等级不符";
        if (good.isBiomeExclusive() && (buying
                ? !good.demandBiomes().isEmpty() && !good.hasDemandBiome(biome)
                : !good.hasBiomeAffinity(biome))) return "不符合限定群系";
        if (!buying && seasonal && good.isSeasonalCrop() && good.isOffSeason(season)) return "当前非收获季";
        return "";
    }
}
