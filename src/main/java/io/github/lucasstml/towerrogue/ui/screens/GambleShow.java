package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.content.Rarity;
import io.github.lucasstml.towerrogue.json.JsonObject;
import io.github.lucasstml.towerrogue.run.GambleRoll;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Particles;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;

/**
 * Plays one gamble on a little stage: a {@link GambleAct} builds up the suspense, then this class
 * gives the result its moment. The outcome was decided and saved before the curtain rises; nothing
 * here touches the run, and the stage uses its own random numbers.
 */
final class GambleShow {
    static final int W = 684, H = 372;
    /** Space the whole show takes below its top edge, odds included. */
    static final int HEIGHT = H + 70;
    /** How long the result stays before the event's own text takes over. */
    private static final double AFTER = 0.85;
    /** The acts are timed a little generously; the whole show stays below three seconds. */
    private static final double PACE = 1.12;

    /** How a stake is pictured: short name, colour and icon. */
    record Look(String label, int color, String sprite, int frame) {
        Strip strip() {
            return Strip.load(sprite, 0);
        }
    }

    final GambleRoll roll;
    final List<Look> looks = new ArrayList<>();
    final SplittableRandom rnd;
    final Particles fx = new Particles();
    private final App app;
    private final GambleAct act;
    private final int accent;
    private final PixelBuffer backdrop = new PixelBuffer(W, H), stage = new PixelBuffer(W, H);
    private Look prize;
    private double time, shake;
    private boolean revealed;

    GambleShow(App app, String anim, GambleRoll roll, int accent, long seed) {
        this.app = app;
        this.roll = roll;
        this.accent = accent;
        this.rnd = new SplittableRandom(seed);
        this.fx.density = app.settings.particles;
        for (GambleRoll.Stake s : roll.stakes()) looks.add(look(s, roll.before(), roll.wager()));
        prize = looks.get(roll.landed());
        paintBackdrop(backdrop, accent, rnd, 228);
        this.act = GambleAct.create(roll.table() != null ? roll.table().getString("type") : anim != null ? anim : byOdds(roll), this);
    }

    private static String byOdds(GambleRoll roll) {
        return roll.stakes().size() == 2 && Math.abs(roll.stakes().get(0).chance() - 0.5) < 0.005 ? "coin" : "wheel";
    }

    boolean won() {
        return roll.result().good();
    }

    /** From here on the result may be shown anywhere on the screen. */
    boolean revealed() {
        return revealed;
    }

    boolean done() {
        return time >= act.length + AFTER;
    }

    /** Jumps to the end; the result still gets its sound. */
    void skip() {
        if (!revealed) reveal();
        time = act.length + AFTER;
    }

    void shake(double amount) {
        shake = Math.max(shake, amount);
    }

    void update(double dt) {
        dt *= PACE;
        double before = time;
        time += dt;
        act.tick(before, time);
        if (!revealed && time >= act.length) reveal();
        fx.update(dt);
        shake = Math.max(0, shake - dt * 24);
    }

