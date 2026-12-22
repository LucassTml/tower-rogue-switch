package io.github.lucasstml.towerrogue.update;

import io.github.lucasstml.towerrogue.json.JsonArray;
import io.github.lucasstml.towerrogue.json.JsonObject;
import io.github.lucasstml.towerrogue.json.JsonParser;
import io.github.lucasstml.towerrogue.ui.GameApp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Updates of the Switch version. They come only from the releases of the Switch repository, never from the
 * desktop game's, so a new version exists only once it has been published there on purpose. The installed NSP
 * just starts the program on the SD card; an update replaces that program and the NSP stays as it is.
 */
public final class Updater {
    public enum State { OFF, IDLE, CHECKING, CURRENT, UNKNOWN, AVAILABLE, WORKING, READY }

    /**
     * @param title    what the update is called on its button
     * @param text     one line for the player, or null
     * @param progress share of the download from 0 to 1, or -1 when unknown
     * @param page     never set here; the desktop version offers its download page with it
     */
    public record Status(State state, String title, String text, double progress, boolean page) {
    }

    private record Found(Version version, String program, long size, String sums) {
    }

    /** The parts of a release name that belong together; see switch/README.md. */
    static final String REPO = "LucassTml/tower-rogue-switch", PROGRAM = "TwiceCursed.nro", SUMS = "SHA256SUMS.txt";
    private static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest",
            FILES = "https://github.com/" + REPO + "/releases/download/";
    private static final long MAX_SIZE = 400L << 20;

    private final Path saves, program, fresh, old;
    private volatile Status status;
    private volatile Found found;
    private volatile boolean ready;
    private boolean savesCopied;

    /** @param saves the save folder; backups go there */
    public Updater(Path saves) {
        this.saves = saves;
        String at = System.getProperty("app.program");
        program = at == null ? null : Path.of(at);
        fresh = at == null ? null : Path.of(at + ".new");
        old = at == null ? null : Path.of(at + ".old");
        status = at == null ? plain(State.OFF, "This copy cannot update itself.") : plain(State.IDLE, null);
    }

    private static Status plain(State state, String text) {
        return new Status(state, null, text, 0, false);
    }

    public Status status() {
        return status;
    }

    /** Called once when the game opens. With check it asks whether there is something new; it never installs by itself. */
    public void start(boolean check) {
        if (program == null) return;
        try {
            Files.deleteIfExists(fresh);
            if (Files.deleteIfExists(old)) status = plain(State.IDLE, "Updated to " + Version.current().label() + ".");
        } catch (IOException e) {
            System.err.println("Could not clean up after an update: " + e.getMessage());
        }
        if (check) launch(() -> check(status.text));
    }

    /** The "Check now" button. */
    public void checkNow() {
        State s = status.state;
        if (program == null || s == State.CHECKING || s == State.WORKING || s == State.READY) return;
        launch(() -> check(null));
    }

