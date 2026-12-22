package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.content.NodeType;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.Rarity;
import io.github.lucasstml.towerrogue.content.RelicDef;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.run.GambleRoll;
import io.github.lucasstml.towerrogue.run.Blueprint;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunMap;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Input;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Theme;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;

/**
 * The Isaac-style "item get" moment: a relic or power gained at an event, a treasure or a shop is
 * held up by the hero over the current screen, with rays in its rarity colour and a banner with
 * its name and text. Several gains queue up; a click or Space skips one. Gamble wins are left out
 * (the gamble already showed them), and so is everything gained on other screens (loadout, battle rewards).
 */
public final class ItemPickup {
    /** Seconds one item stays up. */
    public static final double LENGTH = 1.6;
    /** Seconds a blueprint upgrade stays up: three strikes, the flash, then time to read the stats. */
    public static final double UPGRADE_LENGTH = 2.6;

    private final App app;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private String current;
    private double t;
    private long seed;
    /** Hammer strikes already heard in the upgrade moment (the fourth is the new tier). */
    private int struck;

    public ItemPickup(App app) {
        this.app = app;
    }

    /** Whether relics and powers gained while this screen is up get the moment. */
    public static boolean takes(Screen screen, RunController run) {
        if (run == null) return false;
        if (screen instanceof EventScreen || screen instanceof ShopScreen) return true;
        if (!(screen instanceof RewardScreen)) return false;
        int node = run.state().currentNode;
        RunMap.Node n = node < 0 || node >= run.map().nodes().size() ? null : run.map().node(node);
        return n != null && n.type == NodeType.TREASURE;
    }

    /** Collects new gains and takes the skip input before the screen sees it. True while an item is up. */
    public boolean poll(Screen screen, Input in) {
        RunController run = app.run();
        if (run == null) {
            queue.clear();
            current = null;
            return false;
        }
        List<String> got = run.gained();
        if (!got.isEmpty()) {
            if (takes(screen, run)) for (String id : got) if (!wonInGamble(run, id) && !queue.contains(id) && !id.equals(current)) queue.add(id);
            got.clear();
        }
        if (current == null) {
            // a gamble still being played out keeps the queue waiting
            if (queue.isEmpty() || !run.gambles().isEmpty()) return false;
            start(queue.poll());
        }
        boolean skip = in.clicked() || in.keyPressed(KeyEvent.VK_SPACE) || in.keyPressed(KeyEvent.VK_ENTER) || in.keyPressed(KeyEvent.VK_ESCAPE);
        if (skip && t > 0.12) {
            in.consumeClick();
            in.clearKeys();
            next();
        }
        return current != null;
    }

    /** Items the first pending gamble handed out: they were not in the hand when the dice were thrown. */
    private static boolean wonInGamble(RunController run, String id) {
        if (run.gambles().isEmpty() || id.startsWith("upgrade:")) return false;
        GambleRoll roll = run.gambles().get(0);
        return !roll.before().relics.contains(id) && !roll.before().powers.contains(id);
    }

    public boolean active() {
        return current != null;
    }

    private void start(String id) {
        current = id;
        t = 0;
        seed = id.hashCode() * 31L + queue.size();
        struck = 0;
        if (!id.startsWith("upgrade:")) Audio.play(Sfx.PICKUP);
    }

    private void next() {
        current = null;
        if (!queue.isEmpty()) start(queue.poll());
    }

