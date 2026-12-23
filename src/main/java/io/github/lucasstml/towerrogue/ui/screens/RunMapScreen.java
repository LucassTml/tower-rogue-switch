package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.content.ActDef;
import io.github.lucasstml.towerrogue.content.EnemyDef;
import io.github.lucasstml.towerrogue.content.NodeType;
import io.github.lucasstml.towerrogue.content.OmenDef;
import io.github.lucasstml.towerrogue.content.RelicSetDef;
import io.github.lucasstml.towerrogue.core.SeedCodec;
import io.github.lucasstml.towerrogue.content.PathDef;
import io.github.lucasstml.towerrogue.run.Paths;
import io.github.lucasstml.towerrogue.run.RunController;
import io.github.lucasstml.towerrogue.run.RunMap;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Art;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Screen;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Sprites;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The branching act map, drawn as trails through the biome: choose the next node. */
public final class RunMapScreen implements Screen {
    private static final int X = 318, Y = 56, W = 644, H = 652, IN = 8;
    private static final double CX = 640, COL_W = 136, BOTTOM = 644, TOP = 242, BOSS_Y = 132;
    private static final int INK = Widgets.INK;

    private final App app;
    private final RunController run;
    private final Land land;
    private double time;
    private boolean menuOpen;
    private boolean confirmAbandon;
    /** Non-null when opened from a run menu to look at the map only; Back calls it. */
    private final Runnable back;
    private final RunMenu views;

    public RunMapScreen(App app) {
        this(app, null);
    }

    /** {@code back} != null: view only (from a run menu, a battle too), nothing can be chosen. */
    RunMapScreen(App app, Runnable back) {
        this.app = app;
        this.run = app.run();
        this.back = back;
        this.views = back == null ? new RunMenu(app) : null;
        this.land = land(app);
    }

    @Override
    public void update(double dt) {
        time += dt;
    }

    private double nx(RunMap.Node n) {
        return nx(run, n);
    }

    private double ny(RunMap.Node n) {
        return ny(run, n);
    }

    private static double nx(RunController run, RunMap.Node n) {
        if (n.type == NodeType.BOSS) return CX;
        int width = run.map().width();
        double column = Math.min(COL_W, COL_W * 4 / (width - 1));
        return CX + (n.col - (width - 1) / 2.0) * column + n.jitterX * column * 0.45;
    }

    private static double ny(RunController run, RunMap.Node n) {
        if (n.type == NodeType.BOSS) return BOSS_Y;
        int last = Math.max(1, run.map().floors() - 1);
        return BOTTOM - n.floor * (BOTTOM - TOP) / last + n.jitterY * 26;
    }

    @Override
    public void render(Graphics2D g, Ui ui, double frameDt) {
        if (views != null && views.cover(g, ui, frameDt)) return;
        RunState s = run.state();
        ActDef act = run.biome();
        Widgets.background(g, time, Theme.rgb(act.theme().accent()));
        Draw.panel(g, X, Y, W, H);
        Widgets.rect(g, X + IN - 2, Y + IN - 2, W - 2 * IN + 4, H - 2 * IN + 4, INK);
        g.drawImage(land.picture(), X + IN, Y + IN, null);

        ui.setBlocked(menuOpen);
        Widgets.runHud(g, ui, app, "Act " + s.act + ": " + act.name());
        drawLeftPanel(g, ui, s, act);
        drawRightPanel(g, ui, s);
        drawMap(g, ui, s);
        ui.setBlocked(false);

        boolean escape = ui.in.keyPressed(KeyEvent.VK_ESCAPE);
        if (back != null) {
            Draw.shadowText(g, "Viewing the map", CX, 686, Theme.bold(15), Theme.GOLD);
            if (ui.button("Back", 24, 680, 100, 30, true, Ui.Style.PRIMARY) || escape) back.run();
            return;
        }
        if (menuOpen) drawMenu(g, ui, escape);
        else if (escape) menuOpen = true;
    }

    // ================================================================== landscape

    private static Land current;

