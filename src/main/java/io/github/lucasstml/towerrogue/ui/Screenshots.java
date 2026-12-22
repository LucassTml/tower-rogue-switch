package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.BattleResult;
import io.github.lucasstml.towerrogue.content.CharacterDef;
import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.content.EncounterKind;
import io.github.lucasstml.towerrogue.content.SkinDef;
import io.github.lucasstml.towerrogue.core.SeedCodec;
import io.github.lucasstml.towerrogue.core.Stats;
import io.github.lucasstml.towerrogue.meta.Profile;
import io.github.lucasstml.towerrogue.meta.TowerMastery;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunPhase;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.run.Snapshot;
import io.github.lucasstml.towerrogue.tools.AutoPlayer;
import io.github.lucasstml.towerrogue.ui.screens.BattleScreen;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * Renders screens to PNG without a window: {@code --screenshot <screen> <out.png> [seconds] [act] [mouseX] [mouseY]}.
 * Screens: menu heroes loadout map battle elite boss reward bossreward shop event rest victory
 * defeat achievements collection sanctum settings help. Uses a throwaway save folder.
 *
 * <p>System properties: {@code shot.unlock} = none | half (default) | all, {@code shot.hero} = hero
 * id of the run, {@code shot.script} = steps run before the picture is taken, separated by ";":
 * {@code shot.dev} = true opens with dev mode unlocked. {@code click x y}, {@code move x y}, {@code wheel n}, {@code key <VK code>}, {@code type text}, {@code wait seconds}.
 */
public final class Screenshots {
    private Screenshots() {
    }

    public static int run(Content content, String[] a) throws Exception {
        String what = a[1];
        double seconds = a.length > 3 ? Double.parseDouble(a[3]) : 1;
        int act = a.length > 4 ? Integer.parseInt(a[4]) : 1;
        System.setProperty("java.awt.headless", "true");
        System.setProperty("towerrogue.home", Files.createTempDirectory("towerrogue-shot").toString());
        Input input = new Input();
        App app = new App(content, input);
        var p = app.profile;
        String unlock = System.getProperty("shot.unlock", "half");
        if (!unlock.equals("none")) fillProfile(p, content, unlock.equals("all"));
        app.settings.dev = Boolean.getBoolean("shot.dev"); // throwaway profile only; the game asks for the password
        switch (what) {
            case "menu" -> { }
            case "settings" -> app.openSettings();
            case "help" -> app.toggleHelp();
            case "heroes" -> app.toCharacterSelect();
            case "achievements" -> app.toAchievements();
            case "collection" -> app.toCollection();
            case "sanctum" -> app.toSanctum();
            case "history" -> {
                sampleRuns(app);
                app.toHistory();
            }
            case "devprofile" -> {
                app.settings.dev = true;
                app.toDevProfile();
            }
            default -> {
                app.newRun(12345 + act, 0, System.getProperty("shot.hero", "warden"));
                prepare(app, content, what, act);
                app.showRunPhase();
            }
        }
        settle(app, input);
        if (app.currentScreen() instanceof BattleScreen bs) {
            Battle b = bs.battle();
            AutoPlayer bot = new AutoPlayer(b);
            for (int i = 0; i < seconds * 60 && b.state() != Battle.State.WON && b.state() != Battle.State.LOST; i++) {
                bot.think();
                app.update(1 / 60.0);
            }
        } else {
            for (int i = 0; i < seconds * 60; i++) step(app, input);
        }
        if (a.length > 6) {
            input.mx = Double.parseDouble(a[5]);
            input.my = Double.parseDouble(a[6]);
        }
        runScript(app, input, System.getProperty("shot.script", ""));
        ImageIO.write(frame(app), "png", new File(a[2]));
        System.out.println("wrote " + a[2]);
        return 0;
    }

