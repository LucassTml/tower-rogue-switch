package io.github.lucasstml.towerrogue.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Sound output: one mixer thread writes music and effects to the sound card. The class is a static
 * facade because any widget may make a noise; until {@link #start} succeeds (headless tools, no
 * sound card) every call does nothing, so the game never depends on it.
 */
public final class Audio {
    /**
     * Music by situation. Battle tracks are looked up by biome id, the map (ROAD) by act number and
     * ENDING by the ending's id; BOSS_FORM and LAST_FORM play once a boss has transformed.
     */
    public enum Scene {
        MENU, HEROES, ARCHIVE, ROAD, SUMMONING, SHOP, CAMP, EVENT, CROSSROADS, WON, LOST, ENDING,
        BATTLE, BOSS, LAST_BOSS, BOSS_FORM, LAST_FORM
    }

    private static final int BLOCK = 512, MAX_VOICES = 28;
    private static final double FADE_SECONDS = 0.7, MUSIC_LEVEL = 0.42;

    private record Request(Sfx sfx, double pitch, double gain) {
    }

    private static final class Playing {
        final float[] data;
        final double rate, gain;
        double pos;

        Playing(float[] data, double rate, double gain) {
            this.data = data;
            this.rate = rate;
            this.gain = gain;
        }
    }

    private static final ConcurrentLinkedQueue<Request> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Map<Sfx, Long> LAST = new EnumMap<>(Sfx.class);
    private static final Random RANDOM = new Random();

    private static volatile boolean running;
    private static volatile Thread mixer;
    private static volatile Song wanted;
    private static volatile double musicVolume = 0.6, sfxVolume = 0.8, intensity = 1;
    private static volatile boolean muted;

    private Audio() {
    }

    /** Opens the sound card on a background thread; failure only means a silent game. */
    public static synchronized void start() {
        if (running) return;
        running = true;
        Thread t = new Thread(Audio::mixerLoop, "audio");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
        mixer = t;
    }

