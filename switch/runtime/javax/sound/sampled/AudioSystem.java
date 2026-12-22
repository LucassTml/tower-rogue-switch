package javax.sound.sampled;

public final class AudioSystem {
    private AudioSystem() {
    }

    public static SourceDataLine getSourceDataLine(AudioFormat f) {
        return new SourceDataLine();
    }
}
