#!/bin/bash
# Milliseconds per drawn frame: 600 frames of a battle minus the time to get there.
cd "$(dirname "$0")/.."
export APP_RES=$PWD/../tower-rogue-switch/src/main/resources APP_HOME=$PWD/work/home
for s in "battle 25 1" "battle 25 3" "boss 25 6" "map 1 1" "shop 1 1"; do
 t() { local a=$(date +%s%N); work/host/TwiceCursed "-Dshot.script=$1" --screenshot $s work/bench.png >/dev/null; echo $(( ($(date +%s%N)-a)/1000 )); }
 s=$(set -- $s; echo "$1 work/bench.png $2 $3"); f() { local a=$(date +%s%N); work/host/TwiceCursed "-Dshot.script=$1" --screenshot $s >/dev/null; echo $(( ($(date +%s%N)-a)/1000 )); }
 a=$(f "wait 0.1"); b=$(f "wait 10.1"); echo "$s: $(( (b-a)/600 )) us per frame"
done
