<p align="center">
  <strong>简体中文</strong> · <a href="README.en.md">English</a>
</p>

<img src="docs/images/hero-zh.jpg" width="100%" alt="轻印 QingYin：从相机到手机，轻松出片。无线传图、RAW 调色、批量保存。">

<p align="center">
  <a href="https://github.com/Boyce670/QingYin/releases/download/v1.3.0/QingYin-1.3.0-arm64.apk"><img src="docs/images/install-zh.png" width="222" alt="下载轻印 1.3.0 Android APK"></a>
</p>

<p align="center">
  Android 10 及以上 · ARM64 · 64.7 MiB<br>
  <a href="https://github.com/Boyce670/QingYin/releases/latest">最新版本与校验值</a> ·
  <a href="https://github.com/Boyce670/QingYin/releases/download/v1.3.0/QingYin-1.3.0-source.zip">1.3.0 源码 ZIP</a> ·
  <a href="docs/guide.zh-CN.md">使用指南</a> ·
  <a href="docs/guide.zh-CN.md#从源码构建">从源码构建</a>
</p>

**轻印 QingYin** 是一款 Android 离线修图应用。可以从相机无线传图，也可以直接打开手机里的 RAW 或 JPG。选好胶片和画框后，轻印会为每张照片读取自己的相机型号、焦距和曝光参数，再把整组照片保存为 JPG 副本。

## 1.3.0 新增 · 多帧合成

把夜景连拍合成一张更干净的照片，或把日落叠进城市街景。首页点「多帧合成」，选 **2–9 张**照片，调整顺序，再点「合成并编辑」。可以直接保存 JPG，也可以继续调色、裁剪或加水印。

<a href="docs/images/stack-zh.png"><img src="docs/images/stack-zh.png" width="100%" alt="多帧合成：选择双重曝光，使用滤色叠加山湖落日和城镇，再添加暖白画册水印"></a>

| 想拍什么 | 可选模式 |
| --- | --- |
| 改善画质、减少干扰 | 多帧夜景、多帧超清、清空路人 |
| 玩转色彩与构图 | 双重曝光、三色分离、时间切片 |
| 记录运动 | 模拟慢门、光轨、暗部叠加 |

**超清怎么拍？** 对准静物手持连拍 6–9 张，保持焦距和方向一致。程序利用细微位移重建画面；采样不足会提示重拍。大图可能先缩小，合成前可查看实际输出尺寸。[九种玩法与拍摄建议](docs/photo-stack.md)

## 同一张 RAW，三种胶片

下面四张图来自同一份 Sony ILCE-7S 的 ARW。左上是解码后的基准图，其余三张只切换胶片，强度均为 100%。看屋顶的暖色、树影的层次和天空的色调，就能比较差异。

| 无胶片 · 基准图 | Gold 200 · 暖色 |
| :---: | :---: |
| ![未套用胶片的城镇风景](docs/images/film-original.jpg) | ![Gold 200 下的暖色屋顶与树影](docs/images/film-gold-200.jpg) |
| **Vision3 500T · 冷调** | **Tri-X 400 · 黑白** |
| ![Vision3 500T 下的蓝调街景](docs/images/film-vision3-500t.jpg) | ![Tri-X 400 下的黑白街景](docs/images/film-trix-400.jpg) |

