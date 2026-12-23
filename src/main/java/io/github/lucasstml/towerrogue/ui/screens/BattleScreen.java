package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.BattleCommand;
import io.github.lucasstml.towerrogue.battle.BattleMap;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.battle.Fx;
import io.github.lucasstml.towerrogue.battle.Synergies;
import io.github.lucasstml.towerrogue.battle.Tower;
import io.github.lucasstml.towerrogue.content.AffixDef;
import io.github.lucasstml.towerrogue.content.AttackKind;
import io.github.lucasstml.towerrogue.content.DamageType;
import io.github.lucasstml.towerrogue.content.EncounterKind;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.StatusType;
import io.github.lucasstml.towerrogue.content.SynergyDef;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.GameApp;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Lang;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Settings;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The tower-defense battle. Owns a {@link Battle} simulation and is only a view/controller
 * around it: every player action becomes a {@link BattleCommand}. The board itself is drawn by
 * {@link Battlefield}, effects come from {@link BattleFx} and boss scenes from {@link BossMoments}.
 */
public final class BattleScreen implements Screen {
    public static final int TILE = Battlefield.TILE;
    public static final int BX = 12, BY = 64, BW = Battlefield.W, BH = Battlefield.H;
    private static final int SX = 924, SY = 54, SW = 344;
    private static final double AUTO_WAVE_DELAY = 1.5;

    /** Speed picked in an earlier battle of this session; 0 until the player picks one. */
    private static int sessionSpeed;
    /** Speed picked in the dev panel (any value, 10x too); kept for every later battle of the session. */
    private static int devSessionSpeed;
    /** Dev tools: outline the range of every tower on the board. */
    public static boolean devShowRanges;

    private final App app;
    private final RunController run;
    private final Battle battle;
    private final Battlefield field;
    private final BattleFx effects;
    private final BossMoments bosses;
    private final BattleSounds sounds;
    private final PowerBar powerBar;
    private final BuildPanel buildPanel;
    private final Battlefield.Focus focus = new Battlefield.Focus();

    private int speed;
    private double pendingSteps;
    private boolean paused;
    private boolean menuOpen;
    private boolean confirmAbandon;
    private boolean menuJustOpened;
    private int aiming = -1;
    private double time;
    private double prepTime;
    private boolean ended;
    private double endTimer;
    private static BufferedImage chrome; // The same for every battle
    private String toast;
    private double toastTime;

    public BattleScreen(App app) {
        this.app = app;
        this.run = app.run();
        this.battle = new Battle(app.content, run.battleConfig());
        this.field = new Battlefield(battle);
        this.effects = new BattleFx(battle, field, app.settings);
        String hero = run.state().character;
        this.bosses = new BossMoments(battle, effects, hero, app.content.character(hero).name());
        this.powerBar = new PowerBar(battle, run.powerSlots());
        this.buildPanel = new BuildPanel(app, this);
        this.speed = devSessionSpeed > 0 && app.settings.dev ? devSessionSpeed : sessionSpeed > 0 ? sessionSpeed
                : Settings.allowedSpeed(app.settings.defaultSpeed, app.fastSpeed());
        this.sounds = new BattleSounds(battle, run.state().act >= Math.max(4, run.state().finalAct));
        this.battle.setFxSink(this::onFx);
    }

    /** The music this battle wants right now. */
    public Audio.Scene scene() {
        return sounds.scene();
    }

    public Battle battle() {
        return battle;
    }

    private void onFx(Fx f) {
        effects.accept(f);
        sounds.accept(f);
        if (f.type() == Fx.Type.TRANSFORM) bosses.transformed(f.text(), f.color(), f.y());
    }

    // ================================================================== loop

    private boolean waiting() {
        return paused || menuOpen || ended || (app.settings.pauseOnFocusLoss && !app.windowFocused);
    }

    @Override
    public void update(double dt) {
        time += dt;
        if (!waiting()) {
            if (!bosses.holding()) {
                // Pace only decides how many whole ticks happen per frame; the simulation stays the same.
                pendingSteps += speed * bosses.pace();
                boolean wave = battle.state() != Battle.State.PREP;
                for (; pendingSteps >= 1 && !bosses.holding(); pendingSteps--) battle.step();
                if (wave && battle.state() == Battle.State.PREP) GameApp.breather();
                autoWave(dt);
            }
            bosses.update(dt);
            field.update(dt);
            effects.update(dt);
        }
        sounds.update();
        if (toastTime > 0) toastTime -= dt;
        if (!ended && (battle.state() == Battle.State.WON || battle.state() == Battle.State.LOST)) {
            ended = true;
            cancel();
        }
        if (ended) {
            endTimer += dt;
            field.update(dt);
            effects.update(dt);
        }
    }

