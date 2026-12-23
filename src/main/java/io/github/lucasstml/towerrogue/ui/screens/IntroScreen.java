package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.audio.IntroMusic;
import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.TrailerSong;
import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.BattleCommand;
import io.github.lucasstml.towerrogue.battle.BattleResult;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.battle.WavePlan;
import io.github.lucasstml.towerrogue.content.ActDef;
import io.github.lucasstml.towerrogue.content.CharacterDef;
import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.content.EncounterKind;
import io.github.lucasstml.towerrogue.core.Stats;
import io.github.lucasstml.towerrogue.run.DevTools;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunMap;
import io.github.lucasstml.towerrogue.run.RunPhase;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.tools.AutoPlayer;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.IntroStage;
import io.github.lucasstml.towerrogue.ui.Lang;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import io.github.lucasstml.towerrogue.ui.Film;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntConsumer;

/**
 * The intro played when the game starts: a studio card, then a beat-cut trailer on its own track
 * ({@link TrailerSong}), landing on the main menu. Space, Esc, Enter or a click skip it at any time.
 *
 * <p>Everything is drawn live. The gameplay clips are real throwaway games ({@link IntroStage}: a temporary
 * save folder, fixed seeds, the bot playing), prepared a few milliseconds per frame ahead of their turn. A clip
 * that fails or is not ready in time is skipped, and any error in the intro itself goes straight to the menu.
 * {@code tools/trailer} renders this same screen to a video.
 */
public final class IntroScreen implements Screen {
    static final int W = 1280, H = 720, FPS = 60;
    public static final double T0 = IntroMusic.STUDIO_SECONDS, BAR = TrailerSong.BAR;
    static final double LOGO_SCALE = 2.2, LOGO_Y = 330;
    private static final boolean DEBUG = Boolean.getBoolean("intro.debug");

    private final App app;
    private final Content content;
    /** Video export: every clip is prepared before its turn, the clock is the frame count, no soundtrack. */
    private final boolean offline;
    private final IntroStage stage;
    /** Playing everything before the menu from a video, because the console is too slow for five battles a minute live. */
    private boolean filmed;
    private BufferedImage picture;
    private final List<Seg> segs = new ArrayList<>();
    private final List<Ev> events = new ArrayList<>();
    private final Random rnd = new Random(42);
    private final List<Bit> bits = new ArrayList<>();
    private final Map<String, BufferedImage> images = new HashMap<>();
    private final BufferedImage scratch = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
    private final BufferedImage prepScratch = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
    private BufferedImage menuImage;
    private MainMenuScreen menu;
    private double t, waited, flash, shake;
    private boolean audioClock, done;
    private int segIndex = -1, eventIndex;

    public IntroScreen(App app, boolean offline) {
        this.app = app;
        this.content = app.content;
        this.offline = offline;
        this.stage = new IntroStage(app);
        build();
        if (offline) return;
        filmed = Film.open("/intro_" + Lang.code() + ".h264");
        startMusic();
    }

    public double seconds() {
        return t;
    }

    public boolean finished() {
        return done;
    }

    /** Where the video ends and the menu comes in, live. */
    static double filmLength() {
        return bar(TrailerSong.TITLE_BAR + 2);
    }

    /** Where the intro ends (the menu is fully in): the soundtrack's last note has rung out. */
    public static double length() {
        return bar(TrailerSong.TITLE_BAR + 3.2);
    }

    static double bar(double b) {
        return T0 + b * BAR;
    }

    private void startMusic() {
        audioClock = Audio.playing();
        Audio.holdMusic(true);
        Thread th = new Thread(() -> {
            try {
                IntroMusic.play();
            } catch (Throwable ignored) {
                // the intro simply plays without music
            }
        }, "intro-music");
        th.setDaemon(true);
        th.start();
    }

    // ================================================================== timeline

    enum Kind { STUDIO, CARD, TRIO, HERO, CLIP, SILENCE, LOGO, LAND }

    static final class Seg {
        final Kind kind;
        final double start, end;
        String text, caption, chip;
        Color color;
        double scale = 1, z0 = 1, z1 = 1, fx = 640, fy = 360;
        String[] ids;
        Clip clip;
        boolean holdCaption; // the same caption as the clip before: no slide-in

        Seg(Kind kind, double start, double end) {
            this.kind = kind;
            this.start = start;
            this.end = end;
        }
    }

    record Ev(double t, Runnable run) {
    }

    private double cursor;

    private Seg add(Kind kind, double until) {
        Seg s = new Seg(kind, cursor, until);
        segs.add(s);
        cursor = until;
        return s;
    }

    private void card(double until, String text, Color c, double scale) {
        Seg s = add(Kind.CARD, until);
        s.text = text;
        s.color = c;
        s.scale = scale;
    }

    private void clip(double until, Clip c, String caption, boolean chip, double z0, double z1, double fx, double fy) {
        Seg s = add(Kind.CLIP, until);
        s.clip = c;
        s.caption = caption;
        s.chip = chip ? c.chip : null;
        s.z0 = z0;
        s.z1 = z1;
        s.fx = fx;
        s.fy = fy;
    }

