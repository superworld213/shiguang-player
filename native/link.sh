#!/usr/bin/env bash
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(pwd)"
for abi in x86_64 arm64-v8a armeabi-v7a; do
 case "$abi" in
 arm64-v8a) target=aarch64-linux-android ;;
 armeabi-v7a) target=armv7a-linux-androideabi ;;
 x86_64) target=x86_64-linux-android ;;
 esac
 dest="$root/app/src/main/jniLibs/$abi"
 mkdir -p "$dest"
 cd "$work/$abi"
 clang --target=${target}26 -D_FILE_OFFSET_BITS=64 -O2 -fPIC -shared -I. -I../ffmpeg-8.1.4 "$root/native/wma.c" -Wl,--gc-sections,--exclude-libs,ALL,-z,max-page-size=16384,-soname,libshiguang_wma.so,--no-undefined -Wl,--start-group libavformat/libavformat.a libavcodec/libavcodec.a libavutil/libavutil.a libswresample/libswresample.a -Wl,--end-group -llog -lm -latomic -o "$dest/libshiguang_wma.so"
 llvm-strip --strip-unneeded "$dest/libshiguang_wma.so"
done
