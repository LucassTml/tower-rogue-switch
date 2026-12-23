package io.github.lucasstml.towerrogue.ui.pixel;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Raw ARGB pixels of an animation strip, ready for {@link PixelBuffer}. It knows the opaque
 * bounds of its frames, so feet can stand on the ground and health bars sit right above heads.
 */
public final class Strip {
    private static final Map<String, Strip> CACHE = new HashMap<>();

    public final int fw, fh, frames;
    /** Opaque bounds over every frame, in art pixels (bottom and right are exclusive). */
    public final int top, bottom, left, right;
    final int[][] px;
    private final BufferedImage[] images;
    private final Map<Integer, BufferedImage> tinted = new HashMap<>();
    private volatile Strip outline;

    private Strip(int fw, int fh, int[][] px) {
        this.fw = fw;
        this.fh = fh;
        this.frames = px.length;
        this.px = px;
        this.images = new BufferedImage[px.length];
        int t = fh, b = 0, l = fw, r = 0;
        for (int[] f : px) {
            for (int i = 0; i < f.length; i++) {
                if ((f[i] >>> 24) < 128) continue;
                int x = i % fw, y = i / fw;
                t = Math.min(t, y);
                b = Math.max(b, y + 1);
                l = Math.min(l, x);
                r = Math.max(r, x + 1);
            }
        }
        top = b == 0 ? 0 : t;
        bottom = b == 0 ? fh : b;
        left = r == 0 ? 0 : l;
        right = r == 0 ? fw : r;
    }

    /** The strip of a sprite file, or null when the file does not exist. */
    public static Strip load(String name, int frameWidth) {
        synchronized (CACHE) {
            if (CACHE.containsKey(name)) return CACHE.get(name);
        }
        Sprites.Sprite s = Sprites.get(name, frameWidth);
        Strip out = null;
        if (s != null) {
            int[][] px = new int[s.frames()][];
            for (int i = 0; i < px.length; i++) px[i] = s.frame(i).getRGB(0, 0, s.fw(), s.fh(), null, 0, s.fw());
            out = new Strip(s.fw(), s.fh(), px);
        }
        synchronized (CACHE) {
            if (CACHE.containsKey(name)) return CACHE.get(name);
            CACHE.put(name, out);
        }
        return out;
    }

    /** A strip painted by code at art resolution: the stand-in for a missing file. */
    public static Strip paint(String key, int fw, int fh, int frames, BiConsumer<Graphics2D, Integer> painter) {
        synchronized (CACHE) {
            if (CACHE.containsKey("~" + key)) return CACHE.get("~" + key);
        }
        Strip made = painted(fw, fh, frames, painter);
        synchronized (CACHE) {
            CACHE.put("~" + key, made);
        }
        return made;
    }

    private static Strip painted(int fw, int fh, int frames, BiConsumer<Graphics2D, Integer> painter) {
        int[][] px = new int[frames][];
        for (int i = 0; i < frames; i++) {
            BufferedImage img = new BufferedImage(fw, fh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            painter.accept(g, i);
            g.dispose();
            px[i] = img.getRGB(0, 0, fw, fh, null, 0, fw);
        }
        return new Strip(fw, fh, px);
    }

    public int frameAt(double time, double fps) {
        return Math.floorMod((int) Math.floor(time * fps), frames);
    }

    /** Colour at a pixel of a frame (0 outside). */
    public int argb(int frame, int x, int y) {
        return x < 0 || y < 0 || x >= fw || y >= fh ? 0 : px[Math.floorMod(frame, frames)][y * fw + x];
    }

    /** A frame as an image, for screens that draw with Graphics2D. */
    public BufferedImage image(int frame) {
        int k = Math.floorMod(frame, frames);
        if (images[k] == null) {
            BufferedImage made = new BufferedImage(fw, fh, BufferedImage.TYPE_INT_ARGB);
            made.setRGB(0, 0, fw, fh, px[k], 0, fw);
            images[k] = made; // Only when finished: art is also loaded in the background
        }
        return images[k];
    }

    /** A frame blended towards {@code rgb} ({@code strength} 0..1), cached. */
    public BufferedImage image(int frame, int rgb, double strength) {
        int k = Math.floorMod(frame, frames), q = (int) Math.round(Math.max(0, Math.min(1, strength)) * 15);
        if (q == 0) return image(k);
        return tinted.computeIfAbsent((((rgb & 0xFFFFFF) * 31 + q) * 31) + k, key -> {
            BufferedImage out = new BufferedImage(fw, fh, BufferedImage.TYPE_INT_ARGB);
            int[] p = new int[fw * fh];
            for (int i = 0; i < p.length; i++) p[i] = (px[k][i] & 0xFF000000) | PixelBuffer.mix(px[k][i] & 0xFFFFFF, rgb, q * 256 / 15);
            out.setRGB(0, 0, fw, fh, p, 0, fw);
            return out;
        });
    }

    /** White silhouettes one pixel larger than the sprite on every side; drawn underneath it as an aura. */
    public Strip outline() {
        if (outline != null) return outline;
        int w = fw + 2, h = fh + 2;
        int[][] out = new int[frames][w * h];
        for (int f = 0; f < frames; f++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    boolean solid = false;
                    for (int d = 0; d < 5 && !solid; d++) {
                        int sx = x - 1 + (d == 1 ? 1 : d == 2 ? -1 : 0), sy = y - 1 + (d == 3 ? 1 : d == 4 ? -1 : 0);
                        solid = (argb(f, sx, sy) >>> 24) > 128;
                    }
                    if (solid) out[f][y * w + x] = 0xFFFFFFFF;
                }
            }
        }
        return outline = new Strip(w, h, out);
    }
}
