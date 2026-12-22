package java.awt;

import java.util.HashMap;
import java.util.Map;

public class RenderingHints extends HashMap<Object, Object> {
    public static final class Key {
        final int slot;

        Key(int slot) {
            this.slot = slot;
        }
    }

    static final int SLOTS = 6;
    public static final Key KEY_ANTIALIASING = new Key(0), KEY_TEXT_ANTIALIASING = new Key(1), KEY_RENDERING = new Key(2),
            KEY_STROKE_CONTROL = new Key(3), KEY_INTERPOLATION = new Key(4), KEY_FRACTIONALMETRICS = new Key(5);
    public static final Object VALUE_ANTIALIAS_ON = "aa on", VALUE_ANTIALIAS_OFF = "aa off", VALUE_TEXT_ANTIALIAS_ON = "text aa on",
            VALUE_TEXT_ANTIALIAS_OFF = "text aa off", VALUE_RENDER_QUALITY = "quality", VALUE_STROKE_PURE = "pure",
            VALUE_INTERPOLATION_BILINEAR = "bilinear", VALUE_INTERPOLATION_NEAREST_NEIGHBOR = "nearest",
            VALUE_FRACTIONALMETRICS_ON = "fractional", VALUE_FRACTIONALMETRICS_OFF = "whole";

    public RenderingHints(Map<?, ?> from) {
        if (from != null) for (Map.Entry<?, ?> e : from.entrySet()) put(e.getKey(), e.getValue());
    }
}
