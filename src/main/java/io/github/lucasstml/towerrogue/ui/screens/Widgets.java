package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.content.AttackKind;
import io.github.lucasstml.towerrogue.content.CharacterDef;
import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.content.OmenDef;
import io.github.lucasstml.towerrogue.content.OnHitDef;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.Rarity;
import io.github.lucasstml.towerrogue.content.RelicDef;
import io.github.lucasstml.towerrogue.content.RelicSetDef;
import io.github.lucasstml.towerrogue.content.Stat;
import io.github.lucasstml.towerrogue.content.StatMod;
import io.github.lucasstml.towerrogue.content.StatSheet;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.meta.TowerMastery;
import io.github.lucasstml.towerrogue.run.Blueprint;
import io.github.lucasstml.towerrogue.run.RunState;
import io.github.lucasstml.towerrogue.ui.App;
import io.github.lucasstml.towerrogue.ui.Art;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Icons;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;
import io.github.lucasstml.towerrogue.ui.pixel.PixelBuffer;
import io.github.lucasstml.towerrogue.ui.pixel.Sprites;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Widgets shared by several screens: the run HUD, cards, badges and tooltips. */
final class Widgets {
    static final int INK = 0x1B1018;
    private static BufferedImage backdrop;

    private Widgets() {
    }

    // ================================================================== backgrounds

    /** Dark full-screen gradient, dithered once and then reused: painting gradients every frame is slow. */
    static void backdrop(Graphics2D g) {
        g.drawImage(backdrop(), 0, 0, null);
    }

