package com.monetera.mnera.village;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Commissioned homes and workplaces, built in a north-facing frame and rotated by the site planner. */
public final class DistrictArchitecture {
    private record Design(CivicProject type, WorkplaceSize size, BiomeStyle style, BiomePalette palette) {}

    private static final Map<Design, StructureBlueprint> DESIGNS = new ConcurrentHashMap<>();
    private static final int STOREY = 4;
    private final StructureBlueprint.Builder b;
    private final BiomePalette p;
    private final CivicProject type;
    private final BiomeStyle style;
    private final int width;
    private final int depth;
    private final int mid;
    private final int front;
    private final int rear;
    private final int roof;
    private final int units;
    private final String glass;
    private final String frame;

    /** Returns the immutable blueprint used for both the materials estimate and the actual building. */
    public static StructureBlueprint blueprint(CivicProject type, WorkplaceSize size, BiomeStyle style) {
        return blueprint(type, size, style, style.palette());
    }

    static StructureBlueprint blueprint(CivicProject type, WorkplaceSize size, BiomeStyle style, BiomePalette palette) {
        if (!Objects.requireNonNull(type).isBuilding()) {
            throw new IllegalArgumentException("Not a district building: " + type);
        }
        Design key = new Design(type, Objects.requireNonNull(size), Objects.requireNonNull(style), palette);
        return DESIGNS.computeIfAbsent(key, design -> new DistrictArchitecture(design).build());
    }

    private DistrictArchitecture(Design design) {
        type = design.type();
        style = design.style();
        units = type.units(design.size());
        boolean large = design.size() == WorkplaceSize.LARGE;
        width = switch (type) {
            case TOWNHOUSE -> large ? 11 : 9;
            case FACTORY -> large ? 15 : 13;
            default -> large ? 13 : 11;
        };
        depth = large && type != CivicProject.OFFICE ? 13 : 11;
        mid = width / 2;
        front = type == CivicProject.VILLA ? 2 : 1;
        rear = depth - 2;
        roof = STOREY * (type == CivicProject.OFFICE && large ? 3 : 2);
        int rise = switch (type) {
            case TOWNHOUSE -> mid;
            case FACTORY -> 5;
            case VILLA -> 3;
            default -> 2;
        };
        p = design.palette();
        glass = p.glassPane().replace("_pane", "");
        frame = switch (type) {
            case FACTORY -> "minecraft:bricks";
            case VILLA -> p.strippedLog();
            case OFFICE -> p.accentStone();
            default -> p.log();
        };
        b = StructureBlueprint.builder(design.size().projectType(), style, width, roof + rise + 1, depth);
    }

    private StructureBlueprint build() {
        b.fill(0, 0, 0, width - 1, 0, depth - 1, p.baseStone());
        for (int y = 0; y < roof; y += STOREY) {
            storey(y);
        }
        b.fill(mid - 1, 0, 0, mid + 1, 0, front, p.accentStone());
        b.setDoor(mid, 1, front, p.door(), Facing2D.NORTH);
        for (int x : new int[] {mid - 2, mid + 2}) lamp(x, 0, 0);
        switch (type) {
            case TOWNHOUSE -> townhouse();
            case VILLA -> villa();
            case FACTORY -> factory();
            case OFFICE -> office();
            default -> throw new AssertionError(type);
        }
        if (type == CivicProject.TOWNHOUSE || type == CivicProject.VILLA) residentialTrim();
        stairs();
        return b.roadAttach(mid, 0).build();
    }

