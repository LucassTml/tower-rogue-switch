package java.awt;

import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ImageObserver;
import java.util.Map;

/** Draws into a {@link BufferedImage}. Colours, gradients, clips and transforms work as in Java2D; the pixels are made in {@link Gfx}. */
public final class Graphics2D extends Graphics {
    /** A saved clip, in pixels: a rectangle, and which of its pixels count unless mask is null. */
    private static final class Clip implements Shape {
        /** x0, y0, x1, y1, then the masks x, y and width. */
        final int[] r;
        final byte[] mask;

        Clip(int x0, int y0, int x1, int y1, byte[] mask, int mx, int my, int mw) {
            r = new int[]{x0, y0, Math.max(x0, x1), Math.max(y0, y1), mx, my, mw};
            this.mask = mask;
        }

        @Override
        public Path2D outline() {
            throw new UnsupportedOperationException();
        }

        boolean empty() {
            return r[0] >= r[2] || r[1] >= r[3];
        }
    }

    private final BufferedImage img;
    private final int[] d;
    private final int off, stride;
    private final boolean opaque;
    private final double[] t = {1, 0, 0, 1, 0, 0};
    private Clip clip;
    private int argb = 0xFFFFFFFF;
    private Paint paint = Color.WHITE;
    private AlphaComposite comp = AlphaComposite.SrcOver;
    private Stroke stroke = new BasicStroke(1);
    private Font font;
    private final Object[] hints = new Object[RenderingHints.SLOTS];
    private boolean smooth;

    public Graphics2D(BufferedImage img) {
        this.img = img;
        d = img.data;
        off = img.off;
        stride = img.stride;
        opaque = img.opaque;
        clip = new Clip(0, 0, img.w, img.h, null, 0, 0, 0);
    }

    public void dispose() {
    }

    // ---- for ui/pixel/PixelBuffer, which draws on the picture itself

    /** Where a rectangle starts in {@link #pixels}, or -1 if it would not appear there exactly as it is. */
    public int window(int x, int y, int w, int h) {
        boolean plain = t[0] == 1 && t[1] == 0 && t[2] == 0 && t[3] == 1 && t[4] == 0 && t[5] == 0 && comp.alpha == 1 && opaque;
        if (!plain || clip.mask != null || x < clip.r[0] || y < clip.r[1] || x + w > clip.r[2] || y + h > clip.r[3]) return -1;
        return off + y * stride + x;
    }

    public int[] pixels() {
        return d;
    }

    public int stride() {
        return stride;
    }

    // ---- state

    public void setColor(Color c) {
        if (c == null) return;
        paint = c;
        argb = c.value;
    }

    public void setPaint(Paint p) {
        if (p instanceof Color c) setColor(c);
        else if (p != null) paint = p;
    }

    public Paint getPaint() {
        return paint;
    }

    public void setComposite(Composite c) {
        comp = (AlphaComposite) c;
    }

    public Composite getComposite() {
        return comp;
    }

    public void setStroke(Stroke s) {
        stroke = s;
    }

    public void setFont(Font f) {
        if (f != null) font = f;
    }

    public FontMetrics getFontMetrics(Font f) {
        return new FontMetrics(f, fractional());
    }

    boolean fractional() {
        return hints[5] == RenderingHints.VALUE_FRACTIONALMETRICS_ON;
    }

    public void setRenderingHint(RenderingHints.Key k, Object v) {
        hints[k.slot] = v;
        if (k.slot == 0) smooth = v == RenderingHints.VALUE_ANTIALIAS_ON;
    }

    private static final Object[] DEFAULTS = {RenderingHints.VALUE_ANTIALIAS_OFF, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF, null, null,
            null, RenderingHints.VALUE_FRACTIONALMETRICS_OFF};
    private static final RenderingHints.Key[] KEYS = {RenderingHints.KEY_ANTIALIASING, RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.KEY_RENDERING,
            RenderingHints.KEY_STROKE_CONTROL, RenderingHints.KEY_INTERPOLATION, RenderingHints.KEY_FRACTIONALMETRICS};

    public Object getRenderingHint(RenderingHints.Key k) {
        return hints[k.slot] != null ? hints[k.slot] : DEFAULTS[k.slot];
    }

    public RenderingHints getRenderingHints() {
        RenderingHints h = new RenderingHints(null);
        for (int i = 0; i < hints.length; i++) if (hints[i] != null) h.put(KEYS[i], hints[i]);
        return h;
    }

