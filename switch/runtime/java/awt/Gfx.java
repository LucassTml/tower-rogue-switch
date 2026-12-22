package java.awt;

/** The drawing primitives, in switch/native/gfx.cpp. All rectangles are half open and lie inside the target. */
final class Gfx {
    private Gfx() {
    }

    /** Solid rectangle. mask: one byte per pixel of the clip, or null; its first byte is at (mx, my). */
    static native void rect(int[] d, int off, int stride, boolean opaque, int x0, int y0, int x1, int y1, int argb, int rule,
                            byte[] mask, int mx, int my, int mw);

    /**
     * Filled (width < 0) or stroked path.
     *
     * @param c   clip x0, y0, x1, y1, then mask x, y, width
     * @param t   user space to pixels
     * @param at  gradient position in user space, or null for the plain colour
     */
    static native void path(int[] d, int off, int stride, boolean opaque, int[] c, byte[] mask, byte[] kinds, int n, double[] pts, boolean evenOdd,
                            double[] t, boolean smooth, float width, int cap, int join, float miter, float[] dash,
                            int argb, int rule, double[] at, int[] colors, int alpha);

    /** Which pixels of the clip rectangle c the path covers and the old mask allows. */
    static native byte[] mask(int[] c, byte[] old, byte[] kinds, int n, double[] pts, boolean evenOdd, double[] t);

    /** Part (r: x0, y0, x1, y1) of an image; t maps image pixels to target pixels. */
    static native void image(int[] d, int off, int stride, boolean opaque, int[] c, byte[] mask,
                             int[] s, int soff, int sstride, boolean sopaque, int[] r, double[] t, boolean bilinear, int alpha, int rule);

    static native int loadFont(byte[] file);

    static native String fontName(int font);

    /** Ascent and descent. */
    static native void metrics(int font, float size, float[] out);

    static native double advance(int font, float size, boolean kern, float tracking, boolean fractional, String s);

    static native void text(int[] d, int off, int stride, boolean opaque, int[] c, byte[] mask, int font, float size, boolean kern, float tracking,
                            boolean fractional, boolean smooth, String s, double x, double y, double[] t, int argb, int rule);

}
