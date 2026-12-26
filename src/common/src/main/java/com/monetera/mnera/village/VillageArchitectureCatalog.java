package com.monetera.mnera.village;

import static com.monetera.mnera.village.VillageRoofs.window;

import com.monetera.mnera.api.commerce.ProjectTypeRegistry.ProjectTypeSpec;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Procedural 3D architectural blueprint catalog covering all 7 {@link BiomeStyle}s and all
 * {@link ProjectType}s (cached canonical blueprints with on-demand 4-way {@link Facing2D} rotation).
 */
public final class VillageArchitectureCatalog {

    private static final Map<BiomeStyle, Map<ProjectType, StructureBlueprint>> CACHE = buildCache();

    private VillageArchitectureCatalog() {
    }

    /**
     * Returns the canonical {@link Facing2D#NORTH}-facing {@link StructureBlueprint} for the given
     * biome style and project type.
     *
     * @param biomeStyle village architectural style
     * @param projectType structure category
     * @return immutable bottom-up sorted blueprint
     */
    public static StructureBlueprint getBlueprint(BiomeStyle biomeStyle, ProjectType projectType) {
        Objects.requireNonNull(biomeStyle, "biomeStyle");
        Objects.requireNonNull(projectType, "projectType");
        return CACHE.get(biomeStyle).get(projectType);
    }

    /**
     * Returns the {@link StructureBlueprint} for the given biome style and project type rotated
     * to {@code facing}.
     *
     * @param biomeStyle village architectural style
     * @param projectType structure category
     * @param facing desired placement orientation
     * @return immutable rotated blueprint
     */
    public static StructureBlueprint getBlueprint(
            BiomeStyle biomeStyle, ProjectType projectType, Facing2D facing) {
        Objects.requireNonNull(facing, "facing");
        return getBlueprint(biomeStyle, projectType).rotated(facing);
    }

    private static Map<BiomeStyle, Map<ProjectType, StructureBlueprint>> buildCache() {
        Map<BiomeStyle, Map<ProjectType, StructureBlueprint>> outer = new EnumMap<>(BiomeStyle.class);
        for (BiomeStyle style : BiomeStyle.values()) {
            Map<ProjectType, StructureBlueprint> inner = new EnumMap<>(ProjectType.class);
            for (ProjectType type : ProjectType.values()) {
                inner.put(type, generate(style, type));
            }
            outer.put(style, inner);
        }
        return outer;
    }

    /** Resolves custom providers or an existing template with the current village palette. */
    public static StructureBlueprint getRegisteredBlueprint(VillageRecord village,
            ProjectTypeSpec spec) {
        var style = village.style().orElseThrow();
        StructureBlueprint blueprint;
        if (spec.blueprintProvider() != null) {
            blueprint = Objects.requireNonNull(spec.blueprintProvider().apply(style), "Missing blueprint");
        } else {
            ProjectType type = Objects.requireNonNull(spec.legacyType(), "Missing project layout");
            blueprint = style.palette().equals(style.legacyFallback().palette())
                    ? getBlueprint(style.legacyFallback(), type)
                    : generate(style.legacyFallback(), type, style.palette());
        }
        return blueprint.withPolicy(spec);
    }

    private static StructureBlueprint generate(BiomeStyle style, ProjectType type) {
        return generate(style, type, style.palette());
    }

    private static StructureBlueprint generate(BiomeStyle style, ProjectType type, BiomePalette p) {
        return switch (type) {
            case ROAD_AND_LAMPS -> buildRoadAndLamps(style, p);
            case CROP_FARM -> buildCropFarm(style, p);
            case ANIMAL_RANCH -> buildAnimalRanch(style, p);
            case SMALL_COTTAGE -> RegionalCottages.build(style, p);
            case MEDIUM_RESIDENCE -> buildMediumResidence(style, p);
            case MULTI_STORY_TOWNHOUSE -> buildMultiStoryTownhouse(style, p);
            case TRERA_WATERFRONT_PIER -> buildTreraWaterfrontPier(style, p);
            case TRERA_HELIPAD_PLAZA -> buildTreraHelipadPlaza(style, p);
            case AID_WORKPLACE_SMALL -> WorkplaceArchitectureCatalog.getGenericBlueprint(WorkplaceSize.SMALL, style, p);
            case AID_WORKPLACE_LARGE -> WorkplaceArchitectureCatalog.getGenericBlueprint(WorkplaceSize.LARGE, style, p);
        };
    }

