package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.content.EnemyDef;
import io.github.lucasstml.towerrogue.content.EnemyShape;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.ui.pixel.Sprites;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.HashMap;
import java.util.Map;

/**
 * Looks up the sprite strips of towers, enemies and projectiles. Anything without a sprite file
 * falls back to the procedural painters below, rendered once at art resolution, so callers
 * never need to know which one they got.
 */
public final class Art {
    private static final Map<String, Strip> TOWERS = new HashMap<>(), ENEMIES = new HashMap<>(), SHOTS = new HashMap<>();

    /** Equipped skin per tower id; the live map of the profile, so a change shows at once. */
    private static Map<String, Integer> skins = Map.of();

    private Art() {
    }

    public static void useSkins(Map<String, Integer> equipped) {
        skins = equipped;
    }

    public static int skin(TowerDef def) {
        return skins.getOrDefault(def.id(), 0);
    }

    // ================================================================== sprites

    /** 32x40, base at the bottom of the frame, in the equipped skin. */
    public static Strip towerStrip(TowerDef def) {
        return towerStrip(def, skin(def));
    }

    /** @param skin 0 for the original look; a skin without a file also shows the original */
    public static Strip towerStrip(TowerDef def, int skin) {
        Strip look = skinStrip(def, skin, "");
        if (look != null) return look;
        Strip known = TOWERS.get(def.id());
        return known != null ? known : TOWERS.computeIfAbsent(def.id(), id -> {
            Strip s = Strip.load("towers/" + id, 32);
            return s != null ? s : Strip.paint("tower/" + id, 32, 40, 4, (g, f) -> {
                hints(g);
                paintTower(g, def, 16, 25, 28, -Math.PI / 3, f * 0.35);
            });
        });
    }

    /** Frames shown right after a shot, or null. */
    public static Strip towerFireStrip(TowerDef def) {
        return towerFireStrip(def, skin(def));
    }

    public static Strip towerFireStrip(TowerDef def, int skin) {
        // A skin without its own fire frames keeps still rather than flashing the original look.
        if (skinStrip(def, skin, "") != null) return skinStrip(def, skin, "_fire");
        return Strip.load("towers/" + def.id() + "_fire", 32);
    }

    private static Strip skinStrip(TowerDef def, int skin, String suffix) {
        return skin <= 0 ? null : Strip.load("skins/" + def.id() + "_" + skin + suffix, 32);
    }

    /** 24x24 (48x48 for bosses), facing right. */
    public static Strip enemyStrip(EnemyDef d) {
        Strip known = ENEMIES.get(d.id());
        return known != null ? known : ENEMIES.computeIfAbsent(d.id(), id -> {
            Strip s = Strip.load((d.boss() ? "bosses/" : "enemies/") + id, 0);
            if (s == null) s = Strip.load((d.boss() ? "enemies/" : "bosses/") + id, 0);
            int size = d.boss() ? 48 : 24;
            double r = d.boss() ? 14 : Math.max(5, Math.min(8, d.radius() * 24));
            return s != null ? s : Strip.paint("enemy/" + id, size, size, 4, (g, f) -> {
                hints(g);
                double bob = f % 2 == 0 ? 0 : 1;
                paintEnemy(g, d, size / 2.0, size - 2 - r - bob, r, f * 0.11);
            });
        });
    }

    /** 12x12 pointing right, or null when neither the tower nor its art family has one. */
    public static Strip projectileStrip(TowerDef def) {
        Strip known = SHOTS.get(def.id());
        return known != null ? known : SHOTS.computeIfAbsent(def.id(), id -> {
            Strip s = Strip.load("projectiles/" + id, 0);
            if (s == null) s = Strip.load("projectiles/" + def.art(), 0);
            Color c = Theme.rgb(def.color());
            return s != null ? s : Strip.paint("shot/" + id, 12, 12, 1, (g, f) -> {
                g.setColor(new Color(0x1B1018));
                g.fillRect(2, 4, 8, 4);
                g.fillRect(4, 3, 5, 6);
                g.setColor(c);
                g.fillRect(3, 5, 6, 2);
                g.fillRect(5, 4, 3, 4);
                g.setColor(Theme.shade(c, 1.6));
                g.fillRect(7, 5, 1, 1);
            });
        });
    }

    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    /** Draws a strip frame centred on (cx, cy), {@code scale} virtual pixels per art pixel. */
    public static void draw(Graphics2D g, Strip s, int frame, double cx, double cy, double scale, boolean flip) {
        Sprites.draw(g, s.image(frame), cx, cy, scale, flip);
    }

