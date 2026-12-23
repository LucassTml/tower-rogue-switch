package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.ui.debug.DevPanel;

import io.github.lucasstml.towerrogue.run.RunPhase;
import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.content.AchievementDef;
import io.github.lucasstml.towerrogue.meta.Achievements;
import io.github.lucasstml.towerrogue.ui.screens.AchievementPopups;
import io.github.lucasstml.towerrogue.ui.screens.AchievementsScreen;
import io.github.lucasstml.towerrogue.ui.screens.CharacterSelectScreen;
import io.github.lucasstml.towerrogue.ui.screens.CollectionScreen;
import io.github.lucasstml.towerrogue.ui.screens.LoadoutScreen;
import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.meta.MetaProgression;
import io.github.lucasstml.towerrogue.meta.Profile;
import io.github.lucasstml.towerrogue.meta.TowerMastery;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.save.SaveManager;
import io.github.lucasstml.towerrogue.ui.screens.BattleScreen;
import io.github.lucasstml.towerrogue.ui.screens.EventScreen;
import io.github.lucasstml.towerrogue.ui.screens.HelpOverlay;
import io.github.lucasstml.towerrogue.ui.screens.MainMenuScreen;
import io.github.lucasstml.towerrogue.ui.screens.RestScreen;
import io.github.lucasstml.towerrogue.ui.screens.RewardScreen;
import io.github.lucasstml.towerrogue.ui.screens.RunEndScreen;
import io.github.lucasstml.towerrogue.ui.screens.RunMapScreen;
import io.github.lucasstml.towerrogue.ui.screens.SanctumScreen;
import io.github.lucasstml.towerrogue.ui.screens.SettingsOverlay;
import io.github.lucasstml.towerrogue.ui.screens.ShopScreen;
import io.github.lucasstml.towerrogue.update.Updater;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.awt.event.KeyEvent;

/**
 * Application context and navigation. Owns the long-lived services (content, saves,
 * profile) and the current run, and decides which screen shows each {@link
 * io.github.lucasstml.towerrogue.run.RunPhase}. Screens receive this object instead of
 * reaching for globals.
 */
public final class App {
    public final Content content;
    public final SaveManager saves;
    public final Input input;
    public Profile profile;
    public final Settings settings;
    public final Updater updater;
    /** Kept up to date by the window; screens use it for {@link Settings#pauseOnFocusLoss}. */
    public volatile boolean windowFocused = true;
    /** Set by screens with a focused text field so global hotkeys don't steal letters. */
    public boolean textInputActive;

    private final ScreenManager screens = new ScreenManager();
    final Ui ui;
    private final HelpOverlay help = new HelpOverlay();
    private final SettingsOverlay settingsOverlay = new SettingsOverlay();
    private final DevPanel devPanel = new DevPanel();
    private RunController run;
    private boolean runRecorded;
    /** Toggled with M, not stored. */
    private boolean silenced;
    private int lastGold, lastRelics;
    private int lastEssence;
    private boolean quit;
    private double time;
    private String crash;
    private final AchievementPopups popups;
    private final io.github.lucasstml.towerrogue.ui.screens.ItemPickup pickup = new io.github.lucasstml.towerrogue.ui.screens.ItemPickup(this);
    private final List<AchievementDef> heldBack = new ArrayList<>();

    public App(Content content, Input input) {
        this.content = content;
        this.input = input;
        this.ui = new Ui(input);
        this.saves = new SaveManager(content);
        this.settings = Settings.load(saves.directory());
        int slot = settings.slot <= saves.slotCount() ? settings.slot : 1;
        saves.useSlot(slot);
        this.profile = saves.loadProfile();
        Art.useSkins(profile.skins);
        this.popups = new AchievementPopups(content);
        this.updater = new Updater(saves.directory());
        Lang.use(settings.language);
        if (Integer.getInteger("shot.font") != null) settings.font = Integer.getInteger("shot.font"); // screenshots of each font
        Theme.useFont(settings.font);
        screens.set(new MainMenuScreen(this));
    }

    // ================================================================== navigation

    public void toMainMenu() {
        screens.set(new MainMenuScreen(this));
    }

    public void toSanctum() {
        screens.set(new SanctumScreen(this));
    }

    public void toCharacterSelect() {
        screens.set(new CharacterSelectScreen(this));
    }

    public void toAchievements() {
        screens.set(new AchievementsScreen(this));
    }

    public void toCollection() {
        screens.set(new CollectionScreen(this));
    }

    public void toHistory() {
        toHistory(null);
    }

    /** @param selected run shown first, or null for the newest */
    public void toHistory(Profile.HistoryEntry selected) {
        screens.set(new io.github.lucasstml.towerrogue.ui.screens.HistoryScreen(this, selected));
    }

