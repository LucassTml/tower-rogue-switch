package java.util.stream;

public final class LongStream {
    private final long[] items;

    public LongStream(long[] items) {
        this.items = items;
    }

    public long sum() {
        long s = 0;
        for (long i : items) s += i;
        return s;
    }
}
