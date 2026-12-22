package io.github.lucasstml.towerrogue;

import io.github.lucasstml.towerrogue.battle.power.Powers;
import io.github.lucasstml.towerrogue.content.Content;
import io.github.lucasstml.towerrogue.content.ContentLoader;
import io.github.lucasstml.towerrogue.meta.Achievements;
import io.github.lucasstml.towerrogue.relic.RelicEffects;
import io.github.lucasstml.towerrogue.save.SaveManager;
import io.github.lucasstml.towerrogue.tools.Headless;
import io.github.lucasstml.towerrogue.tools.RunSimulator;
import io.github.lucasstml.towerrogue.ui.GameApp;
import io.github.lucasstml.towerrogue.ui.Screenshots;
import io.github.lucasstml.towerrogue.update.Version;

/**
 * Entry point.
 * <pre>
 *   java -jar TwiceCursed.jar                          # play
 *   java -jar TwiceCursed.jar --verify-determinism     # headless replay check
 *   java -jar TwiceCursed.jar --balance-report 20      # headless bot balance stats
 *   java -jar TwiceCursed.jar --version                # version number
 * </pre>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        Content content = ContentLoader.loadDefault();
        RelicEffects.validate(content);
        Powers.validate(content);
        Achievements.validate(content);
        io.github.lucasstml.towerrogue.meta.TowerMastery.tune(content.balance());
        if (args.length > 0 && args[0].equals("--version")) {
            System.out.println(Version.current());
            return;
        }
        if (args.length > 0 && args[0].equals("--verify-determinism")) {
            System.exit(Headless.verifyDeterminism(content, args.length > 1 ? args[1] : null));
        }
        if (args.length > 0 && args[0].equals("--balance-report")) {
            System.exit(Headless.balanceReport(content, args.length > 1 ? Integer.parseInt(args[1]) : 10));
        }
        if (args.length > 1 && args[0].equals("--simulate-runs")) {
            System.exit(RunSimulator.simulate(content, Integer.parseInt(args[1]), args.length > 2 ? args[2] : "all",
                    args.length > 3 && args[3].equals("unlock-all")));
        }
        if (args.length > 0 && args[0].equals("--check-progression")) System.exit(RunSimulator.checkProgression(content));
        if (args.length > 2 && args[0].equals("--screenshot")) System.exit(Screenshots.run(content, args));
        if (args.length > 1 && args[0].equals("--write-sounds")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            io.github.lucasstml.towerrogue.audio.SoundFile.write(out);
            java.nio.file.Files.write(java.nio.file.Path.of(args[1]), out.toByteArray());
            System.exit(0);
        }
        if (args.length > 2 && args[0].equals("--film")) System.exit(io.github.lucasstml.towerrogue.ui.screens.StressTest.film(content, args[1], args[2]));
        if (args.length > 1 && args[0].equals("--stress")) {
            System.exit(io.github.lucasstml.towerrogue.ui.screens.StressTest.run(content, args[1], args.length > 2 ? Integer.parseInt(args[2]) : 300));
        }
        GameApp.launch(content);
    }
}