    /** Largest whole scale at which {@code art} pixels fit {@code box} virtual pixels (at least 1). */
    public static int fit(double box, int art) {
        return Math.max(1, (int) Math.floor(box / art + 0.15));
    }

    // ================================================================== towers

    /**
     * Tower portrait for cards and lists, centred in a box of about {@code s} pixels.
     *
     * @param level drawn as pips, 0 for none; {@code specialized} adds a gem
     */
    public static void tower(Graphics2D g, TowerDef def, double cx, double cy, double s, double aim, int level,
                             boolean specialized, double time, boolean disabled) {
        Strip st = towerStrip(def);
        int scale = fit(s * 1.12, 36);
        int frame = st.frameAt(time, 5);
        // Sprites stand on the bottom edge of their frame: centre what is visible instead.
        double oy = (st.fh / 2.0 - (st.top + st.bottom) / 2.0) * scale;
        draw(g, st, frame, cx, cy + oy, scale, Math.cos(aim) < -0.2);
        if (disabled) Sprites.draw(g, st.image(frame, 0x223048, 0.6), cx, cy + oy, scale, Math.cos(aim) < -0.2);
        double py = cy + (st.bottom - st.top) * scale / 2.0 - 4;
        for (int i = 0; i < level; i++) pip(g, cx - (level - 1) * 5 + i * 10, py, 0xF2C14E);
        if (specialized) pip(g, cx + 14 * scale, cy - 14 * scale, 0xC56CF0);
    }

    private static void pip(Graphics2D g, double cx, double cy, int rgb) {
        int x = (int) Math.round(cx), y = (int) Math.round(cy);
        g.setColor(new Color(0x1B1018));
        g.fillRect(x - 4, y - 4, 8, 8);
        g.setColor(Theme.rgb(rgb));
        g.fillRect(x - 2, y - 2, 4, 4);
    }

    private static void paintTower(Graphics2D g, TowerDef def, double cx, double cy, double s, double aim, double time) {
        Color c = Theme.rgb(def.color());
        // stone platform
        double p = s * 0.84;
        Draw.fillRound(g, cx - p / 2 + 2, cy - p / 2 + 4, p, p, s * 0.25, new Color(0, 0, 0, 80));
        g.setPaint(new GradientPaint((float) cx, (float) (cy - p / 2), new Color(0x4A5063), (float) cx, (float) (cy + p / 2), new Color(0x2A2E3B)));
        g.fill(new RoundRectangle2D.Double(cx - p / 2, cy - p / 2, p, p, s * 0.25, s * 0.25));
        Draw.strokeRound(g, cx - p / 2, cy - p / 2, p, p, s * 0.25, new Color(0x5E6680), 1.2);

        switch (def.art()) {
            case "archer" -> archer(g, cx, cy, s, aim, c);
            case "cannon" -> cannon(g, cx, cy, s, aim, c);
            case "frost" -> frost(g, cx, cy, s, c, time);
            case "brazier" -> brazier(g, cx, cy, s, time);
            case "venom" -> venom(g, cx, cy, s, aim, c, time);
            case "tesla" -> tesla(g, cx, cy, s, c, time);
            case "mortar" -> mortar(g, cx, cy, s, aim, c);
            case "ballista" -> ballista(g, cx, cy, s, aim, c);
            case "beacon" -> beacon(g, cx, cy, s, c, time);
            case "alchemist" -> alchemist(g, cx, cy, s, c, time);
            case "obelisk" -> obelisk(g, cx, cy, s, c, time);
            default -> Draw.circle(g, cx, cy, s * 0.25, c);
        }

    }

    private static void rotated(Graphics2D g, double cx, double cy, double angle, Runnable draw) {
        AffineTransform old = g.getTransform();
        g.rotate(angle, cx, cy);
        draw.run();
        g.setTransform(old);
    }

