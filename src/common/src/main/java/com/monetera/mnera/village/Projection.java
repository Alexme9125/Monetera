package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;

/** A bounded, read-only building outline, independent of the client's world or particle settings. */
public final class Projection {
    private Projection() {}

    @FunctionalInterface
    interface Draw {
        void render(Aabb3i box, String shape, String state, BlockPos3i conflict);
    }

    /** The floor is an outline. Each other cell is three signed offsets from its low corner. */
    static String shape(ConstructionJob job) {
        var box = job.getBoundingBox();
        var out = new ByteArrayOutputStream();
        for (var block : job.getPlacements()) {
            var p = block.pos();
            // Break up otherwise solid elevations at doors and windows. Keep the floor at the
            // actual foundation height so even hillside and riverbank outlines stay grounded.
            String id = block.blockId();
            if (id.endsWith("_door")
                    || id.endsWith("_bed")
                    || id.endsWith("glass_pane")
                    || id.endsWith("_stained_glass")
                    || id.equals("minecraft:glass")
                    || id.startsWith("minecraft:potted_")
                    || id.endsWith("lantern")
                    || id.endsWith("torch")) continue;
            int x = p.x() - box.minX(), y = p.y() - box.minY(), z = p.z() - box.minZ();
            if (Math.abs(x) > 127 || Math.abs(y) > 127 || Math.abs(z) > 127) continue;
            if (out.size() >= 7200) break;
            out.write(x);
            out.write(y);
            out.write(z);
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** Wire vertices are uploaded in camera-relative coordinates by the version adapter. */
    public record Stroke(BlockPos3i start, BlockPos3i end, int argb) {}

    private static volatile List<Stroke> lines = List.of();
    private static String previous = "";
    private static long expiry;

    /** No preview survives a logout or a missing server refresh. */
    public static void clear() {
        previous = "";
        lines = List.of();
        expiry = 0;
    }

    /** Single immutable view for one frame. */
    public static List<Stroke> lines() {
        return System.nanoTime() < expiry ? lines : List.of();
    }

    /** Decode only server-computed shapes. No block states, entities or chunks are created. */
    public static void accept(String json) {
        expiry = System.nanoTime() + 2_200_000_000L;
        if (json.equals(previous)) return;
        var data = JsonLite.parseObject(json);
        var views = JsonLite.asArray(data.get("views"));
        if (views == null || views.size() > 25) {
            clear();
            return;
        }
        List<Stroke> output = new ArrayList<>();
        for (var view : views) {
            var row = JsonLite.asObject(view);
            if (row == null) continue;
            var origin =
                    new BlockPos3i(
                            JsonLite.getInt(row, "x", 0),
                            JsonLite.getInt(row, "y", 0),
                            JsonLite.getInt(row, "z", 0));
            int rgb = JsonLite.getInt(row, "rgb", 0x40C4FF);
            int w = JsonLite.getInt(row, "w", 1),
                    d = JsonLite.getInt(row, "d", 1),
                    h = JsonLite.getInt(row, "h", 1);
            String packed = JsonLite.getString(row, "shape", "");
            frame(output, origin, w, packed.isEmpty() ? h : 0, d, 0xFF000000 | rgb);
            if (row.containsKey("cx"))
                frame(
                        output,
                        new BlockPos3i(
                                JsonLite.getInt(row, "cx", 0),
                                JsonLite.getInt(row, "cy", 0),
                                JsonLite.getInt(row, "cz", 0)),
                        1,
                        1,
                        1,
                        0xFFFF2412);
            if (packed.isEmpty() || packed.length() > 9600 || output.size() > 15000) continue;
            byte[] coords;
            try {
                coords = Base64.getDecoder().decode(packed);
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            var cells = new LinkedHashSet<BlockPos3i>();
            for (int i = 0; i + 2 < coords.length; i += 3)
                cells.add(origin.offset(coords[i], coords[i + 1], coords[i + 2]));
            // An edge borders one or three solid cells at corners. Omit shared planar seams.
            var edges = new LinkedHashSet<Stroke>();
            for (var p : cells) {
                for (int axis = 0; axis < 3; axis++) {
                    int a = (axis + 1) % 3, b = (axis + 2) % 3;
                    for (int i = 0; i <= 1; i++)
                        for (int j = 0; j <= 1; j++) {
                            var q = move(move(p, a, i), b, j);
                            int count = 0;
                            if (cells.contains(q)) count++;
                            if (cells.contains(move(q, a, -1))) count++;
                            if (cells.contains(move(q, b, -1))) count++;
                            if (cells.contains(move(move(q, a, -1), b, -1))) count++;
                            if (count == 1 || count == 3)
                                edges.add(new Stroke(q, move(q, axis, 1), 0xC8000000 | rgb));
                        }
                }
            }
            output.addAll(edges);
        }
        lines = List.copyOf(output);
        previous = json;
    }

    private static BlockPos3i move(BlockPos3i p, int axis, int n) {
        return p.offset(axis == 0 ? n : 0, axis == 1 ? n : 0, axis == 2 ? n : 0);
    }

    private static void frame(List<Stroke> out, BlockPos3i origin, int w, int h, int d, int rgb) {
        int[] size = {w, h, d};
        for (int axis = 0; axis < 3; axis++) {
            int a = (axis + 1) % 3, b = (axis + 2) % 3;
            if (size[axis] <= 0) continue;
            for (int i = 0; i <= Math.min(1, size[a]); i++)
                for (int j = 0; j <= Math.min(1, size[b]); j++) {
                    var p = move(move(origin, a, i * size[a]), b, j * size[b]);
                    out.add(new Stroke(p, move(p, axis, size[axis]), rgb));
                }
        }
    }
}
