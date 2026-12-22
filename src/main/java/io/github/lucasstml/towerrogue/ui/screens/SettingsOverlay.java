package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Lang;
import io.github.lucasstml.towerrogue.ui.Settings;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.update.Updater;
import io.github.lucasstml.towerrogue.update.Version;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.List;

/** Settings dialog, opened with {@link App#openSettings()} above any screen. */
public final class SettingsOverlay {
    private static final double X = 330, W = 620, Y = 12, H = 696, ROW = 36;

    private boolean open;
    private final StringBuilder password = new StringBuilder();
    private boolean passwordFocus;
    private double shakeUntil = -1;
    private String typed = "";
    private boolean enter;

    public void open() {
        open = true;
    }

    /** Text typed and Enter pressed this frame; the dialog owns the keyboard while open. */
    public void keys(String typed, boolean enter) {
        this.typed = typed;
        this.enter = enter;
    }

    public boolean isOpen() {
        return open;
    }

    public void render(Graphics2D g, Ui ui, App app, boolean closeKey) {
        Settings s = app.settings;
        g.setColor(new Color(5, 6, 10, 200));
        g.fillRect(0, 0, 1280, 720);
        Draw.panel(g, X, Y, W, H);
        Draw.shadowText(g, "Settings", 640, Y + 36, Theme.title(30), Theme.GOLD);

        double y = Y + 62;
        s.language = language(g, ui, y, s.language);
        Lang.use(s.language);
        s.font = font(g, ui, y += ROW, s.font);
        Theme.useFont(s.font);
        s.music = slider(g, ui, y += ROW, "Music", "M silences everything", s.music);
        double before = s.sounds;
        s.sounds = slider(g, ui, y += ROW, "Sound effects", "Battle, menus and jingles", s.sounds);
        if (s.sounds != before) {
            Audio.volumes(s.music, s.sounds);
            Audio.play(Sfx.COIN);
        }
        s.muteInBackground = toggle(g, ui, y += ROW, "Mute in background", "Silence while the HOME menu is open", s.muteInBackground);
        s.damageNumbers = toggle(g, ui, y += ROW, "Damage numbers", "Floating numbers on hits", s.damageNumbers);
        s.shake = slider(g, ui, y += ROW, "Screen shake", "Camera kick on big hits", s.shake);
        s.particles = slider(g, ui, y += ROW, "Particles", "Lower this if battles stutter", s.particles);
        s.defaultSpeed = speed(g, ui, y += ROW, s.defaultSpeed, app.fastSpeed(), app.content.balance().fastSpeedWins);
        s.autoWaves = toggle(g, ui, y += ROW, "Auto-start waves", "Call the next wave by itself", s.autoWaves);
        s.pauseOnFocusLoss = toggle(g, ui, y += ROW, "Pause in background", "Pause while the HOME menu is open", s.pauseOnFocusLoss);
        s.fullscreen = toggle(g, ui, y += ROW, "Start in fullscreen", "The Switch always shows the whole screen", s.fullscreen);
        s.intro = intro(g, ui, y += ROW, app, s.intro);
        s.checkUpdates = updates(g, ui, y += ROW, app.updater, s.checkUpdates);
        importSave(g, ui, y += ROW, app);
        developer(g, ui, y + ROW, app);

        if (ui.button("Done", 640 - 90, Y + H - 57, 180, 42, true, Ui.Style.PRIMARY) || closeKey) {
            open = false;
            passwordFocus = false;
            password.setLength(0);
            app.textInputActive = false;
            app.settingsChanged();
        }
    }

    private static void label(Graphics2D g, double y, String name, String hint) {
        Draw.fillRound(g, X + 26, y, W - 52, ROW - 5, 8, new Color(0, 0, 0, 60));
        Draw.text(g, name, X + 42, y + 16, Theme.bold(16), Theme.TEXT);
        Draw.text(g, hint, X + 42, y + 30, Theme.font(12), Theme.TEXT_FAINT);
    }

    private String importNote = "Bring progress from your computer over the SD card";
    private boolean importOk;

    /** Picks a folder (old game folder, a copied .towerrogue or a backup) and imports the save found in it. */
    private void importSave(Graphics2D g, Ui ui, double y, App app) {
        Draw.fillRound(g, X + 26, y, W - 52, ROW - 5, 8, new Color(0, 0, 0, 60));
        Draw.text(g, "Import save into profile " + app.saves.slot(), X + 42, y + 16, Theme.bold(16), Theme.TEXT);
        Draw.text(g, Draw.ellipsize(g, importNote, Theme.font(12), W - 230), X + 42, y + 30, Theme.font(12), importOk ? Theme.GOOD : Theme.TEXT_FAINT);
        if (ui.hover(X + 26, y, W - 200, ROW - 5)) ui.tooltip("Import save", List.of(importNote));
        if (!ui.button("Import", X + W - 174, y + 3, 130, 30, true, Ui.Style.GHOST)) return;
        java.nio.file.Path chosen = chooseFolder();
        if (chosen == null) return;
        var r = io.github.lucasstml.towerrogue.save.SaveImport.run(app.content, chosen, app.saves.slotDirectory(), app.saves.directory());
        importOk = r.ok();
        importNote = r.message();
        if (r.ok()) app.replaceProfile(app.saves.loadProfile());
    }