    /** With auto waves on, later waves start by themselves; the first always waits for the player. */
    private void autoWave(double dt) {
        prepTime = battle.state() == Battle.State.PREP ? prepTime + dt * speed : 0;
        if (app.settings.autoWaves && battle.wavesStarted() > 0 && prepTime > AUTO_WAVE_DELAY && battle.canStartWave()) startWave();
    }

    @Override
    public void render(Graphics2D g, Ui ui, double frameDt) {
        if (chrome == null) chrome = paintChrome();
        drawChrome(g);
        boolean card = !menuOpen && !ended && bosses.handleInput(ui);
        if (!menuOpen && !ended && !card) handleKeys(ui);
        if (focus.selected != null && !battle.towers().contains(focus.selected)) focus.selected = null;

        drawTopBar(g, ui);
        ui.setBlocked(menuOpen || ended || card);
        drawBoard(g, ui);
        drawSidePanel(g, ui, frameDt);
        drawSynergies(g, ui);

        if (toastTime > 0 && toast != null) {
            double a = Math.min(1, toastTime * 2);
            double w = Draw.width(g, toast, Theme.bold(15)) + 32;
            Draw.fillRound(g, BX + BW / 2.0 - w / 2, BY + BH - 52, w, 32, 10, new Color(27, 16, 24, (int) (230 * a)));
            Draw.textCentered(g, toast, BX + BW / 2.0, BY + BH - 36, Theme.bold(15), Theme.alpha(Theme.TEXT, a));
        }
        if (paused && !menuOpen) Draw.shadowText(g, "PAUSED", BX + BW / 2.0, BY + BH - 84, Theme.title(26), Theme.alpha(Theme.TEXT, 0.6 + 0.3 * Math.sin(ui.time() * 4)));
        bosses.renderCards(g, ui, BX, BY);
        ui.setBlocked(false);
        if (menuOpen) drawPauseMenu(g, ui);
        if (ended && endTimer > 0.8) drawEndOverlay(g, ui);
    }

    // ================================================================== input

    /** Whether the board has the controls: no menu and no result is up. */
    public boolean playing() {
        return !menuOpen && !ended;
    }

    private void handleKeys(Ui ui) {
        var in = ui.in;
        buildPanel.handleKeys(ui);
        int slot = powerBar.pressed(ui);
        if (slot >= 0) usePower(slot);
        if (in.keyPressed(KeyEvent.VK_SPACE)) startWave();
        if (in.keyPressed(KeyEvent.VK_ESCAPE)) {
            if (focus.placing != null || focus.aiming != null || focus.selected != null) cancel();
            else {
                menuOpen = true;
                menuJustOpened = true;
            }
        }
        if (in.keyPressed(KeyEvent.VK_P)) paused = !paused;
        if (in.keyPressed(KeyEvent.VK_F) || in.keyPressed(KeyEvent.VK_TAB)) setSpeed(Settings.nextSpeed(speed, app.fastSpeed()));
        if (in.keyPressed(KeyEvent.VK_D)) {
            app.settings.damageNumbers = !app.settings.damageNumbers;
            app.settingsChanged();
            showToast("Damage numbers " + (app.settings.damageNumbers ? "on" : "off"));
        }
        if (focus.selected != null) {
            if (in.keyPressed(KeyEvent.VK_U) && !focus.selected.isMaxLevel()) upgradeSelected();
            if (in.keyPressed(KeyEvent.VK_S)) sellSelected();
            if (in.keyPressed(KeyEvent.VK_T)) cycleTarget();
        }
        if (in.rightClicked()) cancel();
    }

    private void cancel() {
        focus.placing = null;
        focus.aiming = null;
        focus.selected = null;
        aiming = -1;
    }

    // ---- shortcuts of the controller; they answer where on the screen the selection goes

    /** Selects the next tower in reading order, or first the one nearest to (x, y); null without towers. */
    public double[] nextTower(double x, double y) {
        List<Tower> all = new ArrayList<>(battle.towers());
        if (all.isEmpty()) return null;
        all.sort(java.util.Comparator.comparingInt((Tower t) -> t.cy).thenComparingInt(t -> t.cx));
        Tower next = focus.selected == null ? null : all.get((all.indexOf(focus.selected) + 1) % all.size());
        if (next == null) {
            double best = Double.MAX_VALUE;
            for (Tower t : all) {
                double d = Math.hypot(tileX(t.cx) - x, tileY(t.cy) - y);
                if (d < best) {
                    best = d;
                    next = t;
                }
            }
        }
        cancel();
        focus.selected = next;
        return new double[]{tileX(next.cx), tileY(next.cy)};
    }

    /** Changes whom the selected tower shoots first, or the one at (x, y). */
    public void nextPriority(double x, double y) {
        if (focus.selected == null) for (Tower t : battle.towers()) {
            if (Math.abs(tileX(t.cx) - x) > TILE / 2.0 || Math.abs(tileY(t.cy) - y) > TILE / 2.0) continue;
            cancel();
            focus.selected = t;
        }
        Tower t = focus.selected;
        if (t == null) showToast("Select a tower first");
        else if (t.def.kind() != AttackKind.SUPPORT && t.def.kind() != AttackKind.GENERATOR) {
            showToast("Target: " + t.targetMode().next().label);
            cycleTarget();
        }
    }

