package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.run.Blackjack;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Particles;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * The blackjack table of an event. The hand lives in the run ({@link Blackjack}, saved after every
 * move); this class only deals it out with some ceremony: cards fly from the shoe and flip, the
 * dealer reveals the hidden card and draws, chips change hands. When the moment is over it asks the
 * run to pay the hand out.
 */
final class BlackjackTable {
    static final int W = GambleShow.W, H = 300;
    /** Space the table takes below its top edge, buttons and odds included. */
    static final int HEIGHT = H + 112;
    private static final double DEAL = 0.3, GAP = 0.26, AFTER = 1.5;
    private static final int SCALE = 3, SHOE_X = W - 64, SHOE_Y = 52, CARD_X = 236, STEP = 48, DEALER_Y = 98, PLAYER_Y = 218;

    /** A card on its way to a hand: where it goes, when it leaves the shoe and when it shows its face (never if hidden). */
    private static final class Deal {
        final int card;
        final boolean dealer;
        final int slot;
        double t0, flip;

        Deal(int card, boolean dealer, int slot, double t0, double flip) {
            this.card = card;
            this.dealer = dealer;
            this.slot = slot;
            this.t0 = t0;
            this.flip = flip;
        }
    }

    private final App app;
    private final RunController run;
    private final int accent;
    private final SplittableRandom rnd;
    private final Particles fx = new Particles();
    private final PixelBuffer backdrop = new PixelBuffer(W, H), stage = new PixelBuffer(W, H);
    private final Strip deck = Strip.load("gamble/deck", 20), chip = Strip.load("gamble/chip", 14), dealerArt = Strip.load("enemies/skeleton", 0);
    private final List<Deal> deals = new ArrayList<>();
    private Blackjack hand;
    private String seen = "";
    private double time, shake, resultAt = -1, holeFlip = -1;
    private boolean announced, settled;
    private double[] standOdds;
    private double bust;
    private String oddsFor = "";

    BlackjackTable(App app, int accent, long seed) {
        this.app = app;
        this.run = app.run();
        this.accent = accent;
        this.rnd = new SplittableRandom(seed);
        fx.density = app.settings.particles;
        GambleShow.paintBackdrop(backdrop, accent, rnd, 30);
        paintFelt();
        hand = Blackjack.parse(run.state().eventGame);
        seen = run.state().eventGame;
        boolean fresh = hand.moves().isEmpty() && !hand.over();
        // a reloaded hand comes back as it was; only a fresh deal, and whatever the dealer still has to show, is played out
        double t = fresh ? 0.25 : -1;
        List<Integer> p = hand.player(), d = hand.dealer();
        for (int i = 0; i < 2; i++) {
            deals.add(new Deal(p.get(i), false, i, t, t + DEAL * 0.6));
            if (fresh) t += GAP;
            deals.add(new Deal(d.get(i), true, i, t, i == 0 ? t + DEAL * 0.6 : Double.MAX_VALUE));
            if (fresh) t += GAP;
        }
        for (int i = 2; i < p.size(); i++) deals.add(new Deal(p.get(i), false, i, -1, -1));
        sync();
    }

    boolean busy() {
        return time < lastLanding() + 0.05;
    }

    private double lastLanding() {
        double end = 0;
        for (Deal d : deals) end = Math.max(end, d.t0 + DEAL);
        return Math.max(end, holeFlip + 0.25);
    }

