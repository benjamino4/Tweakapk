# TUNER

Precision Android device input & gaming tuner built with Kotlin, Jetpack Compose, and a custom oscilloscope/instrument-panel UI.

## Features
- **Bootstrap (`bootstrap`)**: Automatic Shizuku / Root / Export-Only shell tier detection, copyable Android 7–10 PC ADB command, live `RUN id` probe.
- **Tuner (`tuner`)**: Rotary knob cluster bound to live system keys (`pointer_speed`, `touch_slop`, `long_press_timeout`, `tap_timeout`, `multi_press_timeout`, `window_animation_scale`), 300ms debounced writes, stock snapshot reset, optional detent haptics, live telemetry strip, and floating overlay toggle.
- **Explorer (`explorer`)**: Live enumeration of `settings` (`system`, `secure`, `global`), `device_config`, `getprop`, `cmd -l`, and `cmd overlay list` with bundled plain-language explainers, read-before-write verification, and favorites.
- **Curve (`curve`)**: Interactive piecewise cubic Bezier curve editor, 8 presets, empirical `CurveSolver` with fidelity gauge + atomic multi-key apply/rollback, derivative-weighted `CurvePlayer` (`input motionevent`) with foreground Stop button, and gated LSPosed `HookBridge`.
- **Shell (`shell`)**: Streaming REPL with autocomplete, command history, saved scripts, exportable logs, and Expert-Mode safety filter.
- **Telemetry (`telemetry`)**: Custom Compose Canvas oscilloscope graphs (`10s`/`30s`/`60s`), `ImpactTimeline` event markers, A/B ghost overlay, pause/scrub, screen-off auto-pause, Battery Saver scaling, CSV/PNG export, and honest `SOURCE_UNAVAILABLE` states.
- **Profiles & Foreground Watcher (`profiles`, `settings`)**: Save/apply/reorder/export JSON profiles, bind per-game packages, auto-apply via minimal `AccessibilityService` (`TYPE_WINDOW_STATE_CHANGED`, `canRetrieveWindowContent="false"`) or `UsageStatsManager` fallback with Undo notification.

## Build Steps
1. Open the project in Android Studio (JDK 11+, Android SDK installed).
2. Run unit tests:
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "dev.tuner.app.*"
   ```
3. Assemble debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. Install onto a connected device:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

## Shizuku Setup (No Root Required)
### Android 11+ (Wireless Debugging Pairing)
1. Install **Shizuku** from Google Play or GitHub releases.
2. Enable **Developer options** → **Wireless debugging**.
3. In Shizuku, tap **Pairing** → enter the 6-digit pairing code shown by Android Wireless Debugging.
4. Return to Shizuku and tap **Start**.
5. Open **TUNER** and grant the Shizuku permission prompt on the Bootstrap screen.

### Android 7–10 (One-Time PC ADB Command)
1. Enable **USB debugging** and connect your phone to a PC with `adb`.
2. Run the Shizuku start command shown on the **TUNER Bootstrap** screen:
   ```bash
   adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh
   ```
3. Open **TUNER** and verify the `ADB` badge lights up green (`#C6F24E`).

## Capability Tier Legend
| Tier | Meaning |
| --- | --- |
| `REAL` | Verified Android `settings` / framework keys readable and writable via Shizuku or Root. |
| `EXPERIMENTAL` | `device_config` flags whose writability depends on OEM and Android version. |
| `ROOT` | Kernel/sysfs nodes, raw `getevent` touch devices, and `ro.*` properties requiring Root. |
| `SCRIPTED` | Timed gesture/curve playback via `input motionevent` (no kernel hook). |
| `HOOK` | Exact dispatch-layer curve remapping — requires an optional companion LSPosed module. |

