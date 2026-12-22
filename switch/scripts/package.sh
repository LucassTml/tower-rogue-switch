#!/bin/bash
# work/dist: TwiceCursed.nro with everything inside. With KEYS=<prod.keys> also the NSP.
set -e
cd "$(dirname "$0")/.."; T=$PWD; G=$T/../tower-rogue-switch; S=$G/switch; O=$T/work/dist
V=$(cat $G/src/main/resources/version.txt)
mkdir -p $O $T/work/romfs
rsync -rc --delete $G/src/main/resources/ $T/work/romfs/ --exclude cacert.pem
cp $S/romfs/cacert.pem $T/work/romfs/
scripts/box.sh sh -ec "
aarch64-none-elf-strip -o $T/work/nx/stripped.elf $T/work/nx/TwiceCursed.elf
nacptool --create 'Twice Cursed' 'LucassTml' '$V' $O/control.nacp
elf2nro $T/work/nx/stripped.elf $O/TwiceCursed.nro --icon=$S/packaging/icon.jpg --nacp=$O/control.nacp --romfsdir=$T/work/romfs > $T/work/romfs.log"
(cd $O && sha256sum TwiceCursed.nro > SHA256SUMS.txt)
if [ -n "$KEYS" ]; then
  python3 $S/packaging/nsp.py --keys "$KEYS" --exefs $T/work/nton-src/nton/assets/exefs --logo $S/packaging/logo --romfs-tool $T/rootfs/opt/devkitpro/tools/bin/build_romfs \
    --nacp $O/control.nacp --icon $S/packaging/icon.jpg --out $O/TwiceCursed.nsp
fi
ls -la $O
