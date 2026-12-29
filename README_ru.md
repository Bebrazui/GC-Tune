# GC Tune

[English](README.md) | **Русский** | [简体中文](README_zh.md)

[![GitHub Release](https://img.shields.io/github/v/release/Bebrazui/GC-Tune?style=flat-square&color=2ea44f)](https://github.com/Bebrazui/GC-Tune/releases/latest)
[![Build](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml/badge.svg)](https://github.com/Bebrazui/GC-Tune/actions/workflows/build.yml)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-brightgreen.svg?style=flat-square)](https://android.com)
[![UI](https://img.shields.io/badge/UI-Material%203%20Expressive-6750A4.svg?style=flat-square)](https://m3.material.io)

**Инструмент кастомизации и системного тюнинга Vivo / iQOO (OriginOS) в стиле Material 3 Expressive — без root и разблокировки загрузчика.**  
Заменяет китайский BlueLM Copilot на нижней полоске на Gemini или любого другого ассистента, перекрашивает системные Настройки OriginOS, ставит свое фото и тексты в «О телефоне», устанавливает `.ttf` шрифты, `.itz` темы, 35 форм иконок и выполняет команды от `uid 1000`.

[Скачать APK](https://github.com/Bebrazui/GC-Tune/releases/latest) · [Скриншоты](#скриншоты) · [Гайд по модулям](docs/MODULES.md) · [Совместимость](#совместимость) · [Быстрый старт](#быстрый-старт) · [Сборка](#сборка-из-исходников)

---

## Скриншоты

| Консоль и диагностика | Кастомизация | Системные настройки | Прочее и ассистент | Выбор языка |
| :---: | :---: | :---: | :---: | :---: |
| ![Консоль](docs/screenshots/console.png) | ![Кастомизация](docs/screenshots/customize.png) | ![Системные настройки](docs/screenshots/settings_theme.png) | ![Прочее](docs/screenshots/misc.png) | ![Язык](docs/screenshots/language.png) |

---

## Возможности

- **Система модулей (в стиле Magisk, `.zip`)**  
  Установка `.zip` модулей с названием, аватаркой, описанием, просмотром кода, ресурс-оверлеями (`overlays/<pkg>`), живым терминальным выводом (`ui_print`) и выбором кнопками громкости (`chooseport` — `Vol+` / `Vol-`). Встроен модуль **China Debloat**. Документация для авторов: [docs/MODULES.md](docs/MODULES.md).
- **Замена BlueLM Copilot на Gemini / любого ассистента**  
  Отключает BlueLM Copilot на нижней полоске и запускает Gemini или выбранное приложение через нативный `uid 1000` демон (`NavAssistDaemon`) с автозапуском после перезагрузки.
- **Кастомизация Системных настроек OriginOS**  
  3 вкладки (Цвета, О телефоне, Тексты) с живым предпросмотром «До / После»: перекраска акцентов, фона и заголовков (Monet или HSV/HEX), замена фото вместо логотипа OriginOS, правка имени устройства и подписей, поиск и массовая замена любых строк `Settings.apk`, экспорт/импорт пресетов JSON.
- **Системная консоль (`uid 1000`) и фоновый демон**  
  Выполнение команд через Game Cube с локальным демоном (`127.0.0.1:19998`). Автоматически выдает `WRITE_SECURE_SETTINGS` при первом срабатывании шторки — ПК не требуется.
- **Темы (`.itz`) и системные шрифты (`.ttf`)**  
  Патчинг `.itz` для iTheme и установка `.ttf` в `/data/vfonts` с автоматическими бэкапами `.bak`.
- **Перекраска иконок и 35 форм Material 3 Expressive**  
  Поддержка Monet, тонкой настройки цвета, слоев, паков ADW/Nova и всех 35 форм M3 Expressive.
- **Системные твики и защита фона**  
  Белый список Doze и заморозка приложений, отключение предупреждения громкости в наушниках и загорания экрана при снятии зарядки, настройка времени показа всплывающих уведомлений.
- **4 встроенных языка**  
  Выбор языка при первом запуске и в Настройках: Русский, English, 简体中文, Tiếng Việt.

---

## Как это работает

GC Tune **не** использует официальный или штатный IPC-интерфейс `Game Cube`.

- `com.vivo.gamecube` работает с правами `uid 1000` (`system`).
- В уязвимых сборках (`15.0.00` до `< 15.0.09.01`) при опросе состояния активного окна/FPS со шторки Game Cube заголовок окна попадает в `/system/bin/sh -c` (`ProcessBuilder`) без экранирования.
- GC Tune использует заголовок собственного окна, чтобы один раз поднять локальный демон `uid 1000` (`127.0.0.1:19998`), который дальше читает команды из `Settings.Secure` (`gc_tune_cmd`) и возвращает результат через broadcast ACK.
- В версиях `15.0.09.01_ex` и `15.0.09.02_de` Vivo вырезала вызов `/system/bin/sh -c` из `classes3.dex` и перевела `RuntimeUtils` на прямой `ProcessBuilder(List<String>)`, полностью закрыв этот механизм.

---

## Совместимость

**Проверенные устройства:** `vivo X200 Pro (CN)`, `vivo X300`, `vivo X300 Pro (CN)`, `vivo X300 Ultra`, `vivo X500`, `iQOO Neo 10 (CN / Global)`, `iQOO Neo 10R`, `iQOO Neo 11`, `iQOO Neo9S Pro+`.

> **Важно:** Совместимость сильно зависит от **версии ОС (OriginOS / Funtouch OS)** и конкретной **сборки Game Cube**, а не только от модели телефона. Одна и та же модель может работать или нет в зависимости от версии прошивки.

> **Важно — НЕ обновляйте Game Cube до `15.0.09.01_ex` / `15.0.09.02_de` и выше!** В `15.0.09.01_ex` и `15.0.09.02_de` Vivo полностью вырезала вызов `/system/bin/sh` из `classes3.dex`, после чего канал `uid 1000` перестает работать. Отключите автообновление в **V-Appstore** (`com.bbk.appstore`) или приостановите его командой `pm suspend --user 0 com.bbk.appstore`.

| Конфигурация | Статус | Примечание |
| :--- | :--- | :--- |
| **OriginOS 6 / 7 + Game Cube `15.0.00` – `< 15.0.09.01`** | Поддерживается | Вытяните шторку Game Cube и **нажмите на панель производительности (FPS)** для запуска `uid 1000`. |
| **Game Cube `15.0.09.01_ex` / `15.0.09.02_de` и выше** | **Не поддерживается (патч)** | В `classes3.dex` удален `/system/bin/sh`. Не обновляйте Game Cube. |
| **Game Cube `14.x` и ниже** | Не поддерживается | Канал `uid 1000` со шторки не запускается. |
| **Устройства без Game Cube** | Не поддерживается | Требуется `com.vivo.gamecube` с `uid 1000`. |

---

## Быстрый старт

1. Скачайте `gctune-signed.apk` из [Релизов](https://github.com/Bebrazui/GC-Tune/releases/latest) и установите.
2. Откройте **GC Tune** и выберите язык.
3. Добавьте **GC Tune** в **Ультраигровой режим (Game Cube) -> Поддерживаемые игры -> Другое**.
4. Вернитесь в GC Tune, нажмите **Проверить**, откройте **шторку Game Cube** и нажмите на **панель производительности (FPS)**.  
   После этого демон `uid 1000` запустится и сам выдаст `WRITE_SECURE_SETTINGS`.

---

## Сборка из исходников

Требуется **JDK 17** и **Android SDK (compileSdk 35)**.

```bash
git clone https://github.com/Bebrazui/GC-Tune.git
cd GC-Tune
./gradlew assembleRelease
```

Собранный APK появится в `app/build/outputs/apk/release/app-release.apk`.

---

## Лицензия и отказ от ответственности

Проект распространяется под лицензией [GNU General Public License v3.0](LICENSE).

ПО предоставляется **«как есть»** исключительно для исследований и личной кастомизации устройств, без каких-либо гарантий. Проект не связан с vivo или iQOO. Все изменения системных ресурсов вы выполняете на свой страх и риск.
