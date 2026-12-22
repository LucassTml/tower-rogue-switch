package io.github.lucasstml.towerrogue.ui.screens;

import io.github.lucasstml.towerrogue.json.JsonArray;
import io.github.lucasstml.towerrogue.json.JsonObject;
import io.github.lucasstml.towerrogue.json.JsonParser;
import io.github.lucasstml.towerrogue.ui.Draw;
import io.github.lucasstml.towerrogue.ui.Lang;
import io.github.lucasstml.towerrogue.ui.Theme;
import io.github.lucasstml.towerrogue.ui.Ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.event.KeyEvent;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * What changed in each version, newest first, read from {@code /patchnotes.json} (English and Portuguese side by
 * side). Opened by clicking the version number on the title screen; the wheel or the bar scrolls to older updates.
 */
final class PatchNotes {
    private static final double X = 190, Y = 28, W = 900, H = 664, TOP = Y + 70, BOTTOM = Y + H - 62, TEXT_W = W - 110;

    /** One drawn line: text, font, colour, left offset and height. */
    private record Line(String text, Font font, Color color, double indent, double height, boolean tag) {
    }

    private boolean open;
    private double scroll, target;
    private List<Line> lines;
    private String linesLang = "";

    boolean isOpen() {
        return open;
    }

    void open() {
        open = true;
        scroll = target = 0;
    }

    /** Draws the notes and takes all input while open. */
    void render(Graphics2D g, Ui ui) {
        if (!open) return;
        if (lines == null || !linesLang.equals(Lang.code() + Theme.fontStyle())) {
            lines = layout(g);
            linesLang = Lang.code() + Theme.fontStyle();
        }
        g.setColor(new Color(5, 6, 10, 205));
        g.fillRect(0, 0, 1280, 720);
        Draw.panel(g, X, Y, W, H);
        boolean pt = Lang.code().equals("pt");
        Draw.shadowText(g, pt ? "Notas de versão" : "Patch notes", 640, Y + 38, Theme.title(30), Theme.GOLD);

        double total = 0;
        for (Line l : lines) total += l.height();
        double room = BOTTOM - TOP, max = Math.max(0, total - room + 20);
        if (ui.in.ease != 0) target = scroll + ui.in.ease;
        if (ui.in.glide != 0) target = scroll = Math.max(0, Math.min(max, scroll + ui.in.glide));
        ui.focus.scrolls(X, TOP, W, room, scroll, max);
        if (ui.in.wheel != 0 && ui.over(X, Y, W, H)) target += ui.in.wheel * 60;
        if (ui.in.keyPressed(KeyEvent.VK_DOWN) || ui.in.keyPressed(KeyEvent.VK_PAGE_DOWN)) target += ui.in.keyPressed(KeyEvent.VK_PAGE_DOWN) ? room * 0.9 : 60;
        if (ui.in.keyPressed(KeyEvent.VK_UP) || ui.in.keyPressed(KeyEvent.VK_PAGE_UP)) target -= ui.in.keyPressed(KeyEvent.VK_PAGE_UP) ? room * 0.9 : 60;
        // drag the bar
        double barX = X + W - 30, barH = Math.max(40, room * room / Math.max(room, total)), barY = TOP + (room - barH) * (max == 0 ? 0 : scroll / max);
        if (ui.in.leftDown && ui.over(barX - 8, TOP, 26, room)) target = (ui.in.my - TOP - barH / 2) / Math.max(1, room - barH) * max;
        target = Math.max(0, Math.min(max, target));
        scroll += (target - scroll) * 0.35;
        if (Math.abs(target - scroll) < 0.6) scroll = target;

        Shape clip = g.getClip();
        g.clipRect((int) X + 10, (int) TOP, (int) W - 20, (int) room);
        double y = TOP - scroll;
        for (Line l : lines) {
            if (y + l.height() > TOP - 40 && y < BOTTOM + 40) {
                if (l.tag()) {
                    double tw = Draw.width(g, l.text(), l.font()) + 18;
                    Draw.fillRound(g, X + 40 + l.indent(), y + 4, tw, l.height() - 8, 6, Theme.shade(l.color(), 0.35));
                    Draw.strokeRound(g, X + 40 + l.indent(), y + 4, tw, l.height() - 8, 6, l.color(), 1.2);
                    Draw.textLeftMid(g, l.text(), X + 49 + l.indent(), y + l.height() / 2, l.font(), l.color());
                } else if (!l.text().isEmpty()) {
                    Draw.textLeftMid(g, l.text(), X + 40 + l.indent(), y + l.height() / 2, l.font(), l.color());
                }
            }
            y += l.height();
        }
        g.setClip(clip);
        if (max > 0) {
            Draw.fillRound(g, barX, TOP, 8, room, 4, new Color(0, 0, 0, 110));
            Draw.fillRound(g, barX, barY, 8, barH, 4, ui.over(barX - 8, TOP, 26, room) ? Theme.GOLD : Theme.BORDER_LIGHT);
        }
        String hint = pt ? "Role com o analógico ou o dedo para ver versões antigas" : "Scroll with the stick or a finger for older versions";
        Draw.text(g, hint, X + 30, Y + H - 26, Theme.font(12), Theme.TEXT_FAINT);
        if (ui.button(pt ? "Fechar" : "Close", X + W - 170, Y + H - 50, 140, 36, true, Ui.Style.PRIMARY)
                || ui.in.keyPressed(KeyEvent.VK_ESCAPE)) {
            open = false;
            ui.in.clearKeys();
        }
    }

