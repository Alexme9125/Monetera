package com.monetera.mnera.village;

/**
 * Pixel coordinates shared by both handheld screens. All sizes are in logical GUI pixels,
 * independent of the player's monitor, GUI scale, and the texture atlas.
 */
public record TerminalLayout(int width, int height, boolean rail, boolean compact) {
    /** The standard 320 by 240 Minecraft viewport retains an eight-pixel margin. */
    public static TerminalLayout fit(int screenWidth, int screenHeight, boolean showRail) {
        int w = Math.min(620, Math.max(304, screenWidth - 16));
        int h = Math.min(376, Math.max(224, screenHeight - 16));
        return new TerminalLayout(w, h, showRail && w >= 550, h < 290);
    }

    /** A rectangle in the terminal's local coordinate system. */
    public record Box(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public int midY() { return y + h / 2; }
        public boolean contains(double px, double py) {
            return x <= px && px < right() && y <= py && py < bottom();
        }
        public Box inset(int pad) { return new Box(x + pad, y + pad, w - pad * 2, h - pad * 2); }
        public Box row(int top, int height) { return new Box(x, y + top, w, height); }
        public Box col(int left, int width) { return new Box(x + left, y, width, h); }
        public Box part(int index, int count, int gap) {
            int start = (w + gap) * index / count;
            return col(start, (w + gap) * (index + 1) / count - start - gap);
        }
        public Box band(int index, int count, int gap) {
            int start = (h + gap) * index / count;
            return row(start, (h + gap) * (index + 1) / count - start - gap);
        }
    }

    public int controlHeight() { return compact ? 15 : 20; }
    public int gap() { return compact ? 3 : 5; }
    public Box header() { return new Box(10, compact ? 22 : 25, width - 20, controlHeight()); }
    public Box tabs() { return header().row(controlHeight() + gap(), controlHeight()); }
    public Box full() {
        int top = tabs().bottom() + gap();
        return new Box(10, top, width - 20, height - 11 - top);
    }
    public Box railBox() { return full().col(0, 122); }
    public Box content() { return rail ? full().col(128, full().w() - 128) : full(); }
    public Box toolbar() { return content().row(0, controlHeight()); }
    public Box body() {
        int h = controlHeight() + gap();
        return content().row(h, content().h() - h);
    }
    public Box footer() { return body().row(body().h() - controlHeight(), controlHeight()); }
    public Box list() { return body().row(0, body().h() - controlHeight() - gap()); }

    @FunctionalInterface
    public interface Atlas {
        void blit(int x, int y, int u, int v, int w, int h);
    }

    /** Tiles the original 248×210 metal edges and scanlines at native scale; corners and LEDs stay crisp. */
    public void drawFrame(Atlas atlas) {
        atlas.blit(0, 0, 0, 0, 25, 21);
        atlas.blit(width - 72, 0, 176, 0, 72, 21);
        for (int x = 25; x < width - 72; x += 150) {
            atlas.blit(x, 0, 25, 0, Math.min(150, width - 72 - x), 21);
        }
        for (int y = 21; y < height - 10; y += 144) {
            int h = Math.min(144, height - 10 - y);
            atlas.blit(0, y, 0, 44, 8, h);
            atlas.blit(width - 8, y, 240, 44, 8, h);
            for (int x = 8; x < width - 8; x += 160) {
                atlas.blit(x, y, 78, 46, Math.min(160, width - 8 - x), h);
            }
        }
        atlas.blit(0, height - 10, 0, 200, 78, 10);
        atlas.blit(width - 100, height - 10, 148, 200, 100, 10);
        for (int x = 78; x < width - 100; x += 20) {
            atlas.blit(x, height - 10, 78, 200, Math.min(20, width - 100 - x), 10);
        }
    }
}
