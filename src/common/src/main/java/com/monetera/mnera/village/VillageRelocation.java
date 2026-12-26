package com.monetera.mnera.village;

import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MintIngredient;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** A move belongs to the world record. A copied or lost beacon never creates or loses a village. */
public record VillageRelocation(
        UUID ticket, String sourceStyle, List<Building> buildings, List<Resident> residents) {
    public VillageRelocation {
        Objects.requireNonNull(ticket);
        if (sourceStyle == null || sourceStyle.isBlank())
            throw new IllegalArgumentException("Missing theme");
        buildings = List.copyOf(buildings);
        residents = List.copyOf(residents);
        if (residents.stream().map(Resident::id).distinct().count() != residents.size())
            throw new IllegalArgumentException("Duplicate resident");
    }

    /** The original lot fixes the cottage variant independently of the future village centre. */
    public record Building(ProjectType type, String profession, int x, int z, boolean narrow) {
        public Building {
            Objects.requireNonNull(type);
            Objects.requireNonNull(profession);
            if (!type.isResidential()
                    && !type.isAidWorkplace()
                    && type != ProjectType.CROP_FARM
                    && type != ProjectType.ANIMAL_RANCH)
                throw new IllegalArgumentException("Not a building");
        }

        boolean housing() {
            return type.isResidential()
                    || profession.equals("mnera:villa")
                    || profession.equals("mnera:townhouse");
        }

        int units() {
            return switch (type) {
                case MEDIUM_RESIDENCE, AID_WORKPLACE_LARGE -> 2;
                case MULTI_STORY_TOWNHOUSE -> 3;
                default -> 1;
            };
        }

        StructureBlueprint blueprint(VillageRecord town, WorkplaceCatalog catalog) {
            if (type.isAidWorkplace()) {
                WorkplaceSize size =
                        type == ProjectType.AID_WORKPLACE_LARGE
                                ? WorkplaceSize.LARGE
                                : WorkplaceSize.SMALL;
                var civic = CivicProject.fromId(profession);
                if (civic != null && civic.isBuilding())
                    return DistrictArchitecture.blueprint(
                            civic, size, town.getBiomeStyle(), town.palette());
                var work = catalog.getByProfessionId(profession).orElse(null);
                return work == null || !work.hasArchetype()
                        ? WorkplaceArchitectureCatalog.getGenericBlueprint(
                                size, town.getBiomeStyle(), town.palette())
                        : WorkplaceArchitectureCatalog.forPalette(
                                work, size, town.getBiomeStyle(), town.palette());
            }
            if (narrow
                    && (type == ProjectType.MEDIUM_RESIDENCE
                            || type == ProjectType.MULTI_STORY_TOWNHOUSE))
                return VillageArchitectureCatalog.compactHouse(
                        town.getBiomeStyle(), town.palette(), type);
            var spec = ProjectTypeRegistry.global().getById(type.name()).orElseThrow();
            return VillageArchitectureCatalog.getRegisteredBlueprint(town, spec).fixedAt(x, z);
        }
    }

    /** Only the server reads the entity snapshot. It never travels through an item or a packet. */
    public record Resident(UUID id, String data) {
        public Resident {
            Objects.requireNonNull(id);
            if (data == null || data.isBlank())
                throw new IllegalArgumentException("Missing resident");
        }
    }

    /** Fee paid by the player, separately from the existing municipal balance. */
    public static long fee(int buildings, int population) {
        if (buildings < 0 || population < 0) throw new IllegalArgumentException("Invalid census");
        return 100L + 50L * buildings + 25L * population;
    }

    /** Standard material bundles. Deposited materials are drawn first, then the player's main inventory. */
    public enum Material {
        LOG("minecraft:oak_log", 8),
        PLANK("minecraft:oak_planks", 24),
        STONE("minecraft:cobblestone", 16),
        GLASS("minecraft:glass_pane", 4),
        WOOL("minecraft:white_wool", 3);

        private final String item;
        private final int quantity;

        Material(String item, int quantity) {
            this.item = item;
            this.quantity = quantity;
        }

        private boolean accepts(String id, MintIngredient.TagMatcher tags) {
            return ExpansionDesire.matchesMaterial(id, item, tags)
                    || this == STONE
                            && Set.of(
                                            "minecraft:stone",
                                            "minecraft:stone_bricks",
                                            "minecraft:sandstone",
                                            "minecraft:smooth_sandstone",
                                            "minecraft:cut_sandstone",
                                            "minecraft:cobbled_deepslate")
                                    .contains(id);
        }
    }

    /** A single source stack can only be allocated once, including overlapping addon tags. */
    public record Take(boolean inbound, int slot, String item, int amount) {}

    public record Bill(
            long fee,
            List<Integer> required,
            List<Integer> recovered,
            List<Integer> stored,
            List<Integer> carried,
            List<Take> takes) {
        public boolean ready() {
            for (int i = 0; i < required.size(); i++)
                if (recovered.get(i) + stored.get(i) + carried.get(i) < required.get(i))
                    return false;
            return true;
        }
    }

    /** Quotes never extract items or change either account. */
    public static Bill quote(
            List<Building> buildings,
            int people,
            CooperationHubStorage storage,
            Map<Integer, SlotStack> bag,
            MintIngredient.TagMatcher tags) {
        return quote(buildings, people, storage, bag, tags, List.of());
    }

    // Demolition credits are material equivalents for this move, never inventory items.
    // A protected building is still rebuilt, but contributes nothing to recovery.
    static Bill quote(
            List<Building> buildings,
            int people,
            CooperationHubStorage storage,
            Map<Integer, SlotStack> bag,
            MintIngredient.TagMatcher tags,
            List<Building> demolished) {
        var verified = new ArrayList<>(buildings);
        for (var lot : demolished)
            if (!verified.remove(lot)) throw new IllegalArgumentException("Uncounted salvage");
        int salvageUnits = demolished.stream().mapToInt(Building::units).sum();
        int bedrooms =
                demolished.stream().filter(Building::housing).mapToInt(Building::units).sum();
        int units = buildings.stream().mapToInt(Building::units).sum();
        int housing = buildings.stream().filter(Building::housing).mapToInt(Building::units).sum();
        var recovered = new ArrayList<Integer>();
        var needed = new ArrayList<Integer>();
        var stock = new ArrayList<Integer>();
        var carried = new ArrayList<Integer>();
        var takes = new ArrayList<Take>();
        var remaining = new TreeMap<Integer, SlotStack>();
        for (var e : storage.exportNonEmptySlots())
            if (e.slot() < CooperationHubStorage.INBOUND_END_EXCLUSIVE)
                remaining.put(e.slot(), e.stack());
        for (var e : bag.entrySet())
            remaining.put(CooperationHubStorage.TOTAL_SLOTS + e.getKey(), e.getValue());
        for (var mat : Material.values()) {
            int need = mat.quantity * (mat == Material.WOOL ? housing : units);
            int fromHub = 0, fromBag = 0;
            needed.add(need);
            int credit = mat.quantity * (mat == Material.WOOL ? bedrooms : salvageUnits) / 2;
            recovered.add(credit);
            need -= credit;
            for (var it = remaining.entrySet().iterator(); need > 0 && it.hasNext(); ) {
                var e = it.next();
                var stack = e.getValue();
                if (!stack.nbtJson().isEmpty() || !mat.accepts(stack.itemId(), tags)) continue;
                boolean inbound = e.getKey() < CooperationHubStorage.TOTAL_SLOTS;
                int count = Math.min(need, stack.count());
                takes.add(
                        new Take(
                                inbound,
                                e.getKey() % CooperationHubStorage.TOTAL_SLOTS,
                                stack.itemId(),
                                count));
                if (inbound) fromHub += count;
                else fromBag += count;
                need -= count;
                if (count == stack.count()) it.remove();
                else e.setValue(SlotStack.of(stack.itemId(), stack.count() - count));
            }
            stock.add(fromHub);
            carried.add(fromBag);
        }
        return new Bill(
                fee(buildings.size(), people),
                List.copyOf(needed),
                List.copyOf(recovered),
                List.copyOf(stock),
                List.copyOf(carried),
                List.copyOf(takes));
    }

    /** The exact cells on the server and the plot outlines used by the destination preview. */
    public record Layout(
            String style,
            List<ConstructionJob> jobs,
            Map<BlockPos3i, String> cells,
            Set<BlockPos3i> paving,
            Set<BlockPos3i> groundCover) {
        public boolean sameSite(Layout other) {
            return other != null
                    && style.equals(other.style)
                    && cells.equals(other.cells)
                    && paving.equals(other.paving)
                    && groundCover.equals(other.groundCover)
                    && jobs.stream()
                            .map(ConstructionJob::getBoundingBox)
                            .toList()
                            .equals(
                                    other.jobs.stream()
                                            .map(ConstructionJob::getBoundingBox)
                                            .toList());
        }
    }

    /** Plan every structure against the same temporary town. A partial layout is never committed. */
    public Layout plan(
            VillageRecord source,
            BlockPos3i centre,
            String theme,
            TerrainProbe probe,
            WorkplaceCatalog catalog,
            Collection<VillageRecord> others) {
        var town =
                new VillageRecord(
                        source.getVillageId(),
                        source.getDimensionId(),
                        source.getVillageName(),
                        centre,
                        source.getBiomeStyle());
        town.setBiomeStyleId(theme);
        if (town.style().isEmpty()) return null;
        town.setLevel(source.getLevel());
        town.setExpansionRadiusBounds(10, Math.min(60, source.effectiveVillagerScanRadius() - 8));
        town.planning().torches = false;
        town.planning().settling = true;
        for (var other : others) {
            if (other == source
                    || other.inTransit()
                    || !other.getDimensionId().equals(town.getDimensionId())) continue;
            if (other.getHubPos().horizontalDistanceSq(centre) <= 96 * 96) return null;
            for (var area : other.getOccupiedZones()) town.addOccupiedZone(area);
            for (var plot : other.planning().plots()) town.addOccupiedZone(plot.box());
        }
        var planner = new ExpansionPlanner();
        var cells = new LinkedHashMap<BlockPos3i, String>();
        var jobs = new ArrayList<ConstructionJob>();
        var paving = new HashSet<BlockPos3i>();
        // Use full-height paths on slopes. A recessed dirt path below a one-block
        // rise would be too low for villagers to follow the surveyed route.
        String surface = town.palette().roadPrimary();
        if (surface.equals("minecraft:dirt_path")) surface = "minecraft:packed_mud";
        for (var building :
                buildings.stream()
                        .sorted(Comparator.comparingInt(Building::units).reversed())
                        .toList()) {
            var bp = building.blueprint(town, catalog);
            if (bp == null) return null;
            var plan =
                    planner.planBlueprintIgnoringZone(
                            town, bp, probe, "move_" + jobs.size(), true, null);
            if (!plan.success()) return null;
            for (var block : plan.job().getPlacements()) {
                var pos = block.pos();
                String state = block.blockStateSpec();
                // ExpansionSurvey uses the same path marker while routing subsequent houses.
                if (state.equals("minecraft:dirt_path")
                        && !plan.job().getBoundingBox().containsHorizontal(pos.x(), pos.z())) {
                    if (!canPave(probe, pos)) return null;
                    if (surface.equals(probe.blockId(pos.x(), pos.y(), pos.z()))) continue;
                    state = surface;
                    paving.add(pos);
                }
                if (pos.equals(centre) || cells.putIfAbsent(pos, state) != null) return null;
            }
            planner.commitPlan(town, plan, 0);
            jobs.add(plan.job());
        }
        plaza(centre, town.palette(), probe, jobs, cells, paving);
        var cover = new HashSet<BlockPos3i>();
        for (var tile : paving) {
            for (int dy = 1; dy <= 2; dy++) {
                var q = tile.above(dy);
                if (!cells.containsKey(q) && trimmable(probe.blockId(q.x(), q.y(), q.z())))
                    cover.add(q);
            }
        }
        return new Layout(
                theme,
                List.copyOf(jobs),
                Collections.unmodifiableMap(cells),
                Set.copyOf(paving),
                Set.copyOf(cover));
    }

    private static boolean trimmable(String block) {
        return switch (block) {
            case "minecraft:grass",
                    "minecraft:short_grass",
                    "minecraft:tall_grass",
                    "minecraft:short_dry_grass",
                    "minecraft:tall_dry_grass",
                    "minecraft:fern",
                    "minecraft:large_fern",
                    "minecraft:snow" ->
                    true;
            default -> false;
        };
    }

    // Apply the same rules to the square, the doorstep and every shared road.
    static boolean canPave(TerrainProbe t, BlockPos3i pos) {
        int x = pos.x(), y = pos.y(), z = pos.z();
        if (!t.isLoaded(x, y - 1, z)
                || !t.isLoaded(x, y + 2, z)
                || t.getSurfaceY(x, z) != y
                || !t.isSolidFoundation(x, y, z)
                || t.isProtectedOrOccupied(x, y, z)
                || t.isPlayerPlaced(x, y, z)
                || !t.isSolidFoundation(x, y - 1, z)
                || !t.hasHeadroom(x, y, z)) return false;
        for (int dy = 1; dy <= 2; dy++) {
            String id = t.blockId(x, y + dy, z);
            if (!t.isNaturalReplaceable(x, y + dy, z)
                    || t.isPlayerPlaced(x, y + dy, z)
                    || !("minecraft:air".equals(id) || trimmable(id))) return false;
        }
        return t.canReplaceGround(x, y, z)
                || switch (t.blockId(x, y, z)) {
                    case "minecraft:sand",
                            "minecraft:red_sand",
                            "minecraft:stone",
                            "minecraft:snow_block" ->
                            true;
                    default -> false;
                };
    }

    // Pave the meeting point and the stretches from each landing to the central square.
    private static void plaza(
            BlockPos3i centre,
            BiomePalette p,
            TerrainProbe t,
            List<ConstructionJob> jobs,
            Map<BlockPos3i, String> cells,
            Set<BlockPos3i> paving) {
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) continue;
                var tile = centre.offset(dx, -1, dz);
                if (!pave(
                        tile,
                        t,
                        cells,
                        paving,
                        Math.abs(dx) == 2 || Math.abs(dz) == 2 ? p.roadBorder() : p.floorBlock()))
                    continue;
                if (Math.abs(dx) != 2 || Math.abs(dz) != 2) continue;
                var pole = Aabb3i.fromOriginAndSize(tile.above(), 1, 3, 1);
                if (t.hasBlockingEntity(pole)) continue;
                boolean clear = true;
                for (int i = 1; i <= 3; i++) {
                    var pos = tile.above(i);
                    if (cells.containsKey(pos)
                            || !t.isLoaded(pos.x(), pos.y(), pos.z())
                            || !(t.blockId(pos.x(), pos.y(), pos.z()).equals("minecraft:air")
                                    || i <= 2 && trimmable(t.blockId(pos.x(), pos.y(), pos.z())))
                            || !t.isNaturalReplaceable(pos.x(), pos.y(), pos.z())) clear = false;
                }
                if (clear) {
                    cells.put(tile.above(), p.log());
                    cells.put(tile.above(2), p.lampPost());
                    cells.put(tile.above(3), p.lampLight());
                }
            }
        for (var job : jobs) {
            var step = job.sill();
            for (int i = 0; i < ExpansionPlanner.MAX_ROAD_SPUR_LENGTH; i++) {
                step = step.offset(job.getFacing(), 1);
                if (job.targetAt(step) != null && job.targetAt(step).endsWith("_stairs")) {
                    step = step.below();
                } else if (step.horizontalDistanceSq(centre) > 8) {
                    pave(step, t, cells, paving, p.roadBorder());
                }
            }
        }
    }

    private static boolean pave(
            BlockPos3i pos,
            TerrainProbe t,
            Map<BlockPos3i, String> cells,
            Set<BlockPos3i> paving,
            String block) {
        int x = pos.x(), y = pos.y(), z = pos.z();
        if (cells.containsKey(pos)
                || cells.containsKey(pos.above())
                || !canPave(t, pos)
                || block.equals(t.blockId(x, y, z))) return false;
        cells.put(pos, block);
        paving.add(pos);
        return true;
    }

    /** Stored separately from editable addon fields and from the disposable beacon. */
    public String save() {
        return JsonLite.toJson(
                Map.of(
                        "ticket",
                        ticket.toString(),
                        "style",
                        sourceStyle,
                        "buildings",
                        buildings.stream()
                                .map(
                                        b ->
                                                Map.of(
                                                        "type",
                                                        b.type.name(),
                                                        "profession",
                                                        b.profession,
                                                        "x",
                                                        b.x,
                                                        "z",
                                                        b.z,
                                                        "narrow",
                                                        b.narrow))
                                .toList(),
                        "people",
                        residents.stream()
                                .map(r -> Map.of("id", r.id.toString(), "entity", r.data))
                                .toList()));
    }

    /** Strict restore prevents accidentally settling a truncated passenger list. */
    public static VillageRelocation read(String text) {
        var obj = JsonLite.parseObject(text);
        var buildings = new ArrayList<Building>();
        for (var row : Objects.requireNonNull(JsonLite.asArray(obj.get("buildings")))) {
            var b = JsonLite.asObject(row);
            buildings.add(
                    new Building(
                            ProjectType.valueOf(JsonLite.getString(b, "type", "")),
                            JsonLite.getString(b, "profession", ""),
                            JsonLite.getInt(b, "x", 0),
                            JsonLite.getInt(b, "z", 0),
                            JsonLite.getBoolean(b, "narrow", false)));
        }
        var people = new ArrayList<Resident>();
        for (var row : Objects.requireNonNull(JsonLite.asArray(obj.get("people")))) {
            var r = JsonLite.asObject(row);
            people.add(
                    new Resident(
                            UUID.fromString(JsonLite.getString(r, "id", "")),
                            JsonLite.getString(r, "entity", "")));
        }
        return new VillageRelocation(
                UUID.fromString(JsonLite.getString(obj, "ticket", "")),
                JsonLite.getString(obj, "style", ""),
                buildings,
                people);
    }
}
