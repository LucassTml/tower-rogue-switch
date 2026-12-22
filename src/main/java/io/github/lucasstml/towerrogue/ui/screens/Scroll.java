package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.event.KeyEvent;

/**
 * Vertical scroll area: {@link #begin} clips and returns the content's top, {@link #end} restores
 * everything. Follows the finger and the sticks, the wheel, Page Up/Down, Home/End and dragging the bar.
 */
final class Scroll {
    private double offset, target, height, max;
    private double x, y, w;
    private boolean dragging;
    private Shape clip;

    void reset() {
        offset = target = 0;
        dragging = false;
    }

    /** @param content full height of what will be drawn; returns the y coordinate where it starts */
    double begin(Graphics2D g, Ui ui, double x, double y, double w, double h, double content) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.height = h;
        max = Math.max(0, content - h);
        boolean inside = ui.hover(x, y, w, h);
        boolean free = !ui.isBlocked();
        if (free) {
            if (ui.in.ease != 0) target = offset + ui.in.ease;
            if (ui.in.glide != 0) target = offset = offset + ui.in.glide;
        }
        if (inside) target += ui.in.wheel * 64;
        if (ui.in.keyPressed(KeyEvent.VK_PAGE_DOWN)) target += h * 0.9;
        if (ui.in.keyPressed(KeyEvent.VK_PAGE_UP)) target -= h * 0.9;
        if (ui.in.keyPressed(KeyEvent.VK_HOME)) target = 0;
        if (ui.in.keyPressed(KeyEvent.VK_END)) target = max;
        if (max > 0) {
            if (ui.over(x + w - 16, y, 16, h) && ui.in.clicked()) {
                dragging = true;
                ui.in.consumeClick();
            }
            if (!ui.in.leftDown) dragging = false;
            if (dragging) target = offset = (ui.in.my - y - bar() / 2) / (h - bar()) * max;
        }
        target = Math.max(0, Math.min(max, target));
        offset = Math.max(0, Math.min(max, offset + (target - offset) * 0.35));
        if (Math.abs(target - offset) < 0.6) offset = target;
        if (free) ui.focus.scrolls(x, y, w, h, offset, max);
        clip = g.getClip();
        g.clipRect((int) x, (int) y, (int) w, (int) h);
        if (free) ui.beginList(y, h, inside && !dragging);
        return Math.round(y - offset);
    }

    private double bar() {
        return Math.max(36, height * height / (height + max));
    }

    void end(Graphics2D g, Ui ui, boolean wasBlocked) {
        g.setClip(clip);
        ui.endList();
        ui.setBlocked(wasBlocked);
        if (max <= 0) return;
        double by = y + offset / max * (height - bar());
        Pix.box(g, x + w - 8, y, 6, height, new Color(0, 0, 0, 90));
        Pix.box(g, x + w - 8, by, 6, bar(), dragging ? Theme.GOLD : Theme.BORDER_LIGHT);
    }

    /** True when a row is at least partly visible, so callers can skip the rest. */
    boolean visible(double top, double h) {
        return top + h > y && top < y + height;
    }
}
