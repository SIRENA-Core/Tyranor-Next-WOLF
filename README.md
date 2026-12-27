<div align="center">

# Tyranor-Next-WOLF

**面向 Android 与 Tyranor Next 的开源 WOLF RPG 运行时模块**

[![CI](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml/badge.svg)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/SIRENA-Core/Tyranor-Next-WOLF)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0--or--later-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030)-3DDC84.svg)](android/build.gradle.kts)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-informational.svg)](android/build.gradle.kts)

**简体中文** · [English](README_EN.md) · [日本語](README_JA.md)

</div>

---

`Tyranor-Next-WOLF` 是面向 **Tyranor Next** 的独立 WOLF RPG 运行时模块 APK（亦提供可脱离启动器直启的独立试用版）。宿主层基于 Kotlin 与 JNI，底层通过 Git 子模块嵌入独立的 C++20 核心 **[wolf-core](https://github.com/SIRENA-Core/wolf-core)**，通过运行时模块协议 v1（Intent v1）接收游戏目录并在独立进程中运行。

| 项目 | 说明 |
| --- | --- |
| 最新下载 | [Tyranor-Next-WOLF.apk](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest/download/Tyranor-Next-WOLF.apk) · [所有发布版本](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases) |
| 系统要求 | Android 11（API 30）及以上，`arm64-v8a` 或 `x86_64` |
| 宿主协议 | 支持运行时模块协议 v1 的 Tyranor Next（已在 1.78 验证启动） |
| 游戏数据 | 需自备合法持有的完整游戏目录，支持散装数据及部分 `Data.wolf` 封包 |
| 开源许可 | [宿主 GPL-3.0-or-later](LICENSE) · [核心 Apache-2.0](https://github.com/SIRENA-Core/wolf-core) · [第三方声明](NOTICE.md) |

## 架构概览

```mermaid
flowchart TB
    subgraph Entry["启动入口 (Launchers)"]
        direction LR
        TYN["Tyranor Next 主应用\n扫描清单 · Intent v1 交棒"]
        Standalone["独立试用版 (Standalone)\n内置目录浏览 · 独立包名与存档"]
    end

    subgraph Host["Tyranor-Next-WOLF (Kotlin + JNI · GPL-3.0-or-later)"]
        direction LR
        UI["GameView & 渲染\n60 Hz 帧步进 · Canvas/Bitmap\n可调虚拟十字键 · 触控映射"]
        Audio["音频与编码\nSoundPool 短音效 · MediaPlayer BGM\n字体匹配 · UTF-8 / Shift-JIS / GBK"]
        JNI["native/android.cpp\nLUT 像素混合 · 纹理缓存\nJNI 桥接与性能日志"]
    end

    subgraph Core["wolf-core 子模块 (C++20 · Apache-2.0)"]
        direction LR
        VM["事件虚拟机 & 60 Hz 时钟\n地图/公共/并行事件 · 碰撞寻路"]
        Data["封包与隔离存档\nData.wolf 解包缓存\n私有 .wcs 存档槽位"]
    end

    TYN -->|"com.tyranor.runtime.action.LAUNCH"| Host
    Standalone --> Host
    UI --> JNI
    Audio --> JNI
    JNI --> Core
```

## 选择安装包

| 安装包形态 | 适用场景 | 打开方式 | 获取 / 构建方式 |
| --- | --- | --- | --- |
| **TYN 正式模块** (`release`) | 日常配合 Tyranor Next 游玩 | 无桌面图标；在 Tyranor Next 游戏库中启动 | [GitHub Releases](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest) 直接下载，或本地 `python tools/sign_release.py sign` |
| **独立试用版** (`standalone`) | 无需安装 Tyranor Next 快速体验 | 点击桌面「WOLF RPG 试用版」，选目录后启动 | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) 工件下载，或本地 `python tools/sign_release.py test` |
| **开发调试版** (`debug` / `standaloneDebug`) | 开发者排查兼容性、日志与 TAS 回放 | 含调试能力与 logcat 耗时诊断 | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) 工件下载，或本地 Gradle 构建 |

> 独立试用版使用独立包名与私有存档目录，优先浏览内部存储的 `Games/WOLF`（也可进入其他目录），可与 TYN 正式模块共存。Release 页面仅自动发布已签名的 TYN 正式模块。详见 [构建与发布说明](docs/release.md)。

## 安装与启动

1. 安装 **Tyranor Next** 与本模块 APK，并在 Tyranor Next 的「工具 → 引擎模块管理」中启用 **WOLF RPG**。
2. 将游戏完整解压到设备存储，保留原有目录结构（以下示例将游戏库扫描路径设为 `Games`）：

```text
Games/
├── 示例游戏 A/
│   └── Data/
│       ├── BasicData/
│       │   └── Game.dat
│       └── MapData/
└── 示例游戏 B/
    ├── Data.wolf
    └── Game.dat        # 仅当原游戏另附时保留
```

