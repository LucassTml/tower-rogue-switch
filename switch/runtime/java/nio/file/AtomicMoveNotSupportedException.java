package java.nio.file;

public class AtomicMoveNotSupportedException extends FileSystemException {
    public AtomicMoveNotSupportedException(String file) {
        super(file);
    }
}
