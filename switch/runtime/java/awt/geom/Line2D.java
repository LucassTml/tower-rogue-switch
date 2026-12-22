package java.awt.geom;

import java.awt.Shape;

public abstract class Line2D implements Shape {
    public static class Double extends Line2D {
        private final Path2D p = new Path2D.Double();

        public Double(double x1, double y1, double x2, double y2) {
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
        }

        @Override
        public Path2D outline() {
            return p;
        }
    }
}