    public void setRenderingHints(Map<?, ?> h) {
        for (int i = 0; i < hints.length; i++) hints[i] = h.get(KEYS[i]);
        smooth = hints[0] == RenderingHints.VALUE_ANTIALIAS_ON;
    }

    // ---- transform

    public void translate(double x, double y) {
        t[4] += t[0] * x + t[2] * y;
        t[5] += t[1] * x + t[3] * y;
    }

    public void translate(int x, int y) {
        translate((double) x, (double) y);
    }

    public void scale(double x, double y) {
        t[0] *= x;
        t[1] *= x;
        t[2] *= y;
        t[3] *= y;
    }

    public void rotate(double a) {
        double s = Math.sin(a), c = Math.cos(a), m00 = t[0], m10 = t[1];
        if (Math.abs(s) < 1e-15) s = 0;
        if (Math.abs(c) < 1e-15) c = 0;
        t[0] = c * m00 + s * t[2];
        t[1] = c * m10 + s * t[3];
        t[2] = c * t[2] - s * m00;
        t[3] = c * t[3] - s * m10;
    }

    public void rotate(double a, double x, double y) {
        translate(x, y);
        rotate(a);
        translate(-x, -y);
    }

    public AffineTransform getTransform() {
        return new AffineTransform(t);
    }

    public void setTransform(AffineTransform a) {
        System.arraycopy(a.m, 0, t, 0, 6);
    }

    private boolean upright() {
        return t[1] == 0 && t[2] == 0;
    }

    // ---- clip

    public Shape getClip() {
        return clip;
    }

    public void setClip(Shape s) {
        if (s instanceof Clip c) clip = c;
        else {
            clip = new Clip(0, 0, img.w, img.h, null, 0, 0, 0);
            if (s != null) clip(s);
        }
    }

    private static int edge(double v) {
        return (int) Math.ceil(v - 0.5);
    }

    private static double low(double a, double b) {
        return a < b ? a : b;
    }

    private static double high(double a, double b) {
        return a > b ? a : b;
    }

    public void clipRect(int x, int y, int w, int h) {
        if (w < 0) w = 0;
        if (h < 0) h = 0;
        if (!upright()) {
            clip(new Rectangle2D.Double(x, y, w, h));
            return;
        }
        double ax = t[0] * x + t[4], bx = t[0] * (x + (double) w) + t[4], ay = t[3] * y + t[5], by = t[3] * (y + (double) h) + t[5];
        int[] r = clip.r;
        clip = new Clip(Math.max(r[0], edge(low(ax, bx))), Math.max(r[1], edge(low(ay, by))), Math.min(r[2], edge(high(ax, bx))),
                Math.min(r[3], edge(high(ay, by))), clip.mask, r[4], r[5], r[6]);
    }

    public void clip(Shape s) {
        if (clip.empty()) return;
        Path2D p = s.outline();
        int[] r = clip.r;
        clip = new Clip(r[0], r[1], r[2], r[3], Gfx.mask(r, clip.mask, p.kinds, p.n, p.pts, p.evenOdd, t), r[0], r[1], r[2] - r[0]);
    }

    // ---- shapes

    private int faded(int c) {
        return comp.alpha == 1 ? c : Math.round((c >>> 24) * comp.alpha) << 24 | c & 0xFFFFFF;
    }

