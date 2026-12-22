package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Locale;

/** Pieces shared by the menu screens: header, tab bar, essence price and number formats. */
final class MetaUi {
    static final Color ESSENCE = new Color(0xE9C8FF);

    /** Backdrop light enough for the dark silhouette of something locked. */
    static final Color LOCKED = new Color(0x5A4538);

    private MetaUi() {
    }

    /** Title, Back button and Essence balance. Returns true when the player wants to leave. */
    static boolean header(Graphics2D g, Ui ui, App app, String title, Color color) {
        boolean back = ui.button("Back", 24, 14, 110, 36, true, Ui.Style.GHOST);
        Draw.shadowText(g, title, 640, 34, Theme.title(34), color);
        String essence = exact(app.profile.essence);
        double w = Draw.width(g, essence, Theme.bold(20));
        Draw.textLeftMid(g, essence, 1252 - w, 33, Theme.bold(20), ESSENCE);
        Icons.essence(g, 1252 - w - 18, 32, 24);
        if (ui.hover(1200 - w, 14, 80 + w, 38)) ui.tooltip("Essence", ESSENCE, List.of("Earned in every run. Spend it in the Sanctum and on hero masteries."));
        return back || ui.in.keyPressed(KeyEvent.VK_ESCAPE);
    }

    /** Row of tabs; L and R (the left/right arrow keys) also move it. Returns the selected index. */
    static int tabs(Graphics2D g, Ui ui, List<String> labels, int selected, double x, double y, double w) {
        double gap = 6, tw = Math.min(200, (w - gap * (labels.size() - 1)) / labels.size());
        for (int i = 0; i < labels.size(); i++) {
            int size = 15;
            while (size > 10 && Draw.width(g, labels.get(i), Theme.bold(size)) > tw - 14) size--;
            if (ui.button(labels.get(i), x + i * (tw + gap), y, tw, 34, true, i == selected ? Ui.Style.PRIMARY : Ui.Style.GHOST, Theme.bold(size))) selected = i;
        }
        shoulder(g, "L", x - 24, y + 7);
        shoulder(g, "R", x + labels.size() * (tw + gap) - gap + 4, y + 7);
        if (ui.in.keyPressed(KeyEvent.VK_LEFT)) selected = Math.floorMod(selected - 1, labels.size());
        if (ui.in.keyPressed(KeyEvent.VK_RIGHT)) selected = (selected + 1) % labels.size();
        return selected;
    }

    private static void shoulder(Graphics2D g, String name, double x, double y) {
        Draw.fillRound(g, x, y, 20, 20, 6, new Color(0x5E453E));
        Draw.textCentered(g, name, x + 10, y + 10, Theme.bold(13), Theme.TEXT);
    }

    /** True while the whole interface ignores the mouse (screen fades). */
    static boolean blocked(Ui ui) {
        return ui.in.mx >= 0 && ui.in.mx < 1280 && ui.in.my >= 0 && ui.in.my < 720 && !ui.hover(0, 0, 1280, 720);
    }

    static String exact(long v) {
        return String.format(Locale.ROOT, "%,d", v);
    }

    /** "950", "12.4k", "3.1M". */
    static String compact(double v) {
        double a = Math.abs(v);
        if (a >= 1e6) return trim(v / 1e6) + "M";
        if (a >= 10000) return trim(v / 1e3) + "k";
        return Widgets.fmt(v);
    }

    private static String trim(double v) {
        return String.format(Locale.ROOT, Math.abs(v) >= 100 || Math.abs(v - Math.rint(v)) < 0.05 ? "%.0f" : "%.1f", v);
    }

    static String clock(long seconds) {
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** "Frost Nova", "Thornvine" from an id, for counters whose content may be gone. */
    static String fromId(String id) {
        StringBuilder b = new StringBuilder();
        for (String w : id.split("_")) if (!w.isEmpty()) b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }

    /** Smallest "round" number that is at least {@code v}: 1, 2, 2.5, 5 times a power of ten. */
    static double niceMax(double v, boolean whole) {
        if (v <= (whole ? 4 : 1)) return whole ? Math.max(1, Math.ceil(v)) : 1;
        double p = Math.pow(10, Math.floor(Math.log10(v)));
        for (double m : new double[]{1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10}) if (m * p >= v - 1e-9 && (!whole || m * p == Math.rint(m * p))) return m * p;
        return 10 * p;
    }
}