    /** Ends the sound and waits for its thread, which may be reading a file. */
    public static void stop() {
        running = false;
        try {
            if (mixer != null) mixer.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void volumes(double music, double sfx) {
        musicVolume = music;
        sfxVolume = sfx;
    }

    public static void mute(boolean on) {
        muted = on;
    }

    public static void play(Sfx sfx) {
        play(sfx, 1, 1);
    }

    /** Safe to call as often as things happen: repeats within the effect's gap are dropped. */
    public static void play(Sfx sfx, double pitch, double gain) {
        if (!running || muted || sfxVolume <= 0) return;
        synchronized (LAST) {
            long now = System.nanoTime() / 1_000_000;
            Long last = LAST.get(sfx);
            if (last != null && now - last < sfx.gapMillis) return;
            LAST.put(sfx, now);
            pitch *= 1 + (RANDOM.nextDouble() * 2 - 1) * sfx.spread;
        }
        if (held) gain *= HELD_SFX;
        if (QUEUE.size() < 64) QUEUE.add(new Request(sfx, pitch, gain));
    }

    // ---- intro soundtrack (ui/screens/IntroScreen): pre-rendered pieces played back to back instead of the tunes
    private static final ConcurrentLinkedQueue<float[]> TRACK = new ConcurrentLinkedQueue<>();
    private static final double HELD_SFX = 0.45;
    private static volatile boolean held, trackStarted;
    private static volatile long heldFrames;

    /** Starts (true) or ends (false) the intro soundtrack; while it runs the tunes stay silent and effects play softer. */
    public static void holdMusic(boolean on) {
        TRACK.clear();
        trackStarted = false;
        heldFrames = 0;
        held = on;
    }

    /** Adds a piece (interleaved stereo at the synth rate) after the ones already queued. */
    public static void queueTrack(float[] stereo) {
        if (held) TRACK.add(stereo);
    }

    /** Seconds of the intro soundtrack played so far; 0 until its first piece starts. */
    public static double trackSeconds() {
        return heldFrames / (double) Synth.RATE;
    }

    /** True once the sound line is open and mixing. */
    public static boolean playing() {
        return running;
    }

    /**
     * Cross-fades to the music of a scene; repeated calls with the same scene change nothing.
     * {@code key}: biome id (BATTLE), act number (ROAD), ending id (ENDING), else ignored.
     */
    public static void music(Scene scene, String key) {
        wanted = song(scene, key);
    }

    static Song song(Scene scene, String key) {
        return switch (scene) {
            case BATTLE -> {
                for (Song s : Song.values()) if (s.battle() && s.name().equalsIgnoreCase(key)) yield s;
                yield Song.GREENWOOD;
            }
            case ROAD -> switch (key == null ? "1" : key) {
                case "1" -> Song.ROAD;
                case "2" -> Song.TRAIL;
                case "3" -> Song.EMBER_ROAD;
                case "4" -> Song.DEEP_ROAD;
                default -> key.matches("\\d+") ? Song.BEYOND : Song.ROAD;
            };
            case ENDING -> switch (key == null ? "" : key) {
                case "heaven" -> Song.ENDING_HEAVEN;
                case "hell" -> Song.ENDING_HELL;
                case "lore" -> Song.ENDING_LORE;
                case "true" -> Song.ENDING_TRUE;
                default -> Song.WON;
            };
            default -> Song.valueOf(scene.name());
        };
    }

    /** 0 = calm arrangement between waves, 1 = full band. */
    public static void intensity(double v) {
        intensity = v;
    }

    private static void mixerLoop() {
        AudioFormat format = new AudioFormat(Synth.RATE, 16, 2, true, false);
        try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
            line.open(format, Synth.RATE * 4 * 100 / 1000);
            line.start();
            Map<Sfx, float[]> bank = new EnumMap<>(Sfx.class);
            Mixer mixer = new Mixer(bank);
            Thread loader = new Thread(() -> {
                try {
                    SoundFile.effects((s, data) -> {
                        synchronized (bank) {
                            bank.put(s, data);
                        }
                    });
                } catch (java.io.IOException e) {
                    System.err.println("No sound effects: " + e.getMessage());
                }
            }, "audio-bank");
            loader.setDaemon(true);
            loader.start();
            byte[] bytes = new byte[BLOCK * 4];
            while (running) {
                mixer.block(bytes);
                line.write(bytes, 0, bytes.length);
            }
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            System.err.println("No sound: " + e.getMessage());
        } finally {
            running = false;
        }
    }

    private static final class Mixer {
        private final Map<Sfx, float[]> bank;
        private final List<Playing> voices = new ArrayList<>();
        private final float[] mix = new float[BLOCK * 2];
        private Composer composer;
        private double fade, music, sfx;

        Mixer(Map<Sfx, float[]> bank) {
            this.bank = bank;
        }

        private float[] piece;
        private int piecePos;

        /** The intro soundtrack, at the player's music volume (1 = the default setting). */
        private void track() {
            if (!held) {
                piece = null;
                return;
            }
            double g = music / (0.6 * 0.6 * 1.6 * MUSIC_LEVEL) * 0.8;
            for (int i = 0; i < BLOCK; i++) {
                if (piece == null || piecePos + 1 >= piece.length) {
                    piece = TRACK.poll();
                    piecePos = 0;
                    if (piece == null) break;
                    trackStarted = true;
                }
                mix[i * 2] += (float) (piece[piecePos++] * g);
                mix[i * 2 + 1] += (float) (piece[piecePos++] * g);
            }
            if (trackStarted) heldFrames += BLOCK;
        }

        void block(byte[] out) {
            java.util.Arrays.fill(mix, 0);
            for (Request q = QUEUE.poll(); q != null; q = QUEUE.poll()) {
                float[] data;
                synchronized (bank) {
                    data = bank.get(q.sfx());
                }
                if (data == null) continue;
                if (voices.size() >= MAX_VOICES) voices.remove(0);
                voices.add(new Playing(data, q.pitch(), q.gain()));
            }
            Song next = held ? null : wanted;
            double step = BLOCK / (FADE_SECONDS * Synth.RATE), from = fade * music;
            boolean change = composer == null || composer.song != next;
            if (change) {
                fade = Math.max(0, fade - step);
                if (fade == 0) composer = next == null ? null : new Composer(next, RANDOM.nextLong());
            } else {
                fade = Math.min(1, fade + step);
            }
            music += ((muted ? 0 : musicVolume * musicVolume * 1.6 * MUSIC_LEVEL) - music) * 0.2;
            sfx += ((muted ? 0 : sfxVolume) - sfx) * 0.3;
            if (composer != null) {
                composer.targetIntensity = composer.song.battle() ? intensity : 1;
                if (from > 1e-4 || fade * music > 1e-4) composer.render(mix, BLOCK, from, fade * music);
            }
            track();
            for (int k = 0; k < voices.size(); k++) {
                Playing v = voices.get(k);
                for (int i = 0; i < BLOCK; i++) {
                    int p = (int) v.pos;
                    if (p + 1 >= v.data.length) break;
                    double f = v.pos - p, x = (v.data[p] * (1 - f) + v.data[p + 1] * f) * v.gain * sfx;
                    mix[i * 2] += (float) x;
                    mix[i * 2 + 1] += (float) x;
                    v.pos += v.rate;
                }
            }
            voices.removeIf(v -> (int) v.pos + 1 >= v.data.length);
            for (int i = 0; i < mix.length; i++) {
                int s = (int) (limit(mix[i]) * 32000);
                out[i * 2] = (byte) s;
                out[i * 2 + 1] = (byte) (s >> 8);
            }
        }
    }

    /** Transparent at normal levels, rounds off peaks instead of clipping them. */
    static double limit(double x) {
        double a = Math.abs(x);
        if (a <= 0.6) return x;
        return Math.signum(x) * (0.6 + 0.4 * Math.tanh((a - 0.6) / 0.4));
    }
}
