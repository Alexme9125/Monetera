package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Shared, read-only weekly market display. All figures come from server settlement. */
public final class MarketBoard {
    private static final String KEY = "gui.mnera.market.";
    private static final int TEXT = 0xFFEAF5FF;
    private static final int MUTE = 0xFF98B5CB;
    private static final int GOLD = 0xFFFFCD65;
    private static final int AQUA = 0xFF49ECDB;
    private static final int UP = 0xFFFF9875;
    private static final int DOWN = 0xFF79C9FF;
    private static final int CALM = 0xFF8BEBB3;

    private MarketBoard() {}

    /** Builds a bounded view used by local hubs and selected villages on handheld terminals. */
    public static Map<String, Object> snapshot(MacroEconomyEngine economy, VillageRecord village,
            MneraConfig config, String season, int tier, long gameTime) {
        var view = new LinkedHashMap<String, Object>();
        var week = economy.marketWeek();
        var employment = village.getEmploymentStats();
        view.put("cpi", economy.computeCpi());
        view.put("target", week.target());
        view.put("ordinary", week.ordinary());
        view.put("eventFactor", week.eventMultiplier());
        view.put("issuance", week.netIssuance());
        view.put("trade", week.tradeBalance());
        view.put("change", week.change());
        view.put("supply", economy.totalMoneySupply());
        view.put("goods", Math.round(economy.rollingGoodsCirculation()));
        view.put("history", economy.history().stream().map(MacroEconomyEngine.PriceSnapshot::cpiIndex).toList());
        view.put("biome", village.getBiomeStyle().id());
        view.put("season", season.toLowerCase(Locale.ROOT));
        view.put("tier", tier);
        view.put("funds", village.getVillageBalance());
        view.put("liquidity", economy.computeVillageLiquidityFactor(village.getLevel(), village.getVillageBalance(), false));
        view.put("unemployment", Math.round(employment.unemploymentRate() * 100));
        view.put("unemployed", employment.unemployedCount());
        view.put("workforce", employment.workforceCount());
        view.put("bonus", Math.round((employment.tradeQuantityMultiplier(config) - 1) * 100));
        var events = economy.macroEventRegistry().activeEventsAt(gameTime);
        if (!events.isEmpty()) {
            String title = events.get(0).titleKey();
            view.put("event", title.substring(0, Math.min(128, title.length())));
            view.put("events", events.size());
        }
        return view;
    }

