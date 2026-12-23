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
        ArtLoader.start(content);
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
        if (app.quitRequested()) installUpdate(app, screen);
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

    /**
     * The end of an update: installs it and then waits for the player to close the game. Starting the new version from
     * here left the console with a black screen, and it crashed when the game was opened again.
     */
    private static void installUpdate(App app, BufferedImage screen) {
        // Everything is drawn before the files go away
        BufferedImage done = message("Update installed", "Press HOME, close the game with X and open it again.");
        BufferedImage failed = message("The update was not installed", "Nothing was changed. Close the game with X and open it again.");
        Graphics2D g = screen.createGraphics();
        message(g, "Installing the update...", "Do not close the game.");
        Console.show(screen.data, WIDTH, HEIGHT);
        BufferedImage result = app.updater.install() ? done : failed;
        float[] state = new float[Console.STATE];
        while (Console.poll(state) >= 0) Console.show(result.data, WIDTH, HEIGHT);
    }

    private static BufferedImage message(String title, String line) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        message(image.createGraphics(), title, line);
        return image;
    }

    private static void message(Graphics2D g, String title, String line) {
        applyHints(g);
        g.setColor(new Color(0x10131C));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        Draw.shadowText(g, title, 640, 330, Theme.title(36), Theme.GOLD);
        Draw.textCentered(g, line, 640, 390, Theme.bold(20), Theme.TEXT);
    }
}
