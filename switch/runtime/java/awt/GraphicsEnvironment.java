package java.awt;

public class GraphicsEnvironment {
    public static GraphicsEnvironment getLocalGraphicsEnvironment() {
        return new GraphicsEnvironment();
    }

    public static boolean isHeadless() {
        return false;
    }

    /** Only the fonts inside the game exist. */
    public String[] getAvailableFontFamilyNames() {
        return new String[0];
    }
}
