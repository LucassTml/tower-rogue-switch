package io.github.lucasstml.towerrogue.battle.ability;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.Enemy;
import io.github.lucasstml.towerrogue.battle.Fx;
import io.github.lucasstml.towerrogue.battle.Hit;
import io.github.lucasstml.towerrogue.battle.Tower;
import io.github.lucasstml.towerrogue.json.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Abilities that bother towers and mana instead of protecting anyone. */
final class Sabotage {
    private static final double PULSE = 0.25;

    private Sabotage() {
    }

    static void register(Map<String, Function<JsonObject, EnemyAbility>> r) {
        r.put("stealMana", p -> new StealMana(p.getInt("amount")));
        r.put("manaDrain", p -> new ManaDrain(p.getDouble("radius"), p.getInt("amount"), p.getDouble("interval")));
        r.put("deathStun", p -> new DeathStun(p.getDouble("radius"), p.getDouble("duration")));
        r.put("deathSlow", p -> new DeathSlow(p.getDouble("radius"), p.getDouble("pct"), p.getDouble("duration")));
        r.put("towerSlow", p -> new TowerSlow(p.getDouble("radius"), p.getDouble("pct")));
        r.put("trail", p -> new Trail(p.getDouble("radius"), p.getDouble("pct"), p.getDouble("life")));
        r.put("gaze", p -> new Gaze(p.getDouble("range"), p.getInt("count", 1), p.getDouble("duration"), p.getDouble("interval")));
        r.put("sting", p -> new Sting(p.getDouble("chance"), p.getDouble("duration")));
    }

    private static List<Tower> towersIn(Battle b, double x, double y, double radius) {
        List<Tower> all = b.towers(), out = null; // Asked by whole crowds every tick, mostly for nothing
        for (int i = 0, n = all.size(); i < n; i++) {
            Tower t = all.get(i);
            double dx = t.x() - x, dy = t.y() - y;
            if (dx * dx + dy * dy > radius * radius) continue;
            if (out == null) out = new ArrayList<>();
            out.add(t);
        }
        return out == null ? List.of() : out;
    }

    /** Takes mana along when it gets through. */
    static final class StealMana implements EnemyAbility {
        private final int amount;

        StealMana(int amount) {
            this.amount = amount;
        }

        @Override
        public void onLeak(Battle b, Enemy e) {
            b.addMana(-amount);
            b.emit(Fx.text(e.x, e.y - 0.7, "-" + amount + " mana", 0x5AB0FF));
        }
    }

    /** Sips mana for as long as a tower is close enough to bite. */
    static final class ManaDrain implements EnemyAbility {
        private final double radius, interval;
        private final int amount;
        private double timer;

        ManaDrain(double radius, int amount, double interval) {
            this.radius = radius;
            this.amount = amount;
            this.interval = interval;
            this.timer = interval;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            if (timer > 0 || e.status.frozen()) return;
            timer = interval;
            List<Tower> near = towersIn(b, e.x, e.y, radius);
            if (near.isEmpty() || b.mana() <= 0) return;
            Tower t = near.get(0);
            b.addMana(-amount);
            b.emit(Fx.line(Fx.Type.CHAIN, t.x(), t.y(), e.x, e.y, 0x5AB0FF));
        }
    }

    /** Explodes on death and stuns the towers around. */
    static final class DeathStun implements EnemyAbility {
        private final double radius, duration;

        DeathStun(double radius, double duration) {
            this.radius = radius;
            this.duration = duration;
        }

        @Override
        public void onDeath(Battle b, Enemy e) {
            b.emit(Fx.at(Fx.Type.SHOCKWAVE, e.x, e.y, radius, e.def.color()));
            for (Tower t : towersIn(b, e.x, e.y, radius)) b.disableTower(t, duration);
        }
    }

    /** Bursts into spores: towers around attack slower for a while. */
    static final class DeathSlow implements EnemyAbility {
        private final double radius, pct, duration;