    /** Puts whatever the saved hand has that is not on the table yet in the queue. */
    private void sync() {
        String now = run.state().eventGame;
        if (now != null && !now.equals(seen)) {
            hand = Blackjack.parse(now);
            seen = now;
        }
        double next = Math.max(time, lastLanding() - DEAL + GAP);
        List<Integer> p = hand.player();
        int have = 0;
        for (Deal d : deals) if (!d.dealer) have++;
        for (int i = have; i < p.size(); i++) {
            deals.add(new Deal(p.get(i), false, i, next, next + DEAL * 0.6));
            next += GAP;
        }
        if (!hand.over() || resultAt >= 0) return;
        if (holeFlip < 0) {
            holeFlip = Math.max(next, time) + 0.15;
            deals.get(3).flip = holeFlip;
            next = holeFlip + 0.45;
        }
        List<Integer> d = hand.dealer();
        for (int i = 2; i < d.size(); i++) {
            deals.add(new Deal(d.get(i), true, i, next, next + DEAL * 0.6));
            next += GAP + 0.18;
        }
        resultAt = Math.max(next, holeFlip + 0.3) + 0.25;
    }

    void update(double dt) {
        double before = time;
        time += dt;
        sync();
        for (Deal d : deals) {
            if (before < d.t0 && time >= d.t0) Audio.play(Sfx.CARD, 0.9 + rnd.nextDouble() * 0.2, 0.8);
            if (before < d.flip && time >= d.flip && d.flip > 0.01) Audio.play(Sfx.CARD, 1.3, 0.6);
        }
        if (resultAt >= 0 && !announced && time >= resultAt) announce();
        if (announced && !settled && time >= resultAt + AFTER) settle();
        fx.update(dt);
        shake = Math.max(0, shake - dt * 24);
    }

    /** Jumps over the dealing; at the result it pays the hand out at once. */
    void skip() {
        if (announced) {
            settle();
            return;
        }
        double jump = lastLanding() - time;
        if (resultAt >= 0) jump = resultAt - time;
        if (jump <= 0) return;
        for (Deal d : deals) {
            d.t0 -= jump;
            if (d.flip != Double.MAX_VALUE) d.flip -= jump;
        }
        if (holeFlip >= 0) holeFlip -= jump;
        if (resultAt >= 0) resultAt -= jump;
    }

    private void settle() {
        settled = true;
        run.playEvent("settle");
    }

    private boolean won() {
        return hand.result() == Blackjack.Result.WIN || hand.result() == Blackjack.Result.NATURAL;
    }

    private void announce() {
        announced = true;
        Blackjack.Result r = hand.result();
        double x = W / 2.0, y = PLAYER_Y;
        if (r == Blackjack.Result.PUSH) {
            Audio.play(Sfx.GAMBLE_FLIP);
            fx.ring(x, y, 10, 120, Theme.rgb(0xA4929A), 0.4);
            return;
        }
        Audio.play(won() ? Sfx.GAMBLE_WIN : Sfx.GAMBLE_LOSE);
        if (won()) {
            Color gold = Theme.rgb(0xF8C848);
            shake = 6;
            fx.flash(x, y, 90, Theme.rgb(0xFFF4C8), 0.22);
            fx.ring(x, y, 20, 190, gold, 0.5);
            fx.burst(x, y, gold, r == Blackjack.Result.NATURAL ? 90 : 50, 320, 5, 0.8);
            fx.sparks(x, y, Color.WHITE, 24, 400);
            for (int i = 0; i < 36; i++) {
                fx.mote(rnd.nextInt(W), -10 - rnd.nextInt(60), rnd.nextDouble() * 60 - 30, 90 + rnd.nextInt(120), 120, 4 + rnd.nextInt(3),
                        i % 2 == 0 ? gold : Theme.rgb(0xFFF0A0), 1.1, rnd.nextDouble() * 0.25);
            }
        } else {
            Color red = Theme.rgb(0xC03A3A);
            shake = 14;
            fx.ring(x, y, 120, 10, red, 0.35);
            fx.burst(x, y, red, 30, 220, 5, 0.7);
            fx.shards(x, y, Theme.rgb(0x5A4A5C), 22, 7);
        }
    }

    // ================================================================== drawing

