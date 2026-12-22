package javax.imageio;

import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** PNG only. */
public final class ImageIO {
    private ImageIO() {
    }

    private static native int[] decode(byte[] file, int[] size);

    private static native boolean encode(String path, int[] d, int off, int stride, int w, int h, boolean opaque);

    public static BufferedImage read(InputStream in) throws IOException {
        int[] size = new int[2];
        int[] px = decode(in.readAllBytes(), size);
        if (px == null) throw new IOException("not a PNG image");
        BufferedImage b = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB);
        System.arraycopy(px, 0, b.data, 0, px.length);
        return b;
    }

    public static boolean write(RenderedImage i, String format, File to) throws IOException {
        BufferedImage b = (BufferedImage) i;
        if (!encode(to.getPath(), b.data, b.off, b.stride, b.w, b.h, b.opaque)) throw new IOException("could not write " + to.getPath());
        return true;
    }
}
