package java.awt.geom;

import java.awt.Shape;

public abstract class Arc2D implements Shape {
    public static final int OPEN = 0, CHORD = 1, PIE = 2;

    public static class Double extends Arc2D {
        private final Path2D p = new Path2D.Double();

        public Double(double x, double y, double w, double h, double start, double extent, int type) {
            p.arc(x, y, w, h, start, extent, true);
            if (type == PIE) p.lineTo(x + w / 2, y + h / 2);
            if (type != OPEN || Math.abs(extent) >= 360) p.closePath();
        }

        @Override
        public Path2D outline() {
            return p;
        }
    }
}
