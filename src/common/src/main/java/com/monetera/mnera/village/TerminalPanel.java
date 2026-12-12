package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.village.IndustryPanel.Display;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shared handheld screen. Only the host knows how to install native buttons, render the atlas,
 * or send a command. Hit testing uses the same rectangles as drawing.
 */
public final class TerminalPanel {
    public enum Style { TAB, SUBTAB, ACTION, PRIMARY, BUY, DANGER }
    public enum Command {
        SELECT_VILLAGE, UNBIND_VILLAGE, SELL_ORDER, BUY_ORDER, TOGGLE_ORDER_AUTO, SELECT_PROJECT,
        SETTLE_BASKET, UPGRADE_VILLAGE, DELIVER_EXPANSION, TOGGLE_EXPANSION_AUTO, TOGGLE_PAUSE_EXPANSION,
        START_AID, CANCEL_AID
    }

    /** Small set of loader-specific operations. Geometry and mouse coordinates are panel-local. */
    public interface Host {
        String tr(String key, Object... args);
        String profession(String id, String archetype, String fallback);
        String station(String id);
        String countdown(long remaining);
        void addButton(Box area, String label, Style style, boolean enabled, boolean selected, Runnable onClick);
        void addInput(Box area, String label, String initial, boolean numeric, Consumer<String> change);
        void installIndustry(Box area);
        void resetIndustry();
        void rebuild();
        void send(Command action, String value, int amount);
        void selectService(String id);
        void invokeService(String id, String action, Map<String, String> values);
    }

    static final String TERM = "gui.mnera.terminal.", HUB = "gui.mnera.hub.", AID = "gui.mnera.aid.";
    static final int BLUE = 0xFFA9D5EE, GOLD = 0xFFFFD579, ICE = 0xFFE2F3FF, CYAN = 0xFF62ECFF;
    static final int GREEN = 0xFF7EF6B8, RED = 0xFFFF9B7D, MUTED = 0xFF88A6BD;
    static final int INK = 0xFF0A1927, BORDER = 0xFF284D6C, PALE = 0xFF10334A;
    private static final int UPGRADE = TriModePowerMath.TERMINAL_COST_UPGRADE_OR_EXPANSION_EU;
    private static final int TRADE = TriModePowerMath.TERMINAL_COST_TRADE_EU;
    private static final int[] QUANTITIES = {1, 8, 16, 64, 9999};
    private static final String[] TABS = {"orders", "stock", "cpi", "growth", "services"};
    private static final String[] GROWTH = {HUB + "tab.expansion", HUB + "tab.aid", "gui.mnera.industry.tab"};

    private final Host host;
    private final BasketPanel basket = new BasketPanel(true);
    private final ProjectPicker picker = new ProjectPicker();
    private final TerminalServices services = new TerminalServices();
    private final List<Tip> tips = new ArrayList<>();
    private final List<Offer> offers = new ArrayList<>();
    private List<Map<String, Object>> villages = List.of(), workplaces = List.of(), queue = List.of();
    private Map<String, Object> village = Map.of();
    private String selected = "", query = "";
    private boolean railHidden, choosing, large, outbound, creative;
    private int tab, growth, railPage, orderPage, stockPage, workplace, filter;
    private int quantity = 2;
    private int energy, maxEnergy;
    private int screenWidth, screenHeight;
    private TerminalLayout layout;
    private record Tip(Box area, List<String> lines) {}
    private record Offer(Box bounds, Box action, Box auto, Map<String, Object> data, boolean sells) {}

    /** Opens with the same quantity preset used by the native screen. */
    public TerminalPanel(Host host) { this(host, 16); }

    public TerminalPanel(Host host, int defaultQuantity) {
        this.host = host;
        for (int i = 0; i < QUANTITIES.length; i++) {
            if (QUANTITIES[i] == defaultQuantity) quantity = i;
        }
    }

    static List<Map<String, Object>> list(Map<String, Object> data, String key) {
        List<Object> raw = data == null ? null : JsonLite.asArray(data.get(key));
        if (raw == null || raw.isEmpty()) return List.of();
        return raw.stream().map(JsonLite::asObject).filter(java.util.Objects::nonNull).toList();
    }
    static String value(Map<String, Object> m, String key) { return JsonLite.getString(m, key, ""); }
    static int number(Map<String, Object> m, String key) { return JsonLite.getInt(m, key, 0); }
    static long amount(Map<String, Object> m, String key) { return JsonLite.getLong(m, key, 0L); }
    static boolean flag(Map<String, Object> m, String key) { return JsonLite.getBoolean(m, key, false); }

    public void resize(int width, int height) {
        inbound = outgoing = null;
        screenWidth = width;
        screenHeight = height;
        measure();
    }

    private void measure() {
        layout = TerminalLayout.fit(screenWidth, screenHeight, villages.size() > 1 && !railHidden);
        if (layout.rail() || villages.size() < 2) choosing = false;
        Box body = layout.content();
        basket.layout(body.x(), body.y(), body.w(), body.h());
    }

    /** Refresh an existing screen. Text editors retain focus across regular snapshot updates. */
    public boolean sync(Map<String, Object> snapshot, boolean creative) {
        String previous = selected;
        selected = value(snapshot, "selectedId");
        this.creative = creative;
        energy = number(snapshot, "energyEu");
        maxEnergy = Math.max(1, JsonLite.getInt(snapshot, "maxEu", TriModePowerMath.TERMINAL_MAX_CAPACITY_EU));
        var oldVillages = villages;
        villages = list(snapshot, "boundVillages");
        var next = JsonLite.asObject(snapshot.get("selectedVillage"));
        boolean changed = !selected.equals(previous) || village.isEmpty() != (next == null);
        if (changed || next == null || !java.util.Objects.equals(next.get("inboundSummary"), village.get("inboundSummary"))
                || !java.util.Objects.equals(next.get("outboundSummary"), village.get("outboundSummary"))) {
            inbound = outgoing = null;
        }
        village = next == null ? Map.of() : next;
        if (changed) {
            orderPage = stockPage = workplace = 0;
            query = "";
            large = false;
            choosing = false;
            basket.close();
            picker.reset();
            host.resetIndustry();
            services.reset();
        }
        picker.sync(JsonLite.asObject(village.get("projects")));
        if (basket.active()) basket.sync(village, powered(TRADE));
        workplaces = list(village, "workplaces");
        queue = list(village, "aidProjects");
        workplace = Math.min(workplace, Math.max(0, workplaces.size() - 1));
        TerminalLayout old = layout;
        measure();
        return changed || !layout.equals(old) || !villages.equals(oldVillages) ||
                !choosing && (tab == 0 && !basket.active() || tab == 3 && growth != 2);
    }