    public void toDevProfile() {
        if (settings.dev) screens.set(new io.github.lucasstml.towerrogue.ui.screens.DevProfileScreen(this));
    }

    // ================================================================== profile slots

    /** Switches to another profile slot (its own profile and run); settings stay shared. */
    public void useSlot(int n) {
        useSlot(n, true);
    }

    /** @param keep false after the slot in use was deleted: nothing of it is written back */
    public void useSlot(int n, boolean keep) {
        if (keep && run != null && !run.state().phase.finished()) saves.saveRun(run.state());
        if (keep) saves.saveProfile(profile);
        run = null;
        saves.useSlot(n);
        profile = saves.loadProfile();
        Art.useSkins(profile.skins);
        settings.slot = n;
        settings.save();
    }

    /** Starts a fresh profile in an empty slot and switches to it. */
    public void createSlot(int n, String name) {
        createSlot(n, name, true);
    }

    public void createSlot(int n, String name, boolean keep) {
        useSlot(n, keep);
        Profile p = new Profile();
        p.name = name;
        replaceProfile(p);
    }

    /** True once enough runs are won for the 5x battle speed (always in dev mode). */
    public boolean fastSpeed() {
        return profile.wins >= content.balance().fastSpeedWins || settings.dev;
    }

    public void newRun(long seed, int difficulty, String character) {
        RunState state = MetaProgression.startRun(content, profile, seed, difficulty, character);
        saves.saveProfile(profile);
        attach(state);
        showRunPhase();
    }

    public boolean continueRun() {
        RunState state = saves.loadRun();
        if (state == null) return false;
        attach(state);
        showRunPhase();
        return true;
    }

    private void attach(RunState state) {
        run = new RunController(content, state);
        runRecorded = false;
        lastRelics = state.relics.size();
        lastGold = state.gold;
        run.setOnChange(this::onRunChanged);
        saves.saveRun(state);
    }

    /** Autosave after every run transition; record the result once the run ends. */
    private void onRunChanged() {
        RunState s = run.state();
        boolean secret = !run.gambles().isEmpty(); // the sounds would give the result away
        if (s.relics.size() > lastRelics && !secret) {
            if (!io.github.lucasstml.towerrogue.ui.screens.ItemPickup.takes(screens.target(), run)) Audio.play(Sfx.ITEM);
        } else if (s.gold != lastGold && !secret) Audio.play(Sfx.COIN);
        lastRelics = s.relics.size();
        lastGold = s.gold;
        payTowerXp(s);
        if (!s.phase.finished()) announce(Achievements.check(content, profile, s, false));
        if (s.phase.finished()) {
            if (!runRecorded) {
                runRecorded = true;
                lastEssence = MetaProgression.recordRun(content, profile, s);
                announce(Achievements.check(content, profile, s, true));
                saves.saveProfile(profile);
                saves.deleteRun();
            }
        } else {
            saves.saveRun(s);
        }
    }

    /** Tower XP goes into the profile right after each battle, whatever becomes of the run. */
    private void payTowerXp(RunState s) {
        int before = s.battlesBanked;
        List<TowerMastery.Unlock> skins = TowerMastery.bank(content, profile, s);
        if (s.battlesBanked != before) saves.saveProfile(profile);
        if (skins.isEmpty()) return;
        popups.addSkins(skins);
        Audio.play(Sfx.ACHIEVEMENT);
    }

    /** Queues "achievement unlocked" popups; they are drawn above every screen. They wait for a gamble to be revealed. */
    private void announce(List<AchievementDef> earned) {
        if (earned.isEmpty()) return;
        if (run != null && !run.gambles().isEmpty()) {
            heldBack.addAll(earned);
            saves.saveProfile(profile);
            return;
        }
        popups.add(earned);
        Audio.play(Sfx.ACHIEVEMENT);
        saves.saveProfile(profile);
    }

    /** Shows the screen that matches the current run phase. */
    public void showRunPhase() {
        if (run == null) {
            toMainMenu();
            return;
        }
        io.github.lucasstml.towerrogue.ui.screens.RunMapScreen.prepare(this);
        run.gained().clear(); // only what is gained on the screen itself gets the pickup moment
        Screen next = switch (run.state().phase) {
            case LOADOUT -> new LoadoutScreen(this);
            case MAP -> new RunMapScreen(this);
            case BATTLE -> new BattleScreen(this);
            case REWARD -> new RewardScreen(this);
            case SHOP -> new ShopScreen(this);
            case EVENT -> new EventScreen(this);
            case REST -> new RestScreen(this);
            case CROSSROADS -> new io.github.lucasstml.towerrogue.ui.screens.CrossroadsScreen(this);
            case VICTORY, DEFEAT -> new RunEndScreen(this, lastEssence);
        };
        screens.set(next);
    }

