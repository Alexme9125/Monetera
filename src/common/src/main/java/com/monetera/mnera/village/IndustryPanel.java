package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import java.util.Map;

/** Local draft for the recurring payroll authorization. Only the server controls paid batches. */
public final class IndustryPanel {
    /** Manager actions available on both the hub and the remote terminal. */
    public enum Action { MINUS, PLUS, SWITCH, STOP, APPLY, RESERVE }

    /** Coordinates relative to the parent screen. */
    public record Bounds(int x, int y, int w, int h) {}

    /** Loader-independent drawing operations for one production view. */
    public interface Display {
        void rect(int x, int y, int width, int height, int color);
        void text(String value, int x, int y, int width, float scale, int color);
        String translate(String key, Object... args);
        String itemName(String id);
        void item(String id, int x, int y);
    }

    private static final String KEY = "gui.mnera.industry.";
    private static final int GOLD = 0xFFFFD377;
    private static final int ICE = 0xFFE1F0FF;
    private static final int BLUE = 0xFF9FC7DC;
    private static final int GREEN = 0xFF79E4AE;
    private Map<String, Object> view = Map.of();
    private String revision = "";
    private int workers;
    private boolean manufacturing;
    private Action confirming;
    private boolean editingReserve;
    private String reserveText = "";
    private Bounds area;
    private boolean terminal;

    /** Reflows the industry page inside a logical-pixel viewport. Items remain 16 pixels. */
    public void layout(boolean remote, int x, int y, int width, int height) {
        terminal = remote;
        area = new Bounds(x, y, width, height);
    }

    private int leftWidth() { return (area.w() - 5) * 48 / 100; }
    private int buttonHeight() { return Math.max(14, Math.min(22, 14 + (area.h() - 74) / 12)); }

    /** Returns a control's current hit box, sharing geometry with the drawn panel. */
    public Bounds bounds(Action action) {
        if (area == null) return bounds(action, terminal);
        int x = area.x(), y = area.y(), w = leftWidth(), h = area.h();
        int bh = buttonHeight(), half = (w - 4) / 2;
        int side = Math.min(30, w / 8);
        int workY = y + 19 + (h - 74) / 4;
        int reserveW = Math.min(72, w / 3);
        int switchW = Math.min(88, w * 41 / 100);
        return switch (action) {
            case SWITCH -> new Bounds(x + w - 4 - switchW, y + 2 + (h - 74) / 15, switchW, bh);
            case MINUS -> new Bounds(x + 5, workY, side, bh);
            case PLUS -> new Bounds(x + w - side - 5, workY, side, bh);
            case RESERVE -> new Bounds(x + w - reserveW - 4, y + 34 + (h - 74) / 2, reserveW, bh - 3);
            case STOP -> new Bounds(x, y + h - bh, half, bh);
            case APPLY -> new Bounds(x + half + 4, y + h - bh, w - half - 4, bh);
        };
    }

    /** Returns the current account editor location. */
    public Bounds reserveBounds() {
        if (area == null) return reserveBounds(terminal);
        Bounds row = bounds(Action.PLUS);
        return new Bounds(area.x() + 6, row.y(), leftWidth() - 12, row.h());
    }

    /** Positions of the interactive widgets inside the growth tab. */
    public static Bounds bounds(Action action, boolean remote) {
        if (remote) {
            return switch (action) {
                case MINUS -> new Bounds(82, 90, 16, 13);
                case PLUS -> new Bounds(218, 90, 16, 13);
                case SWITCH -> new Bounds(175, 73, 59, 13);
                case STOP -> new Bounds(78, 178, 74, 15);
                case APPLY -> new Bounds(154, 178, 84, 15);
                case RESERVE -> new Bounds(187, 104, 47, 10);
            };
        }
        return switch (action) {
            case MINUS -> new Bounds(15, 88, 17, 14);
            case PLUS -> new Bounds(136, 88, 17, 14);
            case SWITCH -> new Bounds(93, 70, 60, 14);
            case STOP -> new Bounds(11, 130, 69, 15);
            case APPLY -> new Bounds(83, 130, 74, 15);
            case RESERVE -> new Bounds(107, 104, 46, 11);
        };
    }