    /** The service catalog can arrive on a separate channel or together with the village state. */
    public boolean services(TerminalServices.Snapshot snapshot) { return services.sync(snapshot) && tab == 4; }
    public TerminalLayout layout() { return layout; }
    public boolean marketActive() { return !choosing && tab == 2 && !village.isEmpty(); }
    public boolean industryActive() { return !choosing && tab == 3 && growth == 2 && !village.isEmpty(); }
    public boolean servicesActive() { return tab == 4; }
    private boolean powered(int cost) { return creative || energy >= cost; }
    private String t(String key, Object... args) { return host.tr(key, args); }

    /** Installs native controls. Rebuilding never sends a command or clears a pending draft. */
    public void controls() {
        offers.clear();
        tips.clear();
        for (int i = 0; i < TABS.length; i++) {
            int target = i;
            host.addButton(layout.tabs().part(i, TABS.length, 3), t(TERM + "tab." + TABS[i]), Style.TAB,
                    true, target == tab && !choosing, () -> {
                        basket.close();
                        picker.reset();
                        host.resetIndustry();
                        choosing = false;
                        tab = target;
                        host.rebuild();
                        if (target == 4) host.selectService(services.selected());
                    });
        }
        if (!villages.isEmpty()) {
            String name = village.isEmpty() ? t(TERM + "bound_count", villages.size())
                    : t(TERM + "level_prefix", number(village, "level"), value(village, "villageName"));
            if (villages.size() > 1) name += (layout.rail() || choosing ? "  <" : "  >");
            host.addButton(villageButton(), name, Style.SUBTAB, true, true, () -> {
                if (villages.size() < 2) return;
                if (layout.width() >= 550) railHidden = !railHidden;
                else choosing = !choosing;
                measure();
                host.rebuild();
            });
            host.addButton(unbindButton(), t(TERM + "unbind"), Style.DANGER, !selected.isBlank(), false,
                    () -> changeVillage(-1));
        }
        if (layout.rail() || choosing) {
            railPage = Math.min(railPage, (villages.size() - 1) / railRows());
            if (railPages() > 1) pagination(railFooter(), railPage, railPages(), this::changeRailPage);
        }
        if (choosing) return;
        if (tab == 4) {
            services.controls(host, layout);
            return;
        }
        if (village.isEmpty()) return;
        switch (tab) {
            case 0 -> { if (!basket.active()) orderControls(); }
            case 1 -> stockControls();
            case 3 -> growthControls();
        }
    }

    private void changeVillage(int index) {
        basket.close();
        picker.reset();
        host.resetIndustry();
        choosing = false;
        host.rebuild();
        if (index < 0) host.send(Command.UNBIND_VILLAGE, selected, 0);
        else host.send(Command.SELECT_VILLAGE, value(villages.get(index), "id"), index);
    }

    private Box villageButton() {
        Box h = layout.header();
        return h.col(0, Math.min(170, Math.max(76, h.w() * 28 / 100)));
    }

    private Box unbindButton() {
        Box h = layout.header();
        int w = Math.min(72, Math.max(42, h.w() / 7));
        return h.col(h.w() - w, w);
    }

    private Box railBox() { return choosing ? layout.full() : layout.railBox(); }
    private int railRows() { return Math.min(12, (railBox().h() - 42) / 22); }
    private int railPages() { return Math.max(1, (villages.size() + railRows() - 1) / railRows()); }
    private Box railFooter() { return railBox().row(railBox().h() - layout.controlHeight(), layout.controlHeight()); }
    private Box railRow(int i) {
        int rows = railBox().h() - 23 - (railPages() > 1 ? layout.controlHeight() + 4 : 0);
        return railBox().row(21, Math.min(rows, railRows() * 30)).band(i, railRows(), 3);
    }

    private void changeRailPage(int delta) {
        railPage = clamp(railPage + delta, railPages());
        host.rebuild();
    }

    private static int clamp(int page, int pages) { return Math.max(0, Math.min(pages - 1, page)); }

    private void pagination(Box footer, int page, int pages, Consumer<Integer> step) {
        int x = footer.w() - Math.min(footer.w(), layout.compact() ? 84 : 108);
        int arrow = footer.h() + 5;
        host.addButton(footer.col(x, arrow), "<", Style.ACTION, page > 0, false, () -> step.accept(-1));
        host.addButton(footer.col(footer.w() - arrow, arrow), ">", Style.ACTION,
                page + 1 < pages, false, () -> step.accept(1));
    }

    private void drawPage(Display d, Box footer, int page, int pages) {
        int x = footer.w() - Math.min(footer.w(), layout.compact() ? 84 : 108);
        int arrow = footer.h() + 5;
        d.text((page + 1) + " / " + pages, footer.x() + x + arrow + 6, footer.midY() - 4,
                footer.w() - x - arrow * 2 - 8, 1F, BLUE);
    }

    /** Render the metal case, status line, and selected page. */
    public void draw(Display d, TerminalLayout.Atlas atlas, String title, String feedback,
                     int elapsed, int mx, int my) {
        tips.clear();
        layout.drawFrame(atlas);
        int w = layout.width();
        int titleW = w >= 430 ? 168 : 128;
        d.text(title, 26, 8, titleW, 1F, ICE);
        int topX = 32 + titleW;
        String status = feedback.isBlank() ? energy + " / " + maxEnergy + " EU" : feedback;
        d.text(status, topX, 8, w - topX - 75, 1F, feedback.isBlank() ? BLUE : GOLD);
        if (!feedback.isBlank()) tip(new Box(topX, 5, w - topX - 74, 14), feedback);
        if (energy > 0) atlas.blit(w - 69, 7, 0, energy * 5 < maxEnergy ? 228 : 216,
                Math.max(1, Math.min(56, (int) (56L * energy / maxEnergy))), 10);
        tip(new Box(w - 70, 6, 61, 12), t(TERM + "battery", energy, maxEnergy));
        if (!village.isEmpty()) drawHeader(d, atlas, elapsed);
        if (layout.rail() || choosing) drawVillages(d, atlas, mx, my);
        if (choosing) return;
        Box area = layout.content();
        if (tab == 4) {
            services.draw(d, layout, this::tip);
        } else if (village.isEmpty()) {
            empty(d, area, t(TERM + "no_villages"));
        } else switch (tab) {
            case 0 -> {
                if (basket.active()) basket.draw(d, mx, my);
                else drawOrders(d, atlas);
            }
            case 1 -> drawStock(d);
            case 3 -> { if (growth == 0) drawExpansion(d); else if (growth == 1) drawAid(d); }
        }
    }

