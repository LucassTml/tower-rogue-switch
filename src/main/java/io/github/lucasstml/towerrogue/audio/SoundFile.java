package io.github.lucasstml.towerrogue.audio;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Sounds computed ahead of time on a developer's machine ({@code --write-sounds}), because the console would need
 * many seconds for them: every effect and the intro's soundtrack, in {@code /sounds.bin} as 4 bits a sample (IMA ADPCM).
 */
public final class SoundFile {
    private static final int[] STEPS = new int[89];
    private static final int[] MOVE = {-1, -1, -1, -1, 2, 4, 6, 8};
    /** Leaves room above full level, which the soundtrack uses. */
    private static final float SCALE = 20000;
    private static final int PIECE = Synth.RATE;

    static {
        double s = 7;
        for (int i = 0; i < STEPS.length; i++, s *= 1.1) STEPS[i] = (int) Math.round(s);
    }

    private SoundFile() {
    }

    /** One channel; writing and reading take the same path through {@link #next}. */
    private static final class Channel {
        int value, step;

        int code(int wanted) {
            int d = wanted - value, c = d < 0 ? 8 : 0, s = STEPS[step];
            c |= Math.min(7, Math.abs(d) * 4 / s);
            next(c);
            return c;
        }

        int next(int c) {
            int s = STEPS[step], d = (2 * (c & 7) + 1) * s / 8;
            value = Math.max(-32768, Math.min(32767, (c & 8) != 0 ? value - d : value + d));
            step = Math.max(0, Math.min(88, step + MOVE[c & 7]));
            return value;
        }
    }

    public static void write(OutputStream to) throws IOException {
        DataOutputStream out = new DataOutputStream(to);
        out.writeInt(Sfx.values().length);
        for (Sfx s : Sfx.values()) {
            float[] data = s.render();
            out.writeInt(data.length);
            out.write(pack(data, 1));
        }
        for (float[] track : new float[][]{IntroMusic.studio(IntroMusic.STUDIO_SECONDS), IntroMusic.trailer()}) {
            out.writeInt(track.length);
            out.write(pack(track, 2));
        }
        out.flush();
    }

    private static byte[] pack(float[] data, int channels) {
        byte[] out = new byte[(data.length + 1) / 2];
        Channel[] c = {new Channel(), new Channel()};
        for (int i = 0; i < data.length; i++) {
            int v = Math.max(-32768, Math.min(32767, Math.round(data[i] * SCALE)));
            out[i / 2] |= (byte) (c[i % channels].code(v) << (i % 2 * 4));
        }
        return out;
    }

    private static InputStream file() throws IOException {
        InputStream in = SoundFile.class.getResourceAsStream("/sounds.bin");
        if (in == null) throw new IOException("sounds.bin is missing");
        return in;
    }

    /** Hands over every effect. */
    static void effects(BiConsumer<Sfx, float[]> bank) throws IOException {
        try (DataInputStream in = new DataInputStream(file())) {
            if (in.readInt() != Sfx.values().length) throw new IOException("sounds.bin does not fit this version");
            for (Sfx s : Sfx.values()) {
                int n = in.readInt();
                bank.accept(s, unpack(in.readNBytes((n + 1) / 2), 0, n, 1, new Channel[]{new Channel(), new Channel()}));
            }
        }
    }

    /** Hands over the intro's soundtrack a second at a time, so that it starts at once. */
    static void intro(Consumer<float[]> pieces) throws IOException {
        try (DataInputStream in = new DataInputStream(file())) {
            for (int k = in.readInt(); k > 0; k--) in.skipBytes((in.readInt() + 1) / 2);
            for (int k = 0; k < 2; k++) {
                int n = in.readInt();
                byte[] all = in.readNBytes((n + 1) / 2);
                Channel[] c = {new Channel(), new Channel()};
                for (int at = 0; at < n; at += PIECE * 2) pieces.accept(unpack(all, at, Math.min(PIECE * 2, n - at), 2, c));
            }
        }
    }

    private static float[] unpack(byte[] data, int from, int n, int channels, Channel[] c) {
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = c[i % channels].next(data[(from + i) / 2] >> ((from + i) % 2 * 4) & 15) / SCALE;
        return out;
    }

    /** How much of one processor core each song takes while it plays. */
    public static void measure() {
        for (Song song : Song.values()) {
            Composer c = new Composer(song, 1);
            c.targetIntensity = 1;
            float[] buf = new float[1024];
            int blocks = 30 * Synth.RATE / 512;
            double sum = 0, worst = 0;
            long start = System.nanoTime();
            for (int i = 0; i < blocks; i++) {
                java.util.Arrays.fill(buf, 0);
                long a = System.nanoTime();
                c.render(buf, 512, 1, 1);
                worst = Math.max(worst, (System.nanoTime() - a) / 1e6);
                for (float v : buf) sum += v * v;
            }
            System.out.println(String.format(java.util.Locale.ROOT, "%-14s %.2f%% of a core, worst block %.2f ms of 11.6, level %.4f", song, (System.nanoTime() - start) / 1e9 / 30 * 100, worst, Math.sqrt(sum / blocks / 1024)));
        }
    }
}
