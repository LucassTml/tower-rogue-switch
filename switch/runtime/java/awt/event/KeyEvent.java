package java.awt.event;

import java.awt.Component;

public class KeyEvent {
    public static final int KEY_TYPED = 400, KEY_PRESSED = 401, KEY_RELEASED = 402;
    public static final char CHAR_UNDEFINED = 0xFFFF;
    public static final int VK_ENTER = 10, VK_BACK_SPACE = 8, VK_TAB = 9, VK_SHIFT = 16, VK_CONTROL = 17, VK_ALT = 18, VK_PAUSE = 19, VK_ESCAPE = 27;
    public static final int VK_SPACE = 32, VK_PAGE_UP = 33, VK_PAGE_DOWN = 34, VK_END = 35, VK_HOME = 36, VK_LEFT = 37, VK_UP = 38, VK_RIGHT = 39;
    public static final int VK_DOWN = 40, VK_DELETE = 127, VK_UNDEFINED = 0, VK_0 = 48, VK_1 = 49, VK_2 = 50, VK_3 = 51, VK_4 = 52;
    public static final int VK_5 = 53, VK_6 = 54, VK_7 = 55, VK_8 = 56, VK_9 = 57, VK_A = 65, VK_B = 66, VK_C = 67;
    public static final int VK_D = 68, VK_E = 69, VK_F = 70, VK_G = 71, VK_H = 72, VK_I = 73, VK_J = 74, VK_K = 75;
    public static final int VK_L = 76, VK_M = 77, VK_N = 78, VK_O = 79, VK_P = 80, VK_Q = 81, VK_R = 82, VK_S = 83;
    public static final int VK_T = 84, VK_U = 85, VK_V = 86, VK_W = 87, VK_X = 88, VK_Y = 89, VK_Z = 90, VK_F1 = 112;
    public static final int VK_F2 = 113, VK_F3 = 114, VK_F4 = 115, VK_F5 = 116, VK_F6 = 117, VK_F7 = 118, VK_F8 = 119, VK_F9 = 120;
    public static final int VK_F10 = 121, VK_F11 = 122, VK_F12 = 123;
    private final int code;
    private final char sign;

    public KeyEvent(Component c, int id, long when, int modifiers, int code, char sign) {
        this.code = code;
        this.sign = sign;
    }

    public int getKeyCode() {
        return code;
    }

    public char getKeyChar() {
        return sign;
    }

    public static String getKeyText(int k) {
        if (k >= VK_F1 && k <= VK_F12) return "F" + (k - VK_F1 + 1);
        if (k >= '0' && k <= '9' || k >= 'A' && k <= 'Z') return String.valueOf((char) k);
        return switch (k) {
            case VK_ENTER -> "Enter";
            case VK_BACK_SPACE -> "Backspace";
            case VK_TAB -> "Tab";
            case VK_SHIFT -> "Shift";
            case VK_ESCAPE -> "Escape";
            case VK_SPACE -> "Space";
            case VK_PAGE_UP -> "Page Up";
            case VK_PAGE_DOWN -> "Page Down";
            case VK_END -> "End";
            case VK_HOME -> "Home";
            case VK_LEFT -> "Left";
            case VK_UP -> "Up";
            case VK_RIGHT -> "Right";
            case VK_DOWN -> "Down";
            default -> "Unknown keyCode: 0x" + Integer.toString(k, 16);
        };
    }
}