    static void frame(Display d, Box b, int color, int border) {
        d.rect(b.x(), b.y(), b.w(), b.h(), border);
        d.rect(b.x() + 1, b.y() + 1, b.w() - 2, b.h() - 2, color);
    }

    static void empty(Display d, Box b, String message) {
        int preferred = message.codePoints().map(ch -> ch < 128 ? 6 : 9).sum();
        int width = Math.min(b.w() - 12, Math.max(40, preferred));
        d.text(message, b.x() + (b.w() - width) / 2, b.midY() - 4, width, 1F, MUTED);
    }

    private void tip(Box area, String line) {
        if (line != null && !line.isBlank()) tips.add(new Tip(area, List.of(line)));
    }

    /** Tooltip lines under the pointer, resolved in the host's current language. */
    public List<String> tooltip(int mx, int my) {
        if (!choosing && tab == 0 && basket.active() && !basket.tooltip().isEmpty()) return basket.tooltip();
        for (Tip tip : tips) if (tip.area().contains(mx, my)) return tip.lines();
        return List.of();
    }

    private static int biomeU(String biome) {
        return 64 + 12 * switch (biome.toLowerCase(Locale.ROOT)) {
            case "desert" -> 1;
            case "savanna" -> 2;
            case "taiga" -> 3;
            case "snowy" -> 4;
            case "jungle" -> 5;
            case "swamp" -> 6;
            default -> 0;
        };
    }

    private void drawHeader(Display d, TerminalLayout.Atlas atlas, int elapsed) {
        Box b = layout.header();
        int left = villageButton().right() + 4;
        int right = unbindButton().x() - 4;
        String biome = value(village, "biome").toLowerCase(Locale.ROOT);
        String season = value(village, "season").toLowerCase(Locale.ROOT);
        int seasonIndex = List.of("spring", "summer", "autumn", "winter").indexOf(season);
        String remaining = host.countdown(Math.max(0, amount(village, "refreshRemainingTicks") - elapsed));
        int calendar = right - (b.w() >= 445 ? 107 : b.w() >= 390 ? 98 : 55);
        int emblem = calendar - (seasonIndex >= 0 ? 28 : 15);
        String funds = t(HUB + "village_funds", amount(village, "villageBalance"));
        int fundsW = emblem - left - 3;
        if (b.w() >= 445) {
            fundsW /= 2;
            d.text(t(HUB + "bank_short") + "  " + amount(village, "playerBankBalance") + " UC",
                    left + fundsW + 3, b.midY() - 4, fundsW - 3, 1F, GREEN);
        }
        d.text(funds, left + 2, b.midY() - 4, fundsW - 3, 1F, CYAN);
        atlas.blit(emblem, b.midY() - 5, biomeU(biome), 236, 10, 10);
        tips.add(new Tip(new Box(emblem, b.midY() - 6, 12, 12), List.of(
                t(HUB + "biome_tooltip", t("biome.mnera." + biome)), t("gui.mnera.economy.biome_specialty"))));
        if (seasonIndex >= 0) {
            atlas.blit(emblem + 13, b.midY() - 6, 102 + seasonIndex * 14, 216, 12, 12);
            tip(new Box(emblem + 13, b.midY() - 6, 12, 12), t(HUB + "season_tooltip", t("season.mnera." + season)));
        }
        atlas.blit(calendar, b.midY() - 6, 160, 216, 12, 12);
        d.text(b.w() >= 390 ? t(HUB + "refresh_label", remaining) : remaining,
                calendar + 15, b.midY() - 4, right - calendar - 15, 1F, GOLD);
        tip(new Box(calendar, b.y(), right - calendar, b.h()), t(HUB + "refresh_tooltip", remaining));
    }

