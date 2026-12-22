package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.tools.AutoPlayer;

import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/**
 * Throwaway game state for the intro's clips (ui/screens/IntroScreen). Every clip is a separate {@link App}
 * whose saves live in a temporary folder, so nothing the clips do (runs, profile, achievements, mastery XP)
 * reaches the player's saves. The player's language, font and skins, which an App sets globally when it is
 * created, are put back right after. The folder is deleted when the intro ends.
 */
public final class IntroStage {
    private final App main;
    private Path home;

    public IntroStage(App main) {
        this.main = main;
    }

    /** A fresh throwaway game with a new run already started. */
    public Shot shot(long seed, int difficulty, String hero) throws IOException {
        if (home == null) home = Files.createTempDirectory("towerrogue-intro");
        String old = System.getProperty("towerrogue.home");
        Input input = new Input();
        App app;
        try {
            System.setProperty("towerrogue.home", home.toString());
            app = new App(main.content, input);
        } finally {
            if (old == null) System.clearProperty("towerrogue.home");
            else System.setProperty("towerrogue.home", old);
            Lang.use(main.settings.language);
            Theme.useFont(main.settings.font);
            Art.useSkins(main.profile.skins);
        }
        app.settings.autoWaves = true;
        app.profile.unlocked.add(hero); // the throwaway profile only: lets the clip use any hero
        app.newRun(seed, difficulty, hero);
        return new Shot(app, input);
    }

    /** Deletes the temporary folder (in the background; failures are ignored). */
    public void dispose() {
        Path dir = home;
        home = null;
        if (dir == null) return;
        Thread t = new Thread(() -> {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException | RuntimeException ignored) {
                // a leftover temp folder is harmless
            }
        }, "intro-cleanup");
        t.setDaemon(true);
        t.start();
    }

    /** One throwaway game: its own input, screens and run. */
    public static final class Shot {
        public final App app;
        public final Input input;
        private final java.awt.Component source = new java.awt.Canvas();

        public Shot(App app, Input input) {
            this.app = app;
            this.input = input;
        }

        public RunController run() {
            return app.run();
        }

        public Screen screen() {
            return app.currentScreen();
        }

        /** Shows the screen of the run's phase and finishes the cross-fade at once. */
        public void show(BufferedImage scratch) {
            app.showRunPhase();
            Graphics2D g = scratch.createGraphics();
            GameApp.applyHints(g);
            try {
                app.renderClip(g, 1);
                app.renderClip(g, 1);
            } finally {
                g.dispose();
            }
        }

        /** One fixed step (1/60 s) of the game, with the bot playing when there is one. */
        public void tick(AutoPlayer bot) {
            if (bot != null) bot.think();
            input.poll(1, 0, 0);
            app.update(1 / 60.0);
        }

        public void render(Graphics2D g, double frameDt) {
            app.renderClip(g, frameDt);
        }

        public void mouse(int x, int y, boolean click) {
            input.mouseMoved(new MouseEvent(source, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false, 0));
            if (!click) return;
            input.mousePressed(new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
            input.mouseReleased(new MouseEvent(source, MouseEvent.MOUSE_RELEASED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
        }
    }
}