    private void build() {
        add(Kind.STUDIO, T0);
        studioEvents();
        card(bar(1), "TWO CURSES.", Theme.TEXT, 1);
        card(bar(2), "ONE CASTLE.", Theme.GOLD, 1);
        String[][] trios = {{"warden", "pyra", "isolde"}, {"cog", "morrow", "jack"}, {"mortis", "sylva", "midas"}, {"nyx", "bram", "vex"}};
        for (int i = 0; i < trios.length; i++) add(Kind.TRIO, bar(2.5 + i * 0.5)).ids = trios[i];
        clip(bar(6), draft(), "DRAFT 1 OF 3 BLUEPRINTS AFTER EVERY FIGHT", false, 1.0, 1.05, 640, 300);
        // a lighter board, so the horde lives long enough to march down the road under fire
        clip(bar(8), epic("greenwood", "warden", 2, 1500, false), "TOWERS FALL AFTER EACH BATTLE  -  BLUEPRINTS LAST THE RUN", true, 1.12, 1.22, 340, 230);
        clip(bar(10), loadout(), "A RANDOM LOADOUT EVERY RUN  -  CHASE THE RARE CARDS", false, 1.0, 1.05, 640, 360);
        clip(bar(12), epic("frostmarch", "isolde", 2, 60000, true), "FREEZE THEM...  THEN SHATTER THEM", true, 1.04, 1.12, 400, 380);
        clip(bar(13.5), screenClip(1, "jack", "gambler", 8, new int[][]{{0, 884, 232}}), "GAMBLE YOUR GOLD  -  OR YOUR BLOOD", false, 1.0, 1.05, 640, 360);
        // a whole hand: sit down, hit, stand
        clip(bar(15.5), screenClip(2, "jack", "dealer_of_bones", 8, new int[][]{{0, 880, 256}, {84, 720, 558}, {132, 885, 558}}),
                "HIT OR STAND AT THE DEALER'S TABLE", false, 1.0, 1.0, 640, 360);
        card(bar(16), "HOLD THE LINE", Theme.ELITE, 0.9);
        String[][] drop = {{"foundry", "cog"}, {"ashen_wastes", "pyra"}, {"carnival", "jack"}, {"abyss", "nyx"},
                {"cathedral", "bram"}, {"spire", "tilda"}, {"pit", "mortis"}, {"heart", "morrow"}};
        for (int i = 0; i < drop.length; i++)
            clip(bar(17 + i), epic(drop[i][0], drop[i][1], 3, 60000, true), i == 1 ? "SYNERGIES LIGHT UP AS YOUR BUILD COMES TOGETHER" : null, true, 1.1, 1.17, 380, 380);
        // boss entrances (the game's own versus card), then a second phase
        clip(bar(25), bossEntrance("frostmarch", "isolde"), "MANY BOSSES  -  SECOND PHASES", true, 1.0, 1.05, 640, 360);
        clip(bar(26), bossStrike("abyss", "nyx"), null, true, 1.35, 1.55, 640, 360); // no banner: it would hide the boss
        segs.get(segs.size() - 1).holdCaption = true;
        clip(bar(27), bossForm(), "MANY BOSSES  -  SECOND PHASES", true, 1.0, 1.07, 640, 330);
        segs.get(segs.size() - 1).holdCaption = true;
        clip(bar(28), doorMap(), "BRANCHING MAPS  -  SECRET PATHS  -  FOUR ENDINGS", false, 1.0, 1.06, 640, 360);
        String[] more = {"ash", "tilda", "warden_alt", "pyra_alt", "cog_alt", "nyx_alt", "jack_alt", "midas_alt"};
        for (int i = 0; i < more.length; i++) add(Kind.HERO, bar(28.25 + i * 0.25)).ids = new String[]{more[i]};
        card(bar(30.25), "CURSED ONCE.", Theme.TEXT, 1);
        card(bar(30.5), "CURSED TWICE.", Theme.HP, 1.25);
        add(Kind.SILENCE, bar(TrailerSong.TITLE_BAR)).text = "CURSED TWICE.";
        add(Kind.LOGO, bar(TrailerSong.TITLE_BAR + 2));
        add(Kind.LAND, length());
    }

    // ================================================================== loop

    @Override
    public void update(double dt) {
        if (done) return;
        try {
            advanceClock(dt);
            if (t >= length()) {
                finish(true);
                return;
            }
            int now = segAt(t);
            while (segIndex < now) {
                segIndex++;
                enter(segs.get(segIndex));
            }
            while (eventIndex < events.size() && events.get(eventIndex).t <= t) events.get(eventIndex++).run.run();
            Seg s = segs.get(segIndex);
            if (!filmed) {
                if (s.clip != null && s.clip.ready && !s.clip.failed) s.clip.film();
                for (Seg old : segs) if (old.clip != null && old.end < t - 0.05) old.clip.dispose();
                prepare(s);
            }
            stepBits(dt);
            flash *= 0.72;
            shake *= 0.86;
            if ((s.kind == Kind.LOGO || s.kind == Kind.LAND) && rnd.nextDouble() < 0.6)
                bits.add(new Bit(rnd.nextInt(W), H + 6, (rnd.nextDouble() - 0.5) * 30, -40 - rnd.nextDouble() * 90, 4, rnd.nextBoolean() ? Theme.ELITE : Theme.HP, 2 + 2 * rnd.nextInt(2), false));
        } catch (Throwable e) {
            if (DEBUG) e.printStackTrace();
            finish(false);
        }
    }

    private void advanceClock(double dt) {
        if (!audioClock) {
            t += dt;
            return;
        }
        double a = Audio.trackSeconds();
        if (a <= 0) { // the soundtrack is still being rendered: wait for it a little, then go on without it
            waited += dt;
            if (waited > 1.5) audioClock = false;
            return;
        }
        t += dt;
        t += (a - 0.05 - t) * 0.1; // follow the sound card's clock, so cuts land on the beat
    }

    private int segAt(double time) {
        int i = Math.max(0, segIndex);
        while (i + 1 < segs.size() && segs.get(i).end <= time) i++;
        return i;
    }

    /** Prepares the next clips in order, within a small time budget (all of it when exporting a video). */
    private void prepare(Seg current) {
        long budget = current.kind == Kind.CLIP ? 4_000_000L : 9_000_000L, deadline = System.nanoTime() + budget;
        int ahead = 0;
        for (Seg s : segs) {
            if (s.clip == null || s.end <= t) continue;
            Clip c = s.clip;
            if (!c.ready && !c.failed) {
                boolean due = offline && s.start <= t + 1.0 / FPS;
                do c.prep(); while (!c.ready && !c.failed && (due || System.nanoTime() < deadline));
                if (!c.ready && !c.failed) return;
            }
            if (++ahead >= 4) return;
        }
    }

    private void enter(Seg s) {
        switch (s.kind) {
            case CARD -> {
                sfx(Sfx.EXPLOSION, 0.75, 0.25);
                shake = 12 * s.scale;
                flash = 0.7;
                bits.clear();
                for (int i = 0; i < 26; i++)
                    bits.add(new Bit(rnd.nextInt(W), H + 10, (rnd.nextDouble() - 0.5) * 40, -60 - rnd.nextDouble() * 140, 2.5, i % 2 == 0 ? s.color : Theme.ELITE, 4, false));
            }
            case TRIO -> {
                sfx(Sfx.CRIT, 0.8, 0.45);
                flash = 0.45;
                bits.clear();
            }
            case HERO -> {
                sfx(Sfx.BLINK, 1, 0.45);
                flash = 0.35;
            }
            case CLIP -> {
                flash = 0.45;
                bits.clear();
            }
            case SILENCE -> bits.clear();
            case LOGO -> {
                sfx(Sfx.BOSS_DEATH, 1, 0.4);
                flash = 1;
                shake = 16;
            }
            case LAND -> {
                sfx(Sfx.WAVE_CLEAR, 0.6, 0.5);
                menu = new MainMenuScreen(app);
                menu.enter();
                menuImage = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            }
            default -> { }
        }
    }

