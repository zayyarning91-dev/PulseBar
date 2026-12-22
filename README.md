# PulseBar

Ultra-lightweight Android system stats overlay rebuilt as a modern replacement for **Cool Tool**, tuned for **REDMAGIC 10 Air (`NX779J`, Android 16 / RedMagicOS 11, 6000 mAh)**.

## Key Features
- **Zero-Bloat Architecture**: Pure `Canvas` overlay view (`OverlayTextView`) inside a single `specialUse` foreground service — no Jetpack Compose runtime kept in RAM 24/7. Polling pauses completely on `ACTION_SCREEN_OFF`.
- **Renameable Multi-Slot System**: Customize labels, rows (1–3), anchor (`Top Left` / `Top Center` / `Top Right`), Y offset, background opacity, font size, **item gap (`dp`)**, and **letter spacing (`em`)** per slot.
- **Fullscreen Landscape Auto-Switch**: Automatically switches to your designated Landscape slot in fullscreen landscape apps and restores your Normal slot in portrait.
- **Dedicated Charging Slot + English Overlay Popup**: Prompts `"Charger connected. Switch to Charging slot?"` with `Switch` / `Keep` (auto-dismiss timer). Automatically reverts to the Normal slot when unplugged.
- **Real Charging Voltage, Amp & Wattage**: Uses `BatteryManager` plus optional **Shizuku** (`/sys/class/power_supply/usb/` & `battery/`) for raw charger-side V/A. Includes manual current multiplier & sign inversion.
- **Battery Health & Actual mAh Calculator**: Pre-configured for **6000 mAh**. Tracks coulomb integration (`Σ I_mA × Δt`) per charge cycle (confirmed `≤15% → 100%` cutoff vs estimated partial cycles).
- **Estimated Full Charge Time Label**: Combines Android `computeChargeTimeRemaining()` with live rolling average current.
- **100% Full-Charge Cutoff Alert (Charge Separation Safe)**: Optional toggle that fires **1 vibrate + 1 beep** only when `level == 100%` AND current stays below cutoff threshold (`80 mA` default) for `6s`. Safe when using REDMAGIC Charge Separation / Bypass Charging below 100%.
- **Extras**: Real-time Wattage (`W`), battery overheat red highlighting (`≥42°C`), optional 80% custom alarm, Quick Settings Tile, and JSON Export/Import backup.

## Build
```bash
gradle testDebugUnitTest assembleDebug
```
Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.