    private static void archer(Graphics2D g, double cx, double cy, double s, double aim, Color c) {
        Draw.circle(g, cx, cy, s * 0.26, Theme.shade(c, 0.55));
        Draw.circle(g, cx, cy, s * 0.21, Theme.shade(c, 0.85));
        rotated(g, cx, cy, aim, () -> {
            g.setColor(new Color(0x6B4A2A));
            g.setStroke(Draw.stroke(s * 0.06));
            g.draw(new Arc2D.Double(cx - s * 0.1, cy - s * 0.24, s * 0.36, s * 0.48, -70, 140, Arc2D.OPEN));
            Draw.line(g, cx + s * 0.14, cy - s * 0.22, cx + s * 0.14, cy + s * 0.22, new Color(0xE9E6DF), 1);
            Draw.line(g, cx - s * 0.12, cy, cx + s * 0.3, cy, new Color(0xD9D4C7), s * 0.035);
            Draw.circle(g, cx + s * 0.31, cy, s * 0.03, new Color(0xB0B8C8));
        });
    }

    private static void cannon(Graphics2D g, double cx, double cy, double s, double aim, Color c) {
        Draw.circle(g, cx, cy, s * 0.27, Theme.shade(c, 0.6));
        rotated(g, cx, cy, aim, () -> {
            g.setPaint(new GradientPaint((float) cx, (float) (cy - s * 0.09), new Color(0x8D8F99), (float) cx, (float) (cy + s * 0.09), new Color(0x3A3C45)));
            g.fill(new RoundRectangle2D.Double(cx - s * 0.05, cy - s * 0.09, s * 0.42, s * 0.18, s * 0.06, s * 0.06));
            Draw.fillRound(g, cx + s * 0.32, cy - s * 0.11, s * 0.08, s * 0.22, s * 0.04, new Color(0x2A2C33));
        });
        Draw.circle(g, cx, cy, s * 0.16, Theme.shade(c, 0.9));
        Draw.circle(g, cx - s * 0.04, cy - s * 0.05, s * 0.05, new Color(255, 255, 255, 70));
    }

    private static void frost(Graphics2D g, double cx, double cy, double s, Color c, double time) {
        double pulse = 0.5 + 0.5 * Math.sin(time * 2.5);
        glow(g, cx, cy, s * (0.38 + 0.04 * pulse), c, 0.35);
        Path2D crystal = new Path2D.Double();
        crystal.moveTo(cx, cy - s * 0.36);
        crystal.lineTo(cx + s * 0.14, cy - s * 0.02);
        crystal.lineTo(cx, cy + s * 0.26);
        crystal.lineTo(cx - s * 0.14, cy - s * 0.02);
        crystal.closePath();
        g.setPaint(new GradientPaint((float) cx, (float) (cy - s * 0.36), new Color(0xE6FAFF), (float) cx, (float) (cy + s * 0.26), Theme.shade(c, 0.7)));
        g.fill(crystal);
        g.setColor(new Color(255, 255, 255, 160));
        g.setStroke(Draw.stroke(1));
        g.draw(crystal);
        for (int k = -1; k <= 1; k += 2) {
            Path2D side = new Path2D.Double();
            double bx = cx + k * s * 0.17;
            side.moveTo(bx, cy - s * 0.16);
            side.lineTo(bx + k * s * 0.07, cy + s * 0.04);
            side.lineTo(bx, cy + s * 0.16);
            side.lineTo(bx - k * s * 0.05, cy + s * 0.02);
            side.closePath();
            g.setColor(Theme.shade(c, 0.95));
            g.fill(side);
        }
    }

    private static void brazier(Graphics2D g, double cx, double cy, double s, double time) {
        glow(g, cx, cy - s * 0.05, s * 0.4, new Color(0xFF8A3D), 0.4 + 0.1 * Math.sin(time * 7));
        g.setColor(new Color(0x3A2A22));
        g.fill(new Arc2D.Double(cx - s * 0.28, cy - s * 0.2, s * 0.56, s * 0.46, 180, 180, Arc2D.CHORD));
        Draw.line(g, cx - s * 0.28, cy + s * 0.03, cx + s * 0.28, cy + s * 0.03, new Color(0x7A5A44), s * 0.05);
        Color[] colors = {new Color(0xFF5A2A), new Color(0xFF8A3D), new Color(0xFFD34D)};
        for (int i = 0; i < 3; i++) {
            double ph = time * (6 + i) + i * 1.7;
            double h = s * (0.34 - i * 0.07) * (1 + 0.15 * Math.sin(ph));
            double w = s * (0.22 - i * 0.05);
            Path2D f = new Path2D.Double();
            double bx = cx + Math.sin(ph * 0.7) * s * 0.02;
            f.moveTo(bx, cy - h);
            f.curveTo(bx + w, cy - h * 0.3, bx + w * 0.6, cy + s * 0.02, bx, cy + s * 0.02);
            f.curveTo(bx - w * 0.6, cy + s * 0.02, bx - w, cy - h * 0.3, bx, cy - h);
            g.setColor(colors[i]);
            g.fill(f);
        }
    }

