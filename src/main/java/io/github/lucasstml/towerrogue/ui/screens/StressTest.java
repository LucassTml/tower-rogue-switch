package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Film;
import io.github.lucasstml.towerrogue.ui.GameApp;
import io.github.lucasstml.towerrogue.ui.Input;
import io.github.lucasstml.towerrogue.ui.IntroStage;
import io.github.lucasstml.towerrogue.ui.Lang;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Locale;

/**
 * How long a frame takes where it matters: crowded late battles at triple speed, and the intro. Only for a
 * developer's machine: {@code --stress battles} or {@code --stress intro}.
 */
public final class StressTest {
    private static final String[][] SCENES = {{"foundry", "cog"}, {"ashen_wastes", "pyra"}, {"abyss", "nyx"}, {"cathedral", "bram"},
            {"spire", "tilda"}, {"pit", "mortis"}, {"heart", "morrow"}, {"carnival", "jack"}};

    private StressTest() {
    }

    public static int run(Content content, String what, int frames) {
        if (what.equals("film")) return playFilm();
        if (what.equals("music")) {
            io.github.lucasstml.towerrogue.audio.SoundFile.measure();
            return 0;
        }
        Input input = new Input();
        App app = new App(content, input);
        BufferedImage screen = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        IntroScreen intro = new IntroScreen(app, true);
        if (what.equals("intro")) {
            intro(app, input, intro, screen);
            return 0;
        }
        if (what.startsWith("boss")) return bosses(content, intro, screen, frames, Integer.parseInt(what.substring(4)));
        for (String[] s : SCENES) {
            if (!what.equals("battles") && !what.equals(s[0])) continue;
            IntroScreen.Clip c = intro.epic(s[0], s[1], 3, 60000, true);
            while (!c.ready && !c.failed) c.prep();
            double[] logic = new double[frames], drawing = new double[frames];
            int enemies = 0, shots = 0;
            for (int i = 0; i < frames && !c.failed; i++) {
                c.bot.think();
                for (int k = 0; k < c.sub; k++) c.horde();
                long a = System.nanoTime();
                for (int k = 0; k < c.sub; k++) c.shot.tick(null);
                long b = System.nanoTime();
                Graphics2D g = screen.createGraphics();
                GameApp.applyHints(g);
                c.shot.render(g, 1 / 60.0);
                long e = System.nanoTime();
                logic[i] = (b - a) / 1e6;
                drawing[i] = (e - b) / 1e6;
                enemies += c.battle.enemies().size();
                shots += c.battle.projectiles().size();
            }
            System.out.println(String.format(Locale.ROOT, "%-13s %s  towers %d enemies %d shots %d  logic %s  drawing %s", s[0], c.failed ? "FAILED" : "ok",
                    c.failed ? 0 : c.battle.towers().size(), enemies / frames, shots / frames, line(logic), line(drawing)));
            c.dispose();
        }
        return 0;
    }

