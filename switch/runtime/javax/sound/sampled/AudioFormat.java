package javax.sound.sampled;

public class AudioFormat {
    final int rate, channels;

    /** 16 bit little endian is all there is. */
    public AudioFormat(float rate, int bits, int channels, boolean signed, boolean bigEndian) {
        this.rate = (int) rate;
        this.channels = channels;
    }
}
