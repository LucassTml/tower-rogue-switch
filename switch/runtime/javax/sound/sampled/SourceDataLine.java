package javax.sound.sampled;

/** The one stream to the speakers; write waits while more than the asked for buffer is queued. */
public class SourceDataLine implements AutoCloseable {
    private int buffer;

    private static native boolean open(int rate, int channels);

    private static native int queued();

    private static native void queue(byte[] b, int off, int n);

    private static native void start0();

    private static native void close0();

    public void open(AudioFormat f, int buffer) throws LineUnavailableException {
        this.buffer = buffer;
        if (!open(f.rate, f.channels)) throw new LineUnavailableException("no audio device");
    }

    public void start() {
        start0();
    }

    public int write(byte[] b, int off, int n) {
        while (queued() + n > buffer) {
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return 0;
            }
        }
        queue(b, off, n);
        return n;
    }

    @Override
    public void close() {
        close0();
    }
}
