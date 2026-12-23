# OrcaSlicer Mobile

[Donate to OG developer](https://www.patreon.com/cw/CodeMasterCody3D)

[Donate to OrcaSlicer Mobile for Android Via Cash app](https://cash.app/$codyddixon)



A 3D printing slicer for Android, powered by the real **OrcaSlicer** engine.

OrcaSlicer Mobile takes the excellent Android slicer shell from [Slice Beam](https://github.com/utkabobr/SliceBeam) and replaces its slicing core with a full port of [OrcaSlicer](https://github.com/SoftFever/OrcaSlicer)'s `libslic3r` — so the G-code you slice on your phone comes from the same engine you use on the desktop.

## Features

- **OrcaSlicer 2.5.3 slicing engine** running natively on-device: Arachne wall generator, tree supports, seam control, adaptive layers, and the rest of the Orca feature set
- **OrcaSlicer profile import** — load `.orca_printer` / `.orca_filament` config bundles, including profile inheritance resolution and automatic download of vendor base profiles
- **Multi-color painting** — paint models with brush, bucket-fill, and height-range tools from a palette of up to 16 filaments; sliced output gets proper tool changes, a prime tower, and per-filament flush volumes
- **G-code preview** with feature-type and filament/tool color views
- **Profile editor** with OrcaSlicer setting names and categories
- **3MF / STL / STEP / OBJ model import**, transform tools, auto-arrange, cut tool, auto-orient
- **Bambu Lab remote control** — a Remote tab that talks to Bambu Lab printers over the LAN (MQTT over TLS with the printer's access code) or through a Bambu account: live nozzle and bed temperatures, fans, chamber light, pause/resume/stop, and filament presets. The tab is shown only when the selected printer preset is a Bambu Lab printer
- **Post-processing pipeline** — run Python post-processing scripts (for example BrickLayers) on the sliced G-code, with a CPython bundled for Android
- **Calibration** — built-in Pressure Advance (PA) line calibration
- **Extra model tools** — Emboss text, variable layer height, measure and split tools, plus support / seam / fuzzy-skin painting
- **Multi-plate 3MF projects** — load multi-plate 3MF files, switch plates, and see all plates in a grid
- **Fill bed and auto-orient** — clone models to fill the plate and orient them automatically
- **Offline by default** — no account, no cloud, no telemetry is required; the Bambu account sign-in is optional and only used by the Remote tab

## Install

Download the latest APK from the [Releases](../../releases) page and sideload it (you may need to allow "install from unknown sources").

Requirements: Android 5.0+, 64-bit ARM device (arm64-v8a).

## Build from source

```bash
git clone https://github.com/CodeMasterCody3D/OrcaSlicer-Mobile.git
cd OrcaSlicer-Mobile
./gradlew assembleDebug
```

- Android SDK 35, NDK `23.1.7779620`
- The native engine (libslic3r + dependencies) builds via CMake on the first build — expect it to take a while
- Prebuilt native dependencies not stored in git (Boost, oneTBB, OCCT, GMP/MPFR) are expected under `app/src/main/jniImports/` and `app/src/main/occt/`
- The output APK lands in `app/build/outputs/apk/debug/`

Note: the Java package path remains `ru.ytkab0bp.slicebeam` for now because native JNI method names are tied to it; the `applicationId` is `com.rlck.orcaslicer`.

## Credits

This project stands on the shoulders of:

- [Slice Beam](https://github.com/utkabobr/SliceBeam) by utkabobr — the Android shell, JNI bridge, and OpenGL preview this project is built on
- [OrcaSlicer](https://github.com/SoftFever/OrcaSlicer) by SoftFever — the slicing engine
- [PrusaSlicer](https://github.com/prusa3d/PrusaSlicer) / Slic3r and [Bambu Studio](https://github.com/bambulab/BambuStudio), which OrcaSlicer is built upon

## Status

Experimental / alpha. Sliced output should always be sanity-checked in the G-code preview before printing. Issues and feedback are welcome.

## License

[AGPL-3.0](LICENSE), same as the projects it derives from. Source availability and attribution must be maintained for distributed APKs.
