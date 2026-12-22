#!/bin/sh
# Game sources to test program.
cd "$(dirname "$0")/.." && (scripts/game.sh && scripts/cpp.sh && scripts/host.sh 20) 2>&1 | tail -4
