package java.awt;

public class Cursor {
    final Image image;
    final Point hot;

    Cursor(Image image, Point hot) {
        this.image = image;
        this.hot = hot;
    }

    public static Cursor getDefaultCursor() {
        return new Cursor(null, null);
    }

    public Image picture() {
        return image;
    }
}