    private static double tileX(int tx) {
        return BX + (tx + 0.5) * TILE;
    }

    private static double tileY(int ty) {
        return BY + (ty + 0.5) * TILE;
    }

    /** The blueprint to start from in the tower shop, or null without any. */
    public double[] shop() {
        return buildPanel.spot();
    }

    /** Whether a tower is in hand, waiting for its place. */
    public boolean building() {
        return focus.placing != null;
    }

    private void setSpeed(int s) {
        speed = s;
        sessionSpeed = s;
        devSessionSpeed = 0;
    }

    Tower selected() {
        return focus.selected;
    }

    TowerDef placing() {
        return focus.placing;
    }

    /** Toggles placement of a blueprint. */
    void pick(String id) {
        TowerDef def = app.content.tower(id);
        boolean same = focus.placing == def;
        cancel();
        if (!same) focus.placing = def;
    }

    void upgradeSelected() {
        submit(new BattleCommand.Upgrade(focus.selected.id));
    }

    void specialize(int branch) {
        submit(new BattleCommand.ChooseBranch(focus.selected.id, branch));
    }

    void cycleTarget() {
        submit(new BattleCommand.SetTarget(focus.selected.id, focus.selected.targetMode().next()));
    }

    void sellSelected() {
        if (focus.selected == null) return;
        submit(new BattleCommand.Sell(focus.selected.id));
        focus.selected = null;
    }

    private void startWave() {
        if (battle.canStartWave()) submit(new BattleCommand.StartWave());
    }

    private void usePower(int slot) {
        PowerDef p = battle.powers().get(slot);
        if (aiming == slot) {
            cancel();
            return;
        }
        if (battle.powerCooldown(slot) > 0) {
            showToast(p.name() + " is recharging");
        } else if (battle.mana() < p.manaCost()) {
            showToast("Not enough mana");
        } else if (p.targeted()) {
            cancel();
            aiming = slot;
            focus.aiming = p;
        } else {
            submit(new BattleCommand.CastPower(slot, BattleMap.COLS / 2.0, BattleMap.ROWS / 2.0));
        }
    }

    /** Dev panel: a logged command like any other, so replays stay exact. */
    public boolean devSubmit(BattleCommand c) {
        return submit(c);
    }

    /** Dev panel: any simulation speed (5x, 10x), kept for the next battles until the normal buttons pick another. */
    public void devSpeed(int s) {
        speed = Math.max(1, s);
        devSessionSpeed = speed;
        paused = false;
    }

    public int devSpeedNow() {
        return speed;
    }

    /** Dev panel: the tower selected on the board, or null. */
    public Tower devSelectedTower() {
        return focus.selected;
    }

    /** Commands are executed immediately (also while paused) so the UI reacts at once. */
    private boolean submit(BattleCommand c) {
        int before = battle.commandLog().size();
        battle.clearRejection();
        battle.submit(c);
        battle.processCommands();
        boolean ok = battle.commandLog().size() > before;
        sounds.command(c, ok);
        if (!ok && battle.lastRejection() != null) showToast(battle.lastRejection());
        return ok;
    }

    private void showToast(String text) {
        toast = text;
        toastTime = 1.6;
    }

    // ================================================================== board

    /** Everything that never changes: backdrop, board frame and side panel, as one opaque image. */
    private static BufferedImage paintChrome() {
        BufferedImage img = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        GameApp.applyHints(g);
        Widgets.backdrop(g);
        int top = BY - Battlefield.HEAD, h = BH + Battlefield.HEAD;
        Widgets.rect(g, BX - 6, top - 6, BW + 12, h + 12, Widgets.INK);
        Widgets.rect(g, BX - 4, top - 4, BW + 8, h + 8, 0x4A3A44);
        Widgets.rect(g, BX - 2, top - 2, BW + 4, h + 4, Widgets.INK);
        Draw.panel(g, SX, SY, SW, 658);
        g.dispose();
        return img;
    }

    /** The board covers most of the picture, so that part of it need not be drawn first. */
    private void drawChrome(Graphics2D g) {
        if (effects.shakeX() != 0 || effects.shakeY() != 0) {
            g.drawImage(chrome, 0, 0, null);
            return;
        }
        int top = BY - Battlefield.HEAD, bottom = BY + BH, right = BX + BW;
        int[][] parts = {{0, 0, 1280, top}, {0, top, BX, bottom}, {right, top, 1280, bottom}, {0, bottom, 1280, 720}};
        for (int[] p : parts) g.drawImage(chrome, p[0], p[1], p[2], p[3], p[0], p[1], p[2], p[3], null);
    }

