package java.awt.geom;

public class AffineTransform {
    /** m00 m10 m01 m11 m02 m12 */
    public final double[] m = {1, 0, 0, 1, 0, 0};

    public AffineTransform() {
    }

    public AffineTransform(double[] from) {
        System.arraycopy(from, 0, m, 0, 6);
    }

    public double getScaleX() {
        return m[0];
    }

    public double getScaleY() {
        return m[3];
    }

    public double getShearX() {
        return m[2];
    }

    public double getShearY() {
        return m[1];
    }

    public double getTranslateX() {
        return m[4];
    }

    public double getTranslateY() {
        return m[5];
    }
}
