package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.ui.screens.BattleScreen;

import java.awt.Color;
import java.awt.Graphics2D;

/**
 * Item selection for the left stick. Every widget asks {@link Ui#hover} whether the pointer is over it, so the
 * questions of one frame are the list of things on screen: the stick jumps between them and the pointer follows.
 */
public final class Focus {
    private static final int MAX = 600;
    /** x, y, w, h of what the last whole frame asked about, and of the frame being drawn. */
    private double[] now = new double[MAX * 4], next = new double[MAX * 4];
    /** Whether each of them is part of the list that scrolls. */
    private boolean[] in = new boolean[MAX], nextIn = new boolean[MAX];
    private int count, filling;
    private boolean board, boardNext;
    /** The list of the frame: x, y, w, h, how far it is scrolled and how far it can be. */
    private final double[] scroll = new double[6], scrollNext = new double[6];
    /** How far the list just moved. */
    private double moved;
    /** How far the list has to move to show all of the item the stick went to, and some of the one after it. */
    double reveal;
    /** The highlighted button of the frame ("New run", "Continue"): where a new screen starts. */
    private final double[] main = new double[4], mainNext = new double[4];
    /** What was selected when the pointer last came to rest, to notice that other things took its place. */
    private final double[] rested = new double[4];
    private double hx, hy, hw, hh;
    private boolean lit, restedIn;

    void frame() {
        double[] t = now;
        now = next;
        next = t;
        boolean[] b = in;
        in = nextIn;
        nextIn = b;
        count = filling;
        filling = 0;
        board = boardNext;
        boardNext = false;
        boolean same = scrollNext[2] > 0;
        for (int i = 0; i < 4; i++) same &= scroll[i] == scrollNext[i];
        moved = same ? scrollNext[4] - scroll[4] : 0;
        System.arraycopy(scrollNext, 0, scroll, 0, 6);
        scrollNext[2] = 0;
        System.arraycopy(mainNext, 0, main, 0, 4);
        mainNext[2] = 0;
        prune();
    }

    /** Called by widgets that take the mouse this frame. */
    void seen(double x, double y, double w, double h, boolean inList) {
        if (x == BattleScreen.BX && y == BattleScreen.BY && w == BattleScreen.BW && h == BattleScreen.BH) {
            boardNext = true;
            return;
        }
        double cx = x + w / 2, cy = y + h / 2;
        if (filling == MAX || w < 6 || h < 6 || w >= 700 && h >= 300 || cx < 0 || cx >= 1280 || !inList && (cy < 0 || cy >= 720)) return;
        for (int i = 0; i < filling; i++) {
            if (Math.abs(next[i * 4] + next[i * 4 + 2] / 2 - cx) < 3 && Math.abs(next[i * 4 + 1] + next[i * 4 + 3] / 2 - cy) < 3) return;
        }
        nextIn[filling] = inList;
        int o = filling++ * 4;
        next[o] = x;
        next[o + 1] = y;
        next[o + 2] = w;
        next[o + 3] = h;
    }

    /** Called by the buttons and places a screen wants pressed; the first one counts. */
    public void main(double x, double y, double w, double h) {
        if (mainNext[2] > 0) return;
        mainNext[0] = x;
        mainNext[1] = y;
        mainNext[2] = w;
        mainNext[3] = h;
    }

    /** Another screen opened: forget what was selected. */
    void reset() {
        rested[2] = 0;
    }

    /** Called by lists: where they are, how far they are scrolled and how far they can be. */
    public void scrolls(double x, double y, double w, double h, double offset, double max) {
        scrollNext[4] = offset;
        scrollNext[5] = max;
        scrollNext[0] = x;
        scrollNext[1] = y;
        scrollNext[2] = w;
        scrollNext[3] = h;
    }

    boolean scrollable(double x, double y) {
        return scroll[5] > 0 && inList(x, y);
    }

    private boolean inList(double x, double y) {
        return scroll[2] > 0 && x >= scroll[0] && x < scroll[0] + scroll[2] && y >= scroll[1] && y < scroll[1] + scroll[3];
    }

    /** Whether the list under the point goes on in this direction. */
    boolean more(double x, double y, int dy) {
        return scrollable(x, y) && (dy > 0 ? scroll[4] < scroll[5] - 1 : scroll[4] > 1);
    }

    double listTop() {
        return scroll[1];
    }

    double listBottom() {
        return scroll[1] + scroll[3];
    }

    /** Keeps the pointer on the selected item while its list moves. */
    void follow(double[] p) {
        if (moved == 0 || !restedIn || rested[2] == 0) return;
        rested[1] -= moved;
        p[1] = visible(rested[1] + rested[3] / 2);
        hy -= moved;
    }

    private double visible(double y) {
        return Math.max(scroll[1] + 4, Math.min(scroll[1] + scroll[3] - 5, y));
    }

