package java.time;

import java.time.format.DateTimeFormatter;

public final class LocalDateTime {
    /** Year, month, day, hour, minute, second and millisecond on the wall clock. */
    final int[] f;

    LocalDateTime(int[] f) {
        this.f = f;
    }

    static native void clock(int[] f);

    public static LocalDateTime now() {
        int[] f = new int[7];
        clock(f);
        return new LocalDateTime(f);
    }

    public String format(DateTimeFormatter d) {
        return d.print(f);
    }
}
