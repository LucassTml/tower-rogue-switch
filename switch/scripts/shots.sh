#!/bin/bash
# Same screens from the Java game and from the converted one, with the difference per screen.
cd "$(dirname "$0")/.."
export APP_RES=$PWD/../tower-rogue-switch/src/main/resources APP_HOME=$PWD/work/home
M=io.github.lucasstml.towerrogue.Main
one() { set -- $1
 [ -f shots/java/$1$3.png ] || java -cp work/ref $M --screenshot $1 shots/java/$1$3.png $2 $3 >/dev/null 2>shots/java/$1$3.log
 rm -f shots/cpp/$1$3.png; timeout 50 work/host/TwiceCursed --screenshot $1 shots/cpp/$1$3.png $2 $3 > shots/cpp/$1$3.log 2>&1 || echo "$1$3 exit $?"
}
export -f one; export M
printf '%s\n' "menu 1 1" "heroes 1 1" "loadout 1 1" "map 1 1" "battle 20 1" "battle 25 3" "elite 20 2" "boss 25 1" "boss 25 6" "reward 1 1" "bossreward 1 2" "shop 1 1" "event 1 1" "rest 1 1" "victory 1 1" "defeat 1 1" "achievements 1 1" "collection 1 1" "sanctum 1 1" "settings 1 1" "help 1 1" "history 1 1" | xargs -P 6 -I{} bash -c 'one "{}"'
python3 - <<'P'
from PIL import Image, ImageChops
import glob,os
for f in sorted(glob.glob('shots/java/*.png')):
    n=os.path.basename(f); g='shots/cpp/'+n
    if not os.path.exists(g): print(n,'MISSING'); continue
    a,b=Image.open(f).convert('RGB'),Image.open(g).convert('RGB')
    if a.size!=b.size: print(n,a.size,b.size); continue
    d=ImageChops.difference(a,b).convert('L'); h=d.histogram(); t=sum(h)
    print(f"{n:20} over16 {100*sum(h[16:])/t:6.2f}%  over64 {100*sum(h[64:])/t:6.2f}%")
P