    /** Gives the newest recorded runs the details the match history shows (screenshot fixture). */
    private static void sampleRuns(App app) {
        Content c = app.content;
        var h = app.profile.history;
        for (int i = 0; i < Math.min(4, h.size()); i++) {
            Profile.HistoryEntry e = h.get(i);
            List<io.github.lucasstml.towerrogue.run.Snapshot> line = new java.util.ArrayList<>();
            long kills = 0, damage = 0, leaks = 0;
            int hp = 60, gold = 120, act = 1;
            for (int f = 0; f <= e.floors(); f++) {
                if (f > 0 && f % 10 == 0) act++;
                kills += 20 + f * 3;
                damage += 1500L * (f + 1);
                if (f % 4 == 3) leaks++;
                hp = Math.max(5, Math.min(70, hp + (f % 5 == 0 ? 9 : -3)));
                gold = Math.max(0, gold + (f % 3 == 0 ? -80 : 45));
                line.add(new io.github.lucasstml.towerrogue.run.Snapshot(act, f % 10, f == 0 ? "Start" : f % 10 == 9 ? "Boss" : "Combat",
                        hp, 70, gold, kills, damage, leaks, 1 + f / 3, 2 + f / 4, f * 95L));
            }
            List<String> relics = c.relics().stream().skip(i * 5L).limit(6 + e.floors() / 4).map(r -> r.id()).toList();
            List<String> towers = c.towers().stream().skip(i * 3L).limit(5 + e.floors() / 8).map(t -> t.id()).toList();
            List<String> powers = c.powers().stream().skip(i).limit(2).map(w -> w.id()).toList();
            List<String> biomes = c.acts().stream().map(a -> a.id()).limit(4).toList();
            h.set(i, new Profile.HistoryEntry(e.seed(), e.difficulty(), e.won(), e.act(), e.floors(), e.essence(), e.date(), e.character(),
                    e.kills(), e.damage(), e.seconds(), false, new Profile.RunDetail(relics, towers, powers, biomes, line,
                    3, "", leaks, e.won() ? 3 : act - 1)));
        }
    }

    private static void fillProfile(Profile p, Content content, boolean all) {
        int part = all ? 1 : 2;
        content.towers().stream().limit((content.towers().size() + 1L) / part).forEach(t -> p.unlocked.add(t.id()));
        content.relics().stream().limit((content.relics().size() + 1L) / part).forEach(t -> p.unlocked.add(t.id()));
        content.powers().stream().limit((content.powers().size() + 1L) / part).forEach(t -> p.unlocked.add(t.id()));
        content.characters().stream().limit(Math.max(1, content.characters().size() * (all ? 3L : 2L) / 3)).forEach(t -> p.unlocked.add(t.id()));
        content.achievements().stream().limit((content.achievements().size() + 1L) / part).forEach(t -> p.achievements.add(t.id()));
        p.essence = all ? 12480 : 240;
        p.totalEssence = all ? 45210 : 1310;
        p.maxDifficulty = all ? content.balance().maxDifficulty() : 2;
        int runs = all ? Profile.HISTORY_SIZE : 9;
        List<String> heroes = content.characters().stream().map(CharacterDef::id).filter(p.unlocked::contains).toList();
        for (int i = 0; i < runs; i++) {
            String hero = heroes.get(i * 7 % heroes.size());
            boolean won = i % 4 == 1;
            int floors = won ? 27 : 4 + i * 5 % 20;
            p.history.add(new Profile.HistoryEntry(SeedCodec.encode(991L * (i + 3)), i % 4, won, 1 + floors / 10, floors,
                    floors * 4 + (won ? 70 : 0), "2026-11-" + (30 - i % 29), hero, floors * 61L, floors * 4100L, floors * 95L));
            p.stats.add("runs." + hero, 1);
            if (won) p.stats.add("wins." + hero, 1);
        }
        p.runs = runs;
        p.wins = (runs + 2) / 4;
        p.bestFloor = 27;
        p.totalKills = runs * 800;
        p.bossesKilled = runs * 2;
        p.stats.add("battles.won", runs * 9L);
        p.stats.add("crits", runs * 310L);
        p.stats.add("gold.earned", runs * 640L);
        int i = 0;
        for (var t : content.towers()) if (i++ % 2 == 0) p.stats.add("damage.tower." + t.id(), 91000L / i);
        i = 0;
        // every stage of tower mastery, from untouched to gold
        for (var t : content.towers()) {
            long xp = new long[]{1100, 0, 420, 2900, 150, 5300}[i++ % 6];
            if (xp > 0) p.towerXp.put(t.id(), xp);
            for (int k = SkinDef.COUNT; k > 0 && i % 2 == 1; k--) if (TowerMastery.equip(p, t.id(), k)) break;
        }
        i = 0;
        for (var e : content.enemies()) if (all || i++ % 2 == 0) p.stats.add("kill.enemy." + e.id(), e.boss() ? 3 : 140);
        if (all) for (var c : content.characters()) p.mastery.put(c.id(), c.mastery().size());
        content.perks().stream().limit(all ? 99 : 4).forEach(k -> p.perks.put(k.id(), all ? k.maxLevel() : 1));
    }

