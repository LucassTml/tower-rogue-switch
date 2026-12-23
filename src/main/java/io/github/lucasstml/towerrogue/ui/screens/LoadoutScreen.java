package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.content.CharacterDef;
import io.github.lucasstml.towerrogue.content.OmenDef;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.Rarity;
import io.github.lucasstml.towerrogue.content.RelicDef;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.run.Blueprint;
import io.github.lucasstml.towerrogue.run.LoadoutCard;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Particles;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The summoning before a run: cards lie face down and turn over one by one. A card's glow climbs
 * the rarity ladder while it shakes, so the wait itself tells how good the card will be.
 */
public final class LoadoutScreen implements Screen {
    private static final double CARD_Y = 96, CARD_H = 330;
    /** Seconds the glow stays on each rung of the rarity ladder. */
    private static final double RUNG = 0.42;
    private static final double TURN = 0.36;

    private final App app;
    private final RunController run;
    private final Particles fx = new Particles();
    private final List<Flip> flips = new ArrayList<>();
    private final double[] odds;
    private double time;
    private double pause = 0.5;
    private double shake;
    private double flash;
    private Color flashColor = Color.WHITE;
    private String banner;
    private Color bannerColor;
    private double bannerTime;

    /** Animation state of one card. */
    private static final class Flip {
        double t;
        boolean started;
        boolean shown;
        double sinceShown;
    }

    public LoadoutScreen(App app) {
        this.app = app;
        this.run = app.run();
        this.odds = run.loadoutOdds();
        for (int i = 0; i < run.state().loadout.size(); i++) flips.add(new Flip());
    }

    private static int tier(LoadoutCard c) {
        return Math.max(0, Rarity.LADDER.indexOf(c.rarity));
    }

    private static Color color(Rarity r) {
        return Theme.rgb(r.color);
    }

    /** Seconds of shaking before the card turns. */
    private static double charge(LoadoutCard c) {
        int t = tier(c);
        return 0.35 + t * RUNG + (t == 4 ? 1.1 : t == 3 ? 0.4 : 0);
    }

    // ================================================================== animation

    @Override
    public void update(double dt) {
        time += dt;
        fx.update(dt);
        shake = Math.max(0, shake - dt * 22);
        flash = Math.max(0, flash - dt * 1.8);
        bannerTime = Math.max(0, bannerTime - dt);
        pause -= dt;
        List<LoadoutCard> cards = run.state().loadout;
        boolean busy = false;
        for (int i = 0; i < flips.size(); i++) {
            Flip f = flips.get(i);
            if (f.shown) {
                f.sinceShown += dt;
                continue;
            }
            if (!f.started) {
                if (busy || pause > 0) continue;
                f.started = true;
            }
            busy = true;
            f.t += dt;
            LoadoutCard c = cards.get(i);
            int rung = (int) ((f.t - 0.35) / RUNG);
            if (f.t < charge(c) && rung > (int) ((f.t - dt - 0.35) / RUNG) && rung <= tier(c)) {
                shake = Math.max(shake, 2 + rung * 2);
                sparks(i, rung);
            }
            if (f.t >= charge(c) + TURN / 2) reveal(i);
        }
    }

    private void sparks(int i, int rung) {
        double[] r = rect(i);
        fx.sparks(r[0] + r[2] / 2, CARD_Y + CARD_H / 2, color(Rarity.LADDER.get(Math.min(4, rung))), amount(8 + rung * 8), 300 + rung * 60);
    }

    private int amount(int n) {
        return (int) Math.round(n * app.settings.particles);
    }