    private void drawVillages(Display d, TerminalLayout.Atlas atlas, int mx, int my) {
        Box rail = railBox();
        d.text(t(TERM + "bound_count", villages.size()), rail.x() + 4, rail.y() + 4, rail.w() - 8, 1F, CYAN);
        for (int i = 0; i < railRows(); i++) {
            int index = railPage * railRows() + i;
            if (index >= villages.size()) break;
            var row = villages.get(index);
            Box r = railRow(i);
            boolean active = value(row, "id").equals(selected);
            frame(d, r, active ? PALE : INK, active ? CYAN : r.contains(mx, my) ? BLUE : BORDER);
            int status = !flag(row, "partnered") ? MUTED : flag(row, "depopulated") ? GOLD :
                    JsonLite.getBoolean(row, "loaded", true) ? GREEN : CYAN;
            d.rect(r.x() + 2, r.y() + 2, 2, r.h() - 4, status);
            atlas.blit(r.x() + 8, r.midY() - 5, biomeU(value(row, "biome")), 236, 10, 10);
            d.text(value(row, "name"), r.x() + 22, r.midY() - 4, r.w() - 56, 1F, ICE);
            d.text("Lv" + number(row, "level"), r.right() - 28, r.midY() - 4, 26, 1F, GOLD);
            tip(r, t(TERM + "level_prefix", number(row, "level"), value(row, "name")));
        }
        if (railPages() > 1) drawPage(d, railFooter(), railPage, railPages());
    }
    private int orderRows() {
        int n = Math.max(4, layout.list().h() / 29);
        return picker.picking() ? Math.min(5, n) : Math.min(8, n);
    }
    private int orderColumns() { return layout.list().w() >= 425 ? 2 : 1; }
    private int orderPages;
    private void orderControls() {
        Box tools = layout.toolbar();
        int[] cut = {0, 16, 34, 61, 81, 100};
        Box[] buttons = new Box[5];
        for (int i = 0; i < 5; i++) {
            int x = tools.w() * cut[i] / 100;
            buttons[i] = tools.col(x, tools.w() * cut[i + 1] / 100 - x - (i < 4 ? 3 : 0));
        }
        String side = switch (filter) { case 1 -> "sell"; case 2 -> "buy"; default -> "all"; };
        host.addButton(buttons[0], t(HUB + "filter." + side), Style.ACTION, true, filter > 0, () -> {
            filter = picker.picking() ? (filter == 2 ? 1 : 2) : (filter + 1) % 3;
            picker.reset();
            orderPage = 0;
            host.rebuild();
        });
        int qty = QUANTITIES[quantity];
        host.addButton(buttons[1], picker.picking() ? t("gui.mnera.projects.reset")
                : t(HUB + "qty_preset", qty == 9999 ? t(HUB + "qty_all") : qty), Style.ACTION, true, false, () -> {
            if (picker.picking()) picker.reset();
            else quantity = (quantity + 1) % QUANTITIES.length;
            host.rebuild();
        });
        host.addButton(buttons[2], t(picker.groupKey()), Style.SUBTAB, true, true, () -> {
            picker.switchGroup();
            orderPage = 0;
            host.rebuild();
        });
        host.addButton(buttons[3], t(picker.pickerKey()), Style.ACTION, true, picker.picking(), () -> {
            picker.togglePicker();
            if (picker.picking() && filter == 0) filter = 2;
            orderPage = 0;
            host.rebuild();
        });
        host.addButton(buttons[4], t("gui.mnera.basket.open"), Style.PRIMARY, true, false, () -> {
            picker.reset();
            basket.open();
            basket.sync(village, powered(TRADE));
            host.rebuild();
        });

        List<Map<String, Object>> rows = picker.picking() ? picker.rows(filter == 2)
                : list(village, "orders").stream().filter(o -> picker.visible(value(o, "id")))
                .filter(o -> filter == 0 || (filter == 1) == "VILLAGE_SELLS".equals(o.get("side"))).toList();
        int capacity = orderRows() * orderColumns();
        orderPages = Math.max(1, (rows.size() + capacity - 1) / capacity);
        orderPage = clamp(orderPage, orderPages);
        int start = orderPage * capacity;
        int count = Math.min(capacity, rows.size() - start);
        int columns = count <= Math.min(5, orderRows()) ? 1 : orderColumns();
        int perColumn = columns == 2 ? (count + 1) / 2 : count;
        int lines = Math.max(1, Math.min(orderRows(), perColumn));
        for (int i = 0; i < count; i++) {
            var row = rows.get(start + i);
            boolean sells = "VILLAGE_SELLS".equals(row.get("side"));
            Box column = layout.list().part(i / perColumn, columns, 5);
            int rowLimit = columns == 1 && column.w() >= 420 ? 64 : 47;
            Box card = column.row(0, Math.min(column.h(), lines * rowLimit)).band(i % perColumn, lines, 3);
            int actionW = Math.min(card.w() >= 420 ? 90 : picker.picking() ? 85 : 66, card.w() / 4);
            int h = Math.min(22, card.h() - 7);
            Box action = new Box(card.right() - actionW - 4, card.midY() - h / 2 - 1, actionW, h);
            Box auto = sells || picker.picking() ? null : new Box(action.x() - 34, action.y(), 31, h);
            var offer = new Offer(card, action, auto, row, sells);
            offers.add(offer);
            String id = value(row, "id");
            boolean done = number(row, "fulfilledQty") >= number(row, "totalQty");
            boolean shortFunds = !sells && amount(village, "villageBalance") < amount(row, "unitPrice");
            String label = picker.picking() ? picker.buttonKey(id) : done ? TERM + "done"
                    : shortFunds ? "gui.mnera.projects.paused" : sells ? HUB + "buy" : HUB + "deliver";
            boolean enabled = picker.picking() ? picker.enabled(id) : !done && !shortFunds && powered(TRADE);
            host.addButton(action, t(label), sells ? Style.PRIMARY : Style.BUY, enabled, false,
                    () -> execute(offer));
            if (auto != null) {
                boolean active = flag(row, "autoFulfill");
                host.addButton(auto, t(HUB + "btn.auto_tiny." + (active ? "on" : "off")), Style.ACTION,
                        !done, active, () -> host.send(Command.TOGGLE_ORDER_AUTO, id, 0));
            }
        }
        pagination(layout.footer(), orderPage, orderPages, this::changeOrderPage);
    }

    private void execute(Offer offer) {
        String id = value(offer.data(), "id");
        if (picker.picking()) {
            String request = picker.click(id);
            if (request != null) host.send(Command.SELECT_PROJECT, request, 0);
            host.rebuild();
            return;
        }
        int left = number(offer.data(), "totalQty") - number(offer.data(), "fulfilledQty");
        int amount = QUANTITIES[quantity];
        host.send(offer.sells() ? Command.BUY_ORDER : Command.SELL_ORDER, id,
                Math.min(left, amount == 9999 ? left : amount));
    }

    private void changeOrderPage(int delta) {
        orderPage = clamp(orderPage + delta, orderPages);
        host.rebuild();
    }

    /** Center of a visible offer's primary action, in panel coordinates. */
    public int[] projectActionPoint(int row) {
        if (row < 0 || row >= offers.size()) return null;
        Box box = offers.get(row).action();
        return new int[]{box.x() + box.w() / 2, box.midY()};
    }

    /** Center of a visible draft action, in panel coordinates. */
    public int[] basketActionPoint(String action, int row) {
        return basket.active() ? basket.actionPoint(action, row) : null;
    }

