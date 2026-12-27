# Voice Sticker Studio — Testing Guide

## Automated Tests (Local JVM & Robolectric)
Run all unit and Robolectric tests (**17 suites, 59 tests, 0 failures**):
```bash
./gradlew :app:testDebugUnitTest
```
Test suites included:
- `OggOpusAndAudioHardeningTest` (6): RFC 7845/3533 Ogg/Opus pages, CRC-32 validation, `0.1s`–`10.1s` durations, non-20ms EOS granule trimming, >255-segment pagination & continuation pages, giant 70 KB packet handling, silent audio & corrupt WAV rejection, MP4 `ftyp` & negative `stco` safety.
- `WhatsAppValidationAndExportTest` (5): Min 3 / max 30 sticker pack rules, static/animated mixing, plain `.ogg`, >10s real Opus duration, >256 KB, duplicate filenames, metadata >128 chars, fake `.m4a`, `contents.json` `sound_file`, MP4 `edts` detection and stripping.
- `AspectRatioMatrixAndMediaSecurityTest` (5): All 9 aspect ratio presets padded to `512×512` with transparent corners, corrupt image magic-byte rejection, `StickerContentProvider` write-mode rejection & magic-byte MIME detection, widget audio path confinement & safe filenames, WhatsApp version comparison.
- `RepositoryAndMigrationRobolectricTest` (2): Shared-media reference-counted deletion, `AudioClip` retention while referenced by a sticker, pack `imageDataVersion` bump on deletion, full Room v1 → v2 → v3 → v4 migration preserving data.
- `AudioValidationAndProcessingTest` (6), `VoiceEffectProcessorTest` (6), `CaptionAnimatorAndStyleTest` (6), `AudioImportAndThemeTest` (4), `TagsSfxAndNormalizationTest` (4), `AspectRatioAndImageTest` (4), `StickerContentProviderRobolectricTest` (4), `PackBackupManagerRobolectricTest` (2), `StickerDatabaseRobolectricTest` (1), `FavoriteWidgetDaoTest` (1), `TagsSfxDaoTest` (1), `ExampleRobolectricTest` (1), `ExampleUnitTest` (1).

> **Note:** Automated tests run on the local JVM with Robolectric. Real-device WhatsApp import, live microphone capture, and hardware `MediaCodec` behavior must be verified on physical Android hardware.

## Manual Real-Device Testing Matrix
Test on physical devices running **Android 8 (API 26)**, **Android 10 (API 29)**, **Android 12 (API 31)**, **Android 14 (API 34)**, and **Android 15+ (API 35+)** with a current WhatsApp installation:

1. **Visual Imports:** Import PNG (transparent), JPG (EXIF-rotated photo), WebP, GIF, and MP4 via Gallery Photo Picker, SAF file picker, and Camera capture. Verify zero distortion in Fit/Fill/Original modes.
2. **Audio Recording & Permissions:** Deny `RECORD_AUDIO` first and confirm clear explanation + non-blocking audio import. Grant permission, record, pause, resume, stop, replay, delete & re-record, and verify auto-stop at `00:10.00`. Dismiss the recorder mid-recording and confirm the mic indicator disappears immediately.
3. **Audio Trimming (>10s):** Import a >15s MP3 or M4A file. Verify the editor flags/caps the selected window to `00:10.00` and blocks export if manually stretched past 10 seconds.
4. **Custom Aspect Ratios:** Create stickers in `16:9`, `9:16`, `21:9`, and Custom `800×400`. Toggle "WA 512 View" and confirm transparent padding preserves full content (and crop toggle fills edge-to-edge).
5. **WhatsApp Sound Sticker Import:**
   - Create a pack with 3 voice stickers and tap **Validate & Export**.
   - On Android 10+, verify `.opus` files are staged (check Compatibility Card). On Android 8/9, verify automatic `.m4a` fallback with `edts` removed.
   - Launch **Add to WhatsApp**. Cancel once and confirm status shows **Import Cancelled**. Accept once and confirm **Successfully Added to WhatsApp** and test tapping the sticker inside a WhatsApp chat.
6. **Alternative Workflow:** Tap **Export Verified ZIP Archive**, confirm `contents.json`, `tray_icon.png`, `.webp` files, and `.opus`/`.m4a` sound files are packaged properly.
7. **Malformed Media Resilience:** Attempt importing a renamed `.txt` file as `.mp3` or `.png`. Verify graceful readable error message without crashing.
8. **Rotation & Adaptive Layout:** Rotate between portrait and landscape and test on a tablet/foldable width (≥ 700 dp) to confirm `NavigationRail` and safe insets.
