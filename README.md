# WidgetsHub

**WidgetsHub** (`v2.1.2`) is a home screen widget suite with **30 widgets across 9 families**, sorted from **Basic** to **Advanced**, plus a clean **Material 3 Expressive** app to browse, preview and add them. No ads, no trackers, hardened local privacy. Prefer it out of sight? One switch hides the app icon from your app drawer.

Every core widget ships in **four visual styles**:
- **Classic** — High-contrast hardware-inspired accents
- **Monochrome** — Crisp Light / Dark minimalist finish
- **Material You** — Pure Material 3 dynamic palette (follows your wallpaper on Android 12+)
- **Liquid Glass** — Optical translucent glass with specular rims and wallpaper-adaptive legibility

### New in 2.1.0
- **An app you can open.** Live previews of every widget in every style, grouped Basic → Advanced, with one-tap **Add to home screen**.
- **Hide the app icon** from Settings any time. WidgetsHub stays reachable from any widget's settings and from App info.
- **Focus Timer, rebuilt as a liquid timer.** The widget itself drains as the phase runs, with its own colour for focus, short break and long break. Real Pomodoro cycle, round dots, auto-start and a daily count.
- **Weather forecast, rebuilt as a sky scene.** A large weather illustration, a giant temperature, an hourly temperature curve on wide sizes and daily range bars on tall ones.
- **System Info, rebuilt.** A bold battery block with charging power, plus rings for memory, storage and CPU heat.
- **Settings sheets, rebuilt.** Long-press any widget → Settings opens a faster Material 3 Expressive sheet.
- **Root without buttons.** Root is picked up automatically as soon as you grant it.
- **First-start guide** that explains each optional permission, plus the Telegram channel.
- **Update reminders.** Checks GitHub once a day while the app is open, then downloads, verifies (same app, newer, same signing key) and installs in place.
- Installs over 2.0.x. Your widgets and settings stay.

<p align="center">
  <img src="docs/previews/home-setup.jpg" width="280" alt="WidgetsHub Home Screen Setup" />
</p>

---

## Standard (Non-Root) vs. Root (`UID-0`) Experience

**WidgetsHub works out of the box on stock, unrooted Android phones** — root is optional. There is no "Verify root" button: WidgetsHub checks for root when you open the app or a widget's settings, and when you tap an action that benefits from it. Grant root in `Magisk` / `KernelSU` / `APatch` and it is used right away; deny it and everything keeps working the standard way. When root is available, four hardware-centric widgets unlock deeper OS-level capabilities:

| Widget / Feature | Normal User (Unrooted Stock Android) | Rooted Power User (`UID-0` RootService) | How It Affects Real Usage |
| :--- | :--- | :--- | :--- |
| **Ringer Mode Pill** | **Vibrate** & **Sound** switch instantly; **Silent** prompts once for **Do Not Disturb Policy Access** (`android.permission.ACCESS_NOTIFICATION_POLICY`) and activates Silent via standard Android APIs (which can trigger the DND status icon / DND rules depending on ROM). | Calls hidden internal `setRingerModeInternal` directly at `UID-0`. | **True Silent without turning on Do Not Disturb** — no DND status bar icon, no suppressed DND exceptions, and **zero permission popups**. |
| **Boost & Clean** | Cleans **WidgetsHub's own cache**, optionally uses **Usage Access** (1-tap prompt) + `ActivityManager.killBackgroundProcesses` + Java GC to trim eligible background apps safely. | Runs system-wide `pm trim-caches`, scans & clears app `/cache` & `/code_cache` across `/data/user/0`, `/data/user_de/0`, `/sdcard/Android/data`, `/data/tombstones`, and `/data/anr` (strictly preserving databases, logins & prefs), executes `am kill-all`, and drops kernel page caches (`drop_caches`). | **Reclaims hundreds of MBs to GBs of storage cache and RAM** across *all* apps instead of trimming background processes one-by-one. |
| **System Info (Vitals)** | Shows live **Battery %**, charging wattage/mA, battery temperature, **RAM**, **Storage**, and any `/sys` CPU/thermal nodes left readable by your ROM's SELinux policy. | Directly reads kernel sysfs nodes (`/sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq` & `/sys/class/thermal/thermal_zone*`) when restricted by Android 10–15 SELinux rules. | Unlocks accurate **SoC / CPU peak & average thermal temperatures and live per-core CPU MHz clocks** on locked-down kernels where normal apps only see battery temps. |
| **Quick Toggles** | **Flashlight** works immediately via `CameraManager` (no camera permission required). **Auto-Rotate** & **Caffeine (30m timeout)** open a one-time prompt to grant **Modify System Settings (`WRITE_SETTINGS`)**, then toggle in 1 tap. | Writes `accelerometer_rotation` & `screen_off_timeout` directly at `UID-0`. | **Instant 1-tap Auto-Rotate & Caffeine right away** without granting `WRITE_SETTINGS` special access. |
| **Weather, Clocks & Focus** | **100% Identical** | **100% Identical** | Weather, Weather forecast, Digital Clock, Analog Clock and Focus Timer work with **zero root** and identical animations. |