    private void drawOrders(Display d, TerminalLayout.Atlas atlas) {
        Box footer = layout.footer();
        String note = picker.picking() ? t(picker.hintKey(), picker.hintArgs(filter == 2))
                : powered(TRADE) ? t(TERM + "footer", amount(village, "playerBankBalance"), TRADE, UPGRADE)
                : t(TERM + "low_power");
        d.text(note, footer.x() + 2, footer.midY() - 4, footer.w() - 116, 1F,
                !powered(TRADE) && !picker.picking() ? RED : GOLD);
        drawPage(d, footer, orderPage, orderPages);
        if (offers.isEmpty()) empty(d, layout.list(), t(HUB + "no_orders"));
        for (Offer o : offers) {
            var row = o.data();
            Box b = o.bounds();
            boolean sells = o.sells();
            int total = Math.max(1, number(row, "totalQty")), supplied = number(row, "fulfilledQty");
            boolean done = supplied >= total;
            int accent = done ? GREEN : sells ? 0xFF43C8FA : 0xFFF1AC51;
            frame(d, b, done ? INK : sells ? 0xFF0E2234 : 0xFF221C15,
                    done ? BORDER : sells ? 0xFF27567E : 0xFF775727);
            d.rect(b.x(), b.y() + 1, 3, b.h() - 2, accent);
            if (!picker.picking()) {
                int span = b.w() - 5;
                d.rect(b.x() + 4, b.bottom() - 3, span, 2, 0xFF08101A);
                int width = (int) (span * Math.min(1D, supplied / (double) total));
                if (width > 0) d.rect(b.x() + 4, b.bottom() - 3, width, 2, accent);
            }
            if (o.auto() != null) tip(o.auto(), t(HUB + "auto_fulfill." + (flag(row, "autoFulfill") ? "on" : "off")));
            int left = b.x() + 27;
            int right = (o.auto() == null ? o.action() : o.auto()).x() - 4;
            int tagRight = right;
            boolean wide = b.w() >= 420 && !picker.picking();
            int top = b.midY() - (b.h() >= 36 ? 13 : 10);
            for (boolean seasonal : new boolean[]{true, false}) {
                if (!flag(row, seasonal ? "seasonalBonus" : "biomeSpecialty")) continue;
                tagRight -= 11;
                atlas.blit(tagRight, top, seasonal ? 160 : 150, 238, 8, 8);
                tip(new Box(tagRight, top, 10, 10), t("gui.mnera.order.tooltip."
                        + (seasonal ? "season_" : "biome_") + (sells ? "sell" : "buy")));
            }
            String id = value(row, "itemId");
            d.item(id, b.x() + 6, b.midY() - 9);
            String title = d.itemName(id);
            var lines = new ArrayList<String>();
            lines.add(title);
            String enchant = value(row, "enchantSpec");
            if (!enchant.isBlank()) {
                String[] p = enchant.split(":", 3);
                lines.add(p.length == 3 ? t("enchantment." + p[0] + "." + p[1]) + " " + p[2] : enchant);
                title = lines.get(1);
            }
            String tag = value(row, "optionalTag");
            if (!tag.isBlank() && !sells) lines.add(t("gui.mnera.order.tooltip.accepts_tag", tag));
            lines.add(t(HUB + "unit_price", amount(row, "unitPrice")));
            tips.add(new Tip(b.col(3, Math.min(110, right - b.x() - 3)), lines));
            int detailY = top + (b.h() >= 36 ? 16 : 10);
            int priceWidth = Math.min(85, (right - left) / 2);
            String progress = picker.picking() ? t("gui.mnera.projects.batch", total)
                    : t(HUB + "order_progress", supplied, total);
            long price = amount(row, "unitPrice");
            if (wide) {
                int col = (tagRight - left) / 3;
                d.text(title, left, top, col - 4, 1F, done ? MUTED : ICE);
                d.text(progress, left, detailY, col - 4, 1F, done ? GREEN : BLUE);
                d.text(t(HUB + "unit_price", price), left + col, top, col - 4, 1F, GOLD);
                int leftQty = Math.max(0, total - supplied);
                int preset = QUANTITIES[quantity];
                int chosen = preset == 9999 ? leftQty : Math.min(preset, leftQty);
                if (leftQty > 0 && price > 0 && price <= Long.MAX_VALUE / leftQty) {
                    d.text(t(HUB + "wide.order_total", price * leftQty), left + col, detailY, col - 4, 1F, BLUE);
                    // Inbound tag matching and payroll provenance can further reduce a delivery.
                    if (!sells) chosen = (int) Math.min(chosen, amount(village, "villageBalance") / price);
                    String bound = sells ? "" : "≤ ";
                    d.text(t(HUB + "qty_preset", bound + chosen), left + 2 * col, top, col - 4, 1F, ICE);
                    d.text(t("gui.mnera.basket." + (sells ? "pay" : "receive"), bound + chosen * price),
                            left + 2 * col, detailY, col - 4, 1F, sells ? GOLD : GREEN);
                }
            } else {
                d.text(title, left, top, tagRight - left, 1F, done ? MUTED : ICE);
                d.text(progress, left, detailY, right - left - priceWidth - 2, 1F, done ? GREEN : BLUE);
                d.text(price + " UC", right - priceWidth, detailY, priceWidth, 1F, GOLD);
            }
        }
    }

    private boolean stockSplit() { return layout.list().w() >= 380; }
    private int stockRows() { return layout.list().h() / 21; }
    private int stockPages = 1;
    private List<Stock> inbound, outgoing;
    private void stockControls() {
        Box bar = layout.toolbar();
        int inputW = Math.min(190, bar.w() * 40 / 100);
        host.addInput(bar.col(bar.w() - inputW, inputW), t(HUB + "search_placeholder"), query, false, s -> {
            query = s;
            stockPage = 0;
        });
        if (!stockSplit()) {
            host.addButton(bar.col(0, 75), t(HUB + "zone." + (outbound ? "outbound" : "inbound")),
                    Style.ACTION, true, outbound, () -> {
                        outbound = !outbound;
                        stockPage = 0;
                        host.rebuild();
                    });
        }
        // Both arrows remain installed while filtering to preserve the cursor in the search field.
        Box footer = layout.footer();
        int offset = footer.w() - (layout.compact() ? 84 : 108);
        int arrow = footer.h() + 5;
        host.addButton(footer.col(offset, arrow), "<", Style.ACTION, true, false,
                () -> stockPage = clamp(stockPage - 1, stockPages));
        host.addButton(footer.col(footer.w() - arrow, arrow), ">", Style.ACTION, true, false,
                () -> stockPage = clamp(stockPage + 1, stockPages));
    }

    private record Stock(String id, String name, int count) {}
    private List<Stock> stock(Display d, boolean out) {
        List<Stock> rows = out ? outgoing : inbound;
        if (rows == null) {
            rows = stockRows(d, out);
            if (out) outgoing = rows;
            else inbound = rows;
        }
        if (query.isBlank()) return rows;
        String pattern = query.trim().toLowerCase(Locale.ROOT);
        return rows.stream().filter(s -> s.id().contains(pattern) ||
                s.name().toLowerCase(Locale.ROOT).contains(pattern)).toList();
    }
    private List<Stock> stockRows(Display d, boolean out) {
        var summary = JsonLite.asObject(village.get(out ? "outboundSummary" : "inboundSummary"));
        if (summary == null) return List.of();
        List<Stock> lines = new ArrayList<>();
        for (String id : summary.keySet()) lines.add(new Stock(id, d.itemName(id), number(summary, id)));
        return lines;
    }

    private void drawStock(Display d) {
        Box bar = layout.toolbar();
        int search = Math.min(190, bar.w() * 40 / 100);
        int label = Math.min(90, bar.w() / 5);
        d.text(t(HUB + "search_placeholder"), bar.right() - search - label, bar.midY() - 4, label - 4, 1F, BLUE);
        if (stockSplit()) {
            d.text(t(TERM + "remote_warehouse", number(village, "inboundUsed"), number(village, "outboundUsed")),
                    bar.x() + 2, bar.midY() - 4, bar.w() - search - label - 6, 1F, CYAN);
        }
        List<Stock> in = stock(d, false), out = stock(d, true);
        int count = stockSplit() ? Math.max(in.size(), out.size()) : (outbound ? out : in).size();
        int rows = Math.min(stockRows() - 1, Math.max(4, count));
        stockPages = Math.max(1, (count + rows - 1) / rows);
        stockPage = clamp(stockPage, stockPages);
        if (stockSplit() || !outbound) drawStockColumn(d, in, false, rows);
        if (stockSplit() || outbound) drawStockColumn(d, out, true, rows);
        Box footer = layout.footer();
        d.text(t(TERM + "stock_readonly", in.size(), out.size()), footer.x() + 2, footer.midY() - 4,
                footer.w() - 114, 1F, MUTED);
        drawPage(d, footer, stockPage, stockPages);
    }

