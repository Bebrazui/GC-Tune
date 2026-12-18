# GC Tune Modules Guide

GC Tune supports Magisk-style `.zip` modules that run under `uid 1000` (`system`) without root. Modules can run shell scripts (`apply.sh` / `revert.sh`), deploy resource overlays to `/data/bbkcore/theme/<package>`, stream live logs to the interactive terminal (`ui_print`), and prompt the user with physical volume keys (`chooseport`).

A complete reference module is included in the repository: [`modules/cn_debloat.zip`](../modules/cn_debloat.zip).

---

## Archive Structure

Package your module as a standard `.zip` archive (either at the archive root or inside a single top-level folder, max 8 MB):

```text
my_module.zip
├── module.json                  # Required metadata
├── icon.png                     # Optional avatar (PNG / WebP / JPG, recommended 128x128)
├── apply.sh                     # Optional uid 1000 script executed on enable
├── revert.sh                    # Optional uid 1000 script executed on disable / delete
└── overlays/                    # Optional OriginOS theme resource overlays
    ├── com.android.systemui/
    │   ├── theme_values.xml
    │   └── res/
    │       └── drawable-xxhdpi/
    └── com.vivo.fingerprintui/
        └── res/
            └── drawable-xxhdpi/
```

---

## `module.json` Specification

```json
{
  "id": "my_module_id",
  "name": "My Module",
  "version": "1.0.0",
  "author": "YourName",
  "description": "Short explanation of what the module changes."
}
```

| Field | Required | Description |
| :--- | :--- | :--- |
| `id` | Yes | Unique module identifier (`a-z`, `0-9`, `.`, `_`, `-`). Reinstalling a zip with the same `id` updates the module in place. |
| `name` | Yes | Display title shown in the Modules list and terminal header. |
| `version` | No | Version string (defaults to `1.0`). |
| `author` | No | Author name displayed next to the version. |
| `description` | No | Brief summary shown on the module card. |

---

## Interactive Terminal API (`ui_print` and `chooseport`)

Before executing `apply.sh` or `revert.sh`, GC Tune automatically injects two shell helper functions backed by a local TCP session (`127.0.0.1`):

### `ui_print "message"`

Streams a line immediately to the on-screen module terminal while the script is running.

Line color rules in the terminal:
- Lines starting with `*` render bold in the primary accent color (use for banners and questions).
- Lines starting with `-` render in primary text color (use for progress steps).
- Lines starting with `!` or `ERROR` render in error red (use for warnings and failures).
- Other lines render in muted secondary color.

### `chooseport`

Pauses execution and waits for the user to press **Volume Up (`Vol+`)** or **Volume Down (`Vol-`)** (physical hardware keys or the matching on-screen buttons).

- Returns exit code **`0`** when **Vol+** is pressed.
- Returns exit code **`1`** when **Vol-** is pressed (or on timeout / cancel).

### Example `apply.sh`

```sh
#!/system/bin/sh
ui_print "*******************************"
ui_print "  Example Module v1.0.0"
ui_print "  by Author"
ui_print "*******************************"

ui_print "* Enable custom tweak?"
ui_print "  Vol+ = Yes  |  Vol- = No"
if chooseport; then
  ui_print "- Applying tweak..."
  # uid 1000 commands here
  ui_print "- Done!"
else
  ui_print "- Skipped by user."
fi
```

### Example `revert.sh`

Always provide a clean `revert.sh` so disabling or deleting the module restores the original system state:

```sh
#!/system/bin/sh
ui_print "- Reverting changes..."
# restore packages, backups, or files here
ui_print "- Revert complete."
```

---

## Resource Overlays (`overlays/<package>`)

Any subdirectory under `overlays/` is automatically zipped and copied to `/data/bbkcore/theme/<package>` with `chmod 644` when the module is enabled, and removed when disabled:

- `overlays/com.android.systemui/` — automatically restarts SystemUI (`am crash com.android.systemui`).
- `overlays/android/` — framework-level values (applied on next reboot).
- `overlays/<other.package>/` — automatically force-stops the target package (`am force-stop <pkg>`).

Example `overlays/com.android.systemui/theme_values.xml` (hide privacy dot):

```xml
<?xml version="1.0" encoding="utf-8"?>
<VivoTheme>
    <bool name="config_enablePrivacyDot">false</bool>
</VivoTheme>
```

---

## Execution Environment & Limits

- Scripts run as **`uid=1000(system)`**, `context=u:r:system_app:s0`.
- Writable system locations include `/data/bbkcore/`, `/data/bbkcore/theme/`, and `/data/vfonts/`.
- `/system`, `/vendor`, `/product`, and `/data/system` are not writable without root.
- Users can inspect the full source of `apply.sh` and `revert.sh` directly inside GC Tune via the **Code** button before enabling any module.
- Avoid `settings put` inside raw `uid 1000` shell scripts on Android 16 (may throw NPE in `SettingsProvider` due to missing `callingPackage`); prefer `pm`, `appops`, `cmd role`, `cmd deviceidle`, or `/data/bbkcore/` files.
