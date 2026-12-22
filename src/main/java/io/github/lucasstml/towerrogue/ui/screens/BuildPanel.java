package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.battle.Battle;
import io.github.lucasstml.towerrogue.battle.BattleCommand;
import io.github.lucasstml.towerrogue.battle.Tower;
import io.github.lucasstml.towerrogue.content.AttackKind;
import io.github.lucasstml.towerrogue.content.OnHitDef;
import io.github.lucasstml.towerrogue.content.Stat;
import io.github.lucasstml.towerrogue.content.StatMod;
import io.github.lucasstml.towerrogue.content.StatSheet;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.run.Blueprint;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lower part of the battle side panel: the blueprint grid (paged when a run owns many) and the
 * details of the selected tower. Hotkeys 1-9 pick the blueprints of the page on display.
 */
final class BuildPanel {
    private static final int COLS = 5, ROWS = 3, CELL = 60, GAP = 5, PAGE = COLS * ROWS;

    private final App app;
    private final BattleScreen screen;
    private final Battle battle;
    private List<String> ids;
    private int page;
    /** Where the first blueprint was drawn, and the one picked last. */
    private double gridX, gridY;
    private String lastPick;

    BuildPanel(App app, BattleScreen screen) {
        this.app = app;
        this.screen = screen;
        this.battle = screen.battle();
        this.ids = battle.blueprintIds();
    }

    void handleKeys(Ui ui) {
        ids = battle.blueprintIds(); // dev tools can add blueprints mid-battle
        for (int i = 0; i < 9 && page * PAGE + i < ids.size(); i++) {
            if (ui.in.keyPressed(KeyEvent.VK_1 + i)) screen.pick(ids.get(page * PAGE + i));
        }
        if (pages() > 1 && ui.in.keyPressed(KeyEvent.VK_0)) page = (page + 1) % pages();
    }

    /** The middle of the blueprint picked last, else of the first one; null before the first frame. */
    double[] spot() {
        if (ids.isEmpty() || gridX == 0) return null;
        int i = Math.max(0, ids.indexOf(lastPick));
        page = i / PAGE;
        i %= PAGE;
        return new double[]{gridX + i % COLS * (CELL + GAP) + CELL / 2.0, gridY + i / COLS * (CELL + GAP) + CELL / 2.0};
    }

    private int pages() {
        return Math.max(1, (ids.size() + PAGE - 1) / PAGE);
    }

    void render(Graphics2D g, Ui ui, double x, double y, double w, double bottom) {
        ids = battle.blueprintIds();
        int pages = pages();
        page = Math.min(page, pages - 1);
        Draw.textLeftMid(g, "Blueprints", x, y + 8, Theme.bold(14), Theme.TEXT_DIM);
        double right = x + w;
        if (pages > 1) {
            if (ui.button(">", right - 24, y - 2, 24, 20, true, Ui.Style.GHOST, Theme.bold(12))) page = (page + 1) % pages;
            Draw.textCentered(g, (page + 1) + "/" + pages, right - 44, y + 8, Theme.bold(12), Theme.TEXT_DIM);
            if (ui.button("<", right - 88, y - 2, 24, 20, true, Ui.Style.GHOST, Theme.bold(12))) page = (page + pages - 1) % pages;
            if (ui.hover(x, y, w, ROWS * (CELL + GAP) + 24) && ui.in.wheel != 0) page = Math.floorMod(page + Integer.signum(ui.in.wheel), pages);
            right -= 96;
        }
        if (battle.freeTowersLeft() > 0) Draw.textRight(g, "Next tower FREE", right, y + 13, Theme.bold(12), Theme.GOOD);
        double gy = y + 22;
        int from = page * PAGE, n = Math.min(PAGE, ids.size() - from);
        for (int i = 0; i < n; i++) cell(g, ui, i, ids.get(from + i), x + i % COLS * (CELL + GAP), gy + i / COLS * (CELL + GAP));
        gridX = x;
        gridY = gy;
        int rows = pages > 1 ? ROWS : (n + COLS - 1) / COLS;
        double py = gy + rows * (CELL + GAP) + 6;
        if (screen.selected() != null) selectedPanel(g, ui, screen.selected(), x, py, w, bottom - py);
        else hints(g, x, py, w, bottom - py);
    }