    private void reveal(int i) {
        Flip f = flips.get(i);
        LoadoutCard c = run.state().loadout.get(i);
        f.started = true;
        f.shown = true;
        f.sinceShown = 0;
        pause = 0.18;
        int t = tier(c);
        Audio.play(switch (t) {
            case 0 -> Sfx.REVEAL_COMMON;
            case 1 -> Sfx.REVEAL_UNCOMMON;
            case 2 -> Sfx.REVEAL_RARE;
            case 3 -> Sfx.REVEAL_EPIC;
            default -> Sfx.REVEAL_LEGENDARY;
        });
        double[] r = rect(i);
        double cx = r[0] + r[2] / 2, cy = CARD_Y + CARD_H / 2;
        Color col = color(c.rarity);
        fx.burst(cx, cy, col, amount(10 + t * 22), 180 + t * 90, 3 + t, 0.6 + t * 0.25);
        if (t >= 2) {
            fx.ring(cx, cy, 40, 180 + t * 60, col, 0.5 + t * 0.1);
            shake = Math.max(shake, t * 4);
        }
        if (t >= 3) {
            fx.ring(cx, cy, 20, 360 + t * 60, Color.WHITE, 0.8);
            fx.shards(cx, cy, col, amount(t * 14), 9);
            flash = t == 4 ? 1 : 0.5;
            flashColor = t == 4 ? new Color(0xFFE9C9) : col;
            banner = c.rarity.label.toUpperCase(Locale.ROOT) + "!";
            bannerColor = col;
            bannerTime = t == 4 ? 2.8 : 1.6;
        }
    }

    private boolean allShown() {
        for (Flip f : flips) if (!f.shown) return false;
        return true;
    }

    private void revealAll() {
        for (int i = 0; i < flips.size(); i++) if (!flips.get(i).shown) reveal(i);
    }

    // ================================================================== rendering

    private double[] rect(int i) {
        int n = flips.size();
        double gap = 16, w = Math.min(216, (1220 - (n - 1) * gap) / Math.max(1, n));
        double x0 = 640 - (n * w + (n - 1) * gap) / 2;
        return new double[]{x0 + i * (w + gap), CARD_Y, w, CARD_H};
    }

    @Override
    public void render(Graphics2D g, Ui ui, double frameDt) {
        AffineTransform base = g.getTransform();
        Widgets.background(g, time, Theme.BOSS);
        double k = shake * app.settings.shake;
        if (k > 0.2) g.translate(Math.round(Math.sin(time * 71) * k), Math.round(Math.cos(time * 57) * k));

        boolean ready = allShown();
        boolean quit = ui.button("Save & quit", 24, 20, 130, 34, true, Ui.Style.GHOST);
        Draw.shadowText(g, "The Summoning", 640, 36, Theme.title(34), Theme.GOLD);
        Draw.textCentered(g, ready ? "Keep them, or tempt fate with a reroll." : "Fate deals your first cards. Click to hurry it along.",
                640, 72, Theme.font(15), Theme.TEXT_DIM);

        heroPanel(g, ui, 30, 496, 400, 204);
        boolean go = centerPanel(g, ui, 446, 496, 388, 204, ready);
        oddsPanel(g, 850, 496, 400, 204);

        int hot = -1;
        for (int i = 0; i < flips.size(); i++) {
            Flip f = flips.get(i);
            if (f.started && (!f.shown || (f.sinceShown < 1.2 && tier(card(i)) >= 3))) hot = i;
        }
        for (int i = 0; i < flips.size(); i++) if (i != hot) drawCard(g, ui, i);
        if (hot >= 0) {
            Flip f = flips.get(hot);
            int t = tier(card(hot));
            double reached = Math.min(t, (f.t - 0.35) / RUNG);
            double dim = reached < 2 ? 0 : Math.min(1, (reached - 2) / 2) * (f.shown ? 1 - f.sinceShown / 1.2 : 1);
            if (dim > 0) {
                g.setColor(new Color(3, 2, 8, (int) (190 * Math.min(1, dim + 0.2))));
                g.fillRect(-20, -20, 1320, 760);
                double[] r = rect(hot);
                rays(g, r[0] + r[2] / 2, CARD_Y + CARD_H / 2, color(Rarity.LADDER.get(Math.max(2, Math.min(t, (int) reached)))), dim);
            }
            drawCard(g, ui, hot);
        }
        fx.render(g);
        g.setTransform(base);
        if (flash > 0) {
            g.setColor(Theme.alpha(flashColor, Math.min(0.85, flash * 0.85)));
            g.fillRect(0, 0, 1280, 720);
        }
        if (bannerTime > 0 && banner != null) {
            double a = Math.min(1, bannerTime * 2);
            int size = "LEGENDARY!".equals(banner) ? 84 : 60;
            Draw.textCentered(g, banner, 643, 464, Theme.title(size), new Color(0, 0, 0, (int) (200 * a)));
            Draw.textCentered(g, banner, 640, 460, Theme.title(size), Theme.alpha(bannerColor, a));
        }

        boolean key = ui.in.keyPressed(KeyEvent.VK_SPACE) || ui.in.keyPressed(KeyEvent.VK_ENTER);
        if (!ready && (key || ui.in.clicked())) {
            if (!key) ui.in.consumeClick();
            revealAll();
        } else if (go || (ready && key)) {
            run.acceptLoadout();
            app.showRunPhase();
        } else if (quit || ui.in.keyPressed(KeyEvent.VK_ESCAPE)) {
            app.toMainMenu();
        }
    }

