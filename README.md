# GC Tune

[![GitHub Release](https://img.shields.io/github/v/release/Bebrazui/GC-Tune?style=flat-square&color=2ea44f)](https://github.com/Bebrazui/GC-Tune/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-brightgreen.svg?style=flat-square)](https://android.com)
[![OriginOS](https://img.shields.io/badge/OriginOS-Vivo%20%2F%20iQOO-informational.svg?style=flat-square)](https://www.vivo.com/origin-os)
[![UI](https://img.shields.io/badge/UI-Material%203%20Expressive-6750A4.svg?style=flat-square)](https://m3.material.io)

Material 3 Expressive toolkit for Vivo and iQOO devices on OriginOS. Runs system-level (`uid 1000`) commands, themes System Settings, installs custom `.itz` themes and `.ttf` fonts, recolors launcher icons, replaces the nav-bar assistant, and applies system tweaks without root or an unlocked bootloader.

[Download Latest Release](https://github.com/Bebrazui/GC-Tune/releases/latest) · [Quick Setup](#quick-setup) · [Features](#features) · [Building](#building)

---

## Features

- **System Shell (`uid 1000`) & Background Daemon**  
  Executes commands as `uid 1000` via the Game Cube subsystem and keeps an idle-safe local wake daemon (`127.0.0.1:19998`) alive until reboot. Automatically grants `WRITE_SECURE_SETTINGS` on first trigger.
- **Device Compatibility Diagnostics**  
  Live status banner verifying Game Cube `uid 1000`, game mode state, active daemon, and channel response.
- **System Settings Customization**  
  Recolor switches, sliders, backgrounds, and titles (Monet wallpaper colors or manual HSV/HEX), replace the OriginOS logo card photo in *About Phone*, override device name and *About Phone* labels, search and bulk-replace any text in `Settings.apk`, and export/import presets as JSON.
- **Themes (`.itz`) & System Fonts (`.ttf`)**  
  Patches `.itz` theme metadata for iTheme import and installs custom `.ttf` fonts into `/data/vfonts` with `.bak` backups.
- **Icon Recoloring & 35 Material 3 Expressive Shapes**  
  Supports Monet and manual colors, desaturation/brightness/strength sliders, layered backgrounds, ADW/Nova icon packs, and all 35 Material 3 Expressive icon shapes.
- **System Assistant & Nav-Bar Remap**  
  Disable BlueLM Copilot on the bottom gesture bar and launch Gemini or any installed assistant via a native `uid 1000` input daemon (`NavAssistDaemon`).
- **System Tweaks & Background Guard**  
  Whitelist apps from Doze, freeze/unfreeze packages, disable headphone safe-volume warnings, disable screen wake on charger unplug, and adjust heads-up notification duration.
- **Multi-language UI**  
  Built-in language selector on first launch and in Settings: Russian, English, Simplified Chinese (`简体中文`), and Vietnamese (`Tiếng Việt`).

---

## Quick Setup

1. Download `gctune-signed.apk` from [Releases](https://github.com/Bebrazui/GC-Tune/releases/latest) and install it.
2. Launch **GC Tune** and choose your language.
3. Add **GC Tune** to **Ultra Game Mode (Game Cube) -> Supported Games -> Other Apps**.
4. Return to GC Tune, tap **Test** (or run any command), pull the **Game Cube sidebar**, and tap the **Performance / FPS panel**.  
   Once triggered, the `uid 1000` daemon starts and grants `WRITE_SECURE_SETTINGS` automatically.

---

## Building from Source

### Prerequisites

- JDK 17
- Android SDK (compileSdk 35)

### Build

```bash
git clone https://github.com/Bebrazui/GC-Tune.git
cd GC-Tune
./gradlew assembleRelease
```

The signed release APK is output to `app/build/outputs/apk/release/app-release.apk`.

---

## Disclaimer

This project is provided for research and personal device customization. Modifying system resources is done at your own risk.
