package java.awt.geom;

import java.awt.Shape;
import java.util.Arrays;

public abstract class Path2D implements Shape {
    /** 0 move, 1 line, 2 quad, 3 cubic, 4 close. */
    public byte[] kinds = new byte[16];
    public double[] pts = new double[32];
    public int n, m;
    public boolean evenOdd;

    public static class Double extends Path2D {
        public Double() {
        }

        public Double(Shape s) {
            append(s);
        }
    }

    private void op(int kind, int coords) {
        if (kind != 0 && n == 0) throw new IllegalStateException("missing initial moveto in path definition");
        if (n == kinds.length) kinds = Arrays.copyOf(kinds, n * 2);
        if (m + coords > pts.length) pts = Arrays.copyOf(pts, pts.length * 2);
        kinds[n++] = (byte) kind;
    }

    public final void moveTo(double x, double y) {
        op(0, 2);
        pts[m++] = x;
        pts[m++] = y;
    }

    public final void lineTo(double x, double y) {
        op(1, 2);
        pts[m++] = x;
        pts[m++] = y;
    }

    public final void quadTo(double a, double b, double x, double y) {
        op(2, 4);
        pts[m++] = a;
        pts[m++] = b;
        pts[m++] = x;
        pts[m++] = y;
    }

    public final void curveTo(double a, double b, double c, double d, double x, double y) {
        op(3, 6);
        pts[m++] = a;
        pts[m++] = b;
        pts[m++] = c;
        pts[m++] = d;
        pts[m++] = x;
        pts[m++] = y;
    }

    public final void closePath() {
        op(4, 0);
    }

    public final void append(Shape s) {
        Path2D o = s.outline();
        kinds = Arrays.copyOf(kinds, Math.max(16, n + o.n));
        pts = Arrays.copyOf(pts, Math.max(32, m + o.m));
        System.arraycopy(o.kinds, 0, kinds, n, o.n);
        System.arraycopy(o.pts, 0, pts, m, o.m);
        n += o.n;
        m += o.m;
        evenOdd = o.evenOdd;
    }

    /** Adds an elliptic arc in degrees, counter-clockwise from 3 oclock like java.awt.geom. */
    final Path2D arc(double x, double y, double w, double h, double start, double extent, boolean move) {
        int parts = Math.max(1, (int) Math.ceil(Math.abs(Math.max(-360, Math.min(360, extent))) / 90 - 1e-9));
        double a = Math.toRadians(-start), step = Math.toRadians(-Math.max(-360, Math.min(360, extent))) / parts;
        double k = 4 / 3.0 * Math.tan(step / 4), rx = w / 2, ry = h / 2, cx = x + rx, cy = y + ry;
        double c = Math.cos(a), s = Math.sin(a);
        if (move) moveTo(cx + c * rx, cy + s * ry);
        else lineTo(cx + c * rx, cy + s * ry);
        for (int i = 0; i < parts; i++) {
            a += step;
            double c2 = Math.cos(a), s2 = Math.sin(a);
            curveTo(cx + (c - k * s) * rx, cy + (s + k * c) * ry, cx + (c2 + k * s2) * rx, cy + (s2 - k * c2) * ry, cx + c2 * rx, cy + s2 * ry);
            c = c2;
            s = s2;
        }
        return this;
    }

    @Override
    public Path2D outline() {
        return this;
    }
}
