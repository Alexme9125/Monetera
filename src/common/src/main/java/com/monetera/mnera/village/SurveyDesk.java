package com.monetera.mnera.village;

import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.village.VillagePlanning.Plot;
import com.monetera.mnera.village.VillagePlanning.Use;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Server-owned selection. The client sends navigation commands, never coordinates, prices or a blueprint. */
public final class SurveyDesk {
    private record Option(
            String key,
            String title,
            int level,
            Use use,
            WorkplaceSpec work,
            WorkplaceSize size,
            boolean slim) {}

    private final Map<String, Object> report = new LinkedHashMap<>();
    private int choice, span = 17, version = -1;
    private String ticket = "";
    private Plot preview;
    private BlockPos3i beacon;
    private Facing2D face = Facing2D.NORTH;
    private long lastSearch = Long.MIN_VALUE;

    long lastAt(BlockPos3i pos) {
        return pos.equals(beacon) ? lastSearch : Long.MIN_VALUE;
    }

    private long highlightUntil;
    private Aabb3i outline;
    private String shape = "";
    private BlockPos3i obstruction;

    private static List<Option> choices(WorkplaceCatalog catalog, Predicate<String> blockExists) {
        var choices = new ArrayList<Option>();
        for (ProjectType type :
                new ProjectType[] {
                    ProjectType.SMALL_COTTAGE,
                    ProjectType.MEDIUM_RESIDENCE,
                    ProjectType.MULTI_STORY_TOWNHOUSE,
                    ProjectType.CROP_FARM,
                    ProjectType.ANIMAL_RANCH,
                    ProjectType.ROAD_AND_LAMPS,
                    ProjectType.TRERA_WATERFRONT_PIER,
                    ProjectType.TRERA_HELIPAD_PLAZA
                }) {
            var spec = ProjectTypeRegistry.global().getById(type.name()).orElse(null);
            if (spec == null) continue;
            choices.add(
                    new Option(
                            spec.id(),
                            VillageIds.projectLabel(spec.id()),
                            spec.minVillageLevel(),
                            VillagePlanning.use(type),
                            null,
                            null,
                            false));
            if (type == ProjectType.MULTI_STORY_TOWNHOUSE)
                choices.add(
                        new Option(
                                spec.id(),
                                "gui.mnera.land.compact",
                                spec.minVillageLevel(),
                                Use.HOUSING,
                                null,
                                null,
                                true));
            if (type == ProjectType.MEDIUM_RESIDENCE)
                choices.add(
                        new Option(
                                spec.id(),
                                "gui.mnera.land.rowhouse",
                                spec.minVillageLevel(),
                                Use.HOUSING,
                                null,
                                null,
                                true));
        }
        for (Use use : Use.values())
            choices.add(
                    new Option(
                            "",
                            "gui.mnera.land." + use.name().toLowerCase(Locale.ROOT),
                            1,
                            use,
                            null,
                            null,
                            false));
        if (catalog != null)
            for (var work : catalog.getAvailableAidProjects(blockExists)) {
                var civic = CivicProject.fromId(work.professionId());
                if (!work.hasArchetype() || civic != null && !civic.isBuilding()) continue;
                String title =
                        civic == null
                                ? "entity.minecraft.villager."
                                        + VillageIds.displayKey(work.professionId())
                                                .replace("minecraft:", "")
                                : CivicProject.langKey(work.professionId());
                for (var size : WorkplaceSize.values()) {
                    choices.add(
                            new Option(
                                    "aid/" + work.professionId() + "/" + size.name(),
                                    title,
                                    work.minVillageLevel(size),
                                    VillagePlanning.use(work),
                                    work,
                                    size,
                                    false));
                }
            }
        return choices;
    }

