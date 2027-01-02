<div align="center">

# Tyranor-Next-WOLF

**Open-Source WOLF RPG Runtime Module for Android & Tyranor Next**

[![CI](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml/badge.svg)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/SIRENA-Core/Tyranor-Next-WOLF)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030)-3DDC84.svg)](android/build.gradle.kts)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-informational.svg)](android/build.gradle.kts)

[简体中文](README.md) · **English** · [日本語](README_JA.md)

</div>

---

`Tyranor-Next-WOLF` is a standalone WOLF RPG runtime module APK for **Tyranor Next** (with an optional launcher-free standalone preview build). The Android host is written in Kotlin + JNI and embeds the platform-independent C++20 core **[wolf-core](https://github.com/SIRENA-Core/wolf-core)** via Git submodule, receiving game directories over Runtime Module Protocol v1 (Intent v1) and running in its own isolated process.

| Item | Details |
| --- | --- |
| Download | [Tyranor-Next-WOLF.apk](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest/download/Tyranor-Next-WOLF.apk) · [All Releases](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases) |
| Requirements | Android 11 (API 30)+, `arm64-v8a` or `x86_64` |
| Launcher | Tyranor Next with Runtime Module Protocol v1 (verified on 1.78) |
| Game Data | Bring your own legally obtained game directory (loose files & supported `Data.wolf` archives) |
| Licenses | [Host AGPL-3.0](LICENSE) · [Core AGPL-3.0](https://github.com/SIRENA-Core/wolf-core) · [Notices](NOTICE.md) |

## Architecture

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
  <img alt="Tyranor-Next-WOLF Architecture" src="docs/assets/architecture-light.svg" width="100%">
</picture>

## Choosing an APK

| Variant | Best For | How to Launch | Where to Get / Build |
| --- | --- | --- | --- |
| **TYN Module** (`release`) | Everyday play via Tyranor Next | No launcher icon; launch from Tyranor Next library | Download from [GitHub Releases](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest) or `python tools/sign_release.py sign` |
| **Standalone** (`standalone`) | Quick testing without Tyranor Next | Tap the launcher icon, pick a game root folder, launch | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) artifacts or `python tools/sign_release.py test` |
| **Debug** (`debug` / `standaloneDebug`) | Compatibility debugging, perf logs & TAS replay | Includes debug tools & logcat frame timings | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) artifacts or local Gradle build |

> The standalone build uses a separate package ID and private save directory, defaults to browsing `Games/WOLF` (with full folder navigation), and can coexist with the TYN module. GitHub Releases automatically publishes the signed TYN module only. See [Build & Release Guide](docs/release.md).

## Installation & Quick Start

1. Install **Tyranor Next** and the module APK, then enable **WOLF RPG** under **Tools → Engine Module Manager** in Tyranor Next.
2. Extract your games onto device storage while keeping their original folder layout (assuming your library scans `Games`):

```text
Games/
├── Sample Game A/
│   └── Data/
│       ├── BasicData/
│       │   └── Game.dat
│       └── MapData/
└── Sample Game B/
    ├── Data.wolf
    └── Game.dat        # Keep only if bundled alongside Data.wolf
```

3. Rescan your library, open a game card, and tap **Launch**. On first launch, grant **All files access** to **WOLF RPG** when prompted and return.
4. Per-game sound effect toggles are available in the game card's **Engine Settings**.

> The tree above shows only the files required for library detection—keep all images, audio, and fonts intact. `Data.wolf` archives are extracted into the module's private cache without modifying original files.

## Controls

| Action | Touch Screen | Hardware Keyboard |
| --- | --- | --- |
| Move / Navigate | Left virtual D-pad (hold & continuous slide) | Arrow keys / WASD |
| Confirm / Inspect | `Z` | `Z` / `Enter` / `Space` |
| Cancel / Menu | `X` | `X` / `Esc` |
| Special Action | `Shift` | `Shift` |

- Landscape layout supports simultaneous directional + action multi-touch as well as Bluetooth / USB gamepads (virtual controls auto-hide on gamepad or keyboard input and fade back on screen tap). Tapping the game viewport sends scaled left-click coordinates (without double-firing confirm when a script is polling mouse clicks or picture hits).
- **In-Game Settings & Virtual Pad**: Tap the top-right sliders icon to pause, toggle **2× Fast-Forward**, and adjust pad opacity (30%–100%), scale (75%–115%), vertical offset, and haptic feedback. Preferences persist automatically.

## Saves & Upgrading

