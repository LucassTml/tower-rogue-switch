package java.awt;

import java.awt.geom.Path2D;

public class Polygon implements Shape {
    private final Path2D p = new Path2D.Double();

    public Polygon(int[] x, int[] y, int n) {
        for (int i = 0; i < n; i++) {
            if (i == 0) p.moveTo(x[i], y[i]);
            else p.lineTo(x[i], y[i]);
        }
        if (n > 0) p.closePath();
        p.evenOdd = true;
    }

    @Override
    public Path2D outline() {
        return p;
    }
}