    /** Large areas that hold other widgets (lists, panels) are not items themselves. */
    private void prune() {
        int kept = 0;
        for (int i = 0; i < count; i++) {
            double x = now[i * 4], y = now[i * 4 + 1], w = now[i * 4 + 2], h = now[i * 4 + 3];
            int inside = 0;
            if (w * h > 24000) for (int j = 0; j < count && inside < 2; j++) {
                double cx = now[j * 4] + now[j * 4 + 2] / 2, cy = now[j * 4 + 1] + now[j * 4 + 3] / 2;
                if (j != i && now[j * 4 + 2] * now[j * 4 + 3] < w * h * 0.6 && cx > x && cx < x + w && cy > y && cy < y + h) inside++;
            }
            if (inside < 2) {
                in[kept] = in[i];
                System.arraycopy(now, i * 4, now, kept++ * 4, 4);
            }
        }
        count = kept;
    }

    private static boolean onBoard(double x, double y) {
        return x >= BattleScreen.BX && x < BattleScreen.BX + BattleScreen.BW && y >= BattleScreen.BY && y < BattleScreen.BY + BattleScreen.BH;
    }

    private static double tile(double v, double from, double size) {
        double t = BattleScreen.TILE;
        return from + Math.max(0, Math.min(size / t - 1, Math.floor((v - from) / t))) * t + t / 2;
    }

    /** The smallest item under the point, or -1. */
    private int at(double x, double y) {
        int best = -1;
        for (int i = 0; i < count; i++) {
            int o = i * 4;
            if (x >= now[o] && x < now[o] + now[o + 2] && y >= now[o + 1] && y < now[o + 1] + now[o + 3]
                    && (!in[i] || inList(x, y)) && (best < 0 || now[o + 2] * now[o + 3] < now[best * 4 + 2] * now[best * 4 + 3])) best = i;
        }
        return best;
    }

    /** One step in a direction from the pointer p; moves p and returns true, or returns false when nothing lies there. */
    boolean step(int dx, int dy, double[] p) {
        reveal = 0;
        int from = at(p[0], p[1]);
        // Up and down stay in a list until its end
        boolean within = from >= 0 && in[from] && dy != 0 && more(p[0], p[1], dy);
        boolean on = board && from < 0 && onBoard(p[0], p[1]);
        double x, y, w, h;
        if (on) {
            double nx = p[0] + dx * BattleScreen.TILE, ny = p[1] + dy * BattleScreen.TILE;
            if (onBoard(nx, ny)) {
                p[0] = tile(nx, BattleScreen.BX, BattleScreen.BW);
                p[1] = tile(ny, BattleScreen.BY, BattleScreen.BH);
                return true;
            }
            x = p[0] - 1;
            y = p[1] - 1;
            w = h = 2;
        } else if (from >= 0) {
            x = now[from * 4];
            y = now[from * 4 + 1];
            w = now[from * 4 + 2];
            h = now[from * 4 + 3];
        } else {
            x = p[0] - 1;
            y = p[1] - 1;
            w = h = 2;
        }
        double cx = x + w / 2, cy = y + h / 2, best = Double.MAX_VALUE;
        int hit = -1;
        for (int i = 0; i < count; i++) {
            if (i == from || within && !in[i]) continue;
            double s = score(dx, dy, cx, cy, x, y, w, h, now[i * 4], now[i * 4 + 1], now[i * 4 + 2], now[i * 4 + 3]);
            if (s < best) {
                best = s;
                hit = i;
            }
        }
        if (board && !on && score(dx, dy, cx, cy, x, y, w, h, BattleScreen.BX, BattleScreen.BY, BattleScreen.BW, BattleScreen.BH) < best) {
            p[0] = tile(cx, BattleScreen.BX, BattleScreen.BW);
            p[1] = tile(cy, BattleScreen.BY, BattleScreen.BH);
            return true;
        }
        if (hit < 0) return false;
        p[0] = now[hit * 4] + now[hit * 4 + 2] / 2;
        p[1] = now[hit * 4 + 1] + now[hit * 4 + 3] / 2;
        if (in[hit]) {
            double top = now[hit * 4 + 1], high = now[hit * 4 + 3], room = Math.max(0, Math.min(high * 0.8, (scroll[3] - high) / 2));
            if (top - room < scroll[1]) reveal = top - room - scroll[1];
            else if (top + high + room > scroll[1] + scroll[3]) reveal = top + high + room - scroll[1] - scroll[3];
            p[1] = visible(p[1]);
        }
        return true;
    }

