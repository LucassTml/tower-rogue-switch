package io.github.lucasstml.towerrogue.battle.ability;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.battle.Fx;
import io.github.lucasstml.towerrogue.battle.Hit;
import io.github.lucasstml.towerrogue.battle.Targeting;
import io.github.lucasstml.towerrogue.content.DamageType;
import io.github.lucasstml.towerrogue.content.StatusType;
import io.github.lucasstml.towerrogue.json.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Abilities of the later biomes (mire, carnival, spire, pit, margin): leaping, juggling, singing, stealing, sharing, returning. */
final class Tricks {
    private Tricks() {
    }

    static void register(Map<String, Function<JsonObject, EnemyAbility>> r) {
        r.put("leech", p -> new Leech(p.getDouble("pct"), p.getDouble("duration"), p.getDouble("heal", 0)));
        r.put("leap", p -> new Leap(p.getDouble("distance"), p.getDouble("interval"), p.getDouble("windup", 0.6)));
        r.put("toss", p -> new Toss(p.getDouble("radius"), p.getDouble("distance"), p.getDouble("interval")));
        r.put("chorus", p -> new Chorus(p.getDouble("radius"), p.getDouble("pct"), p.getDouble("interval"), p.getInt("max", 4)));
        r.put("snatch", p -> new Snatch(p.getDouble("radius"), p.getDouble("distance"), p.getDouble("interval"),
                p.getDouble("below", 0.6)));
        r.put("chained", p -> new Chained(p.getDouble("radius")));
        r.put("stet", p -> new Stet(p.getDouble("pct"), p.getDouble("delay")));
    }

    private static List<Enemy> near(Battle b, Enemy e, double radius) {
        List<Enemy> out = b.targeting().inRadius(e.x, e.y, radius, 2, b.enemies());
        out.remove(e);
        return out;
    }

    /** Moves an ally forward along its lane, never closer than two tiles to the castle. */
    private static void shove(Battle b, Enemy o, double distance, int color) {
        double room = o.remaining() - 2;
        if (room <= 0) return;
        double ox = o.x, oy = o.y;
        o.setDist(o.dist() + Math.min(distance, room));
        o.syncPosition();
        b.emit(Fx.line(Fx.Type.BLINK, ox, oy, o.x, o.y, color));
    }

    /** Towers that hit it directly attack slower for a while, and it drinks a little. Splash and damage over time do not get bitten. */
    static final class Leech implements EnemyAbility {
        private final double pct, duration, heal;
        private double fxCooldown;

        Leech(double pct, double duration, double heal) {
            this.pct = pct;
            this.duration = duration;
            this.heal = heal;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            fxCooldown -= dt;
        }

