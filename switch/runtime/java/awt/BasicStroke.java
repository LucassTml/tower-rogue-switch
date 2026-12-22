package java.awt;

public class BasicStroke implements Stroke {
    public static final int CAP_BUTT = 0, CAP_ROUND = 1, CAP_SQUARE = 2, JOIN_MITER = 0, JOIN_ROUND = 1, JOIN_BEVEL = 2;
    final float width, miter;
    final int cap, join;
    final float[] dash;

    public BasicStroke(float width) {
        this(width, CAP_SQUARE, JOIN_MITER);
    }

    public BasicStroke(float width, int cap, int join) {
        this(width, cap, join, 10, null, 0);
    }

    public BasicStroke(float width, int cap, int join, float miter, float[] dash, float phase) {
        this.width = width;
        this.cap = cap;
        this.join = join;
        this.miter = miter;
        this.dash = dash;
    }
}
