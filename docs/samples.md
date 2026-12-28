[简体中文](../README.md) · [English](../README.en.md)

# 样片与渲染参数 · Sample photos and settings

胶片对照和水印示例的三张基础照片来自 [raw.pixls.us](https://raw.pixls.us/#repo) 的 [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) 样本。这里只展示轻印处理后的缩小图，不分发原始 RAW。可在样本库按编号查找原片。

The three photographs below are CC0 samples from raw.pixls.us. The documentation includes reduced renders, not the source RAW files. Use the catalog IDs to find the originals.

| ID | 机型 · Camera | 格式 · Format | 场景 · Subject |
| --- | --- | --- | --- |
| 1581 | Sony ILCE-7S | ARW | 城镇 · Townscape |
| 1325 | Nikon D90 | NEF | 林间小径 · Woodland path |
| 3381 | Nikon COOLPIX P1000 | NRW | 海上落日 · Sunset |

## 制作过程 · How to reproduce

图像在 Android 模拟器里由 [轻印 v1.2.0](https://github.com/Boyce670/QingYin/tree/v1.2.0) 的 LibRaw 解码器、Spektrafilm 胶片引擎和画框水印模块渲染。对照组均使用同一张解码图，未额外调整曝光、色温、对比度、饱和度、高光或阴影。画框样例使用样式自带的推荐画框。网页配图只做了缩放和压缩。

QingYin v1.2.0 rendered the examples on an Android emulator using its LibRaw, Spektrafilm and watermark code. The comparison starts with one decoded image. All six manual adjustments remain at zero. The watermark examples use their paired frames. The output files were resized and compressed for the web.

| 图示 · Example | ID | 胶片 · Film mix | 样式 · Mark |
| --- | --- | --- | --- |
| [基准图 · Reference](images/film-original.jpg) | 1581 | Off | — |
| [暖色 · Warm](images/film-gold-200.jpg) | 1581 | Gold 200 · 100% | — |
| [冷调 · Cool](images/film-vision3-500t.jpg) | 1581 | Vision3 500T · 100% | — |
| [黑白 · Monochrome](images/film-trix-400.jpg) | 1581 | Tri-X 400 · 100% | — |
| [相机铭牌 · Camera](images/frame-camera.jpg) | 1581 | Gold 200 · 80% | Camera |
| [旅途 · Journey](images/frame-journey.jpg) | 1325 | Pro 400H · 80% | Journey |
| [电影剧照 · Cinema](images/frame-cinema.jpg) | 3381 | Vision3 500T · 75% | Cinema |

## 界面展示 · App screenshots

[中文](images/workflow-zh.png)和[英文](images/workflow-en.png)三联图截自轻印 1.2.1 的浅色模式。左图为品牌选择页，不代表真机连接测试。中图和右图使用同一张山湖落日测试插画，分别展示 Gold 200（65%）和「暖白画册」水印，未叠加两种效果。

The [Chinese](images/workflow-zh.png) and [English](images/workflow-en.png) screenshots show QingYin 1.2.1 in light mode. The camera picker does not indicate a tested connection. The other two screens show separate previews of Gold 200 at 65% and the Paper watermark on the same sunset illustration.

## 多帧合成 · Photo stack

[中文](images/stack-zh.png)与[英文](images/stack-en.png)截图使用轻印 1.3.0 的「双重曝光」。以城镇样片（#1581 的缩小测试图）为底，滤色叠加山湖落日插画，强度约 60%，最后选择「暖白画册」水印。

The [Chinese](images/stack-zh.png) and [English](images/stack-en.png) screenshots show Double exposure in QingYin 1.3.0. A reduced test image of the townscape (#1581) is blended with the sunset illustration using Screen at about 60% opacity, then framed with the Paper watermark.

## 封面 · Cover

封面使用轻印的浅色编辑界面，栈桥照片套用 Gold 200（65%）。左右两侧是独立的装饰配图，不是同一照片的调色对比。封面保留了 Android 顶部状态栏，裁去了底部导航栏。

The phone shows the light editor with Gold 200 at 65% on the jetty photo. The two background prints are separate photographs, not a before-and-after comparison. The cover retains the Android status bar and crops out the bottom navigation bar.

| 封面素材 · Photo | 来源 · Source | 授权 · License |
| --- | --- | --- |
| 海边栈桥 · Jetty | [Pixel.la Free Stock Photos, Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Jetty-landing-stage-sea-ocean-1_%2823957075449%29.jpg) | CC0 1.0 |
| 海岸 · Wallabi Beach | [JaredMcKenzie, Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Wallabi_Beach_1.jpg) | CC0 1.0 |
| 白花 · White blossoms | [raw.pixls.us #1392](https://raw.pixls.us/#repo) · Panasonic DC-FZ82, cropped JPEG preview | CC0 1.0 |