    private void storey(int y) {
        b.fill(1, y, front, width - 2, y, rear, p.floorBlock());
        String belt = type == CivicProject.FACTORY ? p.baseStone() : p.strippedLog();
        for (int z : new int[] {front, rear}) {
            b.fill(1, y, z, width - 2, y, z, BiomePalette.withAxisIfSupported(belt, "x"));
            for (int x = 1; x <= width - 2; x++) {
                boolean post = x == 1 || x == width - 2 || Math.abs(x - mid) == 1;
                wall(x, y, z, post, true);
            }
        }
        for (int x : new int[] {1, width - 2}) {
            b.fill(x, y, front, x, y, rear, BiomePalette.withAxisIfSupported(belt, "z"));
            for (int z = front + 1; z < rear; z++) {
                wall(x, y, z, (z - front) % 4 == 0, false);
            }
        }
        lamp(2, y, front + 1);
        lamp(2, y, rear - 1);
        lamp(mid + 1, y, rear - 1);
        // An enclosed bay on the east wall lights the full flight without hanging fixtures.
        int lightZ = front + 4;
        b.pillar(width - 1, y, y + 3, lightZ, frame);
        b.set(width - 2, y + 1, lightZ, p.accentStone());
        b.set(width - 2, y + 2, lightZ, p.lampLight());
    }

    private void wall(int x, int y, int z, boolean post, boolean alongX) {
        if (post) {
            b.pillar(x, y + 1, y + 3, z, frame);
            return;
        }
        if (type == CivicProject.OFFICE) {
            b.fill(x, y + 1, z, x, y + 3, z, glass);
        } else {
            String windows = type == CivicProject.FACTORY ? glass
                    : p.glassPane() + (alongX ? "[east=true,west=true]" : "[north=true,south=true]");
            b.set(x, y + 1, z, type == CivicProject.FACTORY ? p.baseStone() : p.wallBlock());
            b.fill(x, y + 2, z, x, y + 3, z, windows);
        }
    }

    private void lamp(int x, int y, int z) {
        b.set(x, y + 1, z, p.accentStone());
        b.set(x, y + 2, z, p.lampLight());
    }

    /** The tall office has a return flight off the same landing to keep desks in pathfinding range. */
    private void stairs() {
        boolean turn = roof > STOREY * 2;
        for (int y = 0; y + STOREY < roof; y += STOREY) {
            int x = turn ? mid + (y == 0 ? 2 : 1) : width - 3;
            boolean back = y > 0;
            for (int i = 1; i <= STOREY; i++) {
                int z = front + (back ? STOREY + 2 - i : 1 + i);
                if (i > 1) b.fill(x, y + 1, z, x, y + i - 1, z, p.planks());
                if (i < STOREY) {
                    b.clear(x, y + STOREY, z);
                    String rail = p.fence() + "[north=true,south=true]";
                    b.set(x + (turn ? 1 : -1), y + STOREY + 1, z, rail);
                    if (back) b.set(x - 1, y + STOREY + 1, z, rail);
                }
                b.set(x, y + i, z, p.stairs() + "[facing=" + (back ? "north" : "south") + ",half=bottom]");
            }
        }
    }

    private void residentialTrim() {
        String border = switch (style) {
            case DESERT -> p.slab();
            case PLAINS -> "minecraft:oak_leaves[persistent=true]";
            case TAIGA, SNOWY -> "minecraft:spruce_leaves[persistent=true]";
            case SAVANNA -> "minecraft:acacia_leaves[persistent=true]";
            case JUNGLE -> "minecraft:jungle_leaves[persistent=true]";
            case SWAMP -> "minecraft:mangrove_leaves[persistent=true]";
        };
        for (int x : new int[] {0, width - 1}) {
            b.fill(x, 1, front + 1, x, 1, front + 3, border);
        }
        for (int y : new int[] {0, 4}) {
            b.set(mid - 1, y + 1, rear - 1, p.stairs() + "[facing=south,half=top]");
            b.set(mid - 1, y + 2, rear - 1, "minecraft:flower_pot");
        }
    }

    private void bedroom(int y, int z) {
        b.setBed(3, y + 1, z, p.bed(), Facing2D.WEST);
        b.addMarker(SpawnMarker.MarkerKind.VILLAGER, 4, y + 1, z, "minecraft:villager");
    }