    void render(Graphics2D g, Ui ui, double x, double y) {
        stage.copyFrom(backdrop);
        dealer();
        chips();
        for (Deal d : deals) card(d);
        double after = time - resultAt;
        boolean shown = announced;
        if (shown && !won() && hand.result() != Blackjack.Result.PUSH) {
            stage.desaturate((int) Math.min(110, after * 500));
            stage.veil(0x8A1420, (int) Math.max(0, 100 - after * 260));
        }
        fx.render(stage);
        if (shown) ribbon(after);
        int sx = PixelBuffer.snap(Math.sin(time * 90) * shake * 0.6 * app.settings.shake), sy = PixelBuffer.snap(Math.cos(time * 77) * shake * 0.6 * app.settings.shake);
        Draw.panel(g, x, y, W + 6, H + 6, Theme.PANEL, Theme.shade(Theme.rgb(accent), 0.8));
        var clip = g.getClip();
        g.clipRect((int) x + 5, (int) y + 5, W - 4, H - 4);
        g.drawImage(stage.image(), (int) x + 3 + sx, (int) y + 3 + sy, null);
        totals(g, x + 3 + sx, y + 3 + sy);
        if (shown) {
            double pop = after < 0.12 ? 0.6 + after / 0.12 * 0.5 : after < 0.2 ? 1.1 - (after - 0.12) * 1.25 : 1;
            Draw.shadowText(g, verdict(), x + 3 + W / 2.0 + sx, y + 3 + H - 40 + sy, Theme.title((int) (32 * pop)),
                    hand.result() == Blackjack.Result.PUSH ? Theme.TEXT : won() ? Theme.GOLD : Theme.BAD);
        }
        g.setClip(clip);
        controls(g, ui, x, y + H + 14);
    }

    private void ribbon(double after) {
        double k = Math.min(1, after / 0.12);
        boolean push = hand.result() == Blackjack.Result.PUSH;
        int h = (int) (60 * k) / 4 * 4, y = H - 44 - h / 2;
        int tone = push ? 0x2A2430 : won() ? 0x3A2614 : 0x2A0F18, edge = push ? 0xA4929A : won() ? 0xEEC04A : 0xA8323C;
        stage.rect(0, y, W, h, tone, 236);
        stage.rect(0, y, W, 4, edge, 256);
        stage.rect(0, y + h - 4, W, 4, edge, 256);
    }

    private String verdict() {
        return switch (hand.result()) {
            case NATURAL -> "Blackjack!";
            case WIN -> "You win";
            case PUSH -> "Push";
            case LOSE -> Blackjack.total(hand.player()) > 21 ? "Bust" : "The dealer wins";
        };
    }

    private void controls(Graphics2D g, Ui ui, double x, double y) {
        boolean ready = !busy() && !hand.over() && run.state().eventGame != null;
        boolean dbl = ready && hand.canDouble() && hand.stake > 0 && run.state().gold >= hand.stake;
        double bw = 150, gap = 14, bx = x + (W + 6 - (bw * 3 + gap * 2)) / 2;
        boolean hit = ui.button("Hit", bx, y, bw, 46, ready, Ui.Style.PRIMARY, Theme.bold(18)) || (ready && ui.in.keyPressed(KeyEvent.VK_H));
        boolean stand = ui.button("Stand", bx + bw + gap, y, bw, 46, ready, Ui.Style.NORMAL, Theme.bold(18)) || (ready && ui.in.keyPressed(KeyEvent.VK_S));
        boolean dd = ui.button("Double", bx + 2 * (bw + gap), y, bw, 46, dbl, Ui.Style.NORMAL, Theme.bold(18)) || (dbl && ui.in.keyPressed(KeyEvent.VK_D));
        if (hit) run.playEvent("H");
        else if (stand) run.playEvent("S");
        else if (dd) run.playEvent("D");
        if (hit || stand || dd) {
            Audio.play(Sfx.CLICK);
            sync();
        }
        double ty = y + 68;
        if (ready) {
            String key = hand.moves() + hand.player().size();
            if (!key.equals(oddsFor)) {
                oddsFor = key;
                standOdds = hand.standOdds();
                bust = hand.bustChance();
            }
            String odds = "Hit: " + pct(bust) + " chance to bust   ·   Stand now: win " + pct(standOdds[0]) + ", push " + pct(standOdds[1]) + ", lose " + pct(standOdds[2]);
            Draw.textCentered(g, odds, x + W / 2.0 + 3, ty, Theme.bold(14), Theme.GOOD);
        }
        String rules = (hand.stake > 0 ? "Bet " + hand.atRisk() + " gold   ·   " : "") + "Dealer stands on 17   ·   Blackjack pays 3:2   ·   Push returns the bet   ·   No splits";
        Draw.textCentered(g, rules, x + W / 2.0 + 3, ty + 22, Theme.font(13), Theme.TEXT_FAINT);
        if (busy() || announced) Draw.textRight(g, "Press A to skip", x + W + 4, ty + 40, Theme.font(12), Theme.TEXT_FAINT);
    }

