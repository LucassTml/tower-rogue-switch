package java.util;

public final class OptionalInt {
    private final boolean present;
    private final int value;

    public OptionalInt(boolean present, int value) {
        this.present = present;
        this.value = value;
    }

    public int orElse(int other) {
        return present ? value : other;
    }
}
