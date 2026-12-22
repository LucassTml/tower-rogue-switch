package java.time.format;

/** Patterns of y M d H m s S runs and literal signs. */
public final class DateTimeFormatter {
    private static final String LETTERS = "yMdHmsS";
    private final String pattern;

    private DateTimeFormatter(String pattern) {
        this.pattern = pattern;
    }

    public static DateTimeFormatter ofPattern(String p) {
        return new DateTimeFormatter(p);
    }

    public String print(int[] f) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < pattern.length(); ) {
            char c = pattern.charAt(i);
            int n = 1, k = LETTERS.indexOf(c);
            while (i + n < pattern.length() && pattern.charAt(i + n) == c) n++;
            if (k < 0) s.append(String.valueOf(c).repeat(n));
            else {
                String v = String.valueOf(f[k]);
                s.append("0".repeat(Math.max(0, n - v.length()))).append(v);
            }
            i += n;
        }
        return s.toString();
    }
}
