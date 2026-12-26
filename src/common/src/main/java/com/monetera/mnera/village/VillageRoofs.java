package com.monetera.mnera.village;

import com.monetera.mnera.village.StructureBlueprint.Builder;

/** Roof sections in the north-facing builder frame. The outermost row is the eave. */
final class VillageRoofs {
    enum Profile {
        STANDARD,
        CROSS,
        BAY
    }

    private VillageRoofs() {}

    // Construction suppresses neighbour updates. Give panes their actual connections up front.
    static String window(String block, boolean sideWall) {
        if (!block.endsWith("glass_pane") && !block.equals("minecraft:iron_bars")) return block;
        return block + (sideWall ? "[north=true,south=true]" : "[west=true,east=true]");
    }

    static String beam(String block, boolean alongZ) {
        return BiomePalette.withAxisIfSupported(block, alongZ ? "z" : "x");
    }

    static String trim(BiomeStyle style, BiomePalette p) {
        return switch (style) {
            case PLAINS, JUNGLE -> "minecraft:spruce_stairs";
            case TAIGA, SWAMP -> "minecraft:dark_oak_stairs";
            case SAVANNA -> "minecraft:acacia_stairs";
            case SNOWY -> "minecraft:stone_brick_stairs";
            case DESERT -> p.stairs();
        };
    }

    // The ridge can run away from the road or along it. Close both gables, but leave the
    // space between open, so the rafters are visible from the main room.
    static void gable(
            Builder b,
            BiomeStyle style,
            BiomePalette p,
            int span,
            int length,
            int eave,
            boolean across) {
        int mid = span / 2;
        for (int i = 0; i < span; ++i) {
            int rise = Math.min(i, span - 1 - i);
            int y = eave + rise;
            for (int j = 0; j < length; ++j) {
                int x = across ? j : i;
                int z = across ? i : j;
                boolean verge = j == 0 || j == length - 1;
                boolean end = j == 1 || j == length - 2;
                if (end && rise > 1) {
                    b.fill(x, eave + 1, z, x, y - 1, z, p.wallBlock());
                    b.set(x, eave + 1, z, beam(p.strippedLog(), across));
                    if (i == mid) b.set(x, y - 1, z, window(p.glassPane(), across));
                }
                if (i == mid) {
                    b.set(
                            x,
                            y,
                            z,
                            style == BiomeStyle.SNOWY && !verge
                                    ? "minecraft:snow_block"
                                    : p.roofSlab());
                } else {
                    Facing2D up = across ? Facing2D.SOUTH : Facing2D.EAST;
                    if (i > mid) up = up.opposite();
                    String step = verge ? trim(style, p) : p.roofStairs();
                    b.set(x, y, z, step + "[facing=" + up.serializedName() + "]");
                    if (style == BiomeStyle.SNOWY && !verge && rise == mid - 1) {
                        b.set(x, y, z, "minecraft:snow_block");
                    }
                }
            }
        }
    }

    /** Concentric courses, with a real stair corner at each turn and a low cap on top. */
    static void hip(
            Builder b,
            BiomePalette p,
            int width,
            int depth,
            int eave,
            int courses,
            String edge,
            String cap) {
        for (int i = 0; i < courses; ++i) {
            int right = width - 1 - i;
            int back = depth - 1 - i;
            int y = eave + i;
            // Each inner course rests on a timber deck, including the cap.
            if (i > 0) b.fill(i + 1, y, i + 1, right - 1, y, back - 1, p.planks());
            String stair = i == 0 ? edge : p.roofStairs();
            b.fill(i + 1, y, i, right - 1, y, i, stair + "[facing=south]");
            b.fill(i + 1, y, back, right - 1, y, back, stair + "[facing=north]");
            b.fill(i, y, i + 1, i, y, back - 1, stair + "[facing=east]");
            b.fill(right, y, i + 1, right, y, back - 1, stair + "[facing=west]");
            b.set(i, y, i, stair + "[facing=south,shape=outer_left]");
            b.set(right, y, i, stair + "[facing=south,shape=outer_right]");
            b.set(i, y, back, stair + "[facing=north,shape=outer_right]");
            b.set(right, y, back, stair + "[facing=north,shape=outer_left]");
        }
        b.fill(
                courses,
                eave + courses,
                courses,
                width - 1 - courses,
                eave + courses,
                depth - 1 - courses,
                cap);
    }