    /** Plays mouse and keyboard steps through the real input path. */
    private static void runScript(App app, Input input, String script) {
        java.awt.Component source = new java.awt.Canvas();
        for (String step : script.split(";")) {
            String[] w = step.trim().split("\\s+");
            switch (w[0]) {
                case "click", "move" -> {
                    int x = Integer.parseInt(w[1]), y = Integer.parseInt(w[2]);
                    input.mouseMoved(new MouseEvent(source, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false, 0));
                    if (w[0].equals("click")) {
                        input.mousePressed(new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
                        input.mouseReleased(new MouseEvent(source, MouseEvent.MOUSE_RELEASED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
                    }
                    poll(app, input);
                }
                case "key" -> {
                    int vk = Integer.parseInt(w[1]);
                    input.keyPressed(new KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, vk, KeyEvent.CHAR_UNDEFINED));
                    input.keyReleased(new KeyEvent(source, KeyEvent.KEY_RELEASED, 0, 0, vk, KeyEvent.CHAR_UNDEFINED));
                    poll(app, input);
                }
                case "type" -> {
                    for (char ch : w[1].toCharArray()) {
                        input.keyTyped(new KeyEvent(source, KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, ch));
                    }
                    poll(app, input);
                }
                case "wheel" -> {
                    input.mouseWheelMoved(new MouseWheelEvent(source, MouseEvent.MOUSE_WHEEL, 0, 0, 0, 0, 0, false,
                            MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, Integer.parseInt(w[1])));
                    poll(app, input);
                }
                case "wait" -> {
                    for (int i = 0; i < Double.parseDouble(w[1]) * 60; i++) step(app, input);
                }
                default -> { }
            }
        }
    }

    private static void poll(App app, Input input) {
        step(app, input);
        for (int i = 0; i < 30; i++) step(app, input);
    }

    private static void step(App app, Input input) {
        input.poll(1, 0, 0);
        app.update(1 / 60.0);
        frame(app);
    }

    private static void prepare(App app, Content content, String what, int act) {
        RunController run = app.run();
        RunState s = run.state();
        if (what.equals("loadout")) return;
        run.acceptLoadout();
        if (what.equals("event")) { // shot.event = an event id instead of the blessing, shot.gold = gold in hand
            String id = System.getProperty("shot.event");
            if (id != null) {
                s.eventId = content.event(id).id();
                s.eventLog.clear();
                s.eventResolved = false;
                s.gold = Integer.getInteger("shot.gold", 120);
            }
            return;
        }
        run.chooseEvent(0);
        run.continueEvent();
        int i = 0;
        for (var t : content.towers()) if (i++ % 3 == 0 && s.blueprints.size() < 9) run.gainTower(t.id());
        i = 0;
        for (var r : content.relics()) if (i++ % 5 == 0 && s.relics.size() < 14) run.gainRelic(r.id());
        for (var w : content.powers()) if (s.powers.size() < run.powerSlots()) run.gainPower(w.id());
        s.act = Math.min(act, content.actCount());
        s.gold = 330;
        switch (what) {
            case "battle" -> s.phase = RunPhase.BATTLE;
            case "elite" -> {
                s.battleKind = EncounterKind.ELITE;
                s.phase = RunPhase.BATTLE;
            }
            case "boss" -> {
                s.battleKind = EncounterKind.BOSS;
                s.phase = RunPhase.BATTLE;
            }
            case "reward", "bossreward" -> {
                s.battleKind = what.equals("reward") ? EncounterKind.ELITE : EncounterKind.BOSS;
                s.phase = RunPhase.BATTLE;
                Stats st = new Stats();
                for (var b : s.blueprints) st.add("waves.tower." + b.towerId, 130);
                run.finishBattle(new BattleResult(true, 41, 90, 2, 5400, 1, false, 5, 9000, st));
            }
            case "shop", "rest" -> {
                for (int seed = 0; seed < 400; seed++) {
                    for (var n : run.map().nodes()) {
                        if (n.type.name().equalsIgnoreCase(what)) {
                            for (var q : run.map().parentsOf(n)) {
                                s.currentNode = q.id;
                                if (run.chooseNode(n.id)) return;
                            }
                        }
                    }
                }
            }
            case "crossroads", "doormap", "ending" -> { // the route beyond act 4; shot.ending = heaven | hell | lore | true
                s.pathUnlocks.addAll(content.paths().unlocks());
                s.keys.add(io.github.lucasstml.towerrogue.run.Paths.GATE_HALF);
                s.finalAct = s.act;
                if (what.equals("doormap")) {
                    for (var n : run.map().nodes()) {
                        if (n.type.name().equals("ELITE") && s.gatekeeperNode < 0) s.gatekeeperNode = n.id;
                        if (n.type.name().equals("EVENT") && s.lockedDoorNode < 0) s.lockedDoorNode = n.id;
                    }
                } else if (what.equals("crossroads")) {
                    s.doors.addAll(io.github.lucasstml.towerrogue.run.Paths.doorsAfter(content, s, s.act));
                    s.phase = RunPhase.CROSSROADS;
                } else {
                    s.ending = System.getProperty("shot.ending", "heaven");
                    s.phase = RunPhase.VICTORY;
                    app.finishForScreenshot();
                }
            }
            case "victory", "defeat" -> {
                long kills = 0, dmg = 0;
                for (int k = 1; k <= 24; k++) {
                    kills += 20 + k * 4;
                    dmg += 900L * k + (k % 5) * 700;
                    String label = k % 8 == 0 ? "Boss" : k % 5 == 0 ? "Elite" : k % 4 == 0 ? "Merchant" : "Combat";
                    s.timeline.add(new Snapshot(1 + (k - 1) / 8, 1 + (k - 1) % 8, label, 50 - (k * 7) % 31, 50 + k / 6,
                            60 + (k * 53) % 240, kills, dmg, k * 2L, 1 + k / 3, 4 + k / 4, k * 95L));
                }
                int j = 0;
                for (var b : s.blueprints) s.stats.add("damage.tower." + b.towerId, 24000 / ++j);
                for (String t : new String[]{"physical", "fire", "frost", "arcane", "poison"}) s.stats.add("damage.type." + t, 9000 + t.hashCode() % 5000);
                s.stats.add("seconds", 2280);
                j = 0;
                for (var b : s.blueprints) {
                    long xp = 380 - 34L * j++;
                    s.towerXp.put(b.towerId, xp);
                    app.profile.towerXp.merge(b.towerId, xp, Long::sum);
                }
                s.kills = (int) kills;
                s.damage = dmg;
                s.floorsCleared = 24;
                s.bossesKilled = 3;
                s.elitesKilled = 5;
                s.phase = what.equals("victory") ? RunPhase.VICTORY : RunPhase.DEFEAT;
                run.abandon();
                app.finishForScreenshot();
            }
            default -> { }
        }
    }

    /** Lets the cross-fade finish. */
    private static void settle(App app, Input input) {
        for (int i = 0; i < 40; i++) frame(app);
    }

    private static BufferedImage frame(App app) {
        double scale = Double.parseDouble(System.getProperty("shot.scale", "1"));
        BufferedImage img = new BufferedImage((int) Math.round(GameApp.WIDTH * scale), (int) Math.round(GameApp.HEIGHT * scale), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(scale, scale);
        GameApp.applyHints(g);
        app.renderFrame(g, 1 / 60.0);
        g.dispose();
        return img;
    }
}
