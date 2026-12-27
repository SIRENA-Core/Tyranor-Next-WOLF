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

## 操作和调试窗口

横屏左侧方向键可点按、长按或滑动换向，右侧 Z 确认、X 取消或开菜单、Shift 触发游戏定义的特殊操作。移动时可以用另一根手指点按操作键。键盘支持方向键或 WASD、Z / Enter / 空格、X / Esc 和 Shift。宿主合并虚拟按键和键盘的按住状态。

在游戏画面内触摸可模拟鼠标左键，坐标按游戏原始分辨率换算。第一个触点控制指针，其他手指仍可操作虚拟按键。脚本正在查询左键或图片命中时，点击画面不会额外发送 Z。离开画面或取消触摸会释放指针。

普通显示读取系统数据库表 10 的选项窗口、选中光标和等待提示。按游戏设置纵向分帧，窗口与光标按九宫格拉伸。对白按事件给出的文字位置、字号和居中方式绘制，等待提示跟随实时偏移。选项坐标在打开时确定。画面外的选项保留脚本位置，由游戏自己的图片显示菜单。缺少布局时窗口仍为近似绘制。文字图片、对白和选项支持 `\i[n]` 行内图标和 `\font[n]` 字体切换；宿主会从游戏目录或缓存 `Data` 目录加载 `ttf`/`ttc` 并按字体名表匹配 Game.dat 的主字体与子字体，未匹配槽位回退系统字体。调试 APK 可点右上角「F8 调试框」或按 F8，在同一句对白或同组选项切换旧版面板。调试面板显示文本中的图标控制符，也能查看画面外的标准选项。游戏用图片绘制的界面始终按原图层显示。切换不发送游戏按键，不开启任务调试。

存档槽显示的游玩时间来自 `Sys29`（秒）与 `Sys30`（毫秒余数）；核心按逻辑时钟维护 `Sys28`–`Sys30` 和本地日期时间 `Sys77`–`Sys82`，保存时写入槽数据，读档后从保存值继续累计。

## 自动回归

丝绮拉汉化版《LiEat》《LiEat 2》《小红帽之狼》《Alice Mare》《神大人的心脏》的[分支脚本与接续顺序](tests/tas/README.md#丝绮拉汉化版分支回放)使用游戏自身事件和菜单。不同结局单独从标题运行。《LiEat 2》覆盖食梦龙战胜利后返回标题的路线，《Alice Mare》覆盖 ED7，《神大人的心脏》覆盖真结局。各路线的设备记录见[设备验证](docs/android-validation.md)。

调试 APK 支持 F6 切换倍速，正常速度下按 F7 自动推进当前剧情。MuMu [回放运行器与脚本](tests/tas/README.md) 支持固定帧输入、断言、录制与即时存读。回放全程静音，默认使用内存槽。首行 `persist` 启用独立的按游戏隔离的测试存档，可跨进程读回，禁止使用即时快照。可加 `--profile 2` 等编号，为同一游戏的不同分支隔离测试槽和系统存档。普通游玩存档路径不变。

## 当前范围

早期 MuMu 记录包括 TYN 1.78 启动和任务调试。招募、购买、道具与地牢等调试路线不计入正常剧情验收。最近一次回归使用 LaunchActivity 直启，关闭任务调试。

wolf-core 已经能在桌面侧只读识别并读取 WOLF RPG 2.00-2.10 的 DX 封包；Android 宿主现在会把 `Data.wolf` 只读解包到应用私有缓存，并复用同一套散装目录运行。Android 端的 CP932 文件名和 GBK 文本通过 Java 标准字符集解码。已通过 MuMu 直启验证旧版封包标题、雾层与选择项颜色，以及官方样例进入地图。已接入 Ogg 标题音乐，按事件等待帧触发，独立管理 BGM、BGS 的播放速率和暂停恢复。标题等待期间由核心执行部分并行公共事件，初始选择与位置来自脚本。日志中 deferred 与 parallel 分别报告自动事件和并行事件的缺口。标题公共事件可继续显示警示图和片头，支持延迟图层、淡入淡出、按键等待、背景音乐淡出和长音效流。画面缓冲按 Game.dat 分辨率创建，已测 320×240 和 640×480。普通启动的标题分支、切图与退出由 wolf-core 解释。已在 MuMu 直启 3.739 样例，确认五句对白后移动。2.10 封包已测五槽读档窗口、片头、研究室、儿童房移动、调查人偶及回忆地图往返。支持脚本指定的对白坐标、头像、部分九宫格窗口、文字图片描边、独立角色路线和背景音乐淡入。地图缩放与窗口分开绘制。自定义循环点、完整路线和原版对话框尚未完成。

模块在私有 files/wolf-saves 下按游戏目录隔离实验性 .wcs 存档。任务调试使用内存槽。MuMu 静音直启回放通过游戏内菜单写入并跨进程读取独立测试存档，已沿《狂父》剧情验证地图 35 事件 4 的两条路线。直接离开到地图 48 的 BAD END，读完日记并救援玛丽亚后经地图 76 到达地图 80 片尾。两条路线均返回标题，重启后 GALLERY 仍未解锁。普通游玩的手动存读仍待单独验收，尚不能与原版 .sav 互读。其他结局、解锁内容、原版画面和声音对照及 ARM64 真机验收仍待完成。详见[设备验证记录](docs/android-validation.md)和[回放命令](tests/tas/README.md)。

## 文本输入与编码

手动输入框使用中、英、日标题和系统确认、取消按钮。连续弹出输入框时，每个对话框只提交一次，避免旧弹窗的关闭回调把内容再交给下一次输入。

标题/地图事件指令 `122` 的键盘字符串输入会由核心暂停并输出 `textInput` 最大长度；`GameView` 在 UI 线程弹出单行输入对话框，确认或取消后通过 JNI `submitText` 提交文本并恢复脚本。游戏文本解码通过 `TextCodec.decodeAuto` 在 GBK 与 CP932/Shift_JIS 之间按字节形态、假名与异常字符特征自动选择；资源名仍使用 CP932 路径解码。

## 2026-12-21 构建检查

已在 Windows 使用 JDK 17（`E:\Android\Android Studio\jbr`）与 Android SDK 执行：

```powershell
.\android\gradlew.bat -p android assembleDebug lintDebug --no-daemon
```

`assembleDebug` 与 `lintDebug` 通过；本次未在 MuMu 或真机上重新安装该构建。详细验证边界见 [docs/android-validation.md](docs/android-validation.md)。