    private void launch(Runnable work) {
        Thread t = new Thread(() -> {
            synchronized (this) {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    e.printStackTrace();
                    status = plain(State.UNKNOWN, "The update check failed.");
                }
            }
        }, "updater");
        t.setDaemon(true);
        t.start();
    }

    private void check(String news) {
        status = plain(State.CHECKING, news);
        int[] code = new int[1];
        byte[] answer = Net.get(LATEST, 1 << 20, code);
        if (code[0] == 404) {
            status = plain(State.CURRENT, news);
            return;
        }
        if (answer == null || code[0] != 200) {
            status = plain(State.UNKNOWN, code[0] == 0 ? "No connection to GitHub." : "GitHub did not answer the update check.");
            return;
        }
        found = read(new String(answer, StandardCharsets.UTF_8));
        status = found == null ? plain(State.CURRENT, news) : new Status(State.AVAILABLE, title(found), news, 0, false);
    }

    /** The release in GitHub's answer, or null when it is not newer or not complete. */
    static Found read(String json) {
        if (!(JsonParser.parse(json) instanceof JsonObject o)) return null;
        Version v = Version.parse(o.getString("tag_name", ""));
        if (v == null || v.compareTo(Version.current()) <= 0 || !(o.get("assets") instanceof JsonArray files)) return null;
        String program = null, sums = null;
        long size = 0;
        for (Object f : files) {
            if (!(f instanceof JsonObject a)) continue;
            String name = a.getString("name", ""), url = a.getString("browser_download_url", "");
            if (!url.startsWith(FILES)) continue;
            if (name.equals(PROGRAM)) {
                program = url;
                size = a.getLong("size", 0);
            } else if (name.equals(SUMS)) sums = url;
        }
        return program == null || sums == null || size <= 0 || size > MAX_SIZE ? null : new Found(v, program, size, sums);
    }

    private static String title(Found f) {
        return "Update to " + f.version().label();
    }

    /** Downloads the update the player just asked for. Only the main menu offers this. */
    public void update() {
        Found f = found;
        if (f == null || status.state != State.AVAILABLE) return;
        status = new Status(State.WORKING, title(f), "Downloading", 0, false);
        launch(() -> {
            String problem = fetch(f);
            ready = problem == null;
            status = ready ? plain(State.READY, null) : new Status(State.AVAILABLE, title(f), problem, 0, false);
        });
    }

    /** Leaves a checked program next to the installed one; returns what went wrong, or null. */
    private String fetch(Found f) {
        int[] code = new int[1];
        byte[] list = Net.get(f.sums(), 1 << 16, code);
        String want = list == null || code[0] != 200 ? null : sum(new String(list, StandardCharsets.UTF_8));
        if (want == null) return "The update could not be checked, so it was not downloaded.";
        long[] done = new long[1];
        Thread watch = new Thread(() -> {
            try {
                while (status.state == State.WORKING) {
                    status = new Status(State.WORKING, title(f), "Downloading", Math.min(1, done[0] / (double) f.size()), false);
                    Thread.sleep(100);
                }
            } catch (InterruptedException e) {
                // the download is over
            }
        }, "update-progress");
        watch.setDaemon(true);
        watch.start();
        boolean got = Net.download(f.program(), fresh.toString(), f.size(), done);
        watch.interrupt();
        try {
            watch.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        String problem = !got ? "The download stopped. Nothing was changed."
                : !want.equals(Net.sha256(fresh.toString())) || !Net.isProgram(fresh.toString(), f.size()) ? "The download was damaged. Nothing was changed." : null;
        if (problem != null) {
            try {
                Files.deleteIfExists(fresh);
            } catch (IOException e) {
                System.err.println("Could not delete the download: " + e.getMessage());
            }
        }
        return problem;
    }

    /** The program's line in a sha256sum list. */
    static String sum(String list) {
        for (String line : list.split("\n")) {
            String[] part = line.strip().split("\\s+");
            if (part.length == 2 && (part[1].equals(PROGRAM) || part[1].equals("*" + PROGRAM)) && part[0].matches("[0-9a-f]{64}")) return part[0];
        }
        return null;
    }

    /** Whether everything is there to {@link #install} the update; call with everything saved. */
    public boolean prepare() {
        if (!ready) return false;
        if (copySaves()) return true;
        status = plain(State.READY, "The saves could not be backed up, so nothing was installed.");
        return false;
    }

    /**
     * Puts the downloaded program in place of the running one. The game cannot read its own files after this, so it only
     * asks the player to close it. The old program stays until the new one has started.
     */
    public boolean install() {
        if (!ready || !copySaves()) return false;
        GameApp.releaseFiles();
        try {
            Files.move(program, old, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(fresh, program);
            } catch (IOException e) {
                Files.move(old, program);
                throw e;
            }
        } catch (IOException e) {
            System.err.println("Could not install the update: " + e.getMessage());
            return false;
        }
        return true;
    }

    private boolean copySaves() {
        if (savesCopied) return true;
        try {
            SaveBackup.create(saves);
            savesCopied = true;
        } catch (IOException e) {
            System.err.println("Could not back up the saves: " + e.getMessage());
        }
        return savesCopied;
    }

    /** There is no browser to open. */
    public void openPage() {
    }
}
