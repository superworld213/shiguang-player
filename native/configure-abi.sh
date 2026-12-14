#!/usr/bin/env bash
set -eu
abi=$1
case "$abi" in
 arm64-v8a) arch=aarch64; target=aarch64-linux-android ;;
 armeabi-v7a) arch=arm; target=armv7a-linux-androideabi ;;
 x86_64) arch=x86_64; target=x86_64-linux-android ;;
esac
mkdir -p "$abi"
cd "$abi"
if ! test -f ffbuild/config.mak; then
bash ../ffmpeg-8.1.4/configure --enable-cross-compile --target-os=android --arch=$arch --cc="clang --target=${target}26" --cxx="clang++ --target=${target}26" --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip --nm=llvm-nm --host-cc="clang --target=x86_64-linux-android26" --disable-autodetect --disable-everything --disable-asm --disable-doc --disable-programs --disable-debug --disable-network --disable-avdevice --disable-avfilter --disable-swscale --disable-encoders --disable-muxers --disable-protocols --disable-parsers --enable-pic --enable-small --enable-swresample --enable-demuxer=asf --enable-decoder=wmav1,wmav2,wmapro,wmalossless,wmavoice --extra-cflags="-Oz -ffunction-sections -fdata-sections" 
fi
make -j5 libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a
