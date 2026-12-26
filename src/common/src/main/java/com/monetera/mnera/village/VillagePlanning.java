package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Durable land-use rules. Only confirmed decisions are saved, never a cached terrain result. */
public final class VillagePlanning {
    static final int LIMIT = 24;

    enum Use {
        HOUSING,
        INDUSTRY,
        FARM,
        BUSINESS,
        LOGISTICS,
        EXCLUDE
    }

    record Plot(String key, Use use, Aabb3i box, Facing2D face, boolean narrow, long maxCharge) {
        Plot(String key, Use use, Aabb3i box, Facing2D face, boolean narrow) {
            this(key, use, box, face, narrow, Long.MAX_VALUE);
        }

        boolean zone() {
            return key.isEmpty();
        }

        Map<String, Object> save() {
            return Map.ofEntries(
                    Map.entry("key", key),
                    Map.entry("use", use.name()),
                    Map.entry("face", face.name()),
                    Map.entry("narrow", narrow),
                    Map.entry("ceiling", maxCharge),
                    Map.entry("x", box.minX()),
                    Map.entry("y", box.minY()),
                    Map.entry("z", box.minZ()),
                    Map.entry("w", box.sizeX()),
                    Map.entry("h", box.sizeY()),
                    Map.entry("d", box.sizeZ()));
        }
    }

    boolean torches = true, trees, grade, platforms;
    // True only on the throwaway village used to survey a whole new settlement.
    boolean settling;

    private final Map<BlockPos3i, String> paving = new LinkedHashMap<>();

    // Only completed jobs are evidence of who placed a block. An exclusion box on
    // its own can also be a reservation, a player build, or an abandoned project.
    private static final int ENTRY_MARGIN = 6;
    private final Map<Aabb3i, Map<BlockPos3i, String>> constructed = new LinkedHashMap<>();

    void completed(ConstructionJob job) {
        var box = job.getBoundingBox();
        if (built.stream().noneMatch(p -> p.box.equals(box))) return;
        var cells = new LinkedHashMap<BlockPos3i, String>();
        var outside = box.padHorizontal(ENTRY_MARGIN);
        for (var block : job.getPlacements()) {
            var p = block.pos();
            if (box.contains(p)
                    || (!block.blockId().equals("minecraft:dirt_path")
                            && outside.containsHorizontal(p.x(), p.z())
                            && p.y() >= box.minY() - ENTRY_MARGIN
                            && p.y() <= box.maxY())) cells.put(p, block.blockId());
        }
        constructed.put(box, Map.copyOf(cells));
    }

    Map<BlockPos3i, String> constructed(Aabb3i box) {
        return constructed.getOrDefault(box, Map.of());
    }

    // A separate palette for each building keeps the persistent footprint small.
    private Map<String, Object> saveBuilt(Plot plot) {
        var row = new LinkedHashMap<>(plot.save());
        var cells = constructed.get(plot.box);
        if (cells == null) return row;
        // Eight bits each for local X and Z, followed by Y. The margin includes
        // the outside stair and its piers, but not a shared access road.
        var palette = new java.util.TreeMap<String, List<Integer>>();
        for (var e : cells.entrySet()) {
            var q = e.getKey();
            int dx = q.x() - plot.box.minX() + ENTRY_MARGIN,
                    dz = q.z() - plot.box.minZ() + ENTRY_MARGIN,
                    dy = q.y() - plot.box.minY() + ENTRY_MARGIN;
            palette.computeIfAbsent(e.getValue(), key -> new ArrayList<>())
                    .add((dy << 16) | (dz << 8) | dx);
        }
        palette.values().forEach(numbers -> numbers.sort(null));
        row.put("placed", palette);
        return row;
    }

    private void readBuilt(Aabb3i box, Object raw) {
        var palette = JsonLite.asObject(raw);
        if (palette == null) return;
        var cells = new LinkedHashMap<BlockPos3i, String>();
        for (var e : palette.entrySet()) {
            var points = JsonLite.asArray(e.getValue());
            if (points == null) return;
            for (var value : points) {
                if (!(value instanceof Number n)) return;
                int code = n.intValue();
                int dx = (code & 255) - ENTRY_MARGIN,
                        dz = ((code >> 8) & 255) - ENTRY_MARGIN,
                        dy = (code >>> 16) - ENTRY_MARGIN;
                if (dx >= box.sizeX() + ENTRY_MARGIN
                        || dz >= box.sizeZ() + ENTRY_MARGIN
                        || dy >= box.sizeY()) return;
                var p = box.minCorner().offset(dx, dy, dz);
                if (cells.putIfAbsent(p, e.getKey()) != null) return;
            }
        }
        if (!cells.isEmpty()) constructed.put(box, Map.copyOf(cells));
    }

    List<Plot> built() {
        return List.copyOf(built);
    }

    // A plank plaza or sandstone path is only a walking surface where the village
    // actually laid it. Never give the planner write access to matching player floors.
    boolean publicWay(int x, int y, int z, String block) {
        return !paving.isEmpty() && block.equals(paving.get(new BlockPos3i(x, y, z)));
    }