> **Root Safety Guarantee**: WidgetsHub never runs arbitrary shell commands. It only asks for root while you are using it (opening the app or a settings sheet, or tapping a root-capable action), never from background timers. Its privileged AIDL service (`IRootRingerService.aidl`) strictly allowlists **4 scoped actions** (`setRingerModeInternal`, `cleanJunkAndBoost`, `readHardwareVitals`, and bounded `accelerometer_rotation`/`screen_off_timeout` writes). Without root, the matching Android permission (Do Not Disturb, Usage access, Modify system settings) is requested only when a widget needs it.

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

### Basic — place it and forget it
- **Digital Clock** (`4×2`, resizable to `4×1` or `1×4`): 11 typefaces (`Google Sans Flex`, `JetBrains Mono`, `Outfit`, `Instrument Serif`, `DM Serif Display`, `Bebas Neue`, `Syne`, `Space Mono`, `Audiowide`, `Pacifico`, `Caveat`), optional date, wallpaper-adaptive text contrast.
- **Analog Clock (Material You)** (`2×2`+): Expressive dial (`Circle` or `Squircle`) with optional AM/PM, day, date, time zone and a live seconds dot.
- **Weather** (`2×1` · 4 styles): Live glyph, temperature and condition from Open-Meteo (no API key). Tap to refresh.
- **Ringer mode** (`2×1` · 4 styles): Silent, Vibrate and Sound with a sliding puck and haptics.

### Intermediate — tools you tap every day
- **Quick Toggles** (`2×1`–`4×1` · 4 styles): Torch, Auto-rotate and Caffeine (30-minute stay-awake).
- **Focus Timer** (`2×1` pill, `2×2`+ card, or circle · 4 styles): a liquid timer: the widget drains as the phase runs. Pomodoro cycle with 15–60 min focus, 3–10 min short breaks, 15–30 min long break every 2–4 rounds, optional auto-start, round dots and a daily count. Tap to start or pause; the side button resets a started phase or skips ahead. Zero-drain: the countdown is a system timer and the level redraws at most once a minute without waking the phone.
- **Weather forecast** (`2×2`+ · 4 styles): a sky scene with a large weather illustration and a giant temperature, condition and high/low. `2×2` adds the next days; `4×2` adds an hourly temperature curve; taller sizes add the curve plus daily temperature range bars with rain chance.

### Advanced — system power tools
- **System Info** (`2×1` to `4×2`, tall too · 4 styles): a battery hero block (big percentage, thick gauge, charging watts or current, temperature) and rings for memory, storage and CPU heat with the CPU clock. Pick which readings to show.
- **Boost & Clean** (`2×1` pill, `2×2` card or circle · 4 styles): Live RAM meter, background trimming and cache cleanup. Deep system-wide clean with root.

---

## Appearance & Customization
Long-press any widget → **Settings** (or tap the tune button on a widget in the app) to open its Material 3 Expressive settings sheet:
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

1. Get **WidgetsHub** via **Orion Store** above or download **`WidgetsHub-v2.1.2-release.apk`** from [GitHub Releases](../../releases/latest). It installs over any earlier version and keeps your widgets and settings.
2. Install on Android 8.0+ (API 26–35).
3. Open **WidgetsHub**, pick a widget and a style, tap **Add to home screen**. You can also long-press your home screen → **Widgets** → **WidgetsHub**.
4. The app icon appears the first time WidgetsHub runs (for example when you add a widget). Want it gone? **Settings → Show app icon**. Reopen the app from any widget's settings or from App info.
5. Later versions: WidgetsHub checks GitHub once a day while open and offers the update in the app (Settings → About to check now or turn it off).
6. News, updates and support: [Telegram @filexFM](https://t.me/filexFM).

---

## Building from Source
```bash
git clone <repository-url>
cd WidgetsHub
./gradlew testDebugUnitTest lintDebug assembleDebug
```
