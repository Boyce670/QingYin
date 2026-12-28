<p align="center">
  <a href="README.md">简体中文</a> · <strong>English</strong>
</p>

<img src="docs/images/hero-en.jpg" width="100%" alt="QingYin: Camera to phone. RAW to JPG. Offline photo editor for Android, showing Gold 200 on a seaside photo.">

<p align="center">
  <a href="https://github.com/Boyce670/QingYin/releases/download/v1.3.0/QingYin-1.3.0-arm64.apk"><img src="docs/images/install-en.png" width="222" alt="Download QingYin 1.3.0 APK for Android"></a>
</p>

<p align="center">
  Android 10+ · ARM64 · 64.7 MiB<br>
  <a href="https://github.com/Boyce670/QingYin/releases/latest">Latest release and checksums</a> ·
  <a href="https://github.com/Boyce670/QingYin/releases/download/v1.3.0/QingYin-1.3.0-source.zip">1.3.0 source ZIP</a> ·
  <a href="docs/guide.en.md">User guide</a> ·
  <a href="docs/guide.en.md#build-from-source">Build from source</a>
</p>

**QingYin (轻印)** is an offline Android photo editor. Transfer photos over Wi-Fi from a supported camera or open a RAW or JPEG on your phone. Apply a film look and a frame to a whole shoot, then save JPEG copies with each photo’s own camera model, focal length and exposure settings.

## New in 1.3.0 · Photo stack

Reduce noise in a night scene or blend a sunset into a cityscape. Choose **Photo stack** on the home screen, select **2–9 photos**, arrange the frames and tap **Merge and edit**. Save a JPEG right away or keep editing the composite.

<a href="docs/images/stack-en.png"><img src="docs/images/stack-en.png" width="100%" alt="Photo stack: select Double exposure, blend a sunset with a townscape using Screen, then apply the Paper watermark"></a>

| What to try | Modes |
| --- | --- |
| Clean up a scene | Night stack, Super resolution, Crowd removal |
| Mix colors and compositions | Double exposure, RGB split, Time slices |
| Capture motion | Long exposure, Light trails, Dark trails |

**For super resolution**, take 6–9 handheld shots of a still subject without rotating or zooming. QingYin uses tiny shifts between frames to reconstruct detail and warns you if there is too little variation. Large files may be downsampled. Check the output size before merging. [How to shoot for each mode](docs/guide.en.md#photo-stack)

## One RAW file, three film stocks

These four views come from one Sony ILCE-7S ARW file. The top left shows the decoded photo with no film applied. The other three use 100% film mix with no manual adjustments. Compare the rooftops, the deep shadows in the trees and the color of the sky.

| No film · Reference | Gold 200 · Warm |
| :---: | :---: |
| ![Townscape before film simulation](docs/images/film-original.jpg) | ![Gold 200 brings out warmth in the roofs](docs/images/film-gold-200.jpg) |
| **Vision3 500T · Cool** | **Tri-X 400 · Monochrome** |
| ![Cool daylight tones with Vision3 500T](docs/images/film-vision3-500t.jpg) | ![Black-and-white townscape with Tri-X 400](docs/images/film-trix-400.jpg) |

**Spektrafilm** renders all 10 film stocks on your phone in real time. Hold the photo to see the original. Tap for full screen, then pinch to inspect the details. [Film and adjustment tips](docs/guide.en.md#refine-the-look)

## Put the camera settings in the frame

| Camera | Journey | Cinema |
| :---: | :---: | :---: |
| [![Black frame with Sony model, shutter speed and ISO](docs/images/frame-camera.jpg)](docs/images/frame-camera.jpg) | [![Nature trail with a tinted border, caption and capture date](docs/images/frame-journey.jpg)](docs/images/frame-journey.jpg) | [![Sunset over water in a widescreen frame](docs/images/frame-cinema.jpg)](docs/images/frame-cinema.jpg) |

Open any example for a closer look. Choose **Watermark → Styles** to get started. Turn off **Pair frame** to keep your current border. Customize the logo, font, color and outline, then share the preset as a ZIP with your custom logo included. [Watermarks and presets](docs/guide.en.md#add-a-watermark-and-reuse-settings)

## Edit one photo or a whole shoot

<a href="docs/images/workflow-en.png"><img src="docs/images/workflow-en.png" width="100%" alt="Choose a camera brand, preview Gold 200 at 65%, and try the Paper watermark on a mountain sunset illustration."></a>

**From your phone:** Tap **Choose a photo**. If a RAW file is missing from the gallery, use **⋯ → Files**. Try **Auto crop** or drag the crop handles yourself. For portraits, use **Auto beauty** or adjust skin smoothing, tone and facial features individually.

**From a camera:** Tap **Export from camera**, connect and select photos. Matching RAW and JPG files in the same folder share a tile. Choose the preferred format and review alternatives for any missing files. After transfer, tap **Batch edit** to share a look and watermark across the batch. Crop each photo separately, then tap **Save JPG**. To convert RAW files directly, leave the adjustments untouched.

- **Storage:** Find JPEGs and edited copies in `Pictures/QingYin`, and original RAW files in `Download/QingYin`. QingYin never overwrites the source or deletes files on the camera.
- **Privacy:** Photos and face data stay on the device. Camera discovery may require nearby devices or location access. [Connection and permission details](docs/guide.en.md#transfer-photos-from-a-camera)
- **RAW:** LibRaw decodes NEF, NRW, DNG, RW2, ARW and RAF files for editing in 8-bit sRGB SDR. JPEG quality is 96. Full-resolution export supports sources up to 64 MP, subject to compression, model and available memory.

## Can I connect my camera?

| Brand | On the camera | Connection mode |
| --- | --- | --- |
| Nikon | Connect to smart device | Wi-Fi hotspot with PTP/IP |
| Insta360 | Approve Bluetooth pairing, then join Wi-Fi | Luna Ultra only |
| Panasonic LUMIX | Remote Shooting and View → Direct | Playback mode. Some bodies offer only JPG. |
| Sony | Send to Smartphone | Classic Wi-Fi transfer, not Creators’ App-only modes |
| Fujifilm | Wireless Communication → photo browsing | No mandatory XApp or Bluetooth handover |

**Wireless transfer and local RAW decoding are separate.** Transfer tests used simulated cameras, not physical bodies. If your camera only offers JPEGs over Wi-Fi, you can still copy the RAW files to your phone with a card reader. [Brand-specific setup](docs/guide.en.md#transfer-photos-from-a-camera)

[Report a connection issue](https://github.com/Boyce670/QingYin/issues/new) with your camera model, firmware, phone, Android version and the step that failed. Leave out passwords, serial numbers and private photos.

## License and credits

[GPLv3](LICENSE) · [Third-party notices](THIRD-PARTY-NOTICES.md) · [Attribution](NOTICE) · [Sample photos and settings](docs/samples.md)

QingYin builds on the [OpenInstaCine](https://github.com/erik-sutton95/OpenInstaCine) Android editor and retains its [Apache 2.0 license](LICENSE-APACHE). This project is independent of the camera manufacturers.

> **Spektrafilm for Android** by **Akshay Sharma** — <https://github.com/thetechgeekko/Spektrafilm-android>
>
> Film modeling powered by **spektrafilm** (Andrea Volpato) — <https://github.com/andreavolpato/spektrafilm>