    private static void venom(Graphics2D g, double cx, double cy, double s, double aim, Color c, double time) {
        double b = 1 + 0.04 * Math.sin(time * 3);
        Draw.circle(g, cx, cy, s * 0.27 * b, Theme.shade(c, 0.45));
        Draw.circle(g, cx, cy, s * 0.22 * b, Theme.shade(c, 0.75));
        for (int i = 0; i < 5; i++) {
            double a = i * 1.3 + 0.4;
            Draw.circle(g, cx + Math.cos(a) * s * 0.13, cy + Math.sin(a) * s * 0.13, s * 0.035, Theme.shade(c, 1.2));
        }
        double mx = cx + Math.cos(aim) * s * 0.14, my = cy + Math.sin(aim) * s * 0.14;
        Draw.circle(g, mx, my, s * 0.08, new Color(0x1E3A14));
        Draw.circle(g, mx, my, s * 0.04, Theme.shade(c, 1.3));
    }

    private static void tesla(Graphics2D g, double cx, double cy, double s, Color c, double time) {
        Draw.circle(g, cx, cy + s * 0.12, s * 0.24, new Color(0x2E2A40));
        for (int i = 0; i < 3; i++) {
            double y = cy + s * 0.12 - i * s * 0.13;
            g.setColor(Theme.shade(c, 0.6 + i * 0.15));
            g.setStroke(Draw.stroke(s * 0.05));
            g.draw(new Ellipse2D.Double(cx - s * (0.18 - i * 0.03), y - s * 0.05, s * (0.36 - i * 0.06), s * 0.1));
        }
        double orbY = cy - s * 0.27;
        glow(g, cx, orbY, s * 0.2, c, 0.5 + 0.2 * Math.sin(time * 11));
        Draw.circle(g, cx, orbY, s * 0.09, new Color(0xF0E0FF));
        int seed = (int) (time * 12);
        for (int i = 0; i < 2; i++) {
            double a = ((seed * 37 + i * 101) % 360) * Math.PI / 180;
            double ex = cx + Math.cos(a) * s * 0.22, ey = orbY + Math.sin(a) * s * 0.16;
            Draw.line(g, cx, orbY, (cx + ex) / 2 + Math.sin(a * 3) * s * 0.05, (orbY + ey) / 2, c, 1.2);
            Draw.line(g, (cx + ex) / 2 + Math.sin(a * 3) * s * 0.05, (orbY + ey) / 2, ex, ey, c, 1.2);
        }
    }

    private static void mortar(Graphics2D g, double cx, double cy, double s, double aim, Color c) {
        Draw.circle(g, cx, cy, s * 0.29, Theme.shade(c, 0.5));
        Draw.circle(g, cx, cy, s * 0.24, Theme.shade(c, 0.8));
        double ox = Math.cos(aim) * s * 0.05, oy = Math.sin(aim) * s * 0.05;
        Draw.circle(g, cx + ox, cy + oy, s * 0.15, new Color(0x2A2C22));
        Draw.circle(g, cx + ox, cy + oy, s * 0.1, new Color(0x111108));
        Draw.ring(g, cx + ox, cy + oy, s * 0.15, Theme.shade(c, 1.15), 1.5);
    }