    /** The numeric field occupies the worker selector only while editing the account floor. */
    public static Bounds reserveBounds(boolean remote) {
        return remote ? new Bounds(84, 90, 148, 14) : new Bounds(17, 88, 134, 14);
    }

    private long amount(String key) { return JsonLite.getLong(view, key, 0L); }
    private int number(String key) { return JsonLite.getInt(view, key, 0); }
    private boolean flag(String key) { return JsonLite.getBoolean(view, key, false); }
    private String value(String key) { return JsonLite.getString(view, key, ""); }

    /** Invalidates an unfinished confirmation on a new village, payment, permission or worker count. */
    public void sync(Map<String, Object> projects) {
        Map<String, Object> next = projects == null ? null : JsonLite.asObject(projects.get("industry"));
        if (next == null) next = Map.of();
        String token = JsonLite.getString(next, "revision", "");
        boolean changed = !token.equals(revision) || flag("manager") != JsonLite.getBoolean(next, "manager", false)
                || flag("canReserve") != JsonLite.getBoolean(next, "canReserve", false)
                || amount("reserveRevision") != JsonLite.getLong(next, "reserveRevision", 0L)
                || number("capacity") != JsonLite.getInt(next, "capacity", 0)
                || number("level") != JsonLite.getInt(next, "level", 0);
        revision = token;
        view = next;
        if (changed) reset();
    }

    /** Drops unconfirmed changes, never stopping an existing order. */
    public void reset() {
        editingReserve = false;
        reserveText = "";
        workers = number("workers");
        manufacturing = flag("manufacturing");
        confirming = null;
    }

    /** Whether to show the account editor in place of the next-shift form. */
    public boolean editingReserve() { return editingReserve; }

    /** Draft field value. Editing is local until a second click confirms the change. */
    public String reserveText() { return reserveText; }

    /** An edit invalidates any pending confirmation, even when the previous amount was valid. */
    public void setReserveText(String value) {
        if (editingReserve && !reserveText.equals(value)) {
            reserveText = value;
            confirming = null;
        }
    }

