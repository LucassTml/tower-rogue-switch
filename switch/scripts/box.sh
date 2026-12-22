#!/bin/sh
# Runs a command inside the devkitPro image, without network and without root.
T=$(cd "$(dirname "$0")/../.." && pwd)
exec bwrap --ro-bind $T/switch-toolchain/rootfs / --bind $T $T --dev /dev --proc /proc --tmpfs /tmp --unshare-net \
 --setenv DEVKITPRO /opt/devkitpro --setenv PKG_CONFIG_LIBDIR /opt/devkitpro/portlibs/switch/lib/pkgconfig --setenv PATH /opt/devkitpro/devkitA64/bin:/opt/devkitpro/tools/bin:/opt/devkitpro/portlibs/switch/bin:/usr/bin:/bin --chdir "$PWD" "$@"
