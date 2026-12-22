package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.audio.Sfx;
import io.github.lucasstml.towerrogue.audio.Audio;
import io.github.lucasstml.towerrogue.ui.pixel.Frames;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Tiny immediate-mode GUI (Dear ImGui style): widgets are function calls that draw
 * themselves and return whether they were clicked this frame. There is no widget tree to
 * keep in sync with game state, which suits a game where the UI is rebuilt every frame.
 * Tooltips are deferred and drawn last so they always sit on top.
 */
public final class Ui {
    public enum Style { NORMAL, PRIMARY, DANGER, GHOST }

    public final Input in;
    /** What the left stick can select. */
    public final Focus focus = new Focus();
    /** The text field on screen, for the console's keyboard. */
    String fieldText = "", fieldHint = "";
    int fieldMax = 40;
    boolean askKeyboard;
    private Graphics2D g;
    private double time;
    private String tipTitle;
    private Color tipColor;
    private List<String> tipLines;
    private boolean blocked;
    /** Inside a list: only the part of a widget within it counts, and without the pointer there it is only selectable. */
    private boolean list, listAway;
    private double listY, listH;
    /** Button under the mouse, so the hover tick plays once per button. */
    private int hotKey;
    private boolean hotSeen;

    public Ui(Input in) {
        this.in = in;
    }

    public void begin(Graphics2D g, double time) {
        this.g = g;
        this.time = time;
        this.tipTitle = null;
        this.tipLines = null;
        this.blocked = list = false;
        if (!hotSeen) hotKey = 0;
        hotSeen = false;
    }

    public Graphics2D g() {
        return g;
    }

    public double time() {
        return time;
    }

    /** While blocked (a modal is open), widgets drawn underneath ignore the mouse. */
    public void setBlocked(boolean blocked) {
        this.blocked = blocked;
    }

    public boolean isBlocked() {
        return blocked;
    }

    /** What follows belongs to a list, until {@link #endList}. */
    public void beginList(double y, double h, boolean pointerInside) {
        list = true;
        listAway = !pointerInside;
        listY = y;
        listH = h;
    }

    public void endList() {
        list = false;
    }

    /** Like {@link #hover}, for things the stick should not select, such as scroll bars. */
    public boolean over(double x, double y, double w, double h) {
        return !blocked && in.mx >= x && in.mx < x + w && in.my >= y && in.my < y + h;
    }

    public boolean hover(double x, double y, double w, double h) {
        if (blocked || in.mx == -1000) return false;
        if (list) {
            if (Math.min(y + h, listY + listH) - Math.max(y, listY) >= 10) focus.seen(x, y, w, h, true);
            if (listAway) return false;
        } else focus.seen(x, y, w, h, false);
        return in.mx >= x && in.mx < x + w && in.my >= y && in.my < y + h;
    }

    public boolean clicked(double x, double y, double w, double h) {
        if (hover(x, y, w, h) && in.clicked()) {
            in.consumeClick();
            Audio.play(Sfx.CLICK);
            return true;
        }
        return false;
    }

    public boolean button(String label, double x, double y, double w, double h, boolean enabled) {
        return button(label, x, y, w, h, enabled, Style.NORMAL, Theme.bold(15));
    }

    public boolean button(String label, double x, double y, double w, double h, boolean enabled, Style style) {
        return button(label, x, y, w, h, enabled, style, Theme.bold(15));
    }

    public boolean button(String label, double x, double y, double w, double h, boolean enabled, Style style, Font font) {
        boolean hot = enabled && hover(x, y, w, h), down = hot && in.leftDown;
        if (enabled && !blocked && style == Style.PRIMARY) focus.main(x, y, w, h);
        int base = switch (style) {
            case PRIMARY -> 0xFF8E5A1C;
            case DANGER -> 0xFF7E2730;
            case GHOST -> 0xFF2C1F1B;
            case NORMAL -> 0xFF56392C;
        };
        int edge = switch (style) {
            case PRIMARY -> 0xFFE0A63C;
            case DANGER -> 0xFFC75648;
            case GHOST -> 0xFF5E453E;
            case NORMAL -> 0xFF9A7253;
        };
        if (!enabled) {
            base = 0xFF2A2221;
            edge = 0xFF4B3C36;
        } else if (hot) {
            base = Theme.shade(new Color(base), down ? 0.92 : 1.12).getRGB();
            edge = style == Style.DANGER ? 0xFFF08A6A : 0xFFF6CE62;
        }
        if (hot) {
            int key = java.util.Objects.hash(x, y, label.length());
            if (key != hotKey) Audio.play(Sfx.HOVER);
            hotKey = key;
            hotSeen = true;
        }
        Frames.button(g, x, y, w, h, base, edge, enabled, hot, down);
        double cx = x + w / 2, cy = y + h / 2 + (down ? 1 : -1);
        if (enabled) Draw.textCentered(g, label, cx, cy + 1, font, new Color(20, 10, 14, 200));
        Draw.textCentered(g, label, cx, cy, font, enabled ? Theme.TEXT : Theme.TEXT_FAINT);
        if (enabled && hover(x, y, w, h) && in.clicked()) {
            in.consumeClick();
            Audio.play(Sfx.CLICK);
            return true;
        }
        return false;
    }