    /** Paints a responsive market view in panel coordinates. Hover a week to read its price and change. */
    public static void draw(IndustryPanel.Display d, Map<String, Object> data, int x, int y, int w, int h,
            boolean terminal, int mx, int my) {
        if (data == null || data.isEmpty() || w < 180 || h < 70) return;
        int accent = terminal ? AQUA : GOLD;
        int border = terminal ? 0xFF255672 : 0xFF465873;
        boolean compact = h < 145 || w < 360;
        int gap = compact ? 3 : 5;
        int head = compact ? 25 : Math.min(47, h / 5 + 6);
        double index = JsonLite.getDouble(data, "cpi", 1);
        double ordinary = JsonLite.getDouble(data, "ordinary", index);
        double target = JsonLite.getDouble(data, "target", ordinary);
        double change = JsonLite.getDouble(data, "change", 0);
        String state = index < 0.75 ? "very_low" : index < 0.92 ? "low" : index <= 1.08 ? "normal"
                : index <= 1.40 ? "elevated" : index <= 1.75 ? "high" : "very_high";
        String trend = target > ordinary * 1.005 ? "rising" : target < ordinary * 0.995 ? "falling" : "flat";
        int stateColor = index < .92 ? DOWN : index > 1.08 ? UP : CALM;
        String[] labels = { "CPI · " + d.translate(KEY + state), d.translate(KEY + "change"),
                d.translate(KEY + "issuance"), d.translate(KEY + "trade") };
        String[] values = { fixed(index), percent(change), signed(JsonLite.getLong(data, "issuance", 0)),
                signed(JsonLite.getLong(data, "trade", 0)) };
        int[] colors = { stateColor, change < -0.00005 ? DOWN : change > 0.00005 ? UP : CALM, TEXT, accent };
        for (int i = 0; i < 4; i++) {
            int left = x + i * (w + gap) / 4;
            int width = (i + 1) * (w + gap) / 4 - i * (w + gap) / 4 - gap;
            frame(d, left, y, width, head, border, 0xFF102435);
            d.rect(left + 1, y + 1, 2, head - 2, colors[i]);
            int inset = compact ? 5 : 8;
            d.text(labels[i], left + inset, y + (compact ? 3 : 6), width - inset - 3, compact ? .8F : 1F, MUTE);
            int vy = y + (compact ? 13 : head / 2 + 1);
            d.text(values[i], left + inset, vy, width - inset - 3, compact ? .92F : head >= 40 ? 1.5F : 1.15F, colors[i]);
        }

        int rowY = y + head + gap;
        int height = h - head - gap;
        int side = Math.min(158, Math.max(86, w * 30 / 100));
        int chartW = w - side - gap;
        int right = x + w - side;
        chart(d, data, x, rowY, chartW, height, mx, my, accent, border);
        frame(d, right, rowY, side, height, border, 0xFF0B1D2D);
        int pad = compact ? 4 : 7;
        int width = side - 2 * pad;
        List<String> rows = new java.util.ArrayList<>();
        rows.add(d.translate(KEY + "trend", d.translate(KEY + trend)));
        rows.add(d.translate(KEY + "money", number(JsonLite.getLong(data, "supply", 0))));
        rows.add(d.translate(KEY + "volume", number(JsonLite.getLong(data, "goods", 0))));
        rows.add(d.translate(KEY + "funds", number(JsonLite.getLong(data, "funds", 0))));
        String multiplier = fixed(JsonLite.getDouble(data, "liquidity", 1));
        String env = d.translate("biome.mnera." + JsonLite.getString(data, "biome", "plains")) + " · "
                + d.translate("season.mnera." + JsonLite.getString(data, "season", "none"));
        String tier = d.translate("tier.mnera." + JsonLite.getInt(data, "tier", 0));
        String jobs = d.translate("gui.mnera.hub.unemployment", JsonLite.getInt(data, "unemployment", 0),
                JsonLite.getInt(data, "unemployed", 0), JsonLite.getInt(data, "workforce", 0));
        String bonus = d.translate(KEY + "bonus", JsonLite.getInt(data, "bonus", 0));
        if (height >= 90) {
            rows.add(d.translate(KEY + "liquidity", multiplier));
            rows.add(jobs);
            rows.add(bonus);
            rows.add(env);
            rows.add(tier);
        } else {
            rows.add(jobs + " · " + bonus);
            rows.add(env + " · T" + JsonLite.getInt(data, "tier", 0) + " · ×" + multiplier);
        }
        if (data.containsKey("event")) {
            int count = JsonLite.getInt(data, "events", 0);
            rows.add(d.translate(JsonLite.getString(data, "event", "")) + (count > 1 ? " +" + (count - 1) : ""));
        }
        int spacing = Math.min(20, (height - 4) / rows.size());
        int top = rowY + Math.max(2, (height - spacing * rows.size()) / 2);
        float scale = Math.min(1, (spacing - 1) / 10F);
        for (int i = 0; i < rows.size(); i++) {
            int ink = i == 0 ? accent : i == 3 ? GOLD : i >= 5 ? MUTE : TEXT;
            d.text(rows.get(i), right + pad, top + i * spacing + Math.max(0, (spacing - 9) / 2),
                    width, scale, ink);
        }
    }

