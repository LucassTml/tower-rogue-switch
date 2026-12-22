package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.ui.Art;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The drama around bosses: the versus card when one arrives, the banner and slow motion when it
 * turns into something else, and the health bars at the top of the board. While a card is up the
 * screen simply stops stepping the battle, so the simulation itself never knows about it.
 */
final class BossMoments {
    private static final double INTRO = 2.6, SLAM = 0.32, BANNER = 2.4;
    private static final int MAX_BARS = 4;

    private final Battle battle;
    private final String hero, heroName;
    private final BattleFx fx;
    private final Set<Integer> met = new HashSet<>();
    private final Map<Enemy, Double> trails = new HashMap<>();
    private final List<Enemy> queue = new ArrayList<>(), bosses = new ArrayList<>();
    private Enemy intro;
    private static final double BAR_DROP = 534;

    private boolean barsLow;
    private double introTime, bannerTime = -1, dip;
    private int bannerY;
    private String bannerText;
    private Color bannerColor;

    BossMoments(Battle battle, BattleFx fx, String hero, String heroName) {
        this.battle = battle;
        this.fx = fx;
        this.hero = hero;
        this.heroName = heroName;
    }

    /** True while the versus card is up and the battle should wait. */
    boolean holding() {
        return intro != null;
    }

    /** Presentation speed, below 1 right after a transformation. */
    double pace() {
        return dip > 0 ? 0.2 : 1;
    }

    /** @param tileY where the boss stands, so the banner can stay out of its way */
    void transformed(String name, int color, double tileY) {
        bannerY = tileY < 5 ? 440 : 170;
        bannerText = name;
        bannerColor = Theme.rgb(color);
        bannerTime = 0;
        dip = 0.9;
    }

    void update(double dt) {
        dip = Math.max(0, dip - dt);
        if (bannerTime >= 0 && (bannerTime += dt) > BANNER) bannerTime = -1;
        bosses.clear();
        for (Enemy e : battle.enemies()) {
            if (!e.alive || !e.boss()) continue;
            bosses.add(e);
            // later forms and summoned twins are announced by their own banner
            if (met.add(e.id) && e.form == 0 && e.dist() < 1.5) queue.add(e);
            double f = e.hpFraction(), t = trails.getOrDefault(e, f);
            trails.put(e, t < f ? f : Math.max(f, t - dt * 0.22));
        }
        trails.keySet().removeIf(e -> !e.alive);
        if (intro == null && !queue.isEmpty()) {
            intro = queue.remove(0);
            introTime = 0;
            Audio.play(Sfx.BOSS_INTRO);
            queue.clear();
        }
        if (intro != null) {
            boolean before = introTime < SLAM;
            introTime += dt;
            if (before && introTime >= SLAM) fx.shake(20);
            if (introTime >= INTRO) intro = null;
        }
    }

    /** Lets the player skip the card. Returns true while the card owns the input. */
    boolean handleInput(Ui ui) {
        if (intro == null) return false;
        if (introTime > 0.5 && (ui.in.clicked() || ui.in.keyPressed(KeyEvent.VK_SPACE) || ui.in.keyPressed(KeyEvent.VK_ESCAPE) || ui.in.keyPressed(KeyEvent.VK_ENTER))) {
            ui.in.consumeClick();
            intro = null;
        }
        return true;
    }

    // ================================================================== bars

    /** @param fade 0..1, lowered while the player needs the tiles underneath */
    void renderBars(Graphics2D g, Ui ui, double x, double y, double w, double fade, double time) {
        int n = Math.min(MAX_BARS, bosses.size());
        if (n == 0) return;
        // Stay clear of the boss: drop to the bottom of the board while it walks the top rows.
        double first = bosses.get(0).y;
        if (first < 3) barsLow = true;
        else if (first > 4) barsLow = false;
        if (barsLow) y += BAR_DROP;
        double gap = 10, total = n == 1 ? 560 : w - 24, bw = (total - gap * (n - 1)) / n, x0 = x + (w - total) / 2;
        for (int i = 0; i < n; i++) bar(g, ui, bosses.get(i), x0 + i * (bw + gap), y, bw, fade, time);
        if (bosses.size() > n) Draw.textRight(g, "+" + (bosses.size() - n), x + w - 6, y + 58, Theme.bold(13), Theme.BOSS);
    }

