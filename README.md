# Voice Sticker Studio

Offline-first Android Voice Sticker Creator built with **Kotlin**, **Jetpack Compose (Material 3)**, **Room**, **DataStore**, **MediaCodec / AudioRecord / AudioTrack**, and **official WhatsApp Sound Stickers** integration.

## Features
- **Zero-permission visual imports:** Gallery (`PickVisualMedia`), GIF / WebP / PNG / JPG / MP4 (`OpenDocument`), and Camera capture (`TakePicture` + `FileProvider`). MP4 video imports extract both a poster frame and the embedded audio track automatically.
- **Advanced Aspect Ratio Engine:** Supports `1:1`, `4:3`, `3:4`, `16:9`, `9:16`, `3:2`, `2:3`, `21:9`, and Custom width × height (64–2048 px) with `Fit`, `Fill`, `Original`, and explicit `Stretch` modes. Internal editor canvas dimensions are kept separate from WhatsApp's required `512 × 512` export output (transparent padding by default, optional crop).
- **Audio Studio (Max 10.00s):** Live `AudioRecord` microphone recording (pause, resume, stop, replay, delete & re-record), multi-format audio import (MP3, WAV, AAC, M4A, OGG, FLAC, MP4 audio), interactive drag-to-trim waveform, exact millisecond counter (`00:07.35 / 00:10.00`), volume gain, fade-in, fade-out, peak normalization, and leading/trailing silence removal.
- **Official WhatsApp Sound Stickers Export:** Spec-compliant `StickerContentProvider` exposing the optional `sticker_sound_file_name` column, strict pre-export validation (`512×512` WebP ≤ 100 KB, `96×96` tray icon PNG ≤ 50 KB, 3–30 stickers/pack, no static/animated mixing, `.opus` or `edts`-free `.m4a` ≤ 10.00s and ≤ 256 KB), honest `ENABLE_STICKER_PACK` import result reporting, and portable `.zip` archive export.
- **Complete Local Library & Privacy:** Room database + DataStore preferences, search/filter/sort, pack management with drag/button reordering, undo/redo/reset, dark/light/system themes, zero ads, zero trackers, zero cloud uploads.

## Project Structure
- `app/src/main/java/com/example/core/common/` — Aspect ratio engine, time formatting, filename safety
- `app/src/main/java/com/example/core/audio/` — PCM buffer, WAV codec, DSP processor, MediaCodec decoder, AudioRecord engine, AudioTrack preview, Ogg/Opus muxer, AAC/M4A encoder + `edts` box stripper
- `app/src/main/java/com/example/core/image/` — Sampled bitmap decoding, EXIF handling, flood-fill background removal, sticker border stroke, 512×512 WebP compression, 96×96 tray icon, MP4 frame extractor
- `app/src/main/java/com/example/core/storage/` — App-private media directories & temp cache management
- `app/src/main/java/com/example/core/whatsapp/` — Official spec constants, environment inspector, pack validator, `StickerContentProvider`, export manager & ZIP archiver
- `app/src/main/java/com/example/data/` — Room entities/DAOs/database, DataStore settings, repositories
- `app/src/main/java/com/example/feature/` — Home, Editor, Audio Studio, My Stickers, Sticker Packs, Export, Settings

## Architecture Note
Uses Clean Architecture + MVVM with a manual constructor-injection `AppContainer` (`di/AppContainer.kt`) to keep builds fast and avoid unnecessary annotation-processing plugin mismatches with AGP 9.1.1 / Kotlin 2.4.21.

## Build & Test Instructions
```bash
# Compile debug APK
./gradlew :app:assembleDebug

# Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest
```
Output APK path: `app/build/outputs/apk/debug/app-debug.apk`
