package io.github.lucasstml.towerrogue.update;

/** HTTPS through libcurl (switch/native/net.cpp). Certificates are checked, and only GitHub's own hosts are asked. */
final class Net {
    private Net() {
    }

    /** A small text answer. status[0] receives the HTTP status, or 0 when nobody answered. */
    static native byte[] get(String url, int max, int[] status);

    /** Saves a file, or returns false. done[0] counts the bytes while it runs. */
    static native boolean download(String url, String path, long max, long[] done);

    /** SHA-256 of a file as lower case hex, or null. */
    static native String sha256(String path);

    /** Whether the file is a Switch program of exactly this length. */
    static native boolean isProgram(String path, long size);
}
