package java.awt.image;

import java.awt.Graphics2D;
import java.awt.Image;

public class BufferedImage extends Image implements RenderedImage {
    public static final int TYPE_INT_RGB = 1, TYPE_INT_ARGB = 2;
    /** Pixels as non-premultiplied ARGB; the alpha byte means nothing when opaque. Parts share the array of the whole. */
    public final int[] data;
    public final int off, stride, w, h;
    public final boolean opaque;

    public BufferedImage(int w, int h, int type) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Width (" + w + ") and height (" + h + ") must be > 0");
        this.w = w;
        this.h = h;
        off = 0;
        stride = w;
        opaque = type == TYPE_INT_RGB;
        data = new int[w * h];
    }

    private BufferedImage(BufferedImage of, int x, int y, int w, int h) {
        data = of.data;
        off = of.off + y * of.stride + x;
        stride = of.stride;
        opaque = of.opaque;
        this.w = w;
        this.h = h;
    }

    public int getWidth() {
        return w;
    }

    public int getHeight() {
        return h;
    }

    public Graphics2D createGraphics() {
        return new Graphics2D(this);
    }

    public WritableRaster getRaster() {
        return new WritableRaster(new DataBufferInt(data));
    }

    public BufferedImage getSubimage(int x, int y, int w, int h) {
        check(x, y, w, h);
        return new BufferedImage(this, x, y, w, h);
    }

    private void check(int x, int y, int cw, int ch) {
        if (x < 0 || y < 0 || cw < 0 || ch < 0 || x + cw > w || y + ch > h) throw new ArrayIndexOutOfBoundsException("Coordinate out of bounds!");
    }

    public int getRGB(int x, int y) {
        check(x, y, 1, 1);
        int v = data[off + y * stride + x];
        return opaque ? v | 0xFF000000 : v;
    }

    public void setRGB(int x, int y, int v) {
        check(x, y, 1, 1);
        data[off + y * stride + x] = v;
    }

    public int[] getRGB(int x, int y, int cw, int ch, int[] out, int at, int scan) {
        check(x, y, cw, ch);
        if (out == null) out = new int[at + ch * scan];
        for (int j = 0; j < ch; j++) {
            System.arraycopy(data, off + (y + j) * stride + x, out, at + j * scan, cw);
            if (opaque) for (int i = 0; i < cw; i++) out[at + j * scan + i] |= 0xFF000000;
        }
        return out;
    }

    public void setRGB(int x, int y, int cw, int ch, int[] in, int at, int scan) {
        check(x, y, cw, ch);
        for (int j = 0; j < ch; j++) System.arraycopy(in, at + j * scan, data, off + (y + j) * stride + x, cw);
    }
}
