package java.awt.geom;

import java.awt.Shape;

public abstract class Rectangle2D implements Shape {
    public abstract double getWidth();

    public abstract double getHeight();

    public static class Double extends Rectangle2D {
        public final double x, y, width, height;

        public Double(double x, double y, double w, double h) {
            this.x = x;
            this.y = y;
            width = w;
            height = h;
        }

        @Override
        public double getWidth() {
            return width;
        }

        @Override
        public double getHeight() {
            return height;
        }

        @Override
        public Path2D outline() {
            Path2D p = new Path2D.Double();
            p.moveTo(x, y);
            p.lineTo(x + width, y);
            p.lineTo(x + width, y + height);
            p.lineTo(x, y + height);
            p.closePath();
            return p;
        }
    }
}