    void startNewSite(VillageRelocation.Layout layout) {
        plots.clear();
        built.clear();
        constructed.clear();
        paving.clear();
        layout.cells()
                .forEach(
                        (p, block) -> {
                            if (layout.paving().contains(p)) paving.put(p, block);
                        });
        relocated();
    }

    private void readPaving(Object data) {
        var rows = JsonLite.asArray(data);
        if (rows == null) return;
        for (var entry : rows) {
            var row = JsonLite.asArray(entry);
            if (row != null
                    && row.size() == 4
                    && row.get(0) instanceof Number x
                    && row.get(1) instanceof Number y
                    && row.get(2) instanceof Number z
                    && row.get(3) instanceof String block
                    && !block.isBlank()) {
                paving.put(new BlockPos3i(x.intValue(), y.intValue(), z.intValue()), block);
            }
        }
    }

    private final List<Plot> plots = new ArrayList<>();
    private final List<Plot> built = new ArrayList<>();
    private final Map<UUID, SurveyDesk> desks = new LinkedHashMap<>();
    private int revision;

    void relocated() {
        desks.clear();
        revision++;
    }

    void clear() {
        paving.clear();
        plots.clear();
        built.clear();
        constructed.clear();
        desks.clear();
        torches = true;
        trees = grade = platforms = false;
        revision++;
    }

    /** Wrap both preview and live construction in the same village-specific read policy. */
    public TerrainProbe terrain(VillageRecord village, TerrainProbe probe) {
        return probe instanceof SiteTerrain ? probe : new SiteTerrain(village, probe);
    }

    static Use use(ProjectType type) {
        return switch (type) {
            case CROP_FARM, ANIMAL_RANCH -> Use.FARM;
            case TRERA_HELIPAD_PLAZA, TRERA_WATERFRONT_PIER, ROAD_AND_LAMPS -> Use.LOGISTICS;
            case AID_WORKPLACE_SMALL, AID_WORKPLACE_LARGE -> Use.BUSINESS;
            default -> Use.HOUSING;
        };
    }

    static Use use(WorkplaceSpec spec) {
        return switch (spec.professionId()) {
            case "mnera:villa", "mnera:townhouse" -> Use.HOUSING;
            case "mnera:factory",
                    "minecraft:armorer",
                    "minecraft:toolsmith",
                    "minecraft:weaponsmith",
                    "minecraft:mason" ->
                    Use.INDUSTRY;
            case "minecraft:farmer", "minecraft:shepherd", "minecraft:butcher" -> Use.FARM;
            default -> Use.BUSINESS;
        };
    }

    List<Plot> plots() {
        return List.copyOf(plots);
    }

    int revision() {
        return revision;
    }

    boolean excluded(int x, int z) {
        for (Plot p : plots)
            if (p.use == Use.EXCLUDE && p.box.containsHorizontal(x, z)) return true;
        return false;
    }

    boolean blocked(Aabb3i area, Plot own) {
        for (Plot p : plots)
            if (p != own && (!p.zone() || p.use == Use.EXCLUDE) && p.box.intersectsHorizontal(area))
                return true;
        return false;
    }

    boolean crowded(VillageRecord village) {
        int radius = village.getMaxExpansionRadius();
        long used = 0;
        for (var zone : village.getOccupiedZones())
            if (zone.center().horizontalDistanceSq(village.getHubPos()) <= (long) radius * radius)
                used += zone.padHorizontal(2).footprintArea();
        return used >= (long) radius * radius;
    }

    int preference(Use use, BlockPos3i center) {
        int best = 0;
        for (Plot p : plots) {
            if (!p.zone() || !p.box.containsHorizontal(center.x(), center.z())) continue;
            if (p.use == use) return 100;
            best = -20;
        }
        for (Plot p : built)
            if (p.use == use && p.box.center().horizontalDistanceSq(center) <= 28 * 28)
                return best + 15;
        return best;
    }

    List<Plot> preferred(Use use) {
        return plots.stream().filter(p -> p.zone() && p.use == use).toList();
    }

    Plot pin(String key, Aabb3i reserved) {
        for (Plot p : plots)
            if (!p.zone() && p.key.equals(key) && (reserved == null || p.box.equals(reserved)))
                return p;
        return null;
    }

    boolean add(Plot p, VillageRecord v) {
        if (plots.size() >= LIMIT || plots.contains(p)) return false;
        if (p.use == Use.EXCLUDE || !p.zone()) {
            if (blocked(p.box, null)) return false;
            for (ConstructionJob job : v.getConstructionQueue()) {
                if (p.box.intersectsHorizontal(job.getBoundingBox())) return false;
                for (WorldBlockPlacement block : job.getPlacements())
                    if (p.box.containsHorizontal(block.pos().x(), block.pos().z())) return false;
            }
            for (var aid : v.getAidProjects())
                if (aid.reservedZone() != null && p.box.intersectsHorizontal(aid.reservedZone()))
                    return false;
        }
        plots.add(p);
        revision++;
        return true;
    }

