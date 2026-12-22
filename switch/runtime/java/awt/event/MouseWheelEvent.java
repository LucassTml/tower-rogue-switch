package java.awt.event;

import java.awt.Component;

public class MouseWheelEvent extends MouseEvent {
    public static final int WHEEL_UNIT_SCROLL = 0;
    private final int turn;

    public MouseWheelEvent(Component c, int id, long when, int modifiers, int x, int y, int clicks, boolean popup, int type, int amount, int turn) {
        super(c, id, when, modifiers, x, y, clicks, popup, 0);
        this.turn = turn;
    }

    public int getWheelRotation() {
        return turn;
    }
}