    private void drawStockColumn(Display d, List<Stock> items, boolean out, int rows) {
        Box area = stockSplit() ? layout.list().part(out ? 1 : 0, 2, 6) : layout.list();
        Box title = area.band(0, rows + 1, 2);
        frame(d, title, out ? 0xFF2D2116 : PALE, out ? 0xFF86662C : BORDER);
        int used = number(village, out ? "outboundUsed" : "inboundUsed");
        int capacity = out ? CooperationHubStorage.OUTBOUND_SLOTS : CooperationHubStorage.INBOUND_SLOTS;
        String name = t(HUB + "zone." + (out ? "outbound" : "inbound"));
        int total = items.stream().mapToInt(Stock::count).sum();
        boolean expanded = title.h() >= 33;
        String usage = name + "   " + t(HUB + "zone.used", used + "/" + capacity);
        d.text(usage, title.x() + 8, title.midY() - (expanded ? 12 : 5), title.w() - 16,
                1F, out ? GOLD : CYAN);
        if (expanded) d.text(t(HUB + "wide.stock_totals", items.size(), total), title.x() + 8,
                title.midY() + 1, title.w() - 16, 1F, ICE);
        progress(d, title.x() + 1, title.bottom() - 4, title.w() - 2, used, capacity, out ? GOLD : CYAN);
        if (items.isEmpty()) empty(d, area, t(TERM + "stock_empty"));
        int start = stockPage * rows;
        for (int i = 0; i < rows && start + i < items.size(); i++) {
            Stock s = items.get(start + i);
            Box b = area.band(i + 1, rows + 1, 2);
            d.rect(b.x(), b.y(), b.w(), b.h(), i % 2 == 0 ? 0xFF0F2336 : INK);
            d.item(s.id(), b.x() + 4, b.midY() - 8);
            int line = b.midY() - (expanded ? 9 : 4);
            d.text(s.name(), b.x() + 25, line, b.w() - 92, 1F, ICE);
            d.text("× " + s.count(), b.right() - 62, line, 58, 1F, out ? GOLD : GREEN);
            if (expanded && total > 0) {
                progress(d, b.x() + 25, b.midY() + 6, b.w() - 95, s.count(), total, out ? GOLD : CYAN);
                d.text(String.format(Locale.ROOT, "%.1f%%", 100.0 * s.count() / total),
                        b.right() - 62, b.midY() + 4, 58, 1F, BLUE);
            }
            tips.add(new Tip(b, List.of(s.name(), s.id(), t(HUB + "slot_tooltip", s.count()))));
        }
    }
    private Box growthCard(int side) { return layout.body().part(side, 2, layout.gap()); }
    private Box bottom(Box b) {
        int h = layout.controlHeight();
        return b.inset(4).row(b.h() - h - 8, h);
    }
    private Box aidChoice() {
        Box b = growthCard(0).inset(4);
        return b.row(b.h() * 39 / 100, layout.compact() ? 18 : 25);
    }
    private Box aidRow(int index) {
        Box b = growthCard(1).inset(4);
        int pad = layout.compact() ? 16 : 25;
        return b.row(pad, b.h() - pad).band(index, 3, 3);
    }
    private Box cancel(Box row) {
        int w = Math.min(64, row.w() / 3);
        int h = layout.controlHeight();
        return new Box(row.right() - w - 3, row.midY() - h / 2, w, h);
    }

    private Map<String, Object> workplace() { return workplaces.isEmpty() ? Map.of() : workplaces.get(workplace); }
    private boolean allowed() { return flag(workplace(), large ? "largeUnlocked" : "smallUnlocked"); }
    private void growthControls() {
        for (int i = 0; i < GROWTH.length; i++) {
            int index = i;
            host.addButton(layout.toolbar().part(i, 3, 3), t(GROWTH[i]), Style.SUBTAB, true, growth == i, () -> {
                host.resetIndustry();
                growth = index;
                host.rebuild();
            });
        }
        if (growth == 2) {
            host.installIndustry(layout.body());
            return;
        }
        Box first = bottom(growthCard(0)), second = bottom(growthCard(1));
        if (growth == 0) {
            var desire = JsonLite.asObject(village.get("expansionDesire"));
            boolean automatic = flag(desire, "autoFulfill");
            boolean paused = flag(village, "expansionPaused");
            host.addButton(first, t(TERM + "upgrade_short", UPGRADE), Style.PRIMARY,
                    powered(UPGRADE) && flag(village, "canUpgrade"), false,
                    () -> host.send(Command.UPGRADE_VILLAGE, "", 0));
            host.addButton(second.part(0, 3, 2), t(TERM + "deliver_short", UPGRADE), Style.PRIMARY,
                    powered(UPGRADE) && desire != null, false,
                    () -> host.send(Command.DELIVER_EXPANSION, "", 0));
            host.addButton(second.part(1, 3, 2), t(HUB + "auto_short." + (automatic ? "on" : "off")),
                    Style.ACTION, desire != null, automatic,
                    () -> host.send(Command.TOGGLE_EXPANSION_AUTO, "", 0));
            host.addButton(second.part(2, 3, 2), t(HUB + (paused ? "resume_btn" : "pause_btn")),
                    paused ? Style.DANGER : Style.ACTION, true, paused,
                    () -> host.send(Command.TOGGLE_PAUSE_EXPANSION, "", 0));
            return;
        }
        var wp = workplace();
        Box choice = aidChoice();
        for (int dir : new int[]{-1, 1}) {
            host.addButton(choice.col(dir < 0 ? 0 : choice.w() - 19, 19), dir < 0 ? "<" : ">",
                    Style.ACTION, workplaces.size() > 1, false, () -> {
                        workplace = Math.floorMod(workplace + dir, workplaces.size());
                        host.rebuild();
                    });
        }
        String id = value(wp, "professionId");
        String size = AID + (CivicProject.isCivic(id) ? "civic_" : "size.") + (large ? "large" : "small");
        host.addButton(first.part(0, 2, 3), !wp.isEmpty() && !allowed()
                ? t(AID + (large ? "size.large_locked" : "size.small_locked"),
                        number(wp, large ? "minLevelLarge" : "minLevelSmall")) : t(size), Style.ACTION, !wp.isEmpty(), large, () -> {
            large = !large;
            host.rebuild();
        });
        boolean ready = !wp.isEmpty() && allowed() && !flag(wp, "aidLimitReached") && !flag(village, "depopPaused")
                && queue.size() < number(village, "maxAidQueue") && powered(UPGRADE);
        host.addButton(first.part(1, 2, 3), t(AID + "start_cost_btn", UPGRADE), Style.PRIMARY,
                ready, false, () -> host.send(Command.START_AID, id, large ? 1 : 0));
        for (int i = 0; i < Math.min(3, queue.size()); i++) {
            var project = queue.get(i);
            if (flag(project, "canCancel")) {
                host.addButton(cancel(aidRow(i)), t(AID + "cancel_btn"), Style.DANGER, true, false,
                        () -> host.send(Command.CANCEL_AID, value(project, "projectId"), 0));
            }
        }
    }