10 款胶片由 **Spektrafilm** 在手机上实时渲染。长按照片查看原图，松手回到调色效果。想检查暗部细节，点照片进入全屏，再双指放大。[查看胶片选择与调整建议](docs/guide.zh-CN.md#胶片与调色)

## 让照片带上自己的拍摄信息

| 相机铭牌 | 旅途 | 电影剧照 |
| :---: | :---: | :---: |
| [![黑框上的 Sony 机型、快门和 ISO](docs/images/frame-camera.jpg)](docs/images/frame-camera.jpg) | [![林间小径与随色画框、题字及拍摄日期](docs/images/frame-journey.jpg)](docs/images/frame-journey.jpg) | [![海上落日与宽银幕画框](docs/images/frame-cinema.jpg)](docs/images/frame-cinema.jpg) |

点图可看大图。打开「水印 → 样式」即可套用，想保留已有画框，先关闭「搭配推荐画框」。还可以自定义 Logo、字体、字色和描边，保存为方案，连同自选 Logo 一起打包成 ZIP 分享。[水印与方案教程](docs/guide.zh-CN.md#画框与水印)

## 从选片到保存

<a href="docs/images/workflow-zh.png"><img src="docs/images/workflow-zh.png" width="100%" alt="选择相机品牌，在山湖落日图上预览 Gold 200 胶片（65%）和「暖白画册」水印"></a>

**修一张手机照片**：点「选择照片」。相册里找不到 RAW 时，从右上角「⋯ → 文件原图」打开。用「智能构图」自动取景，也可以手动拖动裁剪框。人像可使用一键美颜，或单独调整磨皮、肤色和五官。

**处理一组相机照片**：点「从相机导出」，连接相机后多选照片。同目录、同名的 JPG 和 RAW 只显示一次。选择优先格式，缺少时可以改用相机提供的另一种文件。导出完成后点「批量修改」，统一调色和水印，逐张裁剪，最后点「保存 JPG」。不套效果也可以直接将 RAW 批量转为 JPG。

- **文件位置**：JPG 和编辑副本在 `Pictures/QingYin`，RAW 原片在 `Download/QingYin`。不覆盖原片，不删除相机文件。
- **本机处理**：编辑无需联网，照片和人脸数据不上传。搜索和连接相机需要附近设备或定位权限，详见[连接与权限说明](docs/guide.zh-CN.md#权限与连接限制)。
- **RAW 解码**：内置 LibRaw，支持 NEF、NRW、DNG、RW2、ARW、RAF。编辑采用 8 位 sRGB SDR，JPG 质量 96。原图全尺寸保存上限为 6400 万像素，兼容性取决于机型、压缩方式和内存。

## 我的相机能连接吗？

| 品牌 | 机身入口 | 适用范围 |
| --- | --- | --- |
| Nikon 尼康 | 连接至智能设备 | Wi-Fi 热点，PTP/IP |
| Insta360 影石 | 机身确认蓝牙配对，再连接 Wi-Fi | 仅 Luna Ultra |
| Panasonic 松下 | 遥控拍摄与查看 → 直接连接 | LUMIX 回放模式，部分机型仅提供 JPG |
| Sony 索尼 | 发送到智能手机 | 传统 Wi-Fi 传输，不含 Creators’ App 专用模式 |
| Fujifilm 富士 | 无线通信 → 手机浏览照片 | 不含必须通过 XApp 或蓝牙交接的机型 |

**相机能传什么文件，和手机能解码什么文件，是两件事。** 无线传输已用模拟相机验证，尚未逐款实机测试。若相机只提供 JPG，仍可用读卡器将 RAW 复制到手机再打开。[各品牌连接步骤](docs/guide.zh-CN.md#从相机导出)

遇到连接问题，欢迎[提交 Issue](https://github.com/Boyce670/QingYin/issues/new)。请写明机型、固件、手机、Android 版本和失败步骤，勿附热点密码、序列号或私人照片。

## 开源与致谢

[GPLv3](LICENSE) · [第三方组件及许可](THIRD-PARTY-NOTICES.md) · [上游署名](NOTICE) · [样片来源与渲染参数](docs/samples.md)

轻印的编辑器基于 [OpenInstaCine](https://github.com/erik-sutton95/OpenInstaCine)，保留其 [Apache 2.0 许可](LICENSE-APACHE)。轻印与各相机厂商无隶属关系。

> **Spektrafilm for Android** by **Akshay Sharma** — <https://github.com/thetechgeekko/Spektrafilm-android>
>
> Film modeling powered by **spektrafilm** (Andrea Volpato) — <https://github.com/andreavolpato/spektrafilm>
