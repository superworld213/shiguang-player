# WMA 解码模块

正常使用 Android Studio 构建时直接打包 app/src/main/jniLibs 下的动态库，无需安装 CMake 或重新编译 FFmpeg。

- FFmpeg 8.1.4 原版源码随附于 ffmpeg-8.1.4.tar.xz，来源见 [官方发布目录](https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz)。SHA-256 为 8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac。
- 使用 LGPL 2.1 或更高版本配置，未启用 GPL、nonfree、网络、命令行工具、编码器或第三方库。许可证与版权信息见 COPYING.LGPLv2.1、FFmpeg-LICENSE.md 及归档内源码。
- 编译 ASF 解复用器及 wmav1、wmav2、wmapro、wmalossless、wmavoice 解码器。JNI 将文件描述符映射到自定义 AVIO，通过 libswresample 输出 44.1 kHz 双声道 16 位 PCM，交由 Android AudioTrack 播放。未修改 FFmpeg 上游源码。
- 如要替换或修改解码模块，使用 JDK 17、Android NDK 27.1.12297006、Bash、GNU Make、tar 和 xz。设置 ANDROID_NDK_HOME 指向 NDK 根目录。Windows 可用 Git Bash 加 MSYS2 make，先保证 make 在 PATH 内。进入 native 执行 `bash rebuild.sh`。首次执行把源码解包至 native/build/ffmpeg-8.1.4，后续可以直接修改此源码并再次执行脚本。如修改 configure 选项，使用新的构建目录重新配置。
- 完整的 JNI 源码 wma.c、编译参数 configure-abi.sh 和链接参数 link.sh 均已包含。重编后返回工程根目录运行 Gradle，可将替换后的共享库打包。不同签名无法覆盖旧安装，请避免误删自己的播放数据。