    private static void ballista(Graphics2D g, double cx, double cy, double s, double aim, Color c) {
        Draw.circle(g, cx, cy, s * 0.2, Theme.shade(c, 0.55));
        rotated(g, cx, cy, aim, () -> {
            Draw.fillRound(g, cx - s * 0.2, cy - s * 0.05, s * 0.5, s * 0.1, s * 0.04, Theme.shade(c, 0.8));
            g.setColor(new Color(0x5A3A20));
            g.setStroke(Draw.stroke(s * 0.06));
            g.draw(new Arc2D.Double(cx - s * 0.02, cy - s * 0.34, s * 0.3, s * 0.68, -80, 160, Arc2D.OPEN));
            Draw.line(g, cx + s * 0.17, cy - s * 0.32, cx - s * 0.05, cy, new Color(0xE9E6DF), 1);
            Draw.line(g, cx + s * 0.17, cy + s * 0.32, cx - s * 0.05, cy, new Color(0xE9E6DF), 1);
            Draw.line(g, cx - s * 0.05, cy, cx + s * 0.38, cy, new Color(0xB0B8C8), s * 0.04);
        });
    }

    private static void beacon(Graphics2D g, double cx, double cy, double s, Color c, double time) {
        double pulse = (time * 0.8) % 1;
        Draw.ring(g, cx, cy, s * (0.2 + pulse * 0.3), Theme.alpha(c, 0.6 * (1 - pulse)), 2);
        g.setPaint(new GradientPaint((float) (cx - s * 0.1), (float) cy, Theme.shade(c, 1.2), (float) (cx + s * 0.1), (float) cy, Theme.shade(c, 0.6)));
        g.fill(new RoundRectangle2D.Double(cx - s * 0.09, cy - s * 0.2, s * 0.18, s * 0.42, s * 0.05, s * 0.05));
        glow(g, cx, cy - s * 0.26, s * 0.18, c, 0.6);
        Icons.star(g, cx, cy - s * 0.26, s * 0.1, new Color(0xFFF2C0));
    }

    private static void alchemist(Graphics2D g, double cx, double cy, double s, Color c, double time) {
        Draw.fillRound(g, cx - s * 0.07, cy - s * 0.3, s * 0.14, s * 0.18, s * 0.04, new Color(0xC8D4E8));
        Draw.circle(g, cx, cy + s * 0.06, s * 0.22, new Color(0xC8D4E8));
        Draw.circle(g, cx, cy + s * 0.07, s * 0.19, Theme.shade(c, 0.9));
        for (int i = 0; i < 3; i++) {
            double t = (time * 0.7 + i * 0.33) % 1;
            Draw.circle(g, cx + Math.sin(i * 2.1 + time) * s * 0.07, cy + s * 0.16 - t * s * 0.3, s * 0.03 * (1 - t * 0.5),
                    new Color(255, 255, 255, (int) (200 * (1 - t))));
        }
        Draw.circle(g, cx - s * 0.08, cy, s * 0.04, new Color(255, 255, 255, 120));
    }

    private static void obelisk(Graphics2D g, double cx, double cy, double s, Color c, double time) {
        Path2D ob = new Path2D.Double();
        ob.moveTo(cx, cy - s * 0.4);
        ob.lineTo(cx + s * 0.12, cy - s * 0.26);
        ob.lineTo(cx + s * 0.16, cy + s * 0.28);
        ob.lineTo(cx - s * 0.16, cy + s * 0.28);
        ob.lineTo(cx - s * 0.12, cy - s * 0.26);
        ob.closePath();
        g.setPaint(new GradientPaint((float) (cx - s * 0.16), (float) cy, new Color(0x3A2A5A), (float) (cx + s * 0.16), (float) cy, new Color(0x1A1030)));
        g.fill(ob);
        g.setColor(Theme.shade(c, 0.9));
        g.setStroke(Draw.stroke(1));
        g.draw(ob);
        double glowA = 0.5 + 0.3 * Math.sin(time * 3);
        glow(g, cx, cy - s * 0.05, s * 0.16, c, glowA);
        Draw.circle(g, cx, cy - s * 0.05, s * 0.05, new Color(0xE8D8FF));
        AffineTransform old = g.getTransform();
        g.rotate(time * 1.2, cx, cy - s * 0.05);
        g.setColor(Theme.alpha(c, 0.8));
        g.setStroke(Draw.stroke(1.4));
        g.draw(new Arc2D.Double(cx - s * 0.26, cy - s * 0.31, s * 0.52, s * 0.52, 0, 110, Arc2D.OPEN));
        g.draw(new Arc2D.Double(cx - s * 0.26, cy - s * 0.31, s * 0.52, s * 0.52, 180, 110, Arc2D.OPEN));
        g.setTransform(old);
    }

