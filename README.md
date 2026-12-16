# WOLF RPG Android Runtime

WOLF RPG 的 Android 运行时宿主。它通过独立的模块协议接收游戏目录，当前可以由 Tyranor Next 1.78 发现、扫描和启动。

引擎核心位于同级的 wolf-core 仓库。这个仓库只包含 Android Activity、JNI、输入、音频、权限和 TYN 启动协议。

2.10 儿童房的[固定输入回放](tests/tas/room-fixed.tas)覆盖人偶、照片、兔子、书架、宝石、自动剧情及床边对白。宿主支持无声像偏移的音效淡入及全屏闪烁。回放静音，需另行验收声音。

接上[走廊回放](tests/tas/hall-fixed.tas)可验证梦境、走廊镜头移动、返回儿童房和乌鸦存档点。回放在游戏自己的菜单里选第二槽，检查保存次数并重新打开菜单。该会话只使用内存槽。运行命令见[回放说明](tests/tas/README.md)。

[西边走廊回放](tests/tas/west.tas)从乌鸦菜单继续，经门厅和二层西边走廊进入服装屋。调试回放支持用 `erased` 核对本图被临时消除的事件。独立的 [LiEat 英文 1.06 回放](tests/tas/lieat-fixed.tas)覆盖标题选择、序章对白和首次移动。

[Game Over 回放](tests/tas/return-title.tas)也从乌鸦菜单继续。它先检查直接继续时载入自动存档，再从同一个选择点返回标题，读回第二槽后移动。指令 174 会重跑游戏的标题事件，清除旧场景、音轨和调试快照，保留游戏存档。该回放验证的是进程内的读写。

官方样例 3.739 的[战斗回放](tests/tas/sample-battle.tas)接续 sample-fixed，从地图 1 进入地图 2，检查遇敌、菜单图层、战后金钱和继续移动。调试指令 `gold` 可断言标准数据库中的金钱值。Android 在游戏分辨率下生成文字图片，和其他图片按编号合成。行内样式和字形仍需原版对照。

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

## 自动回归

调试 APK 支持 F6 切换倍速，正常速度下按 F7 自动推进当前剧情。MuMu [回放运行器与脚本](tests/tas/README.md) 支持按逻辑帧输入、状态断言、录制固定帧文件和同一进程的即时存读。脚本会话全程静音，使用内存存档。普通启动保留原先的存档路径。

## 当前范围

早期 MuMu 记录包括 TYN 1.78 启动和任务调试。招募、购买、道具与地牢等调试路线不计入正常剧情验收。最近一次回归使用 LaunchActivity 直启，关闭任务调试。

wolf-core 已经能在桌面侧只读识别并读取 WOLF RPG 2.00-2.10 的 DX 封包；Android 宿主现在会把 `Data.wolf` 只读解包到应用私有缓存，并复用同一套散装目录运行。Android 端的 CP932 文件名和 GBK 文本通过 Java 标准字符集解码。已通过 MuMu 直启验证旧版封包标题、雾层与选择项颜色，以及官方样例进入地图。已接入 Ogg 标题音乐，按事件等待帧触发，独立管理 BGM、BGS 的播放速率和暂停恢复。标题等待期间由核心执行部分并行公共事件，初始选择与位置来自脚本。日志中 deferred 与 parallel 分别报告自动事件和并行事件的缺口。标题公共事件可继续显示警示图和片头，支持延迟图层、淡入淡出、按键等待、背景音乐淡出和长音效流。画面缓冲按 Game.dat 分辨率创建，已测 320×240 和 640×480。普通启动的标题分支、切图与退出由 wolf-core 解释。已在 MuMu 直启 3.739 样例，确认五句对白后移动。2.10 封包已测五槽读档窗口、片头、研究室、儿童房移动、调查人偶及回忆地图往返。支持脚本指定的对白坐标、头像、部分九宫格窗口、文字图片描边、独立角色路线和背景音乐淡入。地图缩放与窗口分开绘制。自定义循环点、完整路线和原版对话框尚未完成。

模块在私有 files/wolf-saves 下按游戏目录隔离实验性 .wcs 存档。任务调试使用内存槽。已确认自动存档文件写入，未验证游戏内手动保存后重启续玩，不能与原版 .sav 互读。菜单字体、字幕颜色、皮肤、光标和雾效时序尚未与原版逐帧对齐。战斗、存档、完整剧情和 ARM64 真机验收仍待完成。设备验证记录见 docs/android-validation.md。
