package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.IndustryPanel.Display;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Shared trade list for the hub and the handheld. All directions refer to the village. */
public final class OrderBoard {
    private static final String HUB = "gui.mnera.hub.";
    private static final String ORDER = "gui.mnera.order.";
    private static final int ICE = 0xFFE2EEF8, BLUE = 0xFF9DC1DD, GOLD = 0xFFFFDC86;
    private static final int AMBER = 0xFFFFBC60, CYAN = 0xFF72DCFF, MINT = 0xFF82EAB7;

    private OrderBoard() {}

    /** The host samples the 8-pixel badge strip from its own atlas. */
    @FunctionalInterface
    public interface Badges {
        void draw(int x, int y, int u);
    }

    /** Shared presets for both screens. The last preset means all remaining units. */
    public enum Quantity {
        ONE(1), EIGHT(8), SIXTEEN(16), STACK(64), ALL(Integer.MAX_VALUE);

        private final int limit;

        Quantity(int limit) { this.limit = limit; }

        /** Next choice on the quantity button. */
        public Quantity next() { return values()[(ordinal() + 1) % values().length]; }

        /** Value shown next to the quantity label. */
        public String label(String all) { return this == ALL ? all : Integer.toString(limit); }

        /** Never request more units than remain in the order. */
        public int count(Line line) { return Math.min(line.left(), limit); }
    }

    /** Small controls anchored to the bottom of the list, independent of its page size. */
    public enum Control {
        PAYMENT, QUANTITY, BASKET, BACK, RESET, PREVIOUS, NEXT;

        /** Local bounds for the hub. BACK and RESET replace the trade controls while picking. */
        public Box box(HubLayout layout) {
            Box b = layout.orderFooter();
            int w = Math.min(70, b.w() / 6);
            return switch (this) {
                case PAYMENT, BACK -> b.col(0, w);
                case QUANTITY, RESET -> b.col(w + 3, w + 4);
                case BASKET -> b.col(2 * w + 10, w + 10);
                case PREVIOUS -> b.col(b.w() - 80, 19);
                case NEXT -> b.col(b.w() - 19, 19);
            };
        }
    }

    /** The catalog status replaces payment controls. No purchase can be made in this mode. */
    public static void footer(Display d, HubLayout layout, ProjectPicker picker, int page, int pages) {
        Box b = layout.orderFooter();
        int right = Control.PREVIOUS.box(layout).x();
        int x = (picker.picking() ? Control.RESET : Control.BASKET).box(layout).right() + 7;
        int deferred = picker.deferred();
        if (picker.picking()) {
            String hint = d.translate(picker.hintKey(), picker.hintArgs(picker.buying()));
            d.text(hint, x, b.midY() - 4, right - x - 5, 1F, GOLD);
        } else if (deferred > 0) {
            d.text(d.translate("gui.mnera.projects.due", deferred), x, b.midY() - 4, right - x - 5, .9F, GOLD);
        } else if (right - x >= 65) {
            String hint = picker.selected(ProjectPicker.Filter.SEASONAL)
                    ? "gui.mnera.projects.rotates" : "gui.mnera.projects.renews";
            d.text(d.translate(hint), x, b.midY() - 4, right - x - 5, .9F, BLUE);
        }
        String value = (page + 1) + " / " + pages;
        int halfWidth = Math.min(20, value.length() * 3);
        d.text(value, right + 40 - halfWidth, b.midY() - 4, 2 * halfWidth, .95F, ICE);
    }

