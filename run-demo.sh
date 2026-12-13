#!/bin/bash
# Starts the JavaFX demo (build first with ./build.sh). Extra arguments are passed to the app,
# e.g. --snapshot=out.png renders, saves a screenshot of the window and exits.
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
NATIVE_DIR="${OCCJFX_NATIVE_DIR:-$PWD/native/build}"
CP="occt-fx/target/classes:$(ls occt-fx/target/lib/*.jar | tr '\n' ':')"
exec java --enable-native-access=ALL-UNNAMED -Doccjfx.library.path="$NATIVE_DIR" \
  -cp "$CP" de.cadoculus.occjfx.fx.demo.Launcher "$@"
