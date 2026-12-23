package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.BattleMap;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.battle.Lane;
import io.github.lucasstml.towerrogue.battle.Projectile;
import io.github.lucasstml.towerrogue.battle.Tower;
import io.github.lucasstml.towerrogue.battle.WavePlan;
import io.github.lucasstml.towerrogue.battle.Zone;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.Stat;
import io.github.lucasstml.towerrogue.content.StatusType;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.ui.Art;
import io.github.lucasstml.towerrogue.ui.Particles;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pixel-art view of the battle map and everything on it. It only reads the simulation; the
 * little state it keeps per entity (facing, hit flash, trailing health) is cosmetic.
 *
 * <p>All coordinates are virtual pixels relative to the top-left corner of the board.
 */
final class Battlefield {
    static final int TILE = 60;
    static final int W = BattleMap.COLS * TILE, H = BattleMap.ROWS * TILE;
    /** Strip of scenery above the first row of tiles. */
    static final int HEAD = 14;

    /** What the player is pointing at or about to do. */
    static final class Focus {
        Tower selected, hovered;
        TowerDef placing;
        PowerDef aiming;
        boolean inside;
        int tx, ty;
        double mx, my;
    }

    private static final class EnemyView {
        boolean left;
        double flash, trail = 1, lastHp = -1;
        boolean seen;
    }

    private static final class TowerView {
        double fire, kick;
    }

    private static final class Item implements Comparable<Item> {
        double y;
        Object o;

        @Override
        public int compareTo(Item i) {
            return Double.compare(y, i.y);
        }
    }

    private static final String[] CROWN = {"#.#.#", "#####", "#####"};
    private static final int INK = 0x1B1018;

    final Particles fx = new Particles();
    private final Battle battle;
    private final BattleMap map;
    private final PixelBuffer clean = new PixelBuffer(W, H, HEAD), ground = new PixelBuffer(W, H, HEAD), board = new PixelBuffer(W, H, HEAD);
    private final Strip rune, castle, portal;
    private final Map<Enemy, EnemyView> enemies = new HashMap<>();
    private final Map<Tower, TowerView> towers = new HashMap<>();
    private final List<Item> pool = new ArrayList<>(), order = new ArrayList<>();
    private final double[] tmp = new double[2];
    private double time, baseFlash, lastScorch;
    private int fadeRow;
    /** Rocks cleared so far, and where rocks stood, to repaint the ground when one crumbles. */
    private int rocksCleared;
    private final boolean[][] rocks = new boolean[BattleMap.COLS][BattleMap.ROWS];

    Battlefield(Battle battle) {
        this.battle = battle;
        this.map = battle.map();
        int accent = battle.act().theme().accent();
        this.rune = orPaint("tiles/rune", 30, 4, (g, f) -> paintRune(g, f, accent));
        this.castle = orPaint("tiles/castle", 48, 2, Battlefield::paintCastle);
        this.portal = orPaint("tiles/portal", 48, 4, Battlefield::paintPortal);
        new GroundPainter(map, battle.act(), battle.config().seed()).paint(clean);
        ground.copyFrom(clean);
        for (int x = 0; x < BattleMap.COLS; x++) for (int y = 0; y < BattleMap.ROWS; y++) rocks[x][y] = map.tile(x, y) == BattleMap.Tile.ROCK;
        rocksCleared = map.revision();
    }

    private static Strip orPaint(String name, int size, int frames, java.util.function.BiConsumer<Graphics2D, Integer> painter) {
        Strip s = Strip.load(name, size);
        return s != null ? s : Strip.paint(name, size, size, frames, painter);
    }

    // ================================================================== geometry

    static double footY(Tower t) {
        return (t.cy + 1) * TILE - 6;
    }

    private static int scale(Enemy e) {
        return e.boss() ? (e.radius() >= 0.62 ? 4 : 3) : 2;
    }

    /** Small per-enemy offset so a crowd on the same lane stays readable. */
    private static double offX(Enemy e) {
        return e.boss() ? 0 : (e.id * 7 % 5 - 2) * 3;
    }

    private static double offY(Enemy e) {
        return e.boss() ? 0 : (e.id * 11 % 5 - 2) * 3;
    }

    private static double lift(Enemy e) {
        return e.flying() ? (e.boss() ? 22 : 18) : 0;
    }

    private static double enemyFoot(Enemy e) {
        return e.y * TILE + (e.boss() ? 22 : 13) + offY(e);
    }

    /** Vertical middle of the visible body, for hit-testing and status effects. */
    static double bodyY(Enemy e) {
        Strip s = Art.enemyStrip(e.def);
        return enemyFoot(e) - lift(e) - (s.bottom - s.top) * scale(e) / 2.0;
    }

    static double bodyX(Enemy e) {
        return e.x * TILE + offX(e);
    }