    private List<Line> layout(Graphics2D g) {
        List<Line> out = new ArrayList<>();
        boolean pt = Lang.code().equals("pt");
        Font head = Theme.title(22), date = Theme.font(13), tag = Theme.bold(13), body = Theme.font(15);
        JsonArray all = load();
        for (int v = 0; v < all.size(); v++) {
            JsonObject n = all.getObject(v);
            String title = n.getObject("title").getString(pt ? "pt" : "en", "");
            out.add(new Line((pt ? "Alfa v" : "Alpha v") + n.getString("version") + "  ·  " + title, head, v == 0 ? Theme.GOLD : Theme.TEXT, 0, 34, false));
            out.add(new Line(n.getString("date", "") + (v == 0 ? (pt ? "  ·  versão atual" : "  ·  current version") : ""), date, Theme.TEXT_FAINT, 0, 22, false));
            for (JsonObject s : n.getArray("sections").objects()) {
                String kind = s.getString("kind");
                out.add(new Line("", body, Theme.TEXT, 0, 6, false));
                out.add(new Line(label(kind, pt), tag, color(kind), 0, 28, true));
                JsonArray items = s.getArray(pt ? "pt" : "en");
                for (int i = 0; i < items.size(); i++) {
                    List<String> wrapped = Draw.wrap(g, items.getString(i), body, TEXT_W - 40);
                    for (int k = 0; k < wrapped.size(); k++) {
                        out.add(new Line((k == 0 ? "•  " : "   ") + wrapped.get(k), body, Theme.TEXT_DIM, 14, 21, false));
                    }
                    out.add(new Line("", body, Theme.TEXT, 0, 4, false));
                }
            }
            out.add(new Line("", body, Theme.TEXT, 0, 14, false));
            out.add(new Line("", body, Theme.TEXT, 0, 12, false));
        }
        return out;
    }

    private static String label(String kind, boolean pt) {
        return switch (kind) {
            case "new" -> pt ? "Novidades" : "New";
            case "buff" -> pt ? "Melhorias (buffs)" : "Buffs";
            case "nerf" -> pt ? "Enfraquecimentos (nerfs)" : "Nerfs";
            case "fix" -> pt ? "Correções" : "Fixes";
            default -> pt ? "Mudanças" : "Changes";
        };
    }

    private static Color color(String kind) {
        return switch (kind) {
            case "new" -> Theme.GOLD;
            case "buff" -> Theme.GOOD;
            case "nerf" -> Theme.BAD;
            case "fix" -> Theme.TEXT_FAINT;
            default -> Theme.MANA;
        };
    }

    private static JsonArray load() {
        try (InputStream in = PatchNotes.class.getResourceAsStream("/patchnotes.json")) {
            if (in != null && JsonParser.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)) instanceof JsonArray a) return a;
        } catch (Exception e) {
            System.err.println("Could not read the patch notes: " + e.getMessage());
        }
        return new JsonArray();
    }
}
