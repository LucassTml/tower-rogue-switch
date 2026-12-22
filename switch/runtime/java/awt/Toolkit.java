package java.awt;

public class Toolkit {
    private static final Toolkit ONE = new Toolkit();

    public static Toolkit getDefaultToolkit() {
        return ONE;
    }

    public Dimension getBestCursorSize(int w, int h) {
        return new Dimension(w, h);
    }

    public Cursor createCustomCursor(Image i, Point hot, String name) {
        return new Cursor(i, hot);
    }
}