    private static void sfx(Sfx s, double pitch, double gain) {
        Audio.play(s, pitch, gain);
    }

    /** Ends the intro: on the menu already on screen (natural end), or the usual way (skip, error). */
    private void finish(boolean natural) {
        if (done) return;
        done = true;
        if (!offline) Audio.holdMusic(false);
        if (filmed) Film.close();
        for (Seg s : segs) if (s.clip != null) s.clip.dispose();
        stage.dispose();
        try {
            if (natural && menu != null) app.showNow(menu);
            else app.toMainMenu();
        } catch (Throwable e) {
            app.toMainMenu();
        }
    }

    @Override
    public void render(Graphics2D g, Ui ui, double frameDt) {
        if (done) {
            g.setColor(Theme.BG);
            g.fillRect(0, 0, W, H);
            return;
        }
        if (!offline && (app.input.keyPressed(KeyEvent.VK_SPACE) || app.input.keyPressed(KeyEvent.VK_ESCAPE)
                || app.input.keyPressed(KeyEvent.VK_ENTER) || app.input.clicked())) {
            app.input.clearKeys();
            app.input.consumeClick();
            finish(false);
            g.setColor(Theme.BG);
            g.fillRect(0, 0, W, H);
            return;
        }
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        AffineTransform base = g.getTransform();
        try {
            Seg s = segs.get(Math.max(0, segIndex));
            if (filmed && s.kind != Kind.LAND) {
                if (picture == null) picture = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                Film.show(t, ((DataBufferInt) picture.getRaster().getDataBuffer()).getData());
                g.drawImage(picture, 0, 0, null);
                skipHint(g, s);
                return;
            }
            double k = (t - s.start) * FPS;
            switch (s.kind) {
                case STUDIO -> studio(g);
                case CARD -> card(g, s, k);
                case TRIO -> trio(g, s, k);
                case HERO -> hero(g, s, k);
                case CLIP -> clipFrame(g, ui, s, frameDt);
                case SILENCE -> silence(g, s);
                case LOGO -> logo(g, k);
                case LAND -> land(g, ui, s, frameDt);
            }
            g.setTransform(base);
            if (flash > 0.01) {
                g.setColor(new Color(1f, 0.96f, 0.88f, (float) Math.min(1, flash)));
                g.fillRect(0, 0, W, H);
            }
            if (!offline) skipHint(g, s);
        } catch (Throwable e) {
            if (DEBUG) e.printStackTrace();
            g.setTransform(base);
            finish(false);
        } finally {
            g.setTransform(base);
            if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
        }
    }

    // ================================================================== studio card

    private static final String NAME = "LUCAS MELO";
    private static final double DROP = 0.5, LAND_AT = 0.95, NAME_AT = 1.55, BURST = NAME_AT + NAME.length() * 0.075 + 0.15, OUT = T0 - 0.8;

    private void studioEvents() {
        events.add(new Ev(LAND_AT, () -> {
            sfx(Sfx.BUILD, 0.55, 0.9);
            sfx(Sfx.SHOCKWAVE, 1, 0.5);
            shake = 10;
            for (int i = 0; i < 70; i++) {
                double ang = Math.PI + rnd.nextDouble() * Math.PI, sp = 150 + rnd.nextDouble() * 420;
                Color c = i % 3 == 0 ? Theme.GOLD : i % 3 == 1 ? Theme.INK.brighter().brighter() : Theme.BORDER_LIGHT;
                bits.add(new Bit(640 + Math.cos(ang) * 110, 350, Math.cos(ang) * sp, Math.sin(ang) * sp, 1.1 + rnd.nextDouble(), c, 4 + rnd.nextInt(2) * 2, true));
            }
        }));
        for (int i = 0; i < NAME.length(); i++) {
            if (NAME.charAt(i) == ' ') continue;
            double pitch = 1 + i * 0.03;
            events.add(new Ev(NAME_AT + i * 0.075, () -> sfx(Sfx.GAMBLE_TICK, pitch, 0.8)));
        }
        events.add(new Ev(BURST, () -> {
            sfx(Sfx.ITEM, 1, 0.8);
            for (int i = 0; i < 48; i++) {
                double ang = rnd.nextDouble() * Math.PI * 2, sp = 80 + rnd.nextDouble() * 300;
                bits.add(new Bit(640 + (rnd.nextDouble() - 0.5) * 300, 476, Math.cos(ang) * sp, Math.sin(ang) * sp, 0.7 + rnd.nextDouble() * 0.6, i % 2 == 0 ? Theme.GOLD : Theme.ELITE, 4, false));
            }
        }));
        events.add(new Ev(OUT, () -> sfx(Sfx.CARD, 0.6, 0.7)));
        events.add(new Ev(OUT + 0.1, () -> sfx(Sfx.CARD, 0.5, 0.6)));
        events.sort((a, b) -> Double.compare(a.t, b.t));
    }

    private void studio(Graphics2D g) {
        g.setColor(Theme.BG);
        g.fillRect(0, 0, W, H);
        vignette(g, 0.55);
        shakeTransform(g);
        if (t < LAND_AT && rnd.nextDouble() < 0.5) bits.add(new Bit(rnd.nextInt(W), -10, 0, 300 + rnd.nextInt(300), 1.2, Theme.INK.brighter(), 6, false));
        pixels(g, true);
        double ic = Math.min(1, Math.max(0, (t - DROP) / (LAND_AT - DROP)));
        if (t >= DROP) {
            double y = 230 - (1 - ic * ic) * 520;
            if (t > LAND_AT) y = 230 - Math.abs(Math.sin((t - LAND_AT) * 9)) * 14 * Math.exp(-(t - LAND_AT) * 5);
            g.drawImage(img("/sprites/icon/icon_256.png"), 640 - 128, (int) y - 128, 256, 256, null);
        }
        if (t > NAME_AT - 0.35) {
            double a = Math.min(1, (t - NAME_AT + 0.35) / 0.3);
            Draw.textCentered(g, "MADE BY", 640, 428, Theme.bold(22), Theme.alpha(Theme.TEXT_FAINT, a));
            int n = (int) Math.min(NAME.length(), Math.max(0, (t - NAME_AT) / 0.075 + 1));
            typed(g, NAME, n, 640, 476, Theme.title(56), Theme.GOLD);
        }
        if (t > BURST && rnd.nextDouble() < 0.25)
            bits.add(new Bit(200 + rnd.nextInt(880), 90 + rnd.nextInt(520), 0, -20, 0.6, Theme.GOLD, 2 + 2 * rnd.nextInt(2), false));
        if (t > 1.0) {
            g.setColor(Theme.alpha(Theme.BORDER, 0.5));
            g.fillRect(0, 676, W, 4);
            String[] walkers = {"warden", "pyra", "isolde", "cog", "jack", "morrow", "nyx", "midas", "sylva", "bram"};
            for (int i = 0; i < walkers.length; i++) {
                double x = (t - 1.0) * 150 - 80 - i * 104;
                if (x < -100 || x > W + 100) continue;
                int f = (int) (t * 8 + i) % 4;
                int y = 612 - (int) (Math.abs(Math.sin(t * 8 + i)) * 4);
                g.drawImage(img("/sprites/heroes/" + walkers[i] + ".png"), (int) x, y, (int) x + 64, y + 64, f * 32, 0, f * 32 + 32, 32, null);
            }
        }
        pixels(g, false);
        drawBits(g);
        if (t > OUT) dissolve(g, (t - OUT) / 0.75);
    }