    /**
     * The landscape of the current act. It stays the same for the whole act and takes long to paint, which froze the game
     * each time the map opened: so it is painted once, in the background, as soon as the act is known.
     */
    private static Land land(App app) {
        RunController run = app.run();
        if (current == null || !current.fits(run)) {
            current = new Land(app);
            Thread t = new Thread(current, "land");
            t.setDaemon(true);
            t.start();
        }
        return current;
    }

    /** What every screen has behind it. */
    public static void backdrop() {
        Widgets.backdrop();
    }

    /** For any screen of a run: the map is probably next. */
    public static void prepare(App app) {
        if (app.run().map() != null) land(app);
    }

    /** Darkened biome ground with trails worn along every edge of the graph and some scenery off the trails. */
    private static final class Land implements Runnable {
        private final RunMap map;
        private final ActDef biome;
        private final String boss;
        private final long seed;
        private final int act, accent;
        private final List<double[]> edges = new ArrayList<>();
        private BufferedImage picture;
        private Throwable problem;

        /** Notes everything the painting needs, because the run goes on meanwhile. */
        Land(App app) {
            RunController run = app.run();
            map = run.map();
            biome = run.biome();
            boss = run.bossId();
            seed = run.state().seed;
            act = run.state().act;
            accent = app.content.enemy(boss).color();
            for (RunMap.Node n : run.map().nodes()) {
                for (int id : n.next) {
                    RunMap.Node m = run.map().node(id);
                    double ax = (nx(run, n) - X - IN) / 2, bx = (nx(run, m) - X - IN) / 2;
                    edges.add(new double[]{ax, (ny(run, n) - Y - IN) / 2, bx, (ny(run, m) - Y - IN) / 2, Math.min(ax, bx), Math.max(ax, bx)});
                }
            }
        }

        boolean fits(RunController run) {
            return map == run.map() && biome == run.biome() && seed == run.state().seed && act == run.state().act && boss.equals(run.bossId());
        }

        @Override
        public void run() {
            BufferedImage done = null;
            Throwable failed = null;
            try {
                PixelBuffer b = new PixelBuffer(W - 2 * IN, H - 2 * IN);
                paint(b);
                done = b.image();
            } catch (Throwable t) {
                failed = t;
            }
            synchronized (this) {
                picture = done;
                problem = failed;
                notifyAll();
            }
        }

