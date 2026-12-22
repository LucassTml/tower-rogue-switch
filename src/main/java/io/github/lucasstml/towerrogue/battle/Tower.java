package io.github.lucasstml.towerrogue.battle;

import io.github.lucasstml.towerrogue.content.AttackKind;
import io.github.lucasstml.towerrogue.content.DamageType;
import io.github.lucasstml.towerrogue.content.OnHitDef;
import io.github.lucasstml.towerrogue.content.Stat;
import io.github.lucasstml.towerrogue.content.StatSheet;
import io.github.lucasstml.towerrogue.content.StatusType;
import io.github.lucasstml.towerrogue.content.TargetMode;
import io.github.lucasstml.towerrogue.content.TowerDef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runtime tower. Its {@link StatSheet} is recomputed by the battle whenever something that
 * could change it happens (placement, upgrade, synergy change), never per frame. Aura
 * buffs from support towers are the only per-tick values.
 */
public final class Tower {
    public final int id;
    public final TowerDef def;
    public final int cx, cy;
    public final boolean onRune;

    int level = 1;
    TowerDef.Branch branch;
    int invested;
    TargetMode targetMode;
    StatSheet stats;
    List<OnHitDef> onHit = List.of();
    double cooldown;
    double disabled;
    /** Facing angle in radians (cosmetic, but cheap to keep in the simulation). */
    public double aim;
    double auraDamage;
    double auraSpeed;
    double auraRange;
    /** Temporary buff from powers. */
    double boostDamage, boostSpeed, boostTime;
    /** Temporary attack slow from enemies (slime, wails). */
    double slowPct, slowTime;
    /** Attack speed granted by relic hooks, which keep it up to date themselves. */
    double hookSpeed;
    /** Waves cleared since it was built (growth). */
    int wavesGrown;
    int souls;
    private double spin;
    private double idle;
    private Enemy beamTarget;
    private int beamHits;
    private List<Enemy> beamTargets = List.of();
    /** Field towers: consecutive hits per enemy id and the time of the last one. Looked up only, never iterated. */
    private final Map<Integer, double[]> grips = new HashMap<>();
    int kills;
    double damageDealt;
    /** Mirror shrine next to it: fraction of each attack thrown at a second enemy, valid until mirrorUntil (tick). */
    double mirrorPct;
    long mirrorUntil = -1;
    private long lastSplit = -1;
    private boolean splitting;
    /** Moon altar buff, refreshed every tick while it lasts. */
    double lunarDamage, lunarSpeed, lunarTime;
    /** Bone organ: attacks made. Piggy bank: mana stored. */
    private int notes;
    double stored;
    private double raiseCooldown, fenceFx;
    private int puddlesLaid;
    private final List<Zone> puddles = new ArrayList<>();
    private Projectile dragon;

    Tower(int id, TowerDef def, int cx, int cy, boolean onRune, int invested) {
        this.id = id;
        this.def = def;
        this.cx = cx;
        this.cy = cy;
        this.onRune = onRune;
        this.invested = invested;
        this.targetMode = def.defaultTarget();
        this.aim = -Math.PI / 2;
    }

    public double x() { return cx + 0.5; }
    public double y() { return cy + 0.5; }
    public int level() { return level; }
    public TowerDef.Branch branch() { return branch; }
    public int invested() { return invested; }
    public TargetMode targetMode() { return targetMode; }
    public StatSheet stats() { return stats; }
    public List<OnHitDef> onHit() { return onHit; }
    public double disabled() { return disabled; }
    public int kills() { return kills; }
    public double damageDealt() { return damageDealt; }
    public double auraDamage() { return auraDamage; }
    public double auraSpeed() { return auraSpeed; }
    public double range() { return stats.get(Stat.RANGE) * (1 + auraRange); }
    public double auraRange() { return auraRange; }
    public int souls() { return souls; }
    /** Current spin-up bonus to attack speed (0.5 = +50%). */
    public double spin() { return spin; }
    /** Enemies currently hit by the tower's beams, main target first (empty for other towers). */
    public List<Enemy> beamTargets() { return beamTargets; }
    /** 0..1, how far the beam has ramped up on its target. */
    public double beamHeat() {
        double max = stats.get(Stat.RAMP_MAX);
        return max <= 0 ? 0 : Math.min(1, beamHits * stats.get(Stat.RAMP) / max);
    }
    public boolean hitsAir() { return stats.flag(Stat.HIT_AIR); }

    public boolean isMaxLevel() {
        return level >= def.maxLevel();
    }

    public boolean providesAura() {
        return stats.get(Stat.SUPPORT_DAMAGE) > 0 || stats.get(Stat.SUPPORT_SPEED) > 0
                || stats.get(Stat.SUPPORT_RANGE) > 0 || stats.get(Stat.WEALTH) > 0;
    }

    /** Multiplier from growing with every cleared wave. */
    public double growth() {
        return 1 + stats.get(Stat.GROWTH) * wavesGrown;
    }

    /** Damage per hit including aura buffs. */
    public double effectiveDamage() {
        return stats.get(Stat.DAMAGE) * (1 + auraDamage + boostDamage + lunarDamage) * growth() * (1 + stats.get(Stat.SOULS) * souls);
    }

