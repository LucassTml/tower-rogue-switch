package java.awt;

public class FontMetrics {
    private final Font font;
    private final boolean fractional;
    private final int ascent, descent;

    FontMetrics(Font font, boolean fractional) {
        this.font = font;
        this.fractional = fractional;
        float[] m = new float[2];
        Gfx.metrics(font.id, font.size, m);
        ascent = (int) (0.95f + m[0]);
        descent = (int) (0.95f + m[1]);
    }

    public int getAscent() {
        return ascent;
    }

    public int getDescent() {
        return descent;
    }

    public int stringWidth(String s) {
        return (int) (0.5 + Gfx.advance(font.id, font.size, font.kern, font.tracking, fractional, s));
    }

    public java.awt.geom.Rectangle2D getStringBounds(String s, Graphics2D g) {
        return new java.awt.geom.Rectangle2D.Double(0, -ascent, Gfx.advance(font.id, font.size, font.kern, font.tracking, g.fractional(), s), ascent + descent);
    }
}
