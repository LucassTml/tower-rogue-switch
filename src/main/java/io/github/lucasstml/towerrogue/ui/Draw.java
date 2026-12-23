package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.ui.pixel.Frames;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Stateless drawing helpers on top of Java2D. All coordinates are virtual pixels (1280×720). */
public final class Draw {
    private static final BasicStroke[] STROKES = new BasicStroke[16];

    private Draw() {
    }

    public static Stroke stroke(double width) {
        int i = (int) Math.round(width * 2);
        if (i >= 0 && i < STROKES.length) {
            if (STROKES[i] == null) STROKES[i] = new BasicStroke(i / 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            return STROKES[i];
        }
        return new BasicStroke((float) width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    // Boxes, discs and lines are built from axis-aligned spans on a 2-pixel grid with anti-aliasing off, so they
    // match the sprites. Inside a rotated transform the grid makes no sense and the plain vector shape is used.

    private static final int PX = Frames.PX;

    private static boolean upright(Graphics2D g) {
        AffineTransform t = g.getTransform();
        return t.getShearX() == 0 && t.getShearY() == 0;
    }

    private static Object crisp(Graphics2D g) {
        Object old = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        return old;
    }

    private static void restore(Graphics2D g, Object old) {
        if (old != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, old);
    }

    private static int corner(double r, int w, int h) {
        return Math.min((int) Math.round(r / 2 / PX), Math.min(w, h) / (2 * PX));
    }

    /** Filled box with stepped corners; {@code r} is the corner diameter. */
    public static void fillRound(Graphics2D g, double x, double y, double w, double h, double r, Color c) {
        g.setColor(c);
        if (!upright(g)) {
            g.fill(new RoundRectangle2D.Double(x, y, w, h, r, r));
            return;
        }
        int x0 = (int) Math.round(x), y0 = (int) Math.round(y), x1 = (int) Math.round(x + w), y1 = (int) Math.round(y + h);
        if (x1 <= x0 || y1 <= y0) return;
        Object old = crisp(g);
        int n = corner(r, x1 - x0, y1 - y0);
        for (int j = 0; j < n; j++) {
            int cut = Frames.inset(n, j) * PX;
            g.fillRect(x0 + cut, y0 + j * PX, x1 - x0 - 2 * cut, PX);
            g.fillRect(x0 + cut, y1 - (j + 1) * PX, x1 - x0 - 2 * cut, PX);
        }
        g.fillRect(x0, y0 + n * PX, x1 - x0, y1 - y0 - 2 * n * PX);
        restore(g, old);
    }

    /** Stepped outline of the same box, at least one art pixel thick and centred on the edge. */
    public static void strokeRound(Graphics2D g, double x, double y, double w, double h, double r, Color c, double width) {
        g.setColor(c);
        if (!upright(g)) {
            g.setStroke(stroke(width));
            g.draw(new RoundRectangle2D.Double(x, y, w, h, r, r));
            return;
        }
        int t = Math.max(1, (int) Math.round(width / PX)) * PX;
        double o = width / 2;
        int x0 = (int) Math.round(x - o), y0 = (int) Math.round(y - o), x1 = (int) Math.round(x + w + o), y1 = (int) Math.round(y + h + o);
        int bw = x1 - x0, bh = y1 - y0;
        if (bw <= 2 * t || bh <= 2 * t) {
            fillRound(g, x, y, w, h, r, c);
            return;
        }
        Object old = crisp(g);
        int n = corner(r, bw, bh);
        // Each row of the corner spans from its own cut to where the row nearer the edge began, so the outline never breaks.
        for (int j = 0; j < n; j++) {
            int cut = Frames.inset(n, j) * PX;
            int top = y0 + j * PX, bottom = y1 - (j + 1) * PX;
            if (j * PX < t) {
                g.fillRect(x0 + cut, top, bw - 2 * cut, PX);
                g.fillRect(x0 + cut, bottom, bw - 2 * cut, PX);
            } else {
                int len = Math.max(t, (Frames.inset(n, j - t / PX) * PX - cut) + (cut > 0 ? 0 : t - PX));
                g.fillRect(x0 + cut, top, len, PX);
                g.fillRect(x1 - cut - len, top, len, PX);
                g.fillRect(x0 + cut, bottom, len, PX);
                g.fillRect(x1 - cut - len, bottom, len, PX);
            }
        }
        int s = n * PX, from = Math.max(s, t);
        if (s < t) {
            g.fillRect(x0, y0 + s, bw, t - s);
            g.fillRect(x0, y1 - t, bw, t - s);
        }
        g.fillRect(x0, y0 + from, t, bh - 2 * from);
        g.fillRect(x1 - t, y0 + from, t, bh - 2 * from);
        restore(g, old);
    }

    /** Standard UI panel: stitched dark cloth with an ink outline and a drop shadow. */
    public static void panel(Graphics2D g, double x, double y, double w, double h) {
        panel(g, x, y, w, h, Theme.PANEL, Theme.BORDER);
    }

    /** Panel with its own colours; pass a rarity colour as the border for cards. */
    public static void panel(Graphics2D g, double x, double y, double w, double h, Color fill, Color border) {
        Frames.panel(g, x, y, w, h, fill.getRGB(), border.getRGB());
    }

    /** Sunken dark area inside a panel (art wells, list rows, text fields). */
    public static void well(Graphics2D g, double x, double y, double w, double h) {
        Frames.well(g, x, y, w, h, Theme.WELL.getRGB(), Theme.BORDER.getRGB());
    }

    /** Sheet of old paper; write on it with {@link Theme#INK}. */
    public static void parchment(Graphics2D g, double x, double y, double w, double h) {
        Frames.parchment(g, x, y, w, h, Theme.PARCHMENT.getRGB());
    }

    public static void circle(Graphics2D g, double cx, double cy, double r, Color c) {
        g.setColor(c);
        if (!upright(g)) g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        else disc(g, cx, cy, r, 0);
    }

    public static void ring(Graphics2D g, double cx, double cy, double r, Color c, double width) {
        g.setColor(c);
        if (!upright(g)) {
            g.setStroke(stroke(width));
            g.draw(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        } else {
            double t = Math.max(PX, width);
            disc(g, cx, cy, r + t / 2, Math.max(0, r - t / 2));
        }
    }

    /** Pixel disc, or an annulus when {@code inner > 0}. */
    private static void disc(Graphics2D g, double cx, double cy, double r, double inner) {
        if (r <= 0) return;
        Object old = crisp(g);
        int x = (int) Math.round(cx), y = (int) Math.round(cy);
        if (r < PX) {
            int s = Math.max(1, (int) Math.round(r * 2));
            g.fillRect(x - s / 2, y - s / 2, s, s);
            restore(g, old);
            return;
        }
        int rows = (int) Math.ceil(r / PX);
        for (int j = 0; j < rows; j++) {
            double d = (j + 0.5) * PX;
            if (d >= r) break;
            int o = Math.max(1, (int) Math.round(Math.sqrt(r * r - d * d) / PX)) * PX;
            int i = d < inner ? Math.min(o - PX, (int) Math.round(Math.sqrt(inner * inner - d * d) / PX) * PX) : 0;
            for (int top : new int[]{y + j * PX, y - (j + 1) * PX}) {
                if (i <= 0) {
                    g.fillRect(x - o, top, o * 2, PX);
                } else {
                    g.fillRect(x - o, top, o - i, PX);
                    g.fillRect(x + i, top, o - i, PX);
                }
            }
        }
        restore(g, old);
    }

    public static void line(Graphics2D g, double x1, double y1, double x2, double y2, Color c, double width) {
        g.setColor(c);
        double dx = x2 - x1, dy = y2 - y1, len = Math.hypot(dx, dy);
        if (!upright(g)) {
            g.setStroke(stroke(width));
            g.draw(new Line2D.Double(x1, y1, x2, y2));
            return;
        }
        Object old = crisp(g);
        if (dx == 0 || dy == 0) {
            int t = Math.max(1, (int) Math.round(width));
            double o = t / 2.0;
            if (dy == 0) g.fillRect((int) Math.round(Math.min(x1, x2)), (int) Math.round(y1 - o), Math.max(1, (int) Math.round(Math.abs(dx))), t);
            else g.fillRect((int) Math.round(x1 - o), (int) Math.round(Math.min(y1, y2)), t, Math.max(1, (int) Math.round(Math.abs(dy))));
        } else {
            boolean flat = Math.abs(dx) >= Math.abs(dy);
            double major = flat ? dx : dy, minor = flat ? dy : dx;
            double from = flat ? (dx > 0 ? x1 : x2) : (dy > 0 ? y1 : y2), side = flat ? (dx > 0 ? y1 : y2) : (dy > 0 ? x1 : x2);
            int n = Math.max(1, (int) Math.round(Math.abs(major) / PX)), a0 = (int) Math.round(from);
            int t = Math.max(width < PX ? 1 : PX, (int) Math.round(width * len / Math.abs(major)));
            double slope = minor / major;
            for (int i = 0; i < n; i++) {
                int b = (int) Math.round((side + (i + 0.5) * PX * slope - t / 2.0) / PX) * PX;
                if (flat) g.fillRect(a0 + i * PX, b, PX, t);
                else g.fillRect(b, a0 + i * PX, t, PX);
            }
        }
        restore(g, old);
    }

    public static void text(Graphics2D g, String s, double x, double y, Font f, Color c) {
        put(g, Lang.t(s), x, y, f, c, 0);
    }

    /** Draws text with its baseline adjusted so the glyphs are vertically centered on cy. */
    public static void textCentered(Graphics2D g, String s, double cx, double cy, Font f, Color c) {
        s = Lang.t(s);
        FontMetrics fm = g.getFontMetrics(f);
        put(g, s, cx - measure(g, s, f) / 2.0, cy + (fm.getAscent() - fm.getDescent()) / 2.0, f, c, 0.5);
    }

    public static void textLeftMid(Graphics2D g, String s, double x, double cy, Font f, Color c) {
        s = Lang.t(s);
        FontMetrics fm = g.getFontMetrics(f);
        put(g, s, x, cy + (fm.getAscent() - fm.getDescent()) / 2.0, f, c, 0);
    }

    public static void textRight(Graphics2D g, String s, double right, double y, Font f, Color c) {
        s = Lang.t(s);
        put(g, s, right - measure(g, s, f), y, f, c, 1);
    }

    // Pixel fonts are drawn with anti-aliasing off from an origin on a whole screen pixel, so every font pixel
    // covers whole screen pixels at any window scale. When the scale leaves font pixels slightly fractional
    // (1366×768 is 1.07×) the text is drawn up to 14% smaller so they land on exactly n screen pixels; `anchor`
    // (0 left, 0.5 centre, 1 right) keeps the box it was measured for.

    private static final Map<Font, Map<String, Integer>> WIDTHS = new HashMap<>();

    /** Cached advance of an already translated string (kerned fonts measure through a text layout). */
    private static int measure(Graphics2D g, String s, Font f) {
        Map<String, Integer> m = WIDTHS.computeIfAbsent(f, k -> new HashMap<>());
        Integer w = m.get(s);
        if (w == null) {
            if (m.size() > 6000) m.clear();
            w = g.getFontMetrics(f).stringWidth(s);
            m.put(s, w);
        }
        return w;
    }

    private static void put(Graphics2D g, String s, double x, double y, Font f, Color c, double anchor) {
        g.setColor(c);
        AffineTransform t = g.getTransform();
        double sc = t.getScaleX(), px = sc * f.getSize2D() / 16;
        if (!Theme.pixel(f) || t.getShearX() != 0 || t.getShearY() != 0 || t.getScaleY() != sc || px < 0.95) {
            // Smooth faces: antialiased with fractional metrics, so they stay sharp at any window size.
            Object oldAa = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING), oldFm = g.getRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setFont(f);
            g.drawString(s, (float) x, (float) y);
            if (oldAa != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, oldAa);
            if (oldFm != null) g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, oldFm);
            return;
        }
        Font use = f;
        double whole = Math.floor(px + 0.02);
        if (px - whole > 0.02 && whole / px < 0.86) {
            // Far between two whole sizes (a 1.46x window): plain pixels would come out 1 or 2 screen pixels
            // wide and look ragged, smoothing alone looks blurry. Render smoothly at screen resolution, then
            // push the edges back to solid or empty, so strokes stay even and the text stays sharp.
            sharpText(g, s, x, y, f, c, t, sc);
            return;
        }
        if (px - whole > 0.02 && whole >= 1 && whole / px >= 0.86) {
            use = Theme.resized(f, (float) (f.getSize2D() * whole / px));
            if (anchor > 0) x += (measure(g, s, f) - measure(g, s, use)) * anchor;
        }
        double ox = t.getTranslateX(), oy = t.getTranslateY();
        float sx = (float) ((Math.round(ox + x * sc) - ox) / sc), sy = (float) ((Math.round(oy + y * sc) - oy) / sc);
        Object old = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setFont(use);
        g.drawString(s, sx, sy);
        if (old != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, old);
    }

    private static final Map<String, java.awt.image.BufferedImage> SHARP = new java.util.LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, java.awt.image.BufferedImage> e) {
            return size() > 1500;
        }
    };