    /** Every boss of one area, drawn from its entrance through all its phases to the reward screen: {@code --stress boss0}. */
    private static int bosses(Content content, IntroScreen intro, BufferedImage screen, int frames, int area) {
        String[] heroes = {"cog", "pyra", "nyx", "bram", "tilda", "mortis", "morrow", "jack"};
        if (area >= content.acts().size()) {
            System.out.println("no such area");
            return 0;
        }
        var act = content.acts().get(area);
        int bad = 0;
        for (int k = 0; k < act.bosses().size(); k++) {
            IntroScreen.Clip c = intro.bossBattle(act, k, heroes[(area * 3 + k) % heroes.length]);
            while (!c.ready && !c.failed) c.prep();
            int seen = 0, most = 0, hurt = 0, after = 0;
            Throwable problem = null;
            try {
                for (int i = 0; i < frames && !c.failed && after < 90; i++) {
                    if (i % 90 == 89) c.horde();
                    boolean boss = false;
                    for (var e : c.battle.enemies()) boss |= e.alive && e.def.boss();
                    if (boss && ++seen % 100 == 0) c.filmFrame(Math.max(0, 85 - 15 * hurt++ % 90));
                    if (c.battle.state() == io.github.lucasstml.towerrogue.battle.Battle.State.WON) after++;
                    most = Math.max(most, c.battle.enemies().size());
                    for (int n = 0; n < 3; n++) c.shot.tick(after == 0 ? c.bot : null);
                    Graphics2D g = screen.createGraphics();
                    GameApp.applyHints(g);
                    c.shot.render(g, 1 / 60.0);
                    g.dispose();
                }
            } catch (Throwable t) {
                problem = t;
            }
            boolean ok = !c.failed && problem == null;
            if (!ok) bad++;
            System.out.println(act.id() + " " + act.bosses().get(k) + (ok ? " ok" : " FAILED") + " boss seen " + seen + " pictures, most enemies " + most
                    + ", " + (c.battle == null ? "no battle" : c.battle.state()) + ", then " + c.shot.screen().getClass().getSimpleName());
            if (problem != null) problem.printStackTrace();
            c.dispose();
        }
        return bad;
    }

    private static void intro(App app, Input input, IntroScreen intro, BufferedImage screen) {
        app.showNow(intro);
        IntroStage.Shot shot = new IntroStage.Shot(app, input);
        double[] all = new double[4000];
        int n = 0;
        while (!intro.finished() && n < all.length) {
            long a = System.nanoTime();
            shot.tick(null);
            Graphics2D g = screen.createGraphics();
            GameApp.applyHints(g);
            shot.render(g, 1 / 60.0);
            all[n++] = (System.nanoTime() - a) / 1e6;
        }
        for (int i = 0; i + 120 <= n; i += 120) System.out.println(String.format(Locale.ROOT, "intro %2d s  %s", i / 60, line(Arrays.copyOfRange(all, i, i + 120))));
    }

    private static String line(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        double sum = 0;
        for (double d : s) sum += d;
        return String.format(Locale.ROOT, "avg %.2f p95 %.2f worst %.2f", sum / s.length, s[s.length * 95 / 100], s[s.length - 1]);
    }

    private static int playFilm() {
        if (!Film.open("/intro_en.h264")) return 1;
        int[] picture = new int[1280 * 720];
        double[] ms = new double[(int) (IntroScreen.filmLength() * Film.FPS)];
        for (int i = 0; i < ms.length; i++) {
            long a = System.nanoTime();
            if (!Film.show((i + 0.5) / Film.FPS, picture)) return 2;
            ms[i] = (System.nanoTime() - a) / 1e6;
            if (i % 300 == 299 && System.getenv("FILM_OUT") != null) Film.save(System.getenv("FILM_OUT"), picture);
        }
        Film.close();
        System.out.println("film  " + ms.length + " pictures  " + line(ms));
        return 0;
    }

    /** Writes the intro as raw pictures, for switch/intro.sh to compress. */
    public static int film(Content content, String language, String file) {
        Input input = new Input();
        App app = new App(content, input);
        app.settings.language = language;
        Lang.use(language);
        BufferedImage screen = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        IntroScreen intro = new IntroScreen(app, true);
        int each = IntroScreen.FPS / Film.FPS, frames = (int) Math.ceil(IntroScreen.filmLength() * IntroScreen.FPS);
        app.showNow(intro);
        for (int i = 0; i < frames + each; i++) {
            input.poll(1, 0, 0);
            app.update(1.0 / IntroScreen.FPS);
            if (i % each != 0 || intro.seconds() >= IntroScreen.filmLength()) continue;
            Graphics2D g = screen.createGraphics();
            GameApp.applyHints(g);
            app.renderFrame(g, 1.0 / Film.FPS);
            g.dispose();
            Film.save(file, ((java.awt.image.DataBufferInt) screen.getRaster().getDataBuffer()).getData());
        }
        return intro.finished() ? 1 : 0;
    }
}