        DeathSlow(double radius, double pct, double duration) {
            this.radius = radius;
            this.pct = pct;
            this.duration = duration;
        }

        @Override
        public void onDeath(Battle b, Enemy e) {
            b.emit(Fx.at(Fx.Type.PULSE, e.x, e.y, radius, e.def.color()));
            for (Tower t : towersIn(b, e.x, e.y, radius)) t.slow(pct, duration);
        }
    }

    /** Towers close to it attack slower while it lives. */
    static final class TowerSlow implements EnemyAbility {
        private final double radius, pct;
        private double timer, ring;

        TowerSlow(double radius, double pct) {
            this.radius = radius;
            this.pct = pct;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            ring -= dt;
            if (timer > 0 || e.hidden > 0) return;
            timer += PULSE;
            List<Tower> near = towersIn(b, e.x, e.y, radius);
            for (Tower t : near) t.slow(pct, PULSE * 2);
            if (ring <= 0 && !near.isEmpty()) {
                ring = 1.5;
                b.emit(Fx.at(Fx.Type.PULSE, e.x, e.y, radius, e.def.color()));
            }
        }
    }

    /** Leaves puddles that slow towers next to the road. They dry up when it dies. */
    static final class Trail implements EnemyAbility {
        private static final double STEP = 0.8;

        private final double radius, pct, life;
        /** x, y, time left; oldest first. */
        private final List<double[]> puddles = new ArrayList<>();
        private double timer, lastDist = -STEP;

        Trail(double radius, double pct, double life) {
            this.radius = radius;
            this.pct = pct;
            this.life = life;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            if (Math.abs(e.dist() - lastDist) >= STEP) {
                lastDist = e.dist();
                puddles.add(new double[]{e.x, e.y, life});
            }
            timer -= dt;
            if (timer > 0) return;
            timer += PULSE;
            for (double[] p : puddles) {
                p[2] -= PULSE;
                for (Tower t : towersIn(b, p[0], p[1], radius)) t.slow(pct, PULSE * 2);
                if (Math.floor(p[2]) != Math.floor(p[2] + PULSE)) b.emit(Fx.at(Fx.Type.PULSE, p[0], p[1], 0.4, e.def.color()));
            }
            puddles.removeIf(p -> p[2] <= 0);
        }
    }

    /** Stuns the closest working towers with a look. */
    static final class Gaze implements EnemyAbility {
        private final double range, duration, interval;
        private final int count;
        private double timer;

        Gaze(double range, int count, double duration, double interval) {
            this.range = range;
            this.count = count;
            this.duration = duration;
            this.interval = interval;
            this.timer = interval * 0.5;
        }

        @Override
        public void update(Battle b, Enemy e, double dt) {
            timer -= dt;
            if (timer > 0 || e.status.frozen() || e.hidden > 0) return;
            List<Tower> near = towersIn(b, e.x, e.y, range);
            if (near.isEmpty()) return;
            near.removeIf(t -> t.disabled() > 0);
            if (near.isEmpty()) return;
            timer = interval;
            near.sort(Comparator.comparingDouble((Tower t) -> (t.x() - e.x) * (t.x() - e.x) + (t.y() - e.y) * (t.y() - e.y))
                    .thenComparingInt(t -> t.id));
            for (int i = 0; i < Math.min(count, near.size()); i++) {
                Tower t = near.get(i);
                b.disableTower(t, duration);
                b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, t.x(), t.y(), e.def.color()));
            }
        }
    }

    /** Touching it hurts: towers that hit it may be stunned. Few big hits are safer than many small ones. */
    static final class Sting implements EnemyAbility {
        private final double chance, duration;

        Sting(double chance, double duration) {
            this.chance = chance;
            this.duration = duration;
        }

        @Override
        public void onHit(Battle b, Enemy e, Hit h) {
            if (h.dot || h.source == null || !b.combatRng().chance(chance)) return;
            b.disableTower(h.source, duration);
            b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, h.source.x(), h.source.y(), e.def.color()));
        }
    }
}
