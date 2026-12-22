package io.github.lucasstml.towerrogue.audio;

/**
 * The intro's soundtrack, rendered ahead of time (a background thread, about a second) and played by
 * {@link Audio#queueTrack}: the quiet menu tune under the studio card, then the trailer's own track.
 */
public final class IntroMusic {
    /** Length of the studio card, before the trailer. */
    public static final double STUDIO_SECONDS = 7;

    private IntroMusic() {
    }

    /** Queues the whole soundtrack, from the file made by {@link SoundFile}. */
    public static void play() {
        try {
            SoundFile.intro(Audio::queueTrack);
        } catch (java.io.IOException e) {
            System.err.println("No intro music: " + e.getMessage());
        }
    }

    /** The menu tune for {@code seconds}, faded in and out, as interleaved stereo. */
    public static float[] studio(double seconds) {
        int n = (int) Math.round(seconds * Synth.RATE);
        float[] out = new float[n * 2];
        Composer c = new Composer(Song.MENU, 7);
        int block = 512;
        float[] buf = new float[block * 2];
        for (int at = 0; at < n; at += block) {
            int len = Math.min(block, n - at);
            java.util.Arrays.fill(buf, 0);
            c.render(buf, len, env(at, n), env(at + len, n));
            System.arraycopy(buf, 0, out, at * 2, len * 2);
        }
        return out;
    }

    private static double env(int i, int n) {
        double t = i / (double) Synth.RATE, left = (n - i) / (double) Synth.RATE;
        return 0.8 * Math.min(1, Math.max(0, (t - 0.2) / 1.2)) * Math.min(1, left / 0.5);
    }

    /** The trailer track, louder than the studio card, with a short fade at its very end. */
    public static float[] trailer() {
        float[] s = TrailerSong.render();
        int n = s.length / 2, fade = (int) (1.5 * Synth.RATE);
        for (int i = 0; i < n; i++) {
            double g = 1.35 * Math.min(1, (n - i) / (double) fade);
            s[i * 2] = (float) (s[i * 2] * g);
            s[i * 2 + 1] = (float) (s[i * 2 + 1] * g);
        }
        return s;
    }
}
