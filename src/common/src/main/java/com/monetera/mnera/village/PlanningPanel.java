package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.IndustryPanel.Display;
import com.monetera.mnera.village.TerminalLayout.Box;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Shared native-pixel survey, permissions and reservations for all three entry points. */
public final class PlanningPanel {
    private static final String K = "gui.mnera.land.";
    private static final int ICE = 0xFFE6F3FF,
            AQUA = 0xFF76E1FF,
            BLUE = 0xFFACCEE6,
            GOLD = 0xFFFFCF72,
            GREEN = 0xFF85F1AC,
            RED = 0xFFFF9B7D,
            DARK = 0xFF0D1D2B;

    private record Hit(Box box, String action) {}

    private final List<Hit> hits = new ArrayList<>();
    private int page, index;
    private String deleting = "";
    private Display display;
    private int mx, my;

    /** Clears local confirmation when switching villages. */
    public void reset() {
        hits.clear();
        page = index = 0;
        sitePage = -1;
        reviewing = "";
        deleting = "";
    }

    /** The same hit shapes are used by the live client exercise. */
    public int[] point(String action) {
        for (Hit hit : hits)
            if (hit.action.equals(action) || hit.action.startsWith(action + "/"))
                return new int[] {hit.box.x() + hit.box.w() / 2, hit.box.midY()};
        return null;
    }

    /** Local navigation never edits a saved reservation. */
    public boolean click(double x, double y, Consumer<String> send) {
        for (var hit : hits) {
            if (!hit.box.contains(x, y)) continue;
            String cmd = hit.action;
            hits.clear();
            if (cmd.startsWith("review/")) {
                reviewing = cmd.substring("review/".length());
                return true;
            }
            reviewing = "";
            if (cmd.equals("dismiss")) return true;
            if (cmd.startsWith("delete/") && !deleting.equals(cmd)) {
                deleting = cmd;
                return true;
            }
            deleting = "";
            switch (cmd) {
                case "sites" -> sitePage = 0;
                case "bill" -> sitePage = -1;
                case "lots_prev" -> sitePage--;
                case "lots_next" -> sitePage++;
                case "home" -> page = 0;
                case "rules" -> page = 1;
                case "list" -> page = 2;
                case "back" -> index--;
                case "forward" -> index++;
                default -> send.accept(cmd);
            }
            return true;
        }
        return false;
    }

    private static String str(Map<String, Object> row, String key) {
        return JsonLite.getString(row, key, "");
    }

    private static int num(Map<String, Object> row, String key) {
        return JsonLite.getInt(row, key, 0);
    }

    private String tr(String key, Object... args) {
        return display.translate(K + key, args);
    }

    private void button(Box b, String text, String command, boolean on, int color) {
        if (on) hits.add(new Hit(b, command));
        display.rect(
                b.x(), b.y(), b.w(), b.h(), on ? b.contains(mx, my) ? ICE : color : 0xFF3B5064);
        display.rect(
                b.x() + 1,
                b.y() + 1,
                b.w() - 2,
                b.h() - 2,
                on ? color == GREEN ? 0xFF175240 : color == RED ? 0xFF592F32 : 0xFF1C394E : DARK);
        int w = text.codePoints().map(c -> c < 128 ? 6 : 9).sum();
        int pad = Math.max(2, (b.w() - w) / 2);
        display.text(text, b.x() + pad, b.midY() - 4, b.w() - pad - 2, 1, on ? ICE : 0xFF71899D);
    }

    private void line(Box box, int i, int count, String label, int color) {
        var b = box.band(i, count, 0);
        display.text(label, b.x() + 4, b.midY() - 4, b.w() - 8, 1F, color);
    }

    private String dimensions(Map<String, Object> box) {
        return num(box, "w")
                + "×"
                + num(box, "d")
                + "   X "
                + num(box, "x")
                + "  Y "
                + num(box, "y")
                + "  Z "
                + num(box, "z");
    }

