package java.security;

/** SHA-256 (FIPS 180-4). */
final class Sha256 extends MessageDigest {
    private static final int[] K = new int[64], START = new int[8];

    static {
        // The constants are the first 32 bits of the fractions of cube and square roots of the primes.
        int n = 0;
        for (int p = 2; n < 64; p++) {
            boolean prime = true;
            for (int d = 2; d * d <= p; d++) prime &= p % d != 0;
            if (!prime) continue;
            if (n < 8) START[n] = fraction(Math.sqrt(p));
            K[n++] = fraction(Math.cbrt(p));
        }
    }

    private static int fraction(double r) {
        return (int) (long) ((r - Math.floor(r)) * 4294967296.0);
    }

    private final byte[] block = new byte[64];
    private final int[] h = new int[8], w = new int[64];
    private long length;

    Sha256() {
        super("SHA-256");
        engineReset();
    }

    @Override
    protected void engineReset() {
        System.arraycopy(START, 0, h, 0, 8);
        length = 0;
    }

    @Override
    protected void engineUpdate(byte b) {
        block[(int) (length++ & 63)] = b;
        if ((length & 63) == 0) compress();
    }

    @Override
    protected void engineUpdate(byte[] in, int off, int len) {
        while (len > 0) {
            int at = (int) (length & 63), n = Math.min(len, 64 - at);
            System.arraycopy(in, off, block, at, n);
            length += n;
            off += n;
            len -= n;
            if (at + n == 64) compress();
        }
    }

    @Override
    protected byte[] engineDigest() {
        long bits = length * 8;
        engineUpdate((byte) 0x80);
        while ((length & 63) != 56) engineUpdate((byte) 0);
        for (int i = 56; i >= 0; i -= 8) engineUpdate((byte) (bits >>> i));
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) out[i] = (byte) (h[i / 4] >>> 24 - i % 4 * 8);
        engineReset();
        return out;
    }

    private static int rot(int x, int n) {
        return x >>> n | x << 32 - n;
    }

    private void compress() {
        for (int i = 0; i < 16; i++)
            w[i] = (block[i * 4] & 255) << 24 | (block[i * 4 + 1] & 255) << 16 | (block[i * 4 + 2] & 255) << 8 | block[i * 4 + 3] & 255;
        for (int i = 16; i < 64; i++) {
            int a = w[i - 15], b = w[i - 2];
            w[i] = w[i - 16] + (rot(a, 7) ^ rot(a, 18) ^ a >>> 3) + w[i - 7] + (rot(b, 17) ^ rot(b, 19) ^ b >>> 10);
        }
        int a = h[0], b = h[1], c = h[2], d = h[3], e = h[4], f = h[5], g = h[6], x = h[7];
        for (int i = 0; i < 64; i++) {
            int t = x + (rot(e, 6) ^ rot(e, 11) ^ rot(e, 25)) + (e & f ^ ~e & g) + K[i] + w[i];
            int u = (rot(a, 2) ^ rot(a, 13) ^ rot(a, 22)) + (a & b ^ a & c ^ b & c);
            x = g;
            g = f;
            f = e;
            e = d + t;
            d = c;
            c = b;
            b = a;
            a = t + u;
        }
        h[0] += a;
        h[1] += b;
        h[2] += c;
        h[3] += d;
        h[4] += e;
        h[5] += f;
        h[6] += g;
        h[7] += x;
    }
}