    public void render(Graphics2D g, double dt) {
        if (current == null) return;
        t += Math.min(dt, 0.1);
        if (t >= (current.startsWith("upgrade:") ? UPGRADE_LENGTH : LENGTH)) {
            next();
            if (current == null) return;
        }
        if (current.startsWith("upgrade:")) {
            renderUpgrade(g);
            return;
        }
        RelicDef relic = app.content.hasRelic(current) ? app.content.relic(current) : null;
        PowerDef power = relic == null && app.content.hasPower(current) ? app.content.power(current) : null;
        if (relic == null && power == null) {
            next();
            return;
        }
        Rarity rarity = relic != null ? relic.rarity() : power.rarity();
        Color rc = Theme.rgb(rarity.color);
        double fade = Math.min(1, t / 0.15) * Math.min(1, (LENGTH - t) / 0.25);

        Composite oldComp = g.getComposite();
        AffineTransform oldTf = g.getTransform();
        Object oldAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, fade)));
        g.setColor(new Color(10, 6, 10, 170));
        g.fillRect(0, 0, 1280, 720);

        // the item rises out of the hero's hands, overshoots a little and settles; a small jolt when it lands
        double rise = ease(clamp((t - 0.08) / 0.42));
        double land = t - 0.5;
        if (land > 0 && land < 0.16 && app.settings.shake > 0) {
            double a = (1 - land / 0.16) * 4 * app.settings.shake;
            g.translate(Math.round(Math.sin(t * 90) * a), Math.round(Math.cos(t * 70) * a * 0.6));
        }
        double cx = 640, heroY = 470, itemY = 430 - rise * 170;
        double glow = clamp((t - 0.2) / 0.3);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        rays(g, cx, itemY, rc, glow);
        for (int i = 3; i >= 1; i--) {
            double r = (22 + i * 20 + Math.sin(t * 6 + i) * 3) * (0.4 + 0.6 * rise);
            Draw.circle(g, cx, itemY, r, Theme.alpha(rc, 0.10 * glow + 0.05 * rise));
        }
        sparkles(g, cx, itemY, rc, glow);

        double hop = Math.sin(Math.PI * clamp((t - 0.02) / 0.3)) * 14;
        String heroId = app.run().state().character;
        if (app.content.hasCharacter(heroId)) Pix.hero(g, app.content.character(heroId), cx, heroY - hop, 200, t, false);

        double box = 24 + 112 * rise;
        if (relic != null) Pix.relic(g, relic, cx, itemY, box, false);
        else Pix.power(g, power, cx, itemY, box, false);

        g.setTransform(oldTf);
        banner(g, relic != null ? relic.name() : power.name(), relic != null ? relic.description() : power.description(),
                rarity.label + (relic != null ? " relic" : " power"), rc);
        if (oldAa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAa);
        g.setComposite(oldComp);
    }

    /** A blueprint going up a tier: the tower drops onto an anvil, is struck three times, flashes and
     *  shows its new Mk with the stats before and after. */
    private void renderUpgrade(Graphics2D g) {
        String[] p = current.split(":");
        if (p.length < 3 || !app.content.hasTower(p[1])) {
            next();
            return;
        }
        TowerDef def = app.content.tower(p[1]);
        int tier = Integer.parseInt(p[2]);
        double len = UPGRADE_LENGTH;
        double fade = Math.min(1, t / 0.15) * Math.min(1, (len - t) / 0.25);
        Composite oldComp = g.getComposite();
        AffineTransform oldTf = g.getTransform();
        Object oldAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, fade)));
        g.setColor(new Color(10, 6, 10, 175));
        g.fillRect(0, 0, 1280, 720);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

        Color gold = Theme.GOLD, rc = tier >= 2 ? new Color(0xFF8A3D) : new Color(0x7FD0FF);
        double cx = 640, cy = 300;
        // three hammer strikes at 0.35, 0.6, 0.85 s; the flash and new tier at 1.0 s
        double[] hits = {0.35, 0.6, 0.85};
        for (int k = 0; k <= hits.length; k++) {
            double at = k < hits.length ? hits[k] : 1.0;
            if (t >= at && struck <= k) {
                Audio.play(k < hits.length ? Sfx.BUILD : Sfx.UPGRADE);
                struck = k + 1;
            }
        }
        double jolt = 0;
        for (double h : hits) if (t > h && t < h + 0.1) jolt = (1 - (t - h) / 0.1) * 5 * app.settings.shake;
        g.translate(Math.round(Math.sin(t * 90) * jolt), Math.round(Math.cos(t * 70) * jolt * 0.6));
        double done = clamp((t - 1.0) / 0.35);
        rays(g, cx, cy, done > 0 ? rc : gold, Math.max(0.25, done));
        // anvil
        Pix.box(g, cx - 70, cy + 70, 140, 16, new Color(0x3A3440));
        Pix.box(g, cx - 40, cy + 86, 80, 22, new Color(0x2A2530));
        Pix.box(g, cx - 60, cy + 108, 120, 12, new Color(0x3A3440));
        Pix.box(g, cx - 70, cy + 70, 140, 4, new Color(0x6A6474));
        // the tower drops in, then squashes on each hit
        double drop = ease(clamp(t / 0.3));
        double squash = 0;
        for (double h : hits) if (t > h && t < h + 0.12) squash = 1 - (t - h) / 0.12;
        double box = 210, ty = cy - 10 - 260 * (1 - drop);
        AffineTransform keep = g.getTransform();
        g.translate(cx, cy + 70);
        g.scale(1 + 0.12 * squash, 1 - 0.12 * squash);
        g.translate(-cx, -(cy + 70));
        Pix.tower(g, def, cx, ty, box, t, false);
        g.setTransform(keep);
        // sparks on each strike
        Random rnd = new Random(seed);
        for (int k = 0; k < hits.length; k++) {
            double age = t - hits[k];
            if (age < 0 || age > 0.4) continue;
            int n = (int) Math.round(14 * app.settings.particles);
            for (int i = 0; i < n; i++) {
                double a = -Math.PI * rnd.nextDouble(), sp = 120 + rnd.nextDouble() * 160;
                int x = (int) Math.round(cx + 40 * (rnd.nextDouble() - 0.5) + Math.cos(a) * sp * age);
                int y = (int) Math.round(cy + 30 + Math.sin(a) * sp * age + 300 * age * age);
                g.setColor(Theme.alpha(i % 3 == 0 ? Color.WHITE : gold, 1 - age / 0.4));
                g.fillRect(x - 2, y - 2, 4, 4);
            }
        }
        // hammer: swings down onto the tower for each hit
        double phase = 1;
        for (double h : hits) if (t > h - 0.18 && t <= h + 0.05) phase = clamp((h - t) / 0.18);
        if (t < 0.95) {
            double ang = -0.2 - 1.1 * phase, hx = cx + 120, hy = cy - 10;
            AffineTransform k2 = g.getTransform();
            g.rotate(ang, hx + 60, hy + 40);
            Pix.box(g, hx - 6, hy - 4, 66, 10, new Color(0x7A5230));
            Pix.box(g, hx - 30, hy - 22, 30, 44, new Color(0x8C8696));
            Pix.box(g, hx - 30, hy - 22, 30, 6, new Color(0xC8C2D0));
            g.setTransform(k2);
        }
        // white flash when the new tier lands
        if (t > 1.0 && t < 1.25) {
            g.setColor(new Color(255, 255, 255, (int) (200 * (1 - (t - 1.0) / 0.25))));
            g.fillRect(0, 0, 1280, 720);
        }
        // tier pips: I II III, the new one pops in
        for (int i = 0; i <= Blueprint.MAX_TIER; i++) {
            boolean lit = i < tier || (i == tier && done > 0);
            double s = i == tier && done > 0 ? 1 + 0.5 * Math.sin(Math.PI * Math.min(1, done)) : 1;
            double px = cx - 44 + i * 44, py = cy - 150, r = 12 * s;
            Pix.box(g, px - r, py - r, r * 2, r * 2, lit ? (i == tier ? rc : gold) : new Color(0x3A2E36));
            Pix.box(g, px - r + 3, py - r + 3, r * 2 - 6, 3, Theme.alpha(Color.WHITE, lit ? 0.5 : 0.1));
        }
        g.setTransform(oldTf);

        // banner: name with the new Mk, and each stat line before and after
        double in = ease(clamp((t - 0.3) / 0.3));
        if (in > 0) {
            List<String> before = Widgets.statLines(app.content, def, tier - 1), after = Widgets.statLines(app.content, def, tier);
            int rows = Math.min(4, after.size());
            double w = 720, x = 640 - w / 2, h = 96 + rows * 22, y = 700 - h + (1 - in) * 60;
            Composite c = g.getComposite();
            float base = c instanceof AlphaComposite ac ? ac.getAlpha() : 1f;
            g.setComposite(AlphaComposite.SrcOver.derive((float) (base * clamp(in))));
            Draw.panel(g, x, y, w, h, Theme.PANEL, Theme.shade(rc, 0.85));
            Draw.textCentered(g, done > 0 ? "Blueprint upgraded" : "Upgrading...", 640, y + 18, Theme.bold(14), rc);
            Draw.shadowText(g, def.name() + (done > 0 ? Blueprint.tierName(tier) : Blueprint.tierName(tier - 1)), 640, y + 46, Theme.title(28), Theme.TEXT);
            for (int i = 0; i < rows; i++) {
                String a = i < before.size() ? before.get(i) : "", b = after.get(i);
                boolean changed = !a.equals(b);
                double ly = y + 78 + i * 22;
                if (changed && done > 0) {
                    Draw.textRight(g, a, 628, ly, Theme.font(15), Theme.TEXT_FAINT);
                    Draw.textCentered(g, ">", 640, ly - 5, Theme.bold(15), rc);
                    Draw.text(g, b, 652, ly, Theme.bold(15), Theme.GOOD);
                } else {
                    Draw.textCentered(g, done > 0 ? b : a, 640, ly - 5, Theme.font(15), Theme.TEXT_DIM);
                }
            }
            String hint = queue.isEmpty() ? "Press A to skip" : queue.size() + " more";
            Draw.textRight(g, hint, x + w - 12, y + h - 9, Theme.font(12), Theme.TEXT_FAINT);
            g.setComposite(c);
        }
        if (oldAa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAa);
        g.setComposite(oldComp);
    }

    /** Slowly turning wedges of light, the Isaac item pedestal glow. */
    private void rays(Graphics2D g, double cx, double cy, Color c, double k) {
        if (k <= 0) return;
        int n = 14;
        double spin = t * 0.6, r = 150 + 210 * k;
        for (int layer = 0; layer < 2; layer++) {
            double rr = layer == 0 ? r : r * 0.62;
            g.setColor(Theme.alpha(c, (layer == 0 ? 0.13 : 0.16) * k));
            for (int i = 0; i < n; i++) {
                double a0 = spin * (layer == 0 ? 1 : -1.4) + i * 2 * Math.PI / n, a1 = a0 + Math.PI / n * 0.55;
                int[] xs = {(int) cx, (int) Math.round(cx + Math.cos(a0) * rr), (int) Math.round(cx + Math.cos(a1) * rr)};
                int[] ys = {(int) cy, (int) Math.round(cy + Math.sin(a0) * rr), (int) Math.round(cy + Math.sin(a1) * rr)};
                g.fillPolygon(xs, ys, 3);
            }
        }
    }

    /** Pixel sparks drifting up around the item; fewer with the particle setting turned down. */
    private void sparkles(Graphics2D g, double cx, double cy, Color c, double k) {
        int count = (int) Math.round(22 * app.settings.particles * k);
        Random rnd = new Random(seed);
        Color bright = Theme.shade(c, 1.45);
        for (int i = 0; i < count; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2, speed = 30 + rnd.nextDouble() * 60, phase = rnd.nextDouble();
            double life = (t * (0.7 + rnd.nextDouble() * 0.6) + phase) % 1;
            double d = 30 + life * speed * 1.6;
            int x = (int) Math.round(cx + Math.cos(ang) * d), y = (int) Math.round(cy + Math.sin(ang) * d * 0.7 - life * 40);
            int s = rnd.nextInt(3) == 0 ? 4 : 2;
            if (Math.sin(t * 14 + i) < -0.6) continue;
            g.setColor(Theme.alpha(i % 3 == 0 ? Color.WHITE : bright, (1 - life) * 0.9));
            g.fillRect(x - s / 2, y - s / 2, s, s);
        }
    }

    /** Name and text on a dark ribbon that slides up from below. */
    private void banner(Graphics2D g, String name, String text, String label, Color rc) {
        double in = ease(clamp((t - 0.3) / 0.3));
        if (in <= 0) return;
        double w = 660, x = 640 - w / 2;
        List<String> lines = Draw.wrap(g, text, Theme.font(16), w - 60);
        if (lines.size() > 3) lines = lines.subList(0, 3);
        double h = 98 + lines.size() * 22, y = 700 - h + (1 - in) * 60;
        Composite c = g.getComposite();
        float base = c instanceof AlphaComposite ac ? ac.getAlpha() : 1f;
        g.setComposite(AlphaComposite.SrcOver.derive((float) (base * clamp(in))));
        Draw.panel(g, x, y, w, h, Theme.PANEL, Theme.shade(rc, 0.85));
        Draw.textCentered(g, label, 640, y + 18, Theme.bold(14), rc);
        Draw.shadowText(g, name, 640, y + 46, Theme.title(28), Theme.TEXT);
        for (int i = 0; i < lines.size(); i++) Draw.textCentered(g, lines.get(i), 640, y + 78 + i * 22, Theme.font(16), Theme.TEXT_DIM);
        String hint = queue.isEmpty() ? "Press A to skip" : queue.size() + " more";
        Draw.textRight(g, hint, x + w - 12, y + h - 9, Theme.font(12), Theme.TEXT_FAINT);
        g.setComposite(c);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** Ease out with a small overshoot. */
    private static double ease(double v) {
        double s = 1.6, u = v - 1;
        return 1 + u * u * ((s + 1) * u + s);
    }
}