    public double effectiveCooldown() {
        return stats.get(Stat.COOLDOWN) / (stats.get(Stat.ATTACK_SPEED) * (1 - slowPct) * Math.max(0.1, 1 + auraSpeed + boostSpeed + hookSpeed + lunarSpeed) * (1 + spin));
    }

    /** Rough damage per second for the UI (ignores splash/chains/effects). */
    public double estimatedDps() {
        if (def.kind() == AttackKind.SUPPORT || def.kind() == AttackKind.GENERATOR) return 0;
        double critFactor = 1 + stats.get(Stat.CRIT_CHANCE) * (stats.get(Stat.CRIT_MULT) - 1);
        double targets = multishot();
        return effectiveDamage() * critFactor * targets / effectiveCooldown();
    }

    private int multishot() {
        if (def.kind() == AttackKind.GRAB) return (int) stats.get(Stat.MULTISHOT);
        if (def.kind() != AttackKind.PROJECTILE && def.kind() != AttackKind.SAW) return 1;
        int n = (int) stats.get(Stat.MULTISHOT);
        return stats.get(Stat.HEADS) > 0 ? n - 1 + heads() : n;
    }

    /** Hydra: two heads, plus one for every wave cleared since it was built, up to its max. */
    public int heads() {
        return (int) Math.max(1, Math.min(stats.get(Stat.HEADS), 2 + wavesGrown));
    }

    /** Dragon egg: has it hatched yet? */
    public boolean hatched() {
        return wavesGrown >= stats.get(Stat.HATCH);
    }

    /** Moon altar: night on even waves, day on odd ones. */
    public static boolean night(Battle b) {
        return b.wavesStarted() > 0 && b.wavesStarted() % 2 == 0;
    }

    /** Mana a piggy bank holds. */
    public double stored() {
        return stored;
    }

    /** Applies a temporary buff (the stronger one wins while both last). */
    public void boost(double damage, double speed, double seconds) {
        boostDamage = Math.max(boostDamage, damage);
        boostSpeed = Math.max(boostSpeed, speed);
        boostTime = Math.max(boostTime, seconds);
    }

    public void addHookSpeed(double delta) { hookSpeed += delta; }

    public double boostTime() { return boostTime; }

    /** Dev inspector: the temporary multipliers and counters on top of the stat sheet. */
    public List<String> debugState() {
        List<String> out = new ArrayList<>();
        if (auraDamage != 0 || auraSpeed != 0 || auraRange != 0) out.add(String.format(java.util.Locale.ROOT, "Auras: %+.0f%% damage, %+.0f%% speed, %+.0f%% range", auraDamage * 100, auraSpeed * 100, auraRange * 100));
        if (boostTime > 0) out.add(String.format(java.util.Locale.ROOT, "Boost: %+.0f%% damage, %+.0f%% speed for %.1fs", boostDamage * 100, boostSpeed * 100, boostTime));
        if (slowTime > 0) out.add(String.format(java.util.Locale.ROOT, "Slowed: -%.0f%% speed for %.1fs", slowPct * 100, slowTime));
        if (hookSpeed != 0) out.add(String.format(java.util.Locale.ROOT, "Relic speed: %+.0f%%", hookSpeed * 100));
        if (lunarTime > 0) out.add(String.format(java.util.Locale.ROOT, "Moon: %+.0f%% damage, %+.0f%% speed", lunarDamage * 100, lunarSpeed * 100));
        if (mirrorUntil >= 0) out.add(String.format(java.util.Locale.ROOT, "Mirror split: %.0f%%", mirrorPct * 100));
        if (disabled > 0) out.add(String.format(java.util.Locale.ROOT, "Disabled for %.1fs", disabled));
        if (growth() != 1) out.add(String.format(java.util.Locale.ROOT, "Growth: x%.2f (%d waves)", growth(), wavesGrown));
        if (beamHits > 0) out.add("Beam hits on target: " + beamHits + String.format(java.util.Locale.ROOT, " (ramp %.0f%%)", beamHeat() * 100));
        if (stored > 0) out.add("Piggy bank holds " + (int) stored + " mana");
        if (souls > 0) out.add("Souls: " + souls);
        out.add(String.format(java.util.Locale.ROOT, "Next attack in %.2fs · invested %d mana · target %s", Math.max(0, cooldown), invested, targetMode.label));
        return out;
    }

    /** Slows attacks by a fraction for a while (the stronger slow wins while both last). */
    public void slow(double pct, double seconds) {
        slowPct = Math.min(0.75, Math.max(slowPct, pct));
        slowTime = Math.max(slowTime, seconds);
    }

    public double slowTime() { return slowTime; }

