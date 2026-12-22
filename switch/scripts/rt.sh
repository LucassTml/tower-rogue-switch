#!/bin/sh
# Patches, compiles and desugars the Java library.
set -e
cd "$(dirname "$0")/.."
CP=$(ls $PWD/jars/*.jar | tr '\n' ':')
rm -rf work/rtsrc work/runtime work/rt2; mkdir -p work/runtime work/rt2
python3 -I ../tower-rogue-switch/switch/tools/patch_runtime.py clearwing-vm work/rtsrc
javac -nowarn -Xmaxerrs 300 --patch-module java.base=work/rtsrc:clearwing-vm/annotations/src -source 21 -target 21 --add-reads java.base=ALL-UNNAMED -d work/runtime -cp $CP $(find work/rtsrc clearwing-vm/annotations/src -name '*.java') > work/rt.log 2>&1 || { grep -A3 'error' work/rt.log | head -${1:-120}; exit 1; }
java -cp work/tools:$CP Desugar work/runtime work/rt2