3. 扫描完成后点击游戏卡片 →「启动游戏」。首次启动按系统提示为 **WOLF RPG** 授予「所有文件访问权限」后返回即可。
4. 游戏卡片的「引擎设置」可按单游戏切换事件音效开关。

> 目录树仅展示扫描识别所需的关键文件，请务必保留原游戏的图片、音乐与字体。`Data.wolf` 封包会自动解压到模块私有缓存，不修改原目录。若未能识别，请检查模块是否启用以及扫描目录层级。

## 操作说明

| 动作 | 触屏操作 | 外接键盘 |
| --- | --- | --- |
| 移动 / 选择 | 左侧虚拟十字键（支持长按与连续滑动换向） | 方向键 / WASD |
| 确认 / 调查 | `Z` 键 | `Z` / `Enter` / `Space` |
| 取消 / 菜单 | `X` 键 | `X` / `Esc` |
| 特殊动作 | `Shift` 键 | `Shift` |

- 横屏游玩时支持方向键与功能键多指同时操作；直接点击游戏画面会按游戏分辨率换算为鼠标左键事件（当游戏正在监听点击或图片命中时不会重复触发确认键）。
- **自定义虚拟按键**：点击右上角滑杆图标暂停游戏，可调整按键缩放（75%–115%）、上下位置与触感反馈；设置会自动按应用保存。

## 存档与更新

- 请通过游戏自带的存档菜单保存进度。模块 `com.tyranor.runtime.wolf` 会将实验性 `.wcs` 存档隔离写入私有目录 `files/wolf-saves/<游戏目录哈希>/`，与游戏目录解耦；完整兼容原版 `.sav` 进度互读仍在推进中。
- **注意**：移动或重命名游戏文件夹可能导致旧存档无法匹配，恢复原路径即可重新识别。卸载模块或清除应用数据会丢失私有存档。
- **覆盖升级**：请始终使用同一签名的 APK 覆盖安装，避免在留有存档的设备上混装 Debug 与 Release 包。

## 兼容现状

自动化回归与真机/模拟器测试已覆盖 **WOLF RPG Editor 官方 3.739 散装样例**，以及 20 余款不同年代与结构的 WOLF 2.x / 3.x 作品（涵盖 DX v3–v5 封包、3.x 散装与封包、探索解谜、追逐躲避、多结局分支与回合战斗等典型流程）。不同版本的数据格式、特殊脚本演出与音频还原仍在持续完善中，详见 [设备验证记录](docs/android-validation.md)。

> 本仓库**不包含任何受版权保护的游戏数据、字体或商业素材**，请使用您合法持有的游戏目录进行游玩与测试。

## 开发者构建指南

### 环境准备

- **Git**、**JDK 21**（或兼容版本）
- **Android SDK 36**、**Build Tools 36.0.0**、**NDK 28.0.13004108**、**CMake 3.22.1**
- 配置 `JAVA_HOME` 与 `ANDROID_HOME`（或在 `android/local.properties` 指定 `sdk.dir`）。首次构建需联网拉取 Gradle 依赖、LZ4 与 `nlohmann/json`。

### 克隆与编译

```sh
git clone --recurse-submodules https://github.com/SIRENA-Core/Tyranor-Next-WOLF.git
cd Tyranor-Next-WOLF
./gradlew assembleRelease lintRelease
```

Windows PowerShell 示例（若通过源码包 `Tyranor-Next-WOLF-source.tar.gz` 构建，其中已内置子模块源码，解压后直接编译即可）：

```powershell
git submodule update --init --recursive
.\gradlew.bat assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
```

### 本地签名与核心联调

- **本地签名**：首次使用执行 `python tools/sign_release.py init` 生成本地密钥，随后执行 `python tools/sign_release.py sign` 产出已签名的 `build/release/Tyranor-Next-WOLF.apk`（试用版使用 `python tools/sign_release.py test`）。
- **联调本地 `wolf-core`**：无需改动子模块指针，直接通过属性覆盖核心源码路径：

```powershell
.\gradlew.bat "-PwolfCoreSourceDir=D:\src\wolf-core" assembleDebug lintDebug
```

### Debug 与自动化回放

仅供开发验证使用。以下示例基于 **WOLF RPG Editor 官方 3.739 样例（`WolfSample`）**，运行前请确保设备已授权存储权限（回放器会重启模块进程，请勿在存有重要进度的环境中运行）：

```powershell
.\gradlew.bat assembleDebug lintDebug
adb devices
adb -s <设备序列号> install -r android/build/outputs/apk/debug/Tyranor-Next-WOLF-debug.apk
python tools/replay.py --serial <设备序列号> --folder /sdcard/Games/WolfSample tests/tas/sample-fixed.tas tests/tas/sample-battle.tas
```

## 文档与贡献

- [调试功能说明](docs/debug.md) · [构建与发布流程](docs/release.md) · [设备验证记录](docs/android-validation.md) · [TAS 回放说明](tests/tas/README.md)
- 欢迎通过 Issue 反馈兼容性问题或提交 PR，详见 [贡献指南](CONTRIBUTING.md) 与 [更新记录](CHANGELOG.md)。