    void update(Battle b, double dt) {
        if (boostTime > 0) {
            boostTime -= dt;
            if (boostTime <= 0) boostTime = boostDamage = boostSpeed = 0;
        }
        if (slowTime > 0 && (slowTime -= dt) <= 0) slowTime = slowPct = 0;
        if (lunarTime > 0 && (lunarTime -= dt) <= 0) lunarTime = lunarDamage = lunarSpeed = 0;
        if (raiseCooldown > 0) raiseCooldown -= dt;
        if (disabled > 0) {
            disabled = Math.max(0, disabled - dt);
            return;
        }
        switch (def.kind()) {
            case SUPPORT -> { // constant auras are applied by the battle
                rally(b, dt);
                reflect(b);
            }
            case GENERATOR -> {
                if (b.state() != Battle.State.WAVE) return;
                cooldown -= dt;
                if (cooldown <= 0) {
                    cooldown += effectiveCooldown();
                    int amount = (int) Math.round(stats.get(Stat.INCOME));
                    if (stats.get(Stat.GOLD_RATE) > 0) {
                        stored += amount;
                        b.emit(Fx.text(x(), y() - 0.4, "+" + amount + " saved", 0xF29BC1));
                    } else if (amount > 0) {
                        b.addMana(amount);
                        b.emit(Fx.text(x(), y() - 0.4, "+" + amount, 0x5AB0FF));
                    }
                }
            }
            case TAR -> tar(b, dt);
            case NECRO -> attack(b, dt);
            case FENCE -> fence(b, dt);
            case FORGE -> forge(b, dt);
            case MOON -> moon(b, dt);
            case EGG -> {
                if (!hatched()) return;
                if (dragon == null || !dragon.alive) {
                    dragon = Projectile.dragon(this);
                    b.addProjectile(dragon);
                }
                attack(b, dt);
            }
            case TRAP -> layTrap(b, dt);
            case CLOUD -> {
                for (int i = b.countProjectiles(this); i < (int) stats.get(Stat.CHARGES); i++) b.addProjectile(Projectile.cloud(this, i));
            }
            default -> attack(b, dt);
        }
    }

    private void rally(Battle b, double dt) {
        double seconds = stats.get(Stat.RALLY_TIME);
        if (seconds <= 0 || b.state() != Battle.State.WAVE) return;
        cooldown -= dt;
        if (cooldown > 0) return;
        cooldown += effectiveCooldown();
        double power = stats.get(Stat.STATUS_POWER), r = range();
        b.emit(Fx.at(Fx.Type.PULSE, x(), y(), r, def.color()));
        for (Tower t : b.towers()) {
            if (t == this || Math.hypot(t.x() - x(), t.y() - y()) > r) continue;
            t.boost(stats.get(Stat.RALLY_DAMAGE) * power, stats.get(Stat.RALLY_SPEED) * power, seconds);
            b.emit(Fx.at(Fx.Type.SPAWN, t.x(), t.y(), 0.6, def.color()));
        }
    }

    private void layTrap(Battle b, double dt) {
        if (cooldown > 0) cooldown -= dt;
        if (cooldown > 0 || b.countProjectiles(this) >= (int) stats.get(Stat.CHARGES)) return;
        double[] spot = b.trapSpot(this);
        cooldown += effectiveCooldown();
        if (spot != null) b.addProjectile(Projectile.trap(this, spot[0], spot[1]));
    }

    private void attack(Battle b, double dt) {
        if (cooldown > 0) cooldown -= dt;
        if (cooldown > 0) return;
        List<Enemy> targets = pick(b);
        if (targets.isEmpty()) {
            cooldown = 0; // stay ready, fire the moment something enters range
            idle += dt;
            if (idle > 1) spin = 0;
            beamTarget = null;
            beamTargets = List.of();
            beamHits = 0;
            return;
        }
        idle = 0;
        if ((def.kind() == AttackKind.SWARM || def.kind() == AttackKind.CART) && b.countProjectiles(this) >= (int) stats.get(Stat.CHARGES)) return;
        Enemy primary = targets.get(0);
        aim = Math.atan2(primary.y - y(), primary.x - x());
        cooldown += effectiveCooldown();
        spin = Math.min(stats.get(Stat.SPIN_MAX), spin + stats.get(Stat.SPIN));
        switch (def.kind()) {
            case PROJECTILE -> {
                int every = (int) stats.get(Stat.CRESCENDO);
                if (every > 0 && ++notes % every == 0) {
                    b.emit(Fx.at(Fx.Type.SHOCKWAVE, x(), y(), range(), def.color()));
                    pulse(b, 2);
                    return;
                }
                for (Enemy t : targets) b.fireProjectile(this, t);
                b.emit(Fx.at(Fx.Type.MUZZLE, x() + Math.cos(aim) * 0.35, y() + Math.sin(aim) * 0.35, 0, def.color()));
            }
            case CHAIN, NECRO -> chain(b, primary);
            case PULSE -> pulse(b, 1);
            case MOON -> pulse(b, night(b) ? 1.5 : 1);
            case BEAM -> beam(b, primary);
            case CONE -> cone(b);
            case LINE -> line(b);
            case FIELD -> field(b);
            case SAW -> {
                for (Enemy t : targets) b.throwSaw(this, Math.atan2(t.y - y(), t.x - x()));
            }
            case SWARM -> b.addProjectile(Projectile.bee(this));
            case VORTEX -> vortex(b);
            case CART -> cart(b, primary);
            case GEYSER -> geyser(b, primary);
            case GRAB -> grab(b, targets);
            case EGG -> breathe(b, primary);
            default -> { }
        }
    }

