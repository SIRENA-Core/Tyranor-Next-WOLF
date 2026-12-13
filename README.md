# WOLF RPG Android Runtime

WOLF RPG 的 Android 运行时宿主。它通过独立的模块协议接收游戏目录，当前可以由 Tyranor Next 1.78 发现、扫描和启动。

引擎核心位于同级的 wolf-core 仓库。这个仓库只包含 Android Activity、JNI、输入、音频、权限和 TYN 启动协议。

## 构建

默认目录布局如下：

```text
E:\game\rpgmaker\
├── wolf-core/
└── wolf-runtime-android/
```

在运行时仓库根目录执行：

```powershell
.\android\gradlew.bat -p android assembleDebug lintDebug
```

如果核心仓库位于其他位置，可以传入路径：

```powershell
.\android\gradlew.bat -p android
  -PwolfCoreSourceDir='D:\src\wolf-core' `
  assembleDebug lintDebug
```

生成的调试 APK 位于：

```text
android/build/outputs/apk/debug/wolf-runtime-android-debug.apk
```

## TYN 启动方式

在 TYN 的「工具 → 引擎模块管理」中启用 WOLF RPG，再扫描包含以下目录标记的游戏目录：

```text
游戏目录/
└── Data/
    ├── BasicData/
    └── MapData/
```

宿主接收 TYN 的游戏目录、协议版本和运行时设置，然后通过 JNI 创建 wolf-core 会话。Android 端不复制游戏素材，也不修改游戏目录。

## 当前范围

已经在 MuMu 的 TYN 1.78 中验证 WOLF RPG Editor 3.739 官方样例的启动、地图移动、对白、选项、队友招募、购买、道具、开箱和地牢往返。

wolf-core 已经能在桌面侧只读识别并读取 WOLF RPG 2.00-2.10 的 DX 封包；Android 宿主现在会把 `Data.wolf` 只读解包到应用私有缓存，并复用同一套散装目录运行。Android 端的 CP932 文件名和 GBK 文本通过 Java 标准字符集解码。战斗、存档、封包 Android 实机验证和 ARM64 真机验收仍待完成。设备验证记录见 docs/android-validation.md。
