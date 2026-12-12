package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Local, one-shot bank settlement draft. Nothing is purchased when the screen closes or refreshes. */
public final class BasketPanel {
    private static final String KEY = "gui.mnera.basket.";
    private static final int GOLD = 0xFFFFD377, BLUE = 0xFFADD6ED, INK = 0xFF102334;
    private static final int GREEN = 0xFF85F4B3, RED = 0xFFFF9D81, WHITE = 0xFFE6F4FF;
    private static final int MAX_PURCHASES = 16;

    /** A live order, always expressed from the player's point of view. */
    public record Entry(String id, boolean delivery, String item, String enchant, int left, long price,
                        String optionalTag) {
        /** Orders without interchangeable inputs need no tag. */
        public Entry(String id, boolean delivery, String item, String enchant, int left, long price) {
            this(id, delivery, item, enchant, left, price, "");
        }
        public Entry {
            optionalTag = delivery && optionalTag != null ? optionalTag : "";
        }
    }

    private enum Control { DELIVER, BUY, BACK, PREV, NEXT, CHECK, MINUS, MAX, PLUS, SUBMIT }
    private record Hit(int x, int y, int w, int h, Control action, String id) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private final boolean remote;
    private int x, y, width, height, rows;
    private final int step;
    private boolean adapted;
    private final Map<String, Entry> orders = new LinkedHashMap<>();
    private final Map<String, Integer> purchases = new LinkedHashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private boolean open, buying, review;
    private String village = "", delivery = "", warning = "";
    private int page, quantity;
    private long funds, bank;
    private boolean powered;
    private List<String> tooltip = List.of();

    /** Selects the compact terminal layout or the full-width hub layout. */
    public BasketPanel(boolean remote) {
        this.remote = remote;
        x = remote ? 78 : 11;
        y = remote ? 57 : 51;
        width = remote ? 160 : 309;
        rows = remote ? 4 : 3;
        height = remote ? 142 : 95;
        step = remote ? 22 : 19;
    }

    /** Opens a new, empty draft. */
    public void open() {
        clear();
        open = true;
    }

    /** Clears selections on exit, including on a successful submit. */
    public void close() {
        clear();
        open = false;
    }

    /** Whether the two-sided order editor is visible. */
    public boolean active() { return open; }

    /** Returns true inside the editor, keeping ordinary order actions separate. */
    public boolean contains(double px, double py) {
        return open && px >= x && px < x + width && py >= y && py < y + height;
    }

    private void clear() {
        warning = delivery = "";
        tooltip = List.of();
        quantity = page = 0;
        buying = review = false;
        purchases.clear();
        hits.clear();
    }

    /** Synchronizes a NeoForge village snapshot. Previews are never included in the orders list. */
    public void sync(Map<String, Object> data, boolean power) {
        List<Entry> current = new ArrayList<>();
        List<Object> raw = data == null ? null : JsonLite.asArray(data.get("orders"));
        if (raw != null) for (Object value : raw) {
            var row = JsonLite.asObject(value);
            if (row == null) continue;
            current.add(new Entry(JsonLite.getString(row, "id", ""),
                    "VILLAGE_BUYS".equals(row.get("side")), JsonLite.getString(row, "itemId", ""),
                    JsonLite.getString(row, "enchantSpec", ""), JsonLite.getInt(row, "totalQty", 0)
                    - JsonLite.getInt(row, "fulfilledQty", 0), JsonLite.getLong(row, "unitPrice", 0),
                    JsonLite.getString(row, "optionalTag", "")));
        }
        sync(JsonLite.getString(data, "villageId", ""), current, JsonLite.getLong(data, "villageBalance", 0),
                JsonLite.getLong(data, "playerBankBalance", 0), power);
    }

    /** Invalidates stale selections instead of silently changing quantities, items or prices. */
    public void sync(String villageId, List<Entry> current, long funds, long bank, boolean power) {
        if (!this.village.equals(villageId)) clear();
        this.village = villageId;
        this.funds = funds;
        this.bank = bank;
        this.powered = power;
        Map<String, Entry> next = new LinkedHashMap<>();
        for (Entry e : current) {
            if (!e.id().isBlank() && e.left() > 0 && e.price() > 0) next.put(e.id(), e);
        }
        for (Entry old : orders.values()) {
            if (count(old) == 0) continue;
            Entry fresh = next.get(old.id());
            if (fresh == null || old.delivery() != fresh.delivery() || fresh.price() != old.price()
                    || !old.item().equals(fresh.item()) || !old.enchant().equals(fresh.enchant())
                    || !old.optionalTag().equals(fresh.optionalTag()) || fresh.left() < count(old)) {
                clear();
                warning = "changed";
                break;
            }
        }
        orders.clear();
        orders.putAll(next);
    }