    private void drawMap(Box map, Map<String, Object> data, Map<String, Object> current, int tint) {
        display.rect(map.x() - 1, map.y() - 1, map.w() + 2, map.h() + 2, 0xFF47647D);
        display.rect(map.x(), map.y(), map.w(), map.h(), 0xFF0A1620);
        for (int i = 1; i < 8; i++) {
            display.rect(map.x() + i * map.w() / 8, map.y(), 1, map.h(), 0xFF1C3246);
            display.rect(map.x(), map.y() + i * map.h() / 8, map.w(), 1, 0xFF1C3246);
        }
        var plots = JsonLite.asArray(data.get("plots"));
        if (plots != null)
            for (Object entry : plots) {
                var plot = JsonLite.asObject(entry);
                if (plot != null)
                    mapPlot(map, data, plot, str(plot, "use").equals("EXCLUDE") ? RED : AQUA);
            }
        if (current != null) mapPlot(map, data, current, tint);
        int x = map.x() + map.w() / 2, y = map.midY();
        display.rect(x - 3, y - 1, 7, 3, ICE);
        display.rect(x - 1, y - 3, 3, 7, ICE);
        display.rect(x - 1, y - 1, 3, 3, 0xFFCD8C1A);
        display.text("N", map.x() + 3, map.y() + 3, 8, .86F, BLUE);
    }

    private void mapPlot(Box map, Map<String, Object> data, Map<String, Object> box, int tint) {
        double scale = (map.w() - 6) / (2.0 * (num(data, "radius") + 8));
        int x =
                map.x()
                        + map.w() / 2
                        + (int) Math.round((num(box, "x") - num(data, "hubX")) * scale);
        int z = map.midY() + (int) Math.round((num(box, "z") - num(data, "hubZ")) * scale);
        int w = Math.max(4, (int) Math.round(num(box, "w") * scale)),
                d = Math.max(4, (int) Math.round(num(box, "d") * scale));
        x = Math.min(map.right() - w, Math.max(map.x(), x));
        z = Math.min(map.bottom() - d, Math.max(map.y(), z));
        display.rect(x, z, w, d, tint);
        display.rect(x + 1, z + 1, w - 2, d - 2, 0xFF193243);
    }

    /** Draws a survey at a physical beacon or inside the Growth page. */
    public void draw(
            Display d, Box area, Map<String, Object> data, boolean beacon, int mouseX, int mouseY) {
        hits.clear();
        display = d;
        mx = mouseX;
        my = mouseY;
        try {
            if (JsonLite.getBoolean(data,"merchant",false)) merchant(d,area,data);
            else render(d, area, data, beacon);
        } finally {
            display = null;
        }
    }

    private void merchant(Display d, Box b, Map<String,Object> data) {
        String key = "gui.mnera.shop.";
        d.rect(b.x(),b.y(),b.w(),b.h(), DARK);
        d.text(str(data,"town"), b.x()+4,b.y()+4,b.w()/2-5,1,AQUA);
        d.text(d.translate(key+"cash", JsonLite.getLong(data,"money",0)), b.x()+b.w()/2,b.y()+4,b.w()/2-5,1,GOLD);
        int y=b.y()+18;
        var rows=JsonLite.asArray(data.get("lines"));
        if (rows==null) return;
        for (Object value : rows) {
            var r=JsonLite.asObject(value);
            var args=JsonLite.getStringList(r,"args").stream().map(s -> s.startsWith("@") ?
                    d.translate(key+s.substring(1)) : s.startsWith("$") ? d.itemName(s.substring(1)) : s).toArray();
            String text=d.translate(key+str(r,"text"),args), action=str(r,"action");
            if (action.isEmpty()) d.text(text,b.x()+4,y+4,b.w()-8,1,BLUE);
            else button(new Box(b.x()+3,y,b.w()-6,17),text,action,true,
                    str(r,"text").equals("cancel") || str(r,"text").equals("reissue") ? RED : AQUA);
            y+=18;
        }
        d.text(d.translate(key+str(data,"notice")),b.x()+4,b.bottom()-15,b.w()-8,.92F,GREEN);
    }

