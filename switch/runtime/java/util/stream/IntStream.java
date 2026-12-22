package java.util.stream;

import java.util.Arrays;
import java.util.OptionalInt;
import java.util.function.IntPredicate;

public final class IntStream {
    private final int[] items;

    public IntStream(int[] items) {
        this.items = items;
    }

    public IntStream filter(IntPredicate p) {
        int[] out = new int[items.length];
        int n = 0;
        for (int i : items) if (p.test(i)) out[n++] = i;
        return new IntStream(Arrays.copyOf(out, n));
    }

    public boolean allMatch(IntPredicate p) {
        for (int i : items) if (!p.test(i)) return false;
        return true;
    }

    public boolean noneMatch(IntPredicate p) {
        for (int i : items) if (p.test(i)) return false;
        return true;
    }

    public long count() {
        return items.length;
    }

    public OptionalInt max() {
        int m = Integer.MIN_VALUE;
        for (int i : items) m = Math.max(m, i);
        return new OptionalInt(items.length > 0, m);
    }

    public int[] toArray() {
        return items;
    }
}
