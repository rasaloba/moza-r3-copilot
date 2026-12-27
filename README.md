[🇪🇸 Español](README.es.md) | [🇬🇧 English](README.en.md)

# Moza R3 Copilot

Hi! I'm Alberto 🙂 I play on Xbox with a Moza R3 and I made this app for the Moza R3 on Xbox, to tune it my own way, with per-car profiles and a voice copilot that understands how the car behaves on track. So I made this app and I'm sharing it for free in case it's useful to someone else.

It still has rough edges, but I'm really happy to share it. If you try it, I'd love to hear what you think: what you'd like to see changed, what's missing and what you'd improve, in [**Issues**](https://github.com/rasaloba/moza-r3-copilot/issues), in English or Spanish. Thanks for stopping by!

## ⬇️ Download the APK

You can download the current version (v1.3), ready to install on Android, from **[Releases](https://github.com/rasaloba/moza-r3-copilot/releases/latest)**. It's a debug APK, not from the Play Store, so Android will ask you to allow installs from your browser. Use it at your own risk and read the safety warning below first.

Unofficial Android app to tune a **MOZA R3** base over Bluetooth LE and load realistic per-car profiles for **Assetto Corsa** and **Assetto Corsa Competizione** (232 cars), with manual controls and a voice copilot in English or Spanish.

> **Not affiliated with MOZA Racing / Gudsen.** MOZA, Assetto Corsa and other names are trademarks of their owners. Community interoperability project, no warranty. The official app remains the reference for calibration, firmware and delicate operations.

## 📸 The app in pictures

| Car picker | Car detail | Voice copilot |
|---|---|---|
| ![Car picker](docs/screenshots/coches.png) | ![Ferrari 488 GT3 Evo detail](docs/screenshots/detalle-coche.png) | ![Voice copilot](docs/screenshots/copiloto-voz.png) |

## What it does

- Connects to the base over BLE and reads/writes only confirmed parameters, verifying every write by reading it back (the base doesn't return a valid ack).
- Per-car profiles: steering angle, relative effort compressed to the R3's 3.9 Nm, damper/friction/inertia/EQ and in-game setup guidance.
- Photorealistic studio photos for all 232 cars, in the picker and on each car's page.
- Natural voice copilot: understands symptoms ("it won't turn under braking", "the rear steps out on exit", "make it slide less"), suggests one change at a time, remembers what didn't work per car and doesn't repeat it.
- Call mode: it listens, answers by voice and goes back to listening on its own.
- Official R3 presets as reference and a local library, no account needed.
- **English / Español**: language switch in Settings that changes the whole app and the voice system on the fly.

## 🎙️ Try the voice copilot

> **Say: "it won't turn under braking"**
> If it understood you, it should answer with an entry-understeer diagnosis and propose one small change (friction -5 and damping -5), asking you to say **"apply it"** before changing anything. If instead it asks you to repeat or talks about something else, that is a voice-recognition miss, not the symptom logic.

- **Bluetooth pairing:** you do **not** need to pair the R3 in Android Settings first. The app discovers it in-app over Bluetooth LE, with no bonding: just open the app, let it scan and connect to the Moza R3.
- Tested on the Moza R3 on Xbox; not yet tested on other Moza bases, and per-car profiles are scaled for the R3. Use at your own risk.

## FFB safety ⚠️

This is force-feedback hardware: use it with the wheel still, no active session, and hands off while changes are applied.

- Strict command allowlist; no calibration, reset, firmware, torque unlock or BLE/USB mode switching.
- Snapshot first, diff in a safe order, read-back verification, rollback and undo.
- Parameters without a confirmed command: read-only or unavailable, never made up.
- If the wheel moves or pushes for no reason: hands off and cut the power.

## Status

v1.3 tested on the Moza R3 on Xbox (ESX rim, SR-P Lite pedals + Performance Kit). 321 unit tests. Not yet tested on other Moza bases; per-car profiles are scaled for the R3, use at your own risk.

### What's new in v1.3 — full English pass

- I tested v1.2 in English myself and found plenty of Spanish leftovers. This release fixes that properly: a full audit of every visible string, dictionaries grown from 1028 to 1536 keys, all 232 car descriptions in English, and five review passes until the last one came back clean.

### What's new in v1.2 — English / Español

- Language switch in Settings that changes **the whole app and the voice system** on the fly: interface, speech recognition, spoken replies, commands, symptoms, confirmations and car descriptions. Spanish by default.
- Quick English test: switch to English in Settings and tell the copilot "it won't turn under braking". If it understood you, it should answer with an entry-understeer diagnosis and propose one small change (friction -5 and damping -5), asking you to say "apply it" before changing anything. If instead it asks you to repeat or talks about something else, that is a voice-recognition miss, not the symptom logic.

### What's new in v1.1

- Photorealistic studio photos for all 232 AC and ACC cars, in the picker and on each car's page.
- 490 lightweight WebP images built into the app, no connection or downloads needed.

Known pending items: centering-spring scale, Road Sensitivity/FFB filter command, rim LEDs and live pedal output, to be validated on more hardware.

## Building

Requires JDK 17 and Android SDK 35.

```bash
cd android
./gradlew assembleDebug testDebugUnitTest
```

## Layout

- `android/` — Kotlin + Jetpack Compose app
- `data/` — profiles, voice aliases, descriptions and presets (CSV/JSON)
- `tests/` — data and logic tests in Python

## License

Code under the MIT license (see `LICENSE`). Profile data is an original compilation by this project; official preset values are included as factual interoperability reference and remain their owners' property.

## 💬 Feedback, ideas and bugs

Tried it? Tell me what you think in [**Issues**](https://github.com/rasaloba/moza-r3-copilot/issues/new/choose): what you'd like changed, what's missing, what you'd improve or what bug you found. There are templates for ideas and bugs, in English or Spanish, whichever you prefer. Thanks!