    private int count(Entry e) {
        return e.delivery() ? (delivery.equals(e.id()) ? quantity : 0) : purchases.getOrDefault(e.id(), 0);
    }

    private void select(Entry e, long amount) {
        int n = (int) Math.max(0L, Math.min(e.left(), amount));
        if (e.delivery()) {
            delivery = n == 0 ? "" : e.id();
            quantity = n;
        } else if (n == 0) {
            purchases.remove(e.id());
        } else if (purchases.size() < MAX_PURCHASES || purchases.containsKey(e.id())) {
            purchases.put(e.id(), n);
        } else {
            warning = "limit";
        }
    }

    private record Quote(long proceeds, long cost, String issue, String request) {
        long net() { return proceeds - cost; }
        boolean valid() { return issue.isEmpty(); }
    }

    private Quote quote() {
        long proceeds = 0, cost = 0;
        Map<String, Long> prices = new LinkedHashMap<>();
        try {
            for (Entry e : orders.values()) {
                if (count(e) == 0) continue;
                long subtotal = Math.multiplyExact(e.price(), (long) count(e));
                if (e.delivery()) proceeds = subtotal;
                else cost = Math.addExact(cost, subtotal);
                prices.put(e.id(), e.price());
            }
        } catch (ArithmeticException ex) {
            return new Quote(0, 0, "large", "");
        }
        long net = proceeds - cost;
        String issue = delivery.isEmpty() ? "need_delivery" : purchases.isEmpty() ? "need_orders"
                : net > funds ? "village_short" : -net > bank ? "bank_short"
                : net > Long.MAX_VALUE - bank || cost > Long.MAX_VALUE - funds ? "large"
                : remote && !powered ? "power" : "";
        String request = issue.isEmpty() ? JsonLite.toJson(Map.of("village", village, "deliver", delivery,
                "qty", quantity, "buy", purchases, "prices", prices, "net", net)) : "";
        if (request.length() > 4096) issue = "large";
        return new Quote(proceeds, cost, issue, request);
    }

    /** Only a second click on the review screen returns a complete settlement request. */
    public String click(double px, double py, boolean shift) {
        if (!open) return null;
        for (Hit target : hits) {
            if (!target.contains(px, py)) continue;
            warning = "";
            switch (target.action()) {
                case DELIVER, BUY -> {
                    buying = target.action() == Control.BUY;
                    review = false;
                    page = 0;
                }
                case BACK -> close();
                case PREV -> page = Math.max(0, page - 1);
                case NEXT -> page++;
                case SUBMIT -> {
                    Quote q = quote();
                    if (!q.valid()) return null;
                    if (review) {
                        String request = q.request();
                        close();
                        return request;
                    }
                    review = true;
                    page = 0;
                }
                default -> {
                    Entry e = orders.get(target.id());
                    if (e == null || review) return null;
                    if (adapted && split()) buying = !e.delivery();
                    int old = count(e);
                    int delta = shift ? 16 : 1;
                    long n = switch (target.action()) {
                        case CHECK -> old == 0 ? 1 : 0;
                        case MAX -> old == e.left() ? 1 : e.left();
                        case PLUS -> (long) old + delta;
                        case MINUS -> old - delta;
                        default -> old;
                    };
                    select(e, n);
                }
            }
            hits.clear();
            return null;
        }
        return null;
    }

    private void button(IndustryPanel.Display d, int bx, int by, int w, int h, String label, Control action,
                        String id, boolean active, boolean selected, int mx, int my) {
        Hit hit = new Hit(bx, by, w, h, action, id);
        if (active) hits.add(hit);
        boolean hover = active && hit.contains(mx, my);
        d.rect(bx, by, w, h, hover ? GOLD : selected ? 0xFF5FC89F : 0xFF35536A);
        d.rect(bx + 1, by + 1, w - 2, h - 2, selected ? 0xFF15503F : active ? 0xFF19374D : INK);
        int pad = adapted ? Math.max(3, (w - label.length() * 7) / 2) : 3;
        d.text(label, bx + pad, by + (adapted ? (h - 8) / 2 : 3), w - pad - 2,
                adapted ? 1F : remote ? 0.61F : 0.70F, active ? WHITE : 0xFF7494A5);
    }

