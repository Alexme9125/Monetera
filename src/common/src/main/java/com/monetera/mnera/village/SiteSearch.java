package com.monetera.mnera.village;

import com.monetera.mnera.village.ExpansionPlanner.PlanResult;
import com.monetera.mnera.village.VillagePlanning.Plot;
import com.monetera.mnera.village.VillagePlanning.Use;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Short-lived comparison of candidate centers. Does not mutate a village or charge for a survey. */
final class SiteSearch {
    final String key;
    final Use use;
    final Plot exact;
    final Map<String, Integer> rejected = new LinkedHashMap<>();
    private final HashSet<Long> seen = new HashSet<>();
    private int bestScore = Integer.MIN_VALUE;
    int clean, changed, lights, trees, height, roads, piles;
    boolean narrow;
    PlanResult best;
    String reason = "terrain";
    BlockPos3i conflict;

    SiteSearch(String key, Use use, Plot exact) {
        this.key = key;
        this.use = use;
        this.exact = exact;
    }

    SiteSearch restart() {
        seen.clear();
        return this;
    }

    boolean visit(int x, int z) {
        reason = "terrain";
        conflict = null;
        return seen.add(((long) x << 32) ^ (z & 0xffffffffL));
    }

    void reject(String reason, BlockPos3i p) {
        this.reason = reason;
        conflict = p;
    }

    void countRejection() {
        rejected.merge(reason, 1, Integer::sum);
    }

    void accept(
            VillageRecord village, TerrainProbe t, PlanResult plan, boolean byRoad, boolean slim) {
        var job = plan.job().landUse(use);
        var area = plan.reservedZone();
        int torches = 0, treeCount = 0, route = 0, water = 0;
        int rise = job.getOrigin().y() - area.minY();
        for (WorldBlockPlacement b : job.getPlacements()) {
            var pos = b.pos();
            if (TerrainProbe.standingTorch(t.blockId(pos.x(), pos.y(), pos.z()))) torches++;
            if (b.blockId().equals("minecraft:dirt_path")
                    && !area.containsHorizontal(pos.x(), pos.z())) route++;
            if (b.blockStateSpec().endsWith("[waterlogged=true]")) water++;
        }
        if (village.planning().trees) {
            for (int x = area.minX(); x <= area.maxX(); x++)
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    if (job.targetAt(new BlockPos3i(x, job.getOrigin().y(), z)) == null) continue;
                    String id = t.blockId(x, t.getSurfaceY(x, z) + 1, z);
                    if (id.endsWith("_log") || id.equals("minecraft:bamboo")) treeCount++;
                }
        }
        boolean clear = torches + treeCount + rise + water == 0;
        if (clear) clean++;
        else changed++;
        int distance = (int) area.center().horizontalDistance(village.getHubPos());
        int score =
                village.planning().preference(use, area.center())
                        + (byRoad ? 25 : 0)
                        + (clear ? 30 : 0)
                        + Math.max(0, 10 - distance / 5)
                        - torches
                        - 5 * treeCount
                        - 6 * rise
                        - route
                        - water;
        if (best != null && score <= bestScore) return;
        bestScore = score;
        best = plan;
        lights = torches;
        trees = treeCount;
        height = rise;
        roads = route;
        piles = water;
        narrow = slim;
        job.earthworks = surcharge(village);
    }

    /** Bounded shortlist, with a complete fallback search if the village is crowded. */
    boolean enough() {
        return clean + changed >= 10 && clean > 0 || clean + changed >= 18;
    }

    long surcharge(VillageRecord v) {
        return v.planning().grade ? 5L * height + piles + roads : 0;
    }
}
