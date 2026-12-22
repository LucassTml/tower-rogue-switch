package java.awt.geom;

import java.awt.Shape;

public abstract class RoundRectangle2D implements Shape {
    public static class Double extends RoundRectangle2D {
        private final Path2D p = new Path2D.Double();

        public Double(double x, double y, double w, double h, double aw, double ah) {
            aw = Math.min(w, Math.abs(aw));
            ah = Math.min(h, Math.abs(ah));
            p.arc(x + w - aw, y, aw, ah, 90, -90, true);
            p.arc(x + w - aw, y + h - ah, aw, ah, 0, -90, false);
            p.arc(x, y + h - ah, aw, ah, 270, -90, false);
            p.arc(x, y, aw, ah, 180, -90, false);
            p.closePath();
        }

        @Override
        public Path2D outline() {
            return p;
        }
    }
}