    private void typed(Graphics2D g, String s, int n, double cx, double cy, Font f, Color c) {
        var fm = g.getFontMetrics(f);
        String part = s.substring(0, n);
        double x = cx - fm.stringWidth(s) / 2.0, y = cy + (fm.getAscent() - fm.getDescent()) / 2.0;
        g.setFont(f);
        g.setColor(Theme.INK);
        g.drawString(part, (float) x + 3, (float) y + 3);
        g.setColor(c);
        g.drawString(part, (float) x, (float) y);
        if (n < s.length() && ((int) (t * 10)) % 2 == 0) {
            int w = fm.stringWidth(part);
            g.fillRect((int) (x + w + 4), (int) (y - fm.getAscent() * 0.8), 6, (int) (fm.getAscent() * 0.8));
        }
    }

    private static final int[][] BAYER = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

    private static void dissolve(Graphics2D g, double k) {
        int cell = 16;
        g.setColor(Color.BLACK);
        for (int y = 0; y < H; y += cell) for (int x = 0; x < W; x += cell) {
            double th = BAYER[(y / cell) % 4][(x / cell) % 4] / 16.0;
            double grow = Math.min(1, Math.max(0, (k * 1.3 - th * 0.8 - (1 - (double) y / H) * 0.3) * 3));
            if (grow > 0) {
                int s = (int) Math.ceil(cell * grow);
                g.fillRect(x + (cell - s) / 2, y + (cell - s) / 2, s, s);
            }
        }
    }

    // ================================================================== cards and heroes

    private void card(Graphics2D g, Seg s, double k) {
        g.setColor(Theme.INK);
        g.fillRect(0, 0, W, H);
        g.setColor(Theme.alpha(s.color, 0.10));
        for (int i = 0; i < 8; i++) {
            int x = (int) ((i * 220 - k * 3) % 1760) - 240;
            g.fillPolygon(new int[]{x, x + 90, x + 90 + 300, x + 300}, new int[]{H, H, 0, 0}, 4);
        }
        vignette(g, 0.7);
        AffineTransform base = g.getTransform();
        shakeTransform(g);
        double sc = s.scale * (1 + 0.9 * Math.exp(-k / 3.0)) * (1 + k * 0.0012);
        g.translate(640, 360);
        g.scale(sc, sc);
        Draw.shadowText(g, s.text, 0, 0, Theme.title(72), s.color);
        g.setTransform(base);
        drawBits(g);
    }

    private void trio(Graphics2D g, Seg s, double k) {
        g.setColor(Theme.INK);
        g.fillRect(0, 0, W, H);
        int w = W / s.ids.length;
        for (int i = 0; i < s.ids.length; i++) {
            double e = easeBack(Math.min(1, Math.max(0, (k - i * 2) / 8.0)));
            int dy = (int) ((1 - e) * (i % 2 == 0 ? -H : H));
            heroPanel(g, content.character(s.ids[i]), i * w, dy, w, k, 5, true);
        }
    }

    private void hero(Graphics2D g, Seg s, double k) {
        double e = easeBack(Math.min(1, k / 6.0));
        g.setColor(Theme.INK);
        g.fillRect(0, 0, W, H);
        heroPanel(g, content.character(s.ids[0]), (int) ((1 - e) * 300), 0, W, k, 7, false);
    }

    static double easeBack(double k) {
        double c = 1.6;
        return 1 + (c + 1) * Math.pow(k - 1, 3) + c * Math.pow(k - 1, 2);
    }