    private static StructureBlueprint layout(Option option, VillageRecord v) {
        if (option.work == null) {
            if (option.slim)
                return VillageArchitectureCatalog.compactHouse(
                        v.getBiomeStyle(),
                        v.palette(),
                        ProjectTypeRegistry.global()
                                .getById(option.key)
                                .orElseThrow()
                                .legacyType());
            return VillageArchitectureCatalog.getRegisteredBlueprint(
                    v, ProjectTypeRegistry.global().getById(option.key).orElseThrow());
        }
        var civic = CivicProject.fromId(option.work.professionId());
        return civic == null
                ? WorkplaceArchitectureCatalog.forPalette(
                        option.work, option.size, v.getBiomeStyle(), v.palette())
                : DistrictArchitecture.blueprint(
                        civic, option.size, v.getBiomeStyle(), v.palette());
    }

    Map<String, Object> view(int revision) {
        var view = new LinkedHashMap<>(report);
        if (version == revision && preview != null) view.put("ticket", ticket);
        if (version != revision && !report.isEmpty()) view.put("reason", "changed");
        return view;
    }

    /** A physical beacon stands three cells northwest of the buildable corner. */
    public static void open(
            VillageRecord v,
            UUID user,
            BlockPos3i pos,
            boolean rotate,
            TerrainProbe raw,
            WorkplaceCatalog catalog,
            Predicate<String> exists,
            long tick) {
        SurveyDesk d = v.planning().desk(user);
        if (!pos.equals(d.beacon)) {
            d.face = Facing2D.NORTH;
            d.lastSearch = Long.MIN_VALUE;
        }
        if (rotate) d.lastSearch = Long.MIN_VALUE;
        d.beacon = pos;
        if (rotate) d.face = d.face.clockwise();
        d.run(v, "probe", raw, catalog, exists, tick, true);
    }

    /** The adapter has checked distance, dimension, partnership and the active menu. */
    public static boolean action(
            VillageRecord village,
            UUID actor,
            String command,
            TerrainProbe probe,
            WorkplaceCatalog catalog,
            Predicate<String> exists,
            long tick,
            boolean atBeacon) {
        if (actor == null
                || !village.isHubDeployed()
                || !village.isPartnered()
                || command == null
                || command.length() > 96
                || !village.style().isPresent()) return false;
        return village.planning()
                .desk(actor)
                .run(village, command, probe, catalog, exists, tick, atBeacon);
    }