    private void drawTopBar(Graphics2D g, Ui ui) {
        String title = switch (battle.kind()) {
            case NORMAL -> "Battle";
            case ELITE -> "Elite Battle";
            case BOSS -> "Boss: " + app.content.enemy(battle.config().boss()).name();
        };
        Color c = battle.kind() == EncounterKind.BOSS ? Theme.BOSS : battle.kind() == EncounterKind.ELITE ? Theme.ELITE : Theme.TEXT;
        Widgets.topBar(g, ui, app, battle.hp(), battle.maxHp(), battle.baseShield(), title, c);
    }

    private void drawBoard(Graphics2D g, Ui ui) {
        focus.mx = ui.in.mx - BX;
        focus.my = ui.in.my - BY;
        focus.tx = (int) Math.floor(focus.mx / TILE);
        focus.ty = (int) Math.floor(focus.my / TILE);
        focus.inside = ui.hover(BX, BY, BW, BH);
        focus.hovered = focus.inside ? battle.towerAt(focus.tx, focus.ty) : null;

        var oldClip = g.getClip();
        g.clipRect(BX, BY - Battlefield.HEAD, BW, BH + Battlefield.HEAD);
        field.render(g, BX + effects.shakeX(), BY + effects.shakeY(), focus, effects::paintBelow, effects::paintAbove);
        drawWards(g);
        drawPiggies(g);
        drawBossWarning(g, ui);
        boolean near = focus.inside && focus.my < 70 && (focus.placing != null || focus.aiming != null || focus.hovered != null);
        bosses.renderBars(g, ui, BX, BY, BW, near ? 0.35 : 1, time);
        g.setClip(oldClip);
        boolean alertHover = drawUnanswered(g, ui);

        boolean idle = focus.placing == null && focus.aiming == null;
        Enemy e = focus.inside && idle && !alertHover ? field.enemyAt(focus.mx, focus.my) : null;
        if (alertHover) {
            // the alert's own tooltip is up
        } else if (e != null) {
            enemyTooltip(ui, e);
        } else if (focus.hovered != null && idle && focus.hovered != focus.selected) {
            Tower t = focus.hovered;
            List<String> lines = new ArrayList<>();
            lines.add("Kills " + t.kills() + " · Damage dealt " + Math.round(t.damageDealt()));
            if (t.stats().get(io.github.lucasstml.towerrogue.content.Stat.GOLD_RATE) > 0) lines.add(piggyLine(t));
            lines.add("Click to select");
            ui.tooltip(t.def.name() + " · Lv " + t.level() + (t.branch() != null ? " · " + t.branch().name() : ""), lines);
        } else if (focus.placing != null && focus.inside && BattleMap.inBounds(focus.tx, focus.ty) && battle.map().tile(focus.tx, focus.ty) == BattleMap.Tile.RUNE) {
            ui.tooltip("Rune tile", List.of("+ 20% range and +15% damage for the tower built here."));
        } else if (idle && focus.inside && BattleMap.inBounds(focus.tx, focus.ty) && battle.map().tile(focus.tx, focus.ty) == BattleMap.Tile.ROCK) {
            boolean can = battle.clearProblem(focus.tx, focus.ty) == null;
            ui.tooltip("Rock", can ? Theme.MANA : Theme.TEXT, List.of("Clear for " + battle.clearCost() + " mana",
                    can ? (focus.selected == null ? "Click to clear it and build here" : "Click again to clear it") : "Not enough mana"));
        }
        if (focus.inside && ui.in.clicked()) clickBoard(ui);
    }

    private void clickBoard(Ui ui) {
        ui.in.consumeClick();
        if (focus.aiming != null) {
            if (submit(new BattleCommand.CastPower(aiming, focus.mx / TILE, focus.my / TILE))) cancel();
        } else if (focus.placing != null) {
            if (BattleMap.inBounds(focus.tx, focus.ty) && submit(new BattleCommand.Place(focus.placing.id(), focus.tx, focus.ty)) && !ui.in.shift) focus.placing = null;
        } else if (focus.selected == null && BattleMap.inBounds(focus.tx, focus.ty) && battle.map().tile(focus.tx, focus.ty) == BattleMap.Tile.ROCK) {
            submit(new BattleCommand.ClearObstacle(focus.tx, focus.ty));
        } else {
            focus.selected = battle.towerAt(focus.tx, focus.ty);
        }
    }

