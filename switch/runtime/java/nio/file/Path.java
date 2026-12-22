package java.nio.file;

import java.io.File;

public interface Path extends Comparable<Path> {
    static Path of(String first, String... more) {
        StringBuilder s = new StringBuilder(first);
        for (String m : more) if (!m.isEmpty()) s.append(s.length() == 0 || m.startsWith("/") ? "" : "/").append(m);
        return new FilePath(s.toString());
    }

    Path getFileName();

    Path getParent();

    Path normalize();

    Path resolve(String other);

    boolean startsWith(Path other);

    Path toAbsolutePath();

    File toFile();
}
