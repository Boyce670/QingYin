[Back to QingYin](../README.en.md) · [中文指南](guide.zh-CN.md)

# QingYin user and build guide

Open the [QingYin 1.3.0 APK](https://github.com/Boyce670/QingYin/releases/download/v1.3.0/QingYin-1.3.0-arm64.apk) on **Android 10 or later (ARM64)** and follow the prompts. QingYin saves edits as new copies. All editing happens offline, and QingYin never uploads photos or face data.

QingYin follows your Android language preferences. The interface is available in English and Simplified Chinese, with English as the fallback. Switching languages does not change your saved captions or preset names.

## Edit your first photo

1. Tap **Choose a photo** → **Use system picker** for one image without gallery access. For RAW, use **⋯** → **Files** in the upper right.
2. In **Crop**, choose a ratio. Drag inside to move the box or drag edges to resize. Tap **Apply**.
3. Try **Presets** → **Soft Portrait** or **Land and Sea**. For manual control, choose a stock under **Film**, set **Film mix**, then open **Adjust**.
4. Hold to compare with the original. Tap for full screen. Double-tap to zoom or reset, pinch to zoom and drag to pan. Tap again to return.
5. Tap **Save copy** or, for RAW, **Save JPG**. Find the result in `Pictures/QingYin`.

To browse folders, tap **Allow photo access**. On Android 14 or later, you can limit access to selected photos. Use **Manage access** to change the selection. The system picker may download cloud photos.

## Photo stack

Choose **Photo stack** on the home screen, select a mode and add 2–9 photos via **Gallery** or **Files / RAW**. Select a thumbnail to move or remove it. Tap **Merge and edit**, then **Save JPG**.

- **Night stack** and **Super resolution** align small translations in same-size bursts. Use the sharpest frame first. For super resolution, take 6–9 handheld shots of a still scene without zooming or rotating. Duplicate frames cannot supply extra detail. The output doubles the working width and height, not necessarily the original dimensions.
- **Double exposure** offers normal, screen, multiply and soft light with adjustable opacity. **RGB split** maps three frames to the three color channels. **Time slices** uses vertical strips in selection order.
- For **Crowd removal**, keep the camera fixed and the background visible in a majority of shots. **Long exposure** averages the frames; **Light trails** and **Dark trails** keep the brightest or darkest channels. These modes and creative blends use a center crop, not automatic alignment.
- Check the output size before merging. Large photos are downsampled to fit the device. RAW files are developed to 8-bit sRGB before merging. The composite does not inherit source EXIF data.

## Transfer photos from a camera

Tap **Export from camera** and choose a brand. Set up your camera as shown below, tap **Search for cameras** and select it. If already connected, tap **Use current Wi-Fi**. No gallery access is required.

| Camera | Connection and compatibility |
| --- | --- |
| Nikon | Enable Wi-Fi under **Connect to smart device**. Select a network starting with `NIKON`. Enter the camera’s password if prompted. Requires PTP/IP at `192.168.1.1`. |
| Insta360 | Luna Ultra only. Enable Bluetooth and Wi-Fi, close other camera apps, approve pairing on the camera and accept the Wi-Fi prompt. Manual connection requires prior pairing. |
| Panasonic LUMIX | Choose **Remote Shooting and View** → **Direct**. Stay in playback and approve the connection. Requires cam.cgi/DLNA at `192.168.54.1`. Some bodies offer only JPG. |
| Sony | Choose **Send to Smartphone**, select photos and join the `DIRECT-` hotspot. Requires classic XPushList/DLNA at `192.168.122.1`. Cameras requiring Creators’ App are unsupported. **JPG · L** means a large, possibly resized JPEG. ARW availability varies. |
| Fujifilm | Enable **Wireless Communication**, allow photo browsing and confirm on the camera. Disable resizing for full resolution. Requires the wireless album at `192.168.0.1`. Mandatory Bluetooth or XApp handshakes are unsupported. |

Tests used simulated cameras. Firmware compatibility, pairing and hotspot prompts remain unverified on physical cameras.

Wi-Fi scans require precise location permission and location services. Older Android versions also require location access for Bluetooth scans. Grant Nearby devices access if prompted. QingYin neither reads your phone’s GPS position nor stores hotspot passwords. Use trusted hotspots only. LUMIX, Sony and Luna transfer files over HTTP.

### Select and export

Tap a thumbnail to preview, or use its top-right checkbox to select photos across pages. JPG and RAW files with the same base name in one folder share a tile. **Select loaded** selects only photos listed so far.

Choose JPG or RAW under **Preferred format**, then tap **Export**. QingYin remembers your choice. If a format is missing, accept alternatives or export only matches. While the list loads, you can cancel and wait for paired files.

Stay on the export screen. QingYin copies the camera’s files unchanged, including EXIF, up to 512 MiB each. JPGs go to `Pictures/QingYin` and RAW files to `Download/QingYin`. Disconnecting keeps completed files and discards partial transfers. Nothing is deleted from the camera.

## Convert RAW and edit a batch

After export, tap **Batch edit** to open the files just transferred. Tap **Edit remaining** to skip unreadable RAW files. Tap thumbnails to switch photos. Film, adjustments, frame, watermark and beauty settings apply across the batch. Each photo has its own crop, metadata and face detection.

Tap **Save JPG** to process photos sequentially. With no edits, only RAW files produce new copies. Pause with **Stop after this photo**. Resume with **Save JPG**.

[LibRaw](../app/src/main/cpp/LIBRAW.md) decodes sensor data, applies camera white balance and orientation, and converts to 8-bit sRGB SDR for editing. Embedded previews never substitute for RAW data. Support varies by camera, compression and available memory. Lossy JPEG DNGs and files requiring JPEG XL or the DNG SDK are unsupported. Emulator tests used one sample each of ARW, RW2, RAF, NEF, NRW and DNG (Ricoh GR).

Resize sources above 64 megapixels before editing. Preview zoom never changes output dimensions. Frames extend beyond the photo. RAW and batch copies use JPEG quality 96. Single transparent images retain transparency as PNG.

## Refine the look

- **Crop** — **Auto crop** applies immediately. Reopen **Crop** to fine-tune with one finger. Choose **Full photo** → **Apply** to undo just the crop.
- **Film** — Try Portra 400 for skin tones, Vision3 500T under tungsten lights or Tri-X 400 for monochrome. Switching film resets **Film mix** and clears preset adjustments you left unchanged. Manual adjustments carry over.
- **Adjust** — Lower **Highlights** for bright skies, then lift **Shadows** for foreground detail. The reset button beside each slider affects only that setting.
- **Beauty** — Wait for detection, then tap **Auto beauty**. Reduce **Smoothing** to preserve texture. Up to three faces share the settings. If detection misses someone, tap **Retry** or crop closer.

## Add a watermark and reuse settings

Under **Watermark** → **Styles**, disable **Pair frame** to keep your frame. Choose **Camera** before entering a caption, since switching styles replaces text, logo and layout. Changing **Details** resets individual fields, so customize **Content** afterward. Try **Auto logo** or choose a logo from **Templates** or **Custom**. Use **Layout** for alignment and **More** for fonts and outlines.

If camera details are missing, reopen the original through **Files**. Edited copies omit source EXIF. **GPS** is off by default. Enabling it prints embedded coordinates directly on the image.

- **Watermark** → **My watermarks** → **Save current watermark** preserves the watermark and frame. Applying it keeps your colors and restores the frame only when **Pair frame** is on.
- **Presets** → **Save preset** also stores film and adjustments. Applying a preset preserves the current crop and beauty settings. Tap the **Export ZIP** icon under **My presets**. Check captions and logos before sharing. ZIPs exclude photos, EXIF values and face data. On another device, choose **Presets** → **Import ZIP** → **Save**.

## Build from source

Use JDK 21. In Android SDK Manager, install SDK Platforms 36 and 37, NDK `28.2.13676358` and CMake `3.22.1`. Run the bundled Gradle Wrapper from the project root. Uncached dependencies require internet access.

```sh
./gradlew :app:testDebugUnitTest :app:assembleCompact --max-workers=4
```

On Windows, substitute `.\gradlew.bat` for `./gradlew`. For debugging, run `./gradlew :app:assembleDebug`.

The compact build shrinks code and resources and signs `app/build/outputs/apk/compact/app-compact.apk` with the local debug key. An in-place update of `com.boyce.guangjian` requires a matching signature.

## Licensing and credits

QingYin and Spektrafilm together ship under [GPLv3](../LICENSE). The upstream OpenInstaCine editor retains its [Apache 2.0 license](../LICENSE-APACHE) and [attribution](../NOTICE). See the [third-party notices](../THIRD-PARTY-NOTICES.md), [upstream notices](../UPSTREAM-NOTICES.md) and [required Spektrafilm attribution](../spektra/NOTICE.md).

> **Spektrafilm for Android** by **Akshay Sharma** — <https://github.com/thetechgeekko/Spektrafilm-android>
>
> Film modeling powered by **spektrafilm** (Andrea Volpato) — <https://github.com/andreavolpato/spektrafilm>