    /** A weather-tight deck with a regional roof for the two larger house plans. */
    static void residence(
            Builder b,
            BiomeStyle style,
            BiomePalette p,
            int width,
            int depth,
            int deck,
            boolean across) {
        b.fill(1, deck, 1, width - 2, deck, depth - 2, p.planks());
        int mid = width / 2;
        if (style == BiomeStyle.DESERT) {
            terrace(b, p, width, depth, deck, Profile.BAY);
            // Shelter only the left side of the roof, leaving the other half an open terrace.
            for (int x : new int[] {1, mid}) {
                for (int z : new int[] {1, 3}) b.set(x, deck + 1, z, p.fence());
            }
            b.fill(1, deck + 2, 1, mid, deck + 2, 3, p.slab());
            for (int x = 1; x <= mid; x++)
                b.set(x, deck + 2, 0, x % 2 == 0 ? p.accentStone() : p.roofSlab());
        } else if (style == BiomeStyle.SAVANNA
                || style == BiomeStyle.JUNGLE
                || style == BiomeStyle.SWAMP) {
            int courses = width < 9 ? 2 : 3;
            hip(b, p, width, depth, deck, courses, trim(style, p), p.roofSlab());
            // Match the broad street eave with a smaller clerestory over the entrance.
            String band =
                    switch (style) {
                        case SWAMP -> p.accentStone();
                        case SAVANNA -> "minecraft:yellow_terracotta";
                        default -> beam(p.strippedLog(), false);
                    };
            b.fill(mid - 1, deck + 1, 1, mid + 1, deck + 1, 1, band);
            b.set(mid, deck + 1, 1, window(p.glassPane(), false));
            b.fill(mid - 1, deck + 2, 0, mid + 1, deck + 2, 1, p.roofSlab());
            if (style == BiomeStyle.JUNGLE) {
                for (int x : new int[] {0, width - 1}) {
                    b.fill(x, deck, 1, x, deck, 3, "minecraft:jungle_leaves[persistent=true]");
                    b.set(x, deck - 1, 2, "minecraft:flowering_azalea_leaves[persistent=true]");
                }
            }
        } else {
            // The medium house has room for the fourth rise by dropping the eaves one block.
            int eave = width == 9 ? deck - 1 : deck;
            gable(b, style, p, across ? depth : width, across ? width : depth, eave, across);
            if (across) {
                // Cantilever the dormer from the upper wall so its lantern has a solid underside.
                b.fill(mid - 1, deck + 1, 1, mid + 1, deck + 2, 1, p.log());
                b.fill(mid, deck + 1, 1, mid, deck + 2, 1, window(p.glassPane(), false));
                b.fill(mid - 1, deck + 3, 0, mid + 1, deck + 3, 2, p.roofSlab());
                b.set(mid, deck + 2, 0, p.lampLight() + "[hanging=true]");
            }
        }
    }

    /** Recessed door with a canopy, lintel and two projecting side bays. */
    static void entry(Builder b, BiomeStyle style, BiomePalette p, int mid, int spread) {
        String lintel = beam(p.log(), false);
        b.fill(mid - spread, 3, 0, mid + spread, 3, 0, lintel);
        for (int x : new int[] {mid - spread, mid + spread}) {
            b.set(x, 1, 0, p.lampPost()).set(x, 2, 0, p.lampPost());
            b.set(x, 3, 0, beam(p.strippedLog(), true));
        }
        b.set(mid, 3, 0, p.stairs() + "[facing=south,half=top]");
        if (spread == 1) {
            b.set(mid - 1, 2, 0, p.lampLight());
        } else {
            b.set(mid - 1, 2, 0, p.lampLight() + "[hanging=true]");
            b.set(mid + 1, 2, 0, p.lampLight() + "[hanging=true]");
        }
        if (style == BiomeStyle.DESERT || style == BiomeStyle.SAVANNA) {
            for (int x : new int[] {mid - spread, mid + spread}) b.set(x, 3, 0, p.accentStone());
        }
    }