        /** Waits if it is not ready yet. */
        synchronized BufferedImage picture() {
            while (picture == null && problem == null) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    problem = e;
                }
            }
            if (picture == null) throw new IllegalStateException("The map could not be painted", problem);
            return picture;
        }

        private void paint(PixelBuffer b) {
            List<Strip> tiles = GroundPainter.sample(biome);
            Strip ground = tiles.get(0), path = tiles.get(1);
            Random rnd = new Random(seed * 31 + act);
            int plain = Math.max(1, ground.frames / 2);
            for (int y = 0; y < b.h; y += 60) {
                for (int x = 0; x < b.w; x += 60) b.blit(ground, rnd.nextInt(10) == 0 ? rnd.nextInt(ground.frames) : rnd.nextInt(plain), x, y, 2, false, 0, 0, 256);
            }
            b.veil(INK, 118);

            double[] near = new double[b.w / 2 * (b.h / 2)];
            for (int y = 0; y < b.h / 2; y++) {
                double sway = Math.sin(y * 0.16) * 1.6;
                for (int x = 0; x < b.w / 2; x++) {
                    double best = 1e9;
                    // a slow wobble keeps the trails from looking ruled
                    double px = x + sway, py = y + Math.sin(x * 0.13) * 1.6;
                    for (double[] e : edges) {
                        // Farther than 12 is far enough for everything below
                        if (py < e[3] - 12 || py > e[1] + 12 || px < e[4] - 12 || px > e[5] + 12) continue;
                        double vx = e[2] - e[0], vy = e[3] - e[1];
                        double t = Math.max(0, Math.min(1, ((px - e[0]) * vx + (py - e[1]) * vy) / (vx * vx + vy * vy)));
                        double dx = px - e[0] - vx * t, dy = py - e[1] - vy * t;
                        best = Math.min(best, dx * dx + dy * dy);
                    }
                    best = Math.sqrt(best) + ((x * 7 + y * 13) % 5 - 2) * 0.22;
                    near[y * (b.w / 2) + x] = best;
                    if (best < 4) {
                        int c = path.argb(x / 30 * 7 + y / 30 * 3, x % 30, y % 30) & 0xFFFFFF;
                        b.rect(x * 2, y * 2, 2, 2, PixelBuffer.mix(c, INK, best < 3 ? 50 : 110), 256);
                    } else if (best < 5.2) {
                        b.rect(x * 2, y * 2, 2, 2, INK, 130);
                    }
                }
            }

            Strip props = Strip.load("tiles/" + biome.id() + "_props", 30);
            if (props != null) {
                for (int tries = 0, placed = 0; tries < 400 && placed < 26; tries++) {
                    int x = rnd.nextInt(b.w / 2 - 30), y = rnd.nextInt(b.h / 2 - 30);
                    double free = 1e9;
                    for (int k = 0; k < 9; k++) free = Math.min(free, near[Math.min(near.length - 1, (y + 4 + k / 3 * 11) * (b.w / 2) + x + 4 + k % 3 * 11)]);
                    if (free < 11 || y < 84 && Math.abs(x + 15 - b.w / 4) < 60) continue;
                    b.ellipse(x * 2 + 30, y * 2 + 50, 22, 7, INK, 90, false);
                    b.blit(props, rnd.nextInt(props.frames), x * 2, y * 2, 2, rnd.nextBoolean(), INK, 84, 256);
                    for (int j = Math.max(0, y - 10); j < Math.min(b.h / 2, y + 36); j++) {
                        for (int i = Math.max(0, x - 10); i < Math.min(b.w / 2, x + 36); i++) near[j * (b.w / 2) + i] = 0;
                    }
                    placed++;
                }
            }
            // the boss casts its gloom over the top of the map
            for (int y = 0; y < 200; y += 2) {
                for (int x = 0; x < b.w; x += 2) {
                    double d = Math.hypot((x - b.w / 2.0) / 1.7, y - (BOSS_Y - Y - IN)) / 120;
                    if (d < 1) b.rect(x, y, 2, 2, PixelBuffer.mix(accent, INK, 150), (int) (170 * (1 - d)) + ((x + y) / 2 % 2) * 8);
                }
            }
            for (int i = 0; i < 6; i++) {
                int a = 120 - i * 20, d = i * 8;
                b.rect(0, d, b.w, 8, INK, a);
                b.rect(0, b.h - d - 8, b.w, 8, INK, a);
                b.rect(d, 0, 8, b.h, INK, a);
                b.rect(b.w - d - 8, 0, 8, b.h, INK, a);
            }
        }
    }

    // ================================================================== nodes

    private void drawMap(Graphics2D g, Ui ui, RunState s) {
        RunMap map = run.map();
        List<RunMap.Node> reachable = run.reachableNodes();
        for (RunMap.Node n : map.nodes()) {
            for (int id : n.next) {
                RunMap.Node m = map.node(id);
                if (s.visited.contains(n.id) && s.visited.contains(m.id)) steps(g, nx(n), ny(n), nx(m), ny(m), 0xF2BF4C, 0, 1);
                else if (n.id == s.currentNode && reachable.contains(m)) steps(g, nx(n), ny(n), nx(m), ny(m), 0xFFF0C0, (time * 1.6) % 1, 0.9);
            }
        }
        RunMap.Node hovered = null;
        for (RunMap.Node n : map.nodes()) {
            double r = n.type == NodeType.BOSS ? 54 : 23;
            if (n.type == NodeType.BOSS) boss(g, nx(n), ny(n), reachable.contains(n));
            else medal(g, n, s, reachable.contains(n));
            if (ui.hover(nx(n) - r, ny(n) - r, r * 2, r * 2)) hovered = n;
            if (back == null && reachable.contains(n)) ui.focus.main(nx(n) - r, ny(n) - r, r * 2, r * 2);
        }
        hero(g, map, s);
        label(g, map.title());
        routeMarks(g, ui, s);

        if (hovered != null) {
            boolean canGo = reachable.contains(hovered), boss = hovered.type == NodeType.BOSS;
            EnemyDef b = app.content.enemy(run.bossId());
            List<String> lines = new ArrayList<>();
            if (boss && !b.description().isEmpty()) lines.add(b.description());
            lines.add(describe(hovered.type));
            if (hovered.id == s.gatekeeperNode) lines.add("The Gatekeeper waits here. He carries half of a key.");
            if (hovered.id == s.lockedDoorNode) lines.add("A door stands here, attached to nothing.");
            lines.add(canGo && back == null ? "+ Click to travel here." : canGo ? "You can travel here next." : s.visited.contains(hovered.id) ? "You have been here." : "Not reachable from your position.");
            ui.tooltip(boss ? b.name() : hovered.type.label, nodeColor(hovered.type), lines);
            if (canGo && back == null && ui.clicked(nx(hovered) - 54, ny(hovered) - 54, 108, 108)) {
                if (run.chooseNode(hovered.id)) app.showRunPhase();
            }
        }
        if (s.currentNode < 0 && back == null) Draw.shadowText(g, "Choose a starting point", CX, 686, Theme.bold(15), Theme.GOLD);
    }

    /** Footprints between two nodes. */
    private static void steps(Graphics2D g, double x1, double y1, double x2, double y2, int rgb, double phase, double alpha) {
        double len = Math.hypot(x2 - x1, y2 - y1), ux = (x2 - x1) / len, uy = (y2 - y1) / len;
        int i = 0;
        for (double d = 30 + phase * 12; d < len - 26; d += 12, i++) {
            int x = (int) (x1 + ux * d) / 2 * 2, y = (int) (y1 + uy * d) / 2 * 2;
            g.setColor(Theme.alpha(INK, alpha * 0.8));
            g.fillRect(x - 4, y - 4, 8, 8);
            g.setColor(Theme.alpha(rgb, alpha));
            g.fillRect(x - 2, y - 2, 4, 4);
        }
    }

    private void medal(Graphics2D g, RunMap.Node n, RunState s, boolean canGo) {
        double x = Math.round(nx(n)), y = Math.round(ny(n)), r = 22;
        boolean visited = s.visited.contains(n.id), current = n.id == s.currentNode;
        Color c = nodeColor(n.type);
        if (canGo) Draw.circle(g, x, y, r + 8 + 4 * Math.sin(time * 4), Theme.alpha(c, 0.3));
        Draw.circle(g, x, y + 4, r + 2, new Color(10, 6, 10, 150));
        Draw.circle(g, x, y, r + 2, Theme.INK);
        Draw.circle(g, x, y, r, canGo || current ? c : Theme.shade(c, visited ? 0.45 : 0.6));
        Draw.circle(g, x, y, r - 3, visited ? Theme.shade(c, 0.28) : canGo ? new Color(0x4A3830) : new Color(0x2E2422));
        if (!current) Icons.node(g, n.type, x, y, 24, canGo ? c : visited ? Theme.alpha(Theme.TEXT, 0.45) : Theme.alpha(c, 0.8));
        if (n.id == s.gatekeeperNode && !visited) PathArt.keyHalf(g, x + 22, y - 20, 3, true, true);
        if (n.id == s.lockedDoorNode && !visited) PathArt.door(g, x + 22, y - 6, 2, 0xC9A04A, false, time);
    }

    /** The door beyond the boss (when this act may end at a Crossroads) and the key halves held. */
    private void routeMarks(Graphics2D g, Ui ui, RunState s) {
        var paths = app.content.paths();
        List<PathDef.Door> into = paths.doorsInto(s.act + 1);
        if (s.act == s.finalAct && !into.isEmpty()) {
            List<String> shown = Paths.doorsAfter(app.content, s, s.act);
            boolean open = false;
            List<String> lines = new ArrayList<>();
            for (PathDef.Door d : into) {
                boolean o = shown.contains(d.id()) && Paths.open(app.content, s, d);
                open |= o;
                if (o) lines.add("+ " + d.name() + ": open");
                else if (Paths.known(s, d) && d.keys()) lines.add(d.name() + ": needs both key halves (" + s.keys.size() + "/2)");
                else lines.add(d.name() + ": " + d.locked());
            }
            if (shown.isEmpty()) lines.add(0, "Past this boss lies a door you cannot open yet.");
            else lines.add(0, "Beat the boss to reach the Crossroads.");
            double dx = CX + 150, db = BOSS_Y + 52;
            PathArt.door(g, dx, db, 3, open ? into.get(0).color() : 0x6E6266, open, time);
            if (ui.hover(dx - 24, db - 66, 48, 66)) ui.tooltip(open ? "A door beyond the boss" : "A locked door", open ? Theme.GOLD : Theme.TEXT_DIM, lines);
        }
        if (Paths.keyHunt(app.content, s)) {
            double kx = X + W - 74, ky = Y + 40;
            Draw.panel(g, kx - 52, ky - 22, 104, 44);
            PathArt.keys(g, kx, ky, 3, s.keys);
            if (ui.hover(kx - 52, ky - 22, 104, 44)) {
                ui.tooltip("Key halves " + s.keys.size() + "/2", List.of("One is carried by the Gatekeeper, a rare elite.",
                        "The other waits behind a Locked Door, a rare event.", "With both, the boss of act 5 opens the Margin."));
            }
        }
    }

    /** The act boss as a looming silhouette with glowing rim. */
    private void boss(Graphics2D g, double x, double y, boolean canGo) {
        EnemyDef d = app.content.enemy(run.bossId());
        Strip s = Art.enemyStrip(d);
        int f = s.frameAt(time, 3);
        double oy = (s.fh / 2.0 - (s.top + s.bottom) / 2.0) * 3, bob = Math.round(Math.sin(time * 1.6) * 2) * 2;
        double pulse = 0.5 + 0.5 * Math.sin(time * (canGo ? 5 : 2));
        Draw.circle(g, x, y, 74 + pulse * 6, Theme.alpha(Theme.BOSS, canGo ? 0.22 : 0.1));
        int rim = PixelBuffer.mix(d.color(), canGo ? 0xFFF0C0 : 0xC56CF0, 120);
        Sprites.draw(g, s.outline().image(f, rim, 1), x, y + oy + bob, 3, false);
        Sprites.draw(g, s.image(f, 0x1A0E1E, canGo ? 0.35 : 0.8), x, y + oy + bob, 3, false);
        Draw.shadowText(g, d.name(), x, y + 79, Theme.title(20), Theme.shade(Theme.BOSS, 1.15));
    }

    private void hero(Graphics2D g, RunMap map, RunState s) {
        Strip h = Strip.load("heroes/" + s.character, 32);
        if (s.currentNode < 0 || h == null) return;
        double x = nx(map.node(s.currentNode)), y = ny(map.node(s.currentNode)) + 10;
        g.setColor(new Color(0, 0, 0, 110));
        g.fillRect((int) x - 18, (int) y - 4, 36, 8);
        Art.draw(g, h, h.frameAt(time, 4), x, y - h.bottom * 2 + h.fh, 2, false);
        double ay = y - (h.bottom - h.top) * 2 - 14 + Math.round(Math.sin(time * 4) * 2) * 2;
        for (int i = 0; i < 5; i++) Widgets.rect(g, x - 10 + i * 2, ay + i * 2, 20 - i * 4, 2, 0xF2BF4C);
    }

    private static void label(Graphics2D g, String title) {
        if (title == null || title.isEmpty()) return;
        double w = Draw.width(g, title, Theme.title(18)) + 36;
        Draw.parchment(g, X + 18, Y + 18, w, 34);
        Draw.textCentered(g, title, X + 18 + w / 2, Y + 35, Theme.title(18), new Color(0x4A2E22));
    }

    static Color nodeColor(NodeType t) {
        return switch (t) {
            case COMBAT -> new Color(0xD9D4C7);
            case ELITE -> Theme.ELITE;
            case EVENT -> new Color(0x8FC8FF);
            case SHOP -> Theme.GOLD;
            case REST -> new Color(0xFF8A3D);
            case TREASURE -> new Color(0x6AD182);
            case BOSS -> Theme.BOSS;
        };
    }

    static String describe(NodeType t) {
        return switch (t) {
            case COMBAT -> "A regular battle. Reward: gold and a blueprint draft.";
            case ELITE -> "Affixed elite enemies. Harder, but also drops a relic.";
            case EVENT -> "Something unexpected: a choice with risks and rewards.";
            case SHOP -> "Buy blueprints and relics, upgrade a blueprint or heal.";
            case REST -> "Heal, or upgrade one blueprint permanently.";
            case TREASURE -> "A chest with gold and a relic.";
            case BOSS -> "The act boss. Defeat it to advance.";
        };
    }

    // ================================================================== side panels

    private void drawLeftPanel(Graphics2D g, Ui ui, RunState s, ActDef act) {
        Draw.panel(g, 16, 56, 290, 652);
        double x = 34, w = 254, y = 92;
        Draw.text(g, act.name(), x, y, Theme.title(22), Theme.TEXT);
        y += 22 + Draw.paragraph(g, act.subtitle(), x, y + 22, w, Theme.font(13), Theme.TEXT_DIM, 17) + 8;
        Draw.text(g, "Floors " + s.floorsCleared + "  ·  Kills " + s.kills, x, y, Theme.font(13), Theme.TEXT_DIM);
        Draw.text(g, "Elites " + s.elitesKilled + "  ·  Bosses " + s.bossesKilled, x, y + 18, Theme.font(13), Theme.TEXT_DIM);
        y += 34;
        if (s.omen != null) {
            OmenDef o = app.content.omen(s.omen);
            Draw.well(g, x - 8, y, w + 16, 78);
            Widgets.omenBadge(g, ui, o, x + 2, y + 12);
            Draw.text(g, Draw.ellipsize(g, o.name(), Theme.bold(14), w - 44), x + 40, y + 24, Theme.bold(14), Theme.shade(Theme.rgb(o.color()), 1.2));
            Widgets.text(g, o.description(), x + 40, y + 42, w - 44, Theme.font(12), Theme.TEXT_DIM, 15, y + 70);
            y += 90;
        }
        int slots = Math.max(run.powerSlots(), s.powers.size());
        Draw.text(g, "Powers", x, y + 16, Theme.bold(16), Theme.TEXT);
        for (int i = 0; i < slots; i++) {
            double px = x + i * 60;
            if (i < s.powers.size()) Widgets.powerBadge(g, ui, app.content.power(s.powers.get(i)), px + 26, y + 52, 52);
            else {
                Widgets.slot(g, px, y + 26, 52, 52, 0x4A3A36, false);
                if (ui.hover(px, y + 26, 52, 52)) ui.tooltip("Empty power slot", List.of("Powers come from elites, bosses, merchants and events."));
            }
        }
        y += 112;
        Widgets.blueprintList(g, ui, app, x, y, w, 692 - y);
    }

    private void drawRightPanel(Graphics2D g, Ui ui, RunState s) {
        Draw.panel(g, 976, 56, 288, 652);
        double x = 994, w = 252;
        Draw.text(g, "Relics  " + s.relics.size(), x, 92, Theme.bold(16), Theme.TEXT);
        if (s.relics.isEmpty()) Widgets.text(g, "None yet. Elites, chests and shops have them.", x, 116, w, Theme.font(13), Theme.TEXT_FAINT, 17, 160);
        int cell = 40;
        while (cell > 28 && (s.relics.size() + (int) (w / cell) - 1) / (int) (w / cell) * cell > 250) cell -= 4;
        int cols = (int) (w / cell);
        for (int i = 0; i < s.relics.size(); i++) {
            Widgets.relicBadge(g, ui, app, app.content.relic(s.relics.get(i)), x + cell / 2.0 + i % cols * cell, 106 + cell / 2.0 + i / cols * cell, cell - 4);
        }
        sets(g, ui, s, x, 378, w);

        Draw.text(g, "Legend", x, 546, Theme.bold(16), Theme.TEXT);
        NodeType[] types = NodeType.values();
        for (int i = 0; i < types.length; i++) {
            double lx = x + i % 2 * 128, ly = 568 + i / 2 * 28;
            Icons.node(g, types[i], lx + 12, ly, 20, nodeColor(types[i]));
            Draw.textLeftMid(g, types[i].label, lx + 30, ly, Theme.font(14), Theme.TEXT_DIM);
            if (ui.hover(lx, ly - 13, 124, 26)) ui.tooltip(types[i].label, nodeColor(types[i]), List.of(describe(types[i])));
        }
        Draw.text(g, "Seed " + SeedCodec.encode(s.seed), x, 690, Theme.font(12), Theme.TEXT_FAINT);
    }

    /** Relic sets in progress, the most complete first. */
    private void sets(Graphics2D g, Ui ui, RunState s, double x, double y, double w) {
        List<RelicSetDef> list = new ArrayList<>();
        for (RelicSetDef d : app.content.sets()) if (d.owned(s.relics) > 0) list.add(d);
        if (list.isEmpty()) return;
        list.sort((a, b) -> Double.compare(b.owned(s.relics) / (double) b.need(), a.owned(s.relics) / (double) a.need()));
        Draw.text(g, "Sets", x, y, Theme.bold(16), Theme.TEXT);
        int shown = Math.min(5, list.size());
        for (int i = 0; i < shown; i++) {
            RelicSetDef d = list.get(i);
            double ly = y + 20 + i * 24;
            int have = Math.min(d.need(), d.owned(s.relics));
            boolean done = d.active(s.relics);
            Draw.textLeftMid(g, Draw.ellipsize(g, d.name(), Theme.font(13), w - 76), x, ly, Theme.font(13), done ? Theme.GOOD : Theme.TEXT_DIM);
            for (int k = 0; k < d.need(); k++) {
                double px = x + w - (d.need() - k) * 14;
                Widgets.rect(g, px, ly - 6, 12, 12, INK);
                Widgets.rect(g, px + 2, ly - 4, 8, 8, k < have ? d.color() : 0x3A2E30);
            }
            if (ui.hover(x, ly - 12, w, 24)) {
                List<String> lines = new ArrayList<>();
                lines.add(have + "/" + d.need() + (done ? " collected: active" : " collected"));
                lines.add(d.description());
                for (String r : d.relics()) if (app.content.hasRelic(r)) lines.add((s.relics.contains(r) ? "+ " : "   ") + app.content.relic(r).name());
                ui.tooltip(d.name(), Theme.rgb(d.color()), lines);
            }
        }
        if (list.size() > shown) Draw.textRight(g, "+" + (list.size() - shown) + " more", x + w, y, Theme.font(12), Theme.TEXT_FAINT);
    }

    private void drawMenu(Graphics2D g, Ui ui, boolean escape) {
        g.setColor(new Color(10, 5, 12, 180));
        g.fillRect(0, 0, 1280, 720);
        double w = 360, h = 384, x = 640 - w / 2, y = 360 - h / 2;
        Draw.panel(g, x, y, w, h);
        Draw.shadowText(g, "Menu", 640, y + 40, Theme.title(28), Theme.TEXT);
        if (ui.button("Resume", x + 40, y + 74, w - 80, 44, true, Ui.Style.PRIMARY) || escape) {
            menuOpen = false;
            confirmAbandon = false;
        }
        if (ui.button("Collection", x + 40, y + 128, w - 80, 44, true)) views.openCollection();
        if (ui.button("Settings", x + 40, y + 182, w - 80, 44, true)) app.openSettings();
        if (ui.button("Save & quit to menu", x + 40, y + 236, w - 80, 44, true)) app.toMainMenu();
        if (ui.button(confirmAbandon ? "Click again to abandon" : "Abandon run", x + 40, y + 290, w - 80, 44, true, Ui.Style.DANGER)) {
            if (confirmAbandon) {
                run.abandon();
                app.showRunPhase();
            }
            confirmAbandon = true;
        }
    }
}
