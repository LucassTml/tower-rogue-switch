package io.github.lucasstml.towerrogue.ui;

import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.content.EnemyDef;
import io.github.lucasstml.towerrogue.content.PowerDef;
import io.github.lucasstml.towerrogue.content.TowerDef;
import io.github.lucasstml.towerrogue.ui.pixel.Sprites;
import io.github.lucasstml.towerrogue.ui.pixel.Strip;

/**
 * Reads the art of the battles ahead of time, in the background. Read when something first shows up, as the PC version
 * does, every new kind of enemy, tower or shot cost a few pictures on the console.
 */
final class ArtLoader {
    private ArtLoader() {
    }

    static void start(Content content) {
        Thread t = new Thread(() -> load(content), "art");
        t.setDaemon(true);
        t.start();
    }

    private static void load(Content content) {
        long began = System.nanoTime();
        io.github.lucasstml.towerrogue.ui.screens.RunMapScreen.backdrop(); // The first screen after the intro needs it
        int n = 0;
        for (EnemyDef e : content.enemies()) n += strip((e.boss() ? "bosses/" : "enemies/") + e.id(), 0, true);
        for (TowerDef d : content.towers()) {
            n += strip("projectiles/" + d.id(), 0, false) + strip("projectiles/" + d.art(), 0, false);
            n += strip("towers/" + d.id(), 32, true) + strip("towers/" + d.id() + "_fire", 32, false);
            int skin = Art.skin(d);
            if (skin > 0) n += strip("skins/" + d.id() + "_" + skin, 32, true) + strip("skins/" + d.id() + "_" + skin + "_fire", 32, false);
        }
        for (PowerDef p : content.powers()) n += strip("powers/" + p.id(), 24, false);
        for (String s : new String[]{"fence", "tar", "tar_fire"}) n += strip("fx/" + s, 30, false);
        for (String s : new String[]{"skeleton", "clay_golem", "mine_cart"}) n += strip("fx/" + s, 24, false);
        n += strip("fx/dragon", 32, false);
        for (String s : new String[]{"arcane", "explosion", "fire", "frost", "poison"}) {
            for (String size : new String[]{"", "_s", "_t", "_l"}) if (Sprites.get("ui/ward_" + s + size) != null) n++;
        }
        System.err.println("art: " + n + " strips in " + (System.nanoTime() - began) / 1_000_000 + " ms");
    }

    private static int strip(String name, int frameWidth, boolean outline) {
        Strip s = Strip.load(name, frameWidth);
        if (s == null) return 0;
        if (outline) s.outline();
        for (int i = 0; i < s.frames; i++) s.image(i);
        return 1;
    }
}
