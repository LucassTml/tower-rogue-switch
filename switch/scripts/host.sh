#!/bin/sh
# Test build for this PC in work/host. Only what changed is compiled again.
set -e
cd "$(dirname "$0")/.."
N=$PWD/../tower-rogue-switch/switch/native
mkdir -p work/src
rsync -rc --delete --exclude-from=- work/cpp/src/ work/src/ <<X
$(cd $N/vm && ls | sed 's#^#/#')
X
rsync -rc $N/vm/ work/src/
cmake -S $N -B work/host -G Ninja -DGENERATED=$PWD/work/src > work/host.cmake.log 2>&1 || { tail -20 work/host.cmake.log; exit 1; }
timeout ${T:-560} ninja -C work/host -k ${K:-30} > work/host.log 2>&1 && echo built || { grep -E 'error|undefined' work/host.log | sort | uniq -c | sort -rn | head -${1:-40}; tail -2 work/host.log; }
