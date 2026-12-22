#!/bin/bash
# where.sh <crash.txt or +offsets...>: names the places in a crash report, using the last Switch build (work/nx).
cd "$(dirname "$0")/.."
if [ -f "$1" ]; then grep -v '^registers' "$1" | head -1 | cut -c1-200; A=$(grep -v '^registers' "$1" | grep -oE '\+[0-9a-f]+'); else A="$*"; fi
for a in $A; do echo "$a"; done | sed 's/^+//' > work/where.txt
scripts/box.sh sh -c 'while read a; do printf "+%s " $a; aarch64-none-elf-addr2line -Cfpse work/nx/TwiceCursed.elf 0x$a | cut -c1-200; done < work/where.txt'
