package io.github.lucasstml.towerrogue.audio;

/** Instruments of the soundtrack: a waveform plus an envelope (seconds). */
enum Voice {
    LEAD(0.005, 0.25, 0.55, 0.06, 0.30),
    PLUCK(0.002, 0.30, 0.0, 0.05, 0.42),
    BOX(0.001, 0.9, 0.0, 0.3, 0.40),
    BELL(0.001, 1.1, 0.0, 0.4, 0.34),
    ORGAN(0.02, 0.1, 0.85, 0.08, 0.22),
    BREATH(0.06, 0.2, 0.8, 0.15, 0.42),
    PAD(0.25, 0.4, 0.8, 0.5, 0.13),
    STAB(0.004, 0.16, 0.0, 0.05, 0.17),
    SUB(0.03, 0.4, 0.7, 0.2, 0.42),
    ROUND(0.004, 0.35, 0.45, 0.05, 0.46),
    GRIT(0.003, 0.2, 0.6, 0.04, 0.27);

    private static final double TAU = Math.PI * 2;
    /** Sine over one turn and a falling exponential: the music needs millions of them a second. */
    private static final int TURN = 2048, FALL = 128, FALL_END = 14;
    private static final float[] SINE = new float[TURN + 2], EXP = new float[FALL * FALL_END + 2];

    static {
        for (int i = 0; i < SINE.length; i++) SINE[i] = (float) Math.sin(TAU * i / TURN);
        for (int i = 0; i < EXP.length; i++) EXP[i] = (float) Math.exp(-i / (double) FALL);
    }

    /** @param turns angle in whole turns */
    private static double sin(double turns) {
        double x = (turns - (long) turns) * TURN;
        if (x < 0) x += TURN;
        int i = (int) x;
        float a = SINE[i];
        return a + (SINE[i + 1] - a) * (x - i);
    }

    /** exp(-x) for x from 0 */
    private static double fall(double x) {
        double k = x * FALL;
        if (k >= FALL * FALL_END) return 0;
        int i = (int) k;
        float a = EXP[i];
        return a + (EXP[i + 1] - a) * (k - i);
    }

    final double attack, decay, sustain, release, level;

    Voice(double attack, double decay, double sustain, double release, double level) {
        this.attack = attack;
        this.decay = decay;
        this.sustain = sustain;
        this.release = release;
        this.level = level;
    }

    /** @param p phase in cycles  @param t seconds since the note began */
    double sample(double p, double t) {
        double f = p - (long) p;
        return switch (this) {
            case LEAD -> (f < 0.25 ? 0.85 : -0.28) * 0.8;
            case PLUCK -> 0.7 * (4 * Math.abs(f - 0.5) - 1) + 0.35 * sin(2 * p) * fall(9 * t);
            case BOX -> sin(p) + 0.35 * sin(4 * p) * fall(7 * t);
            case BELL -> sin(p + 1.6 / TAU * fall(3 * t) * sin(3.5 * p));
            case ORGAN -> sin(p) + 0.55 * sin(2 * p) + 0.35 * sin(3 * p) + 0.2 * sin(4 * p);
            case BREATH -> sin(p + 0.12 / TAU * sin(5.2 * t) * Math.min(1, t * 2)) + 0.16 * sin(2 * p);
            case PAD -> sin(p) + 0.5 * sin(1.004 * p) + 0.3 * sin(2.002 * p) + 0.15 * sin(3 * p);
            case STAB, GRIT -> sin(p) + 0.5 * sin(2 * p) + 0.33 * sin(3 * p) + 0.25 * sin(4 * p) + 0.2 * sin(5 * p);
            case SUB -> sin(p);
            case ROUND -> 4 * Math.abs(f - 0.5) - 1;
        };
    }

    /** @param held seconds the key is down */
    double envelope(double t, double held) {
        double a = t < attack ? t / attack : sustain + (1 - sustain) * fall((t - attack) / decay * 3);
        return t <= held ? a : a * Math.max(0, 1 - (t - held) / release);
    }
}
