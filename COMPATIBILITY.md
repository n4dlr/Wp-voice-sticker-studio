# WhatsApp Sound Stickers Compatibility Documentation

This document records the verified technical specifications from the official [WhatsApp/stickers](https://github.com/WhatsApp/stickers) Android integration repository.

## 1. Official Sound Stickers Integration (Verified)
WhatsApp supports **optional audio attachments ("Sound Stickers")** on third-party sticker packs via its standard `ContentProvider` and `ENABLE_STICKER_PACK` intent contract:

- **Intent Action:** `com.whatsapp.intent.action.ENABLE_STICKER_PACK`
  - `sticker_pack_id` (String)
  - `sticker_pack_authority` (String — `${applicationId}.stickercontentprovider`)
  - `sticker_pack_name` (String)
- **ContentProvider Permission:** `android:readPermission="com.whatsapp.sticker.READ"`
- **Stickers Cursor Column:** `sticker_sound_file_name` (returns sound filename such as `sound_1.opus`, or `null`/empty for silent stickers)
- **Asset Route:** `<authority>/stickers_asset/<pack_identifier>/<sound_file_name>`
- **Manifest JSON field (`contents.json`):** `"sound_file": "sound_1.opus"`

## 2. Strict Media Limits
| Asset | Format | Dimensions | Max Size | Duration / Rules |
|---|---|---|---|---|
| Static Sticker | WebP (transparent) | Exact `512 × 512` px | `100 KB` | Recommended 16 px margin |
| Animated Sticker | Animated WebP | Exact `512 × 512` px | `500 KB` | ≤ 10s, min frame 8 ms |
| Tray Icon | PNG or WebP (static) | Exact `96 × 96` px | `50 KB` | Required per pack |
| Pack Composition | Homogeneous | — | — | `3` to `30` stickers; never mix static & animated |
| Sound Attachment | `.opus` (Ogg/Opus, recommended) or `.m4a` (AAC-LC) | — | `256 KB` hard cap (`100 KB` recommended) | **≤ 10.00 seconds**; filename ≤ 128 chars, no `/` or `..`; plain `.ogg` rejected; `.m4a` **must not contain an `edts` edit list** |

## 3. Known Platform Limitations & Honest Behavior
1. **Backward compatibility:** Older WhatsApp versions silently ignore `sticker_sound_file_name` and import only the visual sticker without sound.
2. **Android API 24–28 Opus encoding:** Android's built-in `MediaCodec` Opus encoder (`audio/opus`) is generally available starting on Android 10 (API 29+). On older devices or builds lacking `c2.android.opus.encoder`, Voice Sticker Studio automatically encodes clean mono AAC-LC `.m4a` and strips any `edts` edit list atom via `Mp4EdtsStripper` before validation.
3. **Pack-level rejection:** If any single sound file in a pack fails WhatsApp's validation, WhatsApp rejects the entire pack import. Voice Sticker Studio runs strict pre-flight validation before invoking WhatsApp.
4. **Honest status reporting:** The app marks a pack as **Added to WhatsApp** only when WhatsApp's `ENABLE_STICKER_PACK` activity returns `Activity.RESULT_OK`. If cancelled or rejected (`validation_error` extra), the exact outcome is displayed.
5. **Custom aspect ratios:** WhatsApp strictly rejects non-512×512 dimensions. Any custom ratio (e.g., `16:9`, `9:16`, `21:9`, custom W×H) is preserved inside the studio editor and transparently padded (or cropped if toggled by the user) to `512 × 512` on WhatsApp export.
6. **Animated GIF/WebP export:** Imported GIFs and MP4s can extract frames and audio tracks into static 512×512 WebP Sound Stickers safely using built-in Android APIs without bundling large native FFmpeg binaries.
