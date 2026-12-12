package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared screen state for the two order lists and the separate non-tradable selection screen. */
public final class ProjectPicker {
    private boolean longTerm;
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

    /** Toggles the two trading lists. */
    public void switchGroup() {
        longTerm = !longTerm;
        picking = false;
        reset();
    }

    /** Enters selection or returns to the signed orders. */
    public void togglePicker() {
        picking = !picking;
        longTerm = true;
        reset();
    }

    /** @return true when showing offers instead of executable orders */
    public boolean picking() { return picking; }

    /** @return true for a trade in the visible group */
    public boolean visible(String id) { return !picking && VillageProjects.isLongTerm(id) == longTerm; }

    /** @return translation key for the selected group */
    public String groupKey() {
        return longTerm ? "gui.mnera.projects.long" : "gui.mnera.projects.seasonal";
    }

    /** @return translation key for the selection button */
    public String pickerKey() {
        return picking ? "gui.mnera.projects.back" : "gui.mnera.projects.pick";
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