    private LoadoutCard card(int i) {
        return run.state().loadout.get(i);
    }

    private void rays(Graphics2D g, double cx, double cy, Color c, double strength) {
        for (int i = 0; i < 14; i++) {
            double a = time * 0.5 + i * Math.PI * 2 / 14, half = i % 2 == 0 ? 0.11 : 0.06;
            Path2D p = new Path2D.Double();
            p.moveTo(cx, cy);
            p.lineTo(cx + Math.cos(a - half) * 1500, cy + Math.sin(a - half) * 1500);
            p.lineTo(cx + Math.cos(a + half) * 1500, cy + Math.sin(a + half) * 1500);
            p.closePath();
            g.setColor(Theme.alpha(c, (i % 2 == 0 ? 0.26 : 0.16) * Math.min(1, strength + 0.2)));
            g.fill(p);
        }
    }

    private void drawCard(Graphics2D g, Ui ui, int i) {
        Flip f = flips.get(i);
        LoadoutCard c = card(i);
        double[] r = rect(i);
        double x = r[0], w = r[2], cx = x + w / 2, cy = CARD_Y + CARD_H / 2;
        AffineTransform old = g.getTransform();
        double charge = charge(c), squash = 1;
        if (f.started && !f.shown) {
            int rung = f.t < 0.35 ? -1 : Math.min(tier(c), (int) ((f.t - 0.35) / RUNG));
            double p = Math.min(1, f.t / charge), turn = Math.max(0, f.t - charge) / TURN;
            double amp = p * (1.5 + Math.max(0, rung) * 1.8) * app.settings.shake;
            g.translate(Math.round(Math.sin(f.t * 63) * amp), Math.round(Math.cos(f.t * 49) * amp * 0.6));
            squash = turn <= 0 ? 1 : Math.abs(Math.cos(turn * Math.PI));
            if (rung >= 0) glow(g, cx - w * squash / 2, w * squash, color(Rarity.LADDER.get(rung)), 0.35 + 0.15 * rung, rung);
        }
        if (f.shown) {
            double grow = f.sinceShown < TURN / 2 ? Math.sin(f.sinceShown / (TURN / 2) * Math.PI / 2) : 1;
            squash = Math.max(0.04, grow);
            if (tier(c) >= 2) glow(g, cx - w * squash / 2, w * squash, color(c.rarity), 0.22 + 0.08 * Math.sin(time * 3 + i), tier(c));
        }
        g.translate(cx, cy);
        g.scale(Math.max(0.04, squash), 1);
        g.translate(-cx, -cy);
        if (f.shown) face(g, ui, c, x, w);
        else back(g, c, x, w);
        g.setTransform(old);
        if (f.shown && f.sinceShown > TURN / 2) {
            int left = run.state().rerolls;
            if (ui.button(left > 0 ? "Reroll" : "No rerolls", x + w / 2 - 65, CARD_Y + CARD_H + 12, 130, 32, left > 0)
                    && run.rerollLoadout(i)) {
                flips.set(i, new Flip());
                pause = 0.1;
            }
        }
    }

