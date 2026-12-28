# Source this file: tool locations for the occjfx build
export JAVA_HOME="${JAVA_HOME_25:-$HOME/.jdks/openjdk-25.0.2}"
export MAVEN_HOME="${MAVEN_HOME:-/opt/apache-maven-3.9.6}"
export PATH="$JAVA_HOME/bin:$MAVEN_HOME/bin:$PATH"
OCCJFX_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export OCCJFX_ROOT
# vcpkg checkout and the OCCT build tree (built with vcpkg, see ../occbuild)
export VCPKG_ROOT="${VCPKG_ROOT:-$OCCJFX_ROOT/../vcpkg}"
export OCCT_BUILD_DIR="${OCCT_BUILD_DIR:-$OCCJFX_ROOT/../occbuild}"
export OCCT_SOURCE_DIR="${OCCT_SOURCE_DIR:-$OCCJFX_ROOT/../OCCT}"
export LIBCLANG_DISABLE_CRASH_RECOVERY=1
export LIBCLANG_PATH="${LIBCLANG_PATH:-$(ls /usr/lib64/libclang.so.[0-9]* /usr/lib/x86_64-linux-gnu/libclang*.so.* 2>/dev/null | sort -V | tail -1)}"