    private void progress(Display d, int x, int y, int w, long done, long total, int accent) {
        d.rect(x, y, w, 3, 0xFF050D17);
        int bar = total <= 0 ? w : (int) (w * Math.min(1D, done / (double) total));
        if (bar > 0) d.rect(x, y, bar, 3, accent);
    }

    private String workforce() {
        return t(HUB + "unemployment", number(village, "unemploymentPct"),
                number(village, "unemployedCount"), number(village, "workforceCount"));
    }

    private void drawExpansion(Display d) {
        Box left = growthCard(0), right = growthCard(1);
        frame(d, left, INK, BORDER);
        frame(d, right, INK, BORDER);
        Box b = left.inset(6);
        int level = number(village, "level");
        d.text(t(HUB + "level", level, t("level.mnera." + level)), b.x(), b.y() + 1, b.w(), 1F, GOLD);
        int available = bottom(left).y() - b.y() - 2;
        String[] keys = {"population", "tradeVolume", "villageBalance"};
        String[] minimum = {"nextMinPop", "nextMinVol", "nextMinBal"};
        String[] labels = {"population", "trade_volume", "village_funds"};
        int step = (available - (layout.compact() ? 39 : 68)) / 3;
        for (int i = 0; i < keys.length; i++) {
            long current = amount(village, keys[i]), need = amount(village, minimum[i]);
            int y = b.y() + (layout.compact() ? 14 : 24) + i * step;
            String label = t(HUB + labels[i], current + (level >= 10 ? "" : " / " + need));
            d.text(label, b.x(), y, b.w(), 1F, current >= need ? GREEN : BLUE);
            progress(d, b.x(), y + (step + 7) / 2, b.w(), current, need, current >= need ? GREEN : CYAN);
        }
        String cost = level >= 10 ? t(HUB + "max_level") : t(HUB + "upgrade_cost", amount(village, "nextUpgradeCost"));
        d.text(cost, b.x(), bottom(left).y() - (layout.compact() ? 13 : 21), b.w(), 1F, GOLD);
        String employment = workforce() + (flag(village, "bonusActive") ?
                " · " + t(HUB + "unemployment_bonus", number(village, "qtyBonusPct")) : "");
        d.text(employment, b.x(), bottom(left).y() - (layout.compact() ? 25 : 40), b.w(), 1F, BLUE);

        Box project = right.inset(6);
        var build = JsonLite.asObject(village.get("activeBuild"));
        var desire = JsonLite.asObject(village.get("expansionDesire"));
        List<String> stations = JsonLite.getStringList(village, "treraStations");
        int logistics = bottom(right).y() - (layout.compact() ? 16 : stations.isEmpty() ? 27 : 47);
        if (build != null) {
            int pct = number(build, "progressPct");
            String projectName = t("project.mnera." + value(build, "projectType").toLowerCase(Locale.ROOT));
            d.text(t("gui.mnera.expansion.building", projectName, pct),
                    project.x(), project.y() + 2, project.w(), 1F, CYAN);
            progress(d, project.x(), project.y() + 19, project.w(), pct, 100, GREEN);
        } else if (desire != null) {
            String label = t("project.mnera." + value(desire, "projectType").toLowerCase(Locale.ROOT));
            d.text(label + " · " + amount(desire, "budget") + " UC", project.x(), project.y() + 1, project.w(), 1F, GOLD);
            drawMaterials(d, desire, project.row(15, logistics - project.y() - 19));
        } else {
            empty(d, project.row(0, logistics - project.y()), t("gui.mnera.expansion.none"));
        }
        d.rect(project.x(), logistics - 3, project.w(), 1, BORDER);
        List<String> stationNames = stations.stream().map(host::station).toList();
        if (stationNames.isEmpty()) {
            d.text(t(TERM + "no_trera"), project.x(), logistics + 2, project.w(), 1F, MUTED);
        } else {
            d.text(t(TERM + "trera_nearby", stationNames.get(0)), project.x(), logistics + 2, project.w(), 1F, CYAN);
            if (!layout.compact()) for (int i = 1; i < Math.min(3, stations.size()); i++) {
                d.text(stationNames.get(i), project.x(), logistics + 2 + i * 13, project.w(), 1F, BLUE);
            }
            tips.add(new Tip(project.row(logistics - project.y(), bottom(right).y() - logistics), stationNames));
        }
    }

    private void drawMaterials(Display d, Map<String, Object> desire, Box area) {
        var required = JsonLite.asObject(desire.get("required"));
        var delivered = JsonLite.asObject(desire.get("delivered"));
        if (required == null || required.isEmpty()) return;
        var info = new ArrayList<String>();
        int columns = required.size() * 17 > area.h() && area.w() >= 200 ? 2 : 1;
        int lines = (required.size() + columns - 1) / columns;
        int h = Math.min(28, area.h() / lines);
        for (String id : required.keySet()) {
            int i = info.size();
            int need = number(required, id), have = number(delivered, id);
            String line = d.itemName(id) + "  " + have + "/" + need;
            info.add(line);
            if (h < 10 && i >= area.h() / 10 * columns) continue;
            Box row = area.part(i % columns, columns, 4).row(i / columns * Math.max(h, 10), Math.max(h, 10));
            boolean icon = h >= 17;
            if (icon) d.item(id, row.x(), row.midY() - 8);
            int offset = icon ? 20 : 0;
            d.text(line, row.x() + offset, row.midY() - 4, row.w() - offset, 1F, have >= need ? GREEN : GOLD);
        }
        tips.add(new Tip(area, info));
    }

    private String profession(Map<String, Object> row) {
        return host.profession(value(row, "professionId"), value(row, "archetype"), value(row, "displayNameFallback"));
    }