    private static void glow(Graphics2D g, double x, double w, Color c, double alpha, int rung) {
        // Only around the card: what lies under it was most of the work and cannot be seen
        int far = 4 * (4 + rung) + 4, x0 = (int) x, y0 = (int) CARD_Y, x1 = (int) (x + w), y1 = (int) (CARD_Y + CARD_H), in = 10;
        if (x1 - x0 < 4 * in) {
            glowPart(g, x, w, c, alpha, rung);
            return;
        }
        int[][] parts = {{x0 - far, y0 - far, x1 + far, y0 + in}, {x0 - far, y1 - in, x1 + far, y1 + far},
                {x0 - far, y0 + in, x0 + in, y1 - in}, {x1 - in, y0 + in, x1 + far, y1 - in}};
        java.awt.Shape old = g.getClip();
        for (int[] p : parts) {
            g.clipRect(p[0], p[1], p[2] - p[0], p[3] - p[1]);
            glowPart(g, x, w, c, alpha, rung);
            g.setClip(old);
        }
    }

    private static void glowPart(Graphics2D g, double x, double w, Color c, double alpha, int rung) {
        for (int i = 1; i <= 4 + rung; i++) {
            double d = i * 4;
            Draw.fillRound(g, x - d, CARD_Y - d, w + d * 2, CARD_H + d * 2, 18 + d, Theme.alpha(c, alpha / (i + 0.6)));
        }
    }

    private static void back(Graphics2D g, LoadoutCard c, double x, double w) {
        Draw.panel(g, x, CARD_Y, w, CARD_H, new Color(0x2A1B3A), new Color(0x7A5FA8));
        Draw.strokeRound(g, x + 10, CARD_Y + 10, w - 20, CARD_H - 20, 8, new Color(0x553F78), 2);
        double cx = x + w / 2, cy = CARD_Y + CARD_H / 2;
        Color dark = new Color(0x1B1018), iris = new Color(0xA77BE0);
        for (int i = -3; i <= 3; i++) {
            double h = (4 - Math.abs(i)) * 13;
            Pix.box(g, cx + i * 14 - 7, cy - h / 2 - 12, 14, h, new Color(0xE9DFF5));
        }
        Pix.box(g, cx - 14, cy - 28, 28, 32, iris);
        Pix.box(g, cx - 7, cy - 21, 14, 18, dark);
        Pix.box(g, cx - 9, cy - 24, 6, 6, Color.WHITE);
        String kind = c.kind.name().charAt(0) + c.kind.name().substring(1).toLowerCase(Locale.ROOT);
        Draw.textCentered(g, kind, cx, CARD_Y + CARD_H - 40, Theme.bold(16), new Color(0xB9A2DC));
    }

