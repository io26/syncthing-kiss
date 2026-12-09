#!/usr/bin/env bash
# Builds unmodified syncthing from source for Android and places the binaries
# where Gradle packages them as native libraries.
#
#   ./build-syncthing.sh <syncthing source dir> <version tag, e.g. v2.2.0>
#
# Needs Go and the Android NDK (ANDROID_NDK_HOME, or ANDROID_NDK_LATEST_HOME on GitHub runners).
set -euo pipefail

src=$(realpath "$1")
version=$2
out=$(realpath -m "$(dirname "$0")/src/main/jniLibs")
ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?set ANDROID_NDK_HOME}}
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
api=26 # keep in sync with minSdk

# abi:GOARCH:clang target triple
targets=(
    arm64-v8a:arm64:aarch64-linux-android
    armeabi-v7a:arm:armv7a-linux-androideabi
    x86_64:amd64:x86_64-linux-android
)

for t in "${targets[@]}"; do
    IFS=: read -r abi goarch triple <<<"$t"
    echo "::group::syncthing $version for $abi"
    mkdir -p "$out/$abi"
    (
        cd "$src"
        # -checklinkname=0: needed by the Android network interface library (wlynxg/anet).
        # -s: drop the ELF symbol table (Go stack traces don't need it).
        EXTRA_LDFLAGS="-checklinkname=0 -s" CGO_ENABLED=1 GOARM=7 go run build.go \
            -goos android -goarch "$goarch" \
            -cc "$toolchain/$triple$api-clang" \
            -version "$version" -no-upgrade \
            -build-out "$out/$abi/libsyncthing.so" \
            build syncthing
    )
    echo "::endgroup::"
done
