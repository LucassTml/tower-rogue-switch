package java.awt;

public final class AlphaComposite implements Composite {
    public static final int SRC_OVER = 3, SRC_ATOP = 10;
    public static final AlphaComposite SrcOver = new AlphaComposite(SRC_OVER, 1);
    final int rule;
    final float alpha;

    private AlphaComposite(int rule, float alpha) {
        if (!(alpha >= 0 && alpha <= 1)) throw new IllegalArgumentException("alpha value out of range");
        if (rule != SRC_OVER && rule != SRC_ATOP) throw new IllegalArgumentException("rule " + rule);
        this.rule = rule;
        this.alpha = alpha;
    }

    public static AlphaComposite getInstance(int rule, float alpha) {
        return new AlphaComposite(rule, alpha);
    }

    public AlphaComposite derive(float a) {
        return new AlphaComposite(rule, a);
    }

    public float getAlpha() {
        return alpha;
    }
}