    private void face(Graphics2D g, Ui ui, LoadoutCard c, double x, double w) {
        Color rc = color(c.rarity);
        boolean hover = ui.hover(x, CARD_Y, w, CARD_H);
        Draw.panel(g, x, CARD_Y, w, CARD_H, hover ? Theme.PANEL_LIGHT : Theme.PANEL, rc);
        Draw.fillRound(g, x + 10, CARD_Y + 10, w - 20, 108, 8, new Color(0, 0, 0, 90));
        double cx = x + w / 2, iy = CARD_Y + 64;
        String name, desc;
        List<String> lines = List.of();
        switch (c.kind) {
            case TOWER -> {
                TowerDef d = app.content.tower(c.id);
                Pix.tower(g, d, cx, iy, 92, time, false);
                name = d.name();
                desc = d.description();
                lines = Widgets.statLines(app.content, d, 0);
                if (hover) Widgets.towerTooltip(ui, app.content, d, 0);
            }
            case RELIC -> {
                RelicDef d = app.content.relic(c.id);
                Pix.relic(g, d, cx, iy, 84, false);
                name = d.name();
                desc = d.description();
                if (hover) Widgets.relicTooltip(ui, d);
            }
            default -> {
                PowerDef d = app.content.power(c.id);
                Pix.power(g, d, cx, iy, 84, false);
                name = d.name();
                desc = d.description();
                lines = powerLines(d);
            }
        }
        int size = 17;
        while (size > 12 && Draw.width(g, name, Theme.bold(size)) > w - 20) size--;
        Draw.textCentered(g, Draw.ellipsize(g, name, Theme.bold(size), w - 16), cx, CARD_Y + 137, Theme.bold(size), Theme.TEXT);
        Draw.textCentered(g, c.rarity.label + " " + c.kind.name().toLowerCase(Locale.ROOT), cx, CARD_Y + 157, Theme.font(13), rc);
        double y = CARD_Y + 184, bottom = CARD_Y + CARD_H - 10;
        y = text(g, desc, x + 14, y, w - 28, bottom, Theme.TEXT_DIM) + 5;
        for (String l : lines) {
            Color col = Draw.bad(l) ? Theme.BAD : Draw.good(l) ? Theme.GOOD : Theme.TEXT;
            y = text(g, l, x + 14, y, w - 28, bottom, col);
        }
    }

    /** Wrapped text that stops at {@code bottom}; returns the next baseline. */
    private static double text(Graphics2D g, String s, double x, double y, double w, double bottom, Color c) {
        for (String line : Draw.wrap(g, s, Theme.font(13), w)) {
            if (y > bottom) return y;
            Draw.text(g, line, x, y, Theme.font(13), c);
            y += 17;
        }
        return y;
    }

    static List<String> powerLines(PowerDef d) {
        List<String> out = new ArrayList<>();
        out.add("Cooldown " + Widgets.fmt(d.cooldown()) + "s" + (d.manaCost() > 0 ? "  ·  " + d.manaCost() + " mana" : ""));
        out.add(d.targeted() ? "Aimed, radius " + Widgets.fmt(d.radius()) + " tiles" : "Works on the whole map");
        return out;
    }

    private void heroPanel(Graphics2D g, Ui ui, double x, double y, double w, double h) {
        RunState s = run.state();
        CharacterDef d = app.content.character(s.character);
        Draw.panel(g, x, y, w, h);
        Pix.hero(g, d, x + 66, y + 62, 100, time, false);
        Draw.text(g, Draw.ellipsize(g, d.name(), Theme.title(22), w - 146), x + 128, y + 38, Theme.title(22), Theme.rgb(d.color()));
        Draw.text(g, Draw.ellipsize(g, d.title(), Theme.font(13), w - 146), x + 128, y + 58, Theme.font(13), Theme.TEXT_DIM);
        Draw.text(g, s.hp + " HP   ·   " + s.gold + " gold", x + 128, y + 82, Theme.bold(14), Theme.TEXT);
        if (s.difficulty > 0) Draw.text(g, DifficultyBar.name(app, s.difficulty), x + 128, y + 102, Theme.font(13), DifficultyBar.color(s.difficulty));
        Draw.text(g, "Already in your bag", x + 18, y + 134, Theme.font(13), Theme.TEXT_FAINT);
        int n = s.blueprints.size() + s.relics.size() + s.powers.size();
        double step = Math.min(50, (w - 36) / Math.max(1, n)), ix = x + 18 + step / 2, iy = y + 166;
        for (Blueprint b : s.blueprints) {
            TowerDef t = app.content.tower(b.towerId);
            Pix.tower(g, t, ix, iy, 46, time, false);
            if (ui.hover(ix - step / 2, iy - 24, step, 48)) Widgets.towerTooltip(ui, app.content, t, b.tier);
            ix += step;
        }
        for (String id : s.relics) {
            RelicDef r = app.content.relic(id);
            Pix.relic(g, r, ix, iy, 48, false);
            if (ui.hover(ix - step / 2, iy - 24, step, 48)) Widgets.relicTooltip(ui, r);
            ix += step;
        }
        for (String id : s.powers) {
            PowerDef p = app.content.power(id);
            Pix.power(g, p, ix, iy, 48, false);
            if (ui.hover(ix - step / 2, iy - 24, step, 48)) powerTooltip(ui, p);
            ix += step;
        }
    }

