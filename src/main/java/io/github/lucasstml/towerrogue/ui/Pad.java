package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.ui.screens.BattleScreen;

import java.awt.Canvas;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/**
 * Turns controller and touch into the mouse and keys the game knows. The right stick moves a pointer, the left
 * stick jumps from item to item, and a finger works on things directly.
 */
final class Pad {
    private enum Mode { POINTER, ITEMS, TOUCH }

    /** Buttons that simply are a key. */
    private static final int[][] KEYS = {
            {Console.B, KeyEvent.VK_ESCAPE}, {Console.PLUS, KeyEvent.VK_ESCAPE}, {Console.MINUS, KeyEvent.VK_H},
            {Console.X, KeyEvent.VK_SPACE}, {Console.X, KeyEvent.VK_ENTER}, {Console.Y, KeyEvent.VK_U},
    };
    /** L and R: pause and speed in battle, elsewhere the tab before and after. */
    private static final int[][] FIGHT = {{Console.L, KeyEvent.VK_P}, {Console.R, KeyEvent.VK_F}};
    private static final int[][] MENU = {{Console.L, KeyEvent.VK_LEFT}, {Console.R, KeyEvent.VK_RIGHT}};
    /** In battle the arrow buttons cast the four powers. */
    private static final int[][] POWERS = {
            {Console.LEFT, KeyEvent.VK_Q}, {Console.UP, KeyEvent.VK_W}, {Console.RIGHT, KeyEvent.VK_E}, {Console.DOWN, KeyEvent.VK_R},
    };
    private static final double SLOP = 14, HOLD = 0.45;

    private final Component source = new Canvas();
    private final Input input;
    private final App app;
    private final Focus focus;
    private final float[] state = new float[Console.STATE];
    private final double[] p = {640, 360};
    private final Image arrow = io.github.lucasstml.towerrogue.ui.pixel.Cursor.game().picture();
    private Screen screen;
    private Mode mode = Mode.ITEMS;
    private int held, stepX, stepY, still, lifted, streak;
    private double repeat, wheel, shownX = -1, shownY = -1;
    private boolean down, wantUp, typing;
    private boolean finger, dragging, scrolling;
    private double startX, startY, lastY, since;
    /** Speed of a list the finger let go of, and whether this touch only stopped one. */
    private double fling;
    private boolean caught, gliding;
    /** The tile the shop shortcut left, to go back to; and whether it led to the shop. */
    private double homeX = -1, homeY;
    private boolean shopping;

    Pad(Input input, App app) {
        this.input = input;
        this.app = app;
        this.focus = app.ui.focus;
    }

    /** @return false when the game should end */
    boolean poll(double dt) {
        focus.frame();
        int b = Console.poll(state);
        if (b < 0) return false;
        app.windowFocused = state[Console.FOCUSED] != 0;
        if (wantUp) {
            wantUp = false;
            release();
        }
        boolean battle = app.inBattle();
        int pressed = b & ~held, released = held & ~b;
        held = b;
        for (int[] k : KEYS) key(k, pressed, released);
        // Released in both cases: the screen may have changed in between
        for (int[] k : FIGHT) key(k, battle ? pressed : 0, released);
        for (int[] k : MENU) key(k, battle ? 0 : pressed, released);
        if (battle) for (int[] k : POWERS) key(k, pressed, released);
        // ZL held while building keeps the same tower in hand, like Shift.
        key(new int[]{Console.ZL, KeyEvent.VK_SHIFT}, pressed, released);

        BattleScreen fight = battle ? app.battleInPlay() : null;
        if (fight == null) shopping = false;
        else shortcuts(fight, pressed);
        if (mode == Mode.ITEMS) focus.follow(p);
        pointer(dt);
        items(dt, battle ? 0 : b);
        touch(dt);
        int click = Console.A | Console.ZR;
        if ((pressed & click) != 0 && !down) {
            // After touching, the first press only brings the selection back: nobody could see what it would click.
            if (mode == Mode.TOUCH && !finger) mode = Mode.ITEMS;
            else press();
        }
        if ((released & click) != 0 && down && !finger) wantUp = true;
        // A lifted finger points at nothing, so no tooltip stays behind. The game first has to see the click there.
        lifted = finger || down ? 0 : lifted + 1;
        boolean away = mode == Mode.TOUCH && lifted > 2;
        double x = away ? -50 : p[0], y = away ? -50 : p[1];
        if (x != shownX || y != shownY) {
            input.mouseMoved(new MouseEvent(source, MouseEvent.MOUSE_MOVED, 0, 0, (int) Math.round(x), (int) Math.round(y), 1, false, 0));
            shownX = x;
            shownY = y;
        }
        text();
        return true;
    }

