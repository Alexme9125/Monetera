package com.monetera.mnera.api.currency;

import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Immutable specification for a physical legal-tender item denominated in Monetera's sole
 * unit of account, Universal Currency ({@code UC}).
 *
 * <p>Built-in entries cover the 9 standard {@link CurrencyDenomination} coins (with
 * {@code mhera:coin} registered as an alias and preferred output on {@code 1 UC} when Machinera
 * is loaded). Addon mods may register high-denomination bearer notes, treasury bonds, or
 * third-party convertible tokens without altering {@code UC} accounting invariants.
 */
public final class LegalTenderSpec {

    private final String tenderId;
    private final String primaryItemId;
    private final List<String> aliasItemIds;
    private final long faceValueUc;
    private final boolean dispensable;
    private final boolean depositable;
    private final String preferredModId;
    private final String preferredModItemId;
    private final int maxStackSize;
    private final CurrencyDenomination legacyDenomination;

    /**
     * Creates a new legal tender specification.
     *
     * @param tenderId unique namespaced tender identifier (e.g. {@code "mnera:coin_100"})
     * @param primaryItemId primary physical item ID
     * @param aliasItemIds additional accepted item IDs or bare paths (nullable)
     * @param faceValueUc face value in UC ({@code >= 1})
     * @param dispensable whether change-making / ATM withdrawal may dispense this item
     * @param depositable whether ATMs and trade settlement accept this item for deposit
     * @param preferredModId optional mod ID whose presence switches canonical output to {@code preferredModItemId}
     * @param preferredModItemId optional preferred canonical output item ID when {@code preferredModId} is loaded
     * @param maxStackSize physical item max stack size ({@code >= 1}, default 64)
     * @param legacyDenomination optional matching built-in {@link CurrencyDenomination}
     */
    public LegalTenderSpec(
            String tenderId,
            String primaryItemId,
            List<String> aliasItemIds,
            long faceValueUc,
            boolean dispensable,
            boolean depositable,
            String preferredModId,
            String preferredModItemId,
            int maxStackSize,
            CurrencyDenomination legacyDenomination) {
        if (tenderId == null || tenderId.isBlank()) {
            throw new IllegalArgumentException("tenderId must not be blank");
        }
        if (primaryItemId == null || primaryItemId.isBlank()) {
            throw new IllegalArgumentException("primaryItemId must not be blank");
        }
        if (faceValueUc < 1L) {
            throw new IllegalArgumentException("faceValueUc must be >= 1, got " + faceValueUc);
        }
        if (maxStackSize < 1) {
            throw new IllegalArgumentException("maxStackSize must be >= 1, got " + maxStackSize);
        }
        this.tenderId = tenderId.trim().toLowerCase(Locale.ROOT);
        this.primaryItemId = primaryItemId.trim().toLowerCase(Locale.ROOT);
        Set<String> aliases = new LinkedHashSet<>();
        if (aliasItemIds != null) {
            for (String alias : aliasItemIds) {
                if (alias != null && !alias.isBlank()) {
                    String norm = alias.trim().toLowerCase(Locale.ROOT);
                    if (!norm.equals(this.primaryItemId)) {
                        aliases.add(norm);
                    }
                }
            }
        }
        String normPrefMod = (preferredModId == null || preferredModId.isBlank())
                ? null : preferredModId.trim().toLowerCase(Locale.ROOT);
        String normPrefItem = (preferredModItemId == null || preferredModItemId.isBlank())
                ? null : preferredModItemId.trim().toLowerCase(Locale.ROOT);
        if (normPrefItem != null && !normPrefItem.equals(this.primaryItemId)) {
            aliases.add(normPrefItem);
        }
        this.aliasItemIds = Collections.unmodifiableList(new ArrayList<>(aliases));
        this.faceValueUc = faceValueUc;
        this.dispensable = dispensable;
        this.depositable = depositable;
        this.preferredModId = normPrefMod;
        this.preferredModItemId = normPrefItem;
        this.maxStackSize = maxStackSize;
        this.legacyDenomination = legacyDenomination;
    }

    /**
     * Convenience factory for custom high-denomination notes, bonds, or convertible tokens.
     *
     * @param tenderId unique tender ID
     * @param itemId physical item registry ID
     * @param faceValueUc face value in UC ({@code >= 1})
     * @param dispensable whether change-making may dispense this tender
     * @param depositable whether ATMs may accept this tender
     * @return new {@link LegalTenderSpec}
     */
    public static LegalTenderSpec of(
            String tenderId, String itemId, long faceValueUc, boolean dispensable, boolean depositable) {
        return new LegalTenderSpec(
                tenderId, itemId, List.of(), faceValueUc, dispensable, depositable, null, null, 64, null);
    }

    /**
     * Wraps a built-in {@link CurrencyDenomination} as a {@link LegalTenderSpec}.
     *
     * @param denom built-in denomination
     * @return equivalent legal tender spec
     */
    public static LegalTenderSpec fromDenomination(CurrencyDenomination denom) {
        Objects.requireNonNull(denom, "denom must not be null");
        List<String> aliases = new ArrayList<>();
        aliases.add(denom.itemPath());
        String prefMod = null;
        String prefItem = null;
        if (denom.mheraCompatId() != null) {
            aliases.add(denom.mheraCompatId());
            prefMod = "mhera";
            prefItem = denom.mheraCompatId();
        }
        return new LegalTenderSpec(
                denom.mneraItemId(),
                denom.mneraItemId(),
                aliases,
                denom.value(),
                true,
                true,
                prefMod,
                prefItem,
                64,
                denom);
    }

