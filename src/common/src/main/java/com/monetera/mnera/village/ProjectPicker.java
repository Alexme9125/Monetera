package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared screen state for the two order lists and the separate non-tradable selection screen. */
public final class ProjectPicker {
    /** Period and village direction are independent. PICK opens the non-tradable catalog. */
    public enum Filter {
        SEASONAL("projects.seasonal", 0, 16),
        LONG("projects.long", 16, 33),
        ALL("hub.filter.all", 35, 45),
        BUY("hub.filter.buy", 45, 63),
        SELL("hub.filter.sell", 63, 81),
        PICK("projects.pick", 83, 100);

        private final String key;
        private final int start;
        private final int end;

        Filter(String key, int start, int end) {
            this.key = "gui.mnera." + key;
            this.start = start;
            this.end = end;
        }

        /** Fixed translation key across order and candidate views. */
        public String label() { return key; }

        /** Each pair of neighboring controls shares a one-pixel seam within its group. */
        public Box box(Box bar) {
            int x = bar.w() * start / 100;
            return bar.col(x, bar.w() * end / 100 - x - (end == 100 ? 0 : 1));
        }
    }

    private Filter period = Filter.SEASONAL;
    private Filter direction = Filter.ALL;
    private boolean picking;
    private String revision = "";
    private List<Map<String, Object>> rows = List.of();
    private int slots;
    private long fee;
    private boolean manager;
    private int replacing = -1;
    private int confirming = -1;

    /** Discards in-progress confirmation on a change of village, week, price or permission. */
    public void sync(Map<String, Object> data) {
        String next = JsonLite.getString(data, "revision", "");
        long cost = JsonLite.getLong(data, "fee", 0);
        boolean allowed = JsonLite.getBoolean(data, "manager", false);
        if (!next.equals(revision) || fee != cost || manager != allowed) reset();
        revision = next;
        manager = allowed;
        fee = cost;
        slots = JsonLite.getInt(data, "slots", 0);
        List<Object> list = data == null ? null : JsonLite.asArray(data.get("rows"));
        rows = list == null ? List.of() : list.stream().map(JsonLite::asObject).filter(Objects::nonNull).toList();
    }

    /** Clears a partial selection without spending anything. */
    public void reset() {
        replacing = -1;
        confirming = -1;
    }

    /** Changes exactly one dimension and invalidates any unconfirmed signature or replacement. */
    public void select(Filter target) {
        if (!enabled(target)) return;
        reset();
        switch (target) {
            case SEASONAL, LONG -> {
                period = target;
                picking = false;
            }
            case PICK -> {
                picking = true;
                period = Filter.LONG;
                if (direction == Filter.ALL) direction = Filter.BUY;
            }
            case ALL, BUY, SELL -> direction = target;
        }
    }

    /** The two lists of candidates have separate quotas, so selection always has a side. */
    public void togglePicker() {
        select(picking ? Filter.LONG : Filter.PICK);
    }

    /** True when showing candidates instead of executable orders. */
    public boolean picking() { return picking; }

    /** The village pays for these items. */
    public boolean buying() { return direction == Filter.BUY; }

    /** The catalog cannot mix the two independent signing quotas. */
    public boolean enabled(Filter filter) { return !picking || filter != Filter.ALL; }

    /** Both dimensions stay highlighted while the player browses the list. */
    public boolean selected(Filter filter) {
        return direction == filter || (picking ? filter == Filter.PICK : filter == period);
    }

    /** Explanation for the currently hovered control. */
    public String tooltip(Filter filter) {
        if (!enabled(filter)) return "gui.mnera.projects.separate";
        return filter.label() + ".tip";
    }

    /** Signed goods already covered by a rotating order do not become tradable until next week. */
    public int deferred() {
        if (!selected(Filter.LONG)) return 0;
        int n = 0;
        for (var row : rows) {
            if (JsonLite.getBoolean(row, "deferred", false)
                    && (direction == Filter.ALL || buying() == OrderSide.VILLAGE_BUYS.name().equals(row.get("side")))) n++;
        }
        return n;
    }

