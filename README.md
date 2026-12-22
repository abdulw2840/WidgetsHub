# WidgetsHub

**WidgetsHub** (`v2.0.4`) is a lightweight, widget-only Android home screen suite featuring **30 custom widgets across 8 families** — designed natively for Pixel Launcher and any third-party Android launcher, with **zero app drawer clutter**, **no ads or trackers**, and **hardened local privacy**.

Every core widget ships in **four visual styles**:
- **Classic Color** — High-contrast hardware-inspired accents
- **Monochrome** — Crisp Light / Dark minimalist finish
- **Material You** — Pure Material 3 dynamic Monet palette (reacts to wallpaper on Android 12+)
- **Liquid Glass** — Optical translucent glass with dynamic specular rims & wallpaper-adaptive legibility

<p align="center">
  <img src="docs/previews/home-setup.jpg" width="280" alt="WidgetsHub Home Screen Setup" />
</p>

---

## Standard (Non-Root) vs. Root (`UID-0`) Experience

**WidgetsHub works out of the box on stock, unrooted Android phones** — root is completely optional and never requested silently in the background. When root access (`Magisk` / `KernelSU` / `APatch` via `libsu`) is granted, four hardware-centric widgets automatically unlock deeper OS-level capabilities that normal apps are sandboxed from:

| Widget / Feature | Normal User (Unrooted Stock Android) | Rooted Power User (`UID-0` RootService) | How It Affects Real Usage |
| :--- | :--- | :--- | :--- |
| **Ringer Mode Pill** | **Vibrate** & **Sound** switch instantly; **Silent** prompts once for **Do Not Disturb Policy Access** (`android.permission.ACCESS_NOTIFICATION_POLICY`) and activates Silent via standard Android APIs (which can trigger the DND status icon / DND rules depending on ROM). | Calls hidden internal `setRingerModeInternal` directly at `UID-0`. | **True Silent without turning on Do Not Disturb** — no DND status bar icon, no suppressed DND exceptions, and **zero permission popups**. |
| **Boost & Clean** | Cleans **WidgetsHub's own cache**, optionally uses **Usage Access** (1-tap prompt) + `ActivityManager.killBackgroundProcesses` + Java GC to trim eligible background apps safely. | Runs system-wide `pm trim-caches`, scans & clears app `/cache` & `/code_cache` across `/data/user/0`, `/data/user_de/0`, `/sdcard/Android/data`, `/data/tombstones`, and `/data/anr` (strictly preserving databases, logins & prefs), executes `am kill-all`, and drops kernel page caches (`drop_caches`). | **Reclaims hundreds of MBs to GBs of storage cache and RAM** across *all* apps instead of trimming background processes one-by-one. |
| **System Info (Vitals)** | Shows live **Battery %**, charging wattage/mA, battery temperature, **RAM**, **Storage**, and any `/sys` CPU/thermal nodes left readable by your ROM's SELinux policy. | Directly reads kernel sysfs nodes (`/sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq` & `/sys/class/thermal/thermal_zone*`) when restricted by Android 10–15 SELinux rules. | Unlocks accurate **SoC / CPU peak & average thermal temperatures and live per-core CPU MHz clocks** on locked-down kernels where normal apps only see battery temps. |
| **Quick Toggles** | **Flashlight** works immediately via `CameraManager` (no camera permission required). **Auto-Rotate** & **Caffeine (30m timeout)** open a one-time prompt to grant **Modify System Settings (`WRITE_SETTINGS`)**, then toggle in 1 tap. | Writes `accelerometer_rotation` & `screen_off_timeout` directly at `UID-0`. | **Instant 1-tap Auto-Rotate & Caffeine right away** without granting `WRITE_SETTINGS` special access. |
| **Weather, Clocks & Focus** | **100% Identical** | **100% Identical** | Weather Pills, Forecast Cards, Digital Clock, Analog Clock, and Focus Timer work with **zero root** and identical animations. |

> **Root Safety Guarantee**: WidgetsHub never runs arbitrary user shell commands and never probes `su` implicitly in the background. Its privileged AIDL service (`IRootRingerService.aidl`) strictly allowlists **4 scoped actions** (`setRingerModeInternal`, `cleanJunkAndBoost`, `readHardwareVitals`, and bounded `accelerometer_rotation`/`screen_off_timeout` writes), and every user tap triggers an explicit **Verify Root / Grant Non-Root Permission** flow only when needed.

---

## Previews

| Monochrome & Analog Clock | Material You (Emerald) | Material You (Amber) |
| :---: | :---: | :---: |
| <img src="docs/previews/analog-dark-setup.jpg" width="260" alt="Monochrome Analog Clock Setup" /> | <img src="docs/previews/material-you-green.jpg" width="260" alt="Material You Emerald Setup" /> | <img src="docs/previews/material-you-amber.jpg" width="260" alt="Material You Amber Setup" /> |

