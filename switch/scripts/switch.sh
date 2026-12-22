#!/bin/sh
# The program for the Switch: work/switch/TwiceCursed(.elf). Run host.sh first, it prepares work/src.
cd "$(dirname "$0")/.."; T=$PWD
rsync -rc ../tower-rogue-switch/switch/native/vm/ work/src/
scripts/box.sh sh -c "cmake -DCMAKE_TOOLCHAIN_FILE=/opt/devkitpro/cmake/Switch.cmake -S $T/../tower-rogue-switch/switch/native -B $T/work/nx -G Ninja -DGENERATED=$T/work/src > $T/work/switch.cmake.log 2>&1 || { tail -20 $T/work/switch.cmake.log; exit 1; }; nice ninja -C $T/work/nx -j ${J:-10} -k 30 > $T/work/switch.log 2>&1 && echo built || { grep -E 'error|undefined' $T/work/switch.log | sort | uniq -c | sort -rn | head -30; tail -2 $T/work/switch.log; }"