    static void powerTooltip(Ui ui, PowerDef p) {
        List<String> lines = new ArrayList<>(List.of(p.rarity().label + " power", p.description()));
        lines.addAll(powerLines(p));
        ui.tooltip(p.name(), Theme.rgb(p.rarity().color), lines);
    }

    private boolean centerPanel(Graphics2D g, Ui ui, double x, double y, double w, double h, boolean ready) {
        RunState s = run.state();
        Draw.panel(g, x, y, w, h);
        double cx = x + w / 2;
        String rerolls = s.rerolls == 1 ? "1 reroll left" : s.rerolls + " rerolls left";
        Draw.textCentered(g, rerolls, cx, y + 26, Theme.bold(16), s.rerolls > 0 ? Theme.TEXT : Theme.TEXT_FAINT);
        double ty = y + 50;
        if (s.omen != null) {
            OmenDef o = app.content.omen(s.omen);
            String line = "Omen: " + o.name();
            Draw.textCentered(g, Draw.ellipsize(g, line, Theme.font(14), w - 30), cx, ty, Theme.font(14), o.curse() ? Theme.BAD : Theme.GOOD);
            if (ui.hover(x, ty - 12, w, 24)) ui.tooltip(o.name(), Theme.rgb(o.color()), List.of(o.description(), "Lasts for the whole first act."));
            ty += 22;
        }
        String lost = replacedPower();
        if (lost != null && ready) {
            Draw.textCentered(g, Draw.ellipsize(g, "Power slots are full: replaces " + lost, Theme.font(13), w - 30), cx, ty, Theme.font(13), Theme.TEXT_DIM);
        }
        return ui.button(ready ? "Set out" : "Summoning...", x + 40, y + h - 88, w - 80, 60, ready, Ui.Style.PRIMARY, Theme.bold(22));
    }

    /** Name of the power the dealt one pushes out, or null. */
    private String replacedPower() {
        RunState s = run.state();
        int incoming = 0;
        for (LoadoutCard c : s.loadout) if (c.kind == LoadoutCard.Kind.POWER) incoming++;
        boolean full = !s.powers.isEmpty() && s.powers.size() + incoming > run.powerSlots();
        return full ? app.content.power(s.powers.get(0)).name() : null;
    }

    private void oddsPanel(Graphics2D g, double x, double y, double w, double h) {
        Draw.panel(g, x, y, w, h);
        Draw.text(g, "Odds for each card", x + 18, y + 30, Theme.bold(15), Theme.TEXT);
        double top = 0;
        for (double o : odds) top = Math.max(top, o);
        for (int i = 0; i < Rarity.LADDER.size() && i < odds.length; i++) {
            Rarity r = Rarity.LADDER.get(i);
            double ry = y + 58 + i * 29;
            Draw.textLeftMid(g, r.label, x + 18, ry, Theme.bold(14), color(r));
            double bx = x + 120, bw = w - 208;
            Pix.box(g, bx, ry - 6, bw, 12, new Color(0, 0, 0, 110));
            Pix.box(g, bx, ry - 6, Math.max(2, bw * odds[i] / top), 12, color(r));
            double pct = odds[i] * 100;
            Draw.textRight(g, String.format(Locale.ROOT, pct < 10 ? "%.1f%%" : "%.0f%%", pct), x + w - 18, ry + 5, Theme.bold(14), Theme.TEXT);
        }
    }
}
