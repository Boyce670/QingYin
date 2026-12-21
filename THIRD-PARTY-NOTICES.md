# 轻印 · 第三方组件

轻印的照片编辑器来自 OpenInstaCine 安卓照片调色定制版。保留[上游声明](UPSTREAM-NOTICES.md)及 [NOTICE](NOTICE)。上游清单也包含独立版没有打包的相机组件。

- [Spektrafilm for Android](https://github.com/thetechgeekko/Spektrafilm-android) by Akshay Sharma. GPLv3. 轻印通过 JNI 调用原生引擎处理照片像素，组合程序按 GPLv3 分发。 See [engine license](spektra/LICENSE) and [notices](spektra/NOTICE.md).
- Film modeling powered by [spektrafilm](https://github.com/andreavolpato/spektrafilm) (Andrea Volpato). [胶片及相纸配置](spektra/src/main/assets/spektra/profiles/) 随原生引擎提供，包含 Hanze Qiu 的黑白胶片和相纸数据。具体署名和许可见 [Spektrafilm Android 声明](spektra/NOTICE.md) 及各配置文件内的 metadata。
- 构图算法改编自 [DokaCam](https://github.com/Wen-jh/DokaCam)，见 [MIT 声明](app/src/main/assets/DokaCam-LICENSE.txt)。MediaPipe Tasks Vision 0.10.35 使用随包的[人脸及物体检测模型](app/src/main/assets/notices/models.txt)。美颜复用同一个 [Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) 进行人脸关键点检测，磨皮、肤色和局部变形算法在应用内实现。
- 画框和取色改编自 [photo_watermark](https://github.com/go-farther-and-farther/photo_watermark)，见 [MIT 声明](app/src/main/assets/photo_watermark-LICENSE.txt)。[字体许可](app/src/main/assets/)与[标志来源清单](app/src/main/assets/brands/SOURCES.md)随包保存。

品牌名称与标志归各自权利人所有。对外分发前请核对代码、字体、模型、品牌标志和数据的许可与署名要求。

## 当前构建

- 上游 [OpenInstaCine](https://github.com/erik-sutton95/OpenInstaCine) 的 Apache 2.0 许可与署名见 [LICENSE-APACHE](LICENSE-APACHE) 和 [NOTICE](NOTICE)。轻印将安卓照片编辑器独立成应用，并改动了界面、相册、图像处理及导出。上游声明中的相机控制及串流模块不在本应用内。
- Kotlin、Kotlin Coroutines、AndroidX、Jetpack Compose、Material 3、MediaPipe Tasks Vision 使用 Apache 2.0 许可。[构建声明](app/build.gradle.kts) 记录直接依赖。使用 Gradle 的 `:app:dependencies --configuration compactRuntimeClasspath` 查看解析后的运行时依赖。
- 字体文件内的[版权信息](app/src/main/assets/notices/font-copyright.txt)与配套 OFL 文本一并保存。品牌 Logo 仅用于照片设备识别和水印，不代表品牌的授权或背书。标志来源清单不授予独立的商标或图形再分发权。