    void remove(int index) {
        plots.remove(index);
        revision++;
    }

    void commit(ConstructionJob job) {
        Plot found = null;
        for (Plot p : plots)
            if (!p.zone() && p.box.equals(job.getBoundingBox())) {
                found = p;
                break;
            }
        if (found != null) plots.remove(found);
        Use use = found != null ? found.use : job.landUse();
        built.add(
                new Plot(
                        job.getProjectTypeId(), use, job.getBoundingBox(), job.getFacing(), false));
        if (built.size() > 64) constructed.remove(built.remove(0).box);
        revision++;
    }

    void toggle(int index) {
        switch (index) {
            case 0 -> torches = !torches;
            case 1 -> trees = !trees;
            case 2 -> grade = !grade;
            case 3 -> platforms = !platforms;
            default -> {
                return;
            }
        }
        revision++;
    }

    SurveyDesk existing(UUID actor) {
        return desks.get(actor);
    }

    SurveyDesk desk(UUID player) {
        if (desks.size() >= 24 && !desks.containsKey(player))
            desks.remove(desks.keySet().iterator().next());
        return desks.computeIfAbsent(player, ignored -> new SurveyDesk());
    }

    /** Small, read-only GUI snapshot, in the existing village sync packet. */
    public Map<String, Object> snapshot(VillageRecord village, UUID actor, boolean manager) {
        var result = new LinkedHashMap<String, Object>();
        result.put("manager", manager);
        result.put("revision", revision);
        result.put("radius", village.getMaxExpansionRadius());
        result.put("hubX", village.getHubPos().x());
        result.put("hubZ", village.getHubPos().z());
        result.put("options", List.of(torches, trees, grade, platforms));
        result.put("plots", plots.stream().map(Plot::save).toList());
        var desk = desks.get(actor);
        if (desk != null) result.putAll(desk.view(revision));
        return result;
    }

    /** Serializes plans independently of the job queue and preexisting village data. */
    public String save() {
        return JsonLite.toJson(
                Map.of(
                        "torches",
                        torches,
                        "trees",
                        trees,
                        "grade",
                        grade,
                        "platforms",
                        platforms,
                        "plots",
                        plots.stream().map(Plot::save).toList(),
                        "paving",
                        paving.entrySet().stream()
                                .map(
                                        e -> {
                                            var tile = e.getKey();
                                            return List.of(
                                                    tile.x(), tile.y(), tile.z(), e.getValue());
                                        })
                                .toList(),
                        "built",
                        built.stream().map(this::saveBuilt).toList()));
    }

    /** An older save has no plans and enables standing torch relocation only. */
    public void restore(String raw) {
        clear();
        if (raw == null || raw.isBlank()) return;
        try {
            var obj = JsonLite.parseObject(raw);
            torches = JsonLite.getBoolean(obj, "torches", true);
            trees = JsonLite.getBoolean(obj, "trees", false);
            grade = JsonLite.getBoolean(obj, "grade", false);
            platforms = JsonLite.getBoolean(obj, "platforms", false);
            read(obj.get("plots"), plots, LIMIT);
            read(obj.get("built"), built, 64);
            readPaving(obj.get("paving"));
        } catch (RuntimeException malformed) {
            clear();
        }
    }

    private void read(Object value, List<Plot> into, int limit) {
        List<Object> entries = JsonLite.asArray(value);
        if (entries == null) return;
        for (Object entry : entries) {
            if (into.size() >= limit) break;
            var row = JsonLite.asObject(entry);
            if (row == null) continue;
            try {
                int x = JsonLite.getInt(row, "x", 0),
                        y = JsonLite.getInt(row, "y", 0),
                        z = JsonLite.getInt(row, "z", 0);
                int w = JsonLite.getInt(row, "w", 0),
                        h = JsonLite.getInt(row, "h", 0),
                        d = JsonLite.getInt(row, "d", 0);
                if (w < 1
                        || d < 1
                        || h < 1
                        || w > 128
                        || d > 128
                        || h > 256
                        || Math.abs((long) x) > 30000000
                        || Math.abs((long) z) > 30000000) continue;
                into.add(
                        new Plot(
                                JsonLite.getString(row, "key", ""),
                                Use.valueOf(JsonLite.getString(row, "use", "")),
                                Aabb3i.fromOriginAndSize(new BlockPos3i(x, y, z), w, h, d),
                                Facing2D.valueOf(JsonLite.getString(row, "face", "")),
                                JsonLite.getBoolean(row, "narrow", false),
                                JsonLite.getLong(row, "ceiling", Long.MAX_VALUE)));
                if (into == built) readBuilt(into.get(into.size() - 1).box, row.get("placed"));
            } catch (IllegalArgumentException ignored) {
                /* Keep independent valid reservations. */
            }
        }
    }
}