    /** There is no folder dialog on the console: saves to import go into one fixed folder on the SD card. */
    private java.nio.file.Path chooseFolder() {
        java.nio.file.Path in = java.nio.file.Path.of(System.getProperty("user.home"), "import");
        if (java.nio.file.Files.isDirectory(in)) return in;
        importOk = false;
        try {
            java.nio.file.Files.createDirectories(in);
            importNote = "Copy your .towerrogue folder into switch/TwiceCursed/import on the SD card, then try again";
        } catch (java.io.IOException e) {
            importNote = "The import folder could not be created";
        }
        return null;
    }

    /** "Play intro at start" on or off, and a button to watch it now (closes the dialog). */
    private boolean intro(Graphics2D g, Ui ui, double y, App app, boolean on) {
        boolean next = toggle(g, ui, y, "Play intro at start", "A skips it at any time", on);
        boolean fromMenu = app.screenShown() instanceof MainMenuScreen; // never in the middle of a run
        if (ui.button("Watch", X + W - 254, y + 4, 100, 32, fromMenu, Ui.Style.GHOST)) {
            open = false;
            app.settings.intro = next;
            app.settingsChanged();
            app.playIntro();
        }
        return next;
    }

    private static boolean toggle(Graphics2D g, Ui ui, double y, String name, String hint, boolean on) {
        label(g, y, name, hint);
        return ui.button(on ? "On" : "Off", X + W - 144, y + 4, 100, 32, true, on ? Ui.Style.PRIMARY : Ui.Style.GHOST) != on;
    }

    /** Ten steps, set by clicking, dragging or the mouse wheel. */
    private static double slider(Graphics2D g, Ui ui, double y, String name, String hint, double v) {
        label(g, y, name, hint);
        double x = X + W - 294, w = 180, cy = y + 20;
        int cells = 10, filled = (int) Math.round(v * cells);
        if (ui.hover(x - 8, y + 4, w + 16, 38)) {
            if (ui.in.leftDown) filled = (int) Math.round((ui.in.mx - x) / w * cells);
            else filled -= ui.in.wheel;
            filled = Math.max(0, Math.min(cells, filled));
        }
        for (int i = 0; i < cells; i++) {
            g.setColor(i < filled ? Theme.GOLD : Theme.BORDER);
            g.fillRect((int) (x + i * w / cells), (int) cy - 9, (int) (w / cells) - 3, 18);
        }
        Draw.textRight(g, filled == 0 ? "Off" : filled * 10 + "%", X + W - 44, cy + 6, Theme.bold(15), Theme.TEXT);
        return filled / (double) cells;
    }

    private static boolean updates(Graphics2D g, Ui ui, double y, Updater updater, boolean on) {
        Updater.Status u = updater.status();
        String hint = switch (u.state()) {
            case CHECKING -> "Looking...";
            case CURRENT -> "Version " + Version.current().label() + " is the newest";
            case AVAILABLE, WORKING, READY -> u.text() != null && u.state() == Updater.State.AVAILABLE ? u.text() : "There is something new: see the main menu";
            case IDLE -> "When the game starts; nothing installs by itself";
            case OFF, UNKNOWN -> u.text();
        };
        label(g, y, "Check for updates", "");
        double room = W - 52 - 16 - 244;
        Draw.text(g, Draw.ellipsize(g, hint, Theme.font(12), room), X + 42, y + 33, Theme.font(12), Theme.TEXT_FAINT);
        if (ui.hover(X + 26, y, room, ROW - 5) && Draw.width(g, hint, Theme.font(12)) > room) ui.tooltip("Check for updates", List.of(hint));
        boolean idle = switch (u.state()) {
            case OFF, CHECKING, WORKING, READY -> false;
            case IDLE, CURRENT, UNKNOWN, AVAILABLE -> true;
        };
        if (ui.button("Check now", X + W - 266, y + 4, 116, 32, idle, Ui.Style.GHOST)) updater.checkNow();
        return ui.button(on ? "On" : "Off", X + W - 144, y + 4, 100, 32, true, on ? Ui.Style.PRIMARY : Ui.Style.GHOST) != on;
    }

