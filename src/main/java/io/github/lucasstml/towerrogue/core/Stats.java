package io.github.lucasstml.towerrogue.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Named counters ("kills", "damage.tower.archer"...) collected by battles and runs and fed to
 * achievements and the end-of-run report. Keys starting with {@code max.} keep the highest
 * value when merged; every other key is summed.
 */
public final class Stats {
    /** Counted into thousands of times a second; sorted only where the order shows. */
    private final Map<String, Long> values = new HashMap<>();

    public void add(String key, long amount) {
        if (amount != 0) values.merge(key, amount, Long::sum);
    }

    /** Records a high-water mark under {@code max.<key>}. */
    public void max(String key, long value) {
        high("max." + key, value);
    }

    /** Like {@link #max} for a key that already starts with {@code max.}. */
    public void high(String fullKey, long value) {
        Long old = values.get(fullKey);
        if (old == null || value > old) values.put(fullKey, value);
    }

    public void set(String key, long value) {
        values.put(key, value);
    }

    public long get(String key) {
        return values.getOrDefault(key, 0L);
    }

    public void merge(Stats other) {
        other.values.forEach((k, v) -> {
            if (k.startsWith("max.")) values.merge(k, v, Math::max);
            else values.merge(k, v, Long::sum);
        });
    }

    public Map<String, Long> view() {
        return Collections.unmodifiableMap(new TreeMap<>(values));
    }

    /** Entries under a prefix with the prefix removed, e.g. {@code withPrefix("damage.tower.")}. */
    public Map<String, Long> withPrefix(String prefix) {
        Map<String, Long> out = new TreeMap<>();
        values.forEach((k, v) -> {
            if (k.startsWith(prefix)) out.put(k.substring(prefix.length()), v);
        });
        return out;
    }
}