    /** @return unique lowercase tender identifier */
    public String tenderId() {
        return tenderId;
    }

    /** @return primary item registry ID */
    public String primaryItemId() {
        return primaryItemId;
    }

    /** @return unmodifiable list of accepted alias item IDs */
    public List<String> aliasItemIds() {
        return aliasItemIds;
    }

    /** @return face value of one item in UC */
    public long faceValueUc() {
        return faceValueUc;
    }

    /** @return {@code true} if eligible for ATM withdrawal / change decomposition */
    public boolean dispensable() {
        return dispensable;
    }

    /** @return {@code true} if accepted for ATM deposit and cash settlement */
    public boolean depositable() {
        return depositable;
    }

    /** @return optional mod ID that activates {@link #preferredModItemId()}, or {@code null} */
    public String preferredModId() {
        return preferredModId;
    }

    /** @return optional alternate canonical output item ID when {@link #preferredModId()} is loaded */
    public String preferredModItemId() {
        return preferredModItemId;
    }

    /** @return physical max stack size */
    public int maxStackSize() {
        return maxStackSize;
    }

    /** @return matching built-in {@link CurrencyDenomination}, or {@code null} for custom tenders */
    public CurrencyDenomination legacyDenomination() {
        return legacyDenomination;
    }

    /**
     * Checks whether {@code itemId} matches either {@link #primaryItemId()} or any entry in
     * {@link #aliasItemIds()}.
     *
     * @param itemId candidate item ID
     * @return {@code true} if matched
     */
    public boolean matchesItemId(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        return primaryItemId.equals(norm) || aliasItemIds.contains(norm);
    }

    /**
     * Resolves the canonical physical output item ID given a mod-loaded predicate.
     *
     * @param modLoaded predicate returning {@code true} if a mod ID is loaded (nullable)
     * @return canonical item registry ID
     */
    public String canonicalItemId(Predicate<String> modLoaded) {
        if (preferredModId != null
                && preferredModItemId != null
                && modLoaded != null
                && modLoaded.test(preferredModId)) {
            return preferredModItemId;
        }
        return primaryItemId;
    }

    /**
     * Convenience overload resolving canonical output when only Machinera presence is known.
     *
     * @param mheraLoaded whether Machinera ({@code mhera}) is loaded
     * @return canonical item registry ID
     */
    public String canonicalItemId(boolean mheraLoaded) {
        return canonicalItemId(mod -> mheraLoaded && "mhera".equals(mod));
    }

    /**
     * Serializes this legal tender spec to a JSON-compatible map.
     *
     * @return ordered map
     */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("tenderId", tenderId);
        map.put("itemId", primaryItemId);
        if (!aliasItemIds.isEmpty()) {
            map.put("aliases", new ArrayList<>(aliasItemIds));
        }
        map.put("faceValueUc", faceValueUc);
        map.put("dispensable", dispensable);
        map.put("depositable", depositable);
        if (preferredModId != null && preferredModItemId != null) {
            map.put("preferredModId", preferredModId);
            map.put("preferredModItemId", preferredModItemId);
        }
        map.put("maxStackSize", maxStackSize);
        return map;
    }

    /**
     * Parses a {@link LegalTenderSpec} from a JSON map.
     *
     * @param map JSON map
     * @return parsed spec
     */
    public static LegalTenderSpec fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "LegalTenderSpec map must not be null");
        String itemId = JsonLite.getString(map, "itemId", JsonLite.getString(map, "primaryItemId", null));
        String tenderId = JsonLite.getString(map, "tenderId", JsonLite.getString(map, "id", itemId));
        if (tenderId == null || tenderId.isBlank() || itemId == null || itemId.isBlank()) {
            throw new IllegalArgumentException("LegalTenderSpec requires 'tenderId' and 'itemId'");
        }
        long faceValue = JsonLite.getLong(map, "faceValueUc", JsonLite.getLong(map, "value", 0L));
        boolean dispensable = JsonLite.getBoolean(map, "dispensable", true);
        boolean depositable = JsonLite.getBoolean(map, "depositable", true);
        List<String> aliases = JsonLite.getStringList(map, "aliases");
        String prefMod = JsonLite.getString(map, "preferredModId", null);
        String prefItem = JsonLite.getString(map, "preferredModItemId", null);
        int stackSize = Math.max(1, JsonLite.getInt(map, "maxStackSize", 64));
        CurrencyDenomination legacy = CurrencyDenomination.valueOfItemId(itemId).orElse(null);
        return new LegalTenderSpec(
                tenderId, itemId, aliases, faceValue, dispensable, depositable, prefMod, prefItem, stackSize, legacy);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LegalTenderSpec)) {
            return false;
        }
        LegalTenderSpec that = (LegalTenderSpec) o;
        return faceValueUc == that.faceValueUc
                && dispensable == that.dispensable
                && depositable == that.depositable
                && maxStackSize == that.maxStackSize
                && tenderId.equals(that.tenderId)
                && primaryItemId.equals(that.primaryItemId)
                && aliasItemIds.equals(that.aliasItemIds)
                && Objects.equals(preferredModId, that.preferredModId)
                && Objects.equals(preferredModItemId, that.preferredModItemId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                tenderId, primaryItemId, aliasItemIds, faceValueUc, dispensable,
                depositable, preferredModId, preferredModItemId, maxStackSize);
    }

    @Override
    public String toString() {
        return "LegalTenderSpec{" + tenderId + " (" + primaryItemId + ") = " + faceValueUc + " UC}";
    }
}
