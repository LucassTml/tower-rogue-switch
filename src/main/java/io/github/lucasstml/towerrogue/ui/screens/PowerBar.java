package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/** The hero's powers during a battle: icon, cooldown sweep, cost and hotkeys Q W E R. */
final class PowerBar {
    static final int HEIGHT = 58;
    private static final int[] KEYS = {KeyEvent.VK_Q, KeyEvent.VK_W, KeyEvent.VK_E, KeyEvent.VK_R};
    private static final int SIZE = 56;

    private final Battle battle;
    private final int slots;
    private final double[] longest;
    private final double[] ready;

    PowerBar(Battle battle, int slots) {
        this.battle = battle;
        this.slots = Math.min(KEYS.length, Math.max(slots, battle.powers().size()));
        this.longest = new double[battle.powers().size()];
        this.ready = new double[battle.powers().size()];
    }

    /** Slot whose hotkey was pressed this frame, or -1. */
    int pressed(Ui ui) {
        for (int i = 0; i < Math.min(KEYS.length, battle.powers().size()); i++) if (ui.in.keyPressed(KEYS[i])) return i;
        return -1;
    }

    /** @return the slot clicked this frame, or -1 */
    int render(Graphics2D g, Ui ui, double x, double y, double w, int aiming, double frameDt) {
        int hit = -1, n = Math.max(1, slots);
        double gap = Math.min(22, (w - n * SIZE) / Math.max(1, n - 1));
        double x0 = x + (w - n * SIZE - (n - 1) * gap) / 2;
        for (int i = 0; i < n; i++) {
            double sx = x0 + i * (SIZE + gap);
            if (i >= battle.powers().size()) {
                Widgets.slot(g, sx, y, SIZE, SIZE, 0x2A2430, false);
                Widgets.arrowKey(g, i, sx + SIZE / 2.0 - 9, y + SIZE / 2.0 - 9);
                if (ui.hover(sx, y, SIZE, SIZE)) ui.tooltip("Empty power slot", List.of("Powers come from elites, bosses, merchants and events."));
                continue;
            }
            if (slot(g, ui, i, sx, y, aiming == i, frameDt)) hit = i;
        }
        return hit;
    }

    private boolean slot(Graphics2D g, Ui ui, int i, double x, double y, boolean aiming, double frameDt) {
        PowerDef p = battle.powers().get(i);
        double cd = battle.powerCooldown(i);
        boolean cheap = battle.mana() >= p.manaCost(), hover = ui.hover(x, y, SIZE, SIZE);
        if (cd > longest[i]) longest[i] = cd;
        if (cd > 0) ready[i] = 0.5;
        else ready[i] = Math.max(0, ready[i] - frameDt);
        Widgets.slot(g, x, y, SIZE, SIZE, aiming ? 0xF2C14E : p.rarity().color, hover || aiming);
        Widgets.powerIcon(g, p, x + SIZE / 2.0, y + SIZE / 2.0, 48, ui.time());
        if (cd > 0) {
            double f = cd / Math.max(0.1, longest[i]);
            var clip = g.getClip();
            g.clipRect((int) x + 4, (int) y + 4, SIZE - 8, SIZE - 8);
            g.setColor(new Color(12, 8, 18, 185));
            g.fillArc((int) x - 20, (int) y - 20, SIZE + 40, SIZE + 40, 90, (int) Math.round(360 * f));
            g.setClip(clip);
            Draw.shadowText(g, String.valueOf((int) Math.ceil(cd)), x + SIZE / 2.0, y + SIZE / 2.0, Theme.bold(20), Theme.TEXT);
        } else if (!cheap) {
            g.setColor(new Color(12, 8, 18, 150));
            g.fillRect((int) x + 4, (int) y + 4, SIZE - 8, SIZE - 8);
        } else if (ready[i] > 0) {
            g.setColor(new Color(255, 255, 255, (int) (360 * ready[i])));
            g.fillRect((int) x + 4, (int) y + 4, SIZE - 8, SIZE - 8);
        }
        Widgets.arrowKey(g, i, x + 1, y + 1);
        if (p.manaCost() > 0) {
            g.setColor(new Color(12, 8, 18, 200));
            int cw = (int) Draw.width(g, String.valueOf(p.manaCost()), Theme.bold(11)) + 18;
            g.fillRect((int) x + SIZE - cw - 3, (int) y + SIZE - 17, cw, 14);
            Icons.mana(g, x + SIZE - cw + 4, y + SIZE - 10, 10);
            Draw.textRight(g, String.valueOf(p.manaCost()), x + SIZE - 5, y + SIZE - 6, Theme.bold(11), cheap ? Theme.MANA : Theme.BAD);
        }
        if (hover) {
            List<String> lines = new ArrayList<>(Widgets.powerLines(p));
            if (p.targeted()) lines.add("Cast it, then pick a spot on the board.");
            ui.tooltip(p.name(), Theme.rgb(p.rarity().color), lines);
        }
        return ui.clicked(x, y, SIZE, SIZE);
    }
}
