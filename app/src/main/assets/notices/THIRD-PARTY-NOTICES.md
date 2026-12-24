# 轻印 · 第三方组件

轻印的照片编辑器来自 OpenInstaCine 安卓照片调色定制版。保留[上游声明](UPSTREAM-NOTICES.md)及 [NOTICE](NOTICE)。上游清单也包含独立版没有打包的相机组件。

- [Spektrafilm for Android](https://github.com/thetechgeekko/Spektrafilm-android) by Akshay Sharma. GPLv3. 轻印通过 JNI 调用原生引擎处理照片像素，组合程序按 GPLv3 分发。 See [engine license](spektra/LICENSE) and [notices](spektra/NOTICE.md).
- Film modeling powered by [spektrafilm](https://github.com/andreavolpato/spektrafilm) (Andrea Volpato). [胶片及相纸配置](spektra/src/main/assets/spektra/profiles/) 随原生引擎提供，包含 Hanze Qiu 的黑白胶片和相纸数据。具体署名和许可见 [Spektrafilm Android 声明](spektra/NOTICE.md) 及各配置文件内的 metadata。
- 构图算法改编自 [DokaCam](https://github.com/Wen-jh/DokaCam)，见 [MIT 声明](app/src/main/assets/DokaCam-LICENSE.txt)。MediaPipe Tasks Vision 0.10.35 使用随包的[人脸及物体检测模型](app/src/main/assets/notices/models.txt)。美颜复用同一个 [Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) 进行人脸关键点检测，磨皮、肤色和局部变形算法在应用内实现。
- 画框和取色改编自 [photo_watermark](https://github.com/go-farther-and-farther/photo_watermark)，见 [MIT 声明](app/src/main/assets/photo_watermark-LICENSE.txt)。[字体许可](app/src/main/assets/)与[标志来源清单](app/src/main/assets/brands/SOURCES.md)随包保存。

品牌名称与标志归各自权利人所有。对外分发前请核对代码、字体、模型、品牌标志和数据的许可与署名要求。

## 从相机导出

- [NikonConnect-Android](https://github.com/LAMYW-code/NikonConnect-Android/tree/ceb7149) 的 PTP/IP 编解码、相机会话与媒体保存逻辑经裁剪改写，只读取相册和原片。Copyright (c) 2026 Nikon Connect Android contributors。见 [MIT 许可](app/src/main/assets/NikonConnect-LICENSE.txt)。
- Insta360 Luna Ultra 的蓝牙配对与相册协议改编自 [OpenCine](https://github.com/erik-sutton95/OpenCine/tree/80247e7/Android/insta360-luna) 与 [OpenInstaCine](https://github.com/erik-sutton95/OpenInstaCine/tree/ab5f946)，Apache 2.0。相关署名见 [NOTICE](NOTICE)，协议参考 luna-ai-cut 的 MIT 许可见 [上游声明](UPSTREAM-NOTICES.md)。

- Panasonic：从 [G9 Remote](https://github.com/PigHoush/g9-remote/tree/580dac62b4fb78969e9fda5c5bc21178bcdda788) 改编访问授权及 DLNA 相册读取，见 [MIT 许可](app/src/main/assets/notices/G9-Remote-MIT.txt)。另对照了 [libgphoto2 中 LUMIX 的 RAW/JPG 响应示例](https://github.com/gphoto/libgphoto2/blob/master/camlibs/lumix/lumix.c)，不包含其库或实现。
- Sony：将 [OpenAlpha](https://github.com/colealanroberts/OpenAlpha/tree/9ccdc115c436eba6f421468aebe224795050edbf) 的 XPushList 流程及 [ImagingEdge-Next](https://github.com/kalicyh/ImagingEdge-Next/tree/c12cecddf4570f9c82c358d2b59f67e85be978e3) 的目录分页和资源选择移植为 Kotlin。见 [OpenAlpha MIT](app/src/main/assets/notices/OpenAlpha-MIT.txt)、[ImagingEdge-Next MIT](app/src/main/assets/notices/ImagingEdge-Next-MIT.txt)。
- Fujifilm：从 [libfuji](https://github.com/petabyt/libfuji/tree/8b1f56bb28c822b76eb23ee168afd727be877904) 移植了 Wi-Fi 照片浏览和文件传输子集，见 [MIT 许可](app/src/main/assets/notices/libfuji-MIT.txt)。

## RAW 解码

使用 [LibRaw 0.22.3](https://github.com/LibRaw/LibRaw/tree/0.22.3) 的 [LGPL 2.1 许可](app/src/main/cpp/vendor/libraw/LICENSE.LGPL)。参见[版权声明](app/src/main/cpp/vendor/libraw/COPYRIGHT)及[集成说明](app/src/main/cpp/LIBRAW.md)。编译使用本仓库中的源码，无需在线拉取。可替换 `app/src/main/cpp/vendor/libraw/` 中的库源码并按 README 运行 Gradle 重新编译链接。

## 当前构建

- 上游 [OpenInstaCine](https://github.com/erik-sutton95/OpenInstaCine) 的 Apache 2.0 许可与署名见 [LICENSE-APACHE](LICENSE-APACHE) 和 [NOTICE](NOTICE)。轻印将安卓照片编辑器独立成应用，并改动了界面、相册、图像处理及导出。上游声明中的相机控制及串流模块不在本应用内。
- Kotlin、Kotlin Coroutines、AndroidX、Jetpack Compose、Material 3、MediaPipe Tasks Vision 使用 Apache 2.0 许可。[构建声明](app/build.gradle.kts) 记录直接依赖。使用 Gradle 的 `:app:dependencies --configuration compactRuntimeClasspath` 查看解析后的运行时依赖。
- 字体文件内的[版权信息](app/src/main/assets/notices/font-copyright.txt)与配套 OFL 文本一并保存。品牌 Logo 仅用于照片设备识别和水印，不代表品牌的授权或背书。标志来源清单不授予独立的商标或图形再分发权。