    /** Draws the order chooser and a read-only, paginated confirmation view. */
    public void draw(IndustryPanel.Display d, int mx, int my) {
        if (!open) return;
        hits.clear();
        tooltip = List.of();
        if (adapted) {
            drawAdapted(d, mx, my);
            return;
        }
        List<Entry> visible = orders.values().stream()
                .filter(e -> review ? count(e) > 0 : e.delivery() != buying).toList();
        int pages = Math.max(1, (visible.size() + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        int w = remote ? 39 : 78, h = remote ? 12 : 14;
        button(d, x, y, w, h, d.translate(KEY + "deliver", quantity == 0 ? 0 : 1),
                Control.DELIVER, "", true, !review && !buying, mx, my);
        button(d, x + w + 2, y, w, h, d.translate(KEY + "buy", purchases.size()),
                Control.BUY, "", true, !review && buying, mx, my);
        int nav = x + width - (remote ? 52 : 76);
        button(d, x + 2 * w + 4, y, nav - x - 2 * w - 6, h, d.translate(KEY + "exit"),
                Control.BACK, "", true, false, mx, my);
        int arrow = remote ? 13 : 18;
        button(d, nav, y, arrow, h, "<", Control.PREV, "", page > 0, false, mx, my);
        d.text((page + 1) + "/" + pages, nav + arrow + 3, y + 3, x + width - nav - 2 * arrow - 4, 0.64F, BLUE);
        button(d, x + width - arrow, y, arrow, h, ">", Control.NEXT, "", page + 1 < pages, false, mx, my);
        int rowTop = y + h + 2;
        if (visible.isEmpty()) d.text(d.translate(KEY + "empty"), x + 6, rowTop + 8, width - 12, 0.7F, BLUE);
        for (int i = 0; i < rows && page * rows + i < visible.size(); i++) {
            Entry e = visible.get(page * rows + i);
            drawRow(d, e, rowTop + i * step, mx, my);
        }
        Quote q = quote();
        int foot = rowTop + rows * step;
        int actionWidth = remote ? 58 : 80;
        int contentWidth = width - actionWidth - 6;
        String net = q.net() == 0 ? d.translate(KEY + "even")
                : d.translate(KEY + (q.net() > 0 ? "receive" : "pay"), Math.abs(q.net()));
        String reason = warning.isEmpty() ? q.issue() : warning;
        String totals = d.translate(KEY + "totals", q.proceeds(), q.cost());
        if (remote) {
            d.text(totals, x + 2, foot + 1, width - 4, 0.64F, BLUE);
            d.text(net, x + 2, foot + 11, contentWidth, 0.70F, GOLD);
            d.text(d.translate(KEY + "bank"), x + 2, foot + 30, width - 4, 0.58F, BLUE);
        } else {
            d.text(net, x + 2, foot + 2, 94, 0.72F, GOLD);
            d.text(totals, x + 98, foot + 2, contentWidth - 96, 0.66F, BLUE);
            d.text(d.translate(KEY + "bank"), x + 111, foot + 12, contentWidth - 109, 0.59F, BLUE);
        }
        String note = !reason.isEmpty() ? reason : review ? "review" : "controls";
        d.text(d.translate(KEY + note), x + 2, foot + (remote ? 21 : 12), remote ? contentWidth : 106, 0.60F,
                !reason.isEmpty() && !reason.startsWith("need") ? RED : BLUE);
        button(d, x + width - actionWidth, foot + (remote ? 10 : 1), actionWidth, 18,
                d.translate(KEY + (review ? "confirm" : "review")), Control.SUBMIT, "",
                q.valid(), q.valid(), mx, my);
    }

    private void drawRow(IndustryPanel.Display d, Entry e, int top, int mx, int my) {
        int qty = count(e), limit = e.left();
        int controls = x + width - (remote ? 61 : 86);
        int signWidth = remote ? 14 : 17;
        int buttonY = top + (remote ? 4 : 2);
        d.rect(x, top, width, step - 1, qty > 0 ? 0xFF113C35 : INK);
        int mark = x + 3;
        int center = top + (step - 1) / 2;
        if (review) {
            d.text(e.delivery() ? "+" : "-", mark, center - 3, 10, 0.82F, e.delivery() ? GREEN : GOLD);
        } else {
            hits.add(new Hit(x, top, controls - x, step - 1, Control.CHECK, e.id()));
            d.rect(mark, center - 5, 10, 10, qty > 0 ? GREEN : BLUE);
            d.rect(mark + 1, center - 4, 8, 8, INK);
            if (qty > 0) {
                d.rect(mark + 2, center, 2, 2, GREEN);
                d.rect(mark + 4, center + 1, 2, 2, GREEN);
                d.rect(mark + 6, center - 2, 2, 4, GREEN);
            }
        }
        icon(d, e, x + 15, center - 8, mx, my);
        String name = name(d, e);
        String info = d.translate(KEY + "price", e.price(), limit);
        if (remote) {
            d.text(name, x + 33, top + 2, controls - x - 35, 0.67F, WHITE);
            d.text(info, x + 33, top + 11, controls - x - 35, 0.57F, BLUE);
        } else {
            d.text(name, x + 35, center - 3, 94, 0.73F, WHITE);
            d.text(info, x + 132, center - 3, controls - x - 135, 0.65F, BLUE);
        }
        if (review) {
            String amount = "×" + qty + "  " + (e.delivery() ? "+" : "−") + e.price() * qty + " UC";
            d.text(amount, controls, center - 3, width - controls + x - 2, 0.7F, e.delivery() ? GREEN : GOLD);
            return;
        }
        button(d, controls, buttonY, signWidth, 14, "−", Control.MINUS, e.id(), qty > 0, false, mx, my);
        button(d, controls + signWidth + 1, buttonY, x + width - controls - 2 * signWidth - 2, 14,
                Integer.toString(qty), Control.MAX, e.id(), true, qty > 0, mx, my);
        button(d, x + width - signWidth, buttonY, signWidth, 14, "+",
                Control.PLUS, e.id(), qty < limit, false, mx, my);
    }

    /** Fits the draft to a screen's current content area without discarding its selections. */
    public void layout(int x, int y, int width, int height) {
        if (this.x == x && this.y == y && this.width == width && this.height == height) return;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        adapted = true;
        rows = Math.max(height >= 90 ? 2 : 1, Math.min(10, listHeight() / 25));
        page = 0;
        hits.clear();
    }

    // Read-only rows need less space than quantity controls. Keep the full receipt visible on
    // 427×240 GUI displays when the draft has one delivery and two purchases.
    private boolean split() { return width >= (review ? 380 : 448); }
    private int head() { return height >= 200 ? 24 : height < 100 ? 15 : 18; }
    private int foot() { return height >= 200 ? 50 : height < 100 ? 30 : 34; }
    private int listHeight() { return height - head() - foot() - 5; }

    /** Changes page within the current list. Positive values advance. */
    public void scroll(int delta) {
        if (open) {
            page = Math.max(0, Math.min(orders.size(), page + delta));
            hits.clear();
        }
    }

    /** Returns the center of an active control in panel coordinates, or null if not visible. */
    public int[] actionPoint(String action, int row) {
        Control control = switch (action) {
            case "confirm" -> Control.SUBMIT;
            case "check" -> Control.CHECK;
            case "plus" -> Control.PLUS;
            case "minus" -> Control.MINUS;
            case "buy" -> Control.BUY;
            case "deliver" -> Control.DELIVER;
            case "max" -> Control.MAX;
            case "exit" -> Control.BACK;
            default -> null;
        };
        int index = -1;
        for (Hit hit : hits) {
            if (!hit.id().isEmpty()) {
                Entry e = orders.get(hit.id());
                if (e == null || e.delivery() == buying) continue;
                if (hit.action() == Control.CHECK) index++;
                if (index != row) continue;
            }
            if (hit.action() != control) continue;
            return new int[]{hit.x() + hit.w() / 2, hit.y() + hit.h() / 2};
        }
        return null;
    }

    private void drawAdapted(IndustryPanel.Display d, int mx, int my) {
        List<Entry> deliveries = new ArrayList<>(), buys = new ArrayList<>();
        for (var e : orders.values()) {
            if (!review || count(e) > 0) (e.delivery() ? deliveries : buys).add(e);
        }
        List<Entry> visible = buying ? buys : deliveries;
        if (review && !split()) {
            visible = new ArrayList<>(deliveries);
            visible.addAll(buys);
        }
        int count = split() ? Math.max(deliveries.size(), buys.size()) : visible.size();
        int pages = Math.max(1, (count + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        int arrow = head() - 2;
        int nav = x + width - arrow * 2 - (width < 350 ? 33 : 53);
        int w = (nav - x - 9) / 3;
        button(d, x, y, w, arrow, d.translate(KEY + "deliver", quantity > 0 ? 1 : 0),
                Control.DELIVER, "", true, !review && !buying, mx, my);
        button(d, x + w + 3, y, w, arrow, d.translate(KEY + "buy", purchases.size()),
                Control.BUY, "", true, !review && buying, mx, my);
        button(d, x + 2 * (w + 3), y, w, arrow, d.translate(KEY + "exit"),
                Control.BACK, "", true, false, mx, my);
        button(d, nav, y, arrow, arrow, "<", Control.PREV, "", page > 0, false, mx, my);
        d.text((page + 1) + "/" + pages, nav + arrow + 5, y + (arrow - 8) / 2,
                x + width - nav - arrow * 2 - 7, 1F, BLUE);
        button(d, x + width - arrow, y, arrow, arrow, ">", Control.NEXT, "",
                page + 1 < pages, false, mx, my);
        if (split()) {
            int column = (width - 6) / 2;
            drawColumn(d, deliveries, x, column, true, mx, my);
            drawColumn(d, buys, x + column + 6, width - column - 6, false, mx, my);
        } else {
            drawColumn(d, visible, x, width, !buying, mx, my);
        }

        Quote q = quote();
        if (review && q.valid() && split() && rows >= 4 && count <= rows - 2) {
            int w1 = (width - 6) / 2;
            int top = y + head() + listHeight() - 47;
            drawBalance(d, x, top, w1, "gui.mnera.hub.bank_short", bank, bank + q.net());
            drawBalance(d, x + w1 + 6, top, width - w1 - 6, "gui.mnera.hub.wide.goal_funds", funds, funds - q.net());
        }
        int bottom = y + height - foot();
        int submit = width < 350 ? 74 : 110;
        int space = width - submit - 12;
        String net = q.net() == 0 ? d.translate(KEY + "even")
                : d.translate(KEY + (q.net() > 0 ? "receive" : "pay"), Math.abs(q.net()));
        String reason = warning.isEmpty() ? q.issue() : warning;
        String note = !reason.isEmpty() ? reason : review ? "review" : "controls";
        d.rect(x, bottom, width, foot(), 0xFF0C1F2E);
        d.rect(x, bottom, width, 1, 0xFF2D637C);
        int line = (foot() - 3) / 3;
        int first = bottom + (line - 8) / 2 + 2;
        int netW = Math.min(148, space * 42 / 100);
        d.text(net, x + 4, first, netW, 1F, q.net() >= 0 ? GREEN : GOLD);
        d.text(d.translate(KEY + "totals", q.proceeds(), q.cost()), x + 8 + netW, first,
                space - netW - 4, 1F, WHITE);
        d.text(d.translate(KEY + note), x + 4, first + line, space, 1F,
                !reason.isEmpty() && !reason.startsWith("need") ? RED : GOLD);
        d.text(d.translate(KEY + "bank"), x + 4, first + line * 2, space, 0.92F, BLUE);
        int h = Math.min(26, foot() - 8);
        button(d, x + width - submit - 4, bottom + (foot() - h) / 2, submit, h,
                d.translate(KEY + (review ? "confirm" : "review")), Control.SUBMIT, "",
                q.valid(), q.valid(), mx, my);
    }

    private static void drawBalance(IndustryPanel.Display d, int left, int top, int w, String key, long before, long after) {
        int tint = after > before ? GREEN : after < before ? GOLD : BLUE;
        d.rect(left + 1, top, w - 2, 45, 0xFF112A3C);
        d.rect(left + 1, top, 2, 45, tint);
        d.text(d.translate(key), left + 10, top + 7, w - 18, 1F, BLUE);
        d.text(before + " UC  →  " + after + " UC", left + 10, top + 24, w - 18, 1F, tint);
    }

    private void drawColumn(IndustryPanel.Display d, List<Entry> entries, int left, int size, boolean deliverySide,
                            int mx, int my) {
        int top = y + head(), body = listHeight();
        d.rect(left, top, size, body + 2, 0xFF0A1620);
        int lineColor = deliverySide ? GREEN : GOLD;
        d.rect(left, top, size, 1, lineColor);
        int start = split() && entries.size() <= rows ? 0 : page * rows;
        boolean roomy = split() && rows >= 4 && entries.size() <= Math.max(2, rows / 2);
        int stride = roomy ? Math.min(46, (body - (review ? 48 : 0)) / Math.max(1, entries.size())) : 0;
        if (start >= entries.size()) {
            d.text(d.translate(KEY + "empty"), left + 10, top + body / 2 - 4, size - 20, 1F, BLUE);
            return;
        }
        for (int i = 0; i < rows && start + i < entries.size(); i++) {
            Entry e = entries.get(start + i);
            int n = count(e);
            int ry = top + 2 + (roomy ? i * stride : i * body / rows);
            int h = roomy ? stride - 2 : (i + 1) * body / rows - i * body / rows - 1;
            int mid = ry + h / 2;
            int controls = left + size - (review ? Math.min(135, size * 2 / 5) : size >= 270 ? 92 : 76);
            int wid = controls - left - 38;
            Hit toggle = new Hit(left, ry, controls - left, h, Control.CHECK, e.id());
            d.rect(left, ry, size, h, n > 0 ? 0xFF113C35 :
                    toggle.contains(mx, my) ? 0xFF1A384C : INK);
            if (!review) {
                hits.add(toggle);
                d.rect(left + 4, mid - 5, 10, 10, n > 0 ? GREEN : BLUE);
                d.rect(left + 5, mid - 4, 8, 8, INK);
                if (n > 0) {
                    d.rect(left + 6, mid, 2, 2, GREEN);
                    d.rect(left + 8, mid + 1, 2, 2, GREEN);
                    d.rect(left + 10, mid - 2, 2, 4, GREEN);
                }
            } else {
                d.text(e.delivery() ? "+" : "-", left + 4, mid - 4, 10, 1F, e.delivery() ? GREEN : GOLD);
            }
            icon(d, e, left + 16, mid - 8, mx, my);
            d.text(name(d, e), left + 35, mid - (h >= 34 ? 12 : 10), wid, 1F, WHITE);
            d.text(d.translate(KEY + "price", e.price(), e.left()), left + 35, mid + (h >= 34 ? 4 : 1), wid, 1F, BLUE);
            if (review) {
                String amount = "×" + n + "   " + (e.delivery() ? "+" : "−") + e.price() * n + " UC";
                d.text(amount, controls, mid - 4, size + left - controls - 3, 1F, e.delivery() ? GREEN : GOLD);
                continue;
            }
            int sign = size >= 270 ? 21 : 17;
            int cy = mid - 9;
            button(d, controls, cy, sign, 18, "−", Control.MINUS, e.id(), n > 0, false, mx, my);
            button(d, controls + sign + 2, cy, left + size - controls - sign * 2 - 7, 18,
                    Integer.toString(n), Control.MAX, e.id(), true, n > 0, mx, my);
            button(d, left + size - sign - 3, cy, sign, 18, "+", Control.PLUS, e.id(),
                    n < e.left(), false, mx, my);
        }
    }

    /** Accepted variants for the hovered delivery icon, including on the confirmation page. */
    public List<String> tooltip() {
        return tooltip;
    }

    private void icon(IndustryPanel.Display d, Entry e, int x, int y, int mx, int my) {
        d.item(e.item(), x, y);
        if (!e.optionalTag().isBlank() && mx >= x && mx < x + 16 && my >= y && my < y + 16) {
            tooltip = List.of(name(d, e), d.translate("gui.mnera.order.tooltip.accepts_tag", e.optionalTag()));
        }
    }

    private static String name(IndustryPanel.Display d, Entry e) {
        if (!e.enchant().isBlank()) {
            String[] parts = e.enchant().split(":", 3);
            if (parts.length == 3) return d.translate("enchantment." + parts[0] + "." + parts[1]) + " " + parts[2];
        }
        return d.itemName(e.item());
    }
}
