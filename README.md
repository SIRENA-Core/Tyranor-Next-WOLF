# Tyranor-Next-WOLF

在 Tyranor Next 的游戏库中启动 WOLF RPG 游戏。模块使用独立的 C++20 [wolf-core](wolf-core) 核心，通过 Intent v1 接收游戏目录。安装后没有桌面图标。

| 项目 | 说明 |
| --- | --- |
| 版本 | 0.1.0（开发中） · [更新记录](CHANGELOG.md) |
| 下载 | [Tyranor-Next-WOLF.apk](../../releases/latest/download/Tyranor-Next-WOLF.apk) · [发布页](../../releases/latest)（首次发布后可用） |
| 系统 | Android 11（API 30）及以上，64 位 ARM 或 x86 |
| 启动器 | 支持运行时模块协议 v1 的 Tyranor Next，已在 1.78 验证过启动 |
| 数据 | 自备完整的游戏目录，支持部分散装数据及 `Data.wolf` 封包 |
| 许可 | [宿主 GPL-3.0-or-later](LICENSE) · [核心 Apache-2.0](wolf-core) · [第三方声明](NOTICE.md) |

## 选择安装包

| 用途 | 如何打开 | 本地构建命令 |
| --- | --- | --- |
| TYN 正式模块 | 在 Tyranor Next 的游戏库中启动，无桌面入口 | 首次创建密钥后执行 `python tools/sign_release.py sign` |
| 独立试用版 | 点击桌面的「WOLF RPG 试用版」，授权后选择游戏根目录，点「启动游戏」 | `python tools/sign_release.py test` |

独立试用版无需 TYN，优先浏览内部存储的 `Games/WOLF`，也可以进入其他文件夹。它使用单独的包名和私有存档，可以与模块共存。两者都不含游戏或调试回放功能。发布页只自动分发 TYN 正式模块。详见[本地签名与试用版分发](docs/release.md)。

## 安装与启动

1. 安装 Tyranor Next 和本模块的 APK。在 Tyranor Next 的「引擎模块管理」中启用 **WOLF RPG**。1.78 版的入口在「工具」中。
2. 将游戏解压到设备上，保留原目录结构。下例在游戏库中扫描 `Games`，每个游戏单独放一个文件夹。
3. 扫描后打开游戏卡片，选择「启动游戏」。首次启动时按系统提示为 **WOLF RPG** 允许「所有文件访问权限」，然后返回。游戏卡片的「引擎设置」可切换事件音效。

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

目录树只列出识别所需的关键文件。请保留其他图片、音乐和字体。封包会展开到模块的私有缓存。若游戏未出现，先检查模块是否启用，再确认扫描目录层级并重新扫描。识别成功的游戏仍可能使用尚未支持的封包或指令。

## 操作

| 动作 | 屏幕 | 键盘 |
| --- | --- | --- |
| 移动、选择 | 左侧方向键，支持长按、滑动换向 | 方向键或 WASD |
| 确认、调查 | Z | Z、Enter 或空格 |
| 取消、打开菜单 | X | X 或 Esc |
| 游戏定义的特殊操作 | Shift | Shift |

横屏时可同时按方向键和操作键。触摸游戏画面会模拟鼠标左键，坐标按游戏分辨率换算。第一个触点控制指针，其他手指仍可操作虚拟按键。游戏正在检测点击或图片命中时，不会额外发送确认键。

### 调整虚拟按键

点右上角的滑杆图标暂停游戏，可以调节按键大小（75% 到 115%）、整体位置和触感。位置滑杆向右移动时，按键向下移。关闭面板后继续游戏，当前应用会记住设置。触感受设备和系统设置影响。

方向键可以从中心起滑，滑回中心停下，斜向滑动时会保持原方向直到明确转向。Z、X 和 Shift 的触控范围略大于键面。游戏保持原始比例，在两侧留出按键空间。调大按键时，较窄屏幕上的游戏画面会相应缩小。

## 存档与更新

使用游戏自己的存档菜单。模块 `com.tyranor.runtime.wolf` 将实验性 `.wcs` 存档写入私有目录 `files/wolf-saves/<游戏目录哈希>/`，与游戏文件分开保存。暂不支持与原版 `.sav` 完整互读。

**移动或重命名游戏目录可能让旧存档不再显示。** 请先恢复原路径查找。卸载模块或清除应用数据可能丢失进度。更新时请使用同一签名的 APK 覆盖安装，避免在有存档的设备上混装 Debug 和 Release。

## 兼容情况

历史回归覆盖官方 3.739 散装样例、2.10 封包和多款汉化游戏，含《狂父》21 宝石真结局与 GALLERY、《人鱼沼》真结局等指定路线。部分记录来自 MuMu x86_64 的静音直启回放。画面、声音、存档恢复和不同版本的数据仍有差异，ARM64 真机待验证。详见[设备验证记录](docs/android-validation.md)。

## 构建

准备 Git、JDK 21 或兼容版本、Android SDK 36、Build Tools 36.0.0、NDK 28.0.13004108、CMake 3.22.1。设置 `JAVA_HOME` 和 `ANDROID_HOME`，或在 `android/local.properties` 指定 `sdk.dir`。首次构建需要联网获取 Gradle、插件、LZ4 和 nlohmann/json。

将 `OWNER` 替换为两个仓库所在的 GitHub 用户或组织。

```sh
git clone --recurse-submodules https://github.com/OWNER/Tyranor-Next-WOLF.git
cd Tyranor-Next-WOLF
./gradlew assembleRelease lintRelease
```

Windows PowerShell 在仓库根目录运行以下命令。普通克隆或更新宿主后，先同步锁定的核心提交。发布页附带的 `Tyranor-Next-WOLF-source.tar.gz` 已含核心源码，解压即可构建。

```powershell
git submodule update --init --recursive
.\gradlew.bat assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
```

直接运行 `assembleRelease` 生成未签名 APK。首次发布在本机执行 `python tools/sign_release.py init` 创建专用密钥，已有发布密钥请直接复用。之后运行 `python tools/sign_release.py sign` 生成已签名的 `build/release/Tyranor-Next-WOLF.apk`。[标签发布流程](docs/release.md)使用固定密钥签名并上传 `Tyranor-Next-WOLF.apk`。Release 不提供样例任务调试、调试窗口、倍速或 TAS 回放。

如需联调独立的核心工作区，可以临时覆盖源码位置，不改变子模块指针。

```powershell
.\gradlew.bat "-PwolfCoreSourceDir=D:\src\wolf-core" assembleDebug lintDebug
```

## Debug 与回放

仅供开发测试。运行前确认 MuMu 序列号，在隔离环境安装 Debug 包并授予目录访问权限。下面的脚本需要官方 3.739 样例。运行器会停止当前模块进程，未保存的进度会丢失。

```powershell
.\gradlew.bat assembleDebug lintDebug
adb devices
adb -s 127.0.0.1:16384 install -r android/build/outputs/apk/debug/Tyranor-Next-WOLF-debug.apk
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/WolfSample tests/tas/sample-fixed.tas tests/tas/sample-battle.tas
```

[调试功能](docs/debug.md) · [回放脚本与断言](tests/tas/README.md) · [构建与发布](docs/release.md)