    /** One offer or order as received from either loader. The item is rendered by the host. */
    public record Line(String id, boolean buying, String item, String enchant, String tag,
                       int total, int filled, long price, boolean auto, boolean specialty, boolean bonus) {
        /** Reads a terminal, NeoForge hub or unsigned project row. */
        public static Line read(Map<String, Object> row) {
            return new Line(JsonLite.getString(row, "id", ""), "VILLAGE_BUYS".equals(row.get("side")),
                    JsonLite.getString(row, "itemId", ""), JsonLite.getString(row, "enchantSpec", ""),
                    JsonLite.getString(row, "optionalTag", ""), JsonLite.getInt(row, "totalQty", 0),
                    JsonLite.getInt(row, "fulfilledQty", 0), JsonLite.getLong(row, "unitPrice", 0),
                    JsonLite.getBoolean(row, "autoFulfill", false), JsonLite.getBoolean(row, "biomeSpecialty", false),
                    JsonLite.getBoolean(row, "seasonalBonus", false));
        }

        /** Quantity still open in this week's order. */
        public int left() { return Math.max(0, total - filled); }

        /** Only a village purchase draws on its treasury. */
        public boolean paused(long funds) { return buying && funds < price; }

        /** A disabled row must never offer a purchase, sale or signature. */
        public boolean enabled(ProjectPicker picker, long funds) {
            return picker.picking() ? picker.enabled(id) : left() > 0 && !paused(funds);
        }

        /** Action buttons describe what the player will do. */
        public String action(ProjectPicker picker, long funds) {
            if (picker.picking()) return picker.buttonKey(id);
            if (left() == 0) return "gui.mnera.terminal.done";
            if (paused(funds)) return "gui.mnera.projects.paused";
            return buying ? ORDER + "sell" : ORDER + "buy";
        }

        private String progress(Display d, boolean picking, boolean compact) {
            if (picking) return d.translate("gui.mnera.projects.batch", total);
            String key = compact ? HUB + "order_progress" : ORDER + (buying ? "delivered" : "purchased");
            return d.translate(key, filled, total);
        }

        private String modifier(boolean season, boolean tooltip) {
            return ORDER + (tooltip ? "tooltip." : "tag.") + (season ? "season_" : "biome_") + (buying ? "buy" : "sell");
        }

        /** Full names, terms and price modifiers remain available even on one-line rows. */
        public List<String> details(Display d, boolean picking) {
            List<String> lines = new ArrayList<>();
            lines.add(d.itemName(item));
            if (enchant != null && !enchant.isBlank()) lines.add(enchantment(d));
            String period = picking ? "pick" : VillageProjects.isLongTerm(id) ? "long" : "seasonal";
            lines.add(d.translate("gui.mnera.projects." + period) + "  ·  "
                    + d.translate(HUB + (buying ? "filter.buy" : "filter.sell")));
            lines.add(d.translate(HUB + "unit_price", price) + "  ·  " + progress(d, picking, false));
            if (!picking && left() > 0 && price > 0 && left() <= Long.MAX_VALUE / price) {
                lines.add(d.translate(HUB + "wide.order_total", left() * price));
            }
            if (specialty) lines.add(d.translate(modifier(false, true)));
            if (bonus) lines.add(d.translate(modifier(true, true)));
            if (buying && tag != null && !tag.isBlank()) lines.add(d.translate(ORDER + "tooltip.accepts_tag", tag));
            return lines;
        }

        private String enchantment(Display d) {
            String[] parts = enchant.split(":", 3);
            return parts.length == 3 ? d.translate("enchantment." + parts[0] + "." + parts[1]) + " " + parts[2] : enchant;
        }

        /** Enchanted books identify the actual enchantment on both order and cart pages. */
        public String enchantmentOrName(Display d) {
            return enchant == null || enchant.isBlank() ? d.itemName(item) : enchantment(d);
        }

        /** Draws the item information before the first interactive control. */
        public void draw(Display d, Box b, int controlX, boolean picking, Quantity quantity, long funds,
                         Badges badges, String season) {
            boolean done = !picking && left() == 0;
            int accent = done ? MINT : buying ? AMBER : CYAN;
            int border = done ? 0xFF344453 : buying ? 0xFF695338 : 0xFF315570;
            d.rect(b.x(), b.y(), b.w(), b.h(), border);
            d.rect(b.x() + 1, b.y() + 1, b.w() - 2, b.h() - 2, done ? 0xFF152029 : buying ? 0xFF29241F : 0xFF142635);
            d.rect(b.x(), b.y() + 1, 2, b.h() - 2, accent);

            int x = b.x() + 24, end = controlX - 4;
            boolean single = b.h() < 23;
            boolean narrow = end - x < 126;
            int top = b.midY() - (single ? 4 : b.h() >= 36 ? 13 : 9);
            int bottom = top + (b.h() >= 36 ? 16 : 9);
            int sideWidth = narrow || single && end - x < 208 ? 25 : 52;
            String side = HUB + (sideWidth == 25 ? "side." : "filter.") + (buying ? "buy" : "sell");
            d.text(d.translate(side), x, top, sideWidth, 1F, buying ? AMBER : CYAN);
            int nameX = x + sideWidth + 3;
            int priceW = Math.min(78, (end - x) / (single ? 4 : 2));
            int progressW = Math.min(62, (end - x) / (single && end - x < 150 ? 5 : 4));
            int titleEnd = single ? end - priceW - progressW - 6 : end;
            boolean quote = !single && !picking && end - x >= 220 && !done && price > 0;
            if (quote) titleEnd -= 95;
            int tags = (specialty ? 1 : 0) + (bonus ? 1 : 0);
            if (tags > 0) {
                int space = titleEnd - nameX;
                int tagWidth = space >= 51 + 36 * tags ? 36 : 11;
                if (bonus) {
                    titleEnd -= tagWidth;
                    int u = switch (season.toUpperCase(java.util.Locale.ROOT)) {
                        case "SPRING" -> 200;
                        case "SUMMER" -> 210;
                        case "AUTUMN", "FALL" -> 220;
                        case "WINTER" -> 230;
                        default -> buying ? 190 : 180;
                    };
                    badges.draw(titleEnd + 2, top, u);
                    if (tagWidth > 11) d.text(d.translate(modifier(true, false)), titleEnd + 12, top, 23, .9F, CYAN);
                }
                if (specialty) {
                    titleEnd -= tagWidth;
                    badges.draw(titleEnd + 2, top, buying ? 170 : 160);
                    if (tagWidth > 11) d.text(d.translate(modifier(false, false)), titleEnd + 12, top, 23, .9F, buying ? AMBER : MINT);
                }
            }
            String title = enchantmentOrName(d);
            d.text(title, nameX, top, titleEnd - nameX, 1F, done ? BLUE : ICE);

            if (single) {
                d.text(progress(d, picking, true), end - priceW - progressW - 3, top, progressW, .9F, done ? MINT : BLUE);
            } else {
                int progressEnd = quote ? end - 95 : end - priceW - 3;
                d.text(progress(d, picking, progressEnd - x < 56), x, bottom, progressEnd - x, .9F, done ? MINT : BLUE);
            }
            if (quote) {
                // Delivery may be limited by the actual items and their provenance.
                int count = quantity.count(this);
                if (buying) count = (int) Math.min(count, Math.max(0, funds / price));
                if (count > 0 && count <= Long.MAX_VALUE / price) {
                    d.text(d.translate(ORDER + (buying ? "receive" : "pay"), count, price * count),
                            end - 92, top, 92, .94F, buying ? MINT : ICE);
                }
            }
            d.text(d.translate(HUB + "unit_price", price), end - (quote ? 92 : priceW),
                    single ? top : bottom, quote ? 92 : priceW, .95F, GOLD);
            if (!picking) {
                int width = end - x;
                d.rect(x, b.bottom() - 3, width, 2, 0xFF09121B);
                int fill = (int) Math.min(width, (long) width * filled / Math.max(1, total));
                if (fill > 0) d.rect(x, b.bottom() - 3, fill, 2, accent);
            }
        }
    }
}
