#!/usr/bin/env bash
# Optional. The Gradle project already includes the resulting Android shared libraries.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK 27.1.12297006}"
case "$(uname -s)" in
  Linux*) host=linux-x86_64 ;;
  Darwin*) host=darwin-x86_64 ;;
  MINGW*|MSYS*|CYGWIN*) host=windows-x86_64; ANDROID_NDK_HOME="$(cygpath -u "$ANDROID_NDK_HOME")" ;;
  *) echo "Unsupported build host" >&2; exit 1 ;;
esac
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin:$PATH"
command -v make
command -v clang
mkdir -p build
cd build
if ! test -f ffmpeg-8.1.4/configure; then tar -xf ../ffmpeg-8.1.4.tar.xz; fi
for abi in arm64-v8a armeabi-v7a x86_64; do
    bash ../configure-abi.sh "$abi"
done
bash ../link.sh