    private void bar(Graphics2D g, Ui ui, Enemy e, double bx, double by, double w, double fade, double time) {
        int x = (int) bx, y = (int) by, h = 42;
        var old = g.getComposite();
        if (fade < 1) g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) fade));
        rect(g, x, y, (int) w, h, 0x1B1018);
        rect(g, x + 2, y + 2, (int) w - 4, h - 4, 0x3A2430);
        rect(g, x + 4, y + 4, (int) w - 8, h - 8, 0x1C1420);
        // face: the top of the sprite, cropped
        Strip s = Art.enemyStrip(e.def);
        var clip = g.getClip();
        g.clipRect(x + 4, y + 4, 44, h - 8);
        double cx = x + 26, oy = (s.fh / 2.0 - s.top) * 1.0;
        Art.draw(g, s, s.frameAt(time, 4), cx, y + 6 + oy, 1, false);
        g.setClip(clip);
        int left = x + 54, inner = (int) w - 62;
        String name = e.def.name();
        int pips = e.form + 1, pipW = e.form > 0 ? pips * 12 + 8 : 0;
        boolean immune = e.invulnerable > 0 || e.ward() != null;
        boolean siege = e.sieging && !immune;
        String state = e.invulnerable > 0 ? "IMMUNE" : e.ward() != null ? e.ward().describe().toUpperCase(java.util.Locale.ROOT)
                : e.sieging ? "SIEGE -" + Widgets.fmt(battle.siegeDps(e)) + " HP/s" : e.progress() > 0.72 ? "AT THE GATE!" : w > 300 ? Widgets.big(e.hp) + " / " + Widgets.big(e.maxHp) : Math.round(e.hpFraction() * 100) + "%";
        double sw = Draw.width(g, state, Theme.bold(12));
        Draw.textLeftMid(g, Draw.ellipsize(g, name, Theme.bold(14), inner - pipW - sw - 10), left, y + 14, Theme.bold(14), new Color(0xF4E4D0));
        double nw = Math.min(inner - pipW - sw - 10, Draw.width(g, name, Theme.bold(14)));
        for (int i = 0; i < pips && e.form > 0; i++) pip(g, (int) (left + nw + 12 + i * 12), y + 14);
        Draw.textRight(g, state, left + inner - 2, y + 18, Theme.bold(12), immune ? Theme.GOLD : siege ? Theme.alpha(Theme.HP, 0.7 + 0.3 * Math.sin(time * 9)) : Theme.TEXT_DIM);
        int ty = y + 24, th = 10;
        rect(g, left, ty, inner, th, 0x0C0A14);
        int full = (int) (inner * Math.max(0, Math.min(1, e.hpFraction()))), lag = (int) (inner * Math.min(1, trails.getOrDefault(e, 1.0)));
        if (lag > full) rect(g, left + full, ty, lag - full, th, 0xF4E4D0);
        int c = immune ? 0xC88A2C : 0xA82A2A, hi = immune ? 0xFFF0A0 : 0xD8483A;
        rect(g, left, ty, full, th, c);
        rect(g, left, ty, full, 4, hi);
        for (int k = 1; k < 4; k++) rect(g, left + inner * k / 4, ty, 2, th, 0x1B1018);
        if (e.maxShield > 0 && e.shield > 0) rect(g, left, ty, (int) (inner * Math.min(1, e.shield / e.maxShield)), 4, 0x6AC0FF);
        g.setComposite(old);
        if (ui.hover(x, y, w, h)) {
            String rule = e.sieging ? "Hammering your castle for " + Widgets.fmt(battle.siegeDps(e)) + " HP/s until it dies. Freeze or hold it to stop the blows."
                    : "At your castle it stays and hammers it (" + Widgets.fmt(battle.siegeDps(e)) + " HP/s) until it dies or the castle falls.";
            ui.tooltip(name, Theme.BOSS, e.form > 0 ? List.of("Form " + pips + " of this boss.", rule) : List.of(rule));
        }
    }

    private static void pip(Graphics2D g, int x, int y) {
        for (int k = -3; k <= 3; k++) {
            int half = 3 - Math.abs(k);
            rect(g, x - half - 1, y + k, half * 2 + 2, 1, k < 0 ? 0xE8A0FF : 0xA048D0);
        }
    }

    private static void rect(Graphics2D g, int x, int y, int w, int h, int rgb) {
        g.setColor(Theme.rgb(rgb));
        g.fillRect(x, y, w, h);
    }

    // ================================================================== cards

    /** Draws the versus card and the transformation banner above everything else. */
    void renderCards(Graphics2D g, Ui ui, double boardX, double boardY) {
        if (bannerTime >= 0) banner(g, boardX, boardY);
        if (intro != null) versus(g, ui);
    }

    private void versus(Graphics2D g, Ui ui) {
        double t = introTime, in = ease(t / SLAM), out = t > INTRO - 0.25 ? (INTRO - t) / 0.25 : 1;
        Color c = Theme.rgb(intro.def.color());
        g.setColor(new Color(10, 5, 12, (int) (215 * Math.min(1, t * 6) * out)));
        g.fillRect(0, 0, 1280, 720);
        int top = 150, bottom = 570;
        // two halves that slam together
        int shift = (int) ((1 - in) * 760 + (1 - out) * 760);
        band(g, -shift, top, bottom, 0x2A3350, 0x1A2036, true);
        band(g, shift, top, bottom, blend(intro.def.color(), 0x1B1018, 0.68), blend(intro.def.color(), 0x0C0A14, 0.86), false);
        rays(g, 930 + shift, 350, t, c, top, bottom);

        Strip hs = Strip.load("heroes/" + hero + "_portrait", 64);
        if (hs != null) Art.draw(g, hs, 0, 320 - shift, 350, 5, false);
        else {
            Strip small = Strip.load("heroes/" + hero, 32);
            if (small != null) Art.draw(g, small, small.frameAt(t, 4), 320 - shift, 350, 9, false);
            else Draw.shadowText(g, heroName.substring(0, 1), 320 - shift, 350, Theme.title(180), Theme.GOLD);
        }
        Strip bs = Art.enemyStrip(intro.def);
        double hop = Math.abs(Math.sin(t * 5)) * 6;
        double oy = (bs.fh / 2.0 - (bs.top + bs.bottom) / 2.0) * 7;
        g.setColor(new Color(0, 0, 0, 90));
        g.fillOval(930 + shift - 130, 505, 260, 34);
        Art.draw(g, bs, bs.frameAt(t, 6), 930 + shift, 350 + oy - hop, 7, true);

        rectA(g, 0, top - 6, 1280, 6, 0xF4E4D0, out * Math.min(1, t * 8));
        rectA(g, 0, bottom, 1280, 6, 0xF4E4D0, out * Math.min(1, t * 8));
        if (t > SLAM * 0.8) {
            double k = t - SLAM * 0.8, size = k < 0.12 ? 110 - k * 300 : 74;
            Draw.shadowText(g, "VS", 640, 350, Theme.title((int) size), Theme.alpha(Theme.HP, out));
            Draw.shadowText(g, heroName, 320, 612, Theme.title(34), Theme.alpha(Theme.GOLD, out));
            Draw.shadowText(g, intro.def.name(), 930, 612, Theme.title(38), Theme.alpha(Theme.shade(c, 1.45), out));
            if (!intro.def.description().isEmpty()) {
                Draw.textCentered(g, Draw.ellipsize(g, intro.def.description(), Theme.font(15), 620), 930, 648, Theme.font(15), Theme.alpha(Theme.TEXT_DIM, out));
            }
            Draw.shadowText(g, "BOSS FIGHT", 640, 108, Theme.title(30), Theme.alpha(Theme.TEXT, out));
        }
        if (t >= SLAM && t < SLAM + 0.14) {
            g.setColor(new Color(255, 250, 235, (int) (230 * (1 - (t - SLAM) / 0.14))));
            g.fillRect(0, 0, 1280, 720);
        }
        if (t > 1) Draw.textCentered(g, "Press A to fight", 640, 694, Theme.font(13), Theme.alpha(Theme.TEXT_FAINT, out));
    }

    /** One half of the card with a stepped diagonal edge. */
    private static void band(Graphics2D g, int shift, int top, int bottom, int light, int dark, boolean left) {
        for (int y = top; y < bottom; y += 6) {
            double k = (y - top) / (double) (bottom - top);
            int edge = 640 + 70 - (int) (k * 140 / 6) * 6;
            g.setColor(Theme.rgb(blend(light, dark, Math.floor(k * 7) / 7)));
            if (left) g.fillRect(shift, y, edge - 3, 6);
            else g.fillRect(edge + 3 + shift, y, 1280 - edge, 6);
        }
    }

    private static void rays(Graphics2D g, double cx, double cy, double t, Color c, int top, int bottom) {
        var clip = g.getClip();
        g.clipRect(700, top, 580, bottom - top);
        g.setColor(Theme.alpha(Theme.shade(c, 1.2), 0.14));
        for (int i = 0; i < 10; i++) {
            double a = i * Math.PI / 5 + t * 0.25;
            int[] xs = {(int) cx, (int) (cx + Math.cos(a) * 700), (int) (cx + Math.cos(a + 0.28) * 700)};
            int[] ys = {(int) cy, (int) (cy + Math.sin(a) * 700), (int) (cy + Math.sin(a + 0.28) * 700)};
            g.fillPolygon(xs, ys, 3);
        }
        g.setClip(clip);
    }

    private void banner(Graphics2D g, double bx, double by) {
        double t = bannerTime, a = Math.min(1, Math.min(t * 8, (BANNER - t) * 3)), grow = ease(t / 0.25);
        int cy = (int) by + bannerY, half = (int) (46 * grow), cx = (int) bx + Battlefield.W / 2;
        g.setColor(new Color(12, 6, 14, (int) (205 * a)));
        g.fillRect((int) bx, cy - half, Battlefield.W, half * 2);
        rectA(g, (int) bx, cy - half - 4, Battlefield.W, 4, bannerColor.getRGB() & 0xFFFFFF, a);
        rectA(g, (int) bx, cy + half, Battlefield.W, 4, bannerColor.getRGB() & 0xFFFFFF, a);
        if (t < 0.12) return;
        double slide = (1 - ease((t - 0.12) / 0.2)) * 200;
        Draw.textCentered(g, "It is not over...", cx - slide, cy - 24, Theme.font(15), Theme.alpha(Theme.TEXT_DIM, a));
        Draw.shadowText(g, bannerText, cx + slide, cy + 10, Theme.title(40), Theme.alpha(Theme.shade(bannerColor, 1.35), a));
    }

    private static void rectA(Graphics2D g, int x, int y, int w, int h, int rgb, double a) {
        g.setColor(Theme.alpha(rgb, Math.max(0, Math.min(1, a))));
        g.fillRect(x, y, w, h);
    }

    private static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    private static int blend(int a, int b, double t) {
        return PixelBuffer.mix(a, b, (int) (t * 256));
    }
}