    private void chain(Battle b, Enemy first) {
        List<Enemy> hit = new ArrayList<>();
        double dmg = effectiveDamage();
        double fromX = x(), fromY = y() - 0.3;
        Enemy current = first;
        int jumps = (int) stats.get(Stat.CHAIN);
        double chainRange = stats.get(Stat.CHAIN_RANGE);
        for (int j = 0; j <= jumps && current != null; j++) {
            b.emit(Fx.line(Fx.Type.CHAIN, fromX, fromY, current.x, current.y, def.color()));
            fromX = current.x;
            fromY = current.y;
            hit.add(current);
            b.strike(this, current, dmg);
            dmg *= 0.85;
            current = b.targeting().nearestFor(this, fromX, fromY, chainRange, hit, b.enemies());
        }
    }

    private void pulse(Battle b, double mult) {
        double r = range();
        b.emit(Fx.at(Fx.Type.PULSE, x(), y(), Math.min(r, 9), def.color()));
        List<Enemy> inRange = b.targeting().allInRange(this, b.enemies());
        double dmg = effectiveDamage() * mult;
        for (Enemy e : inRange) b.strike(this, e, dmg);
    }

    /** Stays on its target while it can and hits harder the longer it does. */
    private void beam(Battle b, Enemy preferred) {
        if (beamTarget == null || !b.targeting().inRange(this, beamTarget) || !beamTarget.canBeHurtBy(this) && preferred.canBeHurtBy(this)) {
            beamTarget = preferred;
            beamHits = 0;
        }
        Enemy main = beamTarget;
        aim = Math.atan2(main.y - y(), main.x - x());
        List<Enemy> lit = new ArrayList<>();
        lit.add(main);
        int split = (int) stats.get(Stat.SPLIT);
        if (split > 0) {
            for (Enemy e : b.targeting().select(this, b.enemies(), split + 1)) {
                if (e != main && lit.size() <= split) lit.add(e);
            }
        }
        beamTargets = List.copyOf(lit);
        double dmg = effectiveDamage() * (1 + Math.min(stats.get(Stat.RAMP_MAX), beamHits * stats.get(Stat.RAMP)));
        if (main.canBeHurtBy(this)) beamHits++;
        double ox = x(), oy = y() - 0.4;
        for (Enemy e : lit) {
            double ex = e.x, ey = e.y;
            b.emit(new Fx(Fx.Type.BEAM, ox, oy, ex, ey, beamHeat(), def.color(), def.id()));
            b.strike(this, e, e == main ? dmg : dmg * 0.5);
            if (e == main) {
                ox = ex;
                oy = ey;
            }
        }
    }

    private void cone(Battle b) {
        double half = Math.toRadians(stats.get(Stat.CONE)) / 2, r = range();
        b.emit(new Fx(Fx.Type.CONE, x(), y(), x() + Math.cos(aim) * r, y() + Math.sin(aim) * r, half * 2, def.color(), def.id()));
        double dmg = effectiveDamage();
        for (Enemy e : b.targeting().allInRange(this, b.enemies())) {
            double off = Math.atan2(e.y - y(), e.x - x()) - aim;
            off = Math.abs(Math.atan2(Math.sin(off), Math.cos(off)));
            if (off <= half + 0.12) b.strike(this, e, dmg);
        }
    }

    private void line(Battle b) {
        double reach = 18, ux = Math.cos(aim), uy = Math.sin(aim), width = stats.get(Stat.SPLASH);
        b.emit(new Fx(Fx.Type.BEAM, x(), y() - 0.3, x() + ux * reach, y() + uy * reach, 1, def.color(), def.id()));
        double dmg = effectiveDamage();
        for (Enemy e : b.targeting().inRadius(x(), y(), reach, hitsAir() ? 2 : 0, b.enemies())) {
            double dx = e.x - x(), dy = e.y - y();
            if (dx * ux + dy * uy >= 0 && Math.abs(dx * uy - dy * ux) <= width + e.radius() * 0.5) b.strike(this, e, dmg);
        }
    }

    private void field(Battle b) {
        double dmg = effectiveDamage(), ramp = stats.get(Stat.RAMP), max = stats.get(Stat.RAMP_MAX);
        double chill = stats.get(Stat.CHILL);
        for (Enemy e : b.targeting().allInRange(this, b.enemies())) {
            if (chill > 0) {
                double[] cold = grips.computeIfAbsent(e.id, k -> new double[2]);
                if (b.time() - cold[1] > 1.5) cold[0] = 0;
                cold[0] += effectiveCooldown();
                cold[1] = b.time();
                if (cold[0] >= chill && !e.status.frozen()) {
                    cold[0] = 0;
                    b.applyStatus(e, StatusType.FREEZE, 0, stats.get(Stat.FREEZE_TIME), this);
                    b.emit(Fx.at(Fx.Type.SHATTER, e.x, e.y, e.radius(), 0xBFF0FF));
                }
            }
            if (dmg <= 0) {
                for (OnHitDef o : onHit) b.applyStatus(e, o.status(), o.magnitude(), o.duration(), this);
                afterStrike(b, e, 0, false);
                continue;
            }
            double mult = 1;
            if (ramp > 0) {
                double[] grip = grips.computeIfAbsent(e.id, k -> new double[2]);
                if (b.time() - grip[1] > 1.5) grip[0] = 0;
                mult += Math.min(max, grip[0] * ramp);
                grip[0]++;
                grip[1] = b.time();
            }
            b.strike(this, e, dmg * mult);
        }
    }

