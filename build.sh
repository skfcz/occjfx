#!/bin/bash
# Full build: generator -> generated C/Java sources -> native library (CMake + vcpkg) -> Java modules.
#   PRESET=occbuild   (default) prebuilt OCCT in $OCCT_BUILD_DIR, other dependencies from vcpkg
#   PRESET=vcpkg-occt OCCT itself built by vcpkg from the local OCCT checkout (overlay port, slow)
#   SKIP_TESTS=1      skip unit tests
# The OCCT sources are packed into native/dist/opencascade-<version>.tar.gz (LGPL, see publish-local.sh).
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
echo "== OCCT source archive"
occt_version_part() {
  sed -nE "s/^ *set *\( *OCC_VERSION_$1 +\"?([^\" )]*)\"? *\).*/\1/p" "$OCCT_SOURCE_DIR/adm/cmake/version.cmake"
}
OCCT_VERSION="$(occt_version_part MAJOR).$(occt_version_part MINOR).$(occt_version_part MAINTENANCE)"
OCCT_DEV="$(occt_version_part DEVELOPMENT)"
OCCT_VERSION="$OCCT_VERSION${OCCT_DEV:+-$OCCT_DEV}"
OCCT_NAME="opencascade-$OCCT_VERSION"
mkdir -p native/dist
rm -f native/dist/opencascade-*.tar.gz
# the working tree as built, including local changes, without the git history
tar -C "$OCCT_SOURCE_DIR" --exclude=./.git --transform "flags=r;s,^\.,$OCCT_NAME," \
  -czf "native/dist/$OCCT_NAME.tar.gz.part" .
mv "native/dist/$OCCT_NAME.tar.gz.part" "native/dist/$OCCT_NAME.tar.gz"

echo "done: native library in $NATIVE_DIR, natives jar in occt-java/target, run ./run-demo.sh"