    /** Distance along the direction plus a heavier one for being off to the side; infinite behind. */
    private static double score(int dx, int dy, double cx, double cy, double x, double y, double w, double h, double ox, double oy, double ow, double oh) {
        double ahead = dx != 0 ? (ox + ow / 2 - cx) * dx : (oy + oh / 2 - cy) * dy;
        double gap = dx > 0 ? ox - (x + w) : dx < 0 ? x - (ox + ow) : dy > 0 ? oy - (y + h) : y - (oy + oh);
        if (ahead <= 4 || gap < -Math.min(dx != 0 ? w : h, dx != 0 ? ow : oh) / 2) return Double.MAX_VALUE;
        double side = dx != 0 ? Math.max(0, Math.max(oy - (y + h), y - (oy + oh))) : Math.max(0, Math.max(ox - (x + w), x - (ox + ow)));
        double off = dx != 0 ? Math.abs(oy + oh / 2 - cy) : Math.abs(ox + ow / 2 - cx);
        return Math.max(0, gap) + side * 3 + off * 0.35;
    }

    /**
     * Called while the stick rests, so that something is always selected: the main button when the screen changed
     * under the pointer, otherwise what is nearest when the pointer is over nothing.
     */
    void settle(double[] p) {
        if (board && onBoard(p[0], p[1])) return;
        int i = at(p[0], p[1]);
        boolean same = i >= 0 && Math.abs(now[i * 4 + 2] - rested[2]) < 8 && Math.abs(now[i * 4 + 3] - rested[3]) < 8
                && Math.abs(now[i * 4] - rested[0]) < 24 && Math.abs(now[i * 4 + 1] - rested[1]) < 24;
        if (!same && !board && main[2] > 0) {
            p[0] = main[0] + main[2] / 2;
            p[1] = main[1] + main[3] / 2;
            i = at(p[0], p[1]);
        } else if (count > 0 && (i < 0 || rested[2] == 0 && !board)) {
            // A new screen without a main button starts near its middle.
            if (rested[2] == 0 && !board) {
                p[0] = 700;
                p[1] = 300;
            }
            i = nearest(p);
            p[0] = now[i * 4] + now[i * 4 + 2] / 2;
            p[1] = now[i * 4 + 1] + now[i * 4 + 3] / 2;
            if (in[i]) p[1] = visible(p[1]);
        }
        if (i >= 0) keep(i);
    }

    /** Remembers the item the stick just moved to. */
    void rest(double[] p) {
        int i = at(p[0], p[1]);
        if (i >= 0) keep(i);
        else rested[2] = 0;
    }

    private void keep(int i) {
        System.arraycopy(now, i * 4, rested, 0, 4);
        restedIn = in[i];
    }

    private int nearest(double[] p) {
        double best = Double.MAX_VALUE;
        int hit = 0;
        for (int i = 0; i < count; i++) {
            double x = now[i * 4] + now[i * 4 + 2] / 2 - p[0], y = now[i * 4 + 1] + now[i * 4 + 3] / 2 - p[1];
            if (x * x + y * y < best) {
                best = x * x + y * y;
                hit = i;
            }
        }
        return hit;
    }

    /** Gold corners around the selected item; they glide from one to the next. */
    void draw(Graphics2D g, double mx, double my, double time) {
        int i = at(mx, my);
        double x, y, w, h;
        if (i >= 0) {
            x = now[i * 4];
            y = now[i * 4 + 1];
            w = now[i * 4 + 2];
            h = now[i * 4 + 3];
        } else if (board && onBoard(mx, my)) {
            w = h = BattleScreen.TILE;
            x = tile(mx, BattleScreen.BX, BattleScreen.BW) - w / 2;
            y = tile(my, BattleScreen.BY, BattleScreen.BH) - h / 2;
        } else {
            lit = false;
            return;
        }
        double k = lit ? 0.45 : 1;
        hx += (x - hx) * k;
        hy += (y - hy) * k;
        hw += (w - hw) * k;
        hh += (h - hh) * k;
        lit = true;
        double low = 2, high = 718;
        if (i >= 0 && in[i]) {
            low = scroll[1];
            high = scroll[1] + scroll[3];
        }
        double o = 5 + Math.sin(time * 6) * 1.5;
        int x0 = (int) Math.round(Math.max(2, hx - o)), y0 = (int) Math.round(Math.max(low, hy - o));
        int x1 = (int) Math.round(Math.min(1278, hx + hw + o)), y1 = (int) Math.round(Math.min(high, hy + hh + o));
        int len = (int) Math.max(8, Math.min(22, Math.min(hw, hh) / 3));
        corners(g, x0 - 1, y0 - 1, x1 + 1, y1 + 1, len + 2, 6, new Color(27, 16, 24, 230));
        corners(g, x0, y0, x1, y1, len, 4, Theme.GOLD);
    }

    private static void corners(Graphics2D g, int x0, int y0, int x1, int y1, int n, int t, Color c) {
        g.setColor(c);
        for (int side = 0; side < 4; side++) {
            boolean right = (side & 1) != 0, low = side > 1;
            g.fillRect(right ? x1 - n : x0, low ? y1 - t : y0, n, t);
            g.fillRect(right ? x1 - t : x0, low ? y1 - n : y0 + t, t, n - t);
        }
    }
}