    private void enemyTooltip(Ui ui, Enemy e) {
        List<String> lines = new ArrayList<>();
        lines.add("HP " + Math.round(e.hp) + " / " + Math.round(e.maxHp) + (e.maxShield > 0 ? "  ·  Shield " + Math.round(e.shield) : ""));
        String armor = "Armor " + Widgets.fmt(e.armor) + "  ·  Speed " + Widgets.fmt(e.baseSpeed * e.speedMult);
        lines.add(armor + (e.flying() ? "  ·  Flying" : ""));
        StringBuilder res = new StringBuilder();
        for (DamageType t : DamageType.values()) {
            double r = e.resistance(t);
            if (r != 0) res.append(t.label).append(r > 0 ? " -" : " +").append(Math.round(Math.abs(r) * 100)).append("%  ");
        }
        if (!res.isEmpty()) lines.add("Damage taken: " + res.toString().trim());
        if (e.ward() != null) {
            List<String> can = battle.arsenal().namesFor(e.ward());
            lines.add(e.ward().describe() + "." + (can.isEmpty() ? "" : " Yours: " + String.join(", ", can)));
        }
        if (e.boss()) lines.add(e.sieging ? "Hammering your castle: -" + Widgets.fmt(battle.siegeDps(e)) + " HP/s until it dies."
                : "At your castle it stays and hammers it (-" + Widgets.fmt(battle.siegeDps(e)) + " HP/s) until it dies.");
        if (!e.def.description().isEmpty()) lines.add(e.def.description());
        for (AffixDef a : e.affixes) lines.add("Elite affix · " + a.name() + ": " + a.description());
        List<String> st = new ArrayList<>();
        for (StatusType s : StatusType.values()) if (e.status.has(s)) st.add(s.label);
        if (!st.isEmpty()) lines.add("Status: " + String.join(", ", st));
        String name = (e.elite() ? "Elite " : "") + e.def.name();
        ui.tooltip(name, e.boss() ? Theme.BOSS : e.elite() ? Theme.ELITE : Theme.TEXT, lines);
    }

    /** The one weakness of warded enemies, above their health bar. */
    private void drawWards(Graphics2D g) {
        for (Enemy e : battle.enemies()) {
            if (!e.alive || e.ward() == null || e.boss()) continue;
            String icon = switch (e.ward().icon()) {
                case EXPLOSION -> "ward_explosion";
                case FIRE -> "ward_fire";
                case FROST, FROZEN -> "ward_frost";
                case POISON -> "ward_poison";
                default -> "ward_arcane";
            };
            Icons.sprite(g, icon, BX + Battlefield.bodyX(e), BY + Battlefield.bodyY(e) - 38, 16);
        }
    }

    /** What a piggy bank holds, and what it will be worth. */
    static String piggyLine(Tower t) {
        int stored = (int) t.stored(), gold = (int) Math.floor(t.stored() * t.stats().get(io.github.lucasstml.towerrogue.content.Stat.GOLD_RATE));
        return "Holds " + stored + " mana: " + gold + " gold if the battle is won, or the mana back if sold.";
    }

    /** A small pink number over every piggy bank: the mana it holds. */
    private void drawPiggies(Graphics2D g) {
        for (Tower t : battle.towers()) {
            if (t.stats().get(io.github.lucasstml.towerrogue.content.Stat.GOLD_RATE) <= 0 || t.stored() <= 0) continue;
            double cx = BX + t.x() * TILE, cy = BY + Battlefield.footY(t) - 78;
            String v = String.valueOf((int) t.stored());
            double w = Draw.width(g, v, Theme.bold(12)) + 10;
            Draw.fillRound(g, cx - w / 2, cy - 9, w, 18, 8, new Color(27, 16, 24, 200));
            Draw.textCentered(g, v, cx, cy, Theme.bold(12), new Color(0xF29BC1));
        }
    }

    /**
     * Left edge of the board: one chip per enemy type that walked in because nothing standing could hurt it
     * (a ward nobody answered, a flyer with no anti-air). Hover for its traits and what would have stopped it.
     * Returns true while the mouse is over a chip (its tooltip is shown).
     */
    private boolean drawUnanswered(Graphics2D g, Ui ui) {
        List<Battle.Unanswered> list = battle.unanswered();
        if (list.isEmpty()) return false;
        double x = BX + 6, y = BY + 64, s = 38;
        Draw.textLeftMid(g, "Got through", x, y - 10, Theme.bold(11), Theme.alpha(Theme.HP, 0.9));
        boolean hovered = false;
        for (int i = 0; i < list.size() && i < 8; i++) {
            Battle.Unanswered u = list.get(i);
            double cy = y + i * (s + 6);
            double pulse = 0.55 + 0.45 * Math.sin(time * 5 + i);
            Draw.fillRound(g, x, cy, s, s, 8, new Color(27, 16, 24, 215));
            Draw.strokeRound(g, x, cy, s, s, 8, Theme.alpha(Theme.HP, pulse), 2);
            var strip = io.github.lucasstml.towerrogue.ui.Art.enemyStrip(u.def());
            var clip = g.getClip();
            g.clipRect((int) x + 2, (int) cy + 2, (int) s - 4, (int) s - 4);
            io.github.lucasstml.towerrogue.ui.Art.draw(g, strip, strip.frameAt(time, 4), x + s / 2, cy + s / 2 + 2, u.def().boss() ? 0.5 : 1, false);
            g.setClip(clip);
            Icons.sprite(g, u.reason().equals("air") ? "skull_warning" : wardIcon(io.github.lucasstml.towerrogue.battle.Ward.of(u.def())), x + s - 4, cy + 5, 14);
            Draw.fillRound(g, x + s - 18, cy + s - 14, 20, 15, 6, new Color(0xA82A2A));
            Draw.textCentered(g, "x" + u.count(), x + s - 8, cy + s - 6.5, Theme.bold(11), Theme.TEXT);
            if (ui.hover(x, cy, s, s)) {
                hovered = true;
                ui.tooltip(u.def().name() + " got through " + u.count() + "x", Theme.HP, unansweredLines(u));
            }
        }
        return hovered;
    }

