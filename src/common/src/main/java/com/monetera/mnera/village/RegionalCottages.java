package com.monetera.mnera.village;

import static com.monetera.mnera.village.VillageRoofs.beam;
import static com.monetera.mnera.village.VillageRoofs.window;

import com.monetera.mnera.village.StructureBlueprint.Builder;
import com.monetera.mnera.village.VillageRoofs.Profile;

import java.util.List;

/** Three street profiles per region, all fitting the original 7 × 6 × 7 survey envelope. */
final class RegionalCottages {
    private final BiomeStyle style;
    private final BiomePalette p;
    private final Profile variant;
    private final Builder b;

    private RegionalCottages(BiomeStyle style, BiomePalette palette, Profile variant) {
        this.style = style;
        this.p = palette;
        this.variant = variant;
        b = StructureBlueprint.builder(ProjectType.SMALL_COTTAGE, style, 7, 6, 7);
    }

    static StructureBlueprint build(BiomeStyle style, BiomePalette p) {
        var cross = new RegionalCottages(style, p, Profile.CROSS).house().build();
        var bay = new RegionalCottages(style, p, Profile.BAY).house().build();
        return new RegionalCottages(style, p, Profile.STANDARD).house().build(List.of(cross, bay));
    }

    private Builder house() {
        // The rim steps down to the terrain. Only the room, stoop and garden beds need a full
        // plinth.
        b.fill(0, 0, 0, 6, 0, 6, edging());
        b.fill(1, 0, 1, 5, 0, 5, p.baseStone()).fill(2, 0, 2, 4, 0, 4, p.floorBlock());
        b.fill(1, 0, 0, 5, 0, 0, p.floorBlock());
        b.set(3, 0, 0, p.baseStone());

        String sill =
                switch (style) {
                    case PLAINS, TAIGA -> p.baseStone();
                    case SAVANNA, SNOWY, SWAMP -> p.accentStone();
                    case DESERT, JUNGLE -> p.log();
                };
        String wall =
                switch (style) {
                    case PLAINS ->
                            variant == Profile.STANDARD ? "minecraft:calcite" : p.wallBlock();
                    case SAVANNA ->
                            variant == Profile.BAY
                                    ? "minecraft:white_terracotta"
                                    : "minecraft:yellow_terracotta";
                    case TAIGA -> p.strippedLog();
                    case SWAMP -> p.accentStone();
                    default -> p.wallBlock();
                };
        for (int edge : new int[] {1, 5}) {
            b.fill(1, 1, edge, 5, 1, edge, sill).fill(1, 2, edge, 5, 2, edge, beam(wall, false));
            b.fill(edge, 1, 2, edge, 1, 4, sill).fill(edge, 2, 2, edge, 2, 4, beam(wall, true));
            b.fill(1, 3, edge, 5, 3, edge, beam(p.log(), false));
            b.fill(edge, 3, 2, edge, 3, 4, beam(p.log(), true));
            for (int z : new int[] {1, 5}) b.pillar(edge, 1, 3, z, p.log());
            b.set(edge, 2, 3, window(p.glassPane(), true));
        }
        b.set(2, 2, 1, window(p.glassPane(), false)).set(4, 2, 1, window(p.glassPane(), false));
        b.set(3, 2, 5, window(p.glassPane(), false));
        b.setDoor(3, 1, 1, p.door(), Facing2D.NORTH);
        // A clear aisle leads from the door to both the bed and the work corner.
        int bed = variant == Profile.CROSS ? 4 : 2;
        int work = 6 - bed;
        b.setBed(bed, 1, 3, p.bed(), Facing2D.SOUTH);
        b.set(work, 1, 4, "minecraft:crafting_table");
        b.set(
                work,
                1,
                3,
                work == 2 ? "minecraft:chest[facing=east]" : "minecraft:chest[facing=west]");
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 3, 1, 3, "minecraft:villager");
        roof(work);
        porch();
        garden();
        if (variant == Profile.BAY) sideBay();
        return b.roadAttach(3, 0);
    }

    private String edging() {
        return switch (style) {
            case PLAINS -> "minecraft:cobblestone_slab";
            case DESERT -> p.slab();
            case TAIGA -> "minecraft:mossy_cobblestone_slab";
            case SNOWY -> "minecraft:stone_brick_slab";
            case SAVANNA -> "minecraft:cut_red_sandstone_slab";
            case JUNGLE, SWAMP -> p.slab();
        };
    }

    private void roof(int work) {
        boolean warm = style == BiomeStyle.JUNGLE || style == BiomeStyle.SAVANNA;
        boolean hipped = warm ? variant != Profile.CROSS : variant == Profile.BAY;
        boolean across = variant == Profile.CROSS;
        if (style == BiomeStyle.DESERT) {
            VillageRoofs.terrace(b, p, 7, 7, 3, variant);
            b.set(3, 4, 1, p.accentStone());
            if (variant == Profile.CROSS) {
                // A shaded roof pavilion, open towards the street.
                for (int x : new int[] {3, 5})
                    for (int z : new int[] {1, 3}) b.set(x, 4, z, p.fence());
                b.fill(3, 5, 1, 5, 5, 3, p.slab());
            } else if (variant == Profile.BAY) {
                b.fill(1, 4, 3, 2, 4, 5, p.planks()).fill(1, 5, 3, 2, 5, 5, p.roofSlab());
            }
            b.set(work, 2, 4, p.lampLight() + "[hanging=true]");
            return;
        }

        if (style == BiomeStyle.SWAMP && variant == Profile.STANDARD) {
            // A short saltbox roof, with the higher eave towards the boardwalk.
            b.fill(1, 3, 1, 5, 3, 5, p.planks());
            b.fill(0, 4, 0, 6, 4, 0, p.roofStairs() + "[facing=south]");
            b.fill(0, 5, 1, 6, 5, 2, p.roofSlab());
            b.fill(1, 4, 1, 5, 4, 3, p.accentStone());
            b.fill(0, 4, 3, 6, 4, 3, p.roofStairs() + "[facing=north]");
            b.fill(0, 3, 4, 6, 3, 6, p.roofSlab());
            b.set(3, 4, 1, window(p.glassPane(), false));
            b.set(work, 2, 4, p.lampLight() + "[hanging=true]");
            return;
        }
        if (hipped) {
            // Keep the underside closed where the four slopes meet the walls.
            b.fill(2, 3, 2, 4, 3, 4, p.planks());
            String cap =
                    switch (style) {
                        case JUNGLE, SWAMP -> "minecraft:moss_block";
                        case SNOWY -> "minecraft:snow_block";
                        default -> p.roofSlab();
                    };
            VillageRoofs.hip(b, p, 7, 7, 3, 2, VillageRoofs.trim(style, p), cap);
            if (style == BiomeStyle.SNOWY || style == BiomeStyle.SWAMP) {
                for (int x : new int[] {2, 4}) {
                    b.set(x, 5, 2, p.roofSlab()).set(x, 5, 4, p.roofSlab());
                }
            }
            if (style == BiomeStyle.JUNGLE) {
                for (int x : new int[] {0, 6}) {
                    b.set(x, 3, 0, "minecraft:jungle_leaves[persistent=true]");
                    b.set(x, 3, 1, "minecraft:flowering_azalea_leaves[persistent=true]");
                    b.set(x, 4, 2, p.roofSlab());
                }
                b.set(1, 4, 3, "minecraft:jungle_leaves[persistent=true]");
                b.set(2, 5, 3, "minecraft:flowering_azalea_leaves[persistent=true]");
            }
            if (style == BiomeStyle.SAVANNA) {
                b.fill(1, 3, 1, 5, 3, 1, "minecraft:yellow_terracotta");
                b.set(3, 3, 0, "minecraft:smooth_sandstone_stairs[facing=south]");
                b.set(1, 3, 0, beam(p.log(), true)).set(5, 3, 0, beam(p.log(), true));
            }
            if (warm && variant == Profile.BAY) {
                b.fill(
                        1,
                        4,
                        1,
                        5,
                        4,
                        1,
                        style == BiomeStyle.SAVANNA
                                ? "minecraft:white_terracotta"
                                : beam(p.strippedLog(), false));
                b.set(3, 4, 1, window(p.glassPane(), false));
                b.fill(1, 5, 0, 5, 5, 1, p.roofSlab());
            }
            b.set(work, 2, 4, p.lampLight() + "[hanging=true]");
        } else {
            VillageRoofs.gable(b, style, p, 7, 7, 2, across);
            if (across) {
                b.fill(2, 4, 3, 4, 4, 3, beam(p.log(), false));
                // Cut into the low street eave so the porch has a full two blocks of headroom.
                for (int x = 2; x <= 4; x++) b.clear(x, 2, 0);
                b.set(2, 3, 0, p.roofStairs() + "[facing=east]");
                b.set(4, 3, 0, p.roofStairs() + "[facing=west]");
                b.set(3, 3, 0, p.stairs() + "[facing=south,half=top]").set(3, 4, 0, p.roofSlab());
                b.set(3, 4, 1, p.roofSlab());
                b.clear(3, 2, 6).set(3, 3, 6, p.roofSlab());
            } else {
                b.fill(3, 4, 2, 3, 4, 4, beam(p.log(), true));
                b.set(3, 3, 0, beam(p.log(), true));
                // Kick the low eave up above the side windows.
                for (int x : new int[] {0, 6}) {
                    b.clear(x, 2, 3).set(x, 3, 3, p.roofSlab());
                }
                if (style != BiomeStyle.TAIGA && style != BiomeStyle.SNOWY) {
                    // Lift the rakes above the corner windows to expose the timber gable.
                    for (int x : new int[] {0, 6}) {
                        b.clear(x, 2, 0);
                        b.clear(x, 2, 6);
                    }
                }
                for (int x : new int[] {2, 4})
                    b.set(x, 3, 0, p.stairs() + "[facing=south,half=top]");
            }
            b.set(3, 3, 3, p.lampLight() + "[hanging=true]");
        }
    }

    private void porch() {
        if (style == BiomeStyle.DESERT) {
            for (int x = 1; x <= 5; x++) {
                b.set(x, 3, 0, x % 2 == 0 ? p.accentStone() : "minecraft:white_terracotta");
            }
            b.set(3, 3, 0, p.stairs() + "[facing=south,half=top]");
            b.set(2, 1, 1, p.accentStone()).set(4, 1, 1, p.accentStone());
            b.set(1, 2, 1, p.strippedLog()).set(5, 2, 1, p.strippedLog());
        }
        for (int x : new int[] {1, 5}) {
            if (variant == Profile.CROSS && style != BiomeStyle.DESERT) {
                b.set(x, 1, 0, p.fence());
            } else if (variant == Profile.BAY
                    || style == BiomeStyle.SAVANNA
                    || style == BiomeStyle.JUNGLE
                    || style == BiomeStyle.DESERT) {
                b.set(x, 1, 0, p.lampPost()).set(x, 2, 0, p.lampPost());
            } else {
                b.set(x, 1, 0, beam(p.log(), true)).set(x, 2, 0, p.fence());
            }
        }
        String flower =
                switch (style) {
                    case PLAINS -> variant == Profile.STANDARD ? "poppy" : "cornflower";
                    case DESERT -> "cactus";
                    case SAVANNA -> "dandelion";
                    case TAIGA, SNOWY -> "spruce_sapling";
                    case JUNGLE -> "fern";
                    case SWAMP -> "blue_orchid";
                };
        // Keep at least one front window and the door visible at street level.
        if (variant == Profile.STANDARD) {
            b.set(2, 1, 0, "minecraft:potted_" + flower);
            b.set(4, 1, 0, p.lampLight());
            if (style == BiomeStyle.SWAMP) {
                b.fill(1, 3, 0, 5, 3, 0, beam(p.log(), false));
                b.clear(4, 1, 0).set(4, 2, 0, p.lampLight() + "[hanging=true]");
            }
        } else {
            boolean raised = variant == Profile.BAY;
            if (raised) b.set(4, 1, 0, p.stairs() + "[facing=south,half=top]");
            b.set(4, raised ? 2 : 1, 0, "minecraft:potted_" + flower);
            b.set(2, 2, 0, p.lampLight() + "[hanging=true]");
            // The only approach stair at ground level belongs to the road.
            b.set(2, 0, 0, p.slab());
        }
    }

    private void garden() {
        int side = variant == Profile.CROSS ? 0 : 6;
        int other = 6 - side;
        switch (style) {
            case PLAINS -> {
                if (variant != Profile.BAY) hedge(other, "oak", 2, 4);
                if (variant != Profile.BAY) flue(side, "minecraft:bricks", "minecraft:brick_slab");
                else hedge(side, "oak", 1, 3);
                b.set(other, 0, 0, "minecraft:grass_block")
                        .set(other, 1, 0, "minecraft:oxeye_daisy");
            }
            case TAIGA -> {
                flue(side, p.accentStone(), "minecraft:cobblestone_slab");
                b.fill(other, 0, 2, other, 0, 4, p.baseStone());
                b.fill(other, 1, 2, other, 1, 4, beam(p.log(), false));
                b.set(other, 0, 0, p.baseStone())
                        .set(other, 1, 0, "minecraft:spruce_leaves[persistent=true]");
                if (variant != Profile.BAY) {
                    for (int i = 0; i < 7; i++)
                        b.set(
                                variant == Profile.CROSS ? i : 3,
                                5,
                                variant == Profile.CROSS ? 3 : i,
                                beam(p.log(), variant != Profile.CROSS));
                }
            }
            case SNOWY -> {
                flue(side, "minecraft:stone_bricks", "minecraft:stone_brick_slab");
                b.fill(other, 0, 1, other, 0, 5, "minecraft:snow_block");
                b.set(other, 1, 1, "minecraft:snow_block").set(other, 1, 5, "minecraft:snow_block");
                b.fill(1, 0, 6, 5, 0, 6, "minecraft:snow_block");
                b.set(other, 0, 0, "minecraft:packed_ice");
            }
            case DESERT -> {
                b.fill(side, 0, 1, side, 0, 5, p.baseStone());
                b.set(side, 1, 1, p.log()).set(side, 2, 1, "minecraft:potted_dead_bush");
                b.set(side, 1, 4, p.accentStone()).set(side, 2, 4, p.slab());
                b.set(other, 0, 0, p.log()).set(other, 1, 0, "minecraft:potted_cactus");
                b.set(
                        other,
                        1,
                        3,
                        p.stairs() + "[facing=" + (other == 0 ? "east" : "west") + ",half=top]");
            }
            case SAVANNA -> {
                b.fill(side, 0, 1, side, 0, 4, p.floorBlock());
                b.set(side, 1, 1, "minecraft:hay_block[axis=x]");
                b.set(side, 1, 2, "minecraft:hay_block[axis=y]");
                hedge(other, "acacia", variant == Profile.BAY ? 5 : 3, 5);
                b.set(
                        3,
                        3,
                        1,
                        variant == Profile.BAY ? "minecraft:yellow_terracotta" : p.accentStone());
            }
            case JUNGLE -> {
                hedge(other, "jungle", 1, variant == Profile.BAY ? 1 : 3);
                hedge(side, "jungle", 3, 5);
                for (int x : new int[] {0, 6}) {
                    b.set(x, 0, 1, p.log()).set(x, 1, 1, p.fence());
                    b.set(x, 2, 1, "minecraft:jungle_leaves[persistent=true]");
                }
                b.set(5, 1, 6, "minecraft:jungle_leaves[persistent=true]").set(5, 0, 6, p.log());
            }
            case SWAMP -> {
                for (int x : new int[] {0, 6}) {
                    b.fill(x, 0, 1, x, 0, 5, p.floorBlock());
                    for (int z : new int[] {1, 5}) b.pillar(x, 0, 1, z, p.log());
                    b.fill(x, 1, 2, x, 1, 4, p.fence() + "[north=true,south=true]");
                }
                b.fill(1, 0, 6, 5, 0, 6, p.floorBlock());
                b.set(2, 1, 6, "minecraft:moss_block").set(4, 1, 6, "minecraft:moss_block");
            }
        }
    }

    // Bring one window out under the long eave, leaving an alcove above the bedside ledge.
    private void sideBay() {
        b.fill(0, 0, 2, 0, 0, 4, p.baseStone());
        b.fill(0, 1, 2, 0, 1, 4, beam(p.strippedLog(), true));
        b.set(0, 2, 2, p.log()).set(0, 2, 4, p.log());
        b.set(0, 2, 3, window(p.glassPane(), true)).clear(1, 2, 3);
        if (style == BiomeStyle.DESERT) b.fill(0, 3, 2, 0, 3, 4, p.slab());
    }

    private void hedge(int x, String wood, int from, int to) {
        b.fill(x, 0, from, x, 0, to, "minecraft:grass_block");
        b.fill(x, 1, from, x, 1, to, "minecraft:" + wood + "_leaves[persistent=true]");
    }

    private void flue(int x, String masonry, String cap) {
        b.fill(x, 0, 4, x, 3, 4, masonry);
        b.set(
                x,
                4,
                4,
                style == BiomeStyle.PLAINS ? "minecraft:brick_wall" : "minecraft:cobblestone_wall");
        b.set(x, 5, 4, cap);
        b.set(x, 0, 5, p.baseStone()).set(x, 1, 5, p.baseStone());
    }
}
