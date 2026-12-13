#!/bin/bash
# Runs the occjfx generator: parses the OCCT headers selected in bindings.conf with libclang
# and renders the FreeMarker templates into native/generated and occt-java/src/generated/java.
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
export LIBCLANG_DISABLE_CRASH_RECOVERY=1
if [ ! -f generator/target/occjfx-generator-0.1.0-SNAPSHOT.jar ] || [ "${REBUILD_GENERATOR:-0}" = 1 ]; then
  mvn -q -pl generator -am install -DskipTests
fi
CP="generator/target/occjfx-generator-0.1.0-SNAPSHOT.jar:$(ls generator/target/lib/*.jar | tr '\n' ':')"
exec java --enable-native-access=ALL-UNNAMED -cp "$CP" de.cadoculus.occjfx.gen.Generator \
  --config bindings.conf \
  --native-out native/generated \
  --java-out occt-java/src/generated/java \
  --report native/generated/binding-report.txt \
  ${LIBCLANG_PATH:+--libclang "$LIBCLANG_PATH"} "$@"