    /** Password row; a wrong password shakes the field, the right one stays unlocked in settings.json. */
    private void developer(Graphics2D g, Ui ui, double y, App app) {
        Settings s = app.settings;
        if (s.dev) {
            label(g, y, "Developer", "Unlocked: the DEV tab opens the dev panel");
            if (ui.button("Lock", X + W - 144, y + 4, 100, 32, true, Ui.Style.GHOST)) {
                s.dev = false;
                app.settingsChanged();
            }
            return;
        }
        label(g, y, "Developer", "Owner's password");
        double shake = ui.time() < shakeUntil ? Math.sin(ui.time() * 70) * 7 * (shakeUntil - ui.time()) / 0.6 : 0;
        double fx = X + W - 316 + shake, fy = y + 4, fw = 160, fh = 32;
        if (ui.clicked(fx, fy, fw, fh)) passwordFocus = true;
        else if (ui.in.clicked() && !ui.hover(X + W - 150, fy, 106, fh)) passwordFocus = false;
        if (passwordFocus) {
            ui.field("", "Password", 40);
            for (char c : typed.toCharArray()) {
                if (c == '\b') {
                    if (!password.isEmpty()) password.setLength(password.length() - 1);
                } else if (c >= 32 && c < 127 && password.length() < 40) {
                    password.append(c);
                }
            }
        }
        app.textInputActive = passwordFocus;
        boolean wrong = ui.time() < shakeUntil;
        Draw.fillRound(g, fx, fy, fw, fh, 6, new Color(0x150D12));
        Draw.strokeRound(g, fx, fy, fw, fh, 6, wrong ? Theme.BAD : passwordFocus ? Theme.GOLD : Theme.BORDER_LIGHT, 2);
        String shown = password.isEmpty() ? (passwordFocus ? "" : "Password") : "*".repeat(password.length());
        Draw.textLeftMid(g, shown, fx + 10, fy + fh / 2, Theme.font(15), password.isEmpty() ? Theme.TEXT_FAINT : Theme.TEXT);
        if (passwordFocus && (int) (ui.time() * 2) % 2 == 0) {
            double cx = fx + 12 + (password.isEmpty() ? 0 : Draw.width(g, shown, Theme.font(15)));
            Draw.line(g, cx, fy + 8, cx, fy + fh - 8, Theme.GOLD, 2);
        }
        if (ui.button("Unlock", X + W - 144, y + 4, 100, 32, !password.isEmpty(), Ui.Style.PRIMARY) || (passwordFocus && enter && !password.isEmpty())) {
            if (s.unlockDev(password.toString())) {
                Audio.play(Sfx.ACHIEVEMENT);
                passwordFocus = false;
                app.textInputActive = false;
                app.settingsChanged();
            } else {
                Audio.play(Sfx.ERROR);
                shakeUntil = ui.time() + 0.6;
            }
            password.setLength(0);
        }
    }

    private static String language(Graphics2D g, Ui ui, double y, String code) {
        label(g, y, "Language", "Idioma do jogo");
        for (int i = 0; i < Lang.CODES.size(); i++) {
            double x = X + W - 44 - (Lang.CODES.size() - i) * 112 + 6;
            boolean on = Lang.CODES.get(i).equals(code);
            if (ui.button(Lang.NAMES.get(i), x, y + 4, 106, 32, true, on ? Ui.Style.PRIMARY : Ui.Style.GHOST)) code = Lang.CODES.get(i);
        }
        return code;
    }

    /** Text font: arrows step through the choices, the name is written in that font. */
    private static int font(Graphics2D g, Ui ui, double y, int v) {
        label(g, y, "Text font", Theme.FONT_NOTES.get(v));
        double right = X + W - 44, bx = right - 268;
        if (ui.button("<", bx, y + 4, 32, 28, true, Ui.Style.GHOST)) v = (v + Theme.FONT_NAMES.size() - 1) % Theme.FONT_NAMES.size();
        if (ui.button(">", right - 32, y + 4, 32, 28, true, Ui.Style.GHOST)) v = (v + 1) % Theme.FONT_NAMES.size();
        Draw.textCentered(g, Theme.FONT_NAMES.get(v), (bx + 32 + right - 32) / 2, y + 18, Theme.bold(14), Theme.GOLD);
        return v;
    }

    private static int speed(Graphics2D g, Ui ui, double y, int v, boolean fast, int wins) {
        label(g, y, "Battle speed", fast ? "Speed each battle starts with" : "Speed each battle starts with. 5x opens after " + wins + " wins");
        List<Integer> all = Settings.speeds(fast);
        v = Settings.allowedSpeed(v, fast);
        for (int i = 0; i < all.size(); i++) {
            double x = X + W - 44 - (all.size() - i) * 56 + 6;
            if (ui.button(all.get(i) + "x", x, y + 4, 50, 32, true, all.get(i) == v ? Ui.Style.PRIMARY : Ui.Style.GHOST)) v = all.get(i);
        }
        return v;
    }
}
