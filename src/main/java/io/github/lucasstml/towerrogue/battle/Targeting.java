package io.github.lucasstml.towerrogue.battle;

import io.github.lucasstml.towerrogue.content.TargetMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Spatial queries and target priority (Strategy per {@link TargetMode}).
 * A linear scan is used on purpose: with at most a few hundred enemies it is faster and
 * simpler than maintaining a spatial index, and its iteration order is deterministic.
 */
public final class Targeting {

    public boolean inRange(Tower t, Enemy e) {
        if (!e.alive || e.hidden > 0) return false;
        if (e.flying() && !t.hitsAir()) return false;
        double r = t.range() + e.radius() * 0.5;
        double dx = e.x - t.x(), dy = e.y - t.y();
        return dx * dx + dy * dy <= r * r;
    }

    public List<Enemy> allInRange(Tower t, List<Enemy> enemies) {
        List<Enemy> out = new ArrayList<>();
        double range = t.range(), tx = t.x(), ty = t.y();
        boolean air = t.hitsAir();
        for (int i = 0, n = enemies.size(); i < n; i++) {
            Enemy e = enemies.get(i);
            if (!e.alive || e.hidden > 0 || (!air && e.flying())) continue;
            double r = range + e.radius() * 0.5, dx = e.x - tx, dy = e.y - ty;
            if (dx * dx + dy * dy <= r * r) out.add(e);
        }
        return out;
    }

    /** Up to {@code count} distinct targets ordered by the tower's priority. */
    public List<Enemy> select(Tower t, List<Enemy> enemies, int count) {
        List<Enemy> candidates = allInRange(t, enemies);
        int n = candidates.size();
        if (n <= 1 || count <= 0) return candidates;
        // Only the first few are wanted, so they are picked one by one instead of sorting everybody.
        boolean[] immune = new boolean[n];
        double[] key = new double[n];
        for (int i = 0; i < n; i++) {
            Enemy e = candidates.get(i);
            immune[i] = !e.canBeHurtBy(t);
            key[i] = priority(t, e);
        }
        int wanted = Math.min(count, n);
        for (int k = 0; k < wanted; k++) {
            int best = k;
            for (int i = k + 1; i < n; i++) if (before(candidates, immune, key, i, best)) best = i;
            if (best == k) continue;
            Enemy e = candidates.get(best);
            candidates.set(best, candidates.get(k));
            candidates.set(k, e);
            boolean im = immune[best];
            immune[best] = immune[k];
            immune[k] = im;
            double d = key[best];
            key[best] = key[k];
            key[k] = d;
        }
        return n > count ? new ArrayList<>(candidates.subList(0, count)) : candidates;
    }

    /** Smaller goes first. */
    private static double priority(Tower t, Enemy e) {
        return switch (t.targetMode()) {
            case FIRST -> e.remaining();
            case LAST -> -e.remaining();
            case STRONGEST -> -(e.hp + e.shield);
            case WEAKEST -> e.hp + e.shield;
            case CLOSEST -> (e.x - t.x()) * (e.x - t.x()) + (e.y - t.y()) * (e.y - t.y());
        };
    }

    /** Whatever a tower cannot hurt goes last, so it doesn't waste shots on a phasing boss or a warded enemy. */
    private static boolean before(List<Enemy> all, boolean[] immune, double[] key, int a, int b) {
        if (immune[a] != immune[b]) return immune[b];
        if (key[a] != key[b]) return key[a] < key[b];
        return all.get(a).id < all.get(b).id;
    }

    /** The closest enemy a tower can hurt, or simply the closest one if there is none. */
    Enemy nearestFor(Tower t, double x, double y, double range, List<Enemy> exclude, List<Enemy> enemies) {
        List<Enemy> skip = new ArrayList<>(exclude);
        for (Enemy e : enemies) if (e.ward != null && !e.canBeHurtBy(t)) skip.add(e);
        Enemy best = nearestExcept(x, y, range, t.hitsAir(), skip, enemies);
        return best != null || skip.size() == exclude.size() ? best : nearestExcept(x, y, range, t.hitsAir(), exclude, enemies);
    }

    public Enemy nearestExcept(double x, double y, double range, boolean hitAir, List<Enemy> exclude, List<Enemy> enemies) {
        Enemy best = null;
        double bestD2 = range * range;
        for (Enemy e : enemies) {
            if (!e.alive || e.hidden > 0 || (e.flying() && !hitAir) || exclude.contains(e)) continue;
            double d2 = (e.x - x) * (e.x - x) + (e.y - y) * (e.y - y);
            if (d2 <= bestD2) {
                bestD2 = d2;
                best = e;
            }
        }
        return best;
    }

    /** Enemies whose body overlaps the circle; {@code layer}: 0 ground only, 1 air only, 2 both. */
    public List<Enemy> inRadius(double x, double y, double r, int layer, List<Enemy> enemies) {
        List<Enemy> out = new ArrayList<>();
        for (int i = 0, n = enemies.size(); i < n; i++) {
            Enemy e = enemies.get(i);
            if (touches(e, x, y, r, layer)) out.add(e);
        }
        return out;
    }

    /** How many {@link #inRadius} would find. */
    public int countInRadius(double x, double y, double r, int layer, List<Enemy> enemies) {
        int found = 0;
        for (int i = 0, n = enemies.size(); i < n; i++) if (touches(enemies.get(i), x, y, r, layer)) found++;
        return found;
    }

    private static boolean touches(Enemy e, double x, double y, double r, int layer) {
        double dx = e.x - x, dy = e.y - y, rr = r + e.radius() * 0.5;
        if (dx * dx + dy * dy > rr * rr || !e.alive || e.hidden > 0) return false;
        return layer == 2 || (layer == 1) == e.flying();
    }
}
