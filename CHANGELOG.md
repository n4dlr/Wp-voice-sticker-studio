# Changelog

## Audit & Production Hardening

### Fixed
- **Ogg/Opus multi-page parser offset bug (`OggOpusMuxer.parseOggPages`):** Fixed `ByteBuffer.wrap(bytes, offset, 27)` reading page 0 header/CRC fields for subsequent pages; header reads now index from `offset`, making multi-page CRC-32 validation and duration checks accurate.
- **Ogg/Opus container compliance (`OggOpusMuxer`):** Enforced `<= 10_000 ms` duration limit, CSD-1 `preSkip` extraction, randomized stream serial numbers, strict `<= 255`-segment pagination with RFC 3533 continuation pages (`0x01`) and `-1` granule positions on incomplete pages, EOS granule trimming, and CRC-32 verification.
- **Encoder & decoder safety:** Added dequeue timeout guards across `OggOpusMuxer`, `M4aAacEncoder`, and `AudioDecoder`; resampled out-of-range sample rates in `M4aAacEncoder`; deleted oversized partial encoder outputs; capped SAF WAV/file reads at 64 MB and guarded against unsigned chunk-size overflows in `WavCodec` and `Mp4EdtsStripper`.
- **Thread-safe playback & recording:** Synchronized `MediaPlayer` lifecycle in `WidgetPlaybackController`, `AudioTrack` lifecycle in `AudioPreviewPlayer`, and `AudioRecord` release in `AudioRecorderEngine` (with `maxDurationMs` clamped to `1..10_000 ms`).
- **WhatsApp validation & atomic export:** Validated metadata length (`<= 128`), `96×96` tray icon dimensions, duplicate filenames, M4A `ftyp` magic bytes, and real Ogg/Opus duration. Export now stages into a temporary sibling directory and atomically replaces the final pack directory only after passing validation.
- **Reference-counted media cleanup:** Deleting a sticker or audio clip now checks all remaining `stickers` and `audio_clips` references before deleting underlying files, and bumps `imageDataVersion` on affected packs.
- **Transactional pack reordering & backup integrity:** Wrapped `PackStickerCrossRef` reordering in a Room `@Transaction`, restored tray icons during pack backup import, clamped numeric backup fields, and validated backup format headers.
- **Image handling:** Added EXIF orientation handling on URI decoding (including `TRANSPOSE` / `TRANSVERSE`), added magic-byte image header validation before invoking `BitmapFactory.decodeFile`, and cleaned up temporary raw image copies in `finally`.
- **UI & compatibility polish:** Added an older WhatsApp version warning banner (`< 2.25.9.78`) on the Export screen, fixed widget refresh on sticker deletion, computed loudness metrics for library/video-extracted audio, and updated deprecated directional icons to `Icons.AutoMirrored`.

### Security Hardening
- Restricted `VoiceStickerWidgetProvider` manifest `<intent-filter>` to `APPWIDGET_UPDATE` only and resolved playback exclusively by `EXTRA_STICKER_ID` inside the app's private audio directory (`goAsync()` + canonical path confinement).
- Restricted `StickerContentProvider` asset access to read-only modes (`r` / `rt`), exact 3-segment paths, canonical directory confinement, and magic-byte MIME detection.
- Tightened `FileUtils.isSafeFileName` and backup extraction rules to reject `.`, `..`, dotfiles, slashes, backslashes, and control characters.
- Added R8/ProGuard keep rules for Room, `StickerContentProvider`, `VoiceStickerWidgetProvider`, and `kotlinx.serialization`.

### Tests & Verification
- Expanded automated suite to **17 test suites (59 tests, 0 failures)** covering RFC 7845/3533 Ogg/Opus edge cases, image aspect ratio padding, corrupt media rejection, provider security, widget path confinement, reference-counted deletion, and Room v1 → v4 migrations.
- Verified `:app:lintDebug` (**0 errors**, 126 warnings) and `:app:assembleDebug` (`22.81 MB`).
