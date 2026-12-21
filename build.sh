#!/bin/bash
# Full build: generator -> generated C/Java sources -> native library (CMake + vcpkg) -> Java modules.
#   PRESET=occbuild   (default) prebuilt OCCT in $OCCT_BUILD_DIR, other dependencies from vcpkg
#   PRESET=vcpkg-occt OCCT itself built by vcpkg from the local OCCT checkout (overlay port, slow)
#   SKIP_TESTS=1      skip unit tests
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
PRESET="${PRESET:-occbuild}"
case "$PRESET" in
  occbuild) NATIVE_DIR="$PWD/native/build" ;;
  vcpkg-occt) NATIVE_DIR="$PWD/native/build-vcpkg" ;;
  *) echo "unknown PRESET $PRESET"; exit 2 ;;
esac
MVN_TEST_FLAGS=()
[ "${SKIP_TESTS:-0}" = 1 ] && MVN_TEST_FLAGS=(-DskipTests)

echo "== 1/4 generator"
mvn -q -pl generator -am install "${MVN_TEST_FLAGS[@]}"

echo "== 2/4 generate bindings from the OCCT headers"
./generate.sh

echo "== 3/4 native library (preset $PRESET)"
(cd native && cmake --preset "$PRESET" >/dev/null && cmake --build --preset "$PRESET")
# natives for the classifier jar occt-java:natives-linux-x86_64 (native/dist/linux-x86_64)
(cd native && cmake --build --preset "$PRESET" --target occjfx_natives)
if [ "${SKIP_TESTS:-0}" != 1 ]; then
  (cd "$NATIVE_DIR" && ctest --output-on-failure)
fi

echo "== 4/4 Java binding + JavaFX viewer"
mvn -q -pl occt-java,occt-fx install -Doccjfx.native.dir="$NATIVE_DIR" "${MVN_TEST_FLAGS[@]}"
echo "done: native library in $NATIVE_DIR, natives jar in occt-java/target, run ./run-demo.sh"