| System Info & Weather Forecast (Liquid Glass) | Boost & Clean Card + Dashboard (Liquid Glass) |
| :---: | :---: |
| <img src="docs/previews/system-info.jpg" width="260" alt="Liquid Glass System Info and Weather Forecast" /> | <img src="docs/previews/boost-clean.jpg" width="260" alt="Liquid Glass Boost and Clean Card with System Info and Weather" /> |

| Weather Settings | Boost & Clean Settings | System Info Settings |
| :---: | :---: | :---: |
| <img src="docs/previews/settings-weather.jpg" width="260" alt="Weather Settings" /> | <img src="docs/previews/settings-boost.jpg" width="260" alt="Boost and Clean Settings" /> | <img src="docs/previews/settings-system-info.jpg" width="260" alt="System Info Settings" /> |

---

## Included Widgets (30 Total)

### 1. Ringer Mode Pills (2×1 · 4 variants)
- `Ringer mode` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Switch between **Silent**, **Vibrate**, and **Sound** with spring-interpolated puck motion and tactile haptics.

### 2. Weather Pills (2×1 · 4 variants)
- `Weather` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Live weather glyph, temperature, condition, and tap-to-refresh powered by Open-Meteo (no API key required).

### 3. Weather Forecast Cards (2×2+ · 4 variants)
- `Weather forecast` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Atmospheric weather hero header, High/Low/Feels-like/Humidity telemetry, and 3–4 day forecast tray.

### 4. Boost & Clean (2×1 Pill / 2×2+ Circle & Card · 4 variants)
- `Boost & Clean` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Live RAM meter with animated sweep boost, background process trimming, cache cleanup, and selectable Card or Circle shape.

### 5. System Info Telemetry (2×2–4×2 · 4 variants)
- `System Info` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Real-time Battery %, Temperature (°C/°F), Charge Wattage/mA, CPU Clock, RAM, and Storage with configurable visible modules.

### 6. Quick Toggles (2×1–4×1 · 4 variants)
- `Quick Toggles` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- One-tap **Flashlight**, **Auto-Rotate**, and **Caffeine** (30-minute keep-awake timeout) controls.

### 7. Focus Timer (2×1–2×2 · 4 variants)
- `Focus Timer` · `(Monochrome)` · `(Material You)` · `(Liquid Glass)`
- Zero-drain Pomodoro countdown (25m / 15m / 5m presets) with Focus & Break phases, ring progress indicator, and play/pause/reset controls.

### 8. Clocks (2 widgets)
- **Digital Clock** (`4×2` / resizable to `4×1` or `1×4`): 11 typography options (`Google Sans Flex`, `JetBrains Mono`, `Outfit`, `Instrument Serif`, `DM Serif Display`, `Bebas Neue`, `Syne`, `Space Mono`, `Audiowide`, `Pacifico`, and `Caveat`), optional date display, and wallpaper-adaptive text contrast.
- **Analog Clock (Material You)** (`2×2`+): Expressive Material You analog dial (`Circle` or `Squircle`) with toggleable AM/PM, Day, Date, Time Zone, and live Seconds dot indicator.

---

## Appearance & Customization
Every core widget provides a unified Material 3 settings dialog directly from your launcher's **Widget Settings**:
- **Surface Style**: `Default` · `Translucent` · `Liquid Glass`
- **Background Opacity**: `0%–100%` slider + instant presets (`Clear`, `Soft`, `Frost`, `Solid`)
- **Text Contrast**: `Auto` · `White` · `Dark` (automatically adapts to bright/dark wallpapers)
- **One-Tap Global Sync**: Optional switch to sync surface style & opacity across all placed widgets

---

## Privacy & Security
- **Encrypted Weather Location Storage**: Configured city names and resolved city caches are encrypted at rest using **AndroidKeyStore AES-256-GCM** (`SensitivePrefsCrypto`).
- **Backup & Clone Protection**: `android:allowBackup="false"` paired with strict `backup_rules.xml` & `data_extraction_rules.xml` excludes all `sharedpref`, `database`, and local files from ADB backups, cloud backups, and device transfers.
- **Zero Logs & Zero Telemetry**: No analytics SDKs, no crash uploaders, no stdout/logcat telemetry, and HTTPS-only Open-Meteo lookups.

---

## Download & Install

[![Get it on Orion Store](https://raw.githubusercontent.com/RookieEnough/Orion-Store/main/assets/orion-badge.png)](https://rookieenough.github.io/Orion-Data/app/?id=widgetshub)

1. Get **WidgetsHub** via **Orion Store** above or download **`WidgetsHub-v2.0.4-release.apk`** directly from [GitHub Releases](../../releases/latest).
2. Install on Android 8.0+ (API 26–35).
3. Long-press your home screen → **Widgets** → **WidgetsHub**, and drag any widget onto your screen.

---

## Building from Source
```bash
git clone <repository-url>
cd WidgetsHub
./gradlew testDebugUnitTest lintDebug assembleDebug
```