    /** Low workshop roofs leave space for each profession’s signs, vents and chimneys. */
    static void workshop(Builder b, BiomeStyle style, BiomePalette p, int width, boolean masonry) {
        int mid = width / 2;
        String material = masonry ? p.accentStone() : p.planks();
        int base = width == 7 ? 3 : 4;
        if (width == 7) {
            b.fill(0, 3, 0, 6, 3, 6, material);
            b.fill(2, 4, 1, 4, 4, 5, material);
        } else {
            b.fill(1, 4, 1, 7, 4, 8, material);
            entry(b, style, p, mid, 2);
        }
        if (style == BiomeStyle.DESERT) {
            terrace(b, p, width, width, base, Profile.STANDARD);
            return;
        }
        if (style == BiomeStyle.SAVANNA
                || style == BiomeStyle.JUNGLE
                || style == BiomeStyle.SWAMP) {
            hip(b, p, width, width, base, 2, trim(style, p), p.roofSlab());
            b.fill(2, base + 1, 1, width - 3, base + 1, 1, beam(p.strippedLog(), false));
            b.set(mid, base + 1, 1, window(p.glassPane(), false));
            return;
        }
        for (int x = 0; x < width; x++) {
            int rise = Math.min(2, Math.min(x, width - 1 - x));
            String roof =
                    rise == 2
                            ? p.roofSlab()
                            : p.roofStairs() + (x < mid ? "[facing=east]" : "[facing=west]");
            b.fill(x, base + rise, 0, x, base + rise, width - 1, roof);
        }
        for (int z : new int[] {0, width - 1}) {
            int wall = width == 9 && z == 0 ? 1 : z;
            b.fill(2, base + 1, wall, width - 3, base + 1, wall, material);
            b.set(mid, base + 1, wall, window(p.glassPane(), false));
        }
        if (style == BiomeStyle.SNOWY)
            b.fill(2, base + 2, 1, width - 3, base + 2, width - 2, "minecraft:snow_block");
    }

    /** A recessed sandstone terrace with projecting cornices and a raised back corner. */
    static void terrace(
            Builder b, BiomePalette p, int width, int depth, int deck, Profile variant) {
        int right = width - 2;
        int back = depth - 2;
        b.fill(1, deck, 1, right, deck, back, p.planks());
        for (int z : new int[] {1, back}) {
            b.fill(1, deck + 1, z, right, deck + 1, z, p.roofSlab());
            for (int x : new int[] {1, right}) {
                b.set(x, deck, z, p.strippedLog());
                b.set(x, deck + 1, z, p.log());
            }
        }
        for (int x : new int[] {1, right}) {
            b.fill(x, deck + 1, 2, x, deck + 1, back - 1, p.roofSlab());
            b.set(x, deck + 1, depth / 2, p.baseStone());
        }
        int tower = variant == Profile.CROSS ? 1 : right - 1;
        b.fill(tower, deck + 1, back - 1, tower + 1, deck + 1, back, p.log());
        b.fill(tower, deck + 2, back - 1, tower + 1, deck + 2, back, p.slab());
        b.set(tower, deck + 1, back - 1, p.strippedLog());
        if (variant == Profile.BAY) {
            for (int x : new int[] {1, right}) {
                b.set(x, deck + 2, 1, p.roofSlab());
                b.set(x, deck + 2, back, p.roofSlab());
            }
        }
    }
}
