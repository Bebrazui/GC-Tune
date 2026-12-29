# GC Tune

[English](README.md) | [Русский](README_ru.md) | **简体中文**

[![GitHub Release](https://img.shields.io/github/v/release/Bebrazui/GC-Tune?style=flat-square&color=2ea44f)](https://github.com/Bebrazui/GC-Tune/releases/latest)
[![Build](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml/badge.svg)](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-brightgreen.svg?style=flat-square)](https://android.com)
[![UI](https://img.shields.io/badge/UI-Material%203%20Expressive-6750A4.svg?style=flat-square)](https://m3.material.io)

**面向 vivo / iQOO（OriginOS）的 Material 3 Expressive 免 Root 系统工具箱（无需解锁 Bootloader）。**  
支持关闭导航条蓝心小V并替换为 Gemini 或任意语音助手、自定义系统设置配色与“关于手机”图片/文本、安装 `.ttf` 字体与 `.itz` 主题、35 种 Material 3 Expressive 图标形状，以及直接执行 `uid 1000` 系统命令。

[下载最新版 APK](https://github.com/Bebrazui/GC-Tune/releases/latest) · [界面截图](#界面截图) · [模块开发文档](docs/MODULES.md) · [兼容性](#兼容性) · [快速上手](#快速上手) · [源码编译](#源码编译)

---

## 界面截图

| 控制台与兼容性检测 | 个性化中心 | 系统设置配色 | 更多与语音助手 | 语言选择 |
| :---: | :---: | :---: | :---: | :---: |
| ![控制台](docs/screenshots/console.png) | ![个性化](docs/screenshots/customize.png) | ![系统设置](docs/screenshots/settings_theme.png) | ![更多](docs/screenshots/misc.png) | ![语言](docs/screenshots/language.png) |

---

## 核心功能

- **类 Magisk 模块系统（`.zip`）**  
  支持导入带名称、图标、描述、代码查看器、资源覆盖（`overlays/<pkg>`）的 `.zip` 模块，内置实时终端日志（`ui_print`）与音量键交互选择（`chooseport`，`Vol+` / `Vol-`），预置 **China Debloat** 精简模块。开发文档见 [docs/MODULES.md](docs/MODULES.md)。
- **替换导航条蓝心小V为 Gemini 或任意助手**  
  关闭底部导航条上的蓝心小V，通过原生 `uid 1000` 守护进程（`NavAssistDaemon`）长按导航条启动 Gemini 或任意指定应用，重启后自动恢复。
- **系统设置深度定制（配色 / 关于手机 / 文本替换）**  
  支持壁纸取色（Monet）或手动 HSV/HEX 调色（带实时修改前后预览）、替换“关于手机”OriginOS 卡片图片、修改设备名称与标签、全文搜索并批量替换 `Settings.apk` 文本，以及 JSON 预设导出/导入。
- **uid 1000 控制台与常驻守护进程**  
  通过游戏魔盒通道获取 `uid 1000` 权限，本地端口守护进程（`127.0.0.1:19998`）零轮询省电运行；首次触发侧边栏时自动授予 `WRITE_SECURE_SETTINGS`，全程无需连接电脑。
- **主题（`.itz`）与系统字体（`.ttf`）**  
  自动修补第三方 `.itz` 主题以便 i 主题应用，支持替换 `/data/vfonts` 字体并自动生成 `.bak` 备份。
- **图标着色与 35 种 Material 3 Expressive 形状**  
  支持壁纸取色、精细调色、分层背景、ADW/Nova 图标包以及官方 35 种 M3 Expressive 图标形状。
- **系统微调与后台保护**  
  Doze 白名单与冻结应用、关闭耳机高音量弹窗、关闭拔出充电器亮屏、自定义悬浮通知停留时长。
- **内置 4 种语言**  
  首次启动支持直接选择：简体中文、English、Русский、Tiếng Việt。

---

## 工作原理

GC Tune **并未**使用 `Game Cube` 的官方或常规 IPC 接口。

- `com.vivo.gamecube` 以 `uid 1000`（`system`）身份运行。
- 在受影响版本（`15.0.00` 至 `< 15.0.09.01`）中，拉出侧边栏读取当前窗口/FPS 状态时，未转义的窗口标题会被传入 `/system/bin/sh -c`（`ProcessBuilder`）。
- GC Tune 借由自身窗口标题拉起轻量级本地 `uid 1000` 守护进程（`127.0.0.1:19998`），此后通过 `Settings.Secure`（`gc_tune_cmd`）读取命令并通过 broadcast ACK 返回结果。
- 在 `15.0.09.01_ex` 和 `15.0.09.02_de` 中，vivo 移除了 `classes3.dex` 里的 `/system/bin/sh -c` 调用并改为直接 `ProcessBuilder(List<String>)`，修复了该漏洞。

---

## 兼容性

**已确认支持机型：** `vivo X200 Pro (国行)`、`vivo X300`、`vivo X300 Pro (国行)`、`vivo X300 Ultra`、`vivo X500`、`iQOO Neo 10 (国行 / 国际版)`、`iQOO Neo 10R`、`iQOO Neo 11`、`iQOO Neo9S Pro+`。

> **注意：** 是否可用在很大程度上取决于 **系统版本（OriginOS / Funtouch OS）** 和 **游戏魔盒版本**，而不仅仅是机型。同一款机型在不同系统或安全补丁版本上的表现可能不同。

> **警告 — 请勿将游戏魔盒更新到 `15.0.09.01_ex` / `15.0.09.02_de` 及以上版本！** vivo 在 `15.0.09.01_ex` 和 `15.0.09.02_de` 的 `classes3.dex` 中移除了 `/system/bin/sh` 调用，导致 `uid 1000` 通道失效。请在 **vivo 应用商店**（`com.bbk.appstore`）关闭自动更新，或执行 `pm suspend --user 0 com.bbk.appstore` 暂停商店。

| 环境 | 状态 | 说明 |
| :--- | :--- | :--- |
| **OriginOS 6 / 7 + 游戏魔盒 `15.0.00` – `< 15.0.09.01`** | 支持 | 拉出游戏侧边栏后，**必须点击性能/帧率（FPS）面板**才能触发 `uid 1000` 提权。 |
| **游戏魔盒 `15.0.09.01_ex` / `15.0.09.02_de` 及以上** | **不支持（已修复）** | `classes3.dex` 已移除 `/system/bin/sh`，请勿更新。 |
| **游戏魔盒 `14.x` 及以下** | 不支持 | 侧边栏无法触发 `uid 1000` 通道。 |
| **非 vivo / 无游戏魔盒设备** | 不支持 | 依赖以 `uid 1000` 运行的 `com.vivo.gamecube`。 |

---

## 快速上手

1. 前往 [Releases](https://github.com/Bebrazui/GC-Tune/releases/latest) 下载并安装 `gctune-signed.apk`。
2. 打开 **GC Tune** 并选择界面语言。
3. 在 **游戏魔盒 -> 支持的游戏 -> 其他应用** 中添加 **GC Tune**。
4. 返回 GC Tune 点击 **测试**，拉出 **游戏侧边栏** 并点击 **性能/帧率面板**。  
   触发后 `uid 1000` 守护进程将自动启动并授予 `WRITE_SECURE_SETTINGS` 权限。

---

## 源码编译

需要 **JDK 17** 与 **Android SDK (compileSdk 35)**。

```bash
git clone https://github.com/Bebrazui/GC-Tune.git
cd GC-Tune
./gradlew assembleRelease
```

编译产物位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 许可证与免责声明

本项目基于 [GNU General Public License v3.0](LICENSE) 开源。

本软件按**“现状”**提供，仅用于技术研究与个人设备自定义，不提供任何形式的担保。本项目与 vivo / iQOO 无关。修改系统资源所产生的一切风险由用户自行承担。