    private boolean run(
            VillageRecord v,
            String command,
            TerrainProbe raw,
            WorkplaceCatalog catalog,
            Predicate<String> exists,
            long tick,
            boolean atBeacon) {
        var rules = v.planning();
        var args = command.split("/", 3);
        String operation = args[0];
        if (operation.equals("locate")
                && args.length == 3
                && args[1].equals(Integer.toString(rules.revision()))
                && args[2].matches("[0-9]{1,2}")) {
            int index = Integer.parseInt(args[2]);
            if (index >= rules.plots().size()) return false;
            reset();
            version = rules.revision();
            outline = rules.plots().get(index).box();
            report.put("state", "reserved");
            highlightUntil = tick + 500;
            return false;
        }
        if (operation.equals("view")) {
            highlightUntil = tick + 500;
            return false;
        }
        if (operation.equals("switch") || operation.equals("delete")) {
            if (args.length != 3
                    || !args[1].equals(Integer.toString(rules.revision()))
                    || !args[2].matches("[0-9]{1,2}")) return false;
            int i = Integer.parseInt(args[2]);
            if (operation.equals("delete")) {
                if (i >= rules.plots().size()) return false;
                rules.remove(i);
            } else rules.toggle(i);
            reset();
            return true;
        }
        if (operation.equals("confirm")) {
            if (atBeacon
                    || preview == null
                    || args.length != 2
                    || !args[1].equals(ticket)
                    || rules.revision() != version) return false;
            return confirm(v, raw, catalog, exists, tick);
        }
        if (!List.of("probe", "auto", "next", "prev", "group", "rotate", "size")
                .contains(operation)) return false;
        if (tick >= lastSearch && lastSearch != Long.MIN_VALUE && tick - lastSearch < 3)
            return false;
        lastSearch = tick;
        var options = choices(catalog, exists);
        choice = Math.floorMod(choice, options.size());
        if (operation.equals("auto")) {
            beacon = null;
            if (options.get(choice).key.isEmpty()) choice = 0;
        }
        if (operation.equals("next")) choice = (choice + 1) % options.size();
        if (operation.equals("prev")) choice = Math.floorMod(choice - 1, options.size());
        if (operation.equals("group")) {
            var old = options.get(choice);
            do {
                choice = (choice + 1) % options.size();
                var next = options.get(choice);
                if (old.key.isEmpty() != next.key.isEmpty()
                        || (old.work == null) != (next.work == null)) break;
            } while (choice != 0);
        }
        if (operation.equals("rotate")) face = face.clockwise();
        if (operation.equals("size")) span = span >= 33 ? 9 : span + 8;
        reset();
        Option o = options.get(choice);
        version = rules.revision();
        report.put("title", o.title);
        report.put("level", o.level);
        report.put("kind", o.key.isEmpty() ? "zone" : o.work == null ? "build" : "aid");
        report.put("size", o.size == null ? "" : o.size.name());
        report.put("index", choice + 1);
        report.put("count", options.size());
        report.put("span", span);
        report.put("manual", beacon != null);
        report.put("face", face.name());
        if (o.work != null && CivicProject.fromId(o.work.professionId()) == null)
            report.put("fallback", o.work.displayNameFallback());
        if (beacon != null
                && (!raw.isLoaded(beacon.x(), beacon.y(), beacon.z())
                        || !"mnera:construction_beacon"
                                .equals(raw.blockId(beacon.x(), beacon.y(), beacon.z())))) {
            report.put("reason", "beacon");
            return false;
        }
        if (v.getLevel() < o.level) {
            report.put("reason", "level");
            return false;
        }
        if (o.key.isEmpty()) {
            if (beacon == null) {
                report.put("reason", "beacon");
                return false;
            }
            var area = Aabb3i.singleBlock(beacon).padHorizontal(span / 2);
            if (rules.plots().size() >= VillagePlanning.LIMIT
                    || o.use == Use.EXCLUDE && rules.blocked(area, null)) {
                show(area, "blocked", tick);
                report.put("reason", "overlap");
                return false;
            }
            preview = new Plot("", o.use, area, face, false);
            show(area, "ready", tick);
            return false;
        }
        try {
            var bp = layout(o, v);
            var rotated = bp.rotated(face);
            Plot manual = null;
            if (beacon != null) {
                var box =
                        Aabb3i.fromOriginAndSize(
                                beacon.offset(3, 0, 3),
                                rotated.width(),
                                rotated.height(),
                                rotated.depth());
                manual = new Plot(o.key, o.use, box, face, o.slim);
            }
            var search = new SiteSearch(o.key, o.use, manual);
            var plan = new ExpansionPlanner().survey(v, bp, raw, "survey", true, null, search);
            report.put("direct", search.clean);
            report.put("work", search.changed);
            report.put("rejected", search.rejected);
            if (!plan.success()) {
                String issue =
                        search.rejected.entrySet().stream()
                                .max(Map.Entry.comparingByValue())
                                .map(Map.Entry::getKey)
                                .orElse("terrain");
                if (manual != null) {
                    obstruction = search.conflict;
                    if (obstruction != null
                            && raw.isLoaded(obstruction.x(), obstruction.y(), obstruction.z()))
                        report.put(
                                "block",
                                raw.blockId(obstruction.x(), obstruction.y(), obstruction.z()));
                    show(manual.box(), "blocked", tick);
                }
                report.put("reason", issue.equals("reserved") ? "occupied" : issue);
                return false;
            }
            preview =
                    new Plot(
                            o.key,
                            o.use,
                            plan.reservedZone(),
                            plan.facing(),
                            o.slim || search.narrow,
                            o.work == null ? plan.job().earthworksCost() : Long.MAX_VALUE);
            report.put("lights", search.lights);
            report.put("trees", search.trees);
            report.put("height", search.height);
            report.put("roads", search.roads);
            report.put("piles", search.piles);
            report.put("cost", o.work == null ? plan.job().earthworksCost() : 0L);
            report.put("face", plan.facing().name());
            report.put(
                    "fee",
                    o.work == null ? bp.policy().defaultBudgetCostUc() : o.work.baseCostUc(o.size));
            shape = Projection.shape(plan.job());
            show(
                    preview.box(),
                    search.trees + search.lights + search.height + search.piles + search.roads > 0
                            ? "adjust"
                            : "ready",
                    tick);
        } catch (RuntimeException | LinkageError invalid) {
            reset();
            report.put("reason", "changed");
        }
        return false;
    }

