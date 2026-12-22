package java.nio.file;

import java.io.File;

/** A path is its text, without a slash at the end. The game only builds absolute ones ("sdmc:/..." or "/..."). */
final class FilePath implements Path {
    private final String s;

    FilePath(String s) {
        while (s.length() > 1 && s.endsWith("/") && !s.endsWith(":/")) s = s.substring(0, s.length() - 1);
        this.s = s;
    }

    @Override
    public Path getFileName() {
        return new FilePath(s.substring(s.lastIndexOf('/') + 1));
    }

    @Override
    public Path getParent() {
        int i = s.lastIndexOf('/');
        if (i < 0 || i == s.length() - 1) return null;
        return new FilePath(s.substring(0, i == 0 || s.charAt(i - 1) == ':' ? i + 1 : i));
    }

    @Override
    public Path normalize() {
        return this;
    }

    @Override
    public Path resolve(String o) {
        return o.isEmpty() ? this : o.startsWith("/") || o.contains(":/") ? new FilePath(o) : new FilePath(s.endsWith("/") ? s + o : s + "/" + o);
    }

    @Override
    public boolean startsWith(Path o) {
        String t = o.toString();
        return s.equals(t) || s.startsWith(t.endsWith("/") ? t : t + "/");
    }

    @Override
    public Path toAbsolutePath() {
        return this;
    }

    @Override
    public File toFile() {
        return new File(s);
    }

    @Override
    public int compareTo(Path o) {
        return s.compareTo(o.toString());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FilePath p && p.s.equals(s);
    }

    @Override
    public int hashCode() {
        return s.hashCode();
    }

    @Override
    public String toString() {
        return s;
    }
}
