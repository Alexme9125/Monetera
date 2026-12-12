package com.monetera.mnera.core;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.function.Function;

/** Shared authoring shorthand for individual goods and batch rules. Directions are village-relative. */
public final class GoodsInput {
    private GoodsInput() {}

    /** A fully parsed layer. A malformed entry cannot clear or partially replace earlier files. */
    public record Batch<T>(boolean replace, List<Entry<T>> entries) {}

    /** Null value represents an explicit removal. */
    public record Entry<T>(String id, T value) {}

    /** Validates every entry before a layer is committed, including the single-object syntax. */
    public static <T> Batch<T> parse(String json, String key, Function<Map<String, Object>, T> reader,
            Function<T, String> id) {
        Object parsed = JsonLite.parse(json);
        Map<String, Object> root = JsonLite.asObject(parsed);
        List<Object> raw = root == null ? JsonLite.asArray(parsed)
                : root.containsKey(key) ? JsonLite.asArray(root.get(key)) : List.of(root);
        if (raw == null) throw new IllegalArgumentException("Expected an object or array for " + key);
        List<Entry<T>> entries = new ArrayList<>();
        for (Object item : raw) {
            Map<String, Object> map = JsonLite.asObject(item);
            try {
                if (map == null) throw new IllegalArgumentException("Expected an object");
                if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
                    String name = JsonLite.getString(map, "id", JsonLite.getString(map, "ruleId", ""));
                    if (name.isBlank()) throw new IllegalArgumentException("Removal requires an id");
                    entries.add(new Entry<>(name.trim(), null));
                } else {
                    T entry = reader.apply(map);
                    entries.add(new Entry<>(id.apply(entry), entry));
                }
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(key + "[" + entries.size() + "] " + ex.getMessage(), ex);
            }
        }
        return new Batch<>(root != null && JsonLite.getBoolean(root, "replace", false), List.copyOf(entries));
    }

    /** Expands short fields before the legacy parser applies its defaults. Conflicting fields are errors. */
    public static Map<String, Object> expand(Map<String, Object> input) {
        if (!input.containsKey("direction") && !input.containsKey("price")) return input;
        Map<String, Object> fields = new LinkedHashMap<>(input);
        if (input.containsKey("price")) {
            Object price = input.get("price");
            if (!(price instanceof Number n) || n.longValue() < 1 || n.doubleValue() != n.longValue()
                    || n instanceof Double && n.doubleValue() >= 0x1.0p63) {
                throw new IllegalArgumentException("price must be a positive whole number of UC");
            }
            if (input.containsKey("basePrice") && JsonLite.getLong(input, "basePrice", 0) != n.longValue()) {
                throw new IllegalArgumentException("price conflicts with basePrice");
            }
            fields.put("basePrice", n.longValue());
        }
        if (input.containsKey("direction")) {
            String direction = JsonLite.getString(input, "direction", "").trim().toLowerCase(Locale.ROOT);
            boolean buy = direction.equals("buy") || direction.equals("both");
            boolean sell = direction.equals("sell") || direction.equals("both");
            if (!buy && !sell) throw new IllegalArgumentException("direction must be buy, sell or both");
            flag(fields, "buyable", "isBuyableByVillage", buy);
            flag(fields, "sellable", "isSellableByVillage", sell);
        }
        return fields;
    }

    private static void flag(Map<String, Object> fields, String shortKey, String key, boolean value) {
        for (String name : new String[]{shortKey, key}) {
            if (fields.containsKey(name) && JsonLite.getBoolean(fields, name, !value) != value) {
                throw new IllegalArgumentException("direction conflicts with " + name);
            }
        }
        fields.put(key, value);
    }
}
