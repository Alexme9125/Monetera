package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.village.IndustryPanel.Display;
import com.monetera.mnera.village.OrderBoard.Line;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A per-screen cart shared by the block and remote terminal. Only confirmed rows are sent. */
public final class BasketPanel {
    private static final String KEY = "gui.mnera.basket.";
    private static final int GOLD = 0xFFFFD377, BLUE = 0xFFADD6ED, INK = 0xFF102334;
    private static final int GREEN = 0xFF85F4B3, RED = 0xFFFF9D81, WHITE = 0xFFE6F4FF;
    private enum Control { CHECK, MINUS, MAX, PLUS, REMOVE, ALL, CLEAR, EXIT, EDIT, PREV, NEXT, CONFIRM }
    private record Hit(Box box, Control action, String id, int row) {}
    private record Quote(long proceeds, long cost, String issue, String request) {
        long net() { return proceeds - cost; }
        boolean valid() { return issue.isEmpty(); }
    }

    private final boolean remote;
    private final Map<String, Line> orders = new LinkedHashMap<>();
    private final Map<String, Integer> cart = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final List<Hit> hits = new ArrayList<>();
    private Box area = new Box(11, 51, 309, 95);
    private String village = "", warning = "";
    private boolean open, review, pending, powered;
    private int page;
    private long funds, bank;
    private List<String> tooltip = List.of();

    /** Remote checkouts additionally require power in the held terminal. */
    public BasketPanel(boolean remote) { this.remote = remote; }

    /** Opening, returning to the catalog and switching tabs never place an order. */
    public void open() {
        open = true;
        resetView();
    }

    /** Keeps the draft in this screen, including during warehouse navigation. */
    public void close() {
        open = false;
        resetView();
    }

    private void resetView() {
        review = false;
        page = 0;
        hits.clear();
        tooltip = List.of();
    }

    /** Discards all local state when changing villages. */
    public void reset() {
        close();
        pending = false;
        warning = village = "";
        orders.clear();
        cart.clear();
        selected.clear();
    }

    /** True while the cart or its receipt is visible. */
    public boolean active() { return open; }

    /** Number of different order lines, including unchecked items. */
    public int size() { return cart.size(); }

    /** Quantity on a particular order, independent of other contracts for the same item. */
    public int count(String id) { return cart.getOrDefault(id, 0); }

    /** The treasury can be empty at add time. Only the combined net amount must be affordable. */
    public boolean canAdd(Line line) {
        return !pending && line.left() > count(line.id()) && line.price() > 0 && orders.containsKey(line.id())
                && (cart.containsKey(line.id()) || cart.keySet().stream()
                        .filter(id -> orders.get(id).buying() == line.buying()).count() < BasketSettlement.MAX_PER_SIDE);
    }

    /** Adds the current quantity preset without reserving inventory, funds or energy. */
    public void add(Line line, int quantity) {
        if (quantity <= 0 || !canAdd(line) || !line.equals(orders.get(line.id()))) return;
        cart.put(line.id(), (int) Math.min(line.left(), (long) count(line.id()) + quantity));
        selected.add(line.id());
        warning = "";
        resetView();
    }

    /** The label takes the quantity already in the cart as its optional argument. */
    public String addKey(Line line) {
        if (count(line.id()) > 0) return KEY + "added";
        if (line.left() > 0 && !canAdd(line)) return KEY + (pending ? "pending" : "full");
        return KEY + "add";
    }

    /** Local hit bounds for the entire cart, never covering physical inventory slots. */
    public boolean contains(double x, double y) { return open && area.contains(x, y); }

    /** Reflow at native pixel scale while preserving selections and the current review. */
    public void layout(int x, int y, int width, int height) {
        Box next = new Box(x, y, width, height);
        if (!area.equals(next)) {
            area = next;
            page = 0;
            hits.clear();
        }
    }

    /** Only executable orders are included, never unsigned project previews. */
    public void sync(Map<String, Object> data, boolean power) {
        List<Line> current = new ArrayList<>();
        var raw = data == null ? null : JsonLite.asArray(data.get("orders"));
        if (raw != null) for (Object obj : raw) {
            var row = JsonLite.asObject(obj);
            if (row != null) current.add(Line.read(row));
        }
        sync(JsonLite.getString(data, "villageId", ""), current, JsonLite.getLong(data, "villageBalance", 0),
                JsonLite.getLong(data, "playerBankBalance", 0), power);
    }