    private String reviewing = "";
    private int sitePage = -1;

    private String moveText(String key, Object... args) {
        return display.translate("gui.mnera.move." + key, args);
    }

    private void drawOldSites(Box area, List<Object> sites) {
        int x = area.x(), y = area.y(), w = area.w();
        int pages = Math.max(1, (sites.size() + 4) / 5);
        sitePage = Math.min(sitePage, pages - 1);
        display.text(moveText("details"), x + 5, y + 24, w - 8, 1, BLUE);
        for (int r = 0; r < 5 && 5 * sitePage + r < sites.size(); r++) {
            int i = 5 * sitePage + r;
            var row = JsonLite.asArray(sites.get(i));
            if (row == null || row.size() != 5) continue;
            int top = y + 38 + r * 21;
            boolean remove = "DISMANTLE".equals(row.get(4)), keep = "KEEP".equals(row.get(4));
            int color = remove ? GOLD : GREEN;
            display.rect(x + 3, top, w - 6, 20, (r & 1) == 0 ? 0xFF173147 : 0xFF122636);
            display.rect(x + 3, top, 2, 20, color);
            display.text(moveText(row.get(3).toString()), x + 9, top + 6, 43, 1, ICE);
            display.text(
                    row.get(0) + ", " + row.get(1) + ", " + row.get(2),
                    x + 55,
                    top + 6,
                    104,
                    1,
                    BLUE);
            display.text(
                    moveText(remove ? "scheduled" : keep ? "kept" : "protected"),
                    x + 162,
                    top + 6,
                    w - 233,
                    1,
                    color);
            if (remove || keep)
                button(
                        new Box(x + w - 69, top + 1, 64, 18),
                        moveText(remove ? "keep_lot" : "revert"),
                        (remove ? "keep/" : "revert/") + i,
                        true,
                        remove ? GREEN : BLUE);
        }
        int bottom = y + area.h() - 21;
        button(new Box(x + 3, bottom, 93, 19), moveText("bill"), "bill", true, BLUE);
        button(new Box(x + w - 115, bottom, 29, 19), "<", "lots_prev", sitePage > 0, BLUE);
        display.text((sitePage + 1) + " / " + pages, x + w - 76, bottom + 6, 42, 1, ICE);
        button(new Box(x + w - 33, bottom, 29, 19), ">", "lots_next", sitePage + 1 < pages, BLUE);
    }

