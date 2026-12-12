package com.monetera.mnera.village;

import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.DeliveryTags;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Village-owned shortlist, signed goods and paid changes, independent of warehouse and weekly orders. */
public final class VillageProjects {
    private static final String PREFIX = "contract_";
    private final List<Offer> offers = new ArrayList<>();
    private final Set<String> signed = new LinkedHashSet<>();
    private final Map<String, String> replacements = new LinkedHashMap<>();
    private String revision = UUID.randomUUID().toString();
    private boolean initialized;

    /** A non-tradable preview. Only signing can turn it into an executable order. */
    public record Offer(String id, String itemId, String tag, boolean buying, int quantity,
                        long price, boolean specialty) {
        private VillageTradeOrder order(String token, long start, long end, boolean auto) {
            return new VillageTradeOrder(PREFIX + token, buying ? OrderSide.VILLAGE_BUYS : OrderSide.VILLAGE_SELLS,
                    itemId, id, "", quantity, 0, price, start, end, auto, false, specialty, tag);
        }

        /** Tests both the representative item and the complete set of accepted tag members. */
        public boolean conflicts(String otherItem, String otherTag, Function<String, Collection<String>> tags) {
            return DeliveryTags.overlaps(itemId, tag, otherItem, otherTag, tags);
        }
    }

    /** Number of independent selections allowed on each side of the market. */
    public static int slots(int level) {
        return 3 + (level >= 3 ? 1 : 0) + (level >= 5 ? 1 : 0) + (level >= 7 ? 1 : 0);
    }

    /** Distinguishes actual contract orders from seasonal (including pre-migration) orders. */
    public static boolean isLongTerm(String orderId) {
        return orderId.startsWith(PREFIX);
    }

    /** Has the initial shortlist been drawn, including a deliberately empty custom catalog? */
    public boolean initialized() { return initialized; }

    /** Returns stable candidate identities, with the current week's prices. */
    public List<Offer> offers() { return List.copyOf(offers); }

    /** Checks for an overlap with a signed contract before sampling seasonal goods. */
    public boolean reserved(String itemId, String tag, Function<String, Collection<String>> tags) {
        return offers.stream().anyMatch(o -> signed.contains(o.id()) && o.conflicts(itemId, tag, tags));
    }

    /** Installs this week's offers, retaining selections by good ID and applying paid replacements once. */
    public List<VillageTradeOrder> renew(VillageRecord village, List<Offer> fresh, long start, long end) {
        Set<String> auto = new HashSet<>();
        for (VillageTradeOrder order : village.getActiveOrders()) {
            if (isLongTerm(order.orderId()) && order.autoFulfill()) auto.add(order.displayHint());
        }
        Set<String> available = new HashSet<>();
        for (Offer offer : fresh) available.add(offer.id());
        replacements.forEach((oldId, newId) -> {
            if (available.contains(newId) && signed.remove(oldId)) signed.add(newId);
        });
        replacements.clear();
        signed.retainAll(available);
        offers.clear();
        offers.addAll(fresh);
        initialized = true;
        revision = UUID.randomUUID().toString();
        List<VillageTradeOrder> result = new ArrayList<>();
        for (Offer offer : offers) {
            if (signed.contains(offer.id())) {
                result.add(offer.order(UUID.randomUUID().toString(), start, end, auto.contains(offer.id())));
            }
        }
        return result;
    }

    /** Validates the revision, slot and side on the server before charging or changing any state. */
    public String select(VillageRecord village, boolean manager, String request, BankAccountManager bank,
                         MacroEconomyEngine economy, MneraConfig config, long now,
                         Function<String, Collection<String>> tags) {
        if (village.projects() != this || !manager || !village.isPartnered() || !village.isHubDeployed()) return "not_owner";
        if (!village.canGenerateOrders() || request == null) return "unavailable";
        long fee = config.contractChangeFeeUc(village.getLevel());
        String[] args = request.split("/", -1);
        if (args.length != 4 || !revision.equals(args[0])
                || !Long.toString(fee).equals(args[1])) return "stale";
        int index, previous;
        try {
            index = Integer.parseInt(args[2]);
            previous = Integer.parseInt(args[3]);
        } catch (NumberFormatException ignored) {
            return "stale";
        }
        if (index < 0 || index >= offers.size() || previous < -1 || previous >= offers.size()) return "stale";
        Offer next = offers.get(index);
        if (signed.contains(next.id()) || replacements.containsValue(next.id())) return "stale";
        String status;
        if (previous == -1) {
            long used = offers.stream().filter(o -> o.buying() == next.buying() && signed.contains(o.id())).count();
            if (used >= slots(village.getLevel())) return "full";
            boolean collision = overlaps(village, next, tags);
            signed.add(next.id());
            if (!collision) {
                long start = Math.max(0L, village.getLastDemandRefreshTick());
                village.addOrder(next.order(UUID.randomUUID().toString(), start, start + config.demandRefreshTicks(), false));
            }
            status = collision ? "deferred" : "signed";
        } else {
            Offer old = offers.get(previous);
            if (old.buying() != next.buying() || !signed.contains(old.id())
                    || replacements.containsKey(old.id())) return "stale";
            if (village.getCompanyAccountId() == null && village.getOwnerPlayerUuid() == null) return "not_owner";
            BankAccountManager.AccountRef payer = village.getCompanyAccountId() != null
                    ? BankAccountManager.AccountRef.company(village.getCompanyAccountId())
                    : BankAccountManager.AccountRef.personal(village.getOwnerPlayerUuid());
            if (!bank.debitAccount(payer, fee, BankAccountManager.TransactionType.NEGOTIATION,
                    now, village.getVillageName(), "Contract change").success()) return "funds";
            economy.recordBankMoneySink(fee);
            replacements.put(old.id(), next.id());
            status = "scheduled";
        }
        revision = UUID.randomUUID().toString();
        return status;
    }

