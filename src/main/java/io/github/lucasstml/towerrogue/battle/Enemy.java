package io.github.lucasstml.towerrogue.battle;

import io.github.lucasstml.towerrogue.battle.ability.EnemyAbility;
import io.github.lucasstml.towerrogue.content.AffixDef;
import io.github.lucasstml.towerrogue.content.DamageType;
import io.github.lucasstml.towerrogue.content.EnemyDef;
import io.github.lucasstml.towerrogue.content.StatusType;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime enemy. Movement is "distance along a lane"; x/y are derived from it each tick.
 * Fields are public-read for the renderer and abilities; only the battle package and
 * abilities mutate them.
 */
public final class Enemy {
    public final int id;
    public final EnemyDef def;
    public final List<AffixDef> affixes;
    public final int wave;
    /** HP scale of this enemy (act/floor/difficulty); summons inherit it. */
    public final double scale;
    /** Asked for many thousand times a tick, and they never change. */
    private final boolean elite, flies;
    private final double radius;

    Lane lane;
    int laneIndex;
    double dist;
    public double x, y;
    public double maxHp, hp;
    public double maxShield, shield;
    public double armor;
    public double baseSpeed;
    public double speedMult = 1.0;
    public double currentSpeed;
    public double invulnerable;
    /** HP cannot drop below this until a phase ability clears it (boss phase gates). */
    public double hpFloor;
    public double timeSinceHit;
    public boolean alive = true;
    public boolean leaked;
    /** Pays no mana when killed (relic twins). */
    public boolean barren;
    /** A boss that reached the castle: it stays there and hammers it until one of them falls. */
    public boolean sieging;
    /** Already paid its arrival damage (a boss pushed off the castle and back does not pay twice). */
    boolean arrived;
    /** Fractions of a castle HP point dealt by the siege, carried to the next tick. */
    double siegeCarry;
    /** 0 for a first form; +1 for every boss transformation. */
    public int form;
    /** Seconds left underground: towers cannot target it and hits in flight miss. */
    public double hidden;
    /** Seconds left standing still (shells, bone piles, transformations). */
    public double rooted;
    /** Seconds left as a ghost (physical damage mostly passes through); the renderer may fade it. */
    public double ghost;
    /** Seconds left pulled down to the ground (a flyer that towers without hit_air can hit). */
    public double grounded;
    /** 0 for an original, +1 for every copy made of it (mitosis, mirror images). */
    public int generation;
    /** Only lets some damage through; null for almost everyone. */
    Ward ward;
    /** Seconds until a temporary ward fades; 0 for a permanent one. */
    private double wardTime;
    long immuneShownUntil;
    private double hasteMult = 1, hasteTime;
    private double guardArmor, guardTime;
    public final StatusEffects status = new StatusEffects();
    final List<EnemyAbility> abilities = new ArrayList<>();

    Enemy(int id, EnemyDef def, List<AffixDef> affixes, int wave, double scale) {
        this.id = id;
        this.def = def;
        this.affixes = List.copyOf(affixes);
        this.wave = wave;
        this.scale = scale;
        this.elite = !this.affixes.isEmpty();
        this.flies = def.flying();
        this.radius = def.radius() * (elite ? 1.15 : 1.0);
    }

    public boolean elite() {
        return elite;
    }

    public boolean boss() {
        return def.boss();
    }

    public boolean flying() {
        return flies && grounded <= 0;
    }

    public double radius() {
        return radius;
    }

    public double resistance(DamageType t) {
        return def.resistance(t);
    }

    public double statusResistance(StatusType t) {
        double r = def.statusResistance(t);
        for (AffixDef a : affixes) r = Math.max(r, a.statusResist().getOrDefault(t, 0.0));
        return r;
    }

    public Ward ward() {
        return ward;
    }

    /** @param seconds how long it lasts, or 0 for good */
    public void ward(Ward ward, double seconds) {
        this.ward = ward;
        this.wardTime = seconds;
    }