    private static final double HEAVY = Double.parseDouble(System.getProperty("font.heavy", "0.25"));
    private static final boolean SHADOW = Boolean.parseBoolean(System.getProperty("font.shadow", "true"));

    /** Adds a one-pixel dark shadow below and to the right of light text, like hand-made pixel UIs do. */
    private static java.awt.image.BufferedImage shadowed(java.awt.image.BufferedImage src, Color c) {
        int lum = (c.getRed() * 3 + c.getGreen() * 6 + c.getBlue()) / 10;
        if (lum < 110) return src;
        int w = src.getWidth() + 1, h = src.getHeight() + 1;
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        java.awt.image.BufferedImage dark = new java.awt.image.BufferedImage(src.getWidth(), src.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
        int[] p = src.getRGB(0, 0, src.getWidth(), src.getHeight(), null, 0, src.getWidth());
        for (int i = 0; i < p.length; i++) p[i] = ((p[i] >>> 24) * 190 / 255) << 24 | 0x120A0E;
        dark.setRGB(0, 0, src.getWidth(), src.getHeight(), p, 0, src.getWidth());
        g.drawImage(dark, 1, 1, null);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    /** Text drawn at screen resolution with near-binary edges; images are cached per text, font, colour and scale. */
    private static void sharpText(Graphics2D g, String s, double x, double y, Font f, Color c, AffineTransform t, double sc) {
        String key = s + '\u0000' + f.getName() + f.getSize2D() + '|' + c.getRGB() + '|' + Math.round(sc * 1000);
        java.awt.image.BufferedImage img = SHARP.get(key);
        Font dev = f.deriveFont((float) (f.getSize2D() * sc));
        int ascent;
        java.awt.image.BufferedImage probe = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D pg = probe.createGraphics();
        pg.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        FontMetrics fm = pg.getFontMetrics(dev);
        ascent = fm.getAscent();
        if (img == null) {
            int w = Math.max(1, (int) Math.ceil(fm.getStringBounds(s, pg).getWidth()) + 4), h = Math.max(1, fm.getAscent() + fm.getDescent() + 2);
            img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D ig = img.createGraphics();
            ig.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            ig.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            ig.setFont(dev);
            ig.setColor(Color.WHITE);
            ig.drawString(s, 1f, (float) ascent);
            if (HEAVY > 0 && !Theme.heavyFont(f)) ig.drawString(s, 1f + (float) (HEAVY * sc), (float) ascent);
            ig.dispose();
            int rgb = c.getRGB() & 0xFFFFFF, ca = c.getAlpha();
            int[] px = img.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) {
                int a = px[i] >>> 24;
                // steep curve: faint fringe goes, the core is solid, only a thin half-step stays
                int v = a < 70 ? 0 : a > 150 ? 255 : (a - 70) * 255 / 80;
                px[i] = v == 0 ? 0 : ((v * ca / 255) << 24) | rgb;
            }
            img.setRGB(0, 0, w, h, px, 0, w);
            if (SHADOW) img = shadowed(img, c);
            SHARP.put(key, img);
        }
        pg.dispose();
        int dx = (int) Math.round(t.getTranslateX() + x * sc) - 1, dy = (int) Math.round(t.getTranslateY() + y * sc) - ascent;
        AffineTransform keep = g.getTransform();
        g.setTransform(new AffineTransform());
        g.drawImage(img, dx, dy, null);
        g.setTransform(keep);
    }

    public static void shadowText(Graphics2D g, String s, double cx, double cy, Font f, Color c) {
        double o = Math.max(1, f.getSize() / 16);
        textCentered(g, s, cx + o, cy + o, f, new Color(12, 6, 10, 225));
        if (o > 1) textCentered(g, s, cx, cy + o * 2, f, new Color(12, 6, 10, 225));
        textCentered(g, s, cx, cy, f, c);
    }

    public static double width(Graphics2D g, String s, Font f) {
        return measure(g, Lang.t(s), f);
    }

    public static String ellipsize(Graphics2D g, String s, Font f, double maxW) {
        String full = Lang.t(s), t = full;
        if (measure(g, t, f) <= maxW) return s;
        while (t.length() > 1 && measure(g, t + "…", f) > maxW) t = t.substring(0, t.length() - 1);
        Lang.done(s, full, t + "…");
        return t + "…";
    }

    public static List<String> wrap(Graphics2D g, String text, Font f, double maxW) {
        String full = Lang.t(text);
        Wrapped key = new Wrapped(full, f, maxW, g.getTransform().getScaleX());
        List<String> known = WRAPPED.get(key);
        if (known == null) {
            if (WRAPPED.size() > 600) WRAPPED.clear();
            known = wrapNow(g, full, f, maxW);
            WRAPPED.put(key, known);
        }
        for (String l : known) Lang.done(text, full, l);
        return new ArrayList<>(known);
    }

    private record Wrapped(String text, Font font, double width, double scale) {
    }

    /** The same paragraphs are on screen in every picture, and taking them apart is slow. */
    private static final java.util.Map<Wrapped, List<String>> WRAPPED = new java.util.HashMap<>();

    private static List<String> wrapNow(Graphics2D g, String full, Font f, double maxW) {
        List<String> lines = new ArrayList<>();
        for (String para : full.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (measure(g, candidate, f) > maxW && !line.isEmpty()) {
                    lines.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(candidate);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

    /** Whether a stat line states an ability ("Can hit flying enemies"), in either language. */
    public static boolean good(String line) {
        return line.startsWith("Can hit") || line.startsWith(Lang.t("Can hit"));
    }

    public static boolean bad(String line) {
        return line.startsWith("Cannot") || line.startsWith(Lang.t("Cannot"));
    }

    /** Wrapped paragraph; returns the height used. */
    public static double paragraph(Graphics2D g, String text, double x, double y, double w, Font f, Color c, double lineH) {
        List<String> lines = wrap(g, text, f, w);
        for (int i = 0; i < lines.size(); i++) text(g, lines.get(i), x, y + i * lineH, f, c);
        return lines.size() * lineH;
    }

    /** Progress bar: ink casing, sunken track and a two-tone fill. */
    public static void bar(Graphics2D g, double x, double y, double w, double h, double frac, Color fg, Color bg) {
        int x0 = (int) Math.round(x), y0 = (int) Math.round(y), bw = (int) Math.round(w), bh = (int) Math.round(h);
        if (bw <= 0 || bh <= 0) return;
        Object old = crisp(g);
        boolean cased = bh >= 8;
        int e = cased ? PX : 0;
        if (cased) {
            g.setColor(Theme.INK);
            g.fillRect(x0 + PX, y0, bw - 2 * PX, bh);
            g.fillRect(x0, y0 + PX, PX, bh - 2 * PX);
            g.fillRect(x0 + bw - PX, y0 + PX, PX, bh - 2 * PX);
        }
        int ih = bh - 2 * e, iw = bw - 2 * e, fw = (int) Math.round(iw * Math.max(0, Math.min(1, frac)));
        if (frac > 0) fw = Math.max(Math.min(PX, iw), fw);
        g.setColor(bg);
        g.fillRect(x0 + e + fw, y0 + e, iw - fw, ih);
        if (fw > 0) {
            int hi = Math.max(1, ih / 3), lo = ih >= 6 ? Math.max(PX, ih / 4) : 0;
            g.setColor(Theme.shade(fg, 1.28));
            g.fillRect(x0 + e, y0 + e, fw, hi);
            g.setColor(fg);
            g.fillRect(x0 + e, y0 + e + hi, fw, ih - hi - lo);
            g.setColor(Theme.shade(fg, 0.72));
            g.fillRect(x0 + e, y0 + e + ih - lo, fw, lo);
        }
        restore(g, old);
    }
}