    private static String wardIcon(io.github.lucasstml.towerrogue.battle.Ward w) {
        if (w == null) return "skull_warning";
        return switch (w.icon()) {
            case EXPLOSION -> "ward_explosion";
            case FIRE -> "ward_fire";
            case FROST, FROZEN -> "ward_frost";
            case POISON -> "ward_poison";
            default -> "ward_arcane";
        };
    }

    private List<String> unansweredLines(Battle.Unanswered u) {
        var d = u.def();
        List<String> lines = new ArrayList<>();
        lines.add(u.reason().equals("air") ? "Nothing on the field could hit flyers." : "Nothing on the field could hurt it.");
        lines.add("HP " + Math.round(d.hp()) + " (before scaling)  ·  Speed " + Widgets.fmt(d.speed()) + (d.armor() > 0 ? "  ·  Armor " + Widgets.fmt(d.armor()) : "")
                + (d.flying() ? "  ·  Flying" : ""));
        var ward = io.github.lucasstml.towerrogue.battle.Ward.of(d);
        if (ward != null) lines.add(ward.describe() + ".");
        if (!d.description().isEmpty()) lines.add(d.description());
        List<String> answers = new ArrayList<>();
        if (u.reason().equals("air")) {
            for (String id : battle.blueprintIds()) {
                TowerDef t = app.content.tower(id);
                if (t.baseStat(io.github.lucasstml.towerrogue.content.Stat.HIT_AIR) > 0 && t.baseStat(io.github.lucasstml.towerrogue.content.Stat.DAMAGE) > 0) answers.add(t.name());
            }
            lines.add(answers.isEmpty() ? "Answer: a tower that hits flyers (none among your blueprints yet)." : "Answer: build " + String.join(", ", answers) + ".");
        } else if (ward != null) {
            answers.addAll(battle.arsenal().namesFor(ward));
            lines.add(answers.isEmpty() ? "Answer: something that deals what it is weak to." : "Answer: " + String.join(", ", answers) + ".");
        }
        lines.add("Get ready: more may come in the next waves.");
        return lines;
    }

    /** A boss in the last quarter of its road, or already hammering the castle. */
    private void drawBossWarning(Graphics2D g, Ui ui) {
        Enemy near = null;
        for (Enemy e : battle.enemies()) if (e.alive && e.boss() && e.progress() > battle.bossWarning() && (near == null || e.progress() > near.progress())) near = e;
        if (near == null) return;
        String msg = near.sieging ? near.def.name() + " is hammering your castle: -" + Widgets.fmt(battle.siegeDps(near)) + " HP/s!"
                : near.def.name() + " is near the gate: it will stay and hammer your castle!";
        double a = 0.6 + 0.4 * Math.sin(time * 8), cx = BX + (battle.map().baseX() + 0.5) * TILE;
        // above the castle, or below it when the castle sits in the top rows
        boolean below = battle.map().baseY() < 3;
        double cy = below ? BY + (battle.map().baseY() + 1) * TILE + 34 : BY + battle.map().baseY() * TILE - 44;
        double half = Draw.width(g, msg, Theme.bold(14)) / 2 + 10;
        cx = Math.max(BX + half, Math.min(BX + BW - half, cx));
        Icons.sprite(g, "skull_warning", cx, cy, 30, a);
        Draw.shadowText(g, msg, cx, cy + 28, Theme.bold(14), Theme.alpha(Theme.HP, a));
    }

    // ================================================================== side panel