    /** A hero card: backdrop in the hero's colour, portrait at a whole-pixel scale, starter towers, name and title. */
    private void heroPanel(Graphics2D g, CharacterDef c, int x, int dy, int w, double k, int scale, boolean slanted) {
        Color col = new Color(c.color());
        int skew = slanted ? 40 : 0;
        java.awt.Shape clip = g.getClip();
        g.clip(new java.awt.Polygon(new int[]{x + skew, x + w + skew, x + w - skew, x - skew}, new int[]{dy, dy, dy + H, dy + H}, 4));
        g.setColor(Theme.shade(col, 0.28));
        g.fillRect(x - skew, dy, w + 2 * skew, H);
        g.setColor(Theme.alpha(Theme.shade(col, 0.18), 0.9));
        for (int yy = 0; yy < H; yy += 16) for (int xx = x - skew; xx < x + w + skew; xx += 16)
            if (((xx / 16) + (yy / 16)) % 2 == 0) g.fillRect(xx, dy + yy, 16, 16);
        g.setColor(Theme.alpha(col, 0.22));
        for (int i = 0; i < 9; i++) {
            int lx = x - skew + (i * 97 + i * i * 13) % (w + 2 * skew), ly = (int) (H - ((k * 22 + i * 157) % (H + 300)));
            g.fillRect(lx, dy + ly, 6 + (i % 2) * 4, 120 + (i % 3) * 60);
        }
        g.setPaint(new java.awt.GradientPaint(0, dy + H * 0.55f, new Color(0, 0, 0, 0), 0, dy + H, new Color(0, 0, 0, 200)));
        g.fillRect(x - skew, dy, w + 2 * skew, H);
        int size = 64 * scale, cx = slanted ? x + w / 2 : x + 330, py = dy + (slanted ? 92 : 70);
        pixels(g, true);
        g.setColor(Theme.alpha(Color.BLACK, 0.4));
        g.fillOval(cx - size / 2 + 30, py + size - 26, size - 60, 30);
        g.drawImage(img("/sprites/heroes/" + c.id() + "_portrait.png"), cx - size / 2, py, size, size, null);
        List<String> towers = c.starterTowers();
        for (int i = 0; i < Math.min(2, towers.size()); i++) {
            BufferedImage tw = img("/sprites/towers/" + towers.get(i) + ".png");
            if (tw == null) continue;
            int ts = slanted ? 2 : 3, ww = 32 * ts, hh = 40 * ts;
            int tx = slanted ? cx + (i == 0 ? -size / 2 - 10 : size / 2 + 10 - ww) : x + 720 + i * (ww + 24);
            int ty = slanted ? py + size - hh + 10 : 470;
            g.drawImage(tw, tx, ty, tx + ww, ty + hh, 0, 0, 32, 40, null);
        }
        pixels(g, false);
        if (slanted) {
            Draw.shadowText(g, c.name().toUpperCase(), cx, dy + 560, Theme.title(48), Theme.TEXT);
            Draw.textCentered(g, c.title(), cx, dy + 608, Theme.bold(22), col.brighter());
        } else {
            Draw.text(g, c.name().toUpperCase(), x + 720, 300, Theme.title(72), Theme.TEXT);
            Draw.text(g, c.title(), x + 724, 380, Theme.bold(28), col.brighter());
        }
        g.setClip(clip);
        if (slanted) {
            g.setColor(Theme.INK);
            g.setStroke(Draw.stroke(8));
            g.drawLine(x + skew, dy, x - skew, dy + H);
        }
    }