    /** The enemy under a point, nearest first; flying ones are on top. */
    Enemy enemyAt(double x, double y) {
        Enemy best = null;
        double bestD = 1e9;
        for (Enemy e : battle.enemies()) {
            if (!e.alive) continue;
            Strip s = Art.enemyStrip(e.def);
            int k = scale(e);
            double dx = Math.abs(x - bodyX(e)), dy = Math.abs(y - bodyY(e));
            if (dx > (s.right - s.left) * k / 2.0 + 4 || dy > (s.bottom - s.top) * k / 2.0 + 4) continue;
            double d = dx + dy - (e.flying() ? 20 : 0);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    // ================================================================== notifications

    /** A shot left this point: the tower standing there plays its firing frames. */
    void towerFired(double tileX, double tileY) {
        Tower t = battle.towerAt((int) Math.floor(tileX), (int) Math.floor(tileY));
        if (t == null) return;
        TowerView v = towers.get(t);
        if (v == null) towers.put(t, v = new TowerView());
        v.fire = 0.2;
        v.kick = 0.07;
    }

    void baseHit() {
        baseFlash = 0.35;
    }

    /** A stain that slowly fades from the ground. */
    void splat(double x, double y, int rgb, double size) {
        if (fx.density <= 0.05) return;
        int dark = PixelBuffer.mix(rgb, INK, 110);
        for (int i = 0; i < 5; i++) {
            double a = fx.random() * Math.PI * 2, d = fx.random() * size, r = size * (0.2 + fx.random() * 0.45);
            ground.ellipse(x + Math.cos(a) * d, y + Math.sin(a) * d * 0.6, r, r * 0.6, dark, 100, i % 2 == 1);
        }
    }

    void scorch(double x, double y, double r) {
        if (fx.density <= 0.05) return;
        if (time - lastScorch < 0.4 && r < 120) return;
        lastScorch = time;
        ground.ellipse(x, y, r * 0.8, r * 0.55, INK, 46, true);
        ground.ellipse(x, y, r * 0.5, r * 0.35, INK, 34, false);
    }

    // ================================================================== update

    void update(double dt) {
        time += dt;
        baseFlash = Math.max(0, baseFlash - dt);
        fx.update(dt);
        for (TowerView v : towers.values()) {
            v.fire = Math.max(0, v.fire - dt);
            v.kick = Math.max(0, v.kick - dt);
        }
        if (towers.size() > battle.towers().size() + 8) towers.keySet().retainAll(battle.towers());
        if (map.revision() != rocksCleared) crumble();

        for (EnemyView v : enemies.values()) v.seen = false;
        double calm = battle.enemies().size() > 80 ? 0.35 : 1;
        for (Enemy e : battle.enemies()) {
            EnemyView v = enemies.get(e);
            if (v == null) enemies.put(e, v = new EnemyView());
            v.seen = true;
            double hp = e.hp + e.shield;
            if (v.lastHp >= 0 && v.lastHp - hp > e.maxHp * 0.012 && v.flash < -0.06) v.flash = 0.07;
            v.lastHp = hp;
            v.flash = Math.max(-1, v.flash - dt);
            double frac = e.hpFraction();
            v.trail = v.trail < frac ? frac : Math.max(frac, v.trail - dt * 0.45);
            e.lane().positionAt(e.dist() + 0.08, tmp);
            if (Math.abs(tmp[0] - e.x) > 0.01) v.left = tmp[0] < e.x;
            statusParticles(e, dt * calm);
        }
        enemies.values().removeIf(v -> !v.seen);
        for (Tower t : battle.towers()) {
            if (t.boostTime() > 0 && fx.random() < dt * 5) {
                fx.mote(t.x() * TILE + (fx.random() - 0.5) * 44, footY(t) - 6, 0, -60, 0, 2.5, new Color(0xFFD34D), 0.6, 0);
            }
            if (t.onRune && fx.random() < dt * 0.8) {
                fx.mote(t.x() * TILE + (fx.random() - 0.5) * 48, footY(t) - 4, 0, -30, 0, 2, Theme.rgb(battle.act().theme().accent()), 0.8, 0);
            }
        }
        if (battle.hp() < battle.maxHp() * 0.35 && fx.random() < dt * 7) {
            fx.mote(castleX() + (fx.random() - 0.5) * 50, castleFoot() - 60, 8, -34, -10, 4, new Color(0x4A4048), 1.1, 0);
        }
        // the ground recovers a few rows per tick, so stains fade without a full-screen pass
        for (int i = 0; i < 6; i++) {
            fadeRow = (fadeRow + 1) % (H + HEAD);
            ground.fadeRowTo(clean, fadeRow, 10);
        }
    }

    /** A rock was cleared: repaint the ground under it and let it fall apart in chunks and dust. */
    private void crumble() {
        rocksCleared = map.revision();
        new GroundPainter(map, battle.act(), battle.config().seed()).paint(clean);
        Color rock = Theme.rgb(battle.act().theme().rock());
        for (int x = 0; x < BattleMap.COLS; x++) {
            for (int y = 0; y < BattleMap.ROWS; y++) {
                if (!rocks[x][y] && map.tile(x, y) == BattleMap.Tile.ROCK) {
                    // put back (dev tools): show it at once
                    rocks[x][y] = true;
                    for (int r = Math.max(0, y * TILE + HEAD - 30); r < Math.min(H + HEAD, (y + 1) * TILE + HEAD + 4); r++) ground.fadeRowTo(clean, r, 256);
                    continue;
                }
                if (!rocks[x][y] || map.tile(x, y) == BattleMap.Tile.ROCK) continue;
                rocks[x][y] = false;
                for (int r = y * TILE + HEAD - 4; r < Math.min(H + HEAD, (y + 1) * TILE + HEAD + 4); r++) ground.fadeRowTo(clean, r, 256);
                double cx = (x + 0.5) * TILE, cy = (y + 0.7) * TILE;
                for (int i = 0; i < 14; i++) {
                    double a = fx.random() * Math.PI * 2, v = 30 + fx.random() * 70;
                    fx.mote(cx + (fx.random() - 0.5) * 30, cy - 10 - fx.random() * 16, Math.cos(a) * v, -60 - fx.random() * 80, 260,
                            2 + fx.random() * 3, fx.random() < 0.5 ? rock : Theme.shade(rock, 0.7), 0.5 + fx.random() * 0.4, 0);
                }
                for (int i = 0; i < 8; i++) {
                    fx.mote(cx + (fx.random() - 0.5) * 40, cy - fx.random() * 10, (fx.random() - 0.5) * 30, -12 - fx.random() * 14, 0,
                            5 + fx.random() * 4, new Color(0xB8AC9A), 0.9 + fx.random() * 0.5, 0);
                }
            }
        }
    }

    private void statusParticles(Enemy e, double dt) {
        double x = bodyX(e), y = bodyY(e), r = e.radius() * TILE;
        if (e.status.burnStacks() > 0 && fx.random() < dt * 9) {
            fx.mote(x + (fx.random() - 0.5) * r * 1.6, y + fx.random() * r, 0, -50, 0, 3, fx.random() < 0.5 ? new Color(0xFFB03C) : new Color(0xE8662A), 0.4, 0);
        }
        if (e.status.poisonStacks() > 0 && fx.random() < dt * 6) {
            fx.mote(x + (fx.random() - 0.5) * r * 1.6, y, 0, -30, 0, 2.6, new Color(0x9CCC3E), 0.6, 0);
        }
        if (e.boss() && fx.random() < dt * 8) {
            fx.mote(x + (fx.random() - 0.5) * r * 3.4, enemyFoot(e), 0, -40, 0, 3, Theme.rgb(e.def.color()), 0.8, 0);
        }
    }

    // ================================================================== render

    /** Paints the board at (ox, oy) on the screen; {@code overlay} draws over the units, under the texts. */
    void render(Graphics2D g, double ox, double oy, Focus f, java.util.function.Consumer<PixelBuffer> under,
                java.util.function.Consumer<PixelBuffer> overlay) {
        PixelBuffer b = board;
        boolean straight = b.collectOnto(g, (int) ox, (int) oy - HEAD);
        if (!straight) b.collect();
        b.copyFrom(ground);
        for (int x = 0; x < BattleMap.COLS; x++) {
            for (int y = 0; y < BattleMap.ROWS; y++) {
                if (map.tile(x, y) == BattleMap.Tile.RUNE) b.blit(rune, rune.frameAt(time + x * 0.3, 5), x * TILE, y * TILE, 2, false, 0, 0, 256);
            }
        }
        lanes(b);
        for (Lane l : map.groundLanes()) portal(b, l);
        if (f.placing != null) buildGrid(b);
        else if (f.aiming == null && f.inside && BattleMap.inBounds(f.tx, f.ty) && map.tile(f.tx, f.ty) == BattleMap.Tile.ROCK) rockHover(b, f.tx, f.ty);
        for (Zone z : battle.zones()) ZonePainter.paint(b, z, TILE, time);
        for (Projectile p : battle.projectiles()) if (p.mode == Projectile.Mode.TRAP) trap(b, p);
        under.accept(b);
        ranges(b, f);

        order.clear();
        int n = 0;
        for (Tower t : battle.towers()) n = push(n, footY(t), t);
        for (Enemy e : battle.enemies()) if (e.alive && !e.flying()) n = push(n, enemyFoot(e), e);
        n = push(n, castleFoot(), castle);
        java.util.Collections.sort(order);
        for (Item i : order) {
            if (i.o instanceof Tower t) tower(b, t, t == f.selected, t == f.hovered);
            else if (i.o instanceof Enemy e) enemy(b, e);
            else castle(b);
        }
        for (Projectile p : battle.projectiles()) if (p.mode != Projectile.Mode.TRAP && p.mode != Projectile.Mode.CLOUD) projectile(b, p);
        for (Enemy e : battle.enemies()) if (e.alive && e.flying()) enemy(b, e);
        for (Enemy e : battle.enemies()) if (e.alive && !e.boss()) healthBar(b, e);
        for (Projectile p : battle.projectiles()) if (p.mode == Projectile.Mode.CLOUD) cloud(b, p);
        fx.render(b);
        overlay.accept(b);
        if (f.placing != null && f.inside && BattleMap.inBounds(f.tx, f.ty)) ghost(b, f);
        if (f.aiming != null && f.inside) target(b, f);

        Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (straight) b.land();
        else g.drawImage(b.image(), (int) ox, (int) oy - HEAD, null);
        if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
        fx.renderTexts(g, ox, oy);
    }

    private int push(int n, double y, Object o) {
        if (n >= pool.size()) pool.add(new Item());
        Item i = pool.get(n);
        i.y = y;
        i.o = o;
        order.add(i);
        return n + 1;
    }

    // ------------------------------------------------------------------ map furniture

    private void lanes(PixelBuffer b) {
        boolean flyers = false;
        for (WavePlan.Group grp : battle.nextWavePreview()) flyers |= battle.content().enemy(grp.enemyId()).flying();
        if (flyers && battle.state() == Battle.State.PREP) {
            for (Lane air : map.flightPreviews()) {
                for (double d = (time * 0.8) % 0.4; d < air.length(); d += 0.4) {
                    air.positionAt(d, tmp);
                    b.dot(tmp[0] * TILE, tmp[1] * TILE, 2, 0xCFE6FF, 120);
                }
            }
        }
        if (battle.state() != Battle.State.PREP) return;
        for (Lane lane : map.groundLanes()) {
            for (double d = 0.8 + (time * 1.2) % 1.5; d < lane.length() - 0.4; d += 1.5) {
                lane.positionAt(d, tmp);
                double x0 = tmp[0], y0 = tmp[1];
                lane.positionAt(d + 0.1, tmp);
                int ux = (int) Math.signum(Math.round((tmp[0] - x0) * 20)), uy = (int) Math.signum(Math.round((tmp[1] - y0) * 20));
                for (int k = 0; k < 4; k++) {
                    double cx = x0 * TILE - ux * k * 2, cy = y0 * TILE - uy * k * 2;
                    b.dot(cx - uy * k * 2, cy + ux * k * 2, 1, 0xFFF4D8, 130);
                    b.dot(cx + uy * k * 2, cy - ux * k * 2, 1, 0xFFF4D8, 130);
                }
            }
        }
    }

    private void portal(PixelBuffer b, Lane l) {
        double x = Math.max(0.35, Math.min(BattleMap.COLS - 0.35, (l.pointX(0) + l.pointX(1)) / 2));
        double y = Math.max(0.45, Math.min(BattleMap.ROWS - 0.35, (l.pointY(0) + l.pointY(1)) / 2));
        b.blit(portal, portal.frameAt(time, 8), PixelBuffer.snap(x * TILE) - 48, PixelBuffer.snap(y * TILE + 22) - portal.bottom * 2, 2, false, 0, 0, 256);
    }

    private double castleX() {
        return Math.min(W - 44, (map.baseX() + 0.5) * TILE);
    }

    private double castleFoot() {
        return (map.baseY() + 1) * TILE - 4;
    }

    private void castle(PixelBuffer b) {
        double x = castleX(), y = castleFoot();
        int jolt = baseFlash > 0 ? ((int) (time * 40) % 2) * 4 - 2 : 0;
        b.ellipse(x, y - 4, 42, 12, INK, 90, false);
        b.blit(castle, castle.frameAt(time, 6), PixelBuffer.snap(x) - 48 + jolt, PixelBuffer.snap(y) - castle.bottom * 2, 2, false,
                0xE04040, baseFlash > 0 ? 130 : 0, 256);
        int shield = battle.baseShield();
        if (shield <= 0) return;
        b.disc(x, y - 38, 54, 0x6AC0FF, 40);
        b.ring(x, y - 38, 54, 1, 0xB0D8FA, 190);
        b.ring(x, y - 38, 48, 1, 0x6AC0FF, 150, 5, time);
        int n = Math.min(6, shield);
        for (int i = 0; i < n; i++) {
            int px = PixelBuffer.snap(x - n * 6 + i * 12), py = PixelBuffer.snap(y - 102);
            b.rect(px, py, 10, 10, INK, 256);
            b.rect(px + 2, py + 2, 6, 6, 0x6AC0FF, 256);
            b.rect(px + 2, py + 2, 6, 2, 0xDCF8FC, 256);
        }
    }

    /** Corner brackets on a hovered rock: blue when there is mana to clear it, grey otherwise. */
    private void rockHover(PixelBuffer b, int x, int y) {
        int rgb = battle.clearProblem(x, y) == null ? 0x5AB0FF : 0xE05561, px = x * TILE, py = y * TILE;
        double pulse = 0.75 + 0.25 * Math.sin(time * 6);
        for (int k = 0; k < 4; k++) {
            int cx = px + (k % 2 == 0 ? 3 : TILE - 5), cy = py + (k < 2 ? 3 : TILE - 5);
            b.rect(cx + (k % 2 == 0 ? 0 : -8), cy, 10, 2, rgb, (int) (220 * pulse));
            b.rect(cx, cy + (k < 2 ? 0 : -8), 2, 10, rgb, (int) (220 * pulse));
        }
    }

    private void buildGrid(PixelBuffer b) {
        for (int x = 0; x < BattleMap.COLS; x++) {
            for (int y = 0; y < BattleMap.ROWS; y++) {
                if (!map.buildable(x, y) || battle.towerAt(x, y) != null) continue;
                int px = x * TILE, py = y * TILE;
                for (int k = 0; k < 4; k++) {
                    int cx = px + (k % 2 == 0 ? 4 : TILE - 6), cy = py + (k < 2 ? 4 : TILE - 6);
                    b.rect(cx, cy, 2, 2, 0xFFFFFF, 130);
                    b.rect(cx + (k % 2 == 0 ? 2 : -4), cy, 4, 2, 0xFFFFFF, 90);
                    b.rect(cx, cy + (k < 2 ? 2 : -4), 2, 4, 0xFFFFFF, 90);
                }
            }
        }
    }

    private void ranges(PixelBuffer b, Focus f) {
        if (BattleScreen.devShowRanges) {
            for (Tower o : battle.towers()) {
                b.ring(o.x() * TILE, o.y() * TILE, o.range() * TILE + 2, 1, INK, 90);
                b.ring(o.x() * TILE, o.y() * TILE, o.range() * TILE, 1, o.def.color(), 200, 4, time * 0.2);
            }
        }
        Tower t = f.selected != null ? f.selected : f.placing == null && f.aiming == null ? f.hovered : null;
        if (t == null) return;
        range(b, t.x(), t.y(), t.range(), t.providesAura() ? 0xF2C14E : 0xFFF4D8);
        if (t == f.selected && t.providesAura()) {
            for (Tower o : battle.towers()) {
                if (o != t && Math.hypot(o.x() - t.x(), o.y() - t.y()) <= t.range()) {
                    b.ring(o.x() * TILE, o.y() * TILE + 10, 30, 1, 0xF2C14E, 220, 3, time);
                }
            }
        }
    }

    private void range(PixelBuffer b, double x, double y, double tiles, int rgb) {
        b.disc(x * TILE, y * TILE, tiles * TILE, rgb, 26);
        b.ring(x * TILE, y * TILE, tiles * TILE + 2, 1, INK, 110);
        b.ring(x * TILE, y * TILE, tiles * TILE, 1, rgb, 210, 4, time * 0.2);
    }

    private void ghost(PixelBuffer b, Focus f) {
        boolean free = battle.placementProblem(f.placing, f.tx, f.ty) == null;
        boolean onRune = map.tile(f.tx, f.ty) == BattleMap.Tile.RUNE;
        int c = free ? 0x6AD182 : 0xE05561;
        range(b, f.tx + 0.5, f.ty + 0.5, battle.previewStats(f.placing, onRune).get(Stat.RANGE), c);
        frame(b, f.tx, f.ty, c);
        Strip s = Art.towerStrip(f.placing);
        b.blit(s, s.frameAt(time, 5), f.tx * TILE + TILE / 2 - 32, (f.ty + 1) * TILE - 6 - s.bottom * 2, 2, false, c, free ? 20 : 110, 200);
    }

    private static void frame(PixelBuffer b, int tx, int ty, int c) {
        int x = tx * TILE + 2, y = ty * TILE + 2, s = TILE - 4;
        b.rect(x + 2, y, s - 4, 2, c, 256);
        b.rect(x + 2, y + s - 2, s - 4, 2, c, 256);
        b.rect(x, y + 2, 2, s - 4, c, 256);
        b.rect(x + s - 2, y + 2, 2, s - 4, c, 256);
        b.rect(x + 2, y + 2, s - 4, s - 4, c, 40);
    }

    private void target(PixelBuffer b, Focus f) {
        double r = Math.max(0.4, f.aiming.radius()) * TILE;
        int c = f.aiming.color();
        b.disc(f.mx, f.my, r, c, 50);
        b.ring(f.mx, f.my, r + 2, 1, INK, 160);
        b.ring(f.mx, f.my, r, 2, c, 256, 5, time * 0.8);
        b.ring(f.mx, f.my, r * (0.35 + 0.1 * Math.sin(time * 6)), 1, 0xFFFFFF, 170);
        for (int k = 0; k < 4; k++) {
            double a = k * Math.PI / 2;
            b.line(f.mx + Math.cos(a) * (r - 8), f.my + Math.sin(a) * (r - 8), f.mx + Math.cos(a) * (r + 8), f.my + Math.sin(a) * (r + 8), 1, 0xFFFFFF, 220);
        }
    }

    // ------------------------------------------------------------------ units

    private void tower(PixelBuffer b, Tower t, boolean selected, boolean hovered) {
        TowerView v = towers.get(t);
        double fire = v == null ? 0 : v.fire;
        Strip s = Art.towerStrip(t.def);
        int frame = s.frameAt(time + t.id * 0.37, 5);
        if (fire > 0) {
            Strip shot = Art.towerFireStrip(t.def);
            if (shot != null) {
                s = shot;
                frame = fire > 0.1 ? 0 : 1;
            }
        }
        if (t.disabled() > 0) frame = 0;
        double cx = t.x() * TILE, foot = footY(t);
        boolean flip = Math.cos(t.aim) < -0.2;
        int x = (int) cx - 32, y = (int) foot - s.bottom * 2 + (v != null && v.kick > 0 ? 2 : 0);
        b.ellipse(cx + 2, foot - 4, 26, 8, INK, 100, false);
        if (selected || hovered) {
            int c = selected ? 0xF2C14E : 0xFFF4D8;
            b.blit(s.outline(), frame, x - 2, y - 2, 2, flip, c, 256, selected ? 256 : 150);
        }
        int tint = 0, k = 0;
        if (t.disabled() > 0) {
            tint = 0x2A3A66;
            k = 130;
        } else if (t.boostTime() > 0) {
            tint = 0xFFC04A;
            k = 30 + (int) (24 * Math.sin(time * 10));
        } else if (t.slowTime() > 0) {
            tint = 0x8A9A3E;
            k = 90;
        }
        b.blit(s, frame, x, y, 2, flip, tint, k, 256);
        marks(b, t, cx, foot);
        if (t.disabled() > 0) {
            for (int i = 0; i < 3; i++) {
                double a = time * 4 + i * Math.PI * 2 / 3;
                b.dot(cx + Math.cos(a) * 18, y + s.top * 2 + 2 + Math.sin(a) * 5, 2, 0xBFF0FF, 256);
            }
        }
    }

    /** Level pips on the base and a gem for the specialisation. */
    private void marks(PixelBuffer b, Tower t, double cx, double foot) {
        int n = t.level();
        if (n > 1) {
            int x = (int) cx - n * 5, y = (int) foot - 2;
            b.rect(x, y - 2, n * 10, 10, INK, 256);
            for (int i = 0; i < n; i++) {
                b.rect(x + 2 + i * 10, y, 6, 6, 0xC88A2C, 256);
                b.rect(x + 2 + i * 10, y, 6, 2, 0xFFF0A0, 256);
                b.rect(x + 2 + i * 10, y + 2, 4, 2, 0xEEC04A, 256);
            }
        }
        if (t.branch() != null) {
            boolean first = t.def.branches().indexOf(t.branch()) == 0;
            int c = first ? 0x5CC2E8 : 0xE060A8, gx = (int) cx + 22, gy = (int) foot - 4;
            gx -= gx % 2;
            for (int k = -4; k <= 4; k++) {
                int half = 4 - Math.abs(k);
                b.rect(gx - half * 2, gy + k * 2, half * 4 + 2, 2, INK, 256);
                if (half > 0) b.rect(gx - half * 2 + 2, gy + k * 2, half * 4 - 2, 2, k < 0 ? PixelBuffer.mix(c, 0xFFFFFF, 100) : c, 256);
            }
        }
    }

    private void enemy(PixelBuffer b, Enemy e) {
        EnemyView v = enemies.get(e);
        Strip s = Art.enemyStrip(e.def);
        int k = scale(e);
        double cx = bodyX(e), foot = enemyFoot(e), up = lift(e);
        if (e.flying()) up += Math.sin(time * 5 + e.id) * 4;
        double rx = (s.right - s.left) * k * (e.flying() ? 0.34 : 0.46);
        b.ellipse(cx, foot - 2, rx, Math.max(5, rx * 0.36), INK, e.flying() ? 70 : 110, false);

        int frame = Math.floorMod((int) Math.floor(e.flying() ? time * 9 + e.id : e.dist() * (e.boss() ? 4 : 6) + e.id), s.frames);
        if (e.status.frozen()) frame = e.id % s.frames;
        boolean flip = v != null && v.left;
        int x = PixelBuffer.snap(cx - s.fw * k / 2.0), y = PixelBuffer.snap(foot - up - s.bottom * k);

        int alpha = e.dist() < 0.9 && !e.boss() ? (int) Math.max(40, Math.min(256, e.dist() / 0.9 * 256)) : 256;
        if (e.hidden > 0) alpha = Math.min(alpha, 70);
        else if (e.ghost > 0) alpha = Math.min(alpha, 150);
        if (e.elite() || e.invulnerable > 0) {
            int c = e.invulnerable > 0 ? ((int) (time * 12) % 2 == 0 ? 0xFFF0A0 : 0xF2A93B) : e.affixes.get((int) (time * 1.5) % e.affixes.size()).color();
            b.blit(s.outline(), frame, x - k, y - k, k, flip, c, 256, e.invulnerable > 0 ? 256 : 200 + (int) (50 * Math.sin(time * 5 + e.id)));
        }
        int tint = 0, ta = 0;
        if (e.form > 0 && e.invulnerable > 1.2) {
            tint = 0xFFFFFF;
            ta = (int) Math.min(256, (e.invulnerable - 1.2) * 230);
        } else if (v != null && v.flash > 0) {
            tint = 0xFFFFFF;
            ta = 190;
        } else if (e.status.held()) {
            tint = 0x8A94B8;
            ta = 170;
        } else if (e.status.frozen()) {
            tint = 0x9CDCFA;
            ta = 150;
        } else if (e.status.burnStacks() > 0) {
            tint = 0xFF7A2A;
            ta = 46 + (int) (26 * Math.sin(time * 14 + e.id));
        } else if (e.status.poisonStacks() > 0) {
            tint = 0x7AC83A;
            ta = 70;
        } else if (e.status.has(StatusType.SLOW)) {
            tint = 0x6AB8F0;
            ta = 66;
        }
        b.blit(s, frame, x, y, k, flip, tint, ta, alpha);

        double top = y + s.top * k, mid = (top + y + s.bottom * k) / 2;
        if (e.status.frozen()) {
            for (int i = -1; i <= 1; i++) {
                int px = PixelBuffer.snap(cx + i * rx * 0.8), h = i == 0 ? 8 : 14;
                b.rect(px - 4, (int) (foot - up) - h, 8, h, 0xBFE8FA, 210);
                b.rect(px - 2, (int) (foot - up) - h - 4, 4, 4, 0xF4FCFF, 230);
            }
        }
        if (e.status.has(StatusType.VULNERABLE)) {
            int px = PixelBuffer.snap(cx + rx + 2), py = PixelBuffer.snap(top + 2 + Math.sin(time * 6) * 2);
            b.rect(px, py, 4, 6, 0xC56CF0, 256);
            b.rect(px - 2, py + 6, 8, 2, 0xC56CF0, 256);
            b.rect(px, py + 8, 4, 2, 0xC56CF0, 256);
        }
        if (e.shield > 0 && e.maxShield > 0) {
            double r = (s.bottom - s.top) * k * 0.62;
            b.ring(cx, mid, r, k > 2 ? 2 : 1, 0x6AC0FF, 110 + (int) (140 * e.shield / e.maxShield), 6, time * 1.5);
            b.ellipse(cx, mid, r, r, 0x6AC0FF, 34, false);
        }
        if (e.elite()) crown(b, PixelBuffer.snap(cx) - 5, (int) top - (hasBar(e) ? 18 : 10));
    }

    private static void crown(PixelBuffer b, int x, int y) {
        x -= x % 2;
        y -= y % 2;
        b.rect(x - 2, y - 2, 14, 10, INK, 256);
        for (int j = 0; j < CROWN.length; j++) {
            for (int i = 0; i < 5; i++) {
                if (CROWN[j].charAt(i) == '#') b.rect(x + i * 2, y + j * 2, 2, 2, j == 0 ? 0xFFF0A0 : j == 1 ? 0xEEC04A : 0xC88A2C, 256);
            }
        }
    }

    private static boolean hasBar(Enemy e) {
        return e.hp < e.maxHp - 0.5 || e.shield > 0;
    }

    private void healthBar(PixelBuffer b, Enemy e) {
        if (!hasBar(e)) return;
        EnemyView v = enemies.get(e);
        Strip s = Art.enemyStrip(e.def);
        int k = scale(e), w = (int) Math.max(24, Math.min(40, e.radius() * TILE * 2));
        w -= w % 2;
        int x = PixelBuffer.snap(bodyX(e)) - w / 2, y = PixelBuffer.snap(enemyFoot(e) - lift(e) - (s.bottom - s.top) * k) - 8;
        double f = e.hpFraction();
        int c = f > 0.5 ? 0x6AD14A : f > 0.25 ? 0xF2C14E : 0xE0483A;
        b.rect(x - 2, y - 2, w + 4, 8, e.elite() ? 0x6A4014 : INK, 230);
        int full = (int) Math.max(2, Math.round(w * f / 2) * 2);
        int lag = v == null ? full : (int) Math.round(w * v.trail / 2) * 2;
        if (lag > full) b.rect(x + full, y, lag - full, 4, 0xF4E4D0, 256);
        b.rect(x, y, full, 4, PixelBuffer.mix(c, INK, 70), 256);
        b.rect(x, y, full, 2, c, 256);
        if (e.maxShield > 0 && e.shield > 0) {
            b.rect(x - 2, y - 6, w + 4, 4, INK, 230);
            b.rect(x, y - 4, (int) (w * e.shield / e.maxShield), 2, 0x6AC0FF, 256);
        }
    }

    // ------------------------------------------------------------------ projectiles

    private void projectile(PixelBuffer b, Projectile p) {
        if (BattleFx.unit(b, p, time)) return;
        TowerDef def = p.source.def;
        Strip s = Art.projectileStrip(def);
        double x = p.x * TILE, y = p.y * TILE, dx = p.tx - p.x, dy = p.ty - p.y;
        if (!p.homing) {
            double t = p.flightProgress(), h = Math.sin(Math.PI * t) * TILE * 1.1;
            b.ellipse(x, y, 8 - 3 * Math.sin(Math.PI * t), 4, INK, 110, false);
            double slope = Math.cos(Math.PI * t) * Math.PI * TILE * 1.1 / Math.max(1, p.totalDistance * TILE);
            double len = Math.max(0.001, Math.hypot(p.tx - p.startX, p.ty - p.startY));
            double ux = (p.tx - p.startX) / len, uy = (p.ty - p.startY) / len;
            b.blitRotated(s, s.frameAt(time, 10), x, y - h, Math.atan2(uy - slope, ux), 2);
            b.ring(p.tx * TILE, p.ty * TILE, 10 + 4 * Math.sin(time * 12), 1, 0xE05540, 90, 3, time);
            return;
        }
        if (p.mode == Projectile.Mode.SAW) {
            b.ellipse(x, y + 16, 16, 6, INK, 90, false);
            for (int i = 1; i <= 3; i++) b.dot(x - Math.signum(dx) * i * 9, y - Math.signum(dy) * i * 9, 2, 0xD4DEE0, 130 - i * 34);
            b.blitRotated(s, 0, x, y, time * 22, 3);
            return;
        }
        if (p.mode == Projectile.Mode.BEE) {
            double wx = x + Math.sin(time * 9 + p.startX * 5 + p.hashCode()) * 5, wy = y - 10 + Math.cos(time * 13 + p.hashCode()) * 5;
            b.ellipse(x, y + 10, 6, 3, INK, 70, false);
            b.blit(s, s.frameAt(time, 16), PixelBuffer.snap(wx) - 12, PixelBuffer.snap(wy) - 12, 2, dx < 0, 0, 0, 256);
            return;
        }
        double len = Math.max(0.001, Math.hypot(dx, dy)), ux = dx / len, uy = dy / len;
        int c = p.crit ? 0xFFE070 : def.color();
        for (int i = 1; i <= 3; i++) b.dot(x - ux * (6 + i * 7), y - uy * (6 + i * 7), i == 1 ? 2 : 1, c, 190 - i * 50);
        b.blitRotated(s, s.frameAt(time, 12), x, y, Math.atan2(uy, ux), 2);
        if (p.crit) b.ring(x, y, 12, 1, 0xFFE070, 200, 2, time * 8);
    }

    private void trap(PixelBuffer b, Projectile p) {
        Strip s = Art.projectileStrip(p.source.def);
        int x = PixelBuffer.snap(p.x * TILE), y = PixelBuffer.snap(p.y * TILE);
        b.ellipse(x, y + 8, 12, 4, INK, 90, false);
        b.blit(s, (x + y) / 2 % s.frames, x - 12, y - 12, 2, (x / 4 & 1) == 0, 0, 0, 256);
    }

    /** Storm cloud: hangs over the units, with rain falling into its shadow. */
    private void cloud(PixelBuffer b, Projectile p) {
        Strip s = Art.projectileStrip(p.source.def);
        double x = p.x * TILE, y = p.y * TILE;
        b.ellipse(x, y + 8, 30, 10, INK, 80, true);
        for (int i = 0; i < 7; i++) {
            double t = (time * 2.2 + i * 0.37) % 1;
            b.rect(PixelBuffer.snap(x - 20 + i * 41 % 42), PixelBuffer.snap(y - 34 + t * 38), 2, 6, 0x9CCCF0, 190);
        }
        b.blit(s, s.frameAt(time, 4), PixelBuffer.snap(x) - 24, PixelBuffer.snap(y - 62 + Math.sin(time * 2) * 3), 4, false, 0, 0, 256);
    }

    // ================================================================== stand-ins for missing tiles

    private static void paintRune(Graphics2D g, int f, int accent) {
        g.setColor(Theme.alpha(accent, 0.35 + 0.12 * f));
        g.drawOval(4, 4, 21, 21);
        g.drawOval(8, 8, 13, 13);
        g.drawLine(15, 6, 15, 24);
        g.drawLine(6, 15, 24, 15);
    }

    private static void paintCastle(Graphics2D g, int f) {
        g.setColor(new Color(INK));
        g.fillRect(7, 15, 34, 32);
        g.setColor(new Color(0x9C9A9C));
        g.fillRect(8, 20, 32, 26);
        for (int i = 0; i < 4; i++) g.fillRect(8 + i * 9, 16, 5, 5);
        g.setColor(new Color(0x6E6B74));
        g.fillRect(30, 20, 10, 26);
        g.setColor(new Color(0x2E1A1E));
        g.fillRect(19, 32, 10, 14);
        g.setColor(new Color(0x543028));
        g.fillRect(23, 4, 1, 14);
        g.setColor(new Color(0xD8483A));
        g.fillRect(24, 4 + f, 9, 5);
    }

    private static void paintPortal(Graphics2D g, int f) {
        g.setColor(new Color(INK));
        g.fillOval(9, 6, 30, 38);
        g.setColor(new Color(0x6E3C9C));
        g.drawOval(11, 8, 26, 34);
        g.setColor(new Color(0xA468CC));
        g.drawArc(14, 11, 20, 28, f * 90, 200);
        g.setColor(new Color(0xDCA8F0));
        g.drawArc(18, 16, 12, 18, -f * 90, 160);
    }
}
