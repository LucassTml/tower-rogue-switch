package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.meta.Profile;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Input;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.update.Updater;
import io.github.lucasstml.towerrogue.update.Version;

import java.awt.Graphics2D;
import java.util.List;
import java.awt.event.KeyEvent;

/** Title screen over a small animated siege. */
public final class MainMenuScreen implements Screen {
    private static final double W = 380, X = 640 - W / 2;

    private static final String SWITCH = "Switch ver.";
    private static final java.awt.Color RED = new java.awt.Color(0xFF4A4A);

    private final App app;
    private MenuBackdrop backdrop;
    private RunState saved;
    private ProfileSlots slots;
    private final PatchNotes notes = new PatchNotes();
    private double time;

    public MainMenuScreen(App app) {
        this.app = app;
    }

    @Override
    public void enter() {
        saved = app.saves.hasRun() ? app.saves.loadRun() : null;
        backdrop = new MenuBackdrop(app);
        slots = new ProfileSlots(app, () -> saved = app.saves.hasRun() ? app.saves.loadRun() : null);
    }

    @Override
    public void update(double dt) {
        time += dt;
        if (backdrop != null) backdrop.update(dt);
    }

    @Override
    public void render(Graphics2D g, Ui ui, double frameDt) {
        app.textInputActive = false;
        Widgets.background(g, time, Theme.GOLD);
        if (backdrop != null) {
            backdrop.interact(ui.in, modal() || overUpdate(ui.in));
            backdrop.render(g);
        }

        boolean modal = slots.modal() || notes.isOpen();
        ui.setBlocked(modal);
        slots.render(g, ui);
        Draw.shadowText(g, "TWICE CURSED", 640, 124, Theme.title(72), Theme.GOLD);
        Draw.textCentered(g, "a roguelike tower defense", 640, 172, Theme.font(20), Theme.TEXT_DIM);

        double y = 200;
        boolean enter = !modal && ui.in.keyPressed(KeyEvent.VK_ENTER);
        if (saved != null) {
            String hero = app.content.hasCharacter(saved.character) ? app.content.character(saved.character).name() : "your hero";
            boolean go = ui.button("Continue as " + hero, X, y, W, 62, true, Ui.Style.PRIMARY, Theme.bold(19));
            if (app.content.hasCharacter(saved.character)) Pix.hero(g, app.content.character(saved.character), X + 40, y + 28, 48, time, false);
            y += 70;
            Draw.textCentered(g, "Act " + saved.act + "  ·  " + saved.hp + "/" + saved.maxHp + " HP  ·  " + saved.gold + " gold"
                    + (saved.difficulty > 0 ? "  ·  " + DifficultyBar.name(app, saved.difficulty) : ""), 640, y + 4, Theme.font(14), Theme.TEXT_DIM);
            y += 18;
            if ((go || enter) && !app.continueRun()) saved = null;
        }
        if (ui.button("New run", X, y, W, 54, true, saved == null ? Ui.Style.PRIMARY : Ui.Style.NORMAL, Theme.bold(19)) || (enter && saved == null)) {
            app.toCharacterSelect();
        }
        y += 66;

        int earned = 0, total = app.content.achievements().size();
        for (var a : app.content.achievements()) if (app.profile.achievements.contains(a.id())) earned++;
        if (entry(g, ui, 0, y, "Collection", "book")) app.toCollection();
        if (entry(g, ui, 1, y, "Achievements " + earned + "/" + total, "trophy")) app.toAchievements();
        if (entry(g, ui, 0, y + 50, "Sanctum", "essence")) app.toSanctum();
        if (entry(g, ui, 1, y + 50, "Match history", "scroll")) app.toHistory();
        if (entry(g, ui, 0, y + 100, "Settings", "gear")) app.openSettings();
        if (entry(g, ui, 1, y + 100, "How to play [-]", "question")) app.toggleHelp();
        if (app.settings.dev && entry(g, ui, 0, y + 150, "Dev: custom profile", "gear", true)) app.toDevProfile();

        Profile p = app.profile;
        Icons.essence(g, 34, 30, 22);
        Draw.textLeftMid(g, MetaUi.exact(p.essence), 52, 31, Theme.bold(16), MetaUi.ESSENCE);
        if (p.runs > 0) {
            Draw.text(g, p.runs + (p.runs == 1 ? " run, " : " runs, ") + p.wins + (p.wins == 1 ? " win" : " wins"), 24, 66, Theme.font(13), Theme.TEXT_DIM);
            Draw.text(g, "Best: " + p.bestFloor + " floors", 24, 86, Theme.font(13), Theme.TEXT_DIM);
            int open = Math.min(p.maxDifficulty, app.content.balance().maxDifficulty());
            if (open > 0) Draw.text(g, "Hardest open: " + DifficultyBar.name(app, open), 24, 106, Theme.font(13), DifficultyBar.color(open));
        }
        String ver = "Alpha v" + Version.current().label();
        double aw = Draw.width(g, ver, Theme.bold(14)), dash = Draw.width(g, " - ", Theme.bold(14)), vw = aw + dash + Draw.width(g, SWITCH, Theme.bold(14));
        boolean verHot = !modal && ui.hover(1268 - vw - 6, 690, vw + 12, 26);
        Draw.textRight(g, ver, 1268, 708, Theme.bold(14), verHot ? Theme.GOLD : Theme.TEXT_DIM);
        Draw.textRight(g, " - ", 1268 - aw, 708, Theme.bold(14), Theme.TEXT_DIM);
        Draw.textRight(g, SWITCH, 1268 - aw - dash, 708, Theme.bold(14), RED);
        if (verHot) {
            Draw.line(g, 1268 - vw, 712, 1268, 712, Theme.GOLD, 1);
            ui.tooltip("Patch notes", List.of("What changed in this version and the ones before."));
            if (ui.in.clicked()) {
                ui.in.consumeClick();
                notes.open();
            }
        }
        update(g, ui);
        ui.setBlocked(false);
        slots.renderDialog(g, ui);
        notes.render(g, ui);
    }