    /**
     * 5x5x7 paved road segment: 3-wide road surface with stone/log curbs and alternating
     * biome-styled streetlamps spaced 6 blocks apart.
     */
    private static StructureBlueprint buildRoadAndLamps(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b = StructureBlueprint.builder(ProjectType.ROAD_AND_LAMPS, style, 5, 5, 7);
        for (int z = 0; z < 7; z++) {
            b.set(0, 0, z, p.roadBorder());
            b.set(1, 0, z, p.roadPrimary());
            b.set(2, 0, z, p.roadPrimary());
            b.set(3, 0, z, p.roadPrimary());
            b.set(4, 0, z, p.roadBorder());
        }
        // Lamp post 1 at (0, *, 0)
        b.set(0, 1, 0, p.baseStone());
        b.set(0, 2, 0, p.lampPost());
        b.set(0, 3, 0, p.lampPost());
        b.set(0, 4, 0, p.lampLight() + "[hanging=false]");
        // Lamp post 2 at (4, *, 6), 6 blocks down the road on opposite curb
        b.set(4, 1, 6, p.baseStone());
        b.set(4, 2, 6, p.lampPost());
        b.set(4, 3, 6, p.lampPost());
        b.set(4, 4, 6, p.lampLight() + "[hanging=false]");

        return b.roadAttach(2, 0).build();
    }

