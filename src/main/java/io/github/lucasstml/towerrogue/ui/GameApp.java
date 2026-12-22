package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.content.Content;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Screen + game loop on the Switch. Logic always advances in 1/60 s steps, one for each picture the screen shows, and
 * everything is drawn at 1280×720, the size of the built-in screen; on a television the console enlarges it.
 */
public final class GameApp {
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 720;
    private static final double DT = 1.0 / 60.0;

    private static boolean breather;

    private GameApp() {
    }

    /** Runs until the player quits. */
    public static void launch(Content content) {
        if (!Console.open(WIDTH, HEIGHT)) throw new IllegalStateException("The screen could not be opened");
        Input input = new Input();
        App app = new App(content, input);
        app.applyVolumes();
        app.updater.start(app.settings.checkUpdates);
        Audio.start();
        if (app.settings.intro) app.playIntro();
        Pad pad = new Pad(input, app);
        BufferedImage screen = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        long last = System.nanoTime();
        double behind = 0, time = 0;
        Screen shown = null;
        while (!app.quitRequested()) {
            long now = System.nanoTime();
            // The clock wavers around the screen's steady 60 pictures a second. Following it exactly would give some
            // pictures no step and others two, which looks like stutter, so only a picture really missed is made up for.
            behind = Math.min(6, behind + (now - last) / 1e9 / DT);
            last = now;
            int steps = Math.abs(behind - 1) < 0.75 ? 1 : (int) Math.round(behind);
            behind -= steps;
            if (steps == 1) behind *= 0.95;
            double frameTime = steps * DT;
            time += frameTime;
            if (!pad.poll(frameTime)) break;
            input.poll(1, 0, 0);
            Graphics2D g = screen.createGraphics();
            try {
                for (int i = 0; i < steps; i++) app.update(DT);
                if (!app.inBattle()) { // the battle covers everything itself
                    g.setColor(Color.BLACK);
                    g.fillRect(0, 0, WIDTH, HEIGHT);
                }
                applyHints(g);
                app.renderFrame(g, frameTime);
            } catch (Throwable t) {
                app.crashed(t);
                behind = 0;
            }
            Graphics2D top = screen.createGraphics();
            pad.draw(top, time);
            Console.show(screen.data, WIDTH, HEIGHT);
            if (app.currentScreen() != shown) {
                shown = app.currentScreen();
                Console.tidy();
            } else if (breather) Console.breathe();
            breather = false;
        }
        app.shutdown();
        Audio.stop();
        app.updater.finish();
        Console.close();
        System.exit(0);
    }

    /** A wave just ended: a good moment to clean up memory, rather than in the middle of the next one. */
    public static void breather() {
        breather = true;
    }

    public static void applyHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }

    /** For the updater, which lives in another package. */
    public static void releaseFiles() {
        Console.releaseFiles();
    }

    public static void relaunch(String path) {
        Console.relaunch(path);
    }
}
