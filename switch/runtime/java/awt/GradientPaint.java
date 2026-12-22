package java.awt;

public class GradientPaint implements Paint, Gradient {
    private final double[] line;
    private final int[] table;

    public GradientPaint(float x1, float y1, Color a, float x2, float y2, Color b) {
        line = new double[]{x1, y1, x2, y2};
        table = Gradient.table(new float[]{0, 1}, new Color[]{a, b});
    }

    @Override
    public double[] where() {
        return line;
    }

    @Override
    public int[] colors() {
        return table;
    }
}