    /** Distinguishes a missing contract from a temporarily empty rotating list. */
    public String emptyKey() {
        if (picking) return "gui.mnera.projects.no_offers";
        if (deferred() > 0) return "gui.mnera.projects.waiting";
        return period == Filter.LONG ? "gui.mnera.projects.no_contracts" : "gui.mnera.projects.no_seasonal";
    }

    /** The seasonal price bonus is independent of the contract ID. */
    public boolean visible(String id, boolean villageBuys) {
        return !picking && VillageProjects.isLongTerm(id) == (period == Filter.LONG)
                && (direction == Filter.ALL || buying() == villageBuys);
    }

    /** Filters snapshot rows without reordering them or changing server-side offer indices. */
    public List<Map<String, Object>> orders(List<Object> raw) {
        if (picking) return rows(buying());
        if (raw == null) return List.of();
        return raw.stream().map(JsonLite::asObject).filter(Objects::nonNull)
                .filter(o -> visible(JsonLite.getString(o, "id", ""), OrderSide.VILLAGE_BUYS.name().equals(o.get("side"))))
                .toList();
    }

    /** @return candidate rows filtered by the direction shown on screen */
    public List<Map<String, Object>> rows(boolean buying) {
        String side = (buying ? OrderSide.VILLAGE_BUYS : OrderSide.VILLAGE_SELLS).name();
        return rows.stream().filter(row -> side.equals(row.get("side"))).toList();
    }

    private int index(String id) {
        for (int i = 0; i < rows.size(); ++i) {
            if (id.equals(rows.get(i).get("id"))) return i;
        }
        return -1;
    }

    private int used(boolean buying) {
        return (int) rows(buying).stream().filter(r -> JsonLite.getBoolean(r, "signed", false)).count();
    }

    private boolean delayedStart() {
        return replacing < 0 && confirming >= 0 && confirming < rows.size()
                && JsonLite.getBoolean(rows.get(confirming), "startsNextWeek", false);
    }

    /** @return translation key for the slot counter, overlap warning or paid replacement prompt */
    public String hintKey() {
        if (delayedStart()) return "gui.mnera.projects.overlap";
        return "gui.mnera.projects." + (replacing < 0 ? "slots" : "fee");
    }

    /** @return formatting values for the current prompt */
    public Object[] hintArgs(boolean buying) {
        if (delayedStart()) return new Object[0];
        return replacing < 0 ? new Object[]{used(buying), slots} : new Object[]{fee};
    }

    private String action(String id) {
        int i = index(id);
        if (i < 0) return "locked";
        Map<String, Object> row = rows.get(i);
        boolean signed = JsonLite.getBoolean(row, "signed", false);
        if (JsonLite.getBoolean(row, "pending", false)) return signed ? "leaving" : "incoming";
        if (JsonLite.getBoolean(row, "deferred", false)) return "next";
        if (!manager) return signed ? "chosen" : "locked";
        if (replacing == i) return "cancel";
        if (signed) return "replace";
        if (replacing < 0 && used(OrderSide.VILLAGE_BUYS.name().equals(row.get("side"))) >= slots) return "full";
        if (confirming == i) return replacing < 0 ? "confirm" : "pay";
        return replacing < 0 ? "sign" : "instead";
    }

    /** @return localized button key for an offer */
    public String buttonKey(String id) { return "gui.mnera.projects." + action(id); }

    /** @return true if this row may start, cancel or confirm a selection */
    public boolean enabled(String id) {
        return switch (action(id)) {
            case "locked", "chosen", "next", "full", "leaving", "incoming" -> false;
            default -> true;
        };
    }

    /** Returns a revision-checked server request only on explicit second click. */
    public String click(String id) {
        if (!enabled(id)) return null;
        int i = index(id);
        if (i == replacing) {
            reset();
        } else if (JsonLite.getBoolean(rows.get(i), "signed", false)) {
            replacing = i;
            confirming = -1;
        } else if (confirming != i) {
            confirming = i;
        } else {
            String request = revision + "/" + fee + "/" + i + "/" + replacing;
            reset();
            return request;
        }
        return null;
    }
}
