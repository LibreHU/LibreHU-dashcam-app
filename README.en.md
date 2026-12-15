# LibreHU Dashcam

Dashcam for LibreHU head units (Jancar UJC201 / Autochips AC8257, Android 9): several cameras at once, loop
recording, protected clips, text overlay, sound, racing dashboard. Français : [README.md](README.md).

- **Several cameras at once**, set up by the user (USB UVC cameras and cameras seen by Android: built-in, vendor AHD /
  CVBS); each with its name, size, frame rate, mode and sound; a camera that goes away is picked up again.
- **USB cameras, two modes**: **MJPEG copy** (frames kept as they are in **AVI** with PCM sound: almost no CPU, big
  files, text as `.srt` subtitles only) or **H.264 + text** (GPU: flip, mirror, **text overlay**, live preview; then
  the hardware encoder into **MPEG-TS** with AAC sound, files 3-5× smaller). Android cameras always use H.264.
- **MPEG-TS** instead of MP4: a file cut by a power loss (accident) plays up to its last picture; synced every 2 s.
- **Overlay**: date and time, **speed** (GPS, or the car: OBD-II or CAN through LibreHU-service), **GPS position**
  (coordinates, or the address with internet), camera name, **own text**, engine values, G-force meter; each with its
  **place**, **colour** and size.
- **Sound**: the USB camera's microphone when there is one, else the head unit's.
- **Loop** of 1-10 min segments shared by all cameras (`<date>_<camera>.ts|avi`), oldest deleted to keep the chosen
  free space, **estimate** of the hours of loop. **Protect** (button, notification, intent
  `org.librehu.dashcam.action.PROTECT`): current and previous segment of every camera move to `Protected/`.
- **Start with the ignition** (LibreHU-service) or at start-up; after the ignition goes off: stop now, after 1 / 5 /
  15 min, or never. **Never stopped**: foreground service, watchdog alarm, root battery whitelist; QuickBoot whitelist
  check on the stock ROM (« QuickBoot whitelist » zip v2). Toasts for what the user needs to know (alerts such as
  storage almost full or a missing camera permission are always shown).
- **Safe gestures**: **Stop** needs a second tap within 4 s (Protect comes first); deleting a video too, and a
  protected video must be released first. While recording, a camera, storage or microphone change restarts the cameras
  once, 1.5 s after the last choice. **Permissions** are asked from the Live screen with their reason, and open Android's
  app settings once refused for good.
- **Racing**: speed, up to 6 engine values from OBD-II and / or CAN, **G-force meter** (head unit or external
  accelerometer, or computed from speed and GPS heading) with trail, peaks and calibration.
- Built-in player (Media3 for TS / MP4, own MJPEG AVI player with sound). Car UI following LibreHU Launcher's theme
  (modern ≈ Android Auto), 76 dp targets, key focus, TalkBack labels and states, **20 languages**.

Screenshots (1280 × 720, the head unit's display; French UI, no camera plugged in; taken by the screenshot CI of
[LibreHU-OTA-app](https://github.com/LibreHU/LibreHU-OTA-app) on an Android 11 emulator). Every page:
[site gallery](https://librehu.github.io/screenshots/dashcam.html).

| | |
|---|---|
| ![Live](docs/screenshots/live.png) | ![Videos](docs/screenshots/videos.png) |
| Live: preview, Record, loop length and free space | Videos: all or protected |
| ![Racing](docs/screenshots/racing.png) | ![Settings](docs/screenshots/settings.png) |
| Racing: speed, G-force meter, engine values (OBD-II / CAN) | Settings |
| ![Text in the image](docs/screenshots/settings-overlay.png) | ![Recording and storage](docs/screenshots/settings-recording.png) |
| Text in the image | Recording and storage |

Videos: `Android/data/org.librehu.dashcam/files/DashCam/` on the chosen volume (internal, SD card or USB drive).

Known limits (to check on a unit): USB 2.0 bandwidth and the SoC's number of H.264 encoders cap the cameras at once;
H.264 mode of a USB camera decodes each MJPEG frame on the CPU (prefer 720p / 15-20 fps with several cameras);
ignition and car speed need an up-to-date LibreHU-service.

Release APK with R8 (code and resources shrunk, no obfuscation), only the app's 20 languages, no dependency block.
Signed with the **new LibreHU apps key (2026)**: see [docs/SIGNING.md](docs/SIGNING.md).

GNU AGPL v3 + additional terms. Based on LibreHU – https://github.com/LibreHU