    private static void glow(Graphics2D g, double cx, double cy, double r, Color c, double alpha) {
        if (r <= 0) return;
        g.setPaint(new RadialGradientPaint((float) cx, (float) cy, (float) r, new float[]{0f, 1f},
                new Color[]{Theme.alpha(c, Math.max(0, Math.min(1, alpha))), Theme.alpha(c, 0)}));
        g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
    }

    // ================================================================== enemies

    public static Shape enemyShape(EnemyShape shape, double cx, double cy, double r, double facing) {
        return switch (shape) {
            case CIRCLE -> new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
            case SQUARE -> new RoundRectangle2D.Double(cx - r * 0.9, cy - r * 0.9, r * 1.8, r * 1.8, r * 0.6, r * 0.6);
            case TRIANGLE -> polygon(cx, cy, r * 1.1, 3, facing);
            case DIAMOND -> polygon(cx, cy, r * 1.05, 4, -Math.PI / 2);
            case HEXAGON -> polygon(cx, cy, r, 6, 0);
            case STAR -> Icons.starShape(cx, cy, r * 1.15, r * 0.7, 7, -Math.PI / 2);
        };
    }

    private static Path2D polygon(double cx, double cy, double r, int n, double rot) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < n; i++) {
            double a = rot + i * Math.PI * 2 / n;
            if (i == 0) p.moveTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
            else p.lineTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
        }
        p.closePath();
        return p;
    }

    /** Small enemy portrait for previews and tooltips, about {@code 2r} pixels tall. */
    public static void enemyIcon(Graphics2D g, EnemyDef d, double cx, double cy, double r, boolean elite) {
        Strip s = enemyStrip(d);
        double scale = r * 2.4 / Math.max(1, s.bottom - s.top);
        scale = scale >= 1 ? Math.round(scale) : scale > 0.6 ? 1 : 0.5;
        double oy = (s.fh / 2.0 - (s.top + s.bottom) / 2.0) * scale;
        if (elite) {
            Strip o = s.outline();
            Sprites.draw(g, o.image(0, 0xF2A93B, 1), cx, cy + oy, scale, false);
        }
        draw(g, s, 0, cx, cy + oy, scale, false);
    }

    private static void paintEnemy(Graphics2D g, EnemyDef d, double cx, double cy, double r, double time) {
        Color c = Theme.rgb(d.color());
        if (d.flying()) wings(g, cx, cy, r * 0.8, c, time);
        Shape body = enemyShape(d.shape(), cx, cy, r, -Math.PI / 2);
        g.setPaint(new GradientPaint((float) cx, (float) (cy - r), Theme.shade(c, 1.25), (float) cx, (float) (cy + r), Theme.shade(c, 0.7)));
        g.fill(body);
        g.setColor(new Color(0x1B1018));
        g.setStroke(Draw.stroke(1));
        g.draw(body);
        for (int k = -1; k <= 1; k += 2) {
            double px = cx + r * 0.25 + k * r * 0.35;
            Draw.circle(g, px, cy - r * 0.1, Math.max(1, r * 0.24), new Color(0x120A12));
            g.setColor(Color.WHITE);
            g.fillRect((int) px - 1, (int) (cy - r * 0.2) - 1, 1, 1);
        }
        if (d.boss()) Icons.crown(g, cx, cy - r * 1.1, r * 0.9, Theme.GOLD);
    }

    private static void wings(Graphics2D g, double cx, double cy, double r, Color c, double t) {
        double flap = Math.sin(t * 14) * 0.5 + 0.5;
        g.setColor(Theme.shade(c, 0.6));
        for (int k = -1; k <= 1; k += 2) {
            Path2D w = new Path2D.Double();
            w.moveTo(cx + k * r * 0.4, cy);
            w.quadTo(cx + k * r * 1.6, cy - r * (0.4 + flap * 0.9), cx + k * r * 1.75, cy + r * 0.3);
            w.quadTo(cx + k * r * 1.0, cy + r * 0.1, cx + k * r * 0.4, cy + r * 0.3);
            w.closePath();
            g.fill(w);
        }
    }
}