    private static void chart(IndustryPanel.Display d, Map<String, Object> data, int x, int y, int w, int h,
            int mx, int my, int ink, int border) {
        frame(d, x, y, w, h, border, 0xFF071523);
        List<Object> values = JsonLite.asArray(data.get("history"));
        int size = values == null ? 0 : Math.min(48, values.size());
        boolean small = h < 110 || w < 232;
        int pad = small ? 4 : 8;
        int left = x + (small ? 25 : 37);
        int right = x + w - pad - 2;
        int top = y + (small ? 15 : 23);
        int bottom = y + h - (small ? 10 : 16);
        if (size < 2 || bottom <= top || right <= left) {
            d.text(d.translate(KEY + "collecting"), x + pad, y + h / 2 - 4, w - pad * 2, .8F, MUTE);
            return;
        }
        double min = .98, max = 1.02;
        double[] pts = new double[size];
        for (int i = 0; i < size; i++) {
            double raw = values.get(i) instanceof Number n ? n.doubleValue() : 1.0;
            pts[i] = Double.isFinite(raw) ? Math.min(4, Math.max(.25, raw)) : 1;
            min = Math.min(min, pts[i]);
            max = Math.max(max, pts[i]);
        }
        // Round the axis outwards and put the neutral 1.00 reference on a labelled line.
        double range = max - min;
        double interval = (range * 1.10) / (small ? 2 : 4);
        double unit = Math.pow(10, Math.floor(Math.log10(interval)));
        double step = unit * (interval <= 1.2 * unit ? 1 : interval <= 2.4 * unit ? 2 : 5);
        if (interval > 6 * unit) step = unit * 10;
        step = Math.min(1.0, step);
        int below = (int) Math.ceil((1 - Math.max(.25, min - .05 * range)) / step);
        int above = (int) Math.ceil((Math.min(4.0, max + .05 * range) - 1) / step);
        int divisions = below + above;
        min = 1 - below * step;
        max = 1 + above * step;
        int span = right - left;
        int active = mx >= left - 2 && mx <= right + 2 && my >= top && my <= bottom
                ? Math.min(size - 1, Math.max(0, Math.round((mx - left) * (size - 1F) / span))) : -1;
        String title = d.translate(KEY + "chart", size);
        if (active >= 0) {
            String stamp = active == size - 1 ? d.translate(KEY + "current") : d.translate(KEY + "ago", size - 1 - active);
            title = stamp + " · CPI " + fixed(pts[active]) + (active == 0 ? "" : "  " + percent(pts[active] / pts[active - 1] - 1));
        } else if (JsonLite.getDouble(data, "eventFactor", 1) != 1.0) {
            title += " · " + d.translate(KEY + "shock", fixed(JsonLite.getDouble(data, "eventFactor", 1)));
        }
        d.text(title, x + pad, y + pad, w - 2 * pad, small ? .72F : .93F, active >= 0 ? TEXT : ink);
        for (int i = 0; i <= divisions; i++) {
            int y1 = top + Math.round((float) (bottom - top) * i / divisions);
            d.rect(left, y1, span, 1, 0xFF173349);
            d.text(fixed(max - (max - min) * i / divisions), x + pad, y1 - 3, left - x - pad - 2, small ? .6F : .79F, MUTE);
        }
        for (int i = 1; i < 6; i++) d.rect(left + span * i / 6, top, 1, bottom - top, 0xFF132C40);
        int base = yCoord(1, top, bottom, min, max);
        for (int px = left; px < right; px += 5) d.rect(px, base, Math.min(3, right - px), 1, 0xFF57738C);
        int lastY = yCoord(pts[0], top, bottom, min, max);
        for (int px = 0; px <= span; px++) {
            double t = (double) px * (size - 1) / span;
            int i = Math.min((int)t, size - 2);
            int line = yCoord(pts[i] + (pts[i + 1] - pts[i]) * (t - i), top, bottom, min, max);
            if (line < bottom) d.rect(left + px, line + 1, 1, bottom - line, 0x38247691);
            d.rect(left + px, Math.min(line, lastY), 1, Math.abs(line - lastY) + (small ? 1 : 2), ink);
            lastY = line;
        }
        int idx = active < 0 ? size - 1 : active;
        int cx = left + Math.round((float)idx * span / (size - 1));
        int cy = yCoord(pts[idx], top, bottom, min, max);
        if (active >= 0) d.rect(cx, top, 1, bottom - top, 0xBFA6CBE5);
        d.rect(cx - 2, cy - 2, 5, 5, ink);
        d.rect(cx - 1, cy - 1, 3, 3, 0xFFF2FCFF);
        d.text(d.translate(KEY + "ago", size - 1), left, bottom + 3, span / 2, small ? .55F : .75F, MUTE);
        int tw = Math.min(34, span / 3);
        d.text(d.translate(KEY + "current"), right - tw, bottom + 3, tw, small ? .55F : .75F, MUTE);
    }

    private static int yCoord(double value, int top, int bottom, double min, double max) {
        return top + (int) Math.round((max - value) / (max - min) * (bottom - top));
    }

    private static void frame(IndustryPanel.Display d, int x, int y, int w, int h, int border, int fill) {
        d.rect(x, y, w, h, border);
        d.rect(x + 1, y + 1, w - 2, h - 2, fill);
    }

    private static String fixed(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String percent(double value) {
        return Math.abs(value) < .00005 ? "0.00%" : String.format(Locale.ROOT, "%+.2f%%", value * 100);
    }

    private static String signed(long value) {
        return (value > 0 ? "+" : "") + number(value) + " UC";
    }

    private static String number(long value) {
        double n = Math.abs((double) value);
        if (n < 100_000) return Long.toString(value);
        double div = n < 1e6 ? 1e3 : n < 1e9 ? 1e6 : n < 1e12 ? 1e9 : 1e12;
        return String.format(Locale.ROOT, "%.2f%s", value / div,
                div == 1e3 ? "k" : div == 1e6 ? "M" : div == 1e9 ? "B" : "T");
    }
}