    private void drawSidePanel(Graphics2D g, Ui ui, double frameDt) {
        double x = SX + 12, w = SW - 24;
        Icons.mana(g, x + 14, SY + 28, 28);
        Draw.textLeftMid(g, String.valueOf(battle.mana()), x + 34, SY + 28, Theme.bold(26), Theme.MANA);
        if (ui.hover(SX + 8, SY + 8, 150, 40)) {
            ui.tooltip("Mana", Theme.MANA, List.of("Spent to build and upgrade towers in this battle.",
                    "Earned from kills and cleared waves. Kills pay less while you hoard a lot of it.", "Resets every battle."));
        }
        boolean finalWave = battle.wavesStarted() >= battle.totalWaves();
        String wave = battle.state() == Battle.State.WON ? "All waves cleared!" : finalWave ? "Final wave!"
                : battle.wavesStarted() == 0 ? battle.totalWaves() + " waves" : "Wave " + battle.wavesStarted() + " / " + battle.totalWaves();
        Draw.textRight(g, wave, SX + SW - 16, SY + 34, Theme.bold(17), finalWave ? Theme.GOLD : Theme.TEXT);

        double by = SY + 50;
        if (ui.button(paused ? ">" : "II", x, by, 46, 28, true, paused ? Ui.Style.PRIMARY : Ui.Style.NORMAL)) paused = !paused;
        List<Integer> speeds = Settings.speeds(app.fastSpeed());
        double step = speeds.size() > 3 ? 40 : 52;
        for (int i = 0; i < speeds.size(); i++) {
            int s = speeds.get(i);
            boolean active = speed == s && !paused;
            if (ui.button(s + "x", x + 52 + i * step, by, step - 6, 28, true, active ? Ui.Style.PRIMARY : Ui.Style.GHOST)) {
                setSpeed(s);
                paused = false;
            }
        }
        if (ui.hover(x, by, 204, 28)) ui.tooltip("Speed", List.of("L: pause · R: next speed.", "Speed never changes the outcome: the simulation always steps at 60 Hz."));
        boolean auto = app.settings.autoWaves;
        if (ui.button("Auto", x + 214, by, w - 214, 28, true, auto ? Ui.Style.PRIMARY : Ui.Style.GHOST, Theme.bold(13))) {
            app.settings.autoWaves = !auto;
            app.settingsChanged();
        }
        if (ui.hover(x + 214, by, w - 214, 28)) ui.tooltip("Auto waves: " + (auto ? "on" : "off"), List.of("Once the first wave has started, the next ones start by themselves."));

        String label;
        boolean can = battle.canStartWave();
        if (battle.state() == Battle.State.PREP) {
            label = (battle.wavesStarted() + 1 == battle.totalWaves() ? "Start Final Wave" : "Start Wave " + (battle.wavesStarted() + 1)) + "   [X]";
        } else if (battle.wavesStarted() >= battle.totalWaves()) {
            label = "Final wave in progress";
        } else {
            label = "Wave " + battle.wavesStarted() + " in progress";
        }
        if (ui.button(label, x, SY + 84, w, 40, can, Ui.Style.PRIMARY, Theme.bold(15))) startWave();

        int slot = powerBar.render(g, ui, x, SY + 132, w, aiming, frameDt);
        if (slot >= 0) usePower(slot);
        buildPanel.render(g, ui, x, SY + 132 + PowerBar.HEIGHT + 8, w, 704);
    }

    // ================================================================== bottom strips

    private void drawSynergies(Graphics2D g, Ui ui) {
        List<Synergies.Status> list = new ArrayList<>();
        for (Synergies.Status st : battle.synergies().statuses()) if (st.count() > 0) list.add(st);
        list.sort((a, b) -> a.active() != b.active() ? (a.active() ? -1 : 1) : Double.compare(b.count() / (double) b.needed(), a.count() / (double) a.needed()));
        double y = 680, h = 28;
        if (list.isEmpty()) {
            Draw.textLeftMid(g, "Synergies appear as you build towers that share a tag.", BX, y + h / 2, Theme.font(13), Theme.TEXT_FAINT);
            return;
        }
        // full names while they fit, then first words, then three letters
        int detail = 2;
        for (; detail > 0; detail--) {
            double total = 0;
            for (Synergies.Status st : list) total += chipWidth(g, st, detail) + 6;
            if (total <= BW) break;
        }
        double x = BX;
        for (int i = 0; i < list.size(); i++) {
            Synergies.Status st = list.get(i);
            double w = chipWidth(g, st, detail);
            if (x + w > BX + BW - (i < list.size() - 1 ? 34 : 0)) {
                Draw.textLeftMid(g, "+" + (list.size() - i), x + 4, y + h / 2, Theme.bold(12), Theme.TEXT_DIM);
                break;
            }
            synergyChip(g, ui, st, detail, x, y, w, h);
            x += w + 6;
        }
    }

    private static String chipLabel(Synergies.Status st, int detail) {
        String name = st.def().name();
        name = Lang.t(name); // shorten the translated name, not the English one
        if (detail == 1) name = name.contains(" ") ? name.substring(0, name.indexOf(' ')) : name;
        if (detail == 0) name = name.substring(0, Math.min(3, name.length()));
        boolean maxed = st.tier() == st.def().tiers().size() - 1;
        return name + " " + (maxed ? st.count() + (detail == 2 ? " · MAX" : "!") : st.count() + "/" + st.needed());
    }

    private static double chipWidth(Graphics2D g, Synergies.Status st, int detail) {
        return Math.ceil(Draw.width(g, chipLabel(st, detail), Theme.bold(12)) + (detail == 0 ? 12 : 18));
    }

