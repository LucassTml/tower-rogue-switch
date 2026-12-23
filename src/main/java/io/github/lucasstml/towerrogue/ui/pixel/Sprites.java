package io.github.lucasstml.towerrogue.ui.pixel;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Pixel-art sprites from {@code /sprites/<name>.png}. A file is a horizontal strip of frames;
 * one art pixel is drawn as {@value #SCALE} virtual pixels, always nearest-neighbour. Missing
 * files return null so callers can fall back to procedural art.
 */
public final class Sprites {
    /** Virtual pixels per art pixel for anything on the battlefield. */
    public static final int SCALE = 2;

    private static final Map<String, Sprite> CACHE = new HashMap<>();

    private Sprites() {
    }

    /** @param image the whole strip; {@code fw} is the frame width */
    public record Sprite(BufferedImage image, int fw, int fh, int frames, Map<Integer, BufferedImage> tints) {
        public BufferedImage frame(int i) {
            int k = Math.floorMod(i, frames);
            return image.getSubimage(k * fw, 0, fw, fh);
        }

        public int frameAt(double time, double fps) {
            return (int) Math.floor(time * fps) % Math.max(1, frames);
        }

        /** A frame with every opaque pixel blended towards {@code rgb}; cached per colour and strength. */
        public BufferedImage tinted(int i, int rgb, double strength) {
            int k = Math.floorMod(i, frames), q = (int) Math.round(Math.max(0, Math.min(1, strength)) * 15);
            if (q == 0) return frame(k);
            return tints.computeIfAbsent(((rgb & 0xFFFFFF) * 31 + q) * 31 + k, x -> {
                BufferedImage out = new BufferedImage(fw, fh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = out.createGraphics();
                g.drawImage(frame(k), 0, 0, null);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_ATOP, q / 15f));
                g.setColor(new java.awt.Color(rgb & 0xFFFFFF));
                g.fillRect(0, 0, fw, fh);
                g.dispose();
                return out;
            });
        }
    }

    /** Square frames (frame width = strip height). */
    public static Sprite get(String name) {
        return get(name, 0);
    }

    /** @param frameWidth frame width in art pixels, or 0 for square frames */
    public static Sprite get(String name, int frameWidth) {
        synchronized (CACHE) {
            if (CACHE.containsKey(name)) return CACHE.get(name);
        }
        Sprite s = null; // Read outside the lock: the game never waits for the art being loaded ahead
        try (InputStream in = Sprites.class.getResourceAsStream("/sprites/" + name + ".png")) {
            if (in != null) {
                BufferedImage raw = ImageIO.read(in);
                BufferedImage img = new BufferedImage(raw.getWidth(), raw.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = img.createGraphics();
                g.drawImage(raw, 0, 0, null);
                g.dispose();
                int fw = frameWidth > 0 ? Math.min(frameWidth, img.getWidth()) : Math.min(img.getHeight(), img.getWidth());
                s = new Sprite(img, fw, img.getHeight(), Math.max(1, img.getWidth() / fw), new HashMap<>());
            }
        } catch (IOException e) {
            System.err.println("Could not read sprite " + name + ": " + e.getMessage());
        }
        synchronized (CACHE) {
            if (CACHE.containsKey(name)) return CACHE.get(name);
            CACHE.put(name, s);
        }
        return s;
    }

    /** Draws a frame centred on (cx, cy), {@code scale} virtual pixels per art pixel. */
    public static void draw(Graphics2D g, BufferedImage frame, double cx, double cy, double scale, boolean flipX) {
        double w = frame.getWidth() * scale, h = frame.getHeight() * scale;
        int x = (int) Math.round(cx - w / 2), y = (int) Math.round(cy - h / 2), iw = (int) Math.round(w), ih = (int) Math.round(h);
        Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (flipX) g.drawImage(frame, x + iw, y, -iw, ih, null);
        else g.drawImage(frame, x, y, iw, ih, null);
        if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
    }

    /** Convenience: draws an icon fitted into a {@code size}-pixel box. Returns false if the sprite is missing. */
    public static boolean icon(Graphics2D g, String name, double cx, double cy, double size, double time) {
        Sprite s = get(name);
        if (s == null) return false;
        draw(g, s.frame(s.frameAt(time, 4)), cx, cy, size / Math.max(s.fw(), s.fh()), false);
        return true;
    }
}
