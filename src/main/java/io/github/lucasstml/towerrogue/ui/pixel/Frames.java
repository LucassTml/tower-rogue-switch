package io.github.lucasstml.towerrogue.ui.pixel;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pixel-art boxes (panels, buttons, wells, parchment). A box is painted once at art
 * resolution, one art pixel per {@value #PX} virtual pixels, and cached by size and colours, so drawing one is a
 * single image blit however much grain, stitching and bevel it has.
 */
public final class Frames {
    public static final int PX = 2;
    private static final int INK = 0xFF1B1018;
    private static final int CACHE_SIZE = 320;

    private enum Kind { PANEL, WELL, PARCHMENT, BUTTON, BUTTON_HOT, BUTTON_DOWN, BUTTON_OFF }

    private record Key(Kind kind, int w, int h, int fill, int border) {
    }

    private static final Map<Key, BufferedImage> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, BufferedImage> e) {
            return size() > CACHE_SIZE;
        }
    };

    private Frames() {
    }

    // ---- drawing ----

    /** Stitched cloth panel with a coloured frame and a drop shadow. */
    public static void panel(Graphics2D g, double x, double y, double w, double h, int fill, int border) {
        draw(g, Kind.PANEL, x, y, w, h, fill, border);
    }

    /** Sunken area. */
    public static void well(Graphics2D g, double x, double y, double w, double h, int fill, int border) {
        draw(g, Kind.WELL, x, y, w, h, fill, border);
    }

    /** Torn, stained sheet of paper. */
    public static void parchment(Graphics2D g, double x, double y, double w, double h, int fill) {
        draw(g, Kind.PARCHMENT, x, y, w, h, fill, 0);
    }

    /** Wooden button; {@code down} sinks the face by one art pixel. */
    public static void button(Graphics2D g, double x, double y, double w, double h, int fill, int border, boolean enabled, boolean hot, boolean down) {
        draw(g, !enabled ? Kind.BUTTON_OFF : down ? Kind.BUTTON_DOWN : hot ? Kind.BUTTON_HOT : Kind.BUTTON, x, y, w, h, fill, border);
    }

    private static void draw(Graphics2D g, Kind kind, double x, double y, double w, double h, int fill, int border) {
        int aw = (int) Math.round(w / PX), ah = (int) Math.round(h / PX);
        if (aw < 1 || ah < 1) return;
        BufferedImage img = CACHE.computeIfAbsent(new Key(kind, aw, ah, fill, border), Frames::paint);
        Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(img, (int) Math.round(x), (int) Math.round(y), img.getWidth() * PX, img.getHeight() * PX, null);
        if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
    }

    // ---- shapes ----

    /** Pixels cut from each end of row {@code j} (counted from the nearest horizontal edge) for a corner of {@code r} art pixels. */
    public static int inset(int r, int j) {
        if (j >= r) return 0;
        if (r <= 3) return r == 1 ? 1 : r == 2 ? 2 - j : j == 0 ? 3 : 1;
        double d = r - j - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, r * r - d * d)));
    }

    /** Distance from the edge of a rounded box: 0 outside, 1 on the outermost ring, 2 on the next... capped at 6. */
    private static int depth(int x, int y, int w, int h, int r) {
        if (r <= 6 && x >= 6 && y >= 6 && w - x > 6 && h - y > 6) return 6; // Nearly all of a box: no need to look closer
        int d = 0;
        while (d < 6) {
            int rr = Math.max(0, r - d), bx = x - d, by = y - d, bw = w - 2 * d, bh = h - 2 * d;
            if (bx < 0 || by < 0 || bx >= bw || by >= bh) break;
            int cut = inset(rr, Math.min(by, bh - 1 - by));
            if (bx < cut || bx >= bw - cut) break;
            d++;
        }
        return d;
    }

    // ---- painting ----

    private static BufferedImage paint(Key k) {
        int sh = k.kind == Kind.PANEL || k.kind == Kind.PARCHMENT ? 2 : 0;
        BufferedImage img = new BufferedImage(k.w + sh, k.h + sh, BufferedImage.TYPE_INT_ARGB);
        switch (k.kind) {
            case PANEL -> panel(img, k);
            case WELL -> well(img, k);
            case PARCHMENT -> parchment(img, k);
            default -> button(img, k);
        }
        return img;
    }

    private static void panel(BufferedImage img, Key k) {
        int w = k.w, h = k.h, r = Math.min(3, Math.min(w, h) / 4);
        int iw = img.getWidth();
        int[] px = new int[iw * img.getHeight()];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (depth(x, y, w, h, r) > 0) px[(y + 2) * iw + x + 1] = 0x66000000;
        // The cloth has nine colours in all
        int[] dye = new int[9];
        for (int i = 0; i < 9; i++) dye[i] = shade(k.fill, (i / 3 == 0 ? 1.05 : i / 3 == 1 ? 1 : 0.93) * (i % 3 == 0 ? 1 : i % 3 == 1 ? 1.05 : 0.95));
        boolean stitched = w >= 56 && h >= 28;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int d = depth(x, y, w, h, r);
                if (d == 0) continue;
                boolean lit = x < d || y < d;
                int c;
                if (d == 1) {
                    c = INK;
                } else if (d == 2) {
                    c = shade(k.border, lit ? 1.12 : 0.74);
                } else if (d == 3) {
                    c = corner(x, y, w, h, 7) ? shade(k.border, lit ? 0.9 : 0.6) : shade(k.fill, 0.55);
                } else {
                    c = dye[cloth(x, y, h)];
                    if (stitched && d == 5 && !corner(x, y, w, h, 8)) {
                        int t = y == 4 || y == h - 5 ? x : y;
                        if (t % 5 < 3) c = mix(c, k.border, 0.34);
                    }
                }
                px[y * iw + x] = c;
            }
        }
        img.setRGB(0, 0, iw, img.getHeight(), px, 0, iw);
        if (w >= 24 && h >= 20) {
            for (int[] p : new int[][]{{3, 3}, {w - 4, 3}, {3, h - 4}, {w - 4, h - 4}}) img.setRGB(p[0], p[1], shade(k.border, 1.35));
        }
    }

    private static boolean corner(int x, int y, int w, int h, int n) {
        return (x < n || x >= w - n) && (y < n || y >= h - n);
    }

    /** Woven texture: darker towards the bottom in three dithered bands, with short random threads. */
    private static int cloth(int x, int y, int h) {
        double t = (double) y / h + ((x + y) % 2 == 0 ? 0.02 : -0.02);
        int n = hash(x / 3, y, 11) & 31;
        return (t < 0.3 ? 0 : t < 0.72 ? 3 : 6) + (n == 0 ? 1 : n < 3 ? 2 : 0);
    }

    private static void well(BufferedImage img, Key k) {
        int w = k.w, h = k.h, r = Math.min(2, Math.min(w, h) / 4);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int d = depth(x, y, w, h, r);
                if (d == 0) continue;
                boolean lit = x < d || y < d;
                int c = d == 1 ? (lit ? shade(k.fill, 0.5) : k.border) : d == 2 && lit ? shade(k.fill, 0.78) : k.fill;
                if (d > 2 && (hash(x / 2, y, 5) & 63) == 0) c = shade(c, 1.14);
                img.setRGB(x, y, c);
            }
        }
    }

    private static void parchment(BufferedImage img, Key k) {
        int w = k.w, h = k.h;
        boolean[][] in = new boolean[w][h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int left = (hash(0, y / 3, 1) & 7) == 0 ? 1 : 0, right = (hash(1, y / 4, 2) & 7) == 0 ? 1 : 0;
                int top = (hash(2, x / 4, 3) & 7) == 0 ? 1 : 0, bottom = (hash(3, x / 3, 4) & 7) == 0 ? 1 : 0;
                in[x][y] = x >= left && x < w - right && y >= top && y < h - bottom && depth(x, y, w, h, 2) > 0;
                if (in[x][y]) img.setRGB(x + 1, y + 2, 0x66000000);
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!in[x][y]) continue;
                int e = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
                boolean rim = e == 0 || !in[x - 1][y] || !in[x + 1][y] || !in[x][y - 1] || !in[x][y + 1];
                double f = e <= 2 ? 0.82 : e <= 4 && (x + y) % 2 == 0 ? 0.9 : 1;
                double stain = noise(x / 13.0, y / 10.0, 9) + ((x + y) % 2 == 0 ? 0.03 : -0.03);
                if (stain > 0.68) f *= 0.93;
                else if (stain < 0.3) f *= 1.06;
                int n = hash(x, y, 8) & 63;
                if (n == 0) f *= 0.88;
                else if (n == 1) f *= 1.15;
                img.setRGB(x, y, rim ? 0xFF4A2C22 : shade(k.fill, f));
            }
        }
    }

    private static void button(BufferedImage img, Key k) {
        int w = k.w, h = k.h, r = Math.min(2, Math.min(w, h) / 4);
        boolean down = k.kind == Kind.BUTTON_DOWN, off = k.kind == Kind.BUTTON_OFF;
        int top = down ? 1 : 0, lip = h < 12 ? 1 : down ? 1 : 2, fh = h - top - lip;
        for (int y = top; y < h; y++)
            for (int x = 0; x < w; x++)
                if (depth(x, y - top, w, h - top, r) > 0) img.setRGB(x, y, INK);
        for (int y = 0; y < fh + lip - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int d = depth(x, Math.min(y, fh - 1), w, fh, r);
                if (d < 2 && y < fh - 1) continue;
                if (y >= fh - 1) {
                    if (depth(x, h - top - 2 - (fh + lip - 2 - y), w, h - top, r) > 1) img.setRGB(x, top + y, shade(k.fill, 0.5));
                    continue;
                }
                boolean lit = x < d || y < d;
                int c;
                if (d == 2) c = off ? shade(k.border, 0.8) : shade(k.border, lit ? 1.15 : 0.78);
                else if (d == 3 && !off) c = shade(k.fill, y < d ? 1.28 : lit ? 1.12 : 0.8);
                else {
                    double f = 1;
                    // Plank grain: long horizontal streaks that drift by row.
                    int n = hash((x + hash(y, 0, 3) % 7) / 6, y, 21) & 15;
                    if (n == 0) f = 0.87;
                    else if (n == 1) f = 1.07;
                    if (y > fh * 0.6) f *= 0.93;
                    c = shade(k.fill, f);
                }
                img.setRGB(x, top + y, c);
            }
        }
        if (!off && w >= 30 && fh >= 12) {
            for (int x : new int[]{4, w - 5}) {
                int cy = top + fh / 2;
                img.setRGB(x, cy, shade(k.border, 1.3));
                img.setRGB(x, cy + 1, shade(k.fill, 0.5));
            }
        }
    }

    // ---- colour ----

    private static int hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 982451653;
        h = (h ^ (h >>> 13)) * 1274126177;
        return (h ^ (h >>> 16)) & 0x7FFFFFFF;
    }

    /** Smooth value noise in 0..1. */
    private static double noise(double x, double y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double u = x - x0, v = y - y0;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        double a = cell(x0, y0, seed) * (1 - u) + cell(x0 + 1, y0, seed) * u;
        double b = cell(x0, y0 + 1, seed) * (1 - u) + cell(x0 + 1, y0 + 1, seed) * u;
        return a * (1 - v) + b * v;
    }

    private static double cell(int x, int y, int seed) {
        return (hash(x, y, seed) & 1023) / 1023.0;
    }

    static int shade(int argb, double f) {
        int a = argb >>> 24, r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        if (f > 1) {
            double t = f - 1;
            r += (int) ((255 - r) * t * 0.6 + r * t * 0.4);
            g += (int) ((245 - g) * t * 0.6 + g * t * 0.4);
            b += (int) ((220 - b) * t * 0.6 + b * t * 0.4);
        } else {
            // Shadows drift towards violet, like the sprite ramps.
            r = (int) (r * f);
            g = (int) (g * (f * 0.96));
            b = (int) (b * Math.min(1, f * 1.05));
        }
        return a << 24 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
    }

    private static int mix(int a, int b, double t) {
        int out = a & 0xFF000000;
        for (int s = 0; s <= 16; s += 8) out |= clamp((int) (((a >> s) & 255) * (1 - t) + ((b >> s) & 255) * t)) << s;
        return out;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
