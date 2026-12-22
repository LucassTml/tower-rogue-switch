package java.awt.geom;

import java.awt.Shape;

public abstract class Ellipse2D implements Shape {
    public static class Double extends Ellipse2D {
        private final Path2D p = new Path2D.Double();

        public Double(double x, double y, double w, double h) {
            p.arc(x, y, w, h, 0, -360, true).closePath();
        }

        @Override
        public Path2D outline() {
            return p;
        }
    }
}