    private void reveal() {
        revealed = true;
        RunState now = app.run().state();
        for (String id : now.relics) {
            if (!roll.before().relics.contains(id) && prize.sprite().equals("gamble/parcel")) prize = new Look(app.content.relic(id).name(), app.content.relic(id).rarity().color, "relics/" + id, 0);
        }
        for (String id : now.powers) {
            if (!roll.before().powers.contains(id) && prize.sprite().equals("ui/bolt")) prize = new Look(app.content.power(id).name(), app.content.power(id).rarity().color, "powers/" + id, 0);
        }
        Audio.play(won() ? Sfx.GAMBLE_WIN : Sfx.GAMBLE_LOSE);
        double x = act.focusX(), y = act.focusY();
        if (won()) {
            Color gold = Theme.rgb(0xF8C848), tone = Theme.rgb(prize.color());
            shake(6);
            fx.flash(x, y, 90, Theme.rgb(0xFFF4C8), 0.22);
            fx.ring(x, y, 20, 190, gold, 0.5);
            fx.ring(x, y, 10, 130, tone, 0.45, 0.1);
            fx.burst(x, y, gold, 60, 330, 5, 0.8);
            fx.burst(x, y, tone, 34, 250, 5, 0.9);
            fx.sparks(x, y, Color.WHITE, 26, 420);
            for (int i = 0; i < 46; i++) {
                fx.mote(rnd.nextInt(W), -10 - rnd.nextInt(60), rnd.nextDouble() * 60 - 30, 90 + rnd.nextInt(120), 120, 4 + rnd.nextInt(3),
                        i % 3 == 0 ? tone : i % 3 == 1 ? gold : Theme.rgb(0xFFF0A0), 1.1, rnd.nextDouble() * 0.25);
            }
        } else {
            Color red = Theme.rgb(0xC03A3A);
            shake(15);
            fx.ring(x, y, 120, 10, red, 0.35);
            fx.burst(x, y, red, 34, 220, 5, 0.7);
            fx.shards(x, y, Theme.rgb(0x5A4A5C), 26, 7);
        }
    }

    // ================================================================== drawing

    void render(Graphics2D g, double x, double y) {
        stage.copyFrom(backdrop);
        double after = time - act.length;
        if (revealed && won()) rays(act.focusX(), act.focusY(), after);
        act.draw(stage, time);
        if (revealed && !won()) {
            stage.desaturate((int) Math.min(120, after * 500));
            stage.veil(0x8A1420, (int) Math.max(0, 110 - after * 260));
        }
        fx.render(stage);
        if (revealed) ribbon(after);
        int sx = PixelBuffer.snap(Math.sin(time * 90) * shake * 0.6 * app.settings.shake), sy = PixelBuffer.snap(Math.cos(time * 77) * shake * 0.6 * app.settings.shake);
        Draw.panel(g, x, y, W + 6, H + 6, Theme.PANEL, Theme.shade(Theme.rgb(accent), 0.8));
        var clip = g.getClip();
        g.clipRect((int) x + 5, (int) y + 5, W - 4, H - 4);
        g.drawImage(stage.image(), (int) x + 3 + sx, (int) y + 3 + sy, null);
        if (revealed) {
            double pop = after < 0.12 ? 0.6 + after / 0.12 * 0.5 : after < 0.2 ? 1.1 - (after - 0.12) * 1.25 : 1;
            Draw.shadowText(g, prize.label(), x + 3 + W / 2.0 + sx + (prize.strip() == null ? 0 : 34), y + 3 + H - 45 + sy,
                    Theme.title((int) (34 * pop)), won() ? Theme.GOLD : Theme.BAD);
        }
        String caption = act.caption(time);
        if (caption != null) Draw.shadowText(g, caption, x + 3 + W / 2.0 + sx, y + 34 + sy, Theme.title(revealed ? 30 : 22), revealed ? Theme.GOLD : Theme.TEXT);
        g.setClip(clip);
        odds(g, x, y + H + 12);
    }

    /** What is at stake and how likely it really is. */
    private void odds(Graphics2D g, double x, double y) {
        int n = looks.size();
        if (n > 4) {
            compactOdds(g, x, y);
            return;
        }
        double room = (W + 6.0) / n;
        for (int i = 0; i < n; i++) {
            GambleRoll.Stake s = roll.stakes().get(i);
            boolean out = revealed && i != roll.landed();
            String label = looks.get(i).label(), percent = s.chance() < 0.095 && s.chance() > 0
                    ? String.format(Locale.ROOT, "%.1f%%", s.chance() * 100) : Math.round(s.chance() * 100) + "%";
            int small = n > 4 ? 12 : 14;
            double tw = Math.max(Draw.width(g, label, Theme.font(small)), Draw.width(g, percent, Theme.bold(17)));
            double left = x + room * (i + 0.5) - (tw + 42) / 2;
            if (revealed && !out) Draw.fillRound(g, left - 10, y - 2, tw + 64, 42, 4, Theme.alpha(s.good() ? 0xF2C14E : 0xE05561, 0.25));
            Strip icon = looks.get(i).strip();
            if (icon != null) {
                int scale = icon.fw > 22 ? 1 : 2;
                g.drawImage(icon.image(looks.get(i).frame(), 0x1B1018, out ? 0.6 : 0), (int) (left + 17 - icon.fw * scale / 2.0), (int) (y + 19 - icon.fh * scale / 2.0), icon.fw * scale, icon.fh * scale, null);
            }
            Draw.text(g, percent, left + 42, y + 16, Theme.bold(17), out ? Theme.TEXT_FAINT : s.good() ? Theme.GOOD : Theme.BAD);
            Draw.text(g, label, left + 42, y + 34, Theme.font(small), out ? Theme.TEXT_FAINT : Theme.TEXT_DIM);
        }
        Draw.textRight(g, "Press A to skip", x + W + 4, y + 54, Theme.font(12), Theme.TEXT_FAINT);
    }

