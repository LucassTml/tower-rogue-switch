package java.awt;

interface Gradient {
    /** x1, y1, x2, y2 of a line or x, y, radius of a circle. */
    double[] where();

    /** 256 colours from start to end. */
    int[] colors();

    static int[] table(float[] at, Color[] c) {
        int[] t = new int[256];
        for (int i = 0; i < 256; i++) {
            float p = i / 255f;
            int k = 0;
            while (k < at.length && at[k] < p) k++;
            if (k == 0) t[i] = c[0].value;
            else if (k == at.length) t[i] = c[k - 1].value;
            else {
                float f = (p - at[k - 1]) / (at[k] - at[k - 1]);
                int a = c[k - 1].value, b = c[k].value, v = 0;
                for (int s = 0; s < 32; s += 8) {
                    int u = a >>> s & 255, w = b >>> s & 255;
                    v |= (int) (u + (w - u) * f + 0.5f) << s;
                }
                t[i] = v;
            }
        }
        return t;
    }
}
