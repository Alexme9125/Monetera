package com.monetera.mnera.api.logistics;

import java.util.Locale;

/**
 * Immutable item stack manifest entry carried inside a {@link ShipmentRequest}.
 *
 * @param itemId lowercase item registry ID (e.g. {@code "minecraft:iron_ingot"})
 * @param count stack/item quantity ({@code >= 1})
 * @param nbtJson optional serialized NBT / component JSON (nullable)
 */
public record CargoItem(String itemId, int count, String nbtJson) {

    public CargoItem {
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalArgumentException("itemId must not be blank");
        }
        if (count < 1) {
            throw new IllegalArgumentException("count must be >= 1: " + count);
        }
        itemId = itemId.trim().toLowerCase(Locale.ROOT);
        nbtJson = (nbtJson == null || nbtJson.isBlank()) ? null : nbtJson;
    }

    /**
     * Convenience constructor without NBT payload.
     *
     * @param itemId item registry ID
     * @param count item count
     */
    public CargoItem(String itemId, int count) {
        this(itemId, count, null);
    }
}
