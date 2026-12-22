#!/bin/sh
# Turns the desugared classes into C++ in work/cpp.
set -e
cd "$(dirname "$0")/.."
CP=$(ls $PWD/jars/*.jar | tr '\n' ':')
mkdir -p work/cpp
java -Xmx6g -cp work/transpiler:work/rt2:work/regex2:clearwing-vm/runtime/res:$CP com.thelogicmaster.clearwing.Transpiler -i work/rt2 work/regex2 work/game-desugared -o work/cpp -c ../tower-rogue-switch/switch/transpile.json > work/cpp.log 2>&1 || { tail -30 work/cpp.log; exit 1; }
