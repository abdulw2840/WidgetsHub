# WidgetsHub

**WidgetsHub** (`v2.0.0`) is a lightweight, widget-only Android home screen suite featuring **30 custom widgets across 8 families** — designed natively for Pixel Launcher and any third-party Android launcher, with **zero app drawer clutter**, **no ads/trackers**, and **hardened local privacy**.

Every core widget ships in **four distinct visual styles**:
- **Classic Color** — Bold hardware-inspired contrast
- **Monochrome** — Crisp Light / Dark minimalist finish
- **Material You** — Pure Material 3 dynamic Monet palette (`wallpaper`-reactive on Android 12+)
- **Liquid Glass** — Optical translucent glass with dynamic specular strokes & wallpaper-adaptive legibility

---

## Previews

> Widget preview gallery (screenshots stored under `docs/previews/` — coming right up!)

<!-- Preview gallery slots:
| Ringer Mode | Boost & Clean | Weather Pill & Forecast |
| :---: | :---: | :---: |
| ![Ringer Mode](docs/previews/ringer.png) | ![Boost & Clean](docs/previews/boost.png) | ![Weather](docs/previews/weather.png) |

| System Info | Quick Toggles | Focus Timer & Clocks |
| :---: | :---: | :---: |
| ![System Info](docs/previews/system_info.png) | ![Quick Toggles](docs/previews/toggles.png) | ![Clocks](docs/previews/clocks.png) |
-->

---

## Included Widgets (30 Total)

### 1. Ringer Mode Pills (2×1 · 4 variants)
- `Ringer mode` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Switch cleanly between **Silent**, **Vibrate**, and **Sound** with interpolated pill motion and haptic feedback.

### 2. Weather Pills (2×1 · 4 variants)
- `Weather` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Live weather glyph, temperature, condition, and tap-to-refresh powered by Open-Meteo (no API key required).

### 3. Weather Forecast Cards (2×2+ · 4 variants)
- `Weather forecast` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Atmospheric weather hero header, High/Low/Feels-like/Humidity telemetry, and multi-day forecast tray.

### 4. Boost & Clean (2×1 Pill / 2×2+ Circle & Card · 4 variants)
- `Boost & Clean` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Live RAM meter with animated sweep boost, background process trimming, cache clean, and selectable Card or Circle silhouette.

### 5. System Info Telemetry (2×2–4×2 · 4 variants)
- `System Info` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Real-time Battery %, Temperature (°C/°F), Charge Wattage/mA, CPU Clock, RAM, and Storage with configurable visible modules.

### 6. Quick Toggles (2×1–4×1 · 4 variants)
- `Quick Toggles` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- One-tap **Flashlight**, **Auto-Rotate**, and **Caffeine** (30-minute keep-awake timeout) controls.

### 7. Focus Timer (2×1–2×2 · 4 variants)
- `Focus Timer` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Zero-drain Pomodoro timer (25m / 15m / 5m) with Focus & Break phases, ring progress indicator, and tap-to-toggle/reset controls.

### 8. Clocks (2 widgets)
- **Digital Clock** (`4×2` / resizable): Designer fonts including `JetBrains Mono`, `Google Sans Flex`, `Instrument Serif`, `Syne`, `Space Grotesk`, `Plus Jakarta Sans`, optional date, and wallpaper-adaptive text contrast.
- **Analog Clock (Material You)** (`2×2`+): Expressive Material You analog dial (Circle or Squircle) with toggleable AM/PM, Day, Date, Time Zone, and live Seconds dot indicator.

---

## Appearance & Customization
Every core widget includes a unified Material 3 settings dialog accessible directly from your launcher's **Widget Settings**:
- **Surface Style**: `Default` · `Translucent` · `Liquid Glass`
- **Background Opacity**: `0%–100%` slider + instant presets (`Clear`, `Soft`, `Frost`, `Solid`)
- **Text Contrast**: `Auto` · `White` · `Dark` (auto-adapts to bright/dark wallpapers)
- **One-Tap Global Sync**: Optional toggle to apply surface style & opacity across all placed widgets

---

## Privacy, Security & Root Support
- **Zero Telemetry & Zero Plaintext Location Leaks**: Configured weather city names and resolved locations are sealed at rest using **AndroidKeyStore AES-256-GCM** encryption (`SensitivePrefsCrypto`). Cloud Auto Backup and device-transfer extraction are strictly disabled (`allowBackup="false"`, restrictive `backup_rules.xml` & `data_extraction_rules.xml`) so cloning the APK never copies user configuration or city data.
- **Root-Capable & Non-Root Friendly**:
  - Works out of the box on stock Android using safe permission prompts (`DND Policy Access`, `Usage Access`, `Write Settings`).
  - Automatically upgrades to explicit UID-0 actions when rooted (true Silent without DND side effects, `pm trim-caches` + safe cache cleanup, direct system setting toggles).

---

## Download & Install
1. Grab the latest signed **`app-release.apk`** from [GitHub Releases](../../releases/latest).
2. Install on Android 8.0+ (API 26–35).
3. Long-press your home screen → **Widgets** → **WidgetsHub**, then drag any widget onto your screen.

---

## Building from Source
```bash
git clone <repository-url>
cd WidgetsHub
./gradlew testDebugUnitTest lintDebug assembleDebug
```
