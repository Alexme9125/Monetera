package com.monetera.mnera.core;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Equivalence of trade materials, independent of the loader's item registry. */
public final class DeliveryTags {
    private static final Set<String> MATERIALS = Set.of(
            "ingots", "nuggets", "dusts", "gems", "ores", "raw_materials", "storage_blocks",
            "plates", "rods", "gears", "wires", "cables", "circuits", "sheets", "crushed_ores",
            "crops", "seeds", "flours", "flour", "doughs", "dyes", "pellets", "clumps", "crystals");
    private static final Set<String> GENERIC = Set.of("all", "any", "common", "misc", "other",
            "metal", "metals", "wood", "wooden", "colorless", "raw", "small", "tiny", "normal", "dense");

    private DeliveryTags() {}

    /** Only infer unambiguous commodity tags. Never infer from a recipe, tool, food or mining category. */
    public static String infer(Collection<String> tags) {
        if (tags == null) return "";
        String inferred = "";
        for (String tag : tags) {
            String canonical = CommonTagAliases.displayTagLabel(tag, false);
            if (!canonical.startsWith("#c:")) continue;
            String path = canonical.substring(3);
            int split = path.indexOf('/');
            if (split < 1 || split == path.length() - 1 || split != path.lastIndexOf('/')
                    || !MATERIALS.contains(path.substring(0, split))
                    || GENERIC.contains(path.substring(split + 1))) continue;
            if (!inferred.isEmpty() && !inferred.equals(canonical)) return "";
            inferred = canonical;
        }
        return inferred;
    }

    /** Batch expansion of mixed categories is useful, but it does not imply their members are substitutes. */
    public static boolean interchangeableByDefault(String spec) {
        String tag = CommonTagAliases.displayTagLabel(spec, false);
        if (tag.startsWith("#minecraft:")) {
            return Set.of("#minecraft:logs", "#minecraft:logs_that_burn", "#minecraft:planks",
                    "#minecraft:wool", "#minecraft:coals", "#minecraft:stone_crafting_materials").contains(tag)
                    || tag.endsWith("_logs");
        }
        if (!tag.startsWith("#c:")) return !tag.isBlank();
        String path = tag.substring(3);
        return !infer(List.of(tag)).isEmpty() || switch (path) {
            case "stones", "cobblestones", "obsidians", "sands", "gravels", "strings", "gunpowders",
                    "slime_balls", "leathers", "foods/bread", "foods/cooked_beef", "foods/cooked_pork" -> true;
            default -> false;
        };
    }

    /** Checks both representatives and member intersections. Alias spelling never creates an extra quota. */
    public static boolean overlaps(String item, String tag, String other, String otherTag,
            Function<String, Collection<String>> members) {
        if (item.equals(other)) return true;
        boolean left = tag != null && !tag.isBlank(), right = otherTag != null && !otherTag.isBlank();
        if (!left && !right) return false;
        if (left && right && CommonTagAliases.displayTagLabel(tag, false)
                .equals(CommonTagAliases.displayTagLabel(otherTag, false))) return true;
        if (members == null) return false;
        Collection<String> a = left ? Objects.requireNonNullElse(members.apply(tag), List.of()) : List.of();
        Collection<String> b = right ? Objects.requireNonNullElse(members.apply(otherTag), List.of()) : List.of();
        return a.contains(other) || b.contains(item) || (!a.isEmpty() && b.stream().anyMatch(a::contains));
    }
}