    /** Compact persistent representation. Active trade progress remains in the original orders list. */
    public Map<String, Object> save() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Offer offer : offers) {
            list.add(Map.of("id", offer.id(), "itemId", offer.itemId(), "tag", offer.tag(),
                    "buy", offer.buying(), "totalQty", offer.quantity(), "unitPrice", offer.price(),
                    "biomeSpecialty", offer.specialty(), "signed", signed.contains(offer.id()),
                    "replaceWith", replacements.getOrDefault(offer.id(), "")));
        }
        return Map.of("initialized", initialized, "offers", list);
    }

    /** Reads a saved shortlist. An absent field leaves old weekly orders untouched until migration. */
    public void restore(String json) {
        if (json == null || json.isBlank()) return;
        Map<String, Object> root = JsonLite.parseObject(json);
        List<Object> entries = JsonLite.asArray(root.get("offers"));
        if (entries == null || !JsonLite.getBoolean(root, "initialized", false)) return;
        offers.clear();
        signed.clear();
        replacements.clear();
        Set<String> seen = new HashSet<>();
        for (Object raw : entries) {
            Map<String, Object> m = JsonLite.asObject(raw);
            if (m == null || offers.size() >= 20) continue;
            String id = JsonLite.getString(m, "id", "");
            String item = JsonLite.getString(m, "itemId", "");
            if (id.isBlank() || item.isBlank() || !seen.add(id)) continue;
            offers.add(new Offer(id, item, JsonLite.getString(m, "tag", ""), JsonLite.getBoolean(m, "buy", false),
                    Math.max(1, JsonLite.getInt(m, "totalQty", 1)), Math.max(1L, JsonLite.getLong(m, "unitPrice", 1)),
                    JsonLite.getBoolean(m, "biomeSpecialty", false)));
            if (JsonLite.getBoolean(m, "signed", false)) {
                signed.add(id);
                String target = JsonLite.getString(m, "replaceWith", "");
                if (!target.isBlank()) replacements.put(id, target);
            }
        }
        revision = UUID.randomUUID().toString();
        initialized = true;
    }

    /** Produces non-executable catalog rows for the local and remote management screens. */
    public Map<String, Object> snapshot(VillageRecord village, boolean manager, MneraConfig config) {
        return snapshot(village, manager, config, null);
    }

    private boolean overlaps(VillageRecord village, Offer next, Function<String, Collection<String>> tags) {
        return village.getActiveOrders().stream()
                .anyMatch(o -> next.conflicts(o.itemId(), o.optionalTag(), tags));
    }

    /** Includes a pre-signing timing preview using the same tag aliases as the server's final check. */
    public Map<String, Object> snapshot(VillageRecord village, boolean manager, MneraConfig config,
                                        Function<String, Collection<String>> tags) {
        Map<String, Collection<String>> members = new LinkedHashMap<>();
        Function<String, Collection<String>> cached = tags == null ? null : key ->
                members.computeIfAbsent(key, k -> Objects.requireNonNullElse(tags.apply(k), List.of()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Offer o : offers) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", o.id());
            row.put("itemId", o.itemId());
            row.put("optionalTag", o.buying() ? o.tag() : "");
            row.put("side", (o.buying() ? OrderSide.VILLAGE_BUYS : OrderSide.VILLAGE_SELLS).name());
            row.put("totalQty", o.quantity());
            row.put("unitPrice", o.price());
            row.put("biomeSpecialty", o.specialty());
            row.put("signed", signed.contains(o.id()));
            if (!signed.contains(o.id()) && overlaps(village, o, cached)) row.put("startsNextWeek", true);
            row.put("pending", replacements.containsKey(o.id()) || replacements.containsValue(o.id()));
            row.put("deferred", signed.contains(o.id()) && village.getActiveOrders().stream()
                    .noneMatch(order -> isLongTerm(order.orderId()) && order.displayHint().equals(o.id())));
            rows.add(row);
        }
        return Map.of("rows", rows, "slots", slots(village.getLevel()), "fee", config.contractChangeFeeUc(village.getLevel()),
                "manager", manager && village.isPartnered() && village.isHubDeployed() && village.canGenerateOrders(),
                "revision", revision);
    }
}