    /** ZL: the next tower. Left stick click: the tower shop, and back to the same tile; picking one also goes back. Right stick click: the tower's priority. */
    private void shortcuts(BattleScreen fight, int pressed) {
        if ((pressed & Console.ZL) != 0 && !fight.building()) go(fight.nextTower(p[0], p[1]));
        boolean inShop = shopping && p[0] >= BattleScreen.BX + BattleScreen.BW;
        if ((pressed & Console.STICK_R) != 0) fight.nextPriority(p[0], p[1]);
        if ((pressed & Console.STICK_L) != 0) {
            if (inShop) back();
            else {
                boolean onBoard = p[0] < BattleScreen.BX + BattleScreen.BW && p[1] >= BattleScreen.BY && p[1] < BattleScreen.BY + BattleScreen.BH;
                homeX = onBoard ? p[0] : BattleScreen.BX + BattleScreen.BW / 2.0;
                homeY = onBoard ? p[1] : BattleScreen.BY + BattleScreen.BH / 2.0;
                go(fight.shop());
                shopping = true;
            }
        } else if (inShop && fight.building() && !down) back();
    }

    private void back() {
        shopping = false;
        go(new double[]{homeX, homeY});
    }

    private void go(double[] to) {
        if (to == null) return;
        mode = Mode.ITEMS;
        p[0] = to[0];
        p[1] = to[1];
        focus.rest(p);
    }

