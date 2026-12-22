package java.awt;

public class Color implements Paint {
    public static final Color WHITE = new Color(0xFFFFFF), BLACK = new Color(0), white = WHITE, black = BLACK,
            RED = new Color(0xFF0000), GREEN = new Color(0x00FF00), BLUE = new Color(0x0000FF), GRAY = new Color(0x808080);
    final int value;

    public Color(int rgb) {
        value = 0xFF000000 | rgb;
    }

    public Color(int argb, boolean alpha) {
        value = alpha ? argb : 0xFF000000 | argb;
    }

    public Color(int r, int g, int b) {
        this(r, g, b, 255);
    }

    public Color(int r, int g, int b, int a) {
        if (((r | g | b | a) & ~255) != 0) throw new IllegalArgumentException("Color parameter outside of expected range");
        value = a << 24 | r << 16 | g << 8 | b;
    }

    public Color(float r, float g, float b, float a) {
        this((int) (r * 255 + 0.5), (int) (g * 255 + 0.5), (int) (b * 255 + 0.5), (int) (a * 255 + 0.5));
    }

    public Color(float r, float g, float b) {
        this(r, g, b, 1f);
    }

    public int getRGB() {
        return value;
    }

    public int getAlpha() {
        return value >>> 24;
    }

    public int getRed() {
        return value >> 16 & 255;
    }

    public int getGreen() {
        return value >> 8 & 255;
    }

    public int getBlue() {
        return value & 255;
    }

    public Color brighter() {
        int r = getRed(), g = getGreen(), b = getBlue(), i = (int) (1 / (1 - 0.7));
        if (r == 0 && g == 0 && b == 0) return new Color(i, i, i, getAlpha());
        if (r > 0 && r < i) r = i;
        if (g > 0 && g < i) g = i;
        if (b > 0 && b < i) b = i;
        return new Color(Math.min((int) (r / 0.7), 255), Math.min((int) (g / 0.7), 255), Math.min((int) (b / 0.7), 255), getAlpha());
    }

    public static float[] RGBtoHSB(int r, int g, int b, float[] out) {
        if (out == null) out = new float[3];
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float hue = 0, sat = max == 0 ? 0 : (float) (max - min) / max;
        if (sat != 0) {
            float d = max - min, rc = (max - r) / d, gc = (max - g) / d, bc = (max - b) / d;
            hue = r == max ? bc - gc : g == max ? 2 + rc - bc : 4 + gc - rc;
            hue /= 6;
            if (hue < 0) hue += 1;
        }
        out[0] = hue;
        out[1] = sat;
        out[2] = max / 255f;
        return out;
    }

    public static int HSBtoRGB(float hue, float sat, float bri) {
        int r = 0, g = 0, b = 0;
        if (sat == 0) r = g = b = (int) (bri * 255 + 0.5f);
        else {
            float h = (hue - (float) Math.floor(hue)) * 6, f = h - (float) Math.floor(h);
            int v = (int) (bri * 255 + 0.5f), p = (int) (bri * (1 - sat) * 255 + 0.5f), q = (int) (bri * (1 - sat * f) * 255 + 0.5f),
                    t = (int) (bri * (1 - sat * (1 - f)) * 255 + 0.5f);
            switch ((int) h) {
                case 0 -> { r = v; g = t; b = p; }
                case 1 -> { r = q; g = v; b = p; }
                case 2 -> { r = p; g = v; b = t; }
                case 3 -> { r = p; g = q; b = v; }
                case 4 -> { r = t; g = p; b = v; }
                default -> { r = v; g = p; b = q; }
            }
        }
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    public static Color getHSBColor(float h, float s, float b) {
        return new Color(HSBtoRGB(h, s, b));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Color c && c.value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }
}
