#!/bin/bash
# play.sh <script> [seconds] [save folder]: plays controller states (frames buttons lx ly rx ry touch x y [picture])
# in a new folder work/runs/<n>, with its pictures joined in sheet.png.
cd "$(dirname "$0")/.."; T=$PWD
mkdir -p work/runs; D=$(mktemp -d work/runs/XXXXXX)
export APP_RES=$T/../tower-rogue-switch/src/main/resources APP_HOME=${3:-$T/$D/home}; mkdir -p "$APP_HOME"
S=$(realpath $1); cd $D
PAD_SCRIPT=$S GC_LOG=1 timeout -k 3 ${2:-60} $T/work/host/TwiceCursed ${ARGS:-} > log 2>&1; echo "exit $? in $D"
grep -v "^gc" log | head -${LINES_OUT:-24}; grep '^gc' log | tail -2
python3 - <<'P'
import glob
from PIL import Image
fs=sorted(glob.glob("*.bmp"))
if not fs: raise SystemExit
w=Image.new('RGB',(1280,360*((len(fs)+1)//2)))
for i,f in enumerate(fs): w.paste(Image.open(f).resize((640,360),Image.LANCZOS),((i%2)*640,(i//2)*360))
w.save('sheet.png')
P
