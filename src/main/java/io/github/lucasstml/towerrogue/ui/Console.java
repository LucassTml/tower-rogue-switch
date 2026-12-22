package io.github.lucasstml.towerrogue.ui;

/** The Switch itself: screen, controller, touch and on-screen keyboard. Implemented in switch/native/host.cpp. */
final class Console {
    static final int A = 1, B = 2, X = 4, Y = 8, L = 16, R = 32, ZL = 64, ZR = 128, PLUS = 256, MINUS = 512,
            LEFT = 1024, UP = 2048, RIGHT = 4096, DOWN = 8192, STICK_L = 16384, STICK_R = 32768;
    /** Places in the array filled by {@link #poll}. */
    static final int LX = 0, LY = 1, RX = 2, RY = 3, TOUCH = 4, TX = 5, TY = 6, FOCUSED = 7, FINGERS = 8, STATE = 9;

    private Console() {
    }

    static native boolean open(int width, int height);

    /**
     * Reads the controls: sticks from -1 to 1 (down and right are positive), touch position in game pixels.
     *
     * @return the pressed buttons, or -1 when the system wants the game to end
     */
    static native int poll(float[] state);

    /** Shows a finished frame; waits for the screen. */
    static native void show(int[] pixels, int width, int height);

    /** Asks for text; null when cancelled. */
    static native String keyboard(String hint, String old, int max);

    static native void close();

    /** Cleans up memory now if it is worth it; the short stop goes unnoticed while a new screen opens. */
    static native void tidy();

    /** The same in the pause after a wave, without writing the log. */
    static native void breathe();

    /** Frees the app file so that an update can take its place. */
    static native void releaseFiles();

    /** Starts this app again after it ends. */
    static native void relaunch(String path);
}
