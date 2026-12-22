package java.awt.event;

import java.awt.Component;

public class MouseEvent {
    public static final int BUTTON1 = 1, BUTTON2 = 2, BUTTON3 = 3, MOUSE_PRESSED = 501, MOUSE_RELEASED = 502, MOUSE_MOVED = 503, MOUSE_WHEEL = 507;
    private final int x, y, button;

    public MouseEvent(Component c, int id, long when, int modifiers, int x, int y, int clicks, boolean popup, int button) {
        this.x = x;
        this.y = y;
        this.button = button;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getButton() {
        return button;
    }
}