    Screen currentScreen() {
        return screens.current();
    }

    void finishForScreenshot() {
        onRunChanged();
    }

    // ================================================================== intro (ui/screens/IntroScreen)

    boolean introShown() {
        return screens.target() instanceof io.github.lucasstml.towerrogue.ui.screens.IntroScreen;
    }

    /** On the battlefield the arrow buttons cast powers; everywhere else they select. */
    boolean inBattle() {
        return screens.target() instanceof BattleScreen b && b.playing() && !settingsOverlay.isOpen() && !help.isOpen() && !devPanel.isOpen();
    }

    /** The battle on screen while it has the controls, else null. */
    BattleScreen battleInPlay() {
        return inBattle() ? (BattleScreen) screens.target() : null;
    }

    /** Plays the intro now; it ends on the main menu (Space, Esc, Enter or a click skip it). */
    public void playIntro() {
        screens.replace(new io.github.lucasstml.towerrogue.ui.screens.IntroScreen(this, false));
    }

    /** Swaps in a screen without the cross-fade (the intro lands on a menu that is already on screen). */
    public void showNow(Screen s) {
        screens.replace(s);
    }

    /** Draws only the screen (no music choice, popups or overlays): the intro films throwaway games this way. */
    void renderClip(Graphics2D g, double frameDt) {
        ui.begin(g, time);
        screens.render(g, ui, frameDt);
        ui.end();
    }

    public RunController run() {
        return run;
    }

    public void saveProfile() {
        saves.saveProfile(profile);
    }

    public void toggleHelp() {
        help.toggle();
    }

    /** Opens the settings dialog above the current screen, which stands still meanwhile. */
    public void openSettings() {
        settingsOverlay.open();
    }

    /** Stores the settings after a change. */
    public void settingsChanged() {
        applyVolumes();
        settings.save();
    }

    public void quit() {
        quit = true;
    }

    boolean quitRequested() {
        return quit;
    }

    // ================================================================== loop hooks

    public void update(double dt) {
        time += dt;
        if (crash == null && !help.isOpen() && !settingsOverlay.isOpen() && (!devPanel.isOpen() || DevPanel.live(this))) screens.update(dt);
    }

    // ================================================================== developer tools

    /** The screen on display (or fading in), for the dev panel. */
    public Screen screenShown() {
        return screens.target();
    }

    /** Swaps the whole profile (dev panel reset) and saves it. */
    public void replaceProfile(Profile p) {
        profile = p;
        Art.useSkins(p.skins);
        saves.saveProfile(p);
    }

    public void openDevPanel() {
        if (settings.dev) devPanel.open();
    }

    void applyVolumes() {
        Audio.volumes(settings.music, settings.sounds);
    }

    /** Picks the music for what is on screen; calling it every frame is cheap. */
    private void updateMusic() {
        Audio.mute(silenced || (settings.muteInBackground && !windowFocused));
        Screen s = screens.target();
        // area C: one tune per screen, act, biome, ending and boss form (MusicPicker)
        Audio.Scene scene = io.github.lucasstml.towerrogue.ui.screens.MusicPicker.scene(this, s);
        Audio.music(scene, io.github.lucasstml.towerrogue.ui.screens.MusicPicker.key(this, scene));
    }

    /** Run screens without a menu of their own get a small one (Esc or the corner button). */
    private boolean gameMenu;
    private io.github.lucasstml.towerrogue.ui.screens.RunMenu menuViews;

    private boolean needsGameMenu(Screen s) {
        return run != null && !run.state().phase.finished() && (s instanceof ShopScreen || s instanceof EventScreen
                || s instanceof RestScreen || s instanceof RewardScreen);
    }

    private void renderGameMenu(Graphics2D g, boolean escape) {
        Screen s = screens.target();
        if (!needsGameMenu(s)) {
            gameMenu = false;
            return;
        }
        if (!gameMenu) {
            if (ui.button("Menu  [+]", 1166, 686, 104, 26, true, Ui.Style.GHOST, Theme.bold(12)) || escape) gameMenu = true;
            return;
        }
        if (menuViews == null) menuViews = new io.github.lucasstml.towerrogue.ui.screens.RunMenu(this); // area C: run map and Collection
        if (menuViews.cover(g, ui, 1 / 60.0, escape)) return;
        g.setColor(new Color(10, 5, 12, 180));
        g.fillRect(0, 0, 1280, 720);
        double w = 360, h = 330, x = 640 - w / 2, y = 360 - h / 2;
        Draw.panel(g, x, y, w, h);
        Draw.shadowText(g, "Menu", 640, y + 40, Theme.title(28), Theme.TEXT);
        if (ui.button("Resume", x + 40, y + 74, w - 80, 44, true, Ui.Style.PRIMARY) || escape) gameMenu = false;
        menuViews.viewButtons(ui, x + 40, y + 128, w - 80, 44);
        if (ui.button("Settings", x + 40, y + 182, w - 80, 44, true)) openSettings();
        if (ui.button("Save & quit to menu", x + 40, y + 236, w - 80, 44, true)) {
            gameMenu = false;
            toMainMenu();
        }
    }