    private void cell(Graphics2D g, Ui ui, int index, String id, double x, double y) {
        TowerDef def = app.content.tower(id);
        int tier = battle.blueprintTier(id), cost = battle.buildCost(def);
        boolean affordable = battle.mana() >= cost, active = def == screen.placing(), hover = ui.hover(x, y, CELL, CELL);
        Widgets.slot(g, x, y, CELL, CELL, active ? 0xF2C14E : def.rarity().color, hover || active);
        Widgets.towerWindow(g, def, x + 4, y + 4, CELL - 8, CELL - 20, 1, ui.time());
        g.setColor(new Color(12, 8, 18, 170));
        g.fillRect((int) x + 4, (int) y + CELL - 18, CELL - 8, 14);
        String price = String.valueOf(cost);
        double pw = Draw.width(g, price, Theme.bold(12)) + 13;
        Icons.mana(g, x + CELL / 2.0 - pw / 2 + 4, y + CELL - 11, 11);
        Draw.textLeftMid(g, price, x + CELL / 2.0 - pw / 2 + 13, y + CELL - 11, Theme.bold(12), affordable ? Theme.MANA : Theme.BAD);
        if (!affordable) {
            g.setColor(new Color(12, 8, 18, 120));
            g.fillRect((int) x + 4, (int) y + 4, CELL - 8, CELL - 22);
        }
        for (int t = 0; t < tier; t++) Icons.star(g, x + CELL - 10, y + 11 + t * 11, 5, Theme.GOLD);
        int standing = battle.countOf(def);
        if (standing >= battle.maxPerType()) {
            g.setColor(new Color(12, 8, 18, 150));
            g.fillRect((int) x + 4, (int) y + 4, CELL - 8, CELL - 22);
        }
        if (standing > 0) {
            Draw.textRight(g, standing + "/" + battle.maxPerType(), x + CELL - 5, y + CELL - 26, Theme.bold(11),
                    standing >= battle.maxPerType() ? Theme.BAD : Theme.TEXT);
        }
        if (index < 9) Widgets.keycap(g, String.valueOf(index + 1), x + 1, y + 1);
        if (hover) Widgets.towerTooltip(ui, app, def, tier);
        if (ui.clicked(x, y, CELL, CELL)) {
            lastPick = id;
            screen.pick(id);
        }
    }

    private static void hints(Graphics2D g, double x, double y, double w, double h) {
        if (h < 60) return;
        Draw.fillRound(g, x, y, w, h, 10, new Color(0x1A1420));
        String[] lines = {
                "Click the left stick for the blueprints, pick one, then a tile. Hold ZL to keep building, B cancels.",
                "ZL goes from tower to tower: upgrade (Y), specialize, sell or change its target (right stick click).",
                "Glowing rune tiles empower towers. Selling is free before the first wave."
        };
        double ly = y + 22;
        for (String s : lines) ly += Widgets.text(g, s, x + 12, ly, w - 24, Theme.font(13), Theme.TEXT_DIM, 17, y + h - 8) + 8;
    }

    // ================================================================== selected tower

    private void selectedPanel(Graphics2D g, Ui ui, Tower t, double x, double y, double w, double h) {
        Draw.fillRound(g, x, y, w, h, 10, new Color(0x1A1420));
        Draw.strokeRound(g, x, y, w, h, 10, Theme.BORDER, 1);
        Widgets.slot(g, x + 8, y + 8, 48, 48, t.def.rarity().color, false);
        Widgets.towerWindow(g, t.def, x + 12, y + 12, 40, 40, 1, ui.time());
        String name = t.def.name() + Blueprint.tierName(battle.blueprintTier(t.def.id()));
        Draw.text(g, Draw.ellipsize(g, name, Theme.bold(16), w - 76), x + 64, y + 26, Theme.bold(16), Theme.TEXT);
        String sub = "Level " + t.level() + (t.branch() != null ? " · " + t.branch().name() : "") + (t.onRune ? " · Rune" : "");
        Draw.text(g, Draw.ellipsize(g, sub, Theme.font(13), w - 76), x + 64, y + 46, Theme.font(13), t.branch() != null ? Theme.BOSS : Theme.TEXT_DIM);

        double btnY = y + h - 80, ly = y + 72;
        for (String l : describe(t)) {
            if (ly > btnY - 4) break;
            Draw.text(g, Draw.ellipsize(g, l, Theme.font(13), w - 24), x + 12, ly, Theme.font(13), Theme.TEXT_DIM);
            ly += 17;
        }
        upgradeRow(g, ui, t, x + 8, btnY, w - 16);
        double rowY = btnY + 40, half = (w - 24) / 2;
        if (t.def.kind() != AttackKind.SUPPORT && t.def.kind() != AttackKind.GENERATOR) {
            if (ui.button(t.targetMode().label + "  [RS]", x + 8, rowY, half, 32, true, Ui.Style.GHOST, Theme.bold(12))) screen.cycleTarget();
            if (ui.hover(x + 8, rowY, half, 32)) ui.tooltip("Target: " + t.targetMode().label, List.of("Which enemy this tower shoots first. Click to change."));
        }
        if (ui.button("Sell +" + battle.sellValue(t), x + 16 + half, rowY, half, 32, true, Ui.Style.DANGER, Theme.bold(12))) screen.sellSelected();
    }