        @Override
        public void onHit(Battle b, Enemy e, Hit h) {
            if (h.dot || h.explosive || h.source == null) return;
            h.source.slow(pct, duration);
            if (heal > 0 && !e.status.has(StatusType.POISON)) e.hp = Math.min(e.maxHp, e.hp + e.maxHp * heal);
            if (fxCooldown <= 0) {
                fxCooldown = 0.8;
                b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, h.source.x(), h.source.y(), e.def.color()));
            }
        }
    }

    /** Crouches, then hops ahead. Anything slowed or frozen at the end of the crouch falls flat instead. */
    static final class Leap implements EnemyAbility {
        private final double distance, interval, windup;
        private double timer = -1, crouch;

        Leap(double distance, double interval, double windup) {
            this.distance = distance;
            this.interval = interval;
            this.windup = windup;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            if (timer < 0) timer = interval * (0.5 + 0.5 * b.combatRng().nextDouble());
            if (crouch > 0) {
                crouch -= dt;
                if (crouch > 0) return;
                if (e.status.frozen() || e.status.held() || e.status.slowMagnitude() > 0.05) {
                    b.emit(Fx.text(e.x, e.y - 0.5, "FLOP", 0x9AA88A));
                    return;
                }
                shove(b, e, distance, e.def.color());
                return;
            }
            timer -= dt;
            if (timer > 0 || e.status.frozen()) return;
            timer = interval;
            crouch = windup;
            e.rooted = Math.max(e.rooted, windup);
        }
    }

    /** Throws the closest ally on the ground ahead; it lands dizzy for a moment. Bosses are too heavy. */
    static final class Toss implements EnemyAbility {
        private final double radius, distance, interval;
        private double timer;

        Toss(double radius, double distance, double interval) {
            this.radius = radius;
            this.distance = distance;
            this.interval = interval;
            this.timer = interval * 0.6;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            if (timer > 0 || e.status.frozen() || e.status.held()) return;
            Enemy best = null;
            double bestD = Double.MAX_VALUE;
            List<Enemy> all = b.enemies(); // Asked every tick until it works, so without making a list
            for (int i = 0, n = all.size(); i < n; i++) {
                Enemy o = all.get(i);
                if (o == e || !Targeting.touches(o, e.x, e.y, radius, 2) || o.boss() || o.flying() || o.remaining() <= 2.5) continue;
                double d = (o.x - e.x) * (o.x - e.x) + (o.y - e.y) * (o.y - e.y);
                if (d < bestD - 1e-9) {
                    bestD = d;
                    best = o;
                }
            }
            if (best == null) return;
            timer = interval;
            shove(b, best, distance, e.def.color());
            best.rooted = Math.max(best.rooted, 0.5);
            b.emit(Fx.text(best.x, best.y - 0.5, "HUP!", 0xF2C14E));
        }
    }

    /** Heals everyone around; every singer of the same kind close by adds a voice (up to {@code max}). Poison stops it. */
    static final class Chorus implements EnemyAbility {
        private final double radius, pct, interval;
        private final int max;
        private double timer;

        Chorus(double radius, double pct, double interval, int max) {
            this.radius = radius;
            this.pct = pct;
            this.interval = interval;
            this.max = max;
            this.timer = interval;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            if (timer > 0) return;
            timer += interval;
            if (e.status.has(StatusType.POISON)) return;
            List<Enemy> around = b.targeting().inRadius(e.x, e.y, radius, 2, b.enemies());
            int voices = 0;
            for (Enemy o : around) if (o.def == e.def) voices++;
            double amount = pct * Math.min(max, Math.max(1, voices));
            boolean any = false;
            for (Enemy o : around) {
                if (o.hp < o.maxHp && !o.status.has(StatusType.POISON)) {
                    o.hp = Math.min(o.maxHp, o.hp + o.maxHp * amount * (o.boss() ? 0.25 : 1));
                    any = true;
                }
            }
            if (any) b.emit(Fx.at(Fx.Type.HEAL, e.x, e.y, radius, 0xF0E2B0));
        }
    }

    /** Grabs the most wounded ally nearby and runs it forward out of sight for a moment. Kill the thief first. */
    static final class Snatch implements EnemyAbility {
        private final double radius, distance, interval, below;
        private double timer;

        Snatch(double radius, double distance, double interval, double below) {
            this.radius = radius;
            this.distance = distance;
            this.interval = interval;
            this.below = below;
            this.timer = interval * 0.5;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            if (timer > 0 || e.status.frozen() || e.status.held() || e.hidden > 0) return;
            Enemy best = null;
            List<Enemy> all = b.enemies();
            for (int i = 0, n = all.size(); i < n; i++) {
                Enemy o = all.get(i);
                if (o == e || !Targeting.touches(o, e.x, e.y, radius, 2) || o.boss() || o.hidden > 0 || o.hpFraction() > below || o.remaining() <= 2.5) continue;
                if (best == null || o.hpFraction() < best.hpFraction() - 1e-9) best = o;
            }
            if (best == null) return;
            timer = interval;
            b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, best.x, best.y, e.def.color()));
            shove(b, best, distance, e.def.color());
            best.hidden = Math.max(best.hidden, 0.4);
            b.emit(Fx.text(best.x, best.y - 0.5, "SNATCHED", 0xE05561));
        }
    }

    /** Direct hits are shared evenly with every chained ally of its kind close by. Splash hits all of them anyway. */
    static final class Chained implements EnemyAbility {
        private final double radius;

        Chained(double radius) {
            this.radius = radius;
        }

        @Override
        public void onHit(Battle b, Enemy e, Hit h) {
            if (h.dot || h.explosive) return;
            List<Enemy> links = new ArrayList<>();
            for (Enemy o : near(b, e, radius)) if (o.def == e.def && o.alive && o.invulnerable <= 0 && o.hidden <= 0) links.add(o);
            if (links.isEmpty()) return;
            double share = 1.0 / (links.size() + 1);
            double each = h.amount * h.multiplier * share;
            h.multiplier *= share;
            int lines = 0;
            for (Enemy o : links) {
                Hit part = new Hit(h.source, o, h.type, each);
                part.dot = true;
                part.ignoreArmor = h.ignoreArmor;
                part.armorPen = h.armorPen;
                b.damage(part);
                // In a crowd a few show it as well as hundreds, which only slow the game down
                if (lines++ < 6) b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, o.x, o.y, e.def.color()));
            }
        }
    }

    /** Struck out, it lies there and then comes back once, unless the last word was arcane or a critical hit. */
    static final class Stet implements EnemyAbility {
        private final double pct, delay;
        private boolean used, finished;

        Stet(double pct, double delay) {
            this.pct = pct;
            this.delay = delay;
        }

        @Override
        public void onHit(Battle b, Enemy e, Hit h) {
            if (!h.dot) finished = h.crit || h.type == DamageType.ARCANE;
        }

        @Override
        public boolean preventDeath(Battle b, Enemy e) {
            if (used || finished) return false;
            used = true;
            e.hp = e.maxHp * pct;
            e.invulnerable = e.rooted = delay;
            e.hidden = delay;
            e.status.clearAll();
            b.emit(Fx.text(e.x, e.y - 0.5, "STET", 0xE8E0D0));
            return true;
        }
    }
}
