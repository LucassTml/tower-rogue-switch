package java.awt;

import java.awt.font.TextAttribute;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

public class Font {
    public static final int PLAIN = 0, BOLD = 1, TRUETYPE_FONT = 0;
    private static Font fallback;
    final int id, style;
    final float size, tracking;
    final boolean kern;
    final String name;

    private Font(int id, String name, int style, float size, boolean kern, float tracking) {
        this.id = id;
        this.name = name;
        this.style = style;
        this.size = size;
        this.kern = kern;
        this.tracking = tracking;
    }

    /** There are no system fonts here: every family is the sans face that comes with the game. */
    public Font(String family, int style, int size) {
        if (fallback == null) {
            try (InputStream in = Font.class.getResourceAsStream("/fonts/dejavu_sans.ttf")) {
                fallback = createFont(TRUETYPE_FONT, in);
            } catch (IOException | FontFormatException e) {
                throw new IllegalStateException("fonts are missing: " + e.getMessage());
            }
        }
        this.id = fallback.id;
        this.name = family;
        this.style = style;
        this.size = size;
        this.kern = false;
        this.tracking = 0;
    }

    public static Font createFont(int format, InputStream in) throws FontFormatException, IOException {
        int id = Gfx.loadFont(in.readAllBytes());
        if (id < 0) throw new FontFormatException("not a font");
        return new Font(id, Gfx.fontName(id), PLAIN, 1, false, 0);
    }

    public Font deriveFont(float size) {
        return new Font(id, name, style, size, kern, tracking);
    }

    public Font deriveFont(Map<TextAttribute, ?> a) {
        Object s = a.get(TextAttribute.SIZE), k = a.get(TextAttribute.KERNING), t = a.get(TextAttribute.TRACKING);
        return new Font(id, name, style, s == null ? size : ((Number) s).floatValue(), k == null ? kern : ((Number) k).intValue() == 1,
                t == null ? tracking : ((Number) t).floatValue());
    }

    public String getFontName() {
        return name;
    }

    public String getName() {
        return name;
    }

    public int getSize() {
        return (int) (size + 0.5);
    }

    public float getSize2D() {
        return size;
    }

    public boolean isBold() {
        return (style & BOLD) != 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Font f && f.id == id && f.size == size && f.style == style && f.kern == kern && f.tracking == tracking && f.name.equals(name);
    }

    @Override
    public int hashCode() {
        return id * 31 + java.lang.Float.floatToIntBits(size) + style;
    }
}