    /** Opens on the enemy with the most company in range. */
    private void vortex(Battle b) {
        double r = stats.get(Stat.SPLASH), pull = stats.get(Stat.PULL);
        int layer = hitsAir() ? 2 : 0;
        Enemy best = null;
        int most = 0;
        for (Enemy e : b.targeting().allInRange(this, b.enemies())) {
            int n = b.targeting().countInRadius(e.x, e.y, r, layer, b.enemies()) + (e.canBeHurtBy(this) ? 1000 : 0);
            if (n > most) {
                most = n;
                best = e;
            }
        }
        if (best == null) return;
        double zx = best.x, zy = best.y, tick = 0.1;
        int[] count = {0};
        b.emit(Fx.at(Fx.Type.SHOCKWAVE, zx, zy, r, def.color()));
        b.addZone(new Zone(def.id(), zx, zy, r, def.color(), stats.get(Stat.LINGER), tick, bt -> {
            boolean crush = count[0]++ % 3 == 0;
            double dmg = effectiveDamage();
            for (Enemy e : bt.targeting().inRadius(zx, zy, r, layer, bt.enemies())) {
                bt.dragTowards(e, zx, zy, pull * tick);
                if (crush) bt.strike(this, e, dmg);
            }
        }, null));
    }

    // =================================================================== v3.3 mechanics

    /** Tar this flammable lights every puddle itself (otherwise every third one). */
    private static final double SELF_LIGHTING = 5;

    /** Subscribes the tower rules that react to battle events (raising the dead, wave rewards, smashing banks). */
    static void attachRules(Battle b) {
        b.bus().subscribe(BattleEvents.EnemyKilled.class, ev -> {
            for (int i = 0; i < b.towers().size(); i++) b.towers().get(i).enemyDied(b, ev.enemy());
        });
        b.bus().subscribe(BattleEvents.WaveCleared.class, ev -> {
            for (int i = 0; i < b.towers().size(); i++) b.towers().get(i).waveCleared(b);
        });
        b.bus().subscribe(BattleEvents.TowerSold.class, ev -> ev.tower().smash(b));
    }

    /** Targets in priority order: flyers first for towers that hunt them, nothing inside a dead zone. */
    private List<Enemy> pick(Battle b) {
        int n = multishot();
        double min = stats.get(Stat.MIN_RANGE);
        boolean air = stats.get(Stat.AIR_BONUS) > 0;
        if (min <= 0 && !air) return b.targeting().select(this, b.enemies(), n);
        List<Enemy> all = b.targeting().select(this, b.enemies(), 9999), out = new ArrayList<>();
        if (air) for (Enemy e : all) if (e.def.flying() && e.canBeHurtBy(this) && out.size() < n) out.add(e);
        for (Enemy e : all) {
            if (out.size() < n && !out.contains(e) && Math.hypot(e.x - x(), e.y - y()) >= min) out.add(e);
        }
        return out;
    }

    /** Changes to a hit of this tower before it lands. */
    double beforeStrike(Enemy e, double dmg) {
        double air = stats.get(Stat.AIR_BONUS);
        return air > 0 && e.def.flying() ? dmg * (1 + air) : dmg;
    }

    /** What a hit of this tower does besides damage: stuns, grounding, stripping, luck, mirrored copies, lighting tar. */
    void afterStrike(Battle b, Enemy e, double dmg, boolean explosive) {
        if (def.damageType() == DamageType.FIRE) igniteAt(b, e.x, e.y);
        if (e.alive) {
            double stun = stats.get(Stat.STUN), ground = stats.get(Stat.GROUND), strip = stats.get(Stat.ARMOR_STRIP);
            if (stun > 0) b.hold(e, stun);
            if (ground > 0 && e.def.flying()) e.grounded = Math.max(e.grounded, ground * (e.boss() ? 0.35 : 1));
            if (strip > 0 && e.armor > 0) e.armor = Math.max(0, e.armor - strip);
            double luck = stats.get(Stat.LUCK);
            if (luck > 0 && !splitting && b.combatRng().chance(luck)) oddLuck(b, e, dmg, explosive);
        }
        if (splitting || dmg <= 0 || b.tick() > mirrorUntil || lastSplit == b.tick()) return;
        lastSplit = b.tick();
        Enemy other = b.targeting().nearestFor(this, e.x, e.y, 2.5, List.of(e), b.enemies());
        if (other == null) return;
        splitting = true;
        b.emit(Fx.line(Fx.Type.CHAIN, e.x, e.y, other.x, other.y, 0xDDEBFF));
        b.strike(this, other, dmg * mirrorPct, false, List.of(), explosive);
        splitting = false;
    }