## Safety Notes
- **Always snapshots before writing**: TUNER captures the stock value before modifying a key and verifies every write with a read-back.
- **Auto-revert guard**: Dangerous keys (`wm density`, `wm size`, etc.) trigger a countdown notification with **Keep** / **Revert** actions.
- **Quick Reset**: Use the top-bar `RESET` button, notification **Reset All** action, or the **Reset Tweaks** Quick Settings Tile to restore all dirty keys.
- **Safety filter**: Destructive shell commands (`rm -rf`, `pm uninstall` on system packages, `device_provisioned`, `setprop ro.*`, reboot) are blocked unless **Expert Mode** (and **Root** for `ro.*`) is explicitly enabled.

## What This Cannot Do
- **No game hacks, aim assist, wallhacks, auto-aim, macros against game rules, or free diamonds/currency.** TUNER only adjusts standard Android device input/display settings and runs local telemetry diagnostics.
- **Live input curve remapping** at the kernel/dispatch layer requires **Root + a companion LSPosed module** (`HookBridge` IPC contract only; the hook module itself is not bundled).
- **Fling/scroll friction overrides** and custom VelocityTracker curves inside third-party apps require an **LSPosed hook** or framework modification.
- **Raw `getevent` touch coordinates / sysfs touch nodes** may return `NEEDS_ROOT` depending on device SELinux policy; TUNER reports `SOURCE_UNAVAILABLE` rather than fabricating data.

## Input Shaping & Locks Compliance
This tool shapes Android input events only. It does not read, modify, or interact with game files or memory, and it does not capture the screen to detect enemies. Locks and circles are placed by you and are fixed. Live clamping of your finger and tap-through require HOOK tier (root + LSPosed). Non-root clamps scripted gestures only. Moving targets are tracked by your horizontal input; the band only prevents vertical drift. Headshot consistency depends on your placement and practice. Any feature that reads game state or screen to auto-aim is cheating and is not included.

## Per-Version Android Setup Table
| Android Version (API) | Shizuku / Shell Bootstrap | Foreground Service Type | Overlay Window Type | Edge-to-Edge & Permissions |
| --- | --- | --- | --- | --- |
| Android 7.0–7.1 (API 24–25) | One-time PC `adb shell sh .../start.sh` (or Root) | Plain `startForeground` (no channel) | `TYPE_PHONE` | Standard padding; no runtime notification prompt |
| Android 8.0–9 (API 26–28) | One-time PC `adb shell sh .../start.sh` (or Root) | Plain `startForeground` with channel | `TYPE_APPLICATION_OVERLAY` | `input motionevent` reliable on API 28+ (swipe fallback below) |
| Android 10 (API 29) | One-time PC `adb shell sh .../start.sh` (or Root) | `DATA_SYNC` | `TYPE_APPLICATION_OVERLAY` | `device_config` available with Shizuku/Root |
| Android 11–12L (API 30–32) | Wireless Debugging 6-digit pairing (no PC) | `DATA_SYNC` | `TYPE_APPLICATION_OVERLAY` | `WindowInsets.safeDrawing` active |
| Android 13 (API 33) | Wireless Debugging 6-digit pairing | `DATA_SYNC` | `TYPE_APPLICATION_OVERLAY` | `POST_NOTIFICATIONS` + Allow Restricted Settings for A11y |
| Android 14+ (API 34–37+) | Wireless Debugging 6-digit pairing | `SPECIAL_USE` | `TYPE_APPLICATION_OVERLAY` | `POST_NOTIFICATIONS` + Allow Restricted Settings + full insets |

## One-time unlock
Grant ADB-level access once. After that, the app runs commands through the authorized backend — no PC, no re-pairing, no re-running commands on subsequent launches.

| Device | First time | After reboot | After app update | Truly once? |
| --- | --- | --- | --- | --- |
| Rooted (any) | su dialog once | auto | auto | forever |
| Android 11+ | wireless pair once | 1 tap in Shizuku (or boot-on) | auto | pair once |
| Android 7–10 | PC command once | PC again unless root/boot-on | auto | per boot |
| Export mode | n/a | n/a | n/a | no |

Honest promise: "Grant once. No PC again on Android 11+ (one tap after reboot). Android 7–10 needs a PC once, and again after reboot unless rooted. Root = once forever."

Uninstall/reinstall or clearing app data requires re-grant (Shizuku permission is per-package install). App updates do not.


