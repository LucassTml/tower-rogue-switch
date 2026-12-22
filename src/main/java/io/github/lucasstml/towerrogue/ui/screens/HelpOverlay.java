package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;

/** "How to play" overlay, toggled with H from anywhere. */
public final class HelpOverlay {
    private boolean open;

    /** Sprite or icon, title, text. */
    private static final String[][] STEPS = {
            {"towers/archer", "Build towers", "Pick a tower on the right, then a free tile near the road. Towers cost mana, the blue drop."},
            {"ui/flag", "Start the wave", "Press X. Enemies walk the road to your castle and towers shoot on their own. Kills and cleared waves give mana."},
            {"ui/star", "Upgrade", "Select a tower, then press Y. At level 3 you choose one of two specializations."},
            {"ui/bolt", "Use your powers", "Press an arrow button. Some need a spot on the map. They recharge while a wave is running."},
            {"ui/chest", "Choose your path", "After a battle, take a reward and pick the next stop on the map. Each act ends with a boss, and some bosses come back as another one."},
            {"ui/heart", "Lose, learn, return", "HP lost in one battle stays lost in the next. At 0 the run is over, but Essence and achievements stay and unlock heroes, towers and items."},
    };
    private static final String[] TIPS = {
            "Flying enemies skip the road. Keep some towers that say \"Can hit flying enemies\".",
            "Towers of the same kind make each other stronger. See the labels below the map.",
            "Glowing rune tiles make the tower on them stronger.",
            "Selling a tower is free before the first wave.",
            "Move onto anything, or rest a finger on it, to see what it does.",
    };
    private static final String[][] KEYS = {
            {"Left stick", "Select items"}, {"Right stick", "Move the pointer"}, {"A / B", "Confirm / cancel"}, {"X", "Start the next wave"},
            {"Arrows", "Powers"}, {"Y", "Upgrade the tower"}, {"L / R", "Pause / speed. Menus: tabs"}, {"ZL", "Next tower. Hold: keep building"},
            {"Left stick click", "Tower shop and back"}, {"Right stick click", "Change the tower's target"}, {"+ / -", "Menu / this help"},
    };

    public void toggle() {
        open = !open;
    }

    public boolean isOpen() {
        return open;
    }

    public void render(Graphics2D g, Ui ui, boolean closeKey) {
        g.setColor(new Color(5, 6, 10, 200));
        g.fillRect(0, 0, 1280, 720);
        double x = 80, y = 22, w = 1120, h = 676;
        Draw.panel(g, x, y, w, h);
        Draw.shadowText(g, "How to play", 640, y + 36, Theme.title(30), Theme.GOLD);
        Draw.textCentered(g, "Stop the enemies before they reach your castle.", 640, y + 68, Theme.font(16), Theme.TEXT);

        double ty = y + 92, left = 640, step = 84;
        for (int i = 0; i < STEPS.length; i++, ty += step) {
            String[] s = STEPS[i];
            Draw.fillRound(g, x + 24, ty, left, step - 8, 8, new Color(0, 0, 0, 70));
            Pix.sprite(g, s[0], s[0].startsWith("towers/") ? 32 : 0, x + 62, ty + 38, 48, ui.time(), false, false);
            Draw.text(g, (i + 1) + ". ", x + 100, ty + 24, Theme.bold(17), Theme.GOLD);
            Draw.text(g, s[1], x + 122, ty + 24, Theme.bold(17), Theme.GOLD);
            Draw.paragraph(g, s[2], x + 100, ty + 44, left - 96, Theme.font(14), Theme.TEXT_DIM, 17);
        }

        double rx = x + left + 44, rw = w - left - 68, ry = y + 110;
        Draw.text(g, "Good to know", rx, ry, Theme.bold(17), Theme.GOLD);
        ry += 22;
        for (String tip : TIPS) {
            Draw.fillRound(g, rx, ry - 9, 6, 6, 0, Theme.GOLD);
            ry += Draw.paragraph(g, tip, rx + 16, ry, rw - 16, Theme.font(14), Theme.TEXT_DIM, 17) + 7;
        }
        ry += 14;
        Draw.text(g, "Controls", rx, ry, Theme.bold(17), Theme.GOLD);
        ry += 22;
        for (String[] k : KEYS) {
            Draw.text(g, k[0], rx, ry, Theme.bold(14), Theme.TEXT);
            Draw.text(g, k[1], rx + 130, ry, Theme.font(14), Theme.TEXT_DIM);
            ry += 20;
        }
        if (ui.button("Close  [-]", 640 - 90, y + h - 52, 180, 40, true, Ui.Style.PRIMARY) || closeKey) {
            open = false;
        }
    }
}