    /** Black cat: something odd happens to the enemy (or to you). */
    private void oddLuck(Battle b, Enemy e, double dmg, boolean explosive) {
        String text;
        switch (b.combatRng().nextInt(5)) {
            case 0 -> {
                b.applyStatus(e, StatusType.FREEZE, 0, 1.2, this);
                text = "HISS!";
            }
            case 1 -> {
                b.applyStatus(e, StatusType.VULNERABLE, 0.3, 4, this);
                text = "CURSED";
            }
            case 2 -> {
                b.addMana(3);
                text = "LUCKY +3";
            }
            case 3 -> {
                splitting = true;
                b.strike(this, e, dmg, false, onHit, explosive);
                splitting = false;
                text = "NINE LIVES";
            }
            default -> {
                b.pushBack(e, 1.5);
                text = "BAD OMEN";
            }
        }
        b.emit(Fx.text(e.x, e.y - 0.7, text, 0xC9A0FF));
    }

    /** Mirror shrine: marks the towers around it so their attacks split. */
    private void reflect(Battle b) {
        double m = stats.get(Stat.MIRROR), reach = stats.get(Stat.RANGE) + 0.2;
        if (m <= 0) return;
        for (Tower t : b.towers()) {
            if (t == this || Math.max(Math.abs(t.cx - cx), Math.abs(t.cy - cy)) > reach) continue;
            t.mirrorPct = t.mirrorUntil > b.tick() ? Math.max(t.mirrorPct, m) : m;
            t.mirrorUntil = b.tick() + 1;
        }
    }

    /** Lets an enemy that died nearby rise as a skeleton. */
    private void enemyDied(Battle b, Enemy e) {
        if (def.kind() != AttackKind.NECRO || disabled > 0 || raiseCooldown > 0 || e.boss() || e.def.flying()) return;
        if (Math.hypot(e.x - x(), e.y - y()) > range() + 0.3 || b.countProjectiles(this) >= (int) stats.get(Stat.CHARGES)) return;
        raiseCooldown = effectiveCooldown();
        b.addProjectile(Projectile.walker(this, e.lane, e.dist, stats.get(Stat.TOUGHNESS) * (e.elite() ? 1.5 : 1), 8));
        b.emit(Fx.at(Fx.Type.SPAWN, e.x, e.y, 0.5, def.color()));
        b.emit(Fx.text(e.x, e.y - 0.5, "RISE", def.color()));
    }

    /** Called when a wave is cleared, before the tower counts it as grown. */
    private void waveCleared(Battle b) {
        int grown = wavesGrown + 1;
        if (def.kind() == AttackKind.EGG) {
            int hatch = (int) Math.ceil(stats.get(Stat.HATCH));
            if (grown == hatch) {
                b.emit(Fx.at(Fx.Type.SHOCKWAVE, x(), y(), 1.2, def.color()));
                b.emit(Fx.text(x(), y() - 0.7, "HATCHED!", 0xFFB347));
            } else if (grown < hatch) {
                b.emit(Fx.text(x(), y() - 0.7, "Hatches in " + (hatch - grown), 0xFFD9A0));
            }
        }
        if (stats.get(Stat.HEADS) > 0 && 2 + grown <= stats.get(Stat.HEADS)) {
            b.emit(Fx.text(x(), y() - 0.7, "+1 head", def.color()));
        }
        int gold = (int) Math.round(stats.get(Stat.GOLD_WAVE));
        if (gold > 0) {
            String text = "+" + gold + " gold";
            double roll = b.combatRng().nextDouble();
            if (roll < stats.get(Stat.LUCK)) {
                gold *= 6;
                text = "JACKPOT +" + gold + " gold";
            } else if (roll < 0.5) {
                int coin = (int) Math.round(stats.get(Stat.INCOME) * 5);
                b.addMana(coin);
                text += ", +" + coin + " mana";
            }
            b.stats().add("gold.found", gold);
            b.emit(Fx.text(x(), y() - 0.7, text, 0xF2C14E));
        }
        if (stats.get(Stat.GOLD_RATE) > 0 && b.wavesCleared() >= b.totalWaves()) {
            int paid = (int) Math.floor(stored * stats.get(Stat.GOLD_RATE));
            if (paid > 0) {
                b.stats().add("gold.found", paid);
                b.emit(Fx.text(x(), y() - 0.7, "+" + paid + " gold", 0xF2C14E));
            }
        }
    }

    /** Selling a piggy bank breaks it: the stored mana comes back. */
    private void smash(Battle b) {
        if (stored <= 0) return;
        b.addMana((int) stored);
        b.emit(Fx.text(x(), y() - 0.9, "SMASH +" + (int) stored, 0xF29BC1));
        stored = 0;
    }

    // ------------------------------------------------------------------ tar

