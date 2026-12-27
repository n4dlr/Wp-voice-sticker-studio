<div align="center">

<img src="app/src/main/res/drawable/app_icon_voice_sticker.jpg" alt="Voice Sticker Studio Icon" width="112" style="border-radius:26px;" />

# Voice Sticker Studio

**Professional Offline-First Android Voice Sticker Creator & Official WhatsApp Sound Stickers Integration**

[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-8B7CFF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-10D9A0?style=for-the-badge&logo=jetpackcompose&logoColor=0E1116)](https://developer.android.com/compose)
[![Android](https://img.shields.io/badge/Android-API_24--37-0E1116?style=for-the-badge&logo=android&logoColor=10D9A0)](https://developer.android.com)
[![Offline First](https://img.shields.io/badge/Privacy-100%25_Offline-FF6B4A?style=for-the-badge&logo=shield&logoColor=white)](#privacy--security)
[![WhatsApp](https://img.shields.io/badge/WhatsApp-Sound_Stickers_API-10D9A0?style=for-the-badge&logo=whatsapp&logoColor=0E1116)](COMPATIBILITY.md)
[![Tests](https://img.shields.io/badge/Tests-59%2F59_Passing-10D9A0?style=for-the-badge&logo=junit5&logoColor=0E1116)](TESTING_GUIDE.md)

<p>
  <a href="#-highlights">Highlights</a> •
  <a href="#-studio-artwork">Visuals</a> •
  <a href="#-workflow">Workflow</a> •
  <a href="#-aspect-ratio-engine">Aspect Ratios</a> •
  <a href="#-whatsapp-sound-stickers">WhatsApp Spec</a> •
  <a href="#-architecture">Architecture</a> •
  <a href="#-github-actions--release-build">Release Build</a>
</p>

<img src="app/src/main/res/drawable/img_hero_studio.jpg" alt="Voice Sticker Studio Hero Banner" width="100%" />

</div>

---

## ✨ Highlights

<table>
  <tr>
    <td width="50%">
      <h3>🎨 Visual Sticker Craft</h3>
      <ul>
        <li>Import <strong>PNG, JPG, WebP, GIF, and MP4</strong> with zero broad storage permissions (Photo Picker & SAF)</li>
        <li>System <strong>Camera capture</strong> via <code>FileProvider</code> (no camera permission prompt)</li>
        <li>Automatic <strong>MP4 poster frame + embedded audio extraction</strong></li>
        <li>Rotate, flip H/V, pinch-to-zoom, pan, transparent canvas, and die-cut white/color border strokes</li>
        <li>On-device corner flood-fill <strong>background removal</strong> with adjustable tolerance</li>
      </ul>
    </td>
    <td width="50%">
      <h3>🎙️ Real-Time Audio Studio</h3>
      <ul>
        <li>Live <code>AudioRecord</code> capture with <strong>Pause / Resume / Stop / Replay / Re-record</strong></li>
        <li>Mirrored <strong>waveform visualization canvas</strong> with time ruler, <code>dBFS</code> peak meter & clipping highlight</li>
        <li>Handle-aware <strong>10.00-second validator</strong> with automatic clamping & alert banners</li>
        <li>Quick <code>3s</code> / <code>5s</code> / <code>10s Max</code> presets & precision <code>±0.1s</code> nudge chips</li>
        <li>Volume boost, fade-in, fade-out, peak normalization & leading/trailing silence removal</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%">
      <h3>📦 Sticker Packs & Library</h3>
      <ul>
        <li>Full local <strong>Room database</strong> with search, filter (All / With Audio / Ready / Draft) & sort</li>
        <li>Create, rename, duplicate, reorder, preview & delete sticker packs (<code>3–30</code> stickers)</li>
        <li>Persistent <strong>Undo / Redo / Reset</strong> editing stack & draft autosave workflow</li>
        <li>Switchable <strong>Obsidian Dark</strong>, <strong>Porcelain Light</strong>, and <strong>System</strong> themes</li>
      </ul>
    </td>
    <td width="50%">
      <h3>🚀 Official WhatsApp Export</h3>
      <ul>
        <li>Spec-compliant <code>StickerContentProvider</code> with optional <code>sticker_sound_file_name</code></li>
        <li>Recommends <strong>Ogg/Opus</strong> (<code>.opus</code>) with automatic <code>edts</code>-free <strong>AAC/M4A</strong> fallback</li>
        <li>Pre-flight pack validator checks dimensions, sizes, duration, filenames & homogeneity</li>
        <li><strong>Honest result reporting:</strong> only marks imported when WhatsApp returns <code>RESULT_OK</code></li>
        <li>One-tap portable <strong>ZIP archive export</strong> backup workflow</li>
      </ul>
    </td>
  </tr>
</table>

---

## 🖼️ Studio Artwork

<div align="center">
<table>
  <tr>
    <td align="center" width="55%">
      <img src="app/src/main/res/drawable/img_empty_stickers.jpg" alt="Empty Studio Illustration" width="100%" /><br/>
      <sub><b>Studio Bench Illustration</b> — First-launch workspace & empty library state</sub>
    </td>
    <td align="center" width="45%">
      <img src="app/src/main/res/drawable/img_pack_default.jpg" alt="Default Pack Emblem" width="85%" /><br/>
      <sub><b>Default Pack Emblem</b> — Fallback tray icon artwork for new packs</sub>
    </td>
  </tr>
</table>
</div>

---

## 🔄 Workflow

```mermaid
flowchart LR
    A["🏠 Studio Home"] --> B["🖼️ Select Visual<br/>(Gallery / GIF / MP4 / Camera)"]
    B --> C["🎙️ Add Audio<br/>(Record or Import ≤ 10.00s)"]
    C --> D["🎛️ Edit & Preview<br/>(Aspect Ratio • Waveform • FX)"]
    D --> E{"🔍 Pre-Flight<br/>Validator"}
    E -- "Pass (512×512 WebP<br/>+ .opus / edts-free .m4a)" --> F["📲 WhatsApp<br/>ENABLE_STICKER_PACK"]
    E -- "Portable Backup" --> G["🗂️ Export .ZIP"]
    E -- "Needs Fix" --> D
    F -- "RESULT_OK" --> H["✅ Added to WhatsApp"]
    F -- "Cancelled / Error" --> I["⚠️ Honest Status Banner"]
```

---

## 📐 Aspect Ratio Engine

The editor keeps **internal canvas dimensions** separate from **WhatsApp's strict `512 × 512` export output**, preventing silent distortion across every preset:

```text
┌────────┐  ┌──────────┐  ┌──────────────┐  ┌────────────┐
│  1:1   │  │   4:3    │  │     16:9     │  │   Custom   │
│ Square │  │Landscape │  │     Wide     │  │  W × H px  │
└────────┘  └──────────┘  └──────────────┘  └────────────┘
┌──────┐    ┌─────┐       ┌───────────┐     ┌────────────────┐
│ 3:4  │    │9:16 │       │    3:2    │     │      21:9      │
│Port. │    │Tall │       │  Classic  │     │     Cinema     │
└──────┘    └─────┘       └───────────┘     └────────────────┘
```

| Scaling Mode | Behavior | Silent Distortion? |
| :--- | :--- | :---: |
| **Fit** *(default)* | Entire visual stays visible inside transparent padding | Never |
| **Fill** | Scales proportionally to cover canvas, cropping excess edges | Never |
| **Original** | Preserves source image aspect ratio cleanly | Never |
| **Stretch** | Explicitly stretches to canvas bounds only when selected | Opt-in only |

> When exporting non-square stickers to WhatsApp, the **Aspect Ratio Engine** transparently pads them to `512 × 512 px` (with optional crop-to-square toggle).

---

## 📲 WhatsApp Sound Stickers

```mermaid
sequenceDiagram
    participant App as Voice Sticker Studio
    participant CP as StickerContentProvider
    participant WA as WhatsApp / Business

    App->>App: Validate WebP (512×512 ≤100KB), Tray (96×96 ≤50KB)<br/>& Audio (.opus/.m4a ≤10.00s, ≤256KB, no edts)
    App->>WA: Intent: ENABLE_STICKER_PACK<br/>(pack_id, authority, pack_name)
    WA->>CP: query /metadata/{pack_id}
    CP-->>WA: Pack metadata & tray_image_file
    WA->>CP: query /stickers/{pack_id}
    CP-->>WA: sticker_file_name, emojis, sticker_sound_file_name
    WA->>CP: openAssetFile /stickers_asset/{pack_id}/{file}
    CP-->>WA: .webp, tray_icon.png, .opus / .m4a
    WA-->>App: Activity Result (RESULT_OK / validation_error / CANCELLED)
```

| Asset | Format | Dimensions | Size Limit | Rules |
| :--- | :--- | :--- | :--- | :--- |
| **Static Sticker** | WebP (transparent) | `512 × 512` px | `≤ 100 KB` | Recommended 16 px margin |
| **Animated Sticker** | Animated WebP | `512 × 512` px | `≤ 500 KB` | `≤ 10s`, min frame 8 ms |
| **Tray Icon** | PNG / WebP | `96 × 96` px | `≤ 50 KB` | Static icon per pack |
| **Sound File** | `.opus` *(recommended)* or `.m4a` | Mono 48 kHz | `≤ 256 KB` hard (`≤ 100 KB` target) | **≤ 10.00s**; no `.ogg` ext; `.m4a` has **no `edts` atom** |
| **Pack Composition** | Homogeneous | — | `3 – 30` stickers | Cannot mix static & animated |

---

## 🏗️ Architecture

```mermaid
flowchart TB
    subgraph UI["Presentation (Jetpack Compose + Material 3)"]
        Home["Home / Studio"]
        Editor["Editor<br/>(Aspect Grid + Waveform)"]
        Lib["My Stickers"]
        Packs["Packs Manager"]
        Export["Export & Compatibility"]
        AudioLib["Audio Library & Recorder"]
        Settings["Settings"]
    end

    subgraph Data["Data & State Layer"]
        VM["ViewModels (StateFlow)"]
        Repo["Repositories"]
        Room["Room SQLite DB"]
        DS["DataStore Preferences"]
    end

    subgraph Core["Offline Media & WhatsApp Engines"]
        Img["StickerImageProcessor<br/>+ VideoFrameExtractor"]
        Aud["AudioRecorder • AudioDecoder<br/>AudioProcessor • WavCodec<br/>OggOpusMuxer • M4aAacEncoder<br/>Mp4EdtsStripper"]
        WA["WhatsAppPackValidator<br/>StickerContentProvider<br/>WhatsAppExportManager"]
    end

    UI --> VM --> Repo
    Repo --> Room
    Repo --> DS
    VM --> Img
    VM --> Aud
    VM --> WA
```

<details>
<summary><b>📂 Expand Full Project Structure</b></summary>

```text
app/src/main/java/com/example/
├── VoiceStickerApp.kt
├── MainActivity.kt
├── di/
│   └── AppContainer.kt               # Clean manual constructor DI container
├── core/
│   ├── common/
│   │   ├── AspectRatioPreset.kt      # Aspect ratio presets, fit modes & geometry engine
│   │   ├── FileUtils.kt              # Filename sanitization & path-traversal protection
│   │   └── TimeFormat.kt             # Millisecond & byte formatting helpers
│   ├── audio/
│   │   ├── AudioDecoder.kt           # MediaExtractor + MediaCodec PCM decoder
│   │   ├── AudioEncoder.kt           # Unified Opus / edts-free M4A WhatsApp encoder
│   │   ├── AudioPreviewPlayer.kt     # Low-latency AudioTrack player
│   │   ├── AudioProcessor.kt         # 10s clampTrimWindow, DSP, fades, normalize, dBFS
│   │   ├── AudioRecorderEngine.kt    # Live AudioRecord mic capture with pause/resume
│   │   ├── M4aAacEncoder.kt          # AAC-LC encoder
│   │   ├── Mp4EdtsStripper.kt        # ISO BMFF edts edit-list inspector & stripper
│   │   ├── OggOpusMuxer.kt           # Pure Kotlin Ogg/Opus container muxer with CRC-32
│   │   ├── PcmBuffer.kt              # Exact sample-derived duration buffer
│   │   └── WavCodec.kt               # Lossless 16-bit PCM WAV codec
│   ├── image/
│   │   ├── StickerImageProcessor.kt  # EXIF, transforms, flood-fill BG removal, WebP & tray
│   │   └── VideoFrameExtractor.kt    # MP4 poster frame & duration extractor
│   ├── storage/
│   │   └── MediaStorageManager.kt    # App-private directories & cache cleanup
│   └── whatsapp/
│       ├── StickerContentProvider.kt # Official ContentProvider with sticker_sound_file_name
│       ├── WhatsAppCompatibility.kt  # WhatsApp / Business & Opus encoder detection
│       ├── WhatsAppExportManager.kt  # Pack staging, validator, Intent & ZIP archiver
│       ├── WhatsAppPackValidator.kt  # Strict pre-flight pack & sound rule engine
│       └── WhatsAppSpec.kt           # Official verified constants
├── data/
│   ├── database/                     # Room entities, DAOs & AppDatabase
│   ├── preferences/                  # DataStore StudioSettings
│   └── repository/                   # Sticker, Pack & Audio repositories
├── domain/model/                     # Pure Kotlin domain models
├── ui/
│   ├── components/                   # InteractiveAspectRatioGrid, WaveformCanvas, Preview
│   ├── navigation/                   # Adaptive NavigationBar / NavigationRail graph
│   └── theme/                        # Obsidian Dark & Porcelain Light + bundled fonts
└── feature/                          # home, editor, audio, stickers, packs, export, settings
```

</details>

---

## 🔒 Privacy & Security

- **100% On-Device Processing:** Images, videos, and microphone audio never leave the user's phone.
- **Zero Trackers / Zero Ads:** No analytics SDKs, no remote telemetry, no external uploads.
- **Least-Privilege Permissions:**
  - `RECORD_AUDIO` requested at runtime **only** when the user taps Record; released immediately when stopping or leaving the sheet.
  - Zero broad storage permissions (`READ_MEDIA_*` / `READ_EXTERNAL_STORAGE`) — uses Android Photo Picker & SAF.
  - Zero `CAMERA` permission — delegates securely to the system camera via `FileProvider`.

---

## ⚙️ Local Build & Testing

```bash
# Run all unit & Robolectric tests (17 suites, 59 tests)
./gradlew :app:testDebugUnitTest

# Run Android Lint (0 errors)
./gradlew :app:lintDebug

# Build Debug APK (~22.81 MB)
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```

---

## 🚀 GitHub Actions & Release Build

This repository ships with a ready-to-run CI/CD workflow at [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml).

1. **Manual build from GitHub:** Open **Actions → Android Build & Release → Run workflow** to run tests and download the generated APK artifact.
2. **Automatic GitHub Release:** Push a version tag:
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
   GitHub Actions runs all tests, compiles the APK(s), and automatically publishes a GitHub Release with release notes attached.
3. **Optional Signed Release APK:** Add these three repository secrets under **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64` — Base64-encoded `.jks` release keystore
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Upload key password (`keyAlias: upload`)

---

## 📚 Additional Documentation

- [`COMPATIBILITY.md`](COMPATIBILITY.md) — Verified WhatsApp Sound Stickers API specification, version requirements & platform limitations
- [`TESTING_GUIDE.md`](TESTING_GUIDE.md) — Automated test coverage (59 tests) & Android 8–15+ manual QA checklist
- [`BUILD.md`](BUILD.md) — Build, lint, test, and signed release APK instructions
- [`CHANGELOG.md`](CHANGELOG.md) — Production audit fixes, security hardening & reliability improvements

---

<div align="center">
  <sub>Built with Kotlin, Jetpack Compose, Material 3 &nbsp;•&nbsp; Typography: Space Grotesk · Plus Jakarta Sans · JetBrains Mono</sub>
</div>
