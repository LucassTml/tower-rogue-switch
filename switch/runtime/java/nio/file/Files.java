package java.nio.file;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.stream.Stream;

/** Files on the SD card (or the PC's disk in test builds) through a few C calls. */
public final class Files {
    private static int temps;

    private Files() {
    }

    /** 0 nothing there, 1 file, 2 folder. */
    private static native int kind(String path);

    /** The whole file, or null. */
    private static native byte[] load(String path);

    /** Writes and flushes the whole file. */
    private static native boolean store(String path, byte[] data);

    private static native boolean mkdir(String path);

    private static native boolean remove(String path);

    /** Replaces the target if there is one; the old content survives a power cut as "target.old". */
    private static native boolean rename(String from, String to);

    private static native String resourceRoot();

    // ---- what is inside the app itself

    public static InputStream resource(String name) {
        byte[] b = load(resourceRoot() + name);
        return b == null ? null : new ByteArrayInputStream(b);
    }

    public static boolean hasResource(String name) {
        return kind(resourceRoot() + name) == 1;
    }

    // ---- questions

    public static boolean exists(Path p, LinkOption... o) {
        return kind(p.toString()) != 0;
    }

    public static boolean isDirectory(Path p, LinkOption... o) {
        return kind(p.toString()) == 2;
    }

    public static boolean isRegularFile(Path p, LinkOption... o) {
        return kind(p.toString()) == 1;
    }

    public static boolean isWritable(Path p) {
        return exists(p);
    }

    public static boolean isSameFile(Path a, Path b) {
        return a.equals(b);
    }

    public static long mismatch(Path a, Path b) throws IOException {
        byte[] x = bytes(a), y = bytes(b);
        int n = Math.min(x.length, y.length);
        for (int i = 0; i < n; i++) if (x[i] != y[i]) return i;
        return x.length == y.length ? -1 : n;
    }

    // ---- content

    private static byte[] bytes(Path p) throws IOException {
        byte[] b = load(p.toString());
        if (b == null) throw new NoSuchFileException(p.toString());
        return b;
    }

    public static InputStream newInputStream(Path p, OpenOption... o) throws IOException {
        return new ByteArrayInputStream(bytes(p));
    }

    public static String readString(Path p) throws IOException {
        return readString(p, StandardCharsets.UTF_8);
    }

    public static String readString(Path p, Charset c) throws IOException {
        return new String(bytes(p), c);
    }

    public static Path write(Path p, byte[] b, OpenOption... o) throws IOException {
        if (!store(p.toString(), b)) throw new FileSystemException("could not write " + p);
        return p;
    }

    public static Path writeString(Path p, CharSequence s, OpenOption... o) throws IOException {
        return write(p, s.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static Path writeString(Path p, CharSequence s, Charset c, OpenOption... o) throws IOException {
        return write(p, s.toString().getBytes(c));
    }

    // ---- changes

    public static Path copy(Path from, Path to, CopyOption... o) throws IOException {
        if (!has(o, StandardCopyOption.REPLACE_EXISTING) && exists(to)) throw new FileSystemException(to + " exists already");
        return write(to, bytes(from));
    }

    public static Path move(Path from, Path to, CopyOption... o) throws IOException {
        if (!has(o, StandardCopyOption.REPLACE_EXISTING) && !has(o, StandardCopyOption.ATOMIC_MOVE) && exists(to)) throw new FileSystemException(to + " exists already");
        if (!rename(from.toString(), to.toString())) throw new FileSystemException("could not move " + from + " to " + to);
        return to;
    }

    private static boolean has(CopyOption[] all, CopyOption o) {
        for (CopyOption x : all) if (x == o) return true;
        return false;
    }

    public static Path createDirectory(Path p, FileAttribute<?>... a) throws IOException {
        if (!mkdir(p.toString())) throw new FileSystemException("could not create " + p);
        return p;
    }

    public static Path createDirectories(Path p, FileAttribute<?>... a) throws IOException {
        if (isDirectory(p)) return p;
        Path up = p.getParent();
        if (up != null) createDirectories(up);
        return createDirectory(p);
    }

    public static Path createTempDirectory(String prefix, FileAttribute<?>... a) throws IOException {
        Path base = Path.of(System.getProperty("java.io.tmpdir"));
        createDirectories(base);
        Path p;
        do p = base.resolve(prefix + System.currentTimeMillis() % 1_000_000_000 + "-" + temps++);
        while (exists(p));
        return createDirectory(p);
    }

    public static void delete(Path p) throws IOException {
        if (!exists(p)) throw new NoSuchFileException(p.toString());
        if (!remove(p.toString())) throw new FileSystemException("could not delete " + p);
    }

    public static boolean deleteIfExists(Path p) throws IOException {
        if (!exists(p)) return false;
        delete(p);
        return true;
    }

    // ---- folders

    private static List<Path> children(Path dir) throws IOException {
        String[] names = new File(dir.toString()).list();
        if (names == null) throw new NoSuchFileException(dir.toString());
        Arrays.sort(names);
        List<Path> out = new ArrayList<>();
        for (String n : names) out.add(dir.resolve(n));
        return out;
    }

    public static DirectoryStream<Path> newDirectoryStream(Path dir) throws IOException {
        return newDirectoryStream(dir, "*");
    }

    /** @param glob a fixed start followed by "*", the only form in use */
    public static DirectoryStream<Path> newDirectoryStream(Path dir, String glob) throws IOException {
        if (glob.indexOf('*') != glob.length() - 1) throw new IllegalArgumentException(glob);
        String start = glob.substring(0, glob.length() - 1);
        List<Path> found = new ArrayList<>();
        for (Path p : children(dir)) if (p.getFileName().toString().startsWith(start)) found.add(p);
        return new DirectoryStream<Path>() {
            @Override
            public Iterator<Path> iterator() {
                return found.iterator();
            }

            @Override
            public void close() {
            }
        };
    }

    public static Stream<Path> list(Path dir) throws IOException {
        return Stream.over(children(dir));
    }

    private static void collect(Path p, int depth, List<Path> out) throws IOException {
        out.add(p);
        if (depth > 0 && isDirectory(p)) for (Path c : children(p)) collect(c, depth - 1, out);
    }

    public static Stream<Path> walk(Path start, FileVisitOption... o) throws IOException {
        List<Path> all = new ArrayList<>();
        collect(start, 64, all);
        return Stream.over(all);
    }

    public static Stream<Path> find(Path start, int depth, BiPredicate<Path, BasicFileAttributes> wanted, FileVisitOption... o) throws IOException {
        List<Path> all = new ArrayList<>(), found = new ArrayList<>();
        collect(start, depth, all);
        for (Path p : all) {
            boolean file = isRegularFile(p);
            if (wanted.test(p, () -> file)) found.add(p);
        }
        return Stream.over(found);
    }
}