    /** Many stakes (a slot machine): two rows of small icon, chance and name. */
    private void compactOdds(Graphics2D g, double x, double y) {
        int n = looks.size(), cols = (n + 1) / 2;
        double room = (W + 6.0) / cols;
        for (int i = 0; i < n; i++) {
            GambleRoll.Stake s = roll.stakes().get(i);
            boolean out = revealed && i != roll.landed();
            double left = x + room * (i % cols) + 8, top = y + (i / cols) * 24;
            String percent = s.chance() < 0.095 && s.chance() > 0 ? String.format(Locale.ROOT, "%.1f%%", s.chance() * 100) : Math.round(s.chance() * 100) + "%";
            if (revealed && !out) Draw.fillRound(g, left - 6, top - 3, room - 6, 24, 4, Theme.alpha(s.good() ? 0xF2C14E : 0xE05561, 0.25));
            Strip icon = looks.get(i).strip();
            if (icon != null) {
                double k = 16.0 / Math.max(icon.fw, icon.fh);
                g.drawImage(icon.image(looks.get(i).frame(), 0x1B1018, out ? 0.6 : 0), (int) left, (int) top, (int) (icon.fw * k), (int) (icon.fh * k), null);
            }
            Draw.text(g, percent, left + 22, top + 14, Theme.bold(14), out ? Theme.TEXT_FAINT : s.good() ? Theme.GOOD : Theme.BAD);
            Draw.text(g, Draw.ellipsize(g, looks.get(i).label(), Theme.font(12), room - 80), left + 70, top + 14, Theme.font(12), out ? Theme.TEXT_FAINT : Theme.TEXT_DIM);
        }
        Draw.textRight(g, "Press A to skip", x + W + 4, y + 62, Theme.font(12), Theme.TEXT_FAINT);
    }

    private void ribbon(double after) {
        double k = Math.min(1, after / 0.12);
        int h = (int) (64 * k) / 4 * 4, y = H - 46 - h / 2, tone = won() ? 0x3A2614 : 0x2A0F18, edge = won() ? 0xEEC04A : 0xA8323C;
        stage.rect(0, y, W, h, tone, 236);
        stage.rect(0, y, W, 4, edge, 256);
        stage.rect(0, y + h - 4, W, 4, edge, 256);
        Strip s = prize.strip();
        if (s == null || k < 1) return;
        double tw = Draw.width(scratch(), prize.label(), Theme.title(34));
        int scale = s.fw > 20 ? 2 : 3;
        sprite(stage, s, prize.frame(), W / 2.0 - tw / 2 - 8, H - 46, scale, false, 0, 0, 256);
    }

    private Graphics2D measure;

    private Graphics2D scratch() {
        if (measure == null) measure = new PixelBuffer(4, 4).graphics();
        return measure;
    }

