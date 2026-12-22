package java.nio.file;

import java.io.Closeable;
import java.io.IOException;

public interface DirectoryStream<T> extends Closeable, Iterable<T> {
    @Override
    void close() throws IOException;
}
