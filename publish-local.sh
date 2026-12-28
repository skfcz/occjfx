#!/bin/bash
# Publishes the occjfx artifacts into a file based Maven repository inside another project
# (run ./build.sh first, it stages the natives in native/dist):
#   ./publish-local.sh [repository directory]    default: ../OCXViewer/ocx-viewer/maven-repo
# Published: occjfx-parent (pom), occt-java, occt-java:natives-<platform> for each platform staged
# in native/dist, and occt-fx. Previously published occjfx artifacts there are replaced.
# Next to the occt-java jars go the OCCT source archive (from native/dist) and the OCCT licenses.
set -euo pipefail
cd "$(dirname "$0")"
REPO="$(realpath -m "${1:-../OCXViewer/ocx-viewer/maven-repo}")"
source ./env.sh

if [ ! -f native/dist/linux-x86_64/occjfx-natives.txt ]; then
  echo "native/dist/linux-x86_64 is missing, run ./build.sh first" >&2
  exit 1
fi

shopt -s nullglob
OCCT_ARCHIVES=(native/dist/opencascade-*.tar.gz)
if [ ${#OCCT_ARCHIVES[@]} -eq 0 ]; then
  echo "native/dist/opencascade-<version>.tar.gz is missing, run ./build.sh first" >&2
  exit 1
fi
OCCT_FILES=("${OCCT_ARCHIVES[@]}" \
  "$OCCT_SOURCE_DIR/LICENSE_LGPL_21.txt" "$OCCT_SOURCE_DIR/OCCT_LGPL_EXCEPTION.txt")
for f in "${OCCT_FILES[@]}"; do
  [ -f "$f" ] || { echo "$f is missing" >&2; exit 1; }
done

# deploy into a temporary directory first: a failed build keeps the old artifacts, and the
# timestamped snapshots (~32 MB each) do not pile up
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
mvn -B -q -pl .,occt-java,occt-fx deploy -DskipTests \
  -DaltDeploymentRepository="occjfx-local::file://$STAGE"

GROUP_DIR=de/cadoculus/occjfx
# one version directory, holding the jar and the natives jars
for dir in "$STAGE/$GROUP_DIR"/occt-java/*/; do
  cp "${OCCT_FILES[@]}" "$dir"
done

mkdir -p "$REPO/$GROUP_DIR"
rm -rf "${REPO:?}/$GROUP_DIR"
cp -r "$STAGE/$GROUP_DIR" "$REPO/$GROUP_DIR"
echo "published to $REPO:"
(cd "$REPO" && find "$GROUP_DIR" -name '*.jar' -o -name '*.tar.gz' -o -name '*.txt' | sort)
