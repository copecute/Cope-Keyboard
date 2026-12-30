# Cope Keyboard

**Cope Keyboard** (`com.copecute.keyboard`) is an enhanced fork of [Unexpected Keyboard](https://github.com/Julow/Unexpected-Keyboard), a lightweight, privacy-conscious, open-source virtual keyboard for Android.

<p align="center">
<img src="./logo.hex.svg" alt="Cope Keyboard logo" width="200"/>
</p>

## What's Upgraded in Cope Keyboard

- **Vietnamese Telex & VNI Input Engine**:
  - Replaced corner-swipe Vietnamese diacritics on `QWERTY (Vietnamese)` with full **Telex** (`aa → â`, `aw → ă`, `ee → ê`, `oo → ô`, `ow → ơ`, `uw/w → ư`, `dd → đ`, tone keys `s/f/r/x/j/z`) and **VNI** (`1–5` tones, `0` clear tone, `6/7/8/9`) input modes.
  - Supports tone re-normalization, `qu`/`gi` onset handling, and double-tap undo.
- **Gboard-Style Categorized Settings**:
  - Reorganized settings into dedicated, easy-to-browse screens (*Languages & Layouts*, *Typing & Vietnamese*, *Theme & Appearance*, *Text Correction & Suggestions*, *Clipboard*, and *Behavior & Haptics*).
- **Floating Live Keyboard Preview**:
  - A persistent floating preview button is available on every screen inside the app so you can test typing, Telex/VNI, corner swipes, and live theme/sizing changes immediately.
- **Tuned Defaults Out of the Box**:
  - Auto-capitalisation: **Off** by default.
  - Key haptic vibration: **Custom 6 ms** enabled by default.
  - Clipboard history: **Enabled** by default with **30 minutes** retention.

## Core Features (from Unexpected Keyboard)

- Swipe keys toward their corners to enter symbols, numbers, and shortcuts quickly.
- Designed to work seamlessly with Termux (`Ctrl`, `Alt`, `Meta`, `Fn`, arrow/navigation keys) as well as everyday typing.
- Zero ads, zero internet permission, 100% open source.
- Offline spell-checking and word suggestions via downloadable dictionaries, customizable layouts, and 18+ built-in themes.

## Building & Contributing

See [Contributing](CONTRIBUTING.md) for build instructions (`./gradlew assembleDebug` and `./gradlew testDebugUnitTest`).

## Upstream Acknowledgement

This project is forked from **Unexpected Keyboard** by [Julow](https://github.com/Julow/Unexpected-Keyboard).
The upstream spell-checking engine was funded through [NGI Mobifree Fund](https://nlnet.nl/mobifree) ([NLnet](https://nlnet.nl)).