    /**
     * 7x4x7 fenced irrigated farmland plot with center water source, composter, corner lanterns,
     * front fence gate, and biome-matched crops.
     */
    private static StructureBlueprint buildCropFarm(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b = StructureBlueprint.builder(ProjectType.CROP_FARM, style, 7, 4, 7);
        String logY = BiomePalette.withAxisIfSupported(p.log(), "y");

        // Ground layer: framed perimeter + hydrated farmland + central water
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                boolean border = (x == 0 || x == 6 || z == 0 || z == 6);
                if (border) {
                    b.set(x, 0, z, logY);
                } else {
                    b.set(x, 0, z, p.farmland() + "[moisture=7]");
                }
            }
        }
        b.set(3, 0, 3, "minecraft:water");
        b.set(3, 0, 0, p.baseStone()); // stable doorstep under gate

        // Layer 1: perimeter fences, front gate, composter, and planted crops
        for (int x = 0; x < 7; x++) {
            b.set(x, 1, 0, p.fence());
            b.set(x, 1, 6, p.fence());
        }
        for (int z = 1; z < 6; z++) {
            b.set(0, 1, z, p.fence());
            b.set(6, 1, z, p.fence());
        }
        b.set(3, 1, 0, p.fenceGate() + "[facing=north,open=false]");
        b.set(5, 1, 0, "minecraft:composter");

        for (int x = 1; x <= 5; x++) {
            for (int z = 1; z <= 5; z++) {
                if (x == 3 && z == 3) {
                    b.set(x, 1, z, p.slab() + "[type=bottom]");
                } else {
                    b.set(x, 1, z, p.cropBlock() + "[age=2]");
                }
            }
        }

        // Corner lantern posts
        int[][] corners = {{0, 0}, {6, 0}, {0, 6}, {6, 6}};
        for (int[] c : corners) {
            b.set(c[0], 2, c[1], p.lampPost());
            b.set(c[0], 3, c[1], p.lampLight() + "[hanging=false]");
        }

        return b.roadAttach(3, 0).build();
    }

    /**
     * 9x5x7 fenced livestock ranch pen with double entrance gate, stone-rimmed water trough,
     * stacked hay bales, covered rear shelter roof, lantern posts, and 4 animal spawn markers.
     */
    private static StructureBlueprint buildAnimalRanch(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b = StructureBlueprint.builder(ProjectType.ANIMAL_RANCH, style, 9, 5, 7);

        // Ground layer: grass pasture in front, plank bedding under rear shelter, stone perimeter curb
        b.fill(0, 0, 0, 8, 0, 6, "minecraft:grass_block");
        b.fill(1, 0, 4, 7, 0, 5, p.floorBlock());
        for (int x = 0; x < 9; x++) {
            b.set(x, 0, 0, p.baseStone());
            b.set(x, 0, 6, p.baseStone());
        }
        for (int z = 0; z < 7; z++) {
            b.set(0, 0, z, p.baseStone());
            b.set(8, 0, z, p.baseStone());
        }
        // Enclosed water trough on west side
        b.set(1, 0, 2, "minecraft:water");
        b.set(1, 0, 3, "minecraft:water");
        b.set(2, 0, 2, p.baseStone());
        b.set(2, 0, 3, p.baseStone());

        // Perimeter fence and double gate
        for (int x = 0; x < 9; x++) {
            b.set(x, 1, 0, p.fence());
            b.set(x, 1, 6, p.fence());
        }
        for (int z = 1; z < 6; z++) {
            b.set(0, 1, z, p.fence());
            b.set(8, 1, z, p.fence());
        }
        b.set(4, 1, 0, p.fenceGate() + "[facing=north,open=false]");
        b.set(5, 1, 0, p.fenceGate() + "[facing=north,open=false]");

        // Front corner lanterns
        b.set(0, 2, 0, p.lampPost());
        b.set(0, 3, 0, p.lampLight() + "[hanging=false]");
        b.set(8, 2, 0, p.lampPost());
        b.set(8, 3, 0, p.lampLight() + "[hanging=false]");

        // Rear covered shelter structure (dx=1..7, dz=4..6)
        b.pillar(1, 1, 3, 4, p.log());
        b.pillar(7, 1, 3, 4, p.log());
        b.pillar(1, 1, 3, 6, p.log());
        b.pillar(7, 1, 3, 6, p.log());
        b.fill(2, 1, 6, 6, 3, 6, p.planks());
        b.fill(1, 1, 5, 1, 2, 5, p.planks());
        b.fill(7, 1, 5, 7, 2, 5, p.planks());

        // Hay bale feed stack
        b.set(5, 1, 5, "minecraft:hay_block[axis=y]");
        b.set(6, 1, 5, "minecraft:hay_block[axis=y]");
        b.set(6, 2, 5, "minecraft:hay_block[axis=y]");

        // Sloped shelter roof
        for (int x = 1; x <= 7; x++) {
            b.set(x, 4, 4, p.roofStairs() + "[facing=south,half=bottom]");
            b.set(x, 4, 5, p.roofSlab() + "[type=bottom]");
            b.set(x, 4, 6, p.roofSlab() + "[type=bottom]");
        }

        // Livestock spawn markers
        b.addMarker(SpawnMarker.MarkerKind.ANIMAL, 3, 1, 2, "minecraft:cow");
        b.addMarker(SpawnMarker.MarkerKind.ANIMAL, 6, 1, 2, "minecraft:sheep");
        b.addMarker(SpawnMarker.MarkerKind.ANIMAL, 3, 1, 4, "minecraft:pig");
        b.addMarker(SpawnMarker.MarkerKind.ANIMAL, 5, 1, 3, "minecraft:chicken");

        return b.roadAttach(4, 0).build();
    }

    /** Small footprint townhouse with three usable beds and an interior stair to the upper pair. */
    static StructureBlueprint compactHouse(BiomeStyle style, BiomePalette p, ProjectType type) {
        if (type == ProjectType.MEDIUM_RESIDENCE) return narrowResidence(style, p);
        var b = StructureBlueprint.builder(ProjectType.MULTI_STORY_TOWNHOUSE, style, 7, 11, 9);
        for (int y : new int[] {0, 4}) {
            b.fill(0, y, 1, 6, y, 7, p.accentStone()).fill(1, y, 2, 5, y, 6, p.floorBlock());
            for (int x : new int[] {0, 6}) {
                b.fill(x, y + 1, 1, x, y + 3, 7, p.wallBlock());
                for (int z : new int[] {1, 4, 7}) b.pillar(x, y + 1, y + 3, z, p.log());
                for (int z : new int[] {3, 5}) b.set(x, y + 2, z, window(p.glassPane(), true));
            }
            for (int z : new int[] {1, 7}) {
                b.fill(1, y + 1, z, 5, y + 3, z, p.planks());
                for (int x : new int[] {1, 3, 5}) b.set(x, y + 2, z, window(p.glassPane(), false));
            }
            b.setBed(1, y + 1, 5, p.bed(), Facing2D.SOUTH);
            b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 2, y + 1, 5, "minecraft:villager");
            b.set(1, y + 1, 2, p.planks()).set(1, y + 2, 2, p.lampLight());
        }
        b.setBed(3, 5, 5, p.bed(), Facing2D.SOUTH);
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 4, 5, 5, "minecraft:villager");
        b.fill(2, 0, 0, 4, 0, 0, p.baseStone()).setDoor(3, 1, 1, p.door(), Facing2D.NORTH);
        // Leave a full landing in front of both the first riser and the upper turn.
        for (int i = 0; i < 4; i++) {
            b.clear(5, 4, i + 3);
            if (i > 0) b.fill(5, 1, i + 3, 5, i, i + 3, p.planks());
            b.set(5, i + 1, i + 3, p.stairs() + "[facing=south,half=bottom]");
        }
        b.fill(4, 4, 7, 5, 4, 8, p.planks());
        b.fill(4, 5, 8, 5, 7, 8, p.planks());
        b.set(5, 6, 8, window(p.glassPane(), false));
        for (int x : new int[] {4, 5}) for (int y = 5; y < 7; y++) b.clear(x, y, 7);
        VillageRoofs.entry(b, style, p, 3, 1);
        b.fill(1, 4, 0, 5, 4, 0, VillageRoofs.beam(p.log(), false));
        b.fill(2, 5, 0, 4, 5, 0, p.fence() + "[east=true,west=true]");
        b.set(1, 5, 0, p.strippedLog()).set(5, 5, 0, p.strippedLog());
        VillageRoofs.residence(b, style, p, 7, 9, 7, false);
        return b.roadAttach(3, 0).build();
    }

    /** Narrow two-bedroom house for gaps between streets. Rotation also provides an 11x7 footprint. */
    static StructureBlueprint narrowResidence(BiomeStyle style, BiomePalette p) {
        var b = StructureBlueprint.builder(ProjectType.MEDIUM_RESIDENCE, style, 7, 8, 11);
        b.fill(0, 0, 1, 6, 0, 9, p.baseStone())
                .fill(1, 0, 2, 5, 0, 8, p.floorBlock())
                .fill(2, 0, 0, 4, 0, 0, p.accentStone());
        for (int x : new int[] {0, 6}) {
            b.fill(x, 1, 1, x, 4, 9, p.wallBlock());
            for (int z : new int[] {1, 5, 9}) b.pillar(x, 1, 4, z, p.log());
            for (int z : new int[] {3, 7}) b.fill(x, 2, z, x, 3, z, window(p.glassPane(), true));
        }
        for (int z : new int[] {1, 9}) {
            b.fill(1, 1, z, 5, 4, z, p.planks());
            for (int x : new int[] {1, 5}) b.set(x, 2, z, window(p.glassPane(), false));
            for (int x : new int[] {2, 4}) b.pillar(x, 1, 3, z, p.strippedLog());
        }
        VillageRoofs.entry(b, style, p, 3, 1);
        VillageRoofs.residence(b, style, p, 7, 11, 4, false);
        b.setDoor(3, 1, 1, p.door(), Facing2D.NORTH);
        for (int x : new int[] {1, 5}) {
            b.setBed(x, 1, 7, p.bed(), Facing2D.SOUTH);
            b.set(x, 1, 5, p.planks()).set(x, 2, 5, p.lampLight());
            b.addMarker(
                    SpawnMarker.MarkerKind.VILLAGER, x == 1 ? 2 : 4, 1, 6, "minecraft:villager");
        }
        b.set(1, 1, 2, "minecraft:crafting_table").set(5, 1, 2, "minecraft:barrel");
        return b.roadAttach(3, 0).build();
    }

    /**
     * 9x8x9 two-room medium residence with porch lanterns, a side window box, a regional
     * overhang roof, windows, door, furnace/chest/crafting decor, and 2 beds (+2 villagers).
     */
    private static StructureBlueprint buildMediumResidence(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b =
                StructureBlueprint.builder(ProjectType.MEDIUM_RESIDENCE, style, 9, 8, 9);

        // Foundation, floor, front porch and side plinth
        b.fill(1, 0, 1, 7, 0, 7, p.baseStone());
        b.fill(2, 0, 2, 6, 0, 6, p.floorBlock());
        b.fill(2, 0, 0, 6, 0, 0, p.baseStone());
        b.set(8, 0, 5, p.baseStone());

        // Main body walls (dx=1..7, dz=1..7, dy=1..4)
        for (int y = 1; y <= 4; y++) {
            String wallMat = (y == 1) ? p.accentStone() : p.wallBlock();
            for (int x = 2; x <= 6; x++) {
                b.set(x, y, 1, wallMat);
                b.set(x, y, 7, wallMat);
            }
            for (int z = 2; z <= 6; z++) {
                b.set(1, y, z, wallMat);
                b.set(7, y, z, wallMat);
            }
        }
        // Corner pillars
        b.pillar(1, 1, 4, 1, p.log());
        b.pillar(7, 1, 4, 1, p.log());
        b.pillar(1, 1, 4, 7, p.log());
        b.pillar(7, 1, 4, 7, p.log());

        VillageRoofs.entry(b, style, p, 4, 2);
        for (int x : new int[] {3, 5}) {
            b.pillar(x, 1, 3, 1, p.strippedLog());
        }
        for (int x : new int[] {1, 7}) {
            b.pillar(x, 1, 3, 4, p.log());
            b.fill(x, 3, 2, x, 3, 6, VillageRoofs.beam(p.strippedLog(), true));
        }

        // Door & windows
        b.setDoor(4, 1, 1, p.door(), Facing2D.NORTH);
        b.set(2, 2, 1, window(p.glassPane(), false));
        b.set(6, 2, 1, window(p.glassPane(), false));
        b.set(1, 2, 3, window(p.glassPane(), true));
        b.set(1, 2, 5, window(p.glassPane(), true));
        b.set(7, 2, 3, window(p.glassPane(), true));
        b.set(3, 2, 7, window(p.glassPane(), false));
        b.set(5, 2, 7, window(p.glassPane(), false));

        // Two-room interior divider & furnishings
        b.fill(4, 1, 5, 4, 3, 6, p.planks());
        b.setBed(2, 1, 5, p.bed(), Facing2D.SOUTH);
        b.setBed(6, 1, 5, p.bed(), Facing2D.SOUTH);
        b.set(6, 1, 4, "minecraft:furnace[facing=west]");
        b.set(2, 1, 2, "minecraft:crafting_table");
        b.set(2, 1, 3, "minecraft:chest[facing=east]");

        VillageRoofs.residence(b, style, p, 9, 9, 4, false);
        b.set(3, 3, 3, p.lampLight() + "[hanging=true]");
        b.set(5, 3, 3, p.lampLight() + "[hanging=true]");
        b.fill(0, 0, 2, 0, 0, 4, p.baseStone());
        b.fill(0, 1, 2, 0, 1, 4, p.stairs() + "[facing=east,half=top]");
        b.set(
                0,
                2,
                2,
                style == BiomeStyle.DESERT ? "minecraft:potted_cactus" : "minecraft:potted_fern");
        if (style == BiomeStyle.DESERT
                || style == BiomeStyle.SAVANNA
                || style == BiomeStyle.JUNGLE) {
            b.set(7, 2, 5, window(p.glassPane(), true));
            b.set(8, 1, 5, p.log()).set(8, 2, 5, p.lampLight());
        } else {
            String flue = style == BiomeStyle.PLAINS ? "minecraft:bricks" : p.baseStone();
            b.fill(8, 1, 5, 8, 5, 5, flue);
            b.set(8, 6, 5, "minecraft:cobblestone_wall");
            b.set(8, 7, 5, "minecraft:cobblestone_slab");
        }

        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 3, 1, 4, "minecraft:villager");
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 5, 1, 3, "minecraft:villager");
        return b.roadAttach(4, 0).build();
    }

    /**
     * 11x13x9 multi-story townhouse with ground-floor stone arcade & shopfront,
     * interior staircase to second floor, cantilevered front balcony, regional roof, and 3 beds (+3 villagers).
     */
    private static StructureBlueprint buildMultiStoryTownhouse(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b =
                StructureBlueprint.builder(ProjectType.MULTI_STORY_TOWNHOUSE, style, 11, 13, 9);

        // Ground foundation & interior floor (dy=0)
        b.fill(1, 0, 0, 9, 0, 7, p.accentStone());
        b.fill(2, 0, 2, 8, 0, 6, p.floorBlock());

        // Ground-floor stone masonry walls & front arcade (dy=1..3)
        for (int y = 1; y <= 3; y++) {
            String mat = (y == 3) ? p.accentStone() : p.baseStone();
            for (int x = 1; x <= 9; x++) {
                b.set(x, y, 7, mat);
            }
            for (int z = 2; z <= 6; z++) {
                b.set(1, y, z, mat);
                b.set(9, y, z, mat);
            }
        }
        // Front arcade columns and shopfront (dz=1)
        int[] arcadeCols = {1, 3, 7, 9};
        for (int colX : arcadeCols) {
            for (int y = 1; y <= 3; y++) {
                b.set(colX, y, 1, p.accentStone());
            }
        }
        b.fill(2, 3, 1, 8, 3, 1, p.accentStone());
        b.fill(4, 1, 1, 4, 2, 1, p.baseStone());
        b.fill(6, 1, 1, 6, 2, 1, p.baseStone());
        b.set(2, 1, 1, window(p.glassPane(), false));
        b.set(2, 2, 1, window(p.glassPane(), false));
        b.set(8, 1, 1, window(p.glassPane(), false));
        b.set(8, 2, 1, window(p.glassPane(), false));
        b.setDoor(5, 1, 1, p.door(), Facing2D.NORTH);

        // Ground-floor side & back windows
        b.set(1, 2, 4, window(p.glassPane(), true));
        b.set(9, 2, 4, window(p.glassPane(), true));
        b.set(3, 2, 7, window(p.glassPane(), false));
        b.set(7, 2, 7, window(p.glassPane(), false));

        // Shopfront interior counters & fixtures
        b.set(2, 1, 3, "minecraft:crafting_table");
        b.set(2, 1, 4, "minecraft:furnace[facing=east]");
        b.set(8, 1, 3, "minecraft:chest[facing=west]");
        b.set(8, 1, 4, "minecraft:barrel[facing=up]");
        b.set(3, 3, 3, p.lampLight() + "[hanging=true]");
        b.set(7, 3, 3, p.lampLight() + "[hanging=true]");

        // Second-floor timber deck & cantilevered front balcony (dy=4)
        b.fill(1, 4, 1, 9, 4, 7, p.floorBlock());
        b.fill(2, 4, 0, 8, 4, 0, p.planks());

        // Villager navigation needs overhead clearance starting at the first riser.
        for (int step = 1; step <= 3; step++) {
            b.fill(3 + step, 1, 6, 3 + step, step, 6, p.planks());
        }
        b.set(3, 1, 6, p.stairs() + "[facing=east,half=bottom]");
        b.set(4, 2, 6, p.stairs() + "[facing=east,half=bottom]");
        b.set(5, 3, 6, p.stairs() + "[facing=east,half=bottom]");
        b.clear(3, 4, 6);
        b.clear(4, 4, 6);
        b.clear(5, 4, 6);
        b.set(6, 4, 6, p.stairs() + "[facing=east,half=bottom]");

        // Balcony railing & corner lanterns (dy=5..6)
        b.fill(3, 5, 0, 7, 5, 0, p.fence() + "[east=true,west=true]");
        b.set(2, 5, 0, p.log()).set(8, 5, 0, p.log());
        b.set(2, 6, 0, p.lampLight() + "[hanging=false]");
        b.set(8, 6, 0, p.lampLight() + "[hanging=false]");

        // Second-floor timber-framed walls (dy=5..7)
        for (int y = 5; y <= 7; y++) {
            for (int x = 2; x <= 8; x++) {
                b.set(x, y, 1, p.wallBlock());
                b.set(x, y, 7, p.wallBlock());
            }
            for (int z = 2; z <= 6; z++) {
                b.set(1, y, z, p.wallBlock());
                b.set(9, y, z, p.wallBlock());
            }
        }
        b.pillar(1, 5, 7, 1, p.log());
        b.pillar(9, 5, 7, 1, p.log());
        b.pillar(1, 5, 7, 7, p.log());
        b.pillar(9, 5, 7, 7, p.log());

        // Balcony door & upper windows
        // Recess the upper door to leave a walkable balcony behind the railing.
        b.clear(5, 5, 1);
        b.clear(5, 6, 1);
        b.fill(4, 5, 2, 6, 7, 2, p.wallBlock());
        b.setDoor(5, 5, 2, p.door(), Facing2D.NORTH);
        b.set(3, 6, 1, window(p.glassPane(), false));
        b.set(7, 6, 1, window(p.glassPane(), false));
        b.set(3, 6, 7, window(p.glassPane(), false));
        b.set(7, 6, 7, window(p.glassPane(), false));

        // Three resident beds & upper furnishings
        b.setBed(2, 5, 2, p.bed(), Facing2D.EAST);
        b.setBed(8, 5, 2, p.bed(), Facing2D.WEST);
        b.setBed(8, 5, 5, p.bed(), Facing2D.WEST);
        b.set(2, 5, 5, "minecraft:chest[facing=east]");
        b.set(4, 7, 3, p.lampLight() + "[hanging=true]");
        b.set(6, 7, 3, p.lampLight() + "[hanging=true]");

        // Timber bays above the arcade, with brackets under the projecting balcony.
        for (int x : new int[] {2, 4, 6, 8}) {
            b.pillar(x, 5, 7, 1, p.strippedLog());
            b.set(x, 3, 0, p.stairs() + "[facing=south,half=top]");
        }
        // Paired windows and sills break up the long walls along the street.
        for (int x : new int[] {1, 9}) {
            int outer = x == 1 ? 0 : 10;
            String bracket =
                    p.stairs() + (x == 1 ? "[facing=east,half=top]" : "[facing=west,half=top]");
            b.fill(x, 4, 1, x, 4, 7, VillageRoofs.beam(p.log(), true));
            b.fill(x, 6, 3, x, 6, 5, window(p.glassPane(), true));
            b.fill(outer, 5, 3, outer, 5, 5, bracket);
            b.set(
                    outer,
                    6,
                    3,
                    style == BiomeStyle.DESERT
                            ? "minecraft:potted_cactus"
                            : "minecraft:potted_poppy");
            b.set(outer, 6, 5, p.lampLight());
            for (int z : new int[] {2, 6}) b.pillar(x, 5, 7, z, p.strippedLog());
        }
        b.fill(2, 7, 1, 8, 7, 1, VillageRoofs.beam(p.log(), false));
        VillageRoofs.residence(b, style, p, 11, 9, 8, true);

        // 3 villager spawn markers
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 5, 1, 3, "minecraft:villager");
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 3, 5, 4, "minecraft:villager");
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 6, 5, 4, "minecraft:villager");

        return b.roadAttach(5, 0).build();
    }

    /**
     * 9x5x7 waterfront logistics pier extending from shore ({@code dz=0}) over water ({@code dz=6})
     * with a flat unobstructed 5x5 wooden deck, mooring posts, and lanterns sized for {@code lc2:smart_port}.
     */
    private static StructureBlueprint buildTreraWaterfrontPier(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b = StructureBlueprint.builder(
                ProjectType.TRERA_WATERFRONT_PIER, style, 9, 5, 7);
        String pierLog = BiomePalette.withAxisIfSupported(p.waterPierLog(), "y");

        // Shore stone abutment
        b.fill(0, 0, 0, 8, 0, 0, p.baseStone());
        // Open wooden pier deck
        b.fill(1, 0, 1, 7, 0, 5, p.planks());
        // Timber pier border beams
        for (int z = 1; z <= 6; z++) {
            b.set(0, 0, z, pierLog);
            b.set(8, 0, z, pierLog);
        }
        for (int x = 1; x <= 7; x++) {
            b.set(x, 0, 6, pierLog);
        }

        // Four corner mooring posts with beacon lanterns
        int[][] mooringPosts = {{0, 2}, {8, 2}, {0, 6}, {8, 6}};
        for (int[] mp : mooringPosts) {
            b.set(mp[0], 1, mp[1], pierLog);
            b.set(mp[0], 2, mp[1], pierLog);
            b.set(mp[0], 3, mp[1], p.lampLight() + "[hanging=false]");
        }

        // Side safety rails leaving the waterfront edge (dz=6) and 5x5 deck (dx=2..6, dz=1..5) open
        for (int z = 3; z <= 5; z++) {
            b.set(0, 1, z, p.fence());
            b.set(8, 1, z, p.fence());
        }

        b.addMarker(SpawnMarker.MarkerKind.TRERA_PORT_PAD, 4, 1, 3, "trera:smart_port");
        return b.roadAttach(4, 0).build();
    }

    /**
     * 9x4x9 open-sky stone plaza with illuminated corner beacons and center landing pad markings
     * specifically sized for placing an {@code lc2:cargo_station} and automated cargo drones.
     */
    private static StructureBlueprint buildTreraHelipadPlaza(BiomeStyle style, BiomePalette p) {
        StructureBlueprint.Builder b = StructureBlueprint.builder(
                ProjectType.TRERA_HELIPAD_PLAZA, style, 9, 4, 9);

        // Stone-brick perimeter frame & flat apron
        b.fill(0, 0, 0, 8, 0, 8, p.accentStone());
        b.fill(1, 0, 1, 7, 0, 7, p.helipadBlock());

        // High-visibility helipad corner markers and center 'H' pad
        b.set(2, 0, 2, "minecraft:yellow_terracotta");
        b.set(6, 0, 2, "minecraft:yellow_terracotta");
        b.set(2, 0, 6, "minecraft:yellow_terracotta");
        b.set(6, 0, 6, "minecraft:yellow_terracotta");
        for (int z = 3; z <= 5; z++) {
            b.set(3, 0, z, "minecraft:yellow_terracotta");
            b.set(5, 0, z, "minecraft:yellow_terracotta");
        }
        b.set(4, 0, 4, "minecraft:yellow_terracotta");

        // Illuminated corner beacons
        int[][] corners = {{0, 0}, {8, 0}, {0, 8}, {8, 8}};
        for (int[] c : corners) {
            b.set(c[0], 1, c[1], p.accentStone());
            b.set(c[0], 2, c[1], p.lampPost());
            b.set(c[0], 3, c[1], p.lampLight() + "[hanging=false]");
        }

        // Low side/rear perimeter curb slabs leaving front entry and 7x7 sky corridor open
        for (int i = 3; i <= 5; i++) {
            b.set(i, 1, 8, p.slab() + "[type=bottom]");
            b.set(0, 1, i, p.slab() + "[type=bottom]");
            b.set(8, 1, i, p.slab() + "[type=bottom]");
        }

        b.addMarker(SpawnMarker.MarkerKind.TRERA_HELIPAD_CENTER, 4, 1, 4, "trera:cargo_station");
        return b.roadAttach(4, 0).build();
    }
}