- Save using each game's in-game save menu. `com.tyranor.runtime.wolf` stores experimental `.wcs` saves in its private directory `files/wolf-saves/<folder-hash>/`, isolated from game files. The standalone preview also provides SAF-based `.wcs` ZIP backup/restore and native PC `.sav` slot import/export.
- **Note**: Moving or renaming a game folder changes its path hash and hides existing saves until restored. Uninstalling the module or clearing app data deletes private saves.
- **Upgrading**: Always install updates signed with the same key. Avoid mixing Debug and Release builds on devices holding saves.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/wolfsample.png" alt="WOLF RPG Editor Official Sample" width="100%"/><br/><sub>WOLF RPG Editor Official Sample (3.739)</sub></td>
    <td align="center"><img src="docs/assets/screenshots/madfather.png" alt="Mad Father" width="100%"/><br/><sub>マッドファーザー (Mad Father)</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/mermaid.png" alt="Mermaid Swamp" width="100%"/><br/><sub>人魚沼 (Mermaid Swamp)</sub></td>
    <td align="center"><img src="docs/assets/screenshots/lieat.png" alt="LiEat" width="100%"/><br/><sub>LiEat</sub></td>
  </tr>
</table>

## Compatibility & Verified Titles

Automated regression and Android device/emulator checks cover the **official WOLF RPG Editor 3.739 sample (`WolfSample`)** alongside **50+ diverse WOLF 2.x / 3.x titles** (DX v3–v5 / v8 archives, loose directories, exploration, puzzles, chase sequences, multi-ending routes, and turn-based combat). Visual, audio, and edge-case script fidelity continue to evolve; see [Android Validation Notes](docs/android-validation.md).

<details>
<summary><b>Click to expand verified titles (original names only)</b></summary>

| Group | Verified Original Titles |
| --- | --- |
| **Official Sample** | `WOLF RPG Editor Official Sample (3.739)` |
| **Uri Series** | `人魚沼 (Mermaid Swamp)` · `Paranoiac` · `The Crooked Man` · `The Sand Man` · `The Boogie Man` · `The Hanged Man` |
| **△○□× (Miwashiba)** | `LiEat` · `LiEat II` · `LiEat III` · `Alice Mare` · `1bitHeart` |
| **Classic Adventure / Horror** | `マッドファーザー (Mad Father)` · `MISAO` (Original / Remake) · `明美譚 (Akemi-tan)` · `親鳥の子` · `人体ソザイ` · `真夜中の人形使い` · `赤ずきんの狼` · `かみさまの心臓` · `死ンデル嬢と魔法使い` · `孤島の人魚` · `桜色ものがたり` · `女子高生と時々幽霊ちゃん` · `幻夢の女王` · `止まない雨は` · `少女と魔女` |
| **Additional Verified Titles** | `片道勇者 (One Way Heroics)` · `イキシテル` · `あだしのやしき` · `リフジン` · `追憶病院` · `ドブネズミアクターズ` · `しあわせな黒猫` · `幽霊と青年` · `じゃみじゃみ` · `かんがえるのやめよ` · `覚醒少年` · `罰` · `秘密` · `『』` · `Hash Beat Step` · `AMANI` · `Entity` · `SecreTalk` · `Natural+Complex` · `ChocolatE` |

</details>

> This repository contains **zero copyrighted game data, fonts, or commercial assets**. Always use your own legally obtained game directories.

## Developer Build Guide

### Prerequisites

- **Git**, **JDK 21** (or compatible)
- **Android SDK 36**, **Build Tools 36.0.0**, **NDK 28.0.13004108**, **CMake 3.22.1**
- Set `JAVA_HOME` and `ANDROID_HOME` (or set `sdk.dir` in `android/local.properties`). First build requires internet access for Gradle plugins, LZ4, and `nlohmann/json`.

### Clone & Build

```sh
git clone --recurse-submodules https://github.com/SIRENA-Core/Tyranor-Next-WOLF.git
cd Tyranor-Next-WOLF
./gradlew assembleRelease lintRelease
```

Windows PowerShell (note: `Tyranor-Next-WOLF-source.tar.gz` on Releases already bundles `wolf-core` source):

```powershell
git submodule update --init --recursive
.\gradlew.bat assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
```

### Local Signing & Core Override

- **Local signing**: Run `python tools/sign_release.py init` once to create a local keystore, then `python tools/sign_release.py sign` to produce `build/release/Tyranor-Next-WOLF.apk` (or `python tools/sign_release.py test` for standalone).
- **Local `wolf-core` override**: Point Gradle to a separate local checkout without touching the submodule commit:

```powershell
.\gradlew.bat "-PwolfCoreSourceDir=D:\src\wolf-core" assembleDebug lintDebug
```

### Debug & Automated Replay

For development testing only. The example below uses the **official WOLF RPG Editor 3.739 sample (`WolfSample`)**. The replay runner stops the module process before launching, so never run it against unsaved gameplay:

```powershell
.\gradlew.bat assembleDebug lintDebug
adb devices
adb -s <device-serial> install -r android/build/outputs/apk/debug/Tyranor-Next-WOLF-debug.apk
python tools/replay.py --serial <device-serial> --folder /sdcard/Games/WolfSample tests/tas/sample-fixed.tas tests/tas/sample-battle.tas
```

## Documentation & Contributing

- [Debug Features](docs/debug.md) · [Build & Release](docs/release.md) · [Android Validation](docs/android-validation.md) · [TAS Replay Guide](tests/tas/README.md)
- Compatibility reports and pull requests are welcome—see [CONTRIBUTING.md](CONTRIBUTING.md) and [CHANGELOG.md](CHANGELOG.md).