    /** Timber bays, a projecting oriel, a stone chimney and a deep gable above the street. */
    private void townhouse() {
        bedroom(0, 5);
        bedroom(4, 3);
        bedroom(4, rear - 2);
        if (units == 5) {
            bedroom(0, rear - 2);
            bedroom(4, 6);
        }
        b.fill(mid - 1, 3, 0, mid + 1, 3, 0, p.roofSlab() + "[type=top]");
        b.fill(mid - 1, 4, 0, mid + 1, 4, 0, p.accentStone());
        b.fill(mid - 1, 5, 0, mid + 1, 6, 0, glass);
        b.fill(mid - 1, 7, 0, mid + 1, 7, 0, BiomePalette.withAxisIfSupported(p.log(), "x"));
        b.fill(1, roof, front, width - 2, roof, rear, p.planks());
        for (int i = 0; i < mid; i++) {
            int y = roof + i;
            for (int z : new int[] {front, rear}) {
                b.fill(i + 1, y, z, width - 2 - i, y, z, p.wallBlock());
                b.set(mid, y, z, i == 1 ? glass : p.strippedLog());
            }
            for (int edge : new int[] {i, width - 1 - i}) {
                String slope = edge < mid ? "east" : "west";
                if (i > 0) b.fill(edge, y - 1, 0, edge, y - 1, depth - 1, p.planks());
                b.fill(edge, y, 0, edge, y, depth - 1, p.roofStairs() + "[facing=" + slope + "]");
            }
        }
        b.fill(mid, roof + mid - 1, 0, mid, roof + mid - 1, depth - 1, p.strippedLog());
        b.fill(mid, roof + mid, 0, mid, roof + mid, depth - 1, p.roofSlab());
        b.set(mid, roof, 0, p.lampLight());
        b.set(mid, roof + 1, depth / 2, p.lampLight());
        b.pillar(1, roof, roof + 2, rear - 1, "minecraft:bricks");
        b.set(1, roof + 3, rear - 1, "minecraft:brick_slab");
    }

    /** A walk-out loggia above the colonnade and a hipped roof with a glazed lantern. */
    private void villa() {
        for (int y : new int[] {0, 4}) {
            bedroom(y, 4);
            bedroom(y, 7);
            if (units == 6) bedroom(y, 9);
        }
        b.fill(1, 4, 0, width - 2, 4, 1, p.floorBlock());
        b.fill(1, 5, 0, width - 2, 5, 0, p.fence() + "[east=true,west=true]");
        for (int x : new int[] {1, mid - 1, mid + 1, width - 2}) {
            b.pillar(x, 1, 3, 0, frame);
            b.pillar(x, 5, 7, 0, frame);
        }
        for (int x : new int[] {1, width - 2}) {
            b.set(x, 5, 1, p.fence() + "[north=true,south=true]");
        }
        b.setDoor(mid, 5, front, p.door(), Facing2D.NORTH);
        for (int i = 0; i < 3; i++) {
            int y = roof + i;
            int right = width - 1 - i;
            int back = depth - 1 - i;
            b.fill(i, y, i, right, y, back, p.planks());
            b.fill(i, y, i, right, y, i, p.roofStairs() + "[facing=south]");
            b.fill(i, y, back, right, y, back, p.roofStairs() + "[facing=north]");
            b.fill(i, y, i + 1, i, y, back - 1, p.roofStairs() + "[facing=east]");
            b.fill(right, y, i + 1, right, y, back - 1, p.roofStairs() + "[facing=west]");
        }
        int z = depth / 2;
        b.fill(mid - 1, roof, z - 1, mid + 1, roof + 2, z + 1, glass);
        b.fill(3, roof + 3, 3, width - 4, roof + 3, depth - 4, p.roofSlab());
        b.fill(mid - 1, roof + 3, z - 1, mid + 1, roof + 3, z + 1, glass);
    }

    private void job(int x, int y, int z, String block, String profession) {
        b.set(x, y + 1, z, "minecraft:" + block);
        b.addMarker(SpawnMarker.MarkerKind.WORKSTATION, x, y + 1, z, "minecraft:" + profession);
    }