    /** Slowly turning light behind the winning prop. */
    private void rays(double cx, double cy, double after) {
        int a = (int) (Math.min(1, after * 5) * 70);
        for (int y = 0; y < H; y += 4) {
            for (int x = 0; x < W; x += 4) {
                double dx = x - cx, dy = y - cy, r = Math.hypot(dx, dy);
                if (r > 420 || Math.floorMod((int) Math.floor((Math.atan2(dy, dx) + after * 0.7) / (Math.PI / 9)), 2) == 0) continue;
                stage.rect(x, y, 4, 4, 0xFFE28A, (int) (a * (1 - r / 420)));
            }
        }
    }

    /** Curtains in the event's colour above a felt table, in four-pixel blocks like the props. */
    static void paintBackdrop(PixelBuffer backdrop, int accent, SplittableRandom rnd, int table) {
        int W = backdrop.image().getWidth(), H = backdrop.image().getHeight();
        int cloth = PixelBuffer.mix(accent, 0x1B1018, 190), felt = PixelBuffer.mix(PixelBuffer.mix(0x2F5A46, accent, 60), 0x1B1018, 90);
        for (int y = 0; y < H; y += 4) {
            for (int x = 0; x < W; x += 4) {
                double fold = Math.sin(x * 0.085 + Math.sin(x * 0.021) * 2 + Math.sin(y * 0.012) * 0.4);
                boolean odd = ((x + y) / 4 & 1) == 0;
                int c;
                if (y < table) {
                    int level = (int) Math.floor((fold + 1) * 2.4 + (odd ? 0.35 : -0.1));
                    c = PixelBuffer.mix(0x120A12, cloth, 70 + level * 42);
                    if (y < 24 + (int) (Math.abs(Math.sin(x * 0.037)) * 22)) c = PixelBuffer.mix(c, 0x0C060C, 150);
                } else {
                    c = odd && rnd.nextInt(5) == 0 ? PixelBuffer.mix(felt, 0, 40) : felt;
                }
                double dx = (x - W / 2.0) / (W * 0.5), dy = (y - H * 0.56) / (H * 0.62), d = dx * dx + dy * dy;
                int lit = (int) Math.floor(Math.max(0, 1 - d) * 5 + (odd ? 0.4 : 0));
                c = PixelBuffer.mix(c, 0xFFE6B0, lit * 11);
                c = PixelBuffer.mix(c, 0x0C060C, (int) (Math.max(0, Math.min(1, d - 0.5)) * 170));
                backdrop.rect(x, y, 4, 4, c, 256);
            }
        }
        backdrop.rect(0, table - 8, W, 4, 0x120A12, 130);
        backdrop.rect(0, table - 4, W, 4, 0xC88A2C, 256);
        backdrop.rect(0, table, W, 4, 0x6A3E20, 256);
        backdrop.rect(0, table + 4, W, 8, 0x0C060C, 90);
    }

    // ================================================================== help for the acts

    /** Draws a frame centred on a point. */
    static void sprite(PixelBuffer b, Strip s, int frame, double cx, double cy, int scale, boolean flip, int tint, int tintA, int alpha) {
        b.blit(s, frame, PixelBuffer.snap(cx - s.fw * scale / 2.0), PixelBuffer.snap(cy - s.fh * scale / 2.0), scale, flip, tint, tintA, alpha);
    }

    static void sprite(PixelBuffer b, Strip s, int frame, double cx, double cy, int scale) {
        sprite(b, s, frame, cx, cy, scale, false, 0, 0, 256);
    }

    /** The same turned by an angle and squeezed sideways ({@code kx} 1 = full width). */
    static void turned(PixelBuffer b, Strip s, int frame, double cx, double cy, int scale, double angle, double kx) {
        double cos = Math.cos(angle), sin = Math.sin(angle), k = Math.max(0.04, Math.abs(kx));
        int m = (int) Math.ceil(Math.hypot(s.fw, s.fh) / 2), ox = PixelBuffer.snap(cx), oy = PixelBuffer.snap(cy);
        for (int y = -m; y <= m; y++) {
            for (int x = -m; x <= m; x++) {
                double px = x + 0.5, py = y + 0.5;
                int c = s.argb(frame, (int) Math.floor((px * cos + py * sin) / k + s.fw / 2.0), (int) Math.floor(-px * sin + py * cos + s.fh / 2.0));
                if ((c >>> 24) > 0) b.rect(ox + x * scale, oy + y * scale, scale, scale, c & 0xFFFFFF, (c >>> 24) == 255 ? 256 : c >>> 24);
            }
        }
    }

