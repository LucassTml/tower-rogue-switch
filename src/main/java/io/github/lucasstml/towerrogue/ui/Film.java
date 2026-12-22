package io.github.lucasstml.towerrogue.ui;

/** Plays a video from the game's files: H.264 without sound, {@link #FPS} pictures a second. In switch/native/film.cpp. */
public final class Film {
    public static final int FPS = 30;

    private Film() {
    }

    /** @return false if there is no such video */
    public static native boolean open(String resource);

    /** Puts the picture for second {@code t} into {@code out} (1280x720), unless it is already there; false after the last one. */
    public static native boolean show(double t, int[] out);

    public static native void close();

    /** Adds a raw picture to a file; for making videos on a developer's machine. */
    public static native void save(String path, int[] picture);
}