    public void renderFrame(Graphics2D g, double frameDt) {
        updateMusic();
        if (!heldBack.isEmpty() && run.gambles().isEmpty()) {
            announce(List.copyOf(heldBack));
            heldBack.clear();
        }
        ui.begin(g, time);
        if (crash != null) {
            renderCrash(g);
            ui.end();
            return;
        }
        if (!settings.dev && devPanel.isOpen()) devPanel.close();
        if (settings.dev && !settingsOverlay.isOpen() && !help.isOpen() && input.keyPressed(KeyEvent.VK_F1)) {
            if (devPanel.isOpen()) devPanel.close();
            else devPanel.open();
            input.clearKeys();
        }
        boolean devOpen = devPanel.isOpen();
        // A live dev panel lets the game below take the mouse and keys wherever the panel is not.
        boolean devBlocks = devOpen && (!DevPanel.live(this) || DevPanel.covers(this, input.mx, input.my) || textInputActive);
        boolean settingsOpen = settingsOverlay.isOpen();
        if (!textInputActive && !settingsOpen && !devOpen && input.keyPressed(KeyEvent.VK_H)) {
            help.toggle();
            input.clearKeys();
        }
        if (!textInputActive && input.keyPressed(KeyEvent.VK_M)) silenced = !silenced;
        boolean helpOpen = help.isOpen();
        boolean escape = input.keyPressed(KeyEvent.VK_ESCAPE);
        boolean picking = !helpOpen && !settingsOpen && !devOpen && pickup.poll(screens.target(), input);
        boolean menuShown = gameMenu && !helpOpen && !settingsOpen && !devOpen && !picking;
        boolean modal = helpOpen || settingsOpen || devBlocks || picking || menuShown;
        String typed = input.typed();
        boolean enter = input.keyPressed(KeyEvent.VK_ENTER);
        double mx = input.mx, my = input.my;
        int wheel = input.wheel;
        double glide = input.glide, ease = input.ease;
        if (modal) {
            // Hide the mouse from the screen below: hovering, clicking and scrolling belong to the dialog.
            input.clearKeys();
            input.mx = input.my = -1000;
            input.wheel = 0;
            input.glide = input.ease = 0;
        }
        screens.render(g, ui, frameDt);
        input.mx = mx;
        input.my = my;
        input.wheel = wheel;
        input.glide = glide;
        input.ease = ease;
        pickup.render(g, frameDt);
        if (!helpOpen && !settingsOpen && !devOpen && !picking) renderGameMenu(g, escape);
        if (devOpen) {
            // drawn after the achievement popups, below
        } else if (settingsOpen) {
            settingsOverlay.keys(typed, enter);
            settingsOverlay.render(g, ui, this, escape);
        } else if (helpOpen) help.render(g, ui, escape);
        if (settingsOpen) applyVolumes();
        // In battle the corner below the map holds the wave preview, so the cards sit above it.
        popups.render(g, input, time, frameDt, screens.target() instanceof BattleScreen ? 650 : 714,
                screens.target() instanceof RunEndScreen ? 1 : 3);
        if (devOpen) {
            devPanel.keys(typed, enter);
            devPanel.render(g, ui, this, escape);
        }
        if (settings.dev && !modal && io.github.lucasstml.towerrogue.ui.debug.DevPanel.sideTab(g, ui)) devPanel.open();
        ui.end();
    }

    void crashed(Throwable t) {
        t.printStackTrace();
        crash = t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private void renderCrash(Graphics2D g) {
        g.setColor(new Color(0x10131C));
        g.fillRect(0, 0, GameApp.WIDTH, GameApp.HEIGHT);
        Draw.shadowText(g, "Something went wrong", 640, 280, Theme.title(36), Theme.HP);
        Draw.textCentered(g, Draw.ellipsize(g, crash, Theme.font(15), 1100), 640, 330, Theme.font(15), Theme.TEXT_DIM);
        Draw.textCentered(g, "Your run was autosaved before this screen. You can continue it from the menu.",
                640, 360, Theme.font(15), Theme.TEXT_DIM);
        if (ui.button("Return to menu", 540, 410, 200, 46, true, Ui.Style.PRIMARY)) {
            crash = null;
            toMainMenu();
        }
    }

    void shutdown() {
        saves.saveProfile(profile);
    }
}
