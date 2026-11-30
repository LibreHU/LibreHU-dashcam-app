# LibreHU Dashcam

Dashcam for LibreHU head units (Jancar UJC201 / Autochips AC8257, Android 9): loop recording, protected clips, GPS
track. Français : [README.md](README.md).

- **USB (UVC) cameras** read through V4L2 (same code as LibreHU-service's rear view); MJPEG frames copied as they are
  into **AVI** files: no decoding, no re-encoding. YUYV-only cameras are converted to JPEG at 10 fps.
- **Android (Camera2) cameras**: built-in or vendor AHD / CVBS cameras, **H.264 MP4** with the hardware encoder.
- **Loop**: 1, 3 or 5 min clips; the oldest are deleted to keep 1, 2 or 5 GB free; protected clips never.
- **Protect**: big button, notification, or the `org.librehu.dashcam.action.PROTECT` intent (map it to a steering
  wheel key with LibreHU BtnRemap): the current and previous clips move to `Protected/`.
- **GPS**: `.srt` (date, speed, position each second, shown as subtitles) and `.gpx` next to each clip.
- **Built-in player** for MJPEG AVI (Android has none) and MP4. Auto start at boot. Car-sized UI (76 dp targets).
- **20 languages**: the 18 of Open Headunit, plus French and English.

Release APK with R8 (code and resources shrunk, no obfuscation), only the app's 20 languages, no dependency block.

Videos: `Android/data/org.librehu.dashcam/files/DashCam/` on the chosen volume (internal, SD card or USB drive).

Status: v1, **not yet tested on a head unit**. No date burnt into the picture (.srt instead), no audio, no preview for
Camera2 cameras. Signed with the **new LibreHU apps key (2026)**: see [docs/SIGNING.md](docs/SIGNING.md).

GNU AGPL v3 + additional terms. Based on LibreHU – https://github.com/LibreHU