    private void tar(Battle b, double dt) {
        puddles.removeIf(Zone::ended);
        if (b.state() != Battle.State.WAVE) return;
        if (cooldown > 0) cooldown -= dt;
        if (cooldown > 0 || puddles.size() >= (int) stats.get(Stat.CHARGES)) return;
        cooldown += effectiveCooldown();
        double r = stats.get(Stat.SPLASH);
        double[] spot = null;
        for (int i = 0; i < 4 && spot == null; i++) {
            double[] s = b.trapSpot(this);
            if (s == null) return;
            spot = s;
            for (Zone z : puddles) if (Math.hypot(z.x - s[0], z.y - s[1]) < r * 1.4) spot = null;
        }
        if (spot == null) return;
        boolean spark = stats.get(Stat.IGNITE) > 0 && (++puddlesLaid % 3 == 0 || stats.get(Stat.IGNITE) >= SELF_LIGHTING);
        puddles.add(puddle(b, spot[0], spot[1], r, spark));
    }

    private Zone puddle(Battle b, double px, double py, double r, boolean spark) {
        Zone[] self = new Zone[1];
        self[0] = new Zone(def.id(), px, py, r, 0x2A2030, stats.get(Stat.LINGER), 0.25, bt -> {
            List<Enemy> in = bt.targeting().inRadius(px, py, r, 0, bt.enemies());
            boolean lit = spark && !in.isEmpty();
            for (Enemy e : in) {
                for (OnHitDef o : onHit) bt.applyStatus(e, o.status(), o.magnitude(), o.duration(), this);
                if (e.status.burnStacks() > 0) lit = true;
            }
            if (lit) ignite(bt, self[0]);
        }, null);
        b.addZone(self[0]);
        return self[0];
    }

    /** Any fire hit near tar sets it ablaze. */
    private static void igniteAt(Battle b, double x, double y) {
        for (int i = 0; i < b.towers().size(); i++) {
            Tower t = b.towers().get(i);
            if (t.puddles.isEmpty()) continue;
            for (Zone z : List.copyOf(t.puddles)) {
                if (!z.ended() && Math.hypot(z.x - x, z.y - y) <= z.radius + 0.3) t.ignite(b, z);
            }
        }
    }

    private void ignite(Battle b, Zone puddle) {
        if (puddle.ended() || stats.get(Stat.IGNITE) <= 0) return;
        puddle.end();
        puddles.remove(puddle);
        double px = puddle.x, py = puddle.y, r = puddle.radius * 1.15, tick = 0.25;
        b.emit(Fx.at(Fx.Type.EXPLOSION, px, py, r, 0xFF8A3D));
        List<OnHitDef> burn = List.of(new OnHitDef(StatusType.BURN, 3 * stats.get(Stat.STATUS_POWER), 2, 1));
        int[] n = {0};
        b.addZone(new Zone("tar_fire", px, py, r, 0xFF7A2A, 4, tick, bt -> {
            if (n[0]++ % 2 == 0) bt.emit(Fx.at(Fx.Type.PULSE, px, py, r, 0xFF7A2A));
            double dmg = effectiveDamage() * stats.get(Stat.IGNITE) * tick;
            for (Enemy e : bt.targeting().inRadius(px, py, r, hitsAir() ? 2 : 0, bt.enemies())) bt.strike(this, e, dmg, false, burn, false);
        }, null));
    }

    // ------------------------------------------------------------------ fence, forge, moon, cart, geyser, grab, dragon

    private void fence(Battle b, double dt) {
        if (cooldown > 0) cooldown -= dt;
        Tower partner = null;
        for (Tower t : b.towers()) {
            if (t != this && t.def == def && t.disabled <= 0 && Math.hypot(t.x() - x(), t.y() - y()) <= stats.get(Stat.FENCE)) {
                partner = t;
                break;
            }
        }
        boolean leads = partner != null && id < partner.id;
        if (leads && (fenceFx -= dt) <= 0) {
            fenceFx = 0.35;
            b.emit(new Fx(Fx.Type.CHAIN, x(), y(), partner.x(), partner.y(), 0, def.color(), "fence"));
        }
        if (cooldown > 0) return;
        double dmg = effectiveDamage();
        boolean fired = false;
        if (leads) {
            double ax = x(), ay = y(), bx = partner.x(), by = partner.y(), len = Math.max(0.01, Math.hypot(bx - ax, by - ay));
            for (Enemy e : List.copyOf(b.enemies())) {
                if (!e.alive || e.hidden > 0 || e.flying() && !hitsAir()) continue;
                double t = Math.max(0, Math.min(1, ((e.x - ax) * (bx - ax) + (e.y - ay) * (by - ay)) / (len * len)));
                double px = ax + (bx - ax) * t, py = ay + (by - ay) * t;
                if (Math.hypot(e.x - px, e.y - py) > 0.45 + e.radius() * 0.5) continue;
                if (!fired) b.emit(new Fx(Fx.Type.CHAIN, ax, ay, bx, by, 0, 0xFFFFFF, "fence"));
                fired = true;
                b.strike(this, e, dmg);
            }
        }
        List<Enemy> near = b.targeting().select(this, b.enemies(), 1);
        if (!near.isEmpty()) {
            Enemy e = near.get(0);
            aim = Math.atan2(e.y - y(), e.x - x());
            chain(b, e);
            fired = true;
        }
        cooldown = fired ? cooldown + effectiveCooldown() : 0;
    }

