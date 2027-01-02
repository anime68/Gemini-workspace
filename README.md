# Donghua Cut Studio (Android)

Multi-track mobile video editor built with **Kotlin**, **Jetpack Compose (Material 3)**, **Media3 ExoPlayer**, and **FFmpegKit 8.1.9 Full GPL** (upgraded from `DonghuaCutStudio-Android-v9.0.0.zip` / `versionName 9.2.1`).

## Features
- **Home & Auto-Save Projects:** Create new `16:9`, `9:16`, or `1:1` projects, import `sample-sheet.json` drafts, and reopen auto-saved timelines.
- **Media Relinking:** Relink RAW video, voice-over/BGM/SFX audio, and bulk-link PNG overlay cards from a folder or ZIP archive via Android Storage Access Framework (SAF).
- **Multi-Track Timeline Editor:** Filmstrip thumbnails (`ThumbnailCache`), waveform rendering (`WaveformCache`), separate `VO`/`BGM`/`SFX` audio lanes, live TextureView preview (`Media3 ExoPlayer` + `PreviewFxMapper`), trim handles, split/ripple delete, keyframes with easing presets, color filters, transitions, effects, crop/rotate/mirror, and SRT caption import/export.
- **In-App Proxy & Export:** Hardware-friendly `640x368` proxy generation (`ProxyGenerator`) and full-resolution FFmpeg export saved via Scoped Storage (`MediaStore`).
- **Bundled Bengali Typography:** `HindSiliguri` and `NotoSansBengali` regular/bold fonts bundled in `app/src/main/assets/fonts/`.

## Platform Updates
- Migrated build setup to **AGP 9.1.1**, **Gradle 9.3.1**, **Kotlin 2.2.21**, and **Android SDK 36**.
- Added edge-to-edge display support (`enableEdgeToEdge()`), `WindowInsets.safeDrawing`, and `BackHandler` navigation.
- Removed unused broad storage permissions in favor of zero-permission SAF pickers and Scoped Storage `MediaStore`.
- Generated a custom adaptive launcher icon across all mipmap densities.

## Notes on Companion Archives
The original repository (`anime68/Gemini-workspace`) also contained two separate standalone Android app ZIP archives (`DonghuaOCRStudio-Android.zip` for offline ML Kit/ONNX subtitle OCR + forced alignment and `DonghuaProxyStudio-Android.zip` for standalone Media3 Transformer proxy rendering). They were not merged into this project because `DonghuaOCRStudio` uses `ffmpeg-kit-min` which conflicts with `ffmpeg-kit-full-gpl`, while `DonghuaCutStudio` already includes built-in proxy generation (`ProxyGenerator`).