    public void fillRect(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0 || clip.empty()) return;
        if (!upright() || !(paint instanceof Color)) {
            fill(new Rectangle2D.Double(x, y, w, h));
            return;
        }
        double ax = t[0] * x + t[4], bx = t[0] * (x + (double) w) + t[4], ay = t[3] * y + t[5], by = t[3] * (y + (double) h) + t[5];
        if (smooth && (ax != Math.rint(ax) || bx != Math.rint(bx) || ay != Math.rint(ay) || by != Math.rint(by))) {
            fill(new Rectangle2D.Double(x, y, w, h));
            return;
        }
        int[] r = clip.r;
        int x0 = Math.max(r[0], edge(low(ax, bx))), y0 = Math.max(r[1], edge(low(ay, by))), x1 = Math.min(r[2], edge(high(ax, bx))), y1 = Math.min(r[3], edge(high(ay, by)));
        int c = faded(argb);
        if (x0 < x1 && y0 < y1 && c >>> 24 != 0) Gfx.rect(d, off, stride, opaque, x0, y0, x1, y1, c, comp.rule, clip.mask, r[4], r[5], r[6]);
    }

    private void path(Shape s, BasicStroke k) {
        if (clip.empty()) return;
        Path2D p = s.outline();
        if (p.n == 0) return;
        double[] at = null;
        int[] colors = null;
        int c = argb;
        if (paint instanceof Gradient g) {
            at = g.where();
            colors = g.colors();
        } else {
            c = faded(argb);
            if (c >>> 24 == 0) return;
        }
        Gfx.path(d, off, stride, opaque, clip.r, clip.mask, p.kinds, p.n, p.pts, p.evenOdd, t, smooth,
                k == null ? -1 : k.width, k == null ? 0 : k.cap, k == null ? 0 : k.join, k == null ? 0 : k.miter, k == null ? null : k.dash,
                c, comp.rule, at, colors, Math.round(comp.alpha * 255));
    }

    public void fill(Shape s) {
        path(s, null);
    }

    public void draw(Shape s) {
        path(s, (BasicStroke) stroke);
    }

    public void drawLine(int x1, int y1, int x2, int y2) {
        draw(new Line2D.Double(x1, y1, x2, y2));
    }

    public void drawRect(int x, int y, int w, int h) {
        draw(new Rectangle2D.Double(x, y, w, h));
    }

    public void drawOval(int x, int y, int w, int h) {
        draw(new Ellipse2D.Double(x, y, w, h));
    }

    public void fillOval(int x, int y, int w, int h) {
        fill(new Ellipse2D.Double(x, y, w, h));
    }

    public void drawArc(int x, int y, int w, int h, int start, int extent) {
        draw(new Arc2D.Double(x, y, w, h, start, extent, Arc2D.OPEN));
    }

    public void fillArc(int x, int y, int w, int h, int start, int extent) {
        fill(new Arc2D.Double(x, y, w, h, start, extent, Arc2D.PIE));
    }

    public void fillPolygon(int[] x, int[] y, int n) {
        fill(new Polygon(x, y, n));
    }

    // ---- images

    public boolean drawImage(Image i, int x, int y, ImageObserver o) {
        BufferedImage b = (BufferedImage) i;
        return b == null || drawImage(b, x, y, x + b.w, y + b.h, 0, 0, b.w, b.h, o);
    }

    public boolean drawImage(Image i, int x, int y, int w, int h, ImageObserver o) {
        BufferedImage b = (BufferedImage) i;
        return b == null || drawImage(b, x, y, x + w, y + h, 0, 0, b.w, b.h, o);
    }

    public boolean drawImage(Image i, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, ImageObserver o) {
        BufferedImage b = (BufferedImage) i;
        int alpha = Math.round(comp.alpha * 255);
        if (b == null || alpha == 0 || sx1 == sx2 || sy1 == sy2 || dx1 == dx2 || dy1 == dy2 || clip.empty()) return true;
        double kx = (dx2 - dx1) / (double) (sx2 - sx1), ky = (dy2 - dy1) / (double) (sy2 - sy1), ex = dx1 - sx1 * kx, ey = dy1 - sy1 * ky;
        double[] m = {t[0] * kx, t[1] * kx, t[2] * ky, t[3] * ky, t[0] * ex + t[2] * ey + t[4], t[1] * ex + t[3] * ey + t[5]};
        int[] r = {Math.max(0, Math.min(sx1, sx2)), Math.max(0, Math.min(sy1, sy2)), Math.min(b.w, Math.max(sx1, sx2)), Math.min(b.h, Math.max(sy1, sy2))};
        if (r[0] < r[2] && r[1] < r[3]) Gfx.image(d, off, stride, opaque, clip.r, clip.mask, b.data, b.off, b.stride, b.opaque, r, m,
                hints[4] == RenderingHints.VALUE_INTERPOLATION_BILINEAR, alpha, comp.rule);
        return true;
    }

    // ---- text

    public void drawString(String s, float x, float y) {
        int c = faded(argb);
        if (s.isEmpty() || c >>> 24 == 0 || clip.empty()) return;
        Gfx.text(d, off, stride, opaque, clip.r, clip.mask, font.id, font.size, font.kern, font.tracking, fractional(),
                hints[1] == RenderingHints.VALUE_TEXT_ANTIALIAS_ON, s, x, y, t, c, comp.rule);
    }

    public void drawString(String s, int x, int y) {
        drawString(s, (float) x, (float) y);
    }
}