    /** The point of the closest road to the tower: {lane index, distance along it, tiles away}, or null. */
    private double[] nearestRoad(Battle b) {
        double[] best = null, p = new double[2];
        List<Lane> lanes = b.map().groundLanes();
        for (int i = 0; i < lanes.size(); i++) {
            double d = lanes.get(i).closestDistance(x(), y());
            lanes.get(i).positionAt(d, p);
            double away = Math.hypot(p[0] - x(), p[1] - y());
            if (best == null || away < best[2] - 1e-9) best = new double[]{i, d, away};
        }
        return best;
    }

    private void forge(Battle b, double dt) {
        if (b.state() != Battle.State.WAVE) return;
        if (cooldown > 0) cooldown -= dt;
        if (cooldown > 0 || b.countProjectiles(this) >= (int) stats.get(Stat.CHARGES)) return;
        double[] road = nearestRoad(b);
        if (road == null || road[2] > range()) {
            cooldown = 1;
            return;
        }
        cooldown += effectiveCooldown();
        b.addProjectile(Projectile.walker(this, b.map().groundLanes().get((int) road[0]), road[1], stats.get(Stat.TOUGHNESS), range() * 2 + 4));
        b.emit(Fx.at(Fx.Type.SPAWN, x(), y(), 0.6, def.color()));
    }

    private void moon(Battle b, double dt) {
        if (b.state() != Battle.State.WAVE) return;
        boolean night = night(b);
        double r = range(), dmg = night ? stats.get(Stat.NIGHT_DAMAGE) : 0, spd = night ? 0 : stats.get(Stat.DAY_SPEED);
        for (Tower t : b.towers()) {
            if (t == this || Math.hypot(t.x() - x(), t.y() - y()) > r) continue;
            t.lunarDamage = Math.max(t.lunarTime > 0 ? t.lunarDamage : 0, dmg);
            t.lunarSpeed = Math.max(t.lunarTime > 0 ? t.lunarSpeed : 0, spd);
            t.lunarTime = 0.2;
        }
        attack(b, dt);
    }

    private void cart(Battle b, Enemy primary) {
        double[] road = nearestRoad(b);
        if (road == null) return;
        Lane lane = b.map().groundLanes().get((int) road[0]);
        if (primary.lane != null && !primary.def.flying()) {
            lane = primary.lane;
            road[1] = lane.closestDistance(x(), y());
        }
        boolean crit = b.combatRng().chance(stats.get(Stat.CRIT_CHANCE));
        double dmg = effectiveDamage() * (crit ? stats.get(Stat.CRIT_MULT) : 1);
        b.addProjectile(Projectile.cart(this, lane, road[1], dmg, crit, range() * 2 + 2));
    }

    /** Marks the densest group in range; it erupts 0.6 s later. */
    private void geyser(Battle b, Enemy primary) {
        double r = stats.get(Stat.SPLASH), delay = 0.6;
        int layer = hitsAir() ? 2 : 0;
        Enemy best = primary;
        int most = -1;
        for (Enemy e : b.targeting().allInRange(this, b.enemies())) {
            int n = b.targeting().countInRadius(e.x, e.y, r, layer, b.enemies()) + (e.canBeHurtBy(this) ? 1000 : 0);
            if (n > most) {
                most = n;
                best = e;
            }
        }
        double[] at = new double[2];
        best.predict(best.currentSpeed * delay * 0.7, at);
        double zx = at[0], zy = at[1], dmg = effectiveDamage();
        b.addZone(new Zone(def.id(), zx, zy, r, def.color(), delay, delay, bt -> { }, bt -> {
            bt.emit(Fx.at(Fx.Type.EXPLOSION, zx, zy, r, def.color()));
            for (Enemy e : bt.targeting().inRadius(zx, zy, r, layer, bt.enemies())) bt.strike(this, e, dmg);
        }));
    }

    private void grab(Battle b, List<Enemy> targets) {
        double dmg = effectiveDamage(), tiles = stats.get(Stat.GRAB), seconds = 0.6, tick = 0.1;
        for (Enemy e : targets) {
            b.emit(Fx.line(Fx.Type.CHAIN, x(), y(), e.x, e.y, def.color()));
            b.strike(this, e, dmg);
            if (!e.alive || tiles <= 0) continue;
            b.hold(e, seconds);
            b.addZone(new Zone(def.id(), 0, 0, 0, def.color(), seconds, tick, bt -> bt.pushBack(e, tiles * tick / seconds), null));
        }
    }

    private void breathe(Battle b, Enemy primary) {
        double ox = dragon != null ? dragon.x : x(), oy = dragon != null ? dragon.y : y(), r = stats.get(Stat.SPLASH);
        aim = Math.atan2(primary.y - oy, primary.x - ox);
        b.emit(new Fx(Fx.Type.CONE, ox, oy, primary.x, primary.y, 0.7, def.color(), def.id()));
        double dmg = effectiveDamage();
        for (Enemy e : b.targeting().inRadius(primary.x, primary.y, r, hitsAir() ? 2 : 0, b.enemies())) b.strike(this, e, dmg);
    }
}
