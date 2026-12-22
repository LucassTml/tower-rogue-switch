#!/bin/bash
# intro.sh <game built for this PC> <language>: films the intro into src/main/resources/intro_<language>.h264.
# Run it again when the intro or the look of battles changes. Four slices let the console decode on several cores.
set -e
[ -x "$1" ] || { echo "usage: intro.sh <game built for this PC> <language>"; exit 1; }
R=$(realpath "$(dirname "$0")/../src/main/resources"); B=$(realpath "$1"); D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
mkfifo $D/raw
(cd $D; APP_RES=$R APP_HOME=$D/home exec "$B" --film "$2" $D/raw) &
ffmpeg -v error -y -f rawvideo -pix_fmt bgra -s 1280x720 -r 30 -i $D/raw -vf scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd,format=yuv420p \
  -c:v libx264 -preset slow -tune animation -crf ${CRF:-26} -slices 4 -x264-params slices=4:bframes=2:b-pyramid=none:ref=2:colormatrix=bt709 -f h264 $D/out.h264
wait %1
mv $D/out.h264 $R/intro_$2.h264; ls -la $R/intro_$2.h264
