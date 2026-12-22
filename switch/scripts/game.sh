#!/bin/sh
# Compiles the game against the Switch runtime and turns everything into C++.
set -e
cd "$(dirname "$0")/.."
G=$PWD/../tower-rogue-switch
CP=$(ls $PWD/jars/*.jar | tr '\n' ':')
rm -rf work/game-classes work/game-desugared; mkdir -p work/game-classes work/game-desugared
X=$(for p in java.awt java.awt.geom java.awt.image java.awt.event java.awt.font javax.imageio javax.sound.sampled; do printf -- '--add-exports java.base/%s=ALL-UNNAMED ' $p; done)
javac $X -nowarn -Xmaxerrs 200 --limit-modules java.base --patch-module java.base=work/runtime:work/regex -source 21 -target 21 -proc:none -d work/game-classes $(find $G/src/main/java -name '*.java') > work/game.log 2>&1 || { grep -A2 'error:' work/game.log | cut -c1-170 | sed "s|.*/towerrogue/||" | head -${1:-80}; exit 1; }
java -cp work/tools:$CP Desugar work/game-classes work/game-desugared