    private void drawMove(Box area, Map<String, Object> data) {
        var d = display;
        int x = area.x(), y = area.y(), w = area.w();
        boolean arrival = JsonLite.getBoolean(data, "arrival", false);
        String ticket = str(data, "ticket");
        boolean ready = !ticket.isEmpty();
        boolean confirm = ready && ticket.equals(reviewing);
        String reason = str(data, "reason");
        d.rect(x, y, w, area.h(), DARK);
        d.rect(x, y, w, 19, 0xFF183749);
        d.item("mnera:relocation_beacon", x + 2, y + 1);
        String town = str(data, "village");
        String phase = moveText(arrival ? "arrival" : "departure");
        d.text(
                town.isBlank() ? phase : town + "   Lv." + num(data, "level") + "   " + phase,
                x + 22,
                y + 6,
                w - 96,
                1,
                AQUA);
        boolean many = num(data, "villages") > 1;
        if (many)
            button(new Box(x + w - 69, y + 1, 68, 17), moveText("switch"), "village", true, BLUE);
        else if (!town.isEmpty())
            d.text(d.translate("biome.mnera." + str(data, "old")), x + w - 64, y + 6, 60, 1, GOLD);
        var sites = JsonLite.asArray(data.get("oldSites"));
        if (sites == null || sites.isEmpty()) sitePage = -1;
        if (sitePage >= 0) {
            drawOldSites(area, sites);
            return;
        }
        if (!data.containsKey("people")) {
            d.text(moveText(reason), x + 8, y + 47, w - 16, 1, RED);
            d.text(moveText("where"), x + 8, y + 76, w - 16, 1, BLUE);
            d.text(moveText("recover"), x + 8, y + 94, w - 16, 1, BLUE);
        } else {
            if (data.containsKey("demolish")) {
                d.text(
                        moveText("counted", num(data, "people"), num(data, "buildings")),
                        x + 5,
                        y + 24,
                        135,
                        1,
                        ICE);
                d.text(moveText("remove", num(data, "demolish")), x + 143, y + 24, 65, 1, GOLD);
                d.text(
                        moveText("leave", num(data, "preserve")),
                        x + 211,
                        y + 24,
                        w - 215,
                        1,
                        GREEN);
            } else {
                d.text(
                        moveText(
                                "totals",
                                num(data, "people"),
                                num(data, "buildings"),
                                num(data, "homes")),
                        x + 5,
                        y + 24,
                        w - 10,
                        1,
                        ICE);
            }
            if (arrival) {
                int scale = num(data, "radius");
                int m = x + w - 97;
                d.rect(m, y + 39, 94, 94, 0xFF193548);
                for (int i = 1; i < 8; i++) {
                    d.rect(m + 94 * i / 8, y + 39, 1, 94, 0xFF24465C);
                    d.rect(m, y + 39 + 94 * i / 8, 94, 1, 0xFF24465C);
                }
                d.rect(m + 45, y + 84, 5, 5, GOLD);
                if (scale > 0)
                    for (Object item : JsonLite.asArray(data.get("lots"))) {
                        var row = JsonLite.asArray(item);
                        if (row == null || row.size() != 5) continue;
                        int[] c = row.stream().mapToInt(a -> ((Number) a).intValue()).toArray();
                        d.rect(
                                m + 47 + 46 * c[0] / scale,
                                y + 86 + 46 * c[1] / scale,
                                Math.max(2, 46 * c[2] / scale),
                                Math.max(2, 46 * c[3] / scale),
                                c[4] == 1 ? AQUA : GREEN);
                    }
                String local = d.translate("biome.mnera." + str(data, "local"));
                String old = d.translate("biome.mnera." + str(data, "old"));
                boolean keep = JsonLite.getBoolean(data, "original", false);
                d.text(
                        "X " + num(data, "x") + "   Y " + num(data, "y") + "   Z " + num(data, "z"),
                        x + 5,
                        y + 42,
                        w - 108,
                        1,
                        BLUE);
                d.text(moveText("destination", local), x + 5, y + 58, w - 108, 1, ICE);
                button(
                        new Box(x + 4, y + 72, w - 108, 19),
                        moveText(keep ? "keep" : "adapt", keep ? old : local),
                        "theme",
                        !confirm,
                        BLUE);
                d.text(moveText("key"), x + 5, y + 99, w - 108, 1, AQUA);
                d.text(
                        moveText(
                                confirm
                                        ? "confirm_land"
                                        : reason.equals("ready") ? "land" : reason),
                        x + 5,
                        y + 119,
                        w - 107,
                        1,
                        ready ? GOLD : RED);
            } else if (data.containsKey("fee")) {
                long fee = JsonLite.getLong(data, "fee", 0),
                        balance = JsonLite.getLong(data, "balance", 0);
                d.text(
                        moveText("fee", fee, balance),
                        x + 5,
                        y + 39,
                        w - 10,
                        1,
                        balance < fee ? RED : GOLD);
                String[] fields = {"log", "plank", "stone", "glass", "wool"};
                var need = JsonLite.asArray(data.get("need"));
                var store = JsonLite.asArray(data.get("store"));
                var bag = JsonLite.asArray(data.get("bag"));
                var recovered = JsonLite.asArray(data.get("recovered"));
                int[] cols = {5, 61, 111, 165, 212, w - 2};
                String[] headers = {"material", "reclaimed", "warehouse", "bag", "missing"};
                d.rect(x + 3, y + 52, w - 6, 13, 0xFF193548);
                for (int i = 0; i < headers.length; i++) {
                    d.text(
                            moveText(headers[i]),
                            x + cols[i],
                            y + 54,
                            cols[i + 1] - cols[i] - 2,
                            1,
                            i == 1 ? AQUA : BLUE);
                }
                for (int i = 0; i < fields.length; i++) {
                    int top = y + 67 + i * 12;
                    int total = ((Number) need.get(i)).intValue();
                    int reuse = recovered == null ? 0 : ((Number) recovered.get(i)).intValue();
                    int stock = ((Number) store.get(i)).intValue(),
                            bagged = ((Number) bag.get(i)).intValue();
                    int shortage = total - reuse - stock - bagged;
                    d.text(moveText(fields[i]), x + cols[0], top, 54, 1, ICE);
                    d.text(String.valueOf(reuse), x + cols[1], top, 48, 1, AQUA);
                    d.text(String.valueOf(stock), x + cols[2], top, 52, 1, BLUE);
                    d.text(String.valueOf(bagged), x + cols[3], top, 45, 1, BLUE);
                    d.text(
                            shortage + " / " + total,
                            x + cols[4],
                            top,
                            w - cols[4] - 4,
                            1,
                            shortage > 0 ? RED : GREEN);
                }
                d.text(
                        moveText(confirm ? "confirm_move" : ready ? "note" : reason),
                        x + 5,
                        y + 130,
                        w - 8,
                        1,
                        ready ? GOLD : RED);
            } else d.text(moveText(reason), x + 6, y + 78, w - 12, 1, RED);
        }
        int bottom = y + area.h() - 21;
        boolean details = sites != null && !sites.isEmpty() && !confirm;
        if (details)
            button(new Box(x + 75, bottom, 78, 19), moveText("sites"), "sites", true, AQUA);
        button(
                new Box(x + 3, bottom, details ? 69 : 92, 19),
                moveText(confirm ? "back" : "refresh"),
                confirm ? "dismiss" : "probe",
                true,
                BLUE);
        button(
                new Box(x + (details ? 156 : 99), bottom, w - (details ? 159 : 102), 19),
                moveText(confirm ? (arrival ? "build" : "pay") : (arrival ? "locate" : "check")),
                (confirm ? "commit/" : "review/") + ticket,
                ready,
                confirm ? RED : GREEN);
    }

