package java.time;

public final class LocalDate {
    private final int[] f;

    private LocalDate(int[] f) {
        this.f = f;
    }

    public static LocalDate now() {
        return new LocalDate(LocalDateTime.now().f);
    }

    @Override
    public String toString() {
        return String.format("%04d-%02d-%02d", f[0], f[1], f[2]);
    }
}