    private void upgradeRow(Graphics2D g, Ui ui, Tower t, double x, double y, double w) {
        if (!t.isMaxLevel()) {
            int cost = battle.upgradeCost(t);
            if (ui.button("Upgrade to Lv " + (t.level() + 1) + "   " + cost + " mana  [Y]", x, y, w, 34, battle.mana() >= cost, Ui.Style.PRIMARY, Theme.bold(13))) {
                screen.upgradeSelected();
                return; // the tower just levelled up, so the tooltip below would describe the wrong level
            }
            if (ui.hover(x, y, w, 34)) {
                List<String> mods = new ArrayList<>();
                for (StatMod m : t.def.upgrades().get(t.level() - 1).mods()) mods.add(m.describe());
                ui.tooltip("Level " + (t.level() + 1), mods);
            }
            return;
        }
        if (t.branch() != null || t.def.branches().isEmpty()) {
            Draw.textCentered(g, t.branch() != null ? "Fully specialized" : "Max level", x + w / 2, y + 17, Theme.bold(13), Theme.TEXT_FAINT);
            return;
        }
        int n = t.def.branches().size();
        double bw = (w - 8 * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            TowerDef.Branch b = t.def.branches().get(i);
            int cost = battle.branchCost(t, i);
            double bx = x + i * (bw + 8);
            String label = Draw.ellipsize(g, b.name(), Theme.bold(12), bw - 40) + " " + cost;
            if (ui.button(label, bx, y, bw, 34, battle.mana() >= cost, Ui.Style.NORMAL, Theme.bold(12))) screen.specialize(i);
            if (ui.hover(bx, y, bw, 34)) ui.tooltip(b.name(), Theme.BOSS, List.of("Specialization (choose one) · " + cost + " mana", b.description()));
        }
    }

    private static List<String> describe(Tower t) {
        StatSheet s = t.stats();
        List<String> lines = new ArrayList<>();
        if (t.def.kind() == AttackKind.SUPPORT || t.providesAura()) {
            lines.add("Aura +" + Math.round(s.get(Stat.SUPPORT_DAMAGE) * 100) + "% dmg, +" + Math.round(s.get(Stat.SUPPORT_SPEED) * 100) + "% speed");
        }
        if (t.def.kind() == AttackKind.GENERATOR) {
            lines.add("+" + Math.round(s.get(Stat.INCOME)) + " mana / " + Widgets.fmt(t.effectiveCooldown()) + "s (waves only)");
        } else if (t.def.kind() != AttackKind.SUPPORT) {
            String aura = t.auraDamage() > 0 ? "  (+" + Math.round(t.auraDamage() * 100) + "% aura)" : "";
            lines.add("Damage " + Widgets.fmt(t.effectiveDamage()) + aura + "  ·  " + Math.round(t.estimatedDps()) + " DPS");
            lines.add(String.format(Locale.ROOT, "%.2f attacks/s  ·  Range %s", 1 / t.effectiveCooldown(), Widgets.fmt(t.range())));
        }
        for (OnHitDef o : t.onHit()) lines.add(o.describe());
        if (t.souls() > 0) lines.add("Souls collected: " + t.souls());
        lines.add("Kills " + t.kills() + "  ·  Dealt " + Math.round(t.damageDealt()));
        return lines;
    }
}