    private boolean modal() {
        return slots.modal() || notes.isOpen();
    }

    /** The update button lies over the castle, which would otherwise take the click. */
    private boolean overUpdate(Input in) {
        Updater.State s = app.updater.status().state();
        return (s == Updater.State.AVAILABLE || s == Updater.State.READY) && in.mx >= 968 && in.mx < 1268 && in.my >= 590 && in.my < 630;
    }

    /** The new version, if there is one. Nothing is fetched or installed without a click here. */
    private void update(Graphics2D g, Ui ui) {
        Updater.Status u = app.updater.status();
        double w = 300, x = 1268 - w, y = 590;
        String line = u.text();
        switch (u.state()) {
            case AVAILABLE -> {
                if (ui.button(u.page() ? "Open the download page" : u.title(), x, y, w, 40, true, Ui.Style.PRIMARY)) {
                    if (u.page()) app.updater.openPage();
                    else app.updater.update();
                }
                if (line == null) line = "Your saves stay, and are backed up first.";
            }
            case WORKING -> {
                double share = u.progress() >= 0 ? u.progress() : 0.5 - 0.5 * Math.cos(time * 2);
                Draw.bar(g, x, y + 12, w, 18, share, Theme.GOLD, Theme.BORDER);
                if (u.progress() >= 0) line = line + "  ·  " + (int) (u.progress() * 100) + "%";
            }
            case READY -> {
                if (ui.button("Restart to finish the update", x, y, w, 40, true, Ui.Style.PRIMARY)) {
                    app.saveProfile();
                    if (app.updater.restart()) app.quit();
                }
                if (line == null) line = "Or play on: it is installed when you close the game.";
            }
            case IDLE, CURRENT -> {
                if (line != null) Draw.textRight(g, line, 1268, 688, Theme.font(13), Theme.TEXT_FAINT);
                return;
            }
            case OFF, CHECKING, UNKNOWN -> {
                return;
            }
        }
        if (line == null) return;
        y += 58;
        for (String part : Draw.wrap(g, line, Theme.font(13), w)) {
            Draw.textRight(g, part, 1268, y, Theme.font(13), Theme.TEXT_DIM);
            y += 18;
        }
    }

    private static boolean entry(Graphics2D g, Ui ui, int column, double y, String label, String icon) {
        return entry(g, ui, column, y, label, icon, false);
    }

    /** @param centered one button alone on its row */
    private static boolean entry(Graphics2D g, Ui ui, int column, double y, String label, String icon, boolean centered) {
        double w = 218, x = centered ? 640 - w / 2 : 640 - w - 5 + column * (w + 10);
        boolean hit = ui.button("    " + label, x, y, w, 42, true, Ui.Style.GHOST, Theme.bold(15));
        Icons.sprite(g, icon, x + 24, y + 19, 24);
        return hit;
    }
}