    private void drawAid(Display d) {
        Box left = growthCard(0), right = growthCard(1);
        frame(d, left, INK, BORDER);
        frame(d, right, INK, BORDER);
        Box b = left.inset(6);
        boolean bonus = flag(village, "bonusActive");
        d.text(workforce(), b.x(), b.y() + 2, b.w(), 1F, bonus ? GREEN : ICE);
        String label = bonus ? t(AID + "bonus_active", number(village, "qtyBonusPct"))
                : t(AID + "bonus_inactive", number(village, "lowUnempThresholdPct"));
        d.text(label, b.x(), b.y() + (layout.compact() ? 15 : 24), b.w(), 0.95F, bonus ? GREEN : MUTED);
        String rate = String.format(Locale.ROOT, "%.2f", JsonLite.getDouble(village, "gatherSpeedMult", 1));
        d.text(t(AID + "gather_rate", rate, number(village, "unemployedCount")),
                b.x(), b.y() + (layout.compact() ? 28 : 48), b.w(), 1F, CYAN);
        var wm = workplace();
        if (!wm.isEmpty()) {
            Box choice = aidChoice();
            d.item(value(wm, "workstationBlockId"), choice.x() + 22, choice.midY() - 8);
            d.text(profession(wm), choice.x() + 42, choice.midY() - 4, choice.w() - 66, 1F, ICE);
            long cost = amount(wm, large ? "costLargeUc" : "costSmallUc");
            int y = choice.bottom() + (layout.compact() ? 7 : 17);
            d.text(t(AID + "quote", cost, VillageRecord.aidTreasuryShare(cost)),
                    b.x(), y, b.w(), 1F, allowed() ? GOLD : RED);
            String notice = flag(wm, "aidLimitReached") ? t("status.mnera.aid.profession_limit",
                    WorkplaceCatalog.MAX_AID_BUILDS_PER_PROFESSION) : flag(village, "depopPaused")
                    ? t(HUB + "paused_depopulated") : !powered(UPGRADE) ? t(TERM + "low_power") : "";
            String benefit = HubPages.aidBenefit(d, value(wm, "professionId"), large);
            if (!notice.isEmpty() || !benefit.isEmpty()) {
                String line = notice.isEmpty() ? benefit : notice;
                int lineY = bottom(left).y() - 15;
                if (lineY >= y + 10) d.text(line, b.x(), lineY, b.w(), 1F, notice.isEmpty() ? CYAN : RED);
                tip(choice, line);
                tip(bottom(left), line);
            }
        }
        d.text(t(AID + "queue_header", queue.size(), number(village, "maxAidQueue")),
                right.x() + 7, right.y() + 6, right.w() - 14, 1F, CYAN);
        if (queue.isEmpty()) empty(d, right, t(AID + "queue_empty"));
        for (int i = 0; i < Math.min(3, queue.size()); i++) {
            var project = queue.get(i);
            Box r = aidRow(i);
            String state = value(project, "status").toLowerCase(Locale.ROOT);
            boolean blocked = state.equals("no_site") || state.equals("blocked");
            int color = blocked ? RED : state.equals("building") ? GREEN : GOLD;
            frame(d, r, blocked ? 0xFF281B15 : 0xFF102639, blocked ? RED : BORDER);
            int pct = number(project, "progressPct");
            int w = r.w() - 8 - (flag(project, "canCancel") ? cancel(r).w() + 4 : 0);
            String name = profession(project) + ("LARGE".equals(project.get("size")) ? " [L]" : " [S]");
            if (r.h() > 44) {
                d.item(value(project, "workstationBlockId"), r.x() + 5, r.midY() - 9);
                d.text(name, r.x() + 26, r.midY() - 12, w - 22, 1F, ICE);
                d.text(t(AID + "status." + state, pct), r.x() + 26, r.midY() + 2, w - 22, 1F, color);
            } else {
                d.text(name, r.x() + 4, r.midY() - 11, w, 1F, ICE);
                d.text(t(AID + "status." + state, pct), r.x() + 4, r.midY() + 1, w, 1F, color);
            }
            progress(d, r.x() + 3, r.bottom() - 5, r.w() - 6, pct, 100, color);
            var required = JsonLite.asObject(project.get("requiredMaterials"));
            var gathered = JsonLite.asObject(project.get("gatheredMaterials"));
            if (required == null || required.isEmpty()) continue;
            List<String> materials = new ArrayList<>();
            materials.add(t(AID + "materials_tooltip"));
            for (String id : required.keySet()) {
                materials.add(d.itemName(id) + "  " + number(gathered, id) + "/" + number(required, id));
            }
            tips.add(new Tip(r.col(0, w + 4), materials));
        }
    }

    /** Handles non-widget row interactions before the native container click handler. */
    public boolean click(double x, double y, boolean shift) {
        if ((layout.rail() || choosing) && railBox().contains(x, y)) {
            for (int i = 0; i < railRows(); i++) {
                int index = railPage * railRows() + i;
                if (index < villages.size() && railRow(i).contains(x, y)) {
                    changeVillage(index);
                    return true;
                }
            }
        }
        if (choosing || tab != 0) return false;
        if (basket.contains(x, y)) {
            String request = basket.click(x, y, shift);
            if (request != null) host.send(Command.SETTLE_BASKET, request, 0);
            if (!basket.active()) host.rebuild();
            return true;
        }
        if (shift && !picker.picking() && powered(TRADE)) for (var o : offers) {
            if (!o.action().contains(x, y)) continue;
            int left = number(o.data(), "totalQty") - number(o.data(), "fulfilledQty");
            if (left > 0 && (o.sells() || amount(village, "villageBalance") >= amount(o.data(), "unitPrice"))) {
                host.send(o.sells() ? Command.BUY_ORDER : Command.SELL_ORDER, value(o.data(), "id"), Math.min(64, left));
            }
            return true;
        }
        return false;
    }

    /** Routes wheel input to the list under the pointer. */
    public boolean scroll(double x, double y, double vertical) {
        if (vertical == 0) return false;
        int delta = vertical < 0 ? 1 : -1;
        if ((layout.rail() || choosing) && railBox().contains(x, y)) changeRailPage(delta);
        else if (choosing || !layout.content().contains(x, y)) return false;
        else if (tab == 0 && basket.active()) basket.scroll(delta);
        else if (tab == 0) changeOrderPage(delta);
        else if (tab == 1) stockPage = clamp(stockPage + delta, stockPages);
        else if (tab == 4) services.step(host, delta);
        else return false;
        return true;
    }
}
