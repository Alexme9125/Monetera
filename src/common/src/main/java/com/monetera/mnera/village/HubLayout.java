package com.monetera.mnera.village;

import com.monetera.mnera.village.TerminalLayout.Box;

/**
 * Hub geometry in logical GUI pixels, shared by Forge and NeoForge. The frame grows around the
 * original 18-pixel slots, never scaling item icons, clicks, the hotbar or the texture atlas.
 */
public record HubLayout(int width, int height) {
    public static final int MAX_WIDTH = 472;
    public static final int MAX_HEIGHT = 324;
    public static final int MAX_ROWS = 6;
    public static final int INVENTORY_SLOTS = 39;
    public static final int STORAGE_PAGE_SIZE = 64;
    public static final int BODY_X = 11;
    public static final int BODY_Y = 68;
    public static final HubLayout ORIGINAL = new HubLayout(332, 236);

    /** A source rectangle copied one-to-one from the 512-pixel hub atlas. */
    @FunctionalInterface
    public interface Slice {
        void blit(int x, int y, int u, int v, int w, int h);
    }

    /** Retains a four-pixel safety margin at the usual minimum GUI resolution of 320 by 240. */
    public static HubLayout fit(int screenWidth, int screenHeight) {
        return new HubLayout(Math.max(312, Math.min(screenWidth - 8, MAX_WIDTH)),
                Math.max(232, Math.min(screenHeight - 8, MAX_HEIGHT)));
    }

    /** Content width after the steel frame and inner gutters. */
    public int bodyWidth() { return width - 23; }

    /** Height available under the page toolbar. */
    public int bodyHeight() { return height - 158; }

    /** Lower edge of the page, before the physical slot section. */
    public int bottom() { return BODY_Y + bodyHeight(); }

    /** Maps the original horizontal toolbar divisions to the available width. */
    public int x(int source) { return BODY_X + Math.round((source - BODY_X) * bodyWidth() / 309f); }

    /** Width of a control with the same horizontal endpoints as its original toolbar cell. */
    public int span(int source, int w) { return x(source + w) - x(source); }

    /** Physical slot anchors retain all three special slots followed by inventory and hotbar. */
    public int slotX(int index) {
        return switch (index) {
            case 0 -> 185;
            case 1 -> 213;
            case 2 -> 233;
            default -> 10 + (index - 3) % 9 * 18;
        };
    }

    /** Positions physical slots at the bottom independently of page height. */
    public int slotY(int index) {
        return height - (index < 3 ? 80 : index < 30 ? 82 - (index - 3) / 9 * 18 : 24);
    }

    /** Only the filters live above the orders. Payment, quantity and paging sit below. */
    public Box filters() { return new Box(BODY_X, 51, bodyWidth(), 14); }

    /** The bottom strip remains clear of the physical inventory and utility slots. */
    public Box orderFooter() { return new Box(BODY_X, bottom() - 14, bodyWidth(), 14); }

    /** At minimum GUI size the three single-line rows each have 20 pixels. */
    public Box orderList() { return new Box(BODY_X, 67, bodyWidth(), bodyHeight() - 14); }

    /** Number of visible trades at this GUI scale. */
    public int rows() { return Math.max(3, Math.min(MAX_ROWS, (orderList().h() + 2) / 25)); }

    /** Distribute spare pixels without splitting an icon or squeezing an action target. */
    public Box orderRow(int row) {
        Box list = orderList();
        return list.band(row, rows(), list.h() < 3 * 24 ? 0 : 2);
    }

    /** Top edge of this order. */
    public int rowY(int row) { return orderRow(row).y(); }

    /** Height of this order. */
    public int rowHeight(int row) { return orderRow(row).h(); }

    /** Y coordinate of the 16-pixel item or clickable control within a ledger row. */
    public int rowContentY(int row) { return rowY(row) + (rowHeight(row) - 16) / 2; }

    /** Width reserved for the trade action, enlarging for longer translations. */
    public int actionWidth() { return Math.min(62, bodyWidth() / 6); }

    /** Left edge of the row button. */
    public int actionX() { return width - 16 - actionWidth(); }

    /** Clickable region of one trade or long-term project button. */
    public boolean onAction(int row, double x, double y) {
        return x >= actionX() && x < actionX() + actionWidth() && y >= rowContentY(row) && y < rowContentY(row) + 15;
    }

    /** Adds an order locally. This hit target never intersects the immediate trade button. */
    public Box cartButton(int row) {
        int w = Math.min(60, bodyWidth() / 6);
        return new Box(actionX() - w - 2, rowContentY(row), w, 15);
    }