    private static void synergyChip(Graphics2D g, Ui ui, Synergies.Status st, int detail, double x, double y, double w, double h) {
        SynergyDef d = st.def();
        boolean hover = ui.hover(x, y, w, h);
        Widgets.slot(g, x, y, w, h, st.active() ? 0xF2C14E : 0x5A4C5C, hover);
        if (st.active()) Widgets.rect(g, x + 4, y + 4, w - 8, h - 8, 0x4A3818);
        Draw.textCentered(g, chipLabel(st, detail), x + w / 2, y + h / 2, Theme.bold(12), st.active() ? Theme.GOLD : Theme.TEXT_DIM);
        if (!hover) return;
        List<String> lines = new ArrayList<>();
        if (!d.requiresAll().isEmpty()) lines.add("Requires one tower of each: " + String.join(", ", d.requiresAll()));
        else lines.add("Counts towers tagged \"" + d.tag() + "\" on the field.");
        for (int i = 0; i < d.tiers().size(); i++) {
            SynergyDef.Tier tier = d.tiers().get(i);
            lines.add((i <= st.tier() ? "+ " : "   ") + (d.requiresAll().isEmpty() ? "(" + tier.count() + ") " : "") + tier.description());
        }
        ui.tooltip(d.name(), Theme.GOLD, lines);
    }

    // ================================================================== overlays

    /** Area C: the run map (view only) and the Collection (read only), opened from the pause menu. */
    private RunMenu views;

    private void drawPauseMenu(Graphics2D g, Ui ui) {
        if (views == null) views = new RunMenu(app);
        if (views.cover(g, ui, 1 / 60.0)) return;
        g.setColor(new Color(10, 5, 12, 180));
        g.fillRect(0, 0, 1280, 720);
        double w = 380, h = 384 + 54, x = 640 - w / 2, y = 360 - h / 2, bx = x + 40, bw = w - 80;
        Draw.panel(g, x, y, w, h);
        Draw.shadowText(g, "Paused", 640, y + 40, Theme.title(30), Theme.TEXT);
        views.viewButtons(ui, bx, y + 346, bw, 44);
        boolean escape = ui.in.keyPressed(KeyEvent.VK_ESCAPE) && !menuJustOpened;
        menuJustOpened = false;
        if (ui.button("Resume", bx, y + 76, bw, 44, true, Ui.Style.PRIMARY) || escape) {
            menuOpen = false;
            confirmAbandon = false;
        }
        if (ui.button("Settings", bx, y + 130, bw, 44, true)) app.openSettings();
        if (ui.button("How to play  [-]", bx, y + 184, bw, 44, true)) app.toggleHelp();
        if (ui.button("Save & quit to menu", bx, y + 238, bw, 44, true)) app.toMainMenu();
        if (ui.button(confirmAbandon ? "Click again to abandon" : "Abandon run", bx, y + 292, bw, 44, true, Ui.Style.DANGER)) {
            if (confirmAbandon) {
                run.abandon();
                app.showRunPhase();
            }
            confirmAbandon = true;
        }
        Draw.textCentered(g, "Quitting mid-battle restarts this battle.", 640, y + h - 22, Theme.font(12), Theme.TEXT_FAINT);
    }

    private void drawEndOverlay(Graphics2D g, Ui ui) {
        double a = Math.min(1, (endTimer - 0.8) * 3);
        g.setColor(new Color(10, 5, 12, (int) (170 * a)));
        g.fillRect(0, 0, 1280, 720);
        boolean won = battle.state() == Battle.State.WON;
        double w = 460, h = 270, x = 640 - w / 2, y = 340 - h / 2;
        Draw.panel(g, x, y, w, h, Theme.PANEL, won ? Theme.GOLD : Theme.HP);
        Draw.shadowText(g, won ? "Victory!" : "Your base has fallen", 640, y + 46, Theme.title(34), won ? Theme.GOLD : Theme.HP);
        var r = battle.result();
        int lost = Math.max(0, battle.config().hp() - r.hp());
        Draw.textCentered(g, r.kills() + " enemies defeated  ·  " + r.leaks() + " leaked  ·  " + lost + " HP lost", 640, y + 96, Theme.font(15), Theme.TEXT_DIM);
        Draw.textCentered(g, Math.round(r.damage()) + " total damage in " + Math.round(r.ticks() * Battle.DT) + "s", 640, y + 122, Theme.font(15), Theme.TEXT_DIM);
        String label = won ? "Claim rewards" : "See results";
        if (ui.button(label, 640 - 120, y + h - 80, 240, 50, true, won ? Ui.Style.PRIMARY : Ui.Style.DANGER, Theme.bold(17))
                || ui.in.keyPressed(KeyEvent.VK_ENTER)) {
            run.finishBattle(r);
            app.showRunPhase();
        }
    }
}
