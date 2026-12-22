package java.util;

/** Numbers to text and back exactly as Java does it; the digits come from the C++ library. */
public final class Numbers {
    private Numbers() {
    }

    /** Shortest digits that read back as d (d finite, above 0), as "digits" + "e" + exponent of 0.digits. */
    private static native String digits(double d);

    /** The value, or NaN when the text is not a number. */
    private static native double parseImpl(String s);

    public static double parse(String s) {
        String t = s.trim();
        if (t.equals("NaN") || t.equals("+NaN") || t.equals("-NaN")) return Double.NaN;
        if (t.endsWith("d") || t.endsWith("D") || t.endsWith("f") || t.endsWith("F")) t = t.substring(0, t.length() - 1);
        double v = parseImpl(t);
        if (v != v) throw new NumberFormatException("For input string: \"" + s + "\"");
        return v;
    }

    public static String text(double d) {
        if (d != d) return "NaN";
        if (d == Double.POSITIVE_INFINITY) return "Infinity";
        if (d == Double.NEGATIVE_INFINITY) return "-Infinity";
        String sign = Double.doubleToRawLongBits(d) < 0 ? "-" : "";
        double a = Math.abs(d);
        if (a == 0) return sign + "0.0";
        String raw = digits(a);
        int cut = raw.indexOf('e'), exp = Integer.parseInt(raw.substring(cut + 1));
        String n = raw.substring(0, cut);
        if (a >= 1e-3 && a < 1e7) {
            if (exp <= 0) return sign + "0." + "0".repeat(-exp) + n;
            if (n.length() <= exp) return sign + n + "0".repeat(exp - n.length()) + ".0";
            return sign + n.substring(0, exp) + "." + n.substring(exp);
        }
        return sign + n.charAt(0) + "." + (n.length() > 1 ? n.substring(1) : "0") + "E" + (exp - 1);
    }

    /** a (not negative) with a fixed number of decimals, halves rounded up on the shortest digits like Formatter. */
    private static String fixed(double a, int decimals) {
        String n = "0";
        int exp = 1;
        if (a != 0) {
            String raw = digits(a);
            int cut = raw.indexOf('e');
            n = raw.substring(0, cut);
            exp = Integer.parseInt(raw.substring(cut + 1));
        }
        int keep = exp + decimals; // digits that stay
        char[] d;
        if (keep < 0) d = new char[0];
        else {
            d = new char[keep];
            for (int i = 0; i < keep; i++) d[i] = i < n.length() ? n.charAt(i) : '0';
            if (keep < n.length() && n.charAt(keep) >= '5') {
                int i = keep - 1;
                while (i >= 0 && d[i] == '9') d[i--] = '0';
                if (i >= 0) d[i]++;
                else {
                    char[] more = new char[keep + 1];
                    more[0] = '1';
                    for (int k = 0; k < keep; k++) more[k + 1] = d[k];
                    d = more;
                }
            }
        }
        String s = new String(d);
        if (s.length() <= decimals) s = "0".repeat(decimals + 1 - s.length()) + s;
        return decimals == 0 ? s : s.substring(0, s.length() - decimals) + "." + s.substring(s.length() - decimals);
    }

    /** The conversions the game uses: s d f x X c b n %, with flags - 0 + space and comma, width and precision. */
    static String format(String f, Object... args) {
        StringBuilder out = new StringBuilder();
        int next = 0;
        for (int i = 0; i < f.length(); i++) {
            char c = f.charAt(i);
            if (c != '%') {
                out.append(c);
                continue;
            }
            boolean left = false, zero = false, plus = false, space = false, comma = false;
            int width = 0, precision = -1;
            c = f.charAt(++i);
            int at = i;
            while (at < f.length() && Character.isDigit(f.charAt(at))) at++;
            int index = -1;
            if (at > i && at < f.length() && f.charAt(at) == '$') {
                index = Integer.parseInt(f.substring(i, at)) - 1;
                i = at + 1;
                c = f.charAt(i);
            }
            for (; "-0+ ,".indexOf(c) >= 0; c = f.charAt(++i)) {
                left |= c == '-';
                zero |= c == '0';
                plus |= c == '+';
                space |= c == ' ';
                comma |= c == ',';
            }
            for (; c >= '0' && c <= '9'; c = f.charAt(++i)) width = width * 10 + c - '0';
            if (c == '.') for (precision = 0, c = f.charAt(++i); c >= '0' && c <= '9'; c = f.charAt(++i)) precision = precision * 10 + c - '0';
            String s, sign = "";
            boolean number = false;
            if (c == '%') s = "%";
            else if (c == 'n') s = "\n";
            else {
                Object v = args[index >= 0 ? index : next++];
                if (v == null) s = "null";
                else switch (c) {
                    case 's', 'b' -> s = String.valueOf(v);
                    case 'c' -> s = String.valueOf(v);
                    case 'x', 'X' -> {
                        s = v instanceof Long l ? Long.toHexString(l) : Integer.toHexString(((Number) v).intValue());
                        if (c == 'X') s = s.toUpperCase();
                        number = true;
                    }
                    case 'd' -> {
                        s = v.toString();
                        number = true;
                        if (s.startsWith("-")) {
                            sign = "-";
                            s = s.substring(1);
                        }
                    }
                    case 'f' -> {
                        double d = ((Number) v).doubleValue();
                        if (Double.doubleToRawLongBits(d) < 0 && d == d) sign = "-";
                        number = !Double.isNaN(d) && !Double.isInfinite(d);
                        s = number ? fixed(Math.abs(d), precision < 0 ? 6 : precision) : d != d ? "NaN" : "Infinity";
                    }
                    default -> throw new IllegalArgumentException("Unknown format conversion '" + c + "'");
                }
                if (c == 's' && precision >= 0 && s.length() > precision) s = s.substring(0, precision);
            }
            if (number && comma) {
                int dot = s.indexOf('.');
                String whole = dot < 0 ? s : s.substring(0, dot), rest = dot < 0 ? "" : s.substring(dot);
                StringBuilder g = new StringBuilder();
                for (int k = 0; k < whole.length(); k++) {
                    if (k > 0 && (whole.length() - k) % 3 == 0) g.append(',');
                    g.append(whole.charAt(k));
                }
                s = g + rest;
            }
            if (number && sign.isEmpty()) sign = plus ? "+" : space ? " " : "";
            int pad = width - s.length() - sign.length();
            if (pad > 0 && zero && number) s = "0".repeat(pad) + s;
            s = sign + s;
            if (pad > 0 && !(zero && number)) s = left ? s + " ".repeat(pad) : " ".repeat(pad) + s;
            out.append(s);
        }
        return out.toString();
    }
}