    /** False if every hit of this tower would be shrugged off right now. */
    public boolean canBeHurtBy(Tower t) {
        return invulnerable <= 0 && (ward == null || ward.vulnerableTo(t, this));
    }

    /** Distance still to walk; smaller means closer to the base ("first" targeting). */
    public double remaining() {
        return lane.length() - dist;
    }

    public double progress() {
        return dist / lane.length();
    }

    public double hpFraction() {
        return maxHp <= 0 ? 0 : hp / maxHp;
    }

    /** Temporary speed multiplier; the strongest active one wins. */
    public void haste(double mult, double seconds) {
        hasteMult = hasteTime > 0 ? Math.max(hasteMult, mult) : mult;
        hasteTime = Math.max(hasteTime, seconds);
    }

    public boolean hasted() {
        return hasteTime > 0;
    }

    /** Temporary flat armor lent by an ally; the strongest active one wins. */
    public void lendArmor(double amount, double seconds) {
        double best = guardTime > 0 ? Math.max(guardArmor, amount) : amount;
        armor += best - guardArmor;
        guardArmor = best;
        guardTime = Math.max(guardTime, seconds);
    }

    /** Unit vector of the walking direction. */
    public void heading(double[] out) {
        lane.positionAt(Math.max(0, Math.min(lane.length() - 0.2, dist)), out);
        double ax = out[0], ay = out[1];
        lane.positionAt(Math.max(0, Math.min(lane.length() - 0.2, dist)) + 0.2, out);
        double dx = out[0] - ax, dy = out[1] - ay, n = Math.max(1e-9, Math.sqrt(dx * dx + dy * dy));
        out[0] = dx / n;
        out[1] = dy / n;
    }

    /** Recomputes x/y after an ability changed {@link #dist}. */
    public void syncPosition() {
        double[] p = new double[2];
        lane.positionAt(dist, p);
        x = p[0];
        y = p[1];
    }

    public Lane lane() {
        return lane;
    }

    public double dist() {
        return dist;
    }

    public int laneIndex() {
        return laneIndex;
    }

    public void setDist(double d) {
        this.dist = Math.max(0, Math.min(lane.length() - 0.05, d));
    }

    /** Position after walking {@code extra} more tiles; used by ground-targeted shells. */
    public void predict(double extra, double[] out) {
        lane.positionAt(dist + extra, out);
    }

    void update(Battle battle, double dt) {
        if (!alive) return;
        if (invulnerable > 0) invulnerable = Math.max(0, invulnerable - dt);
        timeSinceHit += dt;
        if (wardTime > 0 && (wardTime -= dt) <= 0) ward = null;
        hidden = Math.max(0, hidden - dt);
        ghost = Math.max(0, ghost - dt);
        grounded = Math.max(0, grounded - dt);
        rooted = Math.max(0, rooted - dt);
        hasteTime = Math.max(0, hasteTime - dt);
        if (guardTime > 0 && (guardTime -= dt) <= 0) {
            armor -= guardArmor;
            guardArmor = 0;
        }
        // Stops as soon as one of them kills it, so a dead enemy summons or heals nothing.
        for (int i = 0; i < abilities.size() && alive; i++) abilities.get(i).update(battle, this, dt);
        status.tick(battle, this, dt);
        if (!alive) return;
        if (sieging) {
            // Pushed off the castle: it walks back in (and pays no second arrival).
            if (dist < lane.length() - 0.3) sieging = false;
            else {
                currentSpeed = 0;
                battle.siege(this, dt);
                return;
            }
        }
        currentSpeed = rooted > 0 ? 0 : baseSpeed * speedMult * (hasteTime > 0 ? hasteMult : 1) * status.speedFactor();
        dist += currentSpeed * dt;
        double[] p = battle.scratch;
        lane.positionAt(dist, p);
        x = p[0];
        y = p[1];
        if (dist >= lane.length()) battle.leak(this);
    }
}