    private void silence(Graphics2D g, Seg s) {
        double k = (t - s.start) / (s.end - s.start);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, W, H);
        g.translate(640, 360);
        g.scale(1.25 + k * 0.08, 1.25 + k * 0.08);
        Draw.shadowText(g, s.text, 0, 0, Theme.title(72), Theme.alpha(Theme.HP, Math.max(0, 0.85 * (1 - k))));
    }

    // ================================================================== title and landing

    private void logo(Graphics2D g, double k) {
        g.setColor(Theme.INK);
        g.fillRect(0, 0, W, H);
        vignette(g, 0.8);
        AffineTransform base = g.getTransform();
        shakeTransform(g);
        drawLogo(g, LOGO_SCALE * (1 + 1.4 * Math.exp(-k / 3.0)), LOGO_Y, 1);
        g.setTransform(base);
        double a = Math.min(1, Math.max(0, (k - 30) / 20));
        Draw.textCentered(g, "a roguelike tower defense", 640, 430, Theme.bold(28), Theme.alpha(Theme.TEXT_DIM, a));
        drawBits(g);
    }

    private void land(Graphics2D g, Ui ui, Seg s, double frameDt) {
        double blend = 1.3, k = Math.min(1, (t - s.start) / blend), e1 = smooth(k / 0.55), e = smooth((k - 0.45) / 0.55);
        Graphics2D mg = menuImage.createGraphics();
        mg.setRenderingHints(g.getRenderingHints());
        try {
            menu.render(mg, ui, frameDt);
        } finally {
            mg.dispose();
        }
        if (k >= 1) {
            g.drawImage(menuImage, 0, 0, null);
            return;
        }
        g.setColor(Theme.INK);
        g.fillRect(0, 0, W, H);
        vignette(g, 0.8);
        drawBits(g);
        Composite was = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) e));
        g.drawImage(menuImage, 0, 0, null);
        g.setComposite(was);
        drawLogo(g, LOGO_SCALE + (1 - LOGO_SCALE) * e1, LOGO_Y + (124 - LOGO_Y) * e1, 1 - e);
        Draw.textCentered(g, "a roguelike tower defense", 640, 430 + (172 - 430) * e1, Theme.bold(28), Theme.alpha(Theme.TEXT_DIM, 1 - e1));
    }

    private static void drawLogo(Graphics2D g, double s, double y, double alpha) {
        AffineTransform base = g.getTransform();
        Composite was = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, alpha))));
        g.translate(640, y);
        g.scale(s, s);
        Draw.shadowText(g, "TWICE CURSED", 0, 0, Theme.title(72), Theme.GOLD);
        g.setTransform(base);
        g.setComposite(was);
    }

    static double smooth(double k) {
        k = Math.min(1, Math.max(0, k));
        return k * k * (3 - 2 * k);
    }

    // ================================================================== clips

    private void clipFrame(Graphics2D g, Ui ui, Seg s, double frameDt) {
        Clip c = s.clip;
        if (c.ready && !c.failed) {
            Graphics2D cg = scratch.createGraphics();
            cg.setRenderingHints(g.getRenderingHints());
            try {
                c.shot.render(cg, frameDt);
            } catch (Throwable e) {
                c.failed = true;
            } finally {
                cg.dispose();
            }
        }
        double k = Math.min(1, Math.max(0, (t - s.start) / (s.end - s.start))), z = s.z0 + (s.z1 - s.z0) * k;
        double fx = Double.isNaN(c.fx) ? s.fx : c.fx, fy = Double.isNaN(c.fy) ? s.fy : c.fy;
        AffineTransform base = g.getTransform();
        if (!Double.isNaN(c.fx)) { // a subject picked by the clip: bring it to the middle, without leaving the picture
            double hw = W / 2.0 / z, hh = H / 2.0 / z;
            g.translate(W / 2.0, H / 2.0);
            g.scale(z, z);
            g.translate(-Math.max(hw, Math.min(W - hw, fx)), -Math.max(hh, Math.min(H - hh, fy)));
        } else {
            g.translate(fx, fy);
            g.scale(z, z);
            g.translate(-fx, -fy);
        }
        g.drawImage(scratch, 0, 0, null);
        g.setTransform(base);
        caption(g, s, s.holdCaption ? 1000 : (t - s.start) * FPS);
    }

    /** Caption banner (top) and biome chip (bottom left), styled like the game's panels. */
    private static void caption(Graphics2D g, Seg s, double k) {
        if (s.caption != null) {
            Font f = Theme.title(32);
            String text = Lang.t(s.caption);
            int tw = g.getFontMetrics(f).stringWidth(text) + 64, th = 60;
            double e = easeBack(Math.min(1, k / 7.0));
            int x = (int) (640 - tw / 2.0 - (1 - e) * 900), y = 74;
            g.setColor(Theme.alpha(Theme.INK, 0.88));
            g.fillRect(x, y, tw, th);
            g.setColor(Theme.alpha(Theme.PANEL_LIGHT, 0.9));
            g.fillRect(x, y, tw, 4);
            g.setColor(Theme.GOLD);
            g.setStroke(Draw.stroke(2));
            g.drawRect(x, y, tw, th);
            Draw.textCentered(g, text, x + tw / 2.0, y + th / 2.0 + 1, f, Theme.GOLD);
        }
        if (s.chip != null) {
            Font f = Theme.title(24);
            String text = Lang.t(s.chip).toUpperCase();
            int tw = g.getFontMetrics(f).stringWidth(text) + 36;
            double e = Math.min(1, k / 5.0);
            int x = (int) (22 - (1 - e) * 400), y = H - 96;
            g.setColor(Theme.alpha(Theme.INK, 0.85));
            g.fillRect(x, y, tw, 40);
            g.setColor(Theme.ELITE);
            g.fillRect(x, y, 5, 40);
            Draw.textLeftMid(g, text, x + 20, y + 20, f, Theme.TEXT);
        }
    }

    /** One filmed scene: made, warmed up off screen, then played live while its segment is shown. */
    abstract class Clip {
        IntroStage.Shot shot;
        Battle battle;
        AutoPlayer bot;
        String chip;
        int sub = 1, warmTicks, warmed, filmed;
        double fx = Double.NaN, fy = Double.NaN; // camera focus chosen by the clip itself (screen pixels)
        boolean ready, failed;

        abstract void make() throws Exception;

        /** One step of preparation; true when the clip is ready to film. */
        boolean warm() {
            if (warmed >= warmTicks) return true;
            warmTick(warmed++);
            return false;
        }

        void warmTick(int i) {
            shot.tick(bot);
        }

        /** One frame of filming. */
        void film() {
            try {
                filmFrame(filmed++);
            } catch (Throwable e) {
                failed = true;
            }
        }

        void filmFrame(int frame) {
            for (int i = 0; i < sub; i++) shot.tick(bot);
        }

        /** Lets another enemy in, where the clip has a crowd. */
        void horde() {
        }

        long spent;

        final void prep() {
            long t0 = System.nanoTime();
            try {
                if (shot == null) {
                    make();
                    shot.show(prepScratch);
                } else if (warm()) {
                    ready = true;
                }
            } catch (Throwable e) {
                failed = true;
                dispose();
                if (DEBUG) e.printStackTrace();
            }
            spent += System.nanoTime() - t0;
            if (DEBUG && (ready || failed)) System.out.printf("intro clip %s: %s, %.0f ms of preparation%n", chip, failed ? "FAILED" : "ready", spent / 1e6);
        }

        void dispose() {
            if (shot == null && battle == null) return;
            shot = null;
            battle = null;
            bot = null;
            if (!failed && !ready) failed = true;
        }

        Battle battleOf() {
            return ((BattleScreen) shot.screen()).battle();
        }
    }

    private static void dev(Battle b, String action, String arg, int amount) {
        b.submit(new BattleCommand.Dev(action, arg, amount));
    }

    /** Nine blueprints, relics and powers, like a run several fights in. */
    private void gifts(RunController run, int act) {
        RunState s = run.state();
        int i = 0;
        for (var tw : content.towers()) if (i++ % 3 == 0 && s.blueprints.size() < 9) run.gainTower(tw.id());
        i = 0;
        for (var r : content.relics()) if (i++ % 5 == 0 && s.relics.size() < 14) run.gainRelic(r.id());
        for (var w : content.powers()) if (s.powers.size() < run.powerSlots()) run.gainPower(w.id());
        s.act = Math.min(act, content.actCount());
        s.gold = 330;
    }

    /** A battle in any biome: {@code strong} = nine upgraded blueprints and gifts, otherwise the starter kit. */
    private IntroStage.Shot battle(String biome, int act, String hero, EncounterKind kind, boolean strong, int difficulty) throws Exception {
        return battle(biome, act, hero, kind, strong, strong, difficulty);
    }

    private IntroStage.Shot battle(String biome, int act, String hero, EncounterKind kind, boolean strong, boolean upgrade, int difficulty) throws Exception {
        IntroStage.Shot shot = stage.shot(4242 + Math.abs(biome.hashCode() % 997), difficulty, hero);
        RunController run = shot.run();
        run.acceptLoadout();
        run.chooseEvent(0);
        run.continueEvent();
        if (strong) gifts(run, act);
        DevTools.jump(run, act, biome);
        if (upgrade) DevTools.upgradeAll(run);
        run.state().battleKind = kind;
        run.state().phase = RunPhase.BATTLE;
        return shot;
    }

    /** A crowded board on a late-game budget: the bot builds and upgrades everywhere while a horde streams in. */
    Clip epic(String biome, String hero, int speed, int mana, boolean upgrade) {
        ActDef def = content.biome(biome);
        Clip c = new Clip() {
            final List<WavePlan.Spawn> pool = new ArrayList<>();
            int spawned;

            @Override
            void make() throws Exception {
                int act = Math.min(4, def.act());
                shot = battle(biome, act, hero, act >= 3 ? EncounterKind.ELITE : EncounterKind.NORMAL, upgrade, upgrade, 2);
            }

            @Override
            void warmTick(int i) {
                if (i == 0) {
                    battle = battleOf();
                    bot = new AutoPlayer(battle);
                    battle.addMana(mana);
                    dev(battle, "invulnerable", "", 0);
                    for (var w : battle.waves()) for (var sp : w.spawns()) if (!content.enemy(sp.enemyId()).boss()) pool.add(sp);
                }
                // skip ahead to the last wave (tougher enemies), then let a horde stream in
                if (i % 3 == 2 && battle.wavesStarted() < battle.totalWaves() - 1) dev(battle, "clear", "", 0);
                if (i > (upgrade ? 90 : 120)) horde();
                shot.tick(bot);
            }

            @Override
            void horde() {
                if (pool.isEmpty() || spawned++ % 2 != 0) return;
                var sp = pool.get(Math.floorMod(spawned * 7 + spawned / 3, pool.size()));
                dev(battle, "spawn", sp.enemyId(), sp.lane());
            }

            @Override
            void filmFrame(int frame) {
                for (int i = 0; i < sub; i++) {
                    horde();
                    shot.tick(bot);
                }
            }
        };
        c.chip = def.name();
        c.sub = speed;
        c.warmTicks = 240;
        return c;
    }

    /** The blueprint draft after a normal fight, the cursor weighing the three cards. */
    private Clip draft() {
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = stage.shot(5151, 0, "warden");
                RunController run = shot.run();
                run.acceptLoadout();
                run.chooseEvent(0);
                run.continueEvent();
                run.state().battleKind = EncounterKind.NORMAL;
                run.state().phase = RunPhase.BATTLE;
                run.finishBattle(new BattleResult(true, 41, 90, 2, 5400, 0, false, 5, 9000, new Stats()));
            }

            @Override
            void filmFrame(int frame) {
                double p = Math.min(1, frame / (2 * BAR * FPS));
                shot.mouse((int) (420 + p * 460), 300 + (int) (Math.sin(p * 6) * 20), false);
                shot.tick(null);
            }
        };
        c.warmTicks = 2;
        return c;
    }

    /** A run event, with clicks {film frame, x, y} played on its buttons (the cursor rests on the first one before). */
    private Clip screenClip(int act, String hero, String event, int warm, int[][] clicks) {
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = stage.shot(12345 + act, 0, hero);
                RunController run = shot.run();
                run.acceptLoadout();
                RunState s = run.state();
                s.eventId = content.event(event).id();
                s.eventLog.clear();
                s.eventResolved = false;
                s.gold = 120;
            }

            @Override
            void warmTick(int i) {
                shot.mouse(clicks[0][1], clicks[0][2], false);
                shot.tick(null);
            }

            @Override
            void filmFrame(int frame) {
                for (int[] k : clicks) if (k[0] == frame) shot.mouse(k[1], k[2], true);
                shot.tick(null);
            }
        };
        c.warmTicks = warm;
        return c;
    }

    /** The Summoning, with a legendary tower on the first card so the reveal goes off on camera. */
    private Clip loadout() {
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = stage.shot(12346, 0, "pyra");
                var cards = shot.run().state().loadout;
                String best = null;
                for (var tw : content.towers()) {
                    var r = tw.rarity().lootTier();
                    if (r == io.github.lucasstml.towerrogue.content.Rarity.LEGENDARY) {
                        best = tw.id();
                        break;
                    }
                    if (best == null && r == io.github.lucasstml.towerrogue.content.Rarity.EPIC) best = tw.id();
                }
                if (best == null) return;
                for (var card : cards) {
                    if (card.kind != io.github.lucasstml.towerrogue.run.LoadoutCard.Kind.TOWER) continue;
                    String id = best;
                    if (cards.stream().anyMatch(o -> id.equals(o.id))) break;
                    card.id = best;
                    card.rarity = content.tower(best).rarity().lootTier();
                    break;
                }
            }
        };
        c.warmTicks = 140;
        return c;
    }

    /** For StressTest: the boss battle of an area, with everything built and nothing lost. */
    Clip bossBattle(ActDef def, int boss, String hero) {
        return new Clip() {
            @Override
            void make() throws Exception {
                int act = Math.min(4, def.act());
                shot = battle(def.id(), act, hero, EncounterKind.BOSS, true, true, 2);
                shot.run().state().stats.set("dev.boss." + act, boss + 1);
            }

            @Override
            boolean warm() {
                battle = battleOf();
                bot = new AutoPlayer(battle);
                battle.addMana(60000);
                battle.mods().bossFormChance = 1;
                dev(battle, "invulnerable", "", 0);
                return true;
            }

            /** Skips to the last wave, where the boss comes. */
            @Override
            void horde() {
                if (battle.wavesStarted() < battle.totalWaves()) dev(battle, "clear", "", 0);
            }

            @Override
            void filmFrame(int percent) {
                for (Enemy e : battle.enemies()) if (e.alive && e.def.boss()) dev(battle, "enemyHp", String.valueOf(e.id), percent);
            }
        };
    }

    /** A boss walks in: the game's own versus card slams down. */
    private Clip bossEntrance(String biome, String hero) {
        ActDef def = content.biome(biome);
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = battle(biome, Math.min(4, def.act()), hero, EncounterKind.NORMAL, true, false, 1);
            }

            @Override
            void warmTick(int i) {
                if (i == 0) {
                    battle = battleOf();
                    bot = new AutoPlayer(battle);
                    battle.addMana(8000);
                    dev(battle, "invulnerable", "", 0);
                }
                shot.tick(bot);
            }

            @Override
            void filmFrame(int frame) {
                if (frame == 0) dev(battle, "spawn", def.bosses().get(0), 0);
                shot.tick(bot);
            }
        };
        c.chip = def.name();
        c.warmTicks = 150;
        return c;
    }

    /**
     * A boss on the map knocking out towers (its "disableTowers" strike). A first, hidden run finds the tick of the
     * strike; the filmed run replays the same battle (same seed, same commands) and starts just before it.
     */
    private Clip bossStrike(String biome, String hero) {
        ActDef def = content.biome(biome);
        String boss = def.bosses().get(0);
        Clip c = new Clip() {
            Battle probe;
            AutoPlayer probeBot;
            int probeTicks, strikeAt = -1, firstStrike = -1;

            IntroStage.Shot make(int unused) throws Exception {
                return battle(biome, Math.min(4, def.act()), hero, EncounterKind.NORMAL, true, false, 1);
            }

            @Override
            void make() throws Exception {
                shot = make(0);
            }

            void step(IntroStage.Shot s, Battle b, AutoPlayer bt, int i) {
                if (i == 0) {
                    b.addMana(6000);
                    dev(b, "invulnerable", "", 0);
                }
                if (i == 30) dev(b, "spawn", boss, 0);
                s.tick(bt);
            }

            @Override
            boolean warm() {
                try {
                    if (strikeAt < 0) { // the hidden run, on the first shot
                        if (probe == null) {
                            probe = battleOf();
                            probeBot = new AutoPlayer(probe);
                        }
                        step(shot, probe, probeBot, probeTicks++);
                        // the first strike that knocks out several towers at once (deeper in, among the towers)
                        int hit = 0;
                        for (var tw : probe.towers()) if (tw.disabled() > 0) hit++;
                        if (hit > 0 && firstStrike < 0) firstStrike = probeTicks;
                        if (hit >= 3) strikeAt = probeTicks;
                        if (strikeAt < 0 && probeTicks > 40 * FPS) {
                            if (firstStrike < 0) throw new IllegalStateException("no strike");
                            strikeAt = firstStrike;
                        }
                        if (strikeAt >= 0) { // now the filmed run, from the start
                            probe = null;
                            probeBot = null;
                            shot = make(1);
                            shot.show(prepScratch);
                            battle = battleOf();
                            bot = new AutoPlayer(battle);
                        }
                        return false;
                    }
                    if (warmed < strikeAt - 20) {
                        step(shot, battle, bot, warmed++);
                        return false;
                    }
                    for (Enemy e : battle.enemies()) if (e.alive && e.boss()) { // frame the boss (board at 12, 64)
                        fx = 12 + e.x * TILE;
                        fy = 64 + e.y * TILE;
                    }
                    return true;
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            void filmFrame(int frame) {
                step(shot, battle, bot, warmed++);
            }
        };
        c.chip = def.name();
        return c;
    }

    private static final int TILE = Battlefield.TILE;

    /** The Ringmaster falls and comes back as The Big Top, mid-clip. */
    private Clip bossForm() {
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = battle("carnival", 3, "nyx", EncounterKind.NORMAL, true, 1);
            }

            @Override
            void warmTick(int i) {
                if (i == 0) {
                    battle = battleOf();
                    bot = new AutoPlayer(battle);
                    battle.addMana(60000);
                    battle.mods().bossFormChance = 1;
                    dev(battle, "invulnerable", "", 0);
                }
                if (i == 20) dev(battle, "spawn", "ringmaster", 0);
                shot.tick(bot);
            }

            @Override
            void filmFrame(int frame) {
                if (frame == 4) {
                    for (Enemy e : battle.enemies())
                        if (e.alive && e.def.id().equals("ringmaster")) dev(battle, "enemyHp", String.valueOf(e.id), 0);
                }
                shot.tick(bot);
            }
        };
        c.chip = content.biome("carnival").name();
        c.warmTicks = 200;
        return c;
    }

    /** The act map with the gatekeeper and the locked door: the hidden routes to the other endings. */
    private Clip doorMap() {
        Clip c = new Clip() {
            @Override
            void make() throws Exception {
                shot = stage.shot(12348, 0, "warden");
                RunController run = shot.run();
                run.acceptLoadout();
                run.chooseEvent(0);
                run.continueEvent();
                gifts(run, 3);
                RunState s = run.state();
                s.pathUnlocks.addAll(content.paths().unlocks());
                s.keys.add(io.github.lucasstml.towerrogue.run.Paths.GATE_HALF);
                s.finalAct = s.act;
                for (RunMap.Node n : run.map().nodes()) {
                    if (n.type.name().equals("ELITE") && s.gatekeeperNode < 0) s.gatekeeperNode = n.id;
                    if (n.type.name().equals("EVENT") && s.lockedDoorNode < 0) s.lockedDoorNode = n.id;
                }
            }
        };
        c.warmTicks = 18;
        return c;
    }

    // ================================================================== shared drawing

    private void skipHint(Graphics2D g, Seg s) {
        double a = (s.kind == Kind.LAND ? 1 - smooth((t - s.start) / 0.9) : 1) * Math.min(1, t / 0.8) * (0.8 + 0.2 * Math.sin(t * 3));
        if (a <= 0.01) return;
        Font key = Theme.bold(14), body = Theme.font(14);
        String k = "A", rest = Lang.t("to skip");
        int kw = g.getFontMetrics(key).stringWidth(k) + 18, bw = g.getFontMetrics(body).stringWidth(rest);
        int x = W - 24 - bw - 10 - kw, y = H - 46;
        g.setColor(Theme.alpha(Theme.PANEL, 0.9 * a));
        g.fillRect(x, y, kw, 26);
        g.setColor(Theme.alpha(Theme.PANEL_LIGHT, a));
        g.fillRect(x, y, kw, 3);
        g.setColor(Theme.alpha(Theme.BORDER_LIGHT, a));
        g.setStroke(Draw.stroke(2));
        g.drawRect(x, y, kw, 26);
        Draw.textCentered(g, k, x + kw / 2.0, y + 13, key, Theme.alpha(Theme.TEXT, a));
        Draw.textLeftMid(g, rest, x + kw + 10, y + 13, body, Theme.alpha(Theme.TEXT_DIM, a));
    }

    private static final Map<Integer, BufferedImage> VIGNETTES = new HashMap<>();

    private static void vignette(Graphics2D g, double strength) {
        g.drawImage(VIGNETTES.computeIfAbsent((int) (255 * strength), alpha -> {
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
            Graphics2D v = img.createGraphics();
            v.setPaint(new java.awt.RadialGradientPaint(640, 360, 760, new float[]{0.45f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, alpha)}));
            v.fillRect(0, 0, W, H);
            v.dispose();
            return img;
        }), 0, 0, null);
    }

    private void shakeTransform(Graphics2D g) {
        if (shake > 0.3) g.translate((rnd.nextDouble() - 0.5) * shake * 2, (rnd.nextDouble() - 0.5) * shake * 2);
    }

    private static void pixels(Graphics2D g, boolean on) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, on ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }

    private BufferedImage img(String path) {
        return images.computeIfAbsent(path, p -> {
            try (var in = IntroScreen.class.getResourceAsStream(p)) {
                return in == null ? null : ImageIO.read(in);
            } catch (Exception e) {
                return null;
            }
        });
    }

    /** Pixel bits: ink drops, sparks, embers. */
    static final class Bit {
        double x, y, vx, vy, life;
        final double max;
        final Color c;
        final int size;
        final boolean gravity;

        Bit(double x, double y, double vx, double vy, double life, Color c, int size, boolean gravity) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.life = life;
            this.max = life;
            this.c = c;
            this.size = size;
            this.gravity = gravity;
        }
    }

    private void stepBits(double dt) {
        for (var it = bits.iterator(); it.hasNext(); ) {
            Bit b = it.next();
            b.life -= dt;
            if (b.life <= 0 || b.y > H + 40) {
                it.remove();
                continue;
            }
            if (b.gravity) b.vy += 900 * dt;
            b.x += b.vx * dt;
            b.y += b.vy * dt;
        }
    }

    private void drawBits(Graphics2D g) {
        for (Bit b : bits) {
            g.setColor(Theme.alpha(b.c, Math.min(1, b.life / b.max * 1.5)));
            g.fillRect((int) b.x / 2 * 2, (int) b.y / 2 * 2, b.size, b.size);
        }
    }
}
