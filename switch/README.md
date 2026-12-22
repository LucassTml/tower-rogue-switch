# Building the Switch version

There is no Java on the Switch, so the game's Java code is turned into C++ with [Clearwing VM](https://github.com/TheLogicMaster/clearwing-vm) (commit `49a7294`) and compiled with devkitA64. Graphics, text, sound and network are written in C++ here.

| Folder | |
|---|---|
| `native/` | Screen, controller, touch, drawing, sound, network; `vm/` is the changed Clearwing runtime |
| `runtime/` | The parts of the Java library the game uses |
| `tools/` | Patches for Clearwing, and `Desugar`, which rewrites newer Java features |
| `packaging/` | Icon, and `nsp.py` which makes the home screen entry |
| `romfs/` | Root certificates for updates |
| `scripts/` | Build and test scripts |

The scripts expect to be in `switch-toolchain/scripts`, a folder next to this repository, with `rootfs` (the unpacked `devkitpro/devkita64` image, see `pull.py`), `clearwing-vm`, `jars` and `work`.

    scripts/all.sh       game -> C++ -> test program for this PC
    scripts/switch.sh    program for the Switch
    KEYS=<your prod.keys> scripts/package.sh    TwiceCursed.nro, SHA256SUMS.txt and the NSP in work/dist
    scripts/play.sh <script>    plays simulated controller and touch input
    scripts/shots.sh     compares 22 screens with the Java game

Keys are read from your own file and must never be put in this repository.

## Releasing

Nothing here is automatic. Raise `src/main/resources/version.txt`, build, then create a GitHub release with the tag `v<version>` holding `TwiceCursed.nro` and `SHA256SUMS.txt`. Installed games offer it from then on. The NSP only changes if its icon or name does; its title ID must stay the same.

## Licences

`native/vm`, `runtime` and `tools` contain code from Clearwing VM, under the GNU GPL version 2 (`COPYING.clearwing`). The launcher inside the NSP comes from [nton](https://github.com/rlaphoenix/nton) (GPL-3.0) and is not in this repository.