    private void render(Display d, Box area, Map<String, Object> data, boolean beacon) {
        if (data == null) data = Map.of();
        if (beacon && JsonLite.getBoolean(data, "move", false)) {
            drawMove(area, data);
            return;
        }
        boolean manage = JsonLite.getBoolean(data, "manager", false);
        boolean wide = area.h() >= 121;
        int h = area.h() < 90 ? 13 : wide ? 19 : 16;
        Box head = area.row(0, h),
                body = area.row(h + 2, area.h() - 2 * h - 4),
                foot = area.row(area.h() - h, h);
        d.rect(body.x(), body.y(), body.w(), body.h(), DARK);
        if (!manage) {
            line(body, 0, 1, tr(beacon ? "no_village" : "owner"), GOLD);
            return;
        }
        int rev = num(data, "revision");
        if (page == 1 && !beacon) {
            line(head, 0, 1, tr("permissions"), AQUA);
            var opts = JsonLite.asArray(data.get("options"));
            String[] labels = {"move", "forest", "grade", "support"};
            for (int i = 0; i < 4; i++) {
                Box b = body.inset(2).part(i % 2, 2, 4).band(i / 2, 2, 2);
                boolean active =
                        opts != null && opts.size() > i && Boolean.TRUE.equals(opts.get(i));
                button(
                        b,
                        tr(labels[i]) + "  " + tr(active ? "on" : "off"),
                        "switch/" + rev + "/" + i,
                        true,
                        active ? GREEN : BLUE);
            }
            button(foot.part(0, 3, 3), tr("back"), "home", true, AQUA);
            line(
                    foot.col(foot.w() / 3 + 4, foot.w() * 2 / 3 - 4),
                    0,
                    1,
                    tr("protected_hint"),
                    BLUE);
            return;
        }
        if (page == 2 && !beacon) {
            var plots = JsonLite.asArray(data.get("plots"));
            int size = plots == null ? 0 : plots.size();
            index = Math.max(0, Math.min(index, size - 1));
            button(head.part(0, 4, 2), "<", "back", index > 0, BLUE);
            line(head.part(1, 4, 2), 0, 1, (size == 0 ? 0 : index + 1) + " / " + size, ICE);
            button(head.part(2, 4, 2), ">", "forward", index + 1 < size, BLUE);
            button(head.part(3, 4, 2), tr("back"), "home", true, AQUA);
            if (size == 0) {
                line(body, 0, 1, tr("empty"), BLUE);
                return;
            }
            var plot = JsonLite.asObject(plots.get(index));
            String key = str(plot, "key");
            String title = tr(str(plot, "use").toLowerCase(Locale.ROOT));
            if (key.startsWith("aid/")) {
                String[] parts = key.split("/", 3);
                if (parts.length == 3) {
                    String label = CivicProject.langKey(parts[1]);
                    if (label.isBlank())
                        label = "entity.minecraft.villager." + parts[1].replace("minecraft:", "");
                    title +=
                            "   "
                                    + d.translate(label)
                                    + " · "
                                    + tr(parts[2].toLowerCase(Locale.ROOT));
                }
            } else if (!key.isEmpty()) title += "   " + d.translate(VillageIds.projectLabel(key));
            line(body, 0, 3, title, AQUA);
            line(body, 1, 3, dimensions(plot), ICE);
            line(body, 2, 3, tr("release_hint"), BLUE);
            String remove = "delete/" + rev + "/" + index;
            button(foot.part(0, 2, 3), tr("locate"), "locate/" + rev + "/" + index, true, AQUA);
            button(
                    foot.part(1, 2, 3),
                    tr(remove.equals(deleting) ? "release_yes" : "release"),
                    remove,
                    true,
                    RED);
            return;
        }
        String kind = str(data, "kind"), title = str(data, "title");
        if (title.isEmpty()) title = K + "tab";
        int groupWidth = Math.min(93, head.w() / 4);
        button(head.col(0, groupWidth), tr(kind.isEmpty() ? "group" : kind), "group", true, BLUE);
        button(head.col(groupWidth + 3, h + 4), "<", "prev", true, BLUE);
        button(head.col(head.w() - h - 4, h + 4), ">", "next", true, BLUE);
        String translated = d.translate(title);
        if (translated.equals(title) && !str(data, "fallback").isBlank())
            translated = str(data, "fallback");
        String suffix =
                str(data, "size").isEmpty()
                        ? ""
                        : " · " + tr(str(data, "size").toLowerCase(Locale.ROOT));
        line(
                head.col(groupWidth + h + 9, head.w() - groupWidth - 2 * h - 15),
                0,
                1,
                translated + suffix,
                GOLD);
        String state = str(data, "state"), reason = str(data, "reason");
        int color =
                switch (state) {
                    case "adjust" -> GOLD;
                    case "ready" -> GREEN;
                    case "reserved" -> AQUA;
                    default -> RED;
                };
        var box = JsonLite.asObject(data.get("box"));
        boolean zone = "zone".equals(kind);
        int lines = body.h() >= 74 ? 6 : 4;
        if (body.w() >= 372 && body.h() >= 94) {
            int side = Math.min(body.h() - 8, body.w() / 4);
            Box map = new Box(body.right() - side - 4, body.midY() - side / 2, side, side);
            drawMap(map, data, box, color);
            body = body.col(0, body.w() - side - 8);
            if (box != null) hits.add(new Hit(map, "view"));
        }
        d.rect(body.x(), body.y(), 2, body.h(), state.isEmpty() ? AQUA : color);
        if (beacon)
            button(
                    body.col(4, Math.min(136, body.w() / 3)).row(2, Math.min(17, body.h() / lines)),
                    str(data, "village") + "  ▸",
                    "village",
                    num(data, "villages") > 1,
                    AQUA);
        var top =
                beacon
                        ? body.col(
                                Math.min(136, body.w() / 3) + 6,
                                body.w() - Math.min(136, body.w() / 3) - 6)
                        : body;
        String mode = JsonLite.getBoolean(data, "manual", false) ? tr("post") : tr("automatic");
        line(
                top,
                0,
                lines,
                mode
                        + "   "
                        + tr("range", num(data, "radius"))
                        + "    "
                        + (zone
                                ? num(data, "span") + "×" + num(data, "span")
                                : "Lv."
                                        + num(data, "level")
                                        + "  "
                                        + (str(data, "face").isBlank()
                                                ? ""
                                                : tr(str(data, "face").toLowerCase(Locale.ROOT)))),
                BLUE);
        if (kind.isEmpty()) {
            line(body, 1, lines, tr("start"), GOLD);
            line(body, 2, lines, tr("hint"), ICE);
            line(body, 3, lines, reason.isEmpty() ? tr("explain") : tr(reason), BLUE);
        } else {
            String info =
                    box == null
                            ? tr("counts", num(data, "direct"), num(data, "work"))
                            : dimensions(box);
            line(body, 1, lines, info, ICE);
            String status = reason.isBlank() ? tr(state) : tr(reason, num(data, "level"));
            if (!str(data, "block").isBlank()) status += "   " + str(data, "block");
            line(
                    body,
                    2,
                    lines,
                    status,
                    reason.isBlank() ? color : state.equals("reserved") ? AQUA : RED);
            String details =
                    tr(
                            "detail",
                            num(data, "lights"),
                            num(data, "trees"),
                            num(data, "height"),
                            num(data, "piles"),
                            num(data, "roads"),
                            JsonLite.getLong(data, "cost", 0));
            var rejected = JsonLite.asObject(data.get("rejected"));
            String why =
                    rejected == null
                            ? ""
                            : rejected.entrySet().stream()
                                    .sorted(
                                            (a, b) ->
                                                    Integer.compare(
                                                            ((Number) b.getValue()).intValue(),
                                                            ((Number) a.getValue()).intValue()))
                                    .limit(3)
                                    .map(e -> tr("reason_" + e.getKey()) + " " + e.getValue())
                                    .collect(java.util.stream.Collectors.joining("   "));
            line(
                    body,
                    3,
                    lines,
                    zone ? tr("zone_hint") : state.equals("blocked") || box == null ? why : details,
                    BLUE);
            if (lines > 4) {
                line(
                        body,
                        4,
                        lines,
                        zone
                                ? tr("zone_rule")
                                : tr("counts", num(data, "direct"), num(data, "work"))
                                        + "   "
                                        + why,
                        BLUE);
                line(
                        body,
                        5,
                        lines,
                        beacon
                                ? tr("confirm_at_hub")
                                : zone
                                        ? tr("zone_rule")
                                        : tr("budget", JsonLite.getLong(data, "fee", 0)),
                        GOLD);
            }
        }
        if (beacon) {
            button(
                    foot.part(0, 3, 3),
                    tr(zone ? "resize" : "rotate"),
                    zone ? "size" : "rotate",
                    true,
                    BLUE);
            button(foot.part(1, 3, 3), tr("probe"), "probe", true, AQUA);
            button(foot.part(2, 3, 3), tr("view"), "view", box != null, GREEN);
        } else {
            button(foot.part(0, 5, 2), tr("auto"), "auto", true, BLUE);
            button(foot.part(1, 5, 2), tr("probe"), "probe", true, AQUA);
            button(foot.part(2, 5, 2), tr("rules"), "rules", true, BLUE);
            button(foot.part(3, 5, 2), tr("list"), "list", true, BLUE);
            String ticket = str(data, "ticket");
            button(
                    foot.part(4, 5, 2),
                    tr(zone ? "zone_confirm" : "confirm"),
                    "confirm/" + ticket,
                    !ticket.isEmpty(),
                    GREEN);
            if (box != null) {
                hits.add(new Hit(body, "view"));
            }
        }
    }
}
