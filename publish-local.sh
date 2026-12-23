#!/bin/bash
# Publishes the occjfx artifacts into a file based Maven repository inside another project
# (run ./build.sh first, it stages the natives in native/dist):
#   ./publish-local.sh [repository directory]    default: ../OCXViewer/ocx-viewer/maven-repo
# Published: occjfx-parent (pom), occt-java, occt-java:natives-<platform> for each platform staged
# in native/dist, and occt-fx. Previously published occjfx artifacts there are replaced.
set -euo pipefail
cd "$(dirname "$0")"
REPO="$(realpath -m "${1:-../OCXViewer/ocx-viewer/maven-repo}")"
source ./env.sh

if [ ! -f native/dist/linux-x86_64/occjfx-natives.txt ]; then
  echo "native/dist/linux-x86_64 is missing, run ./build.sh first" >&2
  exit 1
fi

# deploy into a temporary directory first: a failed build keeps the old artifacts, and the
# timestamped snapshots (~32 MB each) do not pile up
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
mvn -B -q -pl .,occt-java,occt-fx deploy -DskipTests \
  -DaltDeploymentRepository="occjfx-local::file://$STAGE"

GROUP_DIR=de/cadoculus/occjfx
mkdir -p "$REPO/$GROUP_DIR"
rm -rf "${REPO:?}/$GROUP_DIR"
cp -r "$STAGE/$GROUP_DIR" "$REPO/$GROUP_DIR"
echo "published to $REPO:"
(cd "$REPO" && find "$GROUP_DIR" -name '*.jar' | sort)