    /** Sawtooth clerestories over a double-height machine bay and a guarded inspection gallery. */
    private void factory() {
        for (int z = 4; z <= rear - 3; z++) {
            for (int x = 3; x <= mid - 2; x++) b.clear(x, 4, z);
            for (int x : new int[] {2, mid - 1}) b.set(x, 5, z, p.fence() + "[north=true,south=true]");
        }
        for (int z : new int[] {3, rear - 2}) {
            String inward = z == 3 ? "south" : "north";
            b.fill(3, 5, z, mid - 2, 5, z, p.fence() + "[east=true,west=true]");
            b.set(2, 5, z, p.fence() + "[east=true," + inward + "=true]");
            b.set(mid - 1, 5, z, p.fence() + "[west=true," + inward + "=true]");
        }
        job(2, 0, 4, "blast_furnace[facing=east]", "armorer");
        job(2, 0, 6, "smithing_table", "toolsmith");
        job(mid + 1, 4, rear - 2, "grindstone[face=floor,facing=west]", "weaponsmith");
        if (units == 5) {
            job(2, 0, 8, "grindstone[face=floor,facing=east]", "weaponsmith");
            job(mid + 1, 4, 3, "smithing_table", "toolsmith");
        }
        b.fill(mid - 2, 3, 0, mid + 2, 3, 0, "minecraft:stone_brick_slab[type=top]");
        for (int z = 0; z < depth; z++) {
            int step = z % 4;
            String edge = step == 0 ? p.baseStone() : step == 1 ? "minecraft:stone_brick_stairs[facing=south]" : glass;
            b.fill(0, roof, z, width - 1, roof, z, edge);
            if (step == 0) {
                b.fill(0, roof + 1, z, width - 1, roof + 1, z, p.roofSlab());
                b.set(mid, roof + 1, z, p.lampLight());
            }
            if (step == 2) b.fill(0, roof + 1, z, width - 1, roof + 1, z, "minecraft:stone_brick_stairs[facing=south]");
            if (step == 3) {
                b.fill(0, roof + 1, z, width - 1, roof + 1, z, glass);
                b.fill(0, roof + 2, z, width - 1, roof + 2, z, "minecraft:stone_brick_slab");
            }
        }
        stack(rear - 2, roof + 5);
        if (units == 5) stack(4, roof + 4);
    }

    private void stack(int z, int cap) {
        b.pillar(1, 1, cap - 1, z, "minecraft:bricks");
        b.set(1, cap - 2, z, p.accentStone());
        b.set(1, cap, z, "minecraft:brick_slab");
    }

    /** Recessed glazing behind vertical fins, desk pairs and an illuminated roof crown. */
    private void office() {
        for (int y = 0; y < roof; y += STOREY) {
            job(3, y, 4, "lectern[facing=east]", "librarian");
            job(3, y, 7, "cartography_table", "cartographer");
            for (int z : new int[] {4, 7}) {
                b.set(2, y + 1, z, p.slab() + "[type=top]");
                b.set(2, y + 2, z, "minecraft:flower_pot");
            }
            b.fill(1, y + 3, 0, width - 2, y + 3, 0, p.slab() + "[type=top]");
        }
        for (int x : new int[] {1, mid - 1, mid + 1, width - 2}) {
            b.pillar(x, 1, roof, 0, p.strippedLog());
        }
        b.fill(0, roof, 0, width - 1, roof, depth - 1, p.baseStone());
        int center = depth / 2;
        b.fill(mid - 1, roof, center - 1, mid + 1, roof, center + 1, glass);
        for (int x : new int[] {mid - 2, mid + 2}) b.set(x, roof + 1, rear, p.lampLight());
        for (int z : new int[] {0, depth - 1}) b.fill(0, roof + 1, z, width - 1, roof + 1, z, p.roofSlab());
        for (int x : new int[] {0, width - 1}) b.fill(x, roof + 1, 1, x, roof + 1, depth - 2, p.roofSlab());
        b.fill(mid - 2, roof + 1, 1, mid + 2, roof + 1, 1, frame);
        b.fill(mid - 2, roof + 2, 1, mid + 2, roof + 2, 1, p.slab());
        for (int x : new int[] {mid - 1, mid + 1}) b.set(x, roof + 1, 1, p.lampLight());
    }
}