    private static String pct(double p) {
        return Math.round(p * 100) + "%";
    }

    /** What each side holds, above its cards; the dealer's hidden card stays a question mark. */
    private void totals(Graphics2D g, double ox, double oy) {
        List<Integer> mine = new ArrayList<>(), theirs = new ArrayList<>();
        boolean hidden = false;
        for (Deal d : deals) {
            if (time < d.t0 + DEAL) continue;
            if (d.dealer && time < d.flip) hidden = true;
            else (d.dealer ? theirs : mine).add(d.card);
        }
        int nm = 0, nt = 0;
        for (Deal d : deals) if (time >= d.t0 + DEAL) {
            if (d.dealer) nt++;
            else nm++;
        }
        if (!mine.isEmpty()) Draw.text(g, label("You", mine), ox + CARD_X + nm * STEP + 2, oy + PLAYER_Y + 6, Theme.bold(18), Theme.TEXT);
        if (!theirs.isEmpty()) Draw.text(g, label("Dealer", theirs) + (hidden ? " + ?" : ""), ox + CARD_X + nt * STEP + 2, oy + DEALER_Y + 6, Theme.bold(18), Theme.TEXT_DIM);
    }

    private static String label(String who, List<Integer> cards) {
        int t = Blackjack.total(cards);
        return who + ": " + (Blackjack.soft(cards) && t < 21 ? "soft " : "") + t;
    }

    private void card(Deal d) {
        if (time < d.t0 || deck == null) return;
        double k = Math.min(1, (time - d.t0) / DEAL), e = 1 - Math.pow(1 - k, 3);
        double tx = CARD_X + d.slot * STEP, ty = d.dealer ? DEALER_Y : PLAYER_Y;
        double cx = SHOE_X + (tx - SHOE_X) * e, cy = SHOE_Y + (ty - SHOE_Y) * e - Math.sin(k * Math.PI) * 26;
        double spin = (1 - e) * (d.dealer ? -0.5 : 0.7);
        double f = time - d.flip, kx = 1;
        int frame = 52;
        if (f >= 0) {
            double flipK = Math.min(1, f / 0.22);
            kx = Math.abs(Math.cos(flipK * Math.PI));
            frame = flipK < 0.5 ? 52 : d.card;
        }
        GambleShow.shadow(stage, cx, ty + 40, 30, (1 - e) * 60);
        if (Math.abs(spin) > 0.01 || kx < 0.999) GambleShow.turned(stage, deck, frame, cx, cy, SCALE, spin, kx);
        else GambleShow.sprite(stage, deck, frame, cx, cy, SCALE);
        if (announced && !d.dealer && won() && time - resultAt < 0.6) {
            stage.rect(PixelBuffer.snap(cx - 30), PixelBuffer.snap(cy - 42), 60, 84, 0xFFF0A0, (int) (120 * (1 - (time - resultAt) / 0.6)));
        }
    }