    private void show(Aabb3i box, String state, long tick) {
        report.put("box", new Plot("", Use.HOUSING, box, face, false).save());
        report.put("state", state);
        highlightUntil = tick + 500;
        outline = box;
        ticket = UUID.randomUUID().toString();
    }

    private void reset() {
        report.clear();
        preview = null;
        obstruction = null;
        outline = null;
        shape = "";
        ticket = "";
    }

    private boolean confirm(
            VillageRecord v,
            TerrainProbe probe,
            WorkplaceCatalog catalog,
            Predicate<String> exists,
            long tick) {
        var rules = v.planning();
        var pin = preview;
        if (beacon != null
                && (!probe.isLoaded(beacon.x(), beacon.y(), beacon.z())
                        || !"mnera:construction_beacon"
                                .equals(probe.blockId(beacon.x(), beacon.y(), beacon.z())))) {
            reset();
            report.put("reason", "beacon");
            return false;
        }
        ExpansionDesire newDesire = null;
        if (!pin.zone()) {
            var option =
                    choices(catalog, exists).stream()
                            .filter(o -> o.key.equals(pin.key()) && o.slim == pin.narrow())
                            .findFirst()
                            .orElse(null);
            if (option == null || v.getLevel() < option.level) {
                reset();
                report.put("reason", "changed");
                return false;
            }
            var checked = new SiteSearch(option.key, option.use, pin);
            var plan =
                    new ExpansionPlanner()
                            .survey(v, layout(option, v), probe, "review", true, null, checked);
            if (!plan.success()
                    || !pin.box().equals(plan.reservedZone())
                    || checked.lights != (int) report.get("lights")
                    || checked.trees != (int) report.get("trees")
                    || checked.roads != (int) report.get("roads")
                    || checked.piles != (int) report.get("piles")) {
                reset();
                report.put("reason", "changed");
                return false;
            }
            if (option.work == null && v.getActiveExpansion() == null) {
                var spec = ProjectTypeRegistry.global().getById(option.key).orElseThrow();
                newDesire = ExpansionDesire.createRegistered("survey_" + tick, spec, v, false);
            }
        }
        if (!rules.add(pin, v)) {
            reset();
            report.put("reason", "overlap");
            return false;
        }
        if (newDesire != null) v.setActiveExpansion(newDesire);
        version = rules.revision();
        preview = null;
        ticket = "";
        report.put("state", "reserved");
        report.put(
                "reason",
                pin.zone() ? "zoned" : pin.key().startsWith("aid/") ? "aid_reserved" : "reserved");
        highlightUntil = tick + 500;
        v.setNextAutoExpansionRetryTick(0L);
        return true;
    }

    /** Visible only to the manager who requested the preview. */
    static void project(
            VillageRecord v, UUID user, long tick, boolean holding, Projection.Draw draw) {
        var d = v.planning().existing(user);
        if (d != null
                && d.version == v.planning().revision()
                && tick < d.highlightUntil
                && d.outline != null) {
            String state = d.report.getOrDefault("state", "blocked").toString();
            draw.render(d.outline, d.shape, state, d.obstruction);
        }
        if (holding) for (Plot p : v.planning().plots()) draw.render(p.box(), "", "reserved", null);
    }
}
