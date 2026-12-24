#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
[ "$(uname -s)" = Linux ] && [ "$(uname -m)" = x86_64 ] || {
    echo 'Build the RED OS prototype on Linux x86_64.' >&2; exit 1
}
command -v jpackage >/dev/null
command -v rpmbuild >/dev/null
sh gradlew -PdesktopOnly :desktop:installDist
mkdir -p desktop/build/rpm
jpackage --type rpm --name GasZCalculator --linux-package-name gasz-calculator \
  --app-version 1.1.2 --linux-app-release 4 --input desktop/build/install/gasz-desktop/lib \
  --main-jar gasz-desktop.jar --main-class com.gazflow.gaszcalculator.desktop.DesktopKt \
  --dest desktop/build/rpm --linux-shortcut \
  --linux-package-deps 'glibc >= 2.34, libgcc, libstdc++, libX11, libXext, libXi, libXrender, libXtst, fontconfig, freetype, harfbuzz' \
  --description "Offline natural gas calculator prototype (RED OS 8)"
