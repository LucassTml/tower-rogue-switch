package java.util;

/** SplitMix64 with Java's constants and rounding, so seeds give the same numbers. */
public final class SplittableRandom {
    private long seed;

    public SplittableRandom(long seed) {
        this.seed = seed;
    }

    private long next() {
        return seed += 0x9e3779b97f4a7c15L;
    }

    public long nextLong() {
        long z = next();
        z = (z ^ z >>> 30) * 0xbf58476d1ce4e5b9L;
        z = (z ^ z >>> 27) * 0x94d049bb133111ebL;
        return z ^ z >>> 31;
    }

    public int nextInt() {
        long z = next();
        z = (z ^ z >>> 33) * 0x62a9d9ed799705f5L;
        return (int) ((z ^ z >>> 28) * 0xcb24d0a5c88c35b3L >>> 32);
    }

    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("bound must be positive");
        int r = nextInt(), m = bound - 1;
        if ((bound & m) == 0) return r & m;
        for (int u = r >>> 1; u + m - (r = u % bound) < 0; u = nextInt() >>> 1) {
        }
        return r;
    }

    public double nextDouble() {
        return (nextLong() >>> 11) * (1.0 / (1L << 53));
    }
}