    private long draftReserve() {
        if (reserveText.isEmpty() || reserveText.length() > 19) return -1L;
        for (int i = 0; i < reserveText.length(); i++) {
            if (reserveText.charAt(i) < '0' || reserveText.charAt(i) > '9') return -1L;
        }
        try {
            return Long.parseLong(reserveText);
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    /** The account editor reuses the two footer buttons for back and save. */
    public boolean visible(Action a) {
        if (editingReserve) return a == Action.STOP || a == Action.APPLY;
        return a != Action.RESERVE || flag("canReserve");
    }

    /** @return whether the current viewer can use a particular control */
    public boolean enabled(Action a) {
        if (!visible(a) || revision.isBlank() || !flag("manager")) return false;
        if (editingReserve) return a == Action.STOP || draftReserve() >= 0L && draftReserve() != amount("reserve");
        return switch (a) {
            case RESERVE -> flag("canReserve");
            case MINUS -> workers > 0;
            case PLUS -> workers < number("capacity");
            case SWITCH -> number("level") >= 7;
            case STOP -> number("workers") > 0;
            case APPLY -> workers <= number("capacity")
                    && (workers != number("workers") || manufacturing != flag("manufacturing"));
        };
    }

    /** @return translation key for the current action state */
    public String buttonKey(Action a) {
        if (a == confirming) return KEY + (a == Action.STOP ? "stop_confirm" : "confirm");
        if (editingReserve && a == Action.STOP) return KEY + "reserve_back";
        if (editingReserve && a == Action.APPLY) return KEY + "reserve_save";
        return KEY + switch (a) {
            case RESERVE -> "reserve";
            case MINUS -> "minus";
            case PLUS -> "plus";
            case SWITCH -> number("level") < 7 ? "locked" : manufacturing ? "original" : "factory";
            case STOP -> "stop";
            case APPLY -> workers == 0 ? "save" : "hire";
        };
    }

    /** Returns a bounded request only on a second explicit confirmation. */
    public String click(Action a) {
        if (!enabled(a)) return null;
        if (a == Action.RESERVE) {
            reset();
            editingReserve = true;
            reserveText = Long.toString(amount("reserve"));
            return null;
        }
        if (editingReserve && a == Action.STOP) {
            reset();
            return null;
        }
        if (a == Action.APPLY || a == Action.STOP) {
            if (confirming != a) {
                confirming = a;
                return null;
            }
            if (editingReserve) {
                String request = revision + "/reserve/" + amount("reserveRevision") + "/" + draftReserve();
                reset();
                return request;
            }
            int count = a == Action.STOP ? 0 : workers;
            boolean factory = a == Action.STOP ? flag("manufacturing") : manufacturing;
            String request = revision + "/" + count + "/" + (factory ? 1 : 0) + "/"
                    + count * VillageIndustry.wage(factory);
            reset();
            return request;
        }
        confirming = null;
        switch (a) {
            case MINUS -> workers = Math.min(workers - 1, number("capacity"));
            case PLUS -> workers++;
            case SWITCH -> manufacturing = !manufacturing;
            default -> { }
        }
        return null;
    }

    /** Draws the wage editor and current paid batch in separate columns, or stacked on a narrow terminal. */
    public void draw(boolean remote, Display d) {
        if (revision.isBlank()) return;
        boolean legacy = area == null;
        terminal = remote;
        boolean stacked = legacy && remote;
        int x = legacy ? (remote ? 78 : 11) : area.x();
        int y = legacy ? (remote ? 71 : 68) : area.y();
        int w = legacy ? (remote ? 160 : 146) : leftWidth();
        int right = legacy ? (remote ? x : 160) : x + w + 5;
        int top = stacked ? 126 : y;
        int height = legacy ? (remote ? 49 : 77) : area.h();
        int rw = legacy ? 160 : area.w() - w - 5;
        int leftHeight = stacked ? 53 : bounds(Action.APPLY).y() - y - 2;
        boolean spacious = height >= 108;
        float scale = spacious ? 0.93F : 0.70F;
        float small = spacious ? 0.82F : 0.62F;
        d.rect(x, y, w, leftHeight, 0xFF0E2030);
        d.rect(x, y, 2, leftHeight, 0xFFD6A853);
        d.rect(right, top, rw, height, 0xFF0A1A27);
        d.rect(right, top, 2, height, 0xFF4A9EAD);
        int receiptY = top + height - (spacious ? 16 : stacked ? 9 : 10);
        d.text(d.translate(KEY + "weekly_receipts", amount("lastTax"), amount("lastExports"), amount("lastGrant")),
                right + 6, receiptY, rw - 12, stacked ? 0.57F : small, GOLD);
        int noteY = y + leftHeight - (spacious ? 16 : 9);
        Bounds row = bounds(Action.PLUS), reserve = bounds(Action.RESERVE);
        int priceY = reserve.y() + (reserve.h() - (spacious ? 9 : 7)) / 2;
        if (editingReserve) {
            long draft = draftReserve();
            long days = VillageLabor.renewalDays(amount("balance"), Math.max(0L, draft), amount("accountDaily"));
            String title = flag("company") ? "reserve_company" : "reserve_personal";
            d.text(d.translate(KEY + title), x + 6, y + (spacious ? 6 : 2), w - 11, scale, GOLD);
            d.text(d.translate(KEY + "reserve_shared"), x + 6, row.y() - (spacious ? 11 : 8), w - 11, small, BLUE);
            d.text(d.translate(KEY + "reserve_current", amount("reserve")), x + 6, priceY, w - 11, scale, ICE);
            d.text(d.translate(KEY + "reserve_rule"), x + 6, noteY, w - 11, small, BLUE);
            int line = top + (stacked ? 3 : spacious ? 10 : 6);
            int step = (receiptY - line) / 4;
            d.text(d.translate(KEY + "reserve_balance", amount("balance")), right + 6, line, rw - 12, scale, ICE);
            d.text(d.translate(KEY + "reserve_daily", amount("accountDaily")), right + 6, line + step, rw - 12, scale, ICE);
            String estimate = draft < 0 ? "reserve_invalid" : days < 0 ? "reserve_no_work" : "reserve_days";
            d.text(d.translate(KEY + estimate, days), right + 6, line + step * 2, rw - 12, scale,
                    draft < 0 || days == 0 ? 0xFFFFA47A : GREEN);
            d.text(d.translate(KEY + "reserve_resume"), right + 6, line + step * 3, rw - 12, small, BLUE);
            return;
        }

        String trait = d.translate(KEY + (manufacturing ? "manufacturing" : value("original")));
        Bounds toggle = bounds(Action.SWITCH);
        d.text(d.translate(KEY + "trait", trait), x + 6, toggle.y() + (toggle.h() - 7) / 2,
                toggle.x() - x - 9, scale, GOLD);
        d.text(d.translate(KEY + "workers", workers, number("capacity")), x + 11 + row.w(),
                row.y() + (row.h() - 7) / 2, w - 22 - row.w() * 2, scale, ICE);
        long wage = VillageIndustry.wage(manufacturing);
        boolean owner = flag("canReserve");
        long expected = Math.min(workers, number("capacity")) * wage;
        String cost = d.translate(KEY + (owner ? "daily_preview" : "cost"), wage, owner ? expected : workers * wage);
        d.text(cost, x + 6, priceY, owner ? reserve.x() - x - 8 : w - 11, scale, ICE);
        long projected = VillageLabor.addCost(amount("otherDaily"), expected);
        long days = VillageLabor.renewalDays(amount("balance"), amount("reserve"), projected);
        String billing = !flag("manager") ? "viewer"
                : confirming == Action.STOP || workers == 0 && flag("paid") ? "ending"
                : owner && days >= 0 ? (flag("company") ? "company_days" : "personal_days")
                : flag("company") ? "recurring_company" : "recurring_personal";
        d.text(d.translate(KEY + billing, days), x + 6, noteY, w - 11, small, BLUE);

        String state = value("status");
        String batch = flag("paid") ? value("batchTrait") : value("trait");
        int color = switch (state) {
            case "working", "produced" -> GREEN;
            case "idle" -> BLUE;
            default -> 0xFFFFA47A;
        };
        int titleY = top + (stacked ? 2 : spacious ? 9 : 4);
        d.text(d.translate(KEY + "current", d.translate(KEY + batch), d.translate(KEY + "state." + state)),
                right + 6, titleY, rw - 12, scale, color);
        int iconY = top + (stacked ? 11 : spacious ? height / 4 : 14);
        if (flag("paid")) {
            String item = value("item");
            d.item(item, right + 6, iconY);
            d.text(d.itemName(item), right + 26, iconY, rw - 32, scale, ICE);
            int quantity = number("quantity"), delivered = number("delivered");
            d.text(d.translate(KEY + "delivered", delivered, quantity, number("batchCost")),
                    right + 26, iconY + (spacious ? 13 : stacked ? 8 : 9), rw - 32, small, BLUE);
            int bar = iconY + (stacked ? 16 : spacious ? 27 : 19);
            d.rect(right + 6, bar, rw - 12, spacious ? 5 : 3, 0xFF213E52);
            int fill = Math.min(rw - 12, (int) ((long) (rw - 12) * delivered / Math.max(1, quantity)));
            if (fill > 0) d.rect(right + 6, bar, fill, spacious ? 5 : 3, 0xFF4EDAAA);
            long hours = (JsonLite.getLong(view, "remaining", 0) + 999) / 1000;
            d.text(d.translate(KEY + (number("workers") > 0 ? "next" : "last"), number("batchWorkers"), hours),
                    right + 6, bar + (stacked ? 4 : spacious ? 10 : 6), rw - 12, small, ICE);
        } else {
            String icon = switch (batch) {
                case "mining" -> "minecraft:coal";
                case "agriculture" -> "minecraft:wheat";
                case "manufacturing" -> "minecraft:copper_ingot";
                default -> "minecraft:leather";
            };
            d.item(icon, right + 6, iconY);
            d.text(d.translate(KEY + "goods." + batch), right + 26, iconY + 3, rw - 32, scale, ICE);
            d.text(d.translate(KEY + "outbound"), right + 6, iconY + (spacious ? 30 : 19), rw - 12, small, BLUE);
        }
        if (!stacked) d.text(d.translate(KEY + (flag("paid") ? "settled" : "when_paid")),
                right + 6, receiptY - (spacious ? 16 : 11), rw - 12, small, GOLD);
    }
}
