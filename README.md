# GC Tune

**English** | [Русский](README_ru.md) | [简体中文](README_zh.md)

[![GitHub Release](https://img.shields.io/github/v/release/Bebrazui/GC-Tune?style=flat-square&color=2ea44f)](https://github.com/Bebrazui/GC-Tune/releases/latest)
[![Build](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml/badge.svg)](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-brightgreen.svg?style=flat-square)](https://android.com)
[![UI](https://img.shields.io/badge/UI-Material%203%20Expressive-6750A4.svg?style=flat-square)](https://m3.material.io)

**Material 3 Expressive system toolkit for Vivo & iQOO (OriginOS) — without root or an unlocked bootloader.**  
Replace Chinese BlueLM Copilot on the nav bar with Gemini (or any assistant), recolor and customize OriginOS System Settings, install `.ttf` fonts and `.itz` themes, recolor icons with 35 Material 3 Expressive shapes, and run `uid 1000` commands directly from your phone.

[Download Latest APK](https://github.com/Bebrazui/GC-Tune/releases/latest) · [Screenshots](#screenshots) · [Modules Guide](docs/MODULES.md) · [Compatibility](#compatibility) · [Quick Setup](#quick-setup) · [Building](#building)

---

## Screenshots

| Console & Diagnostics | Customize Hub | System Settings Theming | Misc & Assistant | Language Picker |
| :---: | :---: | :---: | :---: | :---: |
| ![Console](docs/screenshots/console.png) | ![Customize](docs/screenshots/customize.png) | ![System Settings](docs/screenshots/settings_theme.png) | ![Misc](docs/screenshots/misc.png) | ![Language](docs/screenshots/language.png) |

---

## Features

- **Magisk-style Modules System (`.zip`)**  
  Install `.zip` modules with name, avatar icon, description, code viewer, resource overlays (`overlays/<pkg>`), live terminal streaming (`ui_print`), and Volume Key selection (`chooseport` with `Vol+`/`Vol-`). Ships with the preloaded **China Debloat** module. See [docs/MODULES.md](docs/MODULES.md) to build your own.
- **Replace BlueLM Copilot with Gemini / Any Assistant**  
  Disable BlueLM Copilot on the bottom gesture bar and launch Gemini or any installed assistant via a native `uid 1000` input daemon (`NavAssistDaemon`), surviving reboots.
- **System Settings Customization (Colors, About Phone, Texts)**  
  Recolor switches, sliders, backgrounds, and titles (Monet wallpaper colors or manual HSV/HEX with live Before/After preview), replace the OriginOS logo card photo in *About Phone*, edit device name and labels, search & bulk-replace any string in `Settings.apk`, and export/import presets as JSON.
- **System Shell (`uid 1000`) & Persistent Daemon**  
  Run `uid 1000` commands via Game Cube with an idle-safe local wake daemon (`127.0.0.1:19998`). Automatically grants `WRITE_SECURE_SETTINGS` on first trigger — no PC required.
- **Themes (`.itz`) & System Fonts (`.ttf`)**  
  Patches `.itz` metadata for iTheme and installs custom `.ttf` fonts into `/data/vfonts` with `.bak` backups.
- **Icon Recoloring & 35 Material 3 Expressive Shapes**  
  Monet or custom tinting, desaturation/brightness/strength tuning, layered backgrounds, ADW/Nova icon packs, and all 35 Material 3 Expressive shapes.
- **System Tweaks & Background Guard**  
  Doze whitelist & app freezing, disable headphone safe-volume warning, disable screen wake on charger unplug, and adjust heads-up notification duration.
- **4 Built-in Languages**  
  First-run language picker and switcher in Settings: Russian, English, Simplified Chinese (`简体中文`), and Vietnamese (`Tiếng Việt`).

---

## How It Works

GC Tune does **not** use an official or intended `Game Cube` IPC API.

- `com.vivo.gamecube` runs under `uid 1000` (`system`).
- In affected builds (`15.0.00` up to `< 15.0.09.01`), when the Game Cube sidebar polls the active window/FPS state, it passes an unsanitized window title into `/system/bin/sh -c` (`ProcessBuilder`).
- GC Tune uses its own window title to bootstrap a lightweight local `uid 1000` wake daemon (`127.0.0.1:19998`), which then reads commands from `Settings.Secure` (`gc_tune_cmd`) and returns results via broadcast ACK.
- In `15.0.09.01_ex` and `15.0.09.02_de`, Vivo removed the `/system/bin/sh -c` call from `classes3.dex` and switched `RuntimeUtils` to direct `ProcessBuilder(List<String>)`, patching the mechanism.

---

## Compatibility

**Confirmed working devices:** `vivo X200 Pro (CN)`, `vivo X300`, `vivo X300 Pro (CN)`, `vivo X300 Ultra`, `vivo X500`, `iQOO Neo 10 (CN / Global)`, `iQOO Neo 10R`, `iQOO Neo 11`, `iQOO Neo9S Pro+`.

> **Important:** Compatibility depends heavily on your **OS version (OriginOS / Funtouch OS)** and **Game Cube build**, not only on the phone model. The same model may work or fail depending on the installed firmware/security patch.

> **Warning — Do NOT update Game Cube to `15.0.09.01_ex` / `15.0.09.02_de` or newer!** Vivo removed the `/system/bin/sh` execution path in `15.0.09.01_ex` and `15.0.09.02_de` (`classes3.dex`), which permanently breaks the `uid 1000` channel. Disable auto-updates in **V-Appstore** (`com.bbk.appstore`) or suspend it via `pm suspend --user 0 com.bbk.appstore`.

| Environment | Status | Notes |
| :--- | :--- | :--- |
| **OriginOS 6 / 7 + Game Cube `15.0.00` – `< 15.0.09.01`** | Supported | Pull the Game Cube sidebar and **tap the Performance / FPS panel** to trigger `uid 1000`. |
| **Game Cube `15.0.09.01_ex` / `15.0.09.02_de` or newer** | **Not supported (Patched)** | Vivo removed `/system/bin/sh` in `classes3.dex`. Do not update Game Cube. |
| **Game Cube `14.x` or older** | Not supported | Does not trigger the `uid 1000` channel from the sidebar. |
| **Non-Vivo / Non-Game Cube devices** | Not supported | Requires `com.vivo.gamecube` running under `uid 1000`. |

---

## Quick Setup

1. Download `gctune-signed.apk` from [Releases](https://github.com/Bebrazui/GC-Tune/releases/latest) and install it.
2. Open **GC Tune** and select your language.
3. Add **GC Tune** to **Ultra Game Mode (Game Cube) -> Supported Games -> Other Apps**.
4. Return to GC Tune, tap **Test** (or run any command), pull the **Game Cube sidebar**, and tap the **Performance / FPS panel**.  
   The `uid 1000` daemon will start and automatically grant `WRITE_SECURE_SETTINGS`.

---

## Building from Source

Requires **JDK 17** and **Android SDK (compileSdk 35)**.

```bash
git clone https://github.com/Bebrazui/GC-Tune.git
cd GC-Tune
./gradlew assembleRelease
```

The built APK is placed in `app/build/outputs/apk/release/app-release.apk`.

---

## License & Disclaimer

Licensed under the [GNU General Public License v3.0](LICENSE).

This project is provided **"as is"** for research and personal device customization only, without warranty of any kind. It is not affiliated with or endorsed by vivo or iQOO. Modifying system resources is done at your own risk.