    /** Contact shadow of something {@code lift} pixels above the table. */
    static void shadow(PixelBuffer b, double cx, double cy, double half, double lift) {
        double k = 1 / (1 + Math.max(0, lift) / 160);
        b.ellipse(cx, cy, half * k, Math.max(6, half * 0.24 * k), 0x0C060C, (int) (130 * k), false);
    }

    void icon(PixelBuffer b, int stake, double cx, double cy, int scale) {
        Strip s = looks.get(stake).strip();
        if (s != null) sprite(b, s, looks.get(stake).frame(), cx, cy, scale);
    }

    private static Look look(GambleRoll.Stake s, RunState before, int wager) {
        for (JsonObject o : s.outcomes().objects()) {
            switch (o.getString("type")) {
                case "payout" -> {
                    int net = (int) Math.round(wager * o.getDouble("times")) - wager;
                    return net > 0 ? gold(net) : new Look("Bet back", 0xF2C14E, "ui/coin", 0);
                }
                case "gold" -> {
                    return gold(o.getInt("amount"));
                }
                case "goldPct" -> {
                    int n = (int) Math.round(before.gold * o.getDouble("pct"));
                    return gold(o.has("cap") ? Math.min(n, o.getInt("cap")) : n);
                }
                case "hp", "maxHp" -> {
                    int n = o.getInt("amount");
                    String what = o.getString("type").equals("hp") ? " HP" : " max HP";
                    return n > 0 ? new Look("+" + n + what, 0xDE4F4A, "ui/heart", 0) : new Look(n + what, 0xB03038, "gamble/icons", 0);
                }
                case "heal" -> {
                    return new Look("Healing", 0xDE4F4A, "ui/heart", 0);
                }
                case "relic" -> {
                    return rarity(o, "relic", "gamble/parcel", true);
                }
                case "power" -> {
                    return rarity(o, "power", "ui/bolt", false);
                }
                case "blueprint" -> {
                    return rarity(o, "blueprint", "ui/scroll", false);
                }
                case "bless", "liftOmen" -> {
                    return new Look("Blessing", 0xF2C14E, "gamble/icons", 1);
                }
                case "curse" -> {
                    return new Look("Curse", 0x8A4AB0, "gamble/icons", 2);
                }
                case "upgradeAll", "upgradeRandom", "transform" -> {
                    return new Look("Upgrades", 0x6AA0D8, "gamble/icons", 4);
                }
                case "battle" -> {
                    return new Look("A fight", 0xC03A3A, "ui/sword", 0);
                }
                case "loseRelic" -> {
                    return new Look("Lose a relic", 0x8A3050, "gamble/icons", 3);
                }
                case "losePower" -> {
                    return new Look("Lose a power", 0x8A3050, "gamble/icons", 3);
                }
                default -> { }
            }
        }
        if (!s.good() && wager > 0) return gold(-wager);
        return s.good() ? new Look("All quiet", 0x74A840, "gamble/icons", 5) : new Look("Nothing", 0x6A5A70, "gamble/icons", 3);
    }

    private static Look gold(int n) {
        return n > 0 ? new Look("+" + n + " gold", 0xF2C14E, "ui/coin", 0) : new Look(n + " gold", 0x8A3050, "gamble/icons", 3);
    }

    private static Look rarity(JsonObject o, String what, String sprite, boolean frames) {
        String id = o.getString("rarity", "random");
        if (id.equals("random")) return new Look("Random " + what, 0x5CC2A0, sprite, 0);
        Rarity r = Rarity.valueOf(id.toUpperCase(Locale.ROOT));
        return new Look(r.label + " " + what, r.color, sprite, frames ? Math.min(5, Rarity.LADDER.indexOf(r.lootTier()) + 1) : 0);
    }
}