    /** The bet: a stack of chips in front of the player; on the result they go to whoever won them. */
    private void chips() {
        if (chip == null) return;
        int n = hand.stake == 0 ? 0 : Math.min(8, 2 + hand.atRisk() / 10);
        double bx = 96, by = PLAYER_Y + 34;
        double after = announced ? time - resultAt : -1;
        double move = after < 0 ? 0 : Math.min(1, after / 0.5);
        Blackjack.Result r = hand.result();
        for (int i = 0; i < n; i++) {
            double x = bx, y = by - i * 6;
            if (r == Blackjack.Result.LOSE && move > 0) {
                double m = Math.min(1, Math.max(0, move * 1.6 - i * 0.06));
                x += (90 - bx) * m;
                y += (DEALER_Y - 10 - y) * m - Math.sin(m * Math.PI) * 40;
            }
            GambleShow.sprite(stage, chip, i % 2 == 0 ? 0 : 1, x, y, SCALE);
        }
        if (won() && move > 0) { // the house pays
            int extra = hand.result() == Blackjack.Result.NATURAL ? n + n / 2 : n;
            for (int i = 0; i < extra; i++) {
                double m = Math.min(1, Math.max(0, move * 1.6 - i * 0.06));
                double x = 90 + (bx + 52 - 90) * m, y = DEALER_Y - 10 + (by - i * 6 - DEALER_Y + 10) * m - Math.sin(m * Math.PI) * 40;
                GambleShow.sprite(stage, chip, 2 + i % 2, x, y, SCALE);
            }
        }
        if (n == 0) GambleShow.sprite(stage, Strip.load("gamble/parcel", 0), 3, bx, by - 10, 2);
    }

    /** The dealer: a skeleton behind the table, and the shoe at its elbow. */
    private void dealer() {
        double bob = Math.sin(time * 2.2) * 2;
        if (dealerArt != null) GambleShow.sprite(stage, dealerArt, 0, 90, 70 + bob, 4);
        // shoe
        stage.rect(SHOE_X - 36, SHOE_Y - 26, 72, 56, 0x2E1A1E, 256);
        stage.rect(SHOE_X - 32, SHOE_Y - 22, 64, 48, 0x543028, 256);
        stage.rect(SHOE_X - 26, SHOE_Y - 18, 52, 32, 0x43246A, 256);
        stage.rect(SHOE_X - 26, SHOE_Y - 18, 52, 4, 0xA468CC, 256);
        stage.rect(SHOE_X - 32, SHOE_Y + 22, 64, 4, 0xC88A2C, 256);
    }

    /** Green felt with the house rules in gold piping. */
    private void paintFelt() {
        int felt = PixelBuffer.mix(PixelBuffer.mix(0x2F5A46, accent, 50), 0x1B1018, 70);
        for (int yy = 30; yy < H; yy += 4) {
            for (int xx = 0; xx < W; xx += 4) {
                double dx = (xx - W / 2.0) / (W * 0.55), dy = (yy - H * 0.5) / (H * 0.7), d = dx * dx + dy * dy;
                int c = ((xx + yy) / 4 & 1) == 0 && rnd.nextInt(5) == 0 ? PixelBuffer.mix(felt, 0, 40) : felt;
                c = PixelBuffer.mix(c, 0xFFE6B0, (int) Math.floor(Math.max(0, 1 - d) * 4) * 10);
                c = PixelBuffer.mix(c, 0x0C060C, (int) (Math.max(0, Math.min(1, d - 0.45)) * 160));
                backdrop.rect(xx, yy, 4, 4, c, 256);
            }
        }
        for (double a = 0.15; a < Math.PI - 0.15; a += 0.006) { // the arc where the bets go
            backdrop.rect(PixelBuffer.snap(W / 2.0 + Math.cos(a) * 300), PixelBuffer.snap(150 + Math.sin(a) * 120), 4, 4, 0xC88A2C, 200);
        }
        backdrop.ring(96, PLAYER_Y + 24, 34, 4, 0xC88A2C, 200);
        backdrop.rect(0, 26, W, 4, 0xC88A2C, 256);
        backdrop.rect(0, 30, W, 4, 0x6A3E20, 256);
    }
}