    /** Single-line text field bound to a StringBuilder. */
    public void textField(StringBuilder value, double x, double y, double w, double h, String placeholder, int maxLen) {
        field(value.toString(), placeholder, maxLen);
        if (hover(x, y, w, h) && in.clicked()) askKeyboard = true;
        for (char c : in.typed().toCharArray()) {
            if (c == '\b') {
                if (!value.isEmpty()) value.setLength(value.length() - 1);
            } else if ((c >= 32 && c < 127 || c >= 160 && c <= 255) && value.length() < maxLen) {
                value.append(c);
            }
        }
        Frames.well(g, x, y, w, h, 0xFF150D12, Theme.BORDER_LIGHT.getRGB());
        boolean empty = value.isEmpty();
        String shown = empty ? placeholder : value.toString();
        Draw.textLeftMid(g, shown, x + 12, y + h / 2, Theme.font(16), empty ? Theme.TEXT_FAINT : Theme.TEXT);
        if (!empty || ((int) (time * 2) % 2 == 0)) {
            double tx = x + 12 + (empty ? 0 : Draw.width(g, shown, Theme.font(16))) + 2;
            if ((int) (time * 2) % 2 == 0) Draw.line(g, tx, y + 9, tx, y + h - 9, Theme.GOLD, 2);
        }
    }

    /** Describes the text field that has the keyboard. */
    public void field(String text, String hint, int max) {
        fieldText = text;
        fieldHint = hint;
        fieldMax = max;
    }

    public void tooltip(String title, Color titleColor, List<String> lines) {
        tipTitle = title;
        tipColor = titleColor;
        tipLines = lines;
    }

    /** Adds a line to the tooltip set last. */
    public void tooltipLine(int index, String line) {
        List<String> lines = new ArrayList<>(tipLines);
        lines.add(Math.min(index, lines.size()), line);
        tipLines = lines;
    }

    public void tooltip(String title, List<String> lines) {
        tooltip(title, Theme.GOLD, lines);
    }

    /** Draws the pending tooltip next to the cursor, clamped to the screen. */
    public void end() {
        if (tipTitle == null) return;
        Font tf = Theme.bold(15), lf = Theme.font(13);
        double w = Draw.width(g, tipTitle, tf) + 32;
        List<String> wrapped = new ArrayList<>();
        if (tipLines != null) {
            for (String l : tipLines) wrapped.addAll(l.isEmpty() ? List.of("") : Draw.wrap(g, l, lf, 300));
        }
        for (String l : wrapped) w = Math.max(w, Draw.width(g, l, lf) + 32);
        double h = 44 + wrapped.size() * 18;
        double x = in.mx + 18, y = in.my + 14;
        if (x + w > 1272) x = in.mx - w - 12;
        if (y + h > 712) y = 712 - h;
        if (x < 8) x = 8;
        Draw.panel(g, x, y, w, h, new Color(0x241915), Theme.shade(tipColor, 0.72));
        if (!wrapped.isEmpty()) Draw.line(g, x + 14, y + 31, x + w - 14, y + 31, Theme.shade(tipColor, 0.45), 2);
        Draw.text(g, tipTitle, x + 16, y + 24, tf, tipColor);
        for (int i = 0; i < wrapped.size(); i++) {
            String line = wrapped.get(i);
            Color c = Theme.TEXT_DIM;
            if (line.startsWith("+ ") || Draw.good(line)) c = Theme.GOOD;
            if (Draw.bad(line)) c = Theme.BAD;
            Draw.text(g, line, x + 16, y + 47 + i * 18, lf, c);
        }
    }
}