    /** A new quote invalidates review. A missing line never discards unrelated goods. */
    public void sync(String villageId, List<Line> current, long funds, long bank, boolean power) {
        if (!village.equals(villageId)) {
            reset();
            village = villageId;
        }
        this.funds = funds;
        this.bank = bank;
        powered = power;
        if (pending) return;
        Map<String, Line> next = new LinkedHashMap<>();
        for (Line line : current) {
            if (!line.id().isBlank() && line.left() > 0 && line.price() > 0) next.put(line.id(), line);
        }
        var iterator = cart.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            String id = entry.getKey();
            Line old = orders.get(id), fresh = next.get(id);
            boolean remove = fresh == null || old.buying() != fresh.buying() || !old.item().equals(fresh.item())
                    || !java.util.Objects.equals(old.enchant(), fresh.enchant())
                    || !java.util.Objects.equals(old.tag(), fresh.tag());
            if (remove || fresh.price() != old.price() || fresh.left() != old.left()) {
                if (remove) iterator.remove();
                else entry.setValue(Math.min(entry.getValue(), fresh.left()));
                selected.remove(id);
                resetView();
                warning = "changed";
            }
        }
        orders.clear();
        orders.putAll(next);
    }

    /** Only an explicit server result consumes the checked portion of the cart. */
    public void result(String status) {
        if (!pending || status == null || status.isBlank()) return;
        pending = false;
        if ("ok".equals(status)) {
            warning = selected.stream().anyMatch(id -> !orders.get(id).buying()) ? "sent" : "sold";
            cart.keySet().removeAll(selected);
            selected.clear();
        } else {
            warning = "status.mnera.basket." + status;
        }
        resetView();
    }

    private Quote quote() {
        if (selected.isEmpty()) return new Quote(0, 0, cart.isEmpty() ? "empty" : "select", "");
        long proceeds = 0, cost = 0;
        Map<String, Object> buy = new LinkedHashMap<>(), sell = new LinkedHashMap<>();
        try {
            for (String id : cart.keySet()) {
                if (!selected.contains(id)) continue;
                Line line = orders.get(id);
                int n = count(id);
                long subtotal = Math.multiplyExact(line.price(), n);
                if (line.buying()) proceeds = Math.addExact(proceeds, subtotal);
                else cost = Math.addExact(cost, subtotal);
                (line.buying() ? sell : buy).put(id, Map.of("qty", n, "price", line.price(), "left", line.left()));
            }
            Math.addExact(cost, proceeds);
        } catch (ArithmeticException ex) {
            return new Quote(0, 0, "large", "");
        }
        long net = proceeds - cost;
        String issue = net > funds ? "village_short" : -net > bank ? "bank_short"
                : net > Long.MAX_VALUE - bank || cost > Long.MAX_VALUE - funds ? "large"
                : remote && !powered ? "power" : "";
        String request = issue.isEmpty() ? JsonLite.toJson(Map.of(
                "village", village, "buy", buy, "sell", sell, "net", net)) : "";
        if (request.length() > BasketSettlement.MAX_REQUEST_LENGTH) issue = "large";
        return new Quote(proceeds, cost, issue, request);
    }

    /** Local edits never send a packet. The final confirmation produces at most one request. */
    public String click(double x, double y, boolean shift) {
        if (!open || pending) return null;
        for (Hit hit : hits) {
            if (!hit.box().contains(x, y)) continue;
            hits.clear();
            warning = "";
            String id = hit.id();
            switch (hit.action()) {
                case EXIT -> close();
                case EDIT -> resetView();
                case PREV -> scroll(-1);
                case NEXT -> scroll(1);
                case CLEAR -> {
                    selected.clear();
                    cart.clear();
                    resetView();
                }
                case ALL -> {
                    if (selected.size() == size()) selected.clear();
                    else selected.addAll(cart.keySet());
                }
                case CONFIRM -> {
                    Quote q = quote();
                    if (!q.valid()) return null;
                    if (review) {
                        pending = true;
                        return q.request();
                    }
                    review = true;
                    page = 0;
                }
                case CHECK -> {
                    if (!selected.remove(id)) selected.add(id);
                }
                default -> {
                    int n = count(id), limit = orders.get(id).left(), step = shift ? 16 : 1;
                    int next = switch (hit.action()) {
                        case MAX -> n == limit ? 1 : limit;
                        case PLUS -> (int) Math.min(limit, (long) n + step);
                        case MINUS -> Math.max(1, n - step);
                        case REMOVE -> 0;
                        default -> n;
                    };
                    if (next == 0) {
                        selected.remove(id);
                        cart.remove(id);
                    } else cart.put(id, next);
                }
            }
            return null;
        }
        return null;
    }

    /** Positive deltas advance the cart or receipt page. */
    public void scroll(int delta) {
        if (!open || pending) return;
        page = Math.max(0, Math.min(size(), page + delta));
        hits.clear();
    }

    /** Center of an enabled cart control in panel coordinates. */
    public int[] actionPoint(String action, int row) {
        for (var hit : hits) {
            if (!hit.action().name().equalsIgnoreCase(action) || hit.row() >= 0 && hit.row() != row) continue;
            return new int[]{hit.box().x() + hit.box().w() / 2, hit.box().midY()};
        }
        return null;
    }

    /** Hovered item, delivery tag, or settlement information. */
    public List<String> tooltip() { return tooltip; }

    private void button(Display d, Box b, String text, Control control, boolean enabled, boolean accent, int mx, int my) {
        button(d, b, text, control, "", -1, enabled, accent, mx, my);
    }

    private void button(Display d, Box b, String text, Control control, String id, int row, boolean enabled,
                        boolean accent, int mx, int my) {
        enabled &= !pending;
        if (enabled) hits.add(new Hit(b, control, id, row));
        boolean hover = enabled && b.contains(mx, my);
        d.rect(b.x(), b.y(), b.w(), b.h(), hover ? GOLD : accent ? 0xFF5FC89F : 0xFF48627A);
        d.rect(b.x() + 1, b.y() + 1, b.w() - 2, b.h() - 2,
                accent ? 0xFF15503F : enabled ? 0xFF1E3449 : INK);
        int span = text.codePoints().map(c -> c < 128 ? 6 : 9).sum();
        int pad = Math.max(2, (b.w() - span) / 2);
        d.text(text, b.x() + pad, b.midY() - 4, b.w() - pad - 2, 1F,
                !enabled ? 0xFF8397AB : control == Control.REMOVE ? RED : WHITE);
    }

    /** Header, paged lines and a persistent summary that includes the actual net payment. */
    public void draw(Display d, int mx, int my) {
        if (!open) return;
        hits.clear();
        tooltip = List.of();
        int head = area.h() >= 200 ? 21 : area.h() < 100 ? 13 : 16;
        int foot = area.h() >= 200 ? 47 : area.h() < 100 ? 30 : 34;
        int body = area.h() - head - foot - 6;
        int rows = Math.max(2, Math.min(9, body / 24));
        var visible = cart.keySet().stream().filter(id -> !review || selected.contains(id)).toList();
        int columns = area.w() >= 545 && visible.size() > rows ? 2 : 1;
        int capacity = rows * columns, pages = Math.max(1, (visible.size() + capacity - 1) / capacity);
        page = Math.min(page, pages - 1);
        Box bar = area.row(0, head);
        int nav = 2 * head + 40;
        int nameWidth = Math.min(114, area.w() / 4);
        drawCart(d, bar.x() + 1, bar.midY() - 5);
        d.text(d.translate(KEY + (review ? "receipt" : "title"), selected.size(), size()),
                bar.x() + 16, bar.midY() - 4, nameWidth - 18, 1F, GOLD);
        Box tools = bar.col(nameWidth, bar.w() - nav - nameWidth - 5);
        if (review) {
            button(d, tools.part(0, 2, 2), d.translate(KEY + "edit"), Control.EDIT, true, false, mx, my);
            button(d, tools.part(1, 2, 2), d.translate(KEY + "exit"), Control.EXIT, true, false, mx, my);
        } else {
            boolean all = size() > 0 && selected.size() == size();
            button(d, tools.part(0, 3, 2), d.translate(KEY + (all ? "none" : "all")), Control.ALL, size() > 0, false, mx, my);
            button(d, tools.part(1, 3, 2), d.translate(KEY + "clear"), Control.CLEAR, size() > 0, false, mx, my);
            button(d, tools.part(2, 3, 2), d.translate(KEY + "exit"), Control.EXIT, true, false, mx, my);
        }
        button(d, bar.col(bar.w() - nav, head), "<", Control.PREV, page > 0, false, mx, my);
        d.text((page + 1) + "/" + pages, bar.right() - nav + head + 7, bar.midY() - 4, 31, 1F, BLUE);
        button(d, bar.col(bar.w() - head, head), ">", Control.NEXT, page + 1 < pages, false, mx, my);
        Box list = area.row(head + 3, body);
        d.rect(list.x(), list.y(), list.w(), list.h(), 0xFF0B1722);
        int lines = Math.min(rows, Math.max(1, visible.size() - page * capacity));
        int stride = Math.min(40, body / lines);
        for (int i = 0; i < capacity && i + page * capacity < visible.size(); i++) {
            Line line = orders.get(visible.get(i + page * capacity));
            Box b = list.part(i / rows, columns, 5).row(i % rows * stride, stride - 1);
            drawRow(d, line, i, b, mx, my);
        }
        boolean settled = "sent".equals(warning) || "sold".equals(warning);
        if (visible.isEmpty()) TerminalPanel.empty(d, list, d.translate(KEY + (settled ? warning : "empty")));
        Quote q = quote();
        if (review && q.valid() && columns == 1 && body - lines * stride >= 35) {
            Box balances = list.row(body - 33, 33);
            drawBalance(d, balances.part(0, 2, 4), "gui.mnera.hub.bank_short", bank, bank + q.net());
            drawBalance(d, balances.part(1, 2, 4), "gui.mnera.hub.wide.goal_funds", funds, funds - q.net());
        }
        Box bottom = area.row(area.h() - foot, foot);
        d.rect(bottom.x(), bottom.y(), bottom.w(), foot, 0xFF102333);
        d.rect(bottom.x(), bottom.y(), bottom.w(), 1, 0xFF3F617D);
        int btn = Math.min(118, area.w() / 4), space = area.w() - btn - 13;
        int step = (foot - 3) / 3, top = bottom.y() + (step - 8) / 2 + 2;
        String net = q.net() == 0 ? d.translate(KEY + "even")
                : d.translate(KEY + (q.net() > 0 ? "receive" : "pay"), Math.abs(q.net()));
        int netW = Math.min(128, space * 42 / 100);
        d.text(net, bottom.x() + 4, top, netW, 1F, q.net() > 0 ? GREEN : GOLD);
        d.text(d.translate(KEY + "totals", q.proceeds(), q.cost()), bottom.x() + netW + 8, top,
                space - netW - 4, 1F, WHITE);
        String issue = pending ? "pending" : settled ? "success" : !warning.isEmpty() ? warning : q.issue();
        String note = switch (issue) {
            case "village_short" -> d.translate(KEY + issue, q.net() - funds);
            case "bank_short" -> d.translate(KEY + issue, -q.net() - bank);
            case "" -> d.translate(KEY + (review ? "shipping" : "controls"));
            default -> d.translate(issue.startsWith("status.") ? issue : KEY + issue);
        };
        d.text(note, bottom.x() + 4, top + step, space, 1F, issue.isEmpty() ? BLUE :
                "success".equals(issue) ? GREEN : RED);
        d.text(d.translate(KEY + (remote ? "remote" : "bank"), TriModePowerMath.TERMINAL_COST_TRADE_FE),
                bottom.x() + 4, top + 2 * step, space, .94F, BLUE);
        if (bottom.contains(mx, my)) tooltip = List.of(note, d.translate(KEY + "shipping"));
        button(d, new Box(bottom.right() - btn - 4, bottom.y() + 4, btn, foot - 8),
                d.translate(KEY + (review ? "confirm" : "review")), Control.CONFIRM,
                q.valid(), q.valid() && !pending, mx, my);
    }

    private static void drawCart(Display d, int x, int y) {
        d.rect(x, y, 3, 2, GOLD);
        d.rect(x + 2, y + 1, 1, 5, WHITE);
        d.rect(x + 3, y + 2, 9, 1, WHITE);
        d.rect(x + 3, y + 3, 8, 3, 0xFF297187);
        d.rect(x + 4, y + 3, 1, 3, BLUE);
        d.rect(x + 7, y + 3, 1, 3, BLUE);
        d.rect(x + 10, y + 3, 1, 3, WHITE);
        d.rect(x + 3, y + 6, 8, 1, WHITE);
        d.rect(x + 3, y + 8, 2, 2, GOLD);
        d.rect(x + 9, y + 8, 2, 2, GOLD);
    }

    private static void drawBalance(Display d, Box b, String key, long before, long after) {
        int tint = after > before ? GREEN : after < before ? GOLD : BLUE;
        d.rect(b.x(), b.y(), b.w(), b.h(), 0xFF112A3C);
        d.rect(b.x(), b.y(), 2, b.h(), tint);
        d.text(d.translate(key), b.x() + 8, b.y() + 5, b.w() - 14, 1F, BLUE);
        d.text(before + " UC  →  " + after + " UC", b.x() + 8, b.y() + 19, b.w() - 14, 1F, tint);
    }

    private void drawRow(Display d, Line line, int row, Box b, int mx, int my) {
        String id = line.id();
        boolean checked = selected.contains(id);
        int n = count(id), mid = b.midY();
        int accent = line.buying() ? GOLD : 0xFF74D8FF;
        d.rect(b.x(), b.y(), b.w(), b.h(), checked ? line.buying() ? 0xFF2B241C : 0xFF152C40 : INK);
        d.rect(b.x(), b.y(), 2, b.h(), checked ? accent : BLUE);
        int x = b.x() + 5;
        if (!review) {
            if (!pending) hits.add(new Hit(b.col(0, 34), Control.CHECK, id, row));
            d.rect(x, mid - 5, 10, 10, checked ? GREEN : BLUE);
            d.rect(x + 1, mid - 4, 8, 8, INK);
            if (checked) {
                d.rect(x + 2, mid - 1, 1, 2, GREEN);
                d.rect(x + 3, mid, 1, 2, GREEN);
                for (int i = 0; i < 4; i++) d.rect(x + 4 + i, mid + 1 - i, 1, 2, GREEN);
            }
            x += 14;
        }
        d.item(line.item(), x, mid - 8);
        int end = b.right() - (review ? 4 : 109);
        int subtotal = Math.min(116, (end - x - 20) * 4 / 10);
        int nameWidth = end - x - 24 - subtotal;
        int top = mid - 9;
        String name = line.enchantmentOrName(d);
        d.text(name, x + 20, top, nameWidth, 1F, checked ? WHITE : BLUE);
        String unit = d.translate("gui.mnera.hub.unit_price", line.price());
        d.text(d.translate(KEY + (line.buying() ? "sell_line" : "buy_line"), unit),
                x + 20, mid + 1, nameWidth, .90F, accent);
        if (mx >= x && mx < end && my >= b.y() && my < b.bottom()) tooltip = line.details(d, false);
        String total = line.price() > Long.MAX_VALUE / n ? d.translate(KEY + "large")
                : (line.buying() ? "+" : "−") + line.price() * n + " UC";
        d.text(review ? "×" + n + "  " + total : total, end - subtotal, mid - 4, subtotal,
                1F, !checked ? BLUE : line.buying() ? GREEN : GOLD);
        if (review) return;
        Box tools = new Box(end + 3, mid - 8, 103, 16);
        button(d, tools.col(0, 19), "−", Control.MINUS, id, row, n > 1, false, mx, my);
        button(d, tools.col(21, 35), Integer.toString(n), Control.MAX, id, row, true, checked, mx, my);
        button(d, tools.col(58, 19), "+", Control.PLUS, id, row, n < line.left(), false, mx, my);
        button(d, tools.col(83, 20), "×", Control.REMOVE, id, row, true, false, mx, my);
    }
}