    /** Content ends before the first visible button, even at the minimum GUI size. */
    public int informationEnd(int row, boolean picking, boolean buying) {
        return picking ? actionX() : buying ? autoButton(row).x() : cartButton(row).x();
    }

    /** Text switch for automatic warehouse deliveries, separate from the player action. */
    public Box autoButton(int row) {
        int w = Math.min(48, bodyWidth() / 8);
        return new Box(cartButton(row).x() - w - 2, rowContentY(row), w, 15);
    }

    /** Pointer test uses the same rectangle as both loaders' automatic delivery buttons. */
    public boolean onAuto(int row, double x, double y) { return autoButton(row).contains(x, y); }

    /** Whether there is an inventory summary rail beside the grid. */
    public boolean stockRail() { return bodyWidth() >= 390; }

    /** Cell pitch including the gutter, while the slot itself remains exactly 18 logical pixels. */
    public int pitchX() { return Math.min(22, (bodyWidth() - (stockRail() ? 98 : 0)) / 16); }

    /** Vertical pitch of the four warehouse rows. */
    public int pitchY() { return Math.min(25, bodyHeight() / 4); }

    /** Width of the warehouse grid including the space between the item slots. */
    public int gridWidth() { return 15 * pitchX() + 18; }

    /** Width of the stock area including padding, excluding the optional summary. */
    public int stockWidth() { return stockRail() ? gridWidth() + 4 : bodyWidth(); }

    /** Top edge of the most numerous goods strip. */
    public int stockSummaryY() { return BODY_Y + 4 * pitchY() + 5; }

    /** Per-page virtual slot x, ordered exactly like the server snapshot. */
    public int stockX(int index) {
        return BODY_X + (stockWidth() - gridWidth()) / 2 + index % 16 * pitchX();
    }

    /** Per-page virtual slot y, separate from the permanent player inventory. */
    public int stockY(int index) {
        return BODY_Y + (pitchY() - 18) / 2 + index / 16 * pitchY();
    }

    /** Finds a virtual slot under the pointer, excluding the padding and all physical slots. */
    public int stockIndex(double mouseX, double mouseY) {
        double x = mouseX - stockX(0), y = mouseY - stockY(0);
        if (x < 0 || y < 0 || x >= 16 * pitchX() || y >= 4 * pitchY()
                || x % pitchX() >= 18 || y % pitchY() >= 18) return -1;
        return (int) (y / pitchY()) * 16 + (int) (x / pitchX());
    }

    /** Top edge of an aid entry. Extra height opens room for cost and project progress. */
    public int aidY(int i) {
        int start = BODY_Y + 39 + (bodyHeight() - 74) / 4;
        return start + (bottom() - start + 1) * i / 3;
    }

    /** Height of a single aid queue card before the inter-row gap. */
    public int aidHeight(int i) { return aidY(i + 1) - aidY(i) - 1; }

    /** Top edge for the action in an aid queue row. */
    public int cancelY(int row) { return aidY(row) + (aidHeight(row) - cancelHeight()) / 2; }

    /** Height of a cancel button. */
    public int cancelHeight() { return Math.min(17, aidHeight(0) - 1); }

    /** The cancel button is always aligned to the same queue row as the progress bar. */
    public boolean onCancel(int row, double px, double py) {
        return px >= x(262) && px < x(318) && py >= cancelY(row) && py < cancelY(row) + cancelHeight();
    }

    /** Width available to the upgrade target card and its three progress indicators. */
    public int goalsWidth() { return (bodyWidth() - 5) * 40 / 100; }

    /** Patches of the original texture, extending only plain areas and keeping each corner intact. */
    public void paintFrame(Slice d) {
        // Repeat the inset display and its side trim vertically. Never sample sprite rows.
        int lower = height - 108;
        strip(d, 0, 0, Math.min(128, lower), 14);
        for (int y = 128; y < lower; y += 55) strip(d, y, 68, Math.min(55, lower - y), 14);
        strip(d, lower, 128, 24, 14);
        // Preserve all baked slot sockets on the left. Extend the empty ledger on the right.
        strip(d, height - 84, 152, 84, 254);
    }

    private void strip(Slice d, int y, int v, int h, int fixed) {
        d.blit(0, y, 0, v, fixed, h);
        int period = fixed == 254 ? 56 : 250;
        for (int x = fixed; x < width - 15; x += period) {
            d.blit(x, y, fixed, v, Math.min(period, width - 15 - x), h);
        }
        d.blit(width - 15, y, 317, v, 15, h);
    }
}
