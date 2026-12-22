package java.awt;

public class RadialGradientPaint implements Paint, Gradient {
    private final double[] circle;
    private final int[] table;

    public RadialGradientPaint(float x, float y, float r, float[] at, Color[] c) {
        circle = new double[]{x, y, r};
        table = Gradient.table(at, c);
    }

    @Override
    public double[] where() {
        return circle;
    }

    @Override
    public int[] colors() {
        return table;
    }
}