    private void key(int[] k, int pressed, int released) {
        if ((pressed & k[0]) != 0) input.keyPressed(new KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, k[1], KeyEvent.CHAR_UNDEFINED));
        if ((released & k[0]) != 0) input.keyReleased(new KeyEvent(source, KeyEvent.KEY_RELEASED, 0, 0, k[1], KeyEvent.CHAR_UNDEFINED));
    }

    private MouseEvent mouse(int id, int button) {
        return new MouseEvent(source, id, 0, 0, (int) Math.round(p[0]), (int) Math.round(p[1]), 1, false, button);
    }

    private void press() {
        down = true;
        input.mousePressed(mouse(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1));
    }

    private void release() {
        if (!down) return;
        down = false;
        input.mouseReleased(mouse(MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1));
    }

    private void turn(int n) {
        input.mouseWheelMoved(new MouseWheelEvent(source, MouseEvent.MOUSE_WHEEL, 0, 0, 0, 0, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, n));
    }

    // ---- right stick: a mouse. With ZL held it scrolls instead, and so it does at the end of a list.

    private void pointer(double dt) {
        double x = state[Console.RX], y = state[Console.RY], len = Math.hypot(x, y);
        if (len < 0.18) {
            wheel = 0;
            return;
        }
        if ((held & Console.ZL) != 0) {
            if (focus.scrollable(p[0], p[1])) {
                input.scroll(y * Math.abs(y) * 1500 * dt, 0);
                return;
            }
            wheel += y * dt * 16;
            int n = (int) wheel;
            if (n != 0) turn(n);
            wheel -= n;
            return;
        }
        mode = Mode.POINTER;
        // Slow near the centre for precision, quick at the edge.
        double pace = Math.min(1, (len - 0.18) / 0.8), v = (90 + 960 * pace * pace) * dt / len;
        p[0] = Math.max(0, Math.min(1279, p[0] + x * v));
        double to = Math.max(0, Math.min(719, p[1] + y * v)), edge = 28;
        int way = y > 0 ? 1 : -1;
        // Pushing against the end of a list scrolls it; the pointer goes on once there is nothing more
        if (!down && Math.abs(y) > Math.abs(x) && focus.more(p[0], p[1], way)
                && (way > 0 ? to > focus.listBottom() - edge : to < focus.listTop() + edge)) {
            input.scroll(y * v, 0);
            double stop = way > 0 ? focus.listBottom() - edge : focus.listTop() + edge;
            to = way > 0 ? Math.max(p[1], stop) : Math.min(p[1], stop);
        }
        p[1] = to;
    }

    // ---- left stick (and the arrow buttons outside battles): from item to item

    private void items(double dt, int arrows) {
        double x = state[Console.LX], y = state[Console.LY];
        int dx = (arrows & Console.RIGHT) != 0 ? 1 : (arrows & Console.LEFT) != 0 ? -1 : 0;
        int dy = (arrows & Console.DOWN) != 0 ? 1 : (arrows & Console.UP) != 0 ? -1 : 0;
        if (dx == 0 && dy == 0 && Math.hypot(x, y) > 0.55) {
            if (Math.abs(x) >= Math.abs(y)) dx = x > 0 ? 1 : -1;
            else dy = y > 0 ? 1 : -1;
        }
        if (dx != 0) dy = 0;
        if (dx == 0 && dy == 0) {
            stepX = stepY = 0;
            gliding = false;
            // A new screen opened under the selection: pick something on it once it has settled.
            still = mode == Mode.ITEMS && !down ? still + 1 : 0;
            if (app.currentScreen() != screen) {
                screen = app.currentScreen();
                focus.reset();
            }
            if (still > 6) focus.settle(p);
            return;
        }
        still = 0;
        if (dx == stepX && dy == stepY) {
            if (gliding && focus.more(p[0], p[1], dy)) {
                input.scroll(dy * 720 * dt, 0);
                return;
            }
            repeat -= dt;
            if (repeat > 0) return;
            repeat = ++streak > 8 ? 0.06 : 0.11; // Quicker through long lists
        } else {
            repeat = 0.34;
            streak = 0;
        }
        stepX = dx;
        stepY = dy;
        mode = Mode.ITEMS;
        fling = 0;
        gliding = false;
        if (focus.step(dx, dy, p)) {
            focus.rest(p);
            input.scroll(0, focus.reveal);
        } else if (dy != 0 && focus.scrollable(p[0], p[1])) gliding = true;
        else if (dy != 0) turn(dy);
    }

    // ---- touch: tap to click, drag sliders and lists, rest the finger to read what something does

    private void touch(double dt) {
        boolean on = state[Console.TOUCH] != 0;
        double x = state[Console.TX], y = state[Console.TY];
        if (on) {
            mode = Mode.TOUCH;
            if (!finger) {
                finger = true;
                dragging = scrolling = false;
                caught = Math.abs(fling) > 40;
                fling = 0;
                startX = x;
                startY = lastY = y;
                since = 0;
            }
            since += dt;
            if (!dragging && !scrolling && Math.hypot(x - startX, y - startY) > SLOP) {
                if (focus.scrollable(startX, startY) && Math.abs(y - startY) > Math.abs(x - startX)) {
                    scrolling = true;
                    lastY = y;
                } else {
                    dragging = true;
                    p[0] = startX;
                    p[1] = startY;
                    press();
                    return;
                }
            }
            if (scrolling) {
                input.scroll(lastY - y, 0);
                if (dt > 0) fling += ((lastY - y) / dt - fling) * 0.35;
                lastY = y;
                return;
            }
            p[0] = x;
            p[1] = y;
        } else if (finger) {
            finger = false;
            wheel = 0;
            if (dragging) wantUp = true;
            else if (!scrolling && !caught && since < HOLD) {
                press();
                wantUp = true;
            }
        } else if (fling != 0) {
            // The list rolls on after a flick
            input.scroll(fling * dt, 0);
            fling *= Math.exp(-3.2 * dt);
            if (Math.abs(fling) < 25 || mode != Mode.TOUCH) fling = 0;
        }
    }

    // ---- text fields open the console's keyboard

    private void text() {
        boolean now = app.textInputActive;
        if (now && (!typing || app.ui.askKeyboard)) {
            String s = Console.keyboard(Lang.t(app.ui.fieldHint), app.ui.fieldText, app.ui.fieldMax);
            held = -1;
            if (s != null) {
                for (int i = 0; i < 40; i++) type('\b');
                for (char c : s.toCharArray()) type(c);
                key(new int[]{1, KeyEvent.VK_ENTER}, 1, 1);
            }
        }
        typing = now;
        app.ui.askKeyboard = false;
    }

    private void type(char c) {
        input.keyTyped(new KeyEvent(source, KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, c));
    }

    // ---- drawing

    /** The pointer or the selection, over everything else. */
    void draw(Graphics2D g, double time) {
        if (app.introShown()) return;
        if (mode == Mode.ITEMS) focus.draw(g, p[0], p[1], time);
        else if (mode == Mode.POINTER && arrow != null) g.drawImage(arrow, (int) Math.round(p[0]) - 2, (int) Math.round(p[1]) - 2, null);
    }
}
