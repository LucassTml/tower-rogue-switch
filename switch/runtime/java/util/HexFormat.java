package java.util;

public final class HexFormat {
    private static final HexFormat PLAIN = new HexFormat();

    public static HexFormat of() {
        return PLAIN;
    }

    public String formatHex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(digit(x >> 4 & 15, 16)).append(digit(x & 15, 16));
        return s.toString();
    }

    private static char digit(int v, int radix) {
        return "0123456789abcdef".charAt(v);
    }
}
