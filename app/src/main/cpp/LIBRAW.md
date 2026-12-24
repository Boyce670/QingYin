# LibRaw 0.22.3

The sources in `vendor/libraw` come from the official LibRaw 0.22.3 release
(`LibRaw-0.22.3.tar.gz`, SHA-256
`7edf96c5b70cff88980a02ab0fc8af125cb6a4a377985573c654439d9d02355c`).
Copyright (C) 2008-2025 LibRaw LLC. This build uses the LGPL 2.1 option.
See [COPYRIGHT](vendor/libraw/COPYRIGHT) for additional authors and license
notices, [LICENSE.LGPL](vendor/libraw/LICENSE.LGPL) for the license and
[LICENSE.CDDL](vendor/libraw/LICENSE.CDDL) for the upstream alternative.

The vendored files are unchanged. The subset includes the headers and C++
sources from the release Makefile.am decoder list, omitting the C wrapper,
external SDK integration, ICC profile application, camera list, thumbnail
unpacking and standalone TIFF writer. RawImage.cpp adapts the white point
and orientation calculations from LibRaw's memory and file writers.

The CMake target `qingyin_raw` links the internal `raw_engine` archive into
`libqingyin_raw.so`. Rebuild with CMake 3.22.1, the Android NDK toolchain,
`ANDROID_STL=c++_shared`, the app ABI and API level. The build uses system
zlib and jnigraphics. It includes LibRaw's lossless JPEG decoding. Lossy
JPEG DNGs and files requiring optional JPEG, JPEG XL, DNG SDK or RawSpeed
decoders are outside this build.

The JNI methods are name-bound to
`com.boyce.guangjian.grading.RawDecoder`. Keep the class and native method
names when shrinking. A file descriptor path must remain readable and
seekable until decode returns.
