package io.github.lucasstml.towerrogue.battle;

import io.github.lucasstml.towerrogue.content.DamageType;
import io.github.lucasstml.towerrogue.core.Stats;

/**
 * Turns battle events into named counters for achievements and reports. Observes only: it never
 * changes the simulation, so it cannot affect determinism. Keys are listed in docs/DESIGN.md.
 */
final class StatTracker {
    private static final String[] DAMAGE_KEYS = new String[DamageType.values().length];

    static {
        for (DamageType t : DamageType.values()) DAMAGE_KEYS[t.ordinal()] = "damage.type." + t.name().toLowerCase(java.util.Locale.ROOT);
    }

    private final Stats stats;
    private boolean leakedThisWave;
    /** Tick of the last cast, so kills a power makes on the spot can be told apart from tower kills. */
    private long castTick = -1;
    private int castKills;

    StatTracker(Battle b, Stats stats) {
        this.stats = stats;
        b.bus().subscribe(BattleEvents.EnemyKilled.class, e -> {
            stats.add("kills", 1);
            stats.add("kill.enemy." + e.enemy().def.id(), 1);
            if (e.enemy().flying()) stats.add("kills.flying", 1);
            if (e.enemy().elite()) stats.add("kills.elite", 1);
            if (e.enemy().boss()) {
                stats.add("kills.boss", 1);
                for (String tag : b.content().towerTags()) stats.max("bosskill.tag." + tag, standing(b, tag));
                stats.max("bosskill.towers", b.towers().size());
            }
            if (e.killer() != null) stats.add("kills.tower." + e.killer().def.id(), 1);
            else if (b.tick() == castTick) {
                stats.add("kills.power", 1);
                stats.max("cast.kills", ++castKills);
            }
        });
        b.bus().subscribe(BattleEvents.EnemyLeaked.class, e -> {
            leakedThisWave = true;
            stats.add("leaks", 1);
        });
        b.bus().subscribe(BattleEvents.WaveStarted.class, e -> {
            leakedThisWave = false;
            stats.add("waves.started", 1);
        });
        b.bus().subscribe(BattleEvents.WaveCleared.class, e -> {
            stats.add("waves.cleared", 1);
            java.util.Set<String> types = new java.util.TreeSet<>();
            for (Tower t : b.towers()) if (types.add(t.def.id())) stats.add("waves.tower." + t.def.id(), 1);
            if (!leakedThisWave) stats.add("waves.flawless", 1);
        });
        b.bus().subscribe(BattleEvents.TowerBuilt.class, e -> {
            stats.add("built", 1);
            stats.add("built." + e.tower().def.id(), 1);
            for (String tag : e.tower().def.tags()) stats.add("built.tag." + tag, 1);
            for (String tag : e.tower().def.tags()) stats.max("tag." + tag, standing(b, tag));
            stats.max("towers", b.towers().size());
        });
        b.bus().subscribe(BattleEvents.PowerCast.class, e -> {
            castTick = b.tick();
            castKills = 0;
            stats.add("powers.cast", 1);
            stats.add("powers.cast." + e.power().id(), 1);
        });
        b.bus().subscribe(BattleEvents.BossTransformed.class, e -> stats.add("boss.transformed", 1));
    }

    private static int standing(Battle b, String tag) {
        int n = 0;
        for (Tower t : b.towers()) if (t.def.hasTag(tag)) n++;
        return n;
    }

    void damage(Hit h, double dealt) {
        long d = Math.round(dealt);
        stats.add(DAMAGE_KEYS[h.type.ordinal()], d);
        if (h.crit) stats.add("crits", 1);
        stats.high("max.hit", d);
    }

    /** Totals only known at the end of the battle. */
    void finish(Battle b, boolean won) {
        String kind = b.kind().name().toLowerCase(java.util.Locale.ROOT);
        if (!won) stats.add("battles.lost." + kind, 1);
        if (won) {
            stats.add("battles.won", 1);
            stats.add("battles.won." + kind, 1);
            if (stats.get("leaks") == 0) {
                stats.add("battles.flawless", 1);
                stats.add("battles.flawless." + kind, 1);
            }
        }
        for (Tower t : b.towers()) {
            stats.add("levels.tower." + t.def.id(), t.level() - 1);
            if (t.branch() != null) stats.add("branches.tower." + t.def.id(), 1);
        }
        stats.set("seconds", Math.round(b.time()));
    }
}