    /** Made once, ahead of time (ui/ArtLoader). */
    static synchronized BufferedImage backdrop() {
        if (backdrop == null) {
            BufferedImage made = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 720; y++) {
                for (int x = 0; x < 1280; x++) {
                    double t = y / 720.0 * 14 + ((x / 2 + y / 2) % 2 == 0 ? 0.25 : -0.25);
                    made.setRGB(x, y, PixelBuffer.mix(0x1D1722, 0x0E0B12, (int) (Math.max(0, Math.floor(t)) / 14 * 256)));
                }
            }
            backdrop = made;
        }
        return backdrop;
    }

    static void background(Graphics2D g, double time, Color accent) {
        backdrop(g);
        for (int i = 0; i < 40; i++) {
            double sx = (i * 137.5) % 1280 + Math.sin(time * 0.6 + i) * 12;
            double sy = 720 - ((time * (8 + i % 7 * 3) + i * 53) % 760);
            int r = 2 + i % 3 * 2;
            g.setColor(Theme.alpha(accent, 0.12 + (i % 4) * 0.05));
            g.fillRect((int) sx / 2 * 2, (int) sy / 2 * 2, r, r);
        }
    }

    // ================================================================== pixel primitives

    static void rect(Graphics2D g, double x, double y, double w, double h, int rgb) {
        g.setColor(Theme.rgb(rgb));
        g.fillRect((int) x, (int) y, (int) w, (int) h);
    }

    /** Inset square with a coloured rim: inventory slots, badges, portraits. */
    static void slot(Graphics2D g, double x, double y, double w, double h, int rim, boolean hot) {
        int d = w < 30 ? 1 : 2;
        rect(g, x + d, y, w - 2 * d, h, INK);
        rect(g, x, y + d, w, h - 2 * d, INK);
        g.setColor(Theme.shade(Theme.rgb(rim), hot ? 1.3 : 0.8));
        g.fillRect((int) x + d, (int) y + d, (int) w - 2 * d, (int) h - 2 * d);
        rect(g, x + 2 * d, y + 2 * d, w - 4 * d, h - 4 * d, hot ? 0x3A2E3E : 0x221A26);
        rect(g, x + 2 * d, y + 2 * d, w - 4 * d, d, 0x140E18);
    }

    /** Small label with the hotkey of a widget. */
    /** The console's arrow buttons with one of them lit: left, up, right, down. */
    static void arrowKey(Graphics2D g, int i, double x, double y) {
        rect(g, x, y, 18, 18, INK);
        rect(g, x + 7, y + 2, 4, 14, 0x8C7C8C);
        rect(g, x + 2, y + 7, 14, 4, 0x8C7C8C);
        rect(g, i == 0 ? x + 2 : i == 2 ? x + 11 : x + 7, i == 1 ? y + 2 : i == 3 ? y + 11 : y + 7, i % 2 == 0 ? 5 : 4, i % 2 == 0 ? 4 : 5, 0xF2BF4C);
    }

    static void keycap(Graphics2D g, String key, double x, double y) {
        int w = (int) Math.max(14, Draw.width(g, key, Theme.bold(11)) + 7);
        rect(g, x, y, w, 15, INK);
        rect(g, x + 1, y + 1, w - 2, 12, 0x6A5C6C);
        rect(g, x + 1, y + 1, w - 2, 10, 0x8C7C8C);
        Draw.textCentered(g, key, x + w / 2.0, y + 7, Theme.bold(11), new Color(INK));
    }

    // ================================================================== run HUD

    /** Top bar used on every run screen. */
    static void runHud(Graphics2D g, Ui ui, App app, String center) {
        RunState r = app.run().state();
        topBar(g, ui, app, r.hp, r.maxHp, 0, center, Theme.TEXT);
    }

    /** Hero, HP, gold, act with its omen, a title and the relics. */
    static void topBar(Graphics2D g, Ui ui, App app, int hp, int maxHp, int shield, String title, Color titleColor) {
        topBar(g, ui, app, app.run().state(), hp, maxHp, shield, title, titleColor);
    }

    /** The same for another state than the current one: a gamble in progress must not show its result up here. */
    static void topBar(Graphics2D g, Ui ui, App app, RunState r, int hp, int maxHp, int shield, String title, Color titleColor) {
        for (int i = 0; i < 11; i++) rect(g, 0, i * 4, 1280, 4, PixelBuffer.mix(0x2C2430, 0x1E1822, i * 25));
        rect(g, 0, 42, 1280, 2, INK);
        rect(g, 0, 0, 1280, 2, 0x43384A);

        CharacterDef hero = app.content.character(r.character);
        slot(g, 4, 3, 38, 38, hero.color(), ui.hover(4, 3, 38, 38));
        heroFace(g, hero, 23, 22, 34, ui.time());
        if (ui.hover(4, 3, 38, 38)) {
            List<String> lines = new ArrayList<>();
            if (!hero.title().isEmpty()) lines.add(hero.title());
            lines.add(hero.description());
            if (r.difficulty > 0) lines.add("Difficulty: " + DifficultyBar.name(app, r.difficulty));
            ui.tooltip(hero.name(), Theme.rgb(hero.color()), lines);
        }
        double x = 60;
        Icons.heart(g, x, 22, 22, Theme.HP);
        String hpText = hp + "/" + maxHp;
        Draw.textLeftMid(g, hpText, x + 16, 22, Theme.bold(17), hp <= maxHp * 0.3 ? Theme.HP : Theme.TEXT);
        double hw = Draw.width(g, hpText, Theme.bold(17));
        if (ui.hover(x - 12, 4, hw + 30, 36)) ui.tooltip("Health", List.of("Enemies reaching your base remove HP.", "At 0 HP the run ends."));
        x += hw + 38;
        if (shield > 0) {
            Icons.sprite(g, "shield", x, 22, 20);
            String charges = String.valueOf(shield);
            Draw.textLeftMid(g, charges, x + 14, 22, Theme.bold(17), Theme.MANA);
            double cw = Draw.width(g, charges, Theme.bold(17));
            if (ui.hover(x - 12, 4, cw + 28, 36)) ui.tooltip("Base shield", Theme.MANA, List.of("Each charge stops one enemy that reaches your base.", "Bosses walk right through it."));
            x += cw + 34;
        }
        Icons.coin(g, x, 22, 20);
        String gold = String.valueOf(r.gold);
        Draw.textLeftMid(g, gold, x + 15, 22, Theme.bold(17), Theme.GOLD);
        double gw = Draw.width(g, gold, Theme.bold(17));
        if (ui.hover(x - 12, 4, gw + 30, 36)) ui.tooltip("Gold", List.of("Spent at merchants. Earned from battles and events."));
        x += gw + 34;

        double titleW = title == null ? 0 : Draw.width(g, title, Theme.title(20));
        double limit = title == null ? 700 : 640 - titleW / 2 - 16, relicsLeft = title == null ? 720 : 640 + titleW / 2 + 16;
        OmenDef omen = r.omen == null ? null : app.content.omen(r.omen);
        String act = "Act " + r.act + " · " + app.run().biome().name() + (r.difficulty > 0 ? "  ·  " + DifficultyBar.name(app, r.difficulty) : "");
        double room = limit - x - (omen == null ? 0 : 40);
        if (room > 40) {
            String shown = Draw.ellipsize(g, act, Theme.bold(14), room);
            Draw.textLeftMid(g, shown, x, 22, Theme.bold(14), Theme.TEXT_DIM);
            x += Draw.width(g, shown, Theme.bold(14)) + 10;
        }
        if (omen != null) omenBadge(g, ui, omen, x, 8);
        if (title != null) Draw.shadowText(g, title, 640, 22, Theme.title(20), titleColor);
        relicRow(g, ui, app, r.relics, Math.max(relicsLeft, 740), 1272);
    }

    /** Owned relics, newest at the right; they squeeze together and finally collapse into "+n". */
    private static void relicRow(Graphics2D g, Ui ui, App app, List<String> relics, double left, double right) {
        int n = relics.size();
        if (n == 0) return;
        double room = right - left, pitch = Math.max(30, Math.min(34, room / n));
        int fit = (int) (room / pitch), hidden = n > fit ? n - fit + 1 : 0;
        for (int i = hidden; i < n; i++) {
            relicBadge(g, ui, app, app.content.relic(relics.get(i)), right - (n - i - 0.5) * pitch, 22, 28);
        }
        if (hidden > 0) {
            double cx = right - (n - hidden + 0.5) * pitch;
            slot(g, cx - 15, 8, 30, 28, 0x8C7C8C, ui.hover(cx - 15, 8, 30, 28));
            Draw.textCentered(g, "+" + hidden, cx, 22, Theme.bold(12), Theme.TEXT);
            if (ui.hover(cx - 15, 8, 30, 28)) {
                List<String> names = new ArrayList<>();
                for (int i = 0; i < hidden; i++) names.add(app.content.relic(relics.get(i)).name());
                ui.tooltip(hidden + " more relics", List.of(String.join(", ", names)));
            }
        }
    }

    static void omenBadge(Graphics2D g, Ui ui, OmenDef o, double x, double y) {
        boolean hover = ui.hover(x, y, 28, 28);
        slot(g, x, y, 28, 28, o.color(), hover);
        if (!Sprites.icon(g, "omens/" + o.id(), x + 14, y + 14, 24, 0) && !Sprites.icon(g, "ui/omen" + (o.curse() ? "_curse" : "_boon"), x + 14, y + 14, 24, 0)) {
            if (o.curse()) Icons.skull(g, x + 14, y + 14, 18, Theme.rgb(o.color()));
            else Icons.star(g, x + 14, y + 14, 9, Theme.rgb(o.color()));
        }
        if (hover) ui.tooltip(o.name(), Theme.rgb(o.color()), List.of(o.curse() ? "Cannot be lifted: an omen over this act" : "+ A blessing over this act", o.description()));
    }

    /** Hero head fitted into a box; a letter stands in while the sprite is missing. */
    static void heroFace(Graphics2D g, CharacterDef c, double cx, double cy, double box, double time) {
        Strip s = Strip.load("heroes/" + c.id(), 32);
        if (s != null) Art.draw(g, s, s.frameAt(time, 4), cx, cy, Art.fit(box, 32), false);
        else Draw.textCentered(g, c.name().substring(0, 1), cx, cy, Theme.title((int) (box * 0.6)), Theme.rgb(c.color()));
    }

    // ================================================================== relics and powers

    static void relicBadge(Graphics2D g, Ui ui, RelicDef d, double cx, double cy, double size) {
        relicBadge(g, ui, null, d, cx, cy, size);
    }

    static void relicBadge(Graphics2D g, Ui ui, App app, RelicDef d, double cx, double cy, double size) {
        double x = Math.round(cx - size / 2), y = Math.round(cy - size / 2);
        boolean hover = ui.hover(x, y, size, size);
        slot(g, x, y, size, size, d.rarity().color, hover);
        relicIcon(g, d, x + size / 2, y + size / 2, size - 4);
        if (hover) relicTooltip(ui, app, d);
    }

    static void relicIcon(Graphics2D g, RelicDef d, double cx, double cy, double box) {
        Strip s = Strip.load("relics/" + d.id(), 24);
        if (s != null) Art.draw(g, s, 0, cx, cy, Art.fit(box, 24), false);
        else Draw.textCentered(g, d.glyph(), cx, cy, Theme.title((int) (box * 0.6)), Theme.shade(Theme.rgb(d.color()), 1.2));
    }

    static void powerIcon(Graphics2D g, PowerDef p, double cx, double cy, double box, double time) {
        Strip s = Strip.load("powers/" + p.id(), 24);
        if (s != null) Art.draw(g, s, s.frameAt(time, 4), cx, cy, Art.fit(box, 24), false);
        else Icons.star(g, cx, cy, box * 0.36, Theme.rgb(p.color()));
    }

    static void relicTooltip(Ui ui, RelicDef d) {
        relicTooltip(ui, null, d);
    }

    /** With an app, also shows how far the sets of this relic are in the current run. */
    static void relicTooltip(Ui ui, App app, RelicDef d) {
        List<String> lines = new ArrayList<>();
        lines.add(d.rarity().label + " relic");
        lines.add(d.description());
        if (app != null) lines.addAll(setLines(app, d.id(), true));
        ui.tooltip(d.name(), Theme.rgb(d.rarity().color), lines);
    }

    /** "2/3 of Winter Court" for every set that contains the relic. */
    static List<String> setLines(App app, String relicId, boolean details) {
        List<String> out = new ArrayList<>();
        List<String> have = app.run() == null ? List.of() : app.run().state().relics;
        for (RelicSetDef s : app.content.sets()) {
            if (!s.relics().contains(relicId)) continue;
            int n = s.owned(have);
            if (details) out.add("");
            out.add((n >= s.need() ? "+ " : "") + Math.min(n, s.need()) + "/" + s.need() + " of " + s.name());
            if (details) out.add(s.description());
        }
        return out;
    }

    static List<String> powerLines(PowerDef p) {
        List<String> lines = new ArrayList<>();
        lines.add(p.rarity().label + " power");
        lines.add(p.description());
        lines.add(fmt(p.cooldown()) + "s cooldown, recharges only during waves" + (p.manaCost() > 0 ? "  ·  " + p.manaCost() + " mana" : "")
                + (p.targeted() ? "  ·  radius " + fmt(p.radius()) : ""));
        return lines;
    }

    static void powerTooltip(Ui ui, PowerDef p) {
        ui.tooltip(p.name(), Theme.rgb(p.rarity().color), powerLines(p));
    }

    /** Square power icon with a tooltip. */
    static void powerBadge(Graphics2D g, Ui ui, PowerDef p, double cx, double cy, double size) {
        double x = Math.round(cx - size / 2), y = Math.round(cy - size / 2);
        boolean hover = ui.hover(x, y, size, size);
        slot(g, x, y, size, size, p.rarity().color, hover);
        powerIcon(g, p, x + size / 2, y + size / 2, size - 4, ui.time());
        if (hover) powerTooltip(ui, p);
    }

    // ================================================================== cards

    private static boolean grand(Rarity r) {
        return r == Rarity.EPIC || r == Rarity.LEGENDARY || r == Rarity.BOSS;
    }

    /** Card body. Epic cards glow, legendary and boss cards also shine and sparkle. */
    private static void cardFrame(Graphics2D g, double x, double y, double w, double h, Rarity r, boolean hover, boolean dim, double time) {
        Color rc = Theme.rgb(r.color);
        if (!dim && grand(r)) {
            double pulse = 0.5 + 0.5 * Math.sin(time * 3);
            for (int i = 3; i >= 1; i--) Draw.fillRound(g, x - i * 4, y - i * 4, w + i * 8, h + i * 8, 14, Theme.alpha(rc, 0.05 + 0.06 * pulse));
        }
        Draw.panel(g, x, y, w, h, hover ? Theme.PANEL_LIGHT : Theme.PANEL, dim ? Theme.BORDER : rc);
    }

    /** Window at the top of a card showing the item on a stage tinted by rarity. */
    private static void stage(Graphics2D g, double x, double y, double w, double h, Rarity r, double time, boolean dim) {
        slot(g, x, y, w, h, dim ? 0x4A4050 : r.color, false);
        var clip = g.getClip();
        g.clipRect((int) x + 4, (int) y + 4, (int) w - 8, (int) h - 8);
        double cx = x + w / 2, cy = y + h / 2;
        Color rc = Theme.rgb(r.color);
        if (!dim && grand(r)) {
            g.setColor(Theme.alpha(rc, r == Rarity.EPIC ? 0.12 : 0.2));
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4 + time * 0.4;
                g.fillPolygon(new int[]{(int) cx, (int) (cx + Math.cos(a) * 300), (int) (cx + Math.cos(a + 0.35) * 300)},
                        new int[]{(int) cy, (int) (cy + Math.sin(a) * 300), (int) (cy + Math.sin(a + 0.35) * 300)}, 3);
            }
        }
        for (int i = 0; i < 3; i++) {
            int rw = (int) (w * (0.42 - i * 0.1)), rh = 14 - i * 4;
            g.setColor(Theme.alpha(rc, 0.12));
            g.fillRect((int) cx - rw, (int) (y + h) - 16 - rh / 2, rw * 2, rh);
        }
        if (!dim && (r == Rarity.LEGENDARY || r == Rarity.BOSS)) {
            for (int i = 0; i < 12; i++) {
                double t = (time * 0.5 + i * 0.083) % 1;
                int px = (int) (x + 8 + (i * 61) % (w - 16)) / 2 * 2, py = (int) (y + h - 8 - t * (h - 10)) / 2 * 2;
                g.setColor(Theme.alpha(0xFFF0A0, Math.sin(Math.PI * t)));
                g.fillRect(px, py, i % 3 == 0 ? 4 : 2, i % 3 == 0 ? 4 : 2);
            }
        }
        g.setClip(clip);
    }

    private static void ribbon(Graphics2D g, String text, double cx, double cy, Color c) {
        double bw = Math.ceil((Draw.width(g, text, Theme.bold(12)) + 18) / 2) * 2;
        int x = (int) (cx - bw / 2), y = (int) cy - 10;
        rect(g, x, y, bw, 20, INK);
        g.setColor(c);
        g.fillRect(x + 2, y + 2, (int) bw - 4, 16);
        g.setColor(Theme.shade(c, 1.4));
        g.fillRect(x + 2, y + 2, (int) bw - 4, 2);
        Draw.textCentered(g, text, cx, cy, Theme.bold(12), new Color(INK));
    }

    private static void dimmed(Graphics2D g, double x, double y, double w, double h) {
        Draw.fillRound(g, x, y, w, h, 14, new Color(14, 10, 16, 165));
    }

    /** Title that shrinks before it gets cut. */
    static void fitted(Graphics2D g, String s, double cx, double cy, double w, int size, Color c) {
        int k = size;
        while (k > 11 && Draw.width(g, s, Theme.bold(k)) > w) k--;
        Font f = Theme.bold(k);
        Draw.textCentered(g, Draw.ellipsize(g, s, f, w), cx, cy, f, c);
    }

    /** Wrapped text limited to the space above {@code bottom}; returns the height used. */
    static double text(Graphics2D g, String s, double x, double y, double w, Font f, Color c, double lineH, double bottom) {
        List<String> lines = Draw.wrap(g, s, f, w);
        int n = 0;
        for (String l : lines) {
            double ly = y + n * lineH;
            if (ly > bottom) break;
            boolean cut = n < lines.size() - 1 && ly + lineH > bottom;
            Draw.text(g, cut ? Draw.ellipsize(g, l + " ...", f, w) : l, x, ly, f, c);
            n++;
        }
        return n * lineH;
    }

    /** Card for an active power, same footprint as {@link #relicCard}. Returns true when hovered. */
    static boolean powerCard(Graphics2D g, Ui ui, PowerDef d, String badge, double x, double y, double w, double h, boolean dim) {
        boolean hover = !dim && ui.hover(x, y, w, h);
        y += hover ? -6 : 0;
        Color rc = Theme.rgb(d.rarity().color);
        cardFrame(g, x, y, w, h, d.rarity(), hover, dim, ui.time());
        double sh = h >= 260 ? 112 : 84;
        stage(g, x + 10, y + 12, w - 20, sh, d.rarity(), ui.time(), dim);
        powerIcon(g, d, x + w / 2, y + 12 + sh / 2, sh - 10, ui.time());
        ribbon(g, badge != null ? badge : "POWER", x + w / 2, y + 10, rc);
        double ty = y + sh + 28;
        fitted(g, d.name(), x + w / 2, ty, w - 20, 17, Theme.TEXT);
        Draw.textCentered(g, d.rarity().label + "  ·  " + fmt(d.cooldown()) + "s", x + w / 2, ty + 18, Theme.font(12), rc);
        text(g, d.description(), x + 17, ty + 40, w - 34, Theme.font(13), Theme.TEXT_DIM, 16, y + h - 17);
        if (dim) dimmed(g, x, y, w, h);
        if (hover) powerTooltip(ui, d);
        return hover;
    }

    static boolean relicCard(Graphics2D g, Ui ui, RelicDef d, String badge, double x, double y, double w, double h, boolean dim) {
        return relicCard(g, ui, null, d, badge, x, y, w, h, dim);
    }

    static boolean relicCard(Graphics2D g, Ui ui, App app, RelicDef d, String badge, double x, double y, double w, double h, boolean dim) {
        boolean hover = !dim && ui.hover(x, y, w, h);
        y += hover ? -6 : 0;
        Color rc = Theme.rgb(d.rarity().color);
        cardFrame(g, x, y, w, h, d.rarity(), hover, dim, ui.time());
        double sh = h >= 260 ? 112 : 84;
        stage(g, x + 10, y + 12, w - 20, sh, d.rarity(), ui.time(), dim);
        relicIcon(g, d, x + w / 2, y + 12 + sh / 2, sh - 10);
        if (badge != null) ribbon(g, badge, x + w / 2, y + 10, rc);
        double ty = y + sh + 28, bottom = y + h - 17;
        fitted(g, d.name(), x + w / 2, ty, w - 20, 17, Theme.TEXT);
        Draw.textCentered(g, d.rarity().label + " relic", x + w / 2, ty + 18, Theme.font(12), rc);
        List<String> sets = app == null ? List.of() : setLines(app, d.id(), false);
        if (!sets.isEmpty()) bottom -= 20;
        text(g, d.description(), x + 17, ty + 40, w - 34, Theme.font(13), Theme.TEXT_DIM, 16, bottom);
        if (!sets.isEmpty()) fitted(g, String.join(", ", sets).replace("+ ", ""), x + w / 2, y + h - 20, w - 30, 12, Theme.GOOD);
        if (dim) dimmed(g, x, y, w, h);
        if (hover) relicTooltip(ui, app, d);
        return hover;
    }

    /** Horizontal relic card (badge left, text right) for tight layouts. Returns true when hovered. */
    static boolean relicCardWide(Graphics2D g, Ui ui, RelicDef d, double x, double y, double w, double h, boolean dim) {
        return relicCardWide(g, ui, null, d, x, y, w, h, dim);
    }

    static boolean relicCardWide(Graphics2D g, Ui ui, App app, RelicDef d, double x, double y, double w, double h, boolean dim) {
        boolean hover = !dim && ui.hover(x, y, w, h);
        y += hover ? -4 : 0;
        cardFrame(g, x, y, w, h, d.rarity(), hover, dim, ui.time());
        double box = w < 300 ? 56 : Math.min(84, h - 24), by = w < 300 ? y + 12 : y + (h - box) / 2;
        stage(g, x + 12, by, box, box, d.rarity(), ui.time(), dim);
        relicIcon(g, d, x + 12 + box / 2, by + box / 2, box - 8);
        List<String> sets = app == null ? List.of() : setLines(app, d.id(), false);
        wideText(g, d.name(), d.rarity().label + " relic" + (sets.isEmpty() ? "" : "  ·  " + sets.get(0).replace("+ ", "")), d.description(),
                Theme.rgb(d.rarity().color), x + box + 24, y, w - box - 36, h);
        if (dim) dimmed(g, x, y, w, h);
        if (hover) relicTooltip(ui, app, d);
        return hover;
    }

    /** Horizontal power card matching {@link #relicCardWide}. */
    static boolean powerCardWide(Graphics2D g, Ui ui, PowerDef d, double x, double y, double w, double h, boolean dim) {
        boolean hover = !dim && ui.hover(x, y, w, h);
        y += hover ? -4 : 0;
        cardFrame(g, x, y, w, h, d.rarity(), hover, dim, ui.time());
        double box = w < 300 ? 56 : Math.min(84, h - 24), by = w < 300 ? y + 12 : y + (h - box) / 2;
        stage(g, x + 12, by, box, box, d.rarity(), ui.time(), dim);
        powerIcon(g, d, x + 12 + box / 2, by + box / 2, box - 8, ui.time());
        wideText(g, d.name(), d.rarity().label + " power  ·  " + fmt(d.cooldown()) + "s", d.description(), Theme.rgb(d.rarity().color), x + box + 24, y, w - box - 36, h);
        if (dim) dimmed(g, x, y, w, h);
        if (hover) powerTooltip(ui, d);
        return hover;
    }

    /** Narrow cards put the description under the icon instead of beside it. */
    private static void wideText(Graphics2D g, String name, String sub, String desc, Color rc, double x, double y, double w, double h) {
        boolean narrow = w < 210;
        Draw.text(g, Draw.ellipsize(g, name, Theme.bold(narrow ? 14 : 16), w), x, y + (narrow ? 32 : 28), Theme.bold(narrow ? 14 : 16), Theme.TEXT);
        Draw.text(g, Draw.ellipsize(g, sub, Theme.font(12), w), x, y + (narrow ? 51 : 45), Theme.font(12), rc);
        if (narrow) text(g, desc, x - 62, y + 85, w + 58, Theme.font(13), Theme.TEXT_DIM, 16, y + h - 14);
        else text(g, desc, x, y + 63, w, Theme.font(13), Theme.TEXT_DIM, 16, y + h - 14);
    }

    // ================================================================== towers

    static StatSheet statsFor(Content c, TowerDef def, int tier) {
        List<StatMod> mods = new ArrayList<>();
        for (int k = 0; k < Math.min(tier, c.balance().blueprintTiers.size()); k++) mods.addAll(c.balance().blueprintTiers.get(k));
        return StatSheet.compute(def.base(), mods);
    }

    static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.1f", v);
    }

    /** Whole number, shortened once it needs five digits: 980, 4210, 12.3k, 4.1M. */
    static String big(double v) {
        if (v < 10000) return String.valueOf(Math.round(v));
        if (v < 1e6) return String.format(Locale.ROOT, v < 1e5 ? "%.1fk" : "%.0fk", v / 1e3);
        return v < 1e9 ? String.format(Locale.ROOT, "%.1fM", v / 1e6) : String.format(Locale.ROOT, "%.1fB", Math.min(v, 9.9e12) / 1e9);
    }

    /** Short stat summary lines for a tower type at a blueprint tier. */
    static List<String> statLines(Content c, TowerDef def, int tier) {
        StatSheet s = statsFor(c, def, tier);
        List<String> out = new ArrayList<>();
        switch (def.kind()) {
            case SUPPORT -> {
                out.add("Aura: +" + Math.round(s.get(Stat.SUPPORT_DAMAGE) * 100) + "% damage, +"
                        + Math.round(s.get(Stat.SUPPORT_SPEED) * 100) + "% attack speed");
                out.add("Aura radius " + fmt(s.get(Stat.RANGE)) + " tiles");
            }
            case GENERATOR -> out.add("+" + fmt(s.get(Stat.INCOME)) + " mana every " + fmt(s.effectiveCooldown()) + "s during waves");
            default -> {
                out.add("Damage " + fmt(s.get(Stat.DAMAGE)) + " " + def.damageType().label.toLowerCase(Locale.ROOT)
                        + "  ·  " + fmt(1 / s.effectiveCooldown()) + "/s");
                String extra = "Range " + fmt(s.get(Stat.RANGE));
                if (s.get(Stat.SPLASH) > 0) extra += "  ·  Splash " + fmt(s.get(Stat.SPLASH));
                if (s.get(Stat.CHAIN) > 0) extra += "  ·  Chains " + (int) s.get(Stat.CHAIN);
                if (def.kind() == AttackKind.PULSE) extra += "  ·  Hits all in range";
                out.add(extra);
                if (s.get(Stat.CRIT_CHANCE) > 0) out.add(Math.round(s.get(Stat.CRIT_CHANCE) * 100) + "% crit for x" + fmt(s.get(Stat.CRIT_MULT)));
                if (s.get(Stat.ARMOR_PEN) > 0) out.add("Ignores " + fmt(s.get(Stat.ARMOR_PEN)) + " armor");
                out.add(s.flag(Stat.HIT_AIR) ? "Can hit flying enemies" : "Cannot hit flying enemies");
            }
        }
        for (OnHitDef o : def.onHit()) out.add("On hit: " + o.describe());
        return out;
    }

    static void towerTooltip(Ui ui, Content c, TowerDef def, int tier) {
        List<String> lines = new ArrayList<>();
        lines.add(def.rarity().label + " · " + String.join(", ", def.tags()) + "  ·  " + def.cost() + " mana");
        lines.add(def.description());
        lines.add("");
        lines.addAll(statLines(c, def, tier));
        if (!def.branches().isEmpty()) {
            lines.add("");
            lines.add("Specializations at level " + def.maxLevel() + ":");
            for (TowerDef.Branch b : def.branches()) lines.add("  " + b.name() + ": " + b.description());
        }
        ui.tooltip(def.name() + Blueprint.tierName(tier), Theme.rgb(def.rarity().color), lines);
    }

    /** The same with the tower's mastery level, for the panels of a run. */
    static void towerTooltip(Ui ui, App app, TowerDef def, int tier) {
        towerTooltip(ui, app.content, def, tier);
        ui.tooltipLine(1, "Mastery level " + TowerMastery.level(app.profile, def.id()));
    }

    /** Tower drawn at {@code scale} inside a window, standing on its lower edge. */
    static void towerWindow(Graphics2D g, TowerDef def, double x, double y, double w, double h, int scale, double time) {
        var clip = g.getClip();
        g.clipRect((int) x, (int) y, (int) w, (int) h);
        Strip s = Art.towerStrip(def);
        double tall = (s.bottom - s.top) * scale;
        // tall towers keep their head in view and lose part of the base instead
        double bottom = tall > h - 4 ? y + 4 + tall : y + h - (h - tall) / 2;
        Art.draw(g, s, s.frameAt(time, 5), x + w / 2, bottom - s.bottom * scale + s.fh * scale / 2.0, scale, false);
        g.setClip(clip);
    }

    /**
     * Large tower card (rewards, shop). Returns true when hovered.
     *
     * @param badge small label at the top ("NEW", "UPGRADE", a price...)
     */
    static boolean towerCard(Graphics2D g, Ui ui, App app, TowerDef def, int tier, String badge,
                             double x, double y, double w, double h, boolean dim) {
        boolean hover = !dim && ui.hover(x, y, w, h);
        y += hover ? -6 : 0;
        Color rc = Theme.rgb(def.rarity().color);
        cardFrame(g, x, y, w, h, def.rarity(), hover, dim, ui.time());
        double sh = h >= 340 ? 124 : h >= 270 ? 110 : 92;
        stage(g, x + 10, y + 12, w - 20, sh, def.rarity(), ui.time(), dim);
        towerWindow(g, def, x + 14, y + 16, w - 28, sh - 8, sh > 100 ? 3 : 2, ui.time());
        if (badge != null) ribbon(g, badge, x + w / 2, y + 10, rc);
        double ty = y + sh + 28, bottom = y + h - 17;
        fitted(g, def.name() + Blueprint.tierName(tier), x + w / 2, ty, w - 20, 17, Theme.TEXT);
        Draw.textCentered(g, def.rarity().label + "  ·  " + def.cost() + " mana", x + w / 2, ty + 18, Theme.font(12), rc);
        ty += 40;
        ty += text(g, def.description(), x + 17, ty, w - 34, Theme.font(13), Theme.TEXT_DIM, 16, bottom) + 5;
        // the anti-air line goes second: it must survive when a small card runs out of room
        List<String> stats = new ArrayList<>(statLines(app.content, def, tier));
        for (int i = 2; i < stats.size(); i++) if (stats.get(i).startsWith("Can")) stats.add(1, stats.remove(i));
        for (String line : stats) {
            if (ty > bottom) break;
            Color c = Draw.bad(line) ? Theme.BAD : Draw.good(line) ? Theme.GOOD : Theme.TEXT;
            ty += text(g, line, x + 17, ty, w - 34, Theme.font(12), c, 15, bottom);
        }
        if (dim) dimmed(g, x, y, w, h);
        if (hover) towerTooltip(ui, app.content, def, tier);
        return hover;
    }

    /** One blueprint as a square icon with its tier stars; returns true when hovered. */
    static boolean blueprintCell(Graphics2D g, Ui ui, App app, TowerDef def, int tier, double x, double y, double size) {
        boolean hover = ui.hover(x, y, size, size);
        slot(g, x, y, size, size, def.rarity().color, hover);
        towerWindow(g, def, x + 4, y + 4, size - 8, size - 8, 1, ui.time());
        for (int t = 0; t < tier; t++) Icons.star(g, x + size - 9 - t * 10, y + size - 9, 5, Theme.GOLD);
        if (hover) towerTooltip(ui, app.content, def, tier);
        return hover;
    }

    /** Blueprints of the run with a title; cells shrink until every one of them fits {@code h}. */
    static void blueprintList(Graphics2D g, Ui ui, App app, double x, double y, double w, double h) {
        RunState r = app.run().state();
        Draw.text(g, "Blueprints  " + r.blueprints.size(), x, y, Theme.bold(16), Theme.TEXT);
        blueprintGrid(g, ui, app, x, y + 10, w, h - 10);
    }

    static void blueprintList(Graphics2D g, Ui ui, App app, double x, double y, double w) {
        blueprintList(g, ui, app, x, y, w, 700 - y);
    }

    /** Icon grid of owned blueprints with tier stars; hover for details. */
    static void blueprintListCompact(Graphics2D g, Ui ui, App app, double x, double y, double w) {
        Draw.text(g, "Your blueprints", x, y, Theme.bold(14), Theme.TEXT_DIM);
        blueprintGrid(g, ui, app, x, y + 10, w, 130);
    }

    private static void blueprintGrid(Graphics2D g, Ui ui, App app, double x, double y, double w, double h) {
        List<Blueprint> list = app.run().state().blueprints;
        int size = 52, cols, rows;
        while (true) {
            cols = Math.max(1, (int) ((w + 4) / (size + 4)));
            rows = (list.size() + cols - 1) / cols;
            if (rows * (size + 4) - 4 <= h || size <= 30) break;
            size -= 2;
        }
        for (int i = 0; i < list.size(); i++) {
            Blueprint b = list.get(i);
            blueprintCell(g, ui, app, app.content.tower(b.towerId), b.tier, x + i % cols * (size + 4), y + i / cols * (size + 4), size);
        }
    }
}
