package io.github.lucasstml.towerrogue.ui.pixel;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Software canvas for the battlefield. Everything is written straight into an RGB array, which
 * keeps tints, flips and translucent pixel shapes cheap even with hundreds of entities; the
 * finished picture reaches the screen as a single image.
 *
 * <p>Positions are virtual pixels and snap to the 2-pixel grid of the art. Alpha goes from 0 to 256.
 */
public final class PixelBuffer {
    public static final int DOT = Sprites.SCALE;

    public final int w, h;
    /** Extra rows above y = 0, so tall sprites on the first row keep their heads. */
    public final int head;
    private final BufferedImage image;
    private final int[] data;

    public PixelBuffer(int w, int h) {
        this(w, h, 0);
    }

    public PixelBuffer(int w, int h, int head) {
        this.w = w;
        this.h = h;
        this.head = head;
        this.image = new BufferedImage(w, h + head, BufferedImage.TYPE_INT_RGB);
        this.data = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    public BufferedImage image() {
        finish();
        return image;
    }

    public Graphics2D graphics() {
        finish();
        return image.createGraphics();
    }

    // ---- the actual drawing: switch/native/pixels.cpp

    private static native void rect0(int[] data, int w, int h, int head, int x, int y, int rw, int rh, int rgb, int alpha);

    private static native void line0(int[] data, int w, int h, int head, double x1, double y1, double x2, double y2, int size, int rgb, int alpha);

    private static native void ring0(int[] data, int w, int h, int head, double cx, double cy, double r, int thick, int rgb, int alpha, int dash, double phase);

    private static native void ellipse0(int[] data, int w, int h, int head, double cx, double cy, double rx, double ry, int rgb, int alpha, boolean dither);

    private static native void blit0(int[] data, int w, int h, int head, int[] art, int fw, int left, int top, int right, int bottom, int x, int y, int scale, boolean flip, int tint, int tintA, int alpha);

    private static native void arc0(int[] data, int w, int h, int head, double cx, double cy, double r, int thick, double part, int rgb, int alpha);

    private static native void copy0(int[] data, int w, int h, int head, int[] from);

    private static native void grey0(int[] data, int w, int h, int head, int amount);

    private static native void collect0(int[] data, int w, int h, int head, int[] onto, int off, int stride);

    private static native void finish0();

    private boolean collecting;

    /**
     * From now until {@link #image}, drawing is only noted down; then several processor cores do it at once.
     * One canvas at a time, and the sprites and pictures used must stay alive until then.
     */
    public void collect() {
        collecting = true;
        collect0(data, w, h, head, null, 0, w);
    }

    /**
     * Like {@link #collect}, but {@link #land} puts the drawing straight onto the picture g draws on, with this
     * canvas' top-left corner at (x, y): no copy in between. False, and nothing happens, where that cannot be done.
     */
    public boolean collectOnto(Graphics2D g, int x, int y) {
        int off = g.window(x, y, w, h + head);
        if (off < 0) return false;
        collecting = true;
        collect0(data, w, h, head, g.pixels(), off, g.stride());
        return true;
    }

    public void land() {
        finish();
    }

    private void finish() {
        if (!collecting) return;
        collecting = false;
        finish0();
    }

    private static native void fade0(int[] data, int[] towards, int from, int n, int amount);

    public void copyFrom(PixelBuffer o) {
        copy0(data, w, h, head, o.data);
    }

    /** {@code a} blended towards {@code b} by {@code t}/256. */
    public static int mix(int a, int b, int t) {
        int rb = a & 0xFF00FF, g = a & 0xFF00;
        rb += (((b & 0xFF00FF) - rb) * t) >> 8;
        g += (((b & 0xFF00) - g) * t) >> 8;
        return (rb & 0xFF00FF) | (g & 0xFF00);
    }

    public static int snap(double v) {
        return (int) Math.floor(v / DOT + 0.5) * DOT;
    }

    /** Solid or translucent rectangle in exact virtual pixels. */
    public void rect(int x, int y, int rw, int rh, int rgb, int alpha) {
        if (alpha > 0) rect0(data, w, h, head, x, y, rw, rh, rgb, alpha);
    }

    /** Square of {@code size} art pixels centred on a point. */
    public void dot(double x, double y, int size, int rgb, int alpha) {
        int s = size * DOT;
        rect(snap(x - s / 2.0), snap(y - s / 2.0), s, s, rgb, alpha);
    }

    /** Straight line, {@code size} art pixels thick; its pixels never overlap, so translucent lines stay even. */
    public void line(double x1, double y1, double x2, double y2, int size, int rgb, int alpha) {
        line0(data, w, h, head, x1, y1, x2, y2, size, rgb, alpha);
    }

    /** Pixel circle outline, {@code thick} art pixels wide. With {@code dash} > 0 only every other group of pixels is drawn. */
    public void ring(double cx, double cy, double r, int thick, int rgb, int alpha, int dash, double phase) {
        ring0(data, w, h, head, cx, cy, r, thick, rgb, alpha, dash, phase);
    }

    public void ring(double cx, double cy, double r, int thick, int rgb, int alpha) {
        ring(cx, cy, r, thick, rgb, alpha, 0, 0);
    }

    /** Filled pixel ellipse. {@code dither} draws a checkerboard, which reads as a lighter veil. */
    public void ellipse(double cx, double cy, double rx, double ry, int rgb, int alpha, boolean dither) {
        ellipse0(data, w, h, head, cx, cy, rx, ry, rgb, alpha, dither);
    }

    public void disc(double cx, double cy, double r, int rgb, int alpha) {
        ellipse(cx, cy, r, r, rgb, alpha, false);
    }

    /**
     * Draws a frame with its top-left corner at (x, y), in virtual pixels.
     *
     * @param tint  colour blended over the sprite by {@code tintA}/256
     * @param alpha 256 = opaque
     */
    public void blit(Strip s, int frame, int x, int y, int scale, boolean flip, int tint, int tintA, int alpha) {
        blit0(data, w, h, head, s.px[Math.floorMod(frame, s.frames)], s.fw, s.left, s.top, s.right, s.bottom, x, y, scale, flip, tint, tintA, alpha);
    }

    /** Draws a frame rotated in steps of 22.5 degrees around its centre, nearest neighbour on the art grid. */
    public void blitRotated(Strip s, int frame, double cx, double cy, double angle, int scale) {
        double a = Math.round(angle / (Math.PI / 8)) * (Math.PI / 8), cos = Math.cos(a), sin = Math.sin(a);
        int m = (int) Math.ceil(Math.hypot(s.fw, s.fh) / 2), ox = snap(cx), oy = snap(cy), f = Math.floorMod(frame, s.frames);
        for (int y = -m; y <= m; y++) {
            for (int x = -m; x <= m; x++) {
                int sx = (int) Math.floor(x * cos + y * sin + s.fw / 2.0), sy = (int) Math.floor(-x * sin + y * cos + s.fh / 2.0);
                int c = s.argb(f, sx, sy);
                if ((c >>> 24) > 0) rect(ox + x * scale, oy + y * scale, scale, scale, c & 0xFFFFFF, (c >>> 24) == 255 ? 256 : c >>> 24);
            }
        }
    }

    /** Clockwise arc starting at the top that covers {@code part} (0..1) of a circle: a countdown. */
    public void arc(double cx, double cy, double r, int thick, double part, int rgb, int alpha) {
        arc0(data, w, h, head, cx, cy, r, thick, part, rgb, alpha);
    }

    /** Moves one row (counted from the top of the picture) a little closer to another picture. */
    public void fadeRowTo(PixelBuffer o, int row, int amount) {
        fade0(data, o.data, row * w, w, amount);
    }

    /** Blends the whole picture towards a colour. */
    public void veil(int rgb, int alpha) {
        rect(0, -head, w, h + head, rgb, alpha);
    }

    /** Drains the colour out of the picture ({@code amount} 0..256). */
    public void desaturate(int amount) {
        if (amount <= 0) return;
        grey0(data, w, h, head, amount);
    }
}
