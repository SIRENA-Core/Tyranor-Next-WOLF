# Tyranor-Next-WOLF

独立的 WOLF RPG 运行时原型，已在 MuMu 的 Tyranor Next 1.78 游戏库中启动 [WOLF RPG Editor 3.739 官方样例](https://github.com/smokingwolf/tool_wolf_rpg_editor/releases/tag/v3.739)。Android 和 Windows 共用 C++20 地图、移动、渲染布局与事件核心，运行时无需 Python。目前只验证了该散装样例的部分流程。暂不支持《狂父》2.01 的 `Data.wolf`、战斗、存档或读档。

## 在 TYN 启动

Android 工程位于 `android/`，使用 Gradle 9.5.1、AGP 9.3.3、SDK 36、NDK 28.0.13004108 和 CMake 3.22.1。需安装 Android Studio 的 JBR 或兼容 JDK，配置 `JAVA_HOME`、`ANDROID_HOME`。在仓库根目录运行以下 PowerShell 命令。首次构建需要联网。

```powershell
.\android\gradlew.bat -p android assembleDebug lintDebug
```

1. 安装 `android/build/outputs/apk/debug/Tyranor-Next-WOLF-debug.apk`。模块最低 Android 11，包含 x86_64、arm64-v8a。它没有桌面启动图标。
2. 把可信样例放入共享存储的游戏库子目录，如 `/sdcard/TynCheck178/WolfSample/Data/`。在 TYN 选择父目录 `/sdcard/TynCheck178` 为扫描根。TYN 和 WOLF 模块各自需要所有文件访问权限。该权限范围很大，建议只在测试设备授权。模块仅在内存中修改进度。
3. 在 TYN「工具 → 引擎模块管理」启用 WOLF RPG，回「游戏」点重新扫描。扫描标记要求同时存在 `Data/BasicData` 和 `Data/MapData`，只能判断目录结构。匹配后游戏卡显示 Plugin。
4. 点 WolfSample → 启动游戏。点第一项或 Z 开始。左侧方向键移动，按住连走。Z 确认和交谈，点选项可直接选择。X 结束交谈、退回标题，再按一次 X 返回 TYN。Android 系统返回键直接离开模块。

游戏抽屉的「引擎设置」可开关事件音效和官方样例任务调试。修改后点右上角保存，下一次启动生效。详见[设备验收与复测](docs/android-validation.md)。

## 预览官方样例

准备 [WOLF RPG Editor 3.739 完整版](https://github.com/smokingwolf/tool_wolf_rpg_editor/releases/tag/v3.739) 的散装样例。Windows x64 构建需要 Visual Studio 的桌面 C++ 工作负载和 CMake 3.24 以上（需支持所用 VS 版本）。在仓库根目录执行以下 PowerShell 命令，将路径换成含 `Data` 的游戏根目录。已有编译产物时可跳过第一行。

```powershell
.\build.ps1
$env:WOLF_SAMPLE = 'D:\Games\WOLF_RPG_Editor3'
.\build\Release\wolf-preview.exe "$env:WOLF_SAMPLE"
```

选择标题菜单第一项，用 Enter、空格或 Z 推进 5 段开场对白，最后一次确认进入地图。

| 操作 | 按键 |
| --- | --- |
| 行走 | 方向键或 WASD，长按连续移动 |
| 交谈、推进对白、确认选项 | 面向事件按 Enter、空格或 Z |
| 选择分支 | ↑ ↓ 或鼠标点击 |
| 切换跟随视图和全图 | Tab 或右侧按钮 |
| 查看格子坐标和事件名称 | 鼠标悬停在地图上 |
| 调试定位到可站立的格子 | Ctrl + 鼠标左键，跳过沿途碰撞和触发事件 |
| 结束交谈、从地图返回标题 | Esc 或 X |

**试走路线** 从 A 图出生点 (15, 21) 沿路向上，进入 B 图后松开按键。再向下走两格可回到 A 图。想测试交谈，可以从出生点向右走五格、向上走两格，面向 NPC 按 Z 查看三段对白。

**动态选项** 从出生点向上走五格，再一直向右到海盗面前，按 Z 交谈。第一项文本来自事件中的条件分支和字符串变量。选第二项可以结束对话。第一项调用的点击移动系统尚未支持。

**立体声音效** 从出生点向右五格、向上两格、再向右三格到 (23, 19)，按上面朝鹦鹉，按 Z 交谈，确认选项并推进对白。文字标记随声音左右往返，约 6.4 秒后自动进入下一句。播放中按 Z 不会跳帧，Esc 可中止。没有音频设备时静音运行。

**特效演示** 从出生点向右走四格，再向下走到 (19, 22)，面向下按 Z。五项依次为角色闪光、角色抖动、地图放大、恢复原倍率、画面震动。地图放大后可再次交谈选择第四项。缩放与震动只作用于地图视口，切图恢复默认。参照[官方效果说明](https://silversecond.com/WolfRPGEditor/Help/04ev_effect.html)实现样例用到的参数组合，亮度、节奏和位移为近似。

**多页选项** 从出生点向下两格、向左四格，再向上走到 (11, 21)，从高台南侧楼梯接近 NPC。交谈后可用鼠标点击右侧的上一页和下一页，或用方向键跨页。第一屏第二项是可走完的讲解分支，部分图片及像素移动演示仍会停在未支持的指令。

**招募和购买** 默认开局 5 级、0 金币，需要通过尚未实现的战斗取得等级和金币。桌面版可用 `wolf-preview.exe GAME --quest-preview`，Android 端在 TYN 的引擎设置里开启「官方样例任务调试」。调试模式只将新游戏等级设为 10、金币设为 1，不送物品，不改事件开关。走到 (32, 7) 向上招募艾迪，再到 (18, 11) 向上与厨师交谈，选第二项外带并买面包。到 (10, 15) 向左把面包交给鸡，之后即可步行到 (8, 15) 向左开箱，最后到 (34, 12) 向上开门。

**桌面定位测试** 按 Tab 切换到全图。以下步骤用调试定位隔离测试物品与门锁逻辑，定位不会添加物品。

1. Ctrl + 单击右上方地牢门正下方的 (34, 12)，面向上按 Z 验证门锁。
2. 结束对话，Ctrl + 单击左侧宝箱和鸡之间的 (8, 15)，面向左按 Z。开箱后右侧显示持有物品，重复交互不会再发钥匙。
3. 回到 (34, 12) 面向上按 Z 进入地牢。从 (7, 27) 向下走两格即可回村。跨地图保留变量和物品，返回标题重新开始会清空它们。

首次配置会下载并校验 LZ4 1.10.0、nlohmann/json 3.12.0、SDL 3.4.2、SDL_ttf 3.2.2。保留同目录的 `SDL3.dll` 和 `SDL3_ttf.dll`。默认字体为 Windows 微软雅黑，可用环境变量 `WOLF_FONT` 指定支持中日文字形的字体文件。标题图片用 [SDL_LoadPNG](https://wiki.libsdl.org/SDL3/SDL_LoadPNG) 读取，预览仅用于可信样例。

桌面预览还会下载并编译固定版本的 [stb_vorbis](https://github.com/nothings/stb/blob/21866938dc8288aec83f31bb02e655a0d3847cd7/stb_vorbis.c)。只处理单声道或双声道的短 OGG Vorbis 音效，单文件上限 4 MiB、10 秒，最多缓存 8 段、同时播放 12 段。尚无 MIDI 背景音乐。

### 兼容范围

- 从 `TileSetData.dat` 读取基本图块、自动图块和通行标记。样例为 16 像素图块，每层按列存储，坐标索引为 `x * height + y`。主角按样例队伍表首位成员选取，使用 6 列 4 行图集。NPC 使用符合已支持条件的最后一页，不执行自主移动。
- 角色每次移动一格，检查边界、双向通行标记和有图像的事件。四分之一格只在四个部分都可通过时放行。前景遮挡、扩展触发范围和碰撞是样例近似，未对照原版逐帧验证。
- 地图事件支持顺序消息、选项、固定坐标转移、部分数值和字符串条件、局部变量、同层及部分零次循环中的标签跳转。可按编号或名称嵌套调用部分公共事件，返回数值并处理数据库读写。右侧显示第一件数量大于零的物品。未实现的操作会显示指令编号，按 X 可结束交谈。取消选项直接结束交谈，未执行取消分支。标题仍为静态预览，继续选项停在读档公共事件。
- 支持官方样例队伍重排、队员图像和简化跟随。面包店复用基本系统生成的商品列表、购买条件、扣款和道具事件。宿主为样例公共事件 84 的购买模式 2 提供选择界面，未实现完整通用窗口、装备预览和卖出模式。
- 支持[循环、跳出和等待](https://silversecond.com/WolfRPGEditor/Help/04ev_etc1.html)的部分参数。等待暂按每秒 60 帧换算，单次恢复执行有指令预算。指令 140 支持样例的文件名音效和系统音效 0 加声像，150 支持事件期间的居中文字显示和移除。系统音效来自 `SysDatabase.dat`，音量和声像采用线性近似。
- 样例中，本页或上一页显式写入 `1100000`、本页检查 `1000000` 时，按该事件的自身变量 0 判断。此规则依据样例招募和宝箱行为做出，未验证其他版本。数据库按项目文件读取表名、行列名和默认值，按关联关系补齐内存行数。参考[官方变量说明](https://silversecond.com/WolfRPGEditor/Help/06valueget.html)、[文本替换](https://silversecond.com/WolfRPGEditor/Help/06specialword.html)及[数据库操作](https://silversecond.com/WolfRPGEditor/Help/04ev_db.html)。
- 事件格式参考 [公共事件结构](https://github.com/djytw/wolf-rpg-formats/blob/master/commonevent_dat.ksy)、[数据库项目结构](https://github.com/djytw/wolf-rpg-formats/blob/master/database_project.ksy) 和 [变量引用说明](https://pipoya.net/rpg/variable-call-value/)。
- 格式参考 [WOLF 官方素材规格](https://silversecond.com/WolfRPGEditor/Help/06material.html)、[事件窗口说明](https://silversecond.com/WolfRPGEditor/Help/04eventwindowB.html)、[社区图块标记定义](https://github.com/djytw/wolf-rpg-formats/blob/master/tilesetdata_dat.ksy) 和 [地图解码参考](https://github.com/Dithree/WOLF-RPG-Map-Exporter/blob/master/wolfrpg.py)。运行时直接读取本机样例，仓库不包含游戏素材。

## 检查本地样本

以下命令依次查看地图摘要、解析地图事件、导出标题分支、统计数据库与公共事件。详细 JSON 含样例原文，请勿将其提交到仓库。

```powershell
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE"
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE" --events
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE" --title
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE" --runtime
```

工具只读游戏目录，输出 UTF-8 JSON。散装目录需同时包含 `Data/BasicData/Game.dat` 和 `Data/MapData/`。当前只解析与官方 3.739 样例相同文件头的 LZ4 压缩地图。单张地图压缩前后各限 64 MiB。默认读取地图头，`--events` 按声明数量顺序解析事件页、指令、移动路线并校验结束标记。统计包含注释和空指令。

| 官方样例地图 | 尺寸 | 图层 | 事件 | 事件页 | 指令 |
| --- | --- | --- | --- | --- | --- |
| TitleMap.mps | 20 × 15 | 3 | 1 | 1 | 89 |
| SampleMapA.mps | 40 × 30 | 3 | 25 | 26 | 685 |
| SampleMapB.mps | 30 × 30 | 3 | 6 | 6 | 36 |
| Dungeon.mps | 40 × 30 | 3 | 5 | 6 | 79 |

`--runtime` 读取 `CommonEvent.dat` 以及 `DataBase`、`CDataBase`、`SysDatabase` 的数据和项目文件。样例有 18 张用户表、20 张可变表、28 张系统表、225 个公共事件，共 26,865 条公共事件指令，包含注释和空指令。统计只反映成功解析的记录，执行能力需通过实际场景验证。

遇到 `Data.wolf` 只报告文件大小及 `unparsed`，无法判断封包版本和游戏兼容性。退出码 0 表示完成检查，1 表示部分地图读取失败，2 表示参数、目录或数据库错误。请将游戏素材和存档保留在仓库外。

## 验证与开发

第一行在隐藏窗口中验证样例的渲染、行走、碰撞、对白、翻页、五种演示效果、音效、A → B → A 切图和调试定位后的地牢往返。默认用软件渲染，设置 `$env:SDL_RENDER_DRIVER = 'direct3d11'` 可在 Windows 另测 Direct3D 11。其余命令需要 Python 3.11+ 和 uv。Python 工具保留为格式对照，仍用色块显示地图。未设置 `WOLF_SAMPLE` 或 `WOLF_PROBE` 时会跳过对应的集成测试。

```powershell
.\build\Release\wolf-preview.exe "$env:WOLF_SAMPLE" --smoke-test
$env:WOLF_PROBE = (Resolve-Path '.\build\Release\wolf-probe.exe').Path
uv run --locked python -m unittest discover -s tests -v
```

- `build.ps1` 启用 `WOLF_TESTS`，生成 `wolf-vm-test`。上面的 unittest 会自动调用它。该程序借助样例初始化地图和数据库，再用内存中的合成指令验证循环、提前返回、执行预算和取消等待。不写回样例。
- `native/map.cpp`、`native/title.cpp`、`native/world.cpp`、`native/script.cpp`、`native/map_scene.cpp` 和 `native/effects.cpp` 组成 `wolf_core`。可用 `cmake -S . -B build/core -DWOLF_PREVIEW=OFF -DWOLF_PROBE=OFF` 单独配置核心，依赖只有 LZ4。
- `native/preview.cpp` 为桌面宿主，`native/scene.cpp` 用 SDL_Renderer 绘制地图和角色，`native/audio.cpp` 负责音效解码和播放。`--smoke-test` 强制使用 SDL 虚拟音频设备，检查 72 步声像的左右声道峰值、文字坐标、等待中断和开箱音效，不验证实体扬声器。`native/probe.cpp` 提供 JSON 检查工具。
- Android 宿主按 [TYN 第三方 APK 运行时模块协议](https://github.com/SIRENA-Core/Tyranor-Next/blob/beta-1.78/docs/第三方APK运行时模块接入指南.md) 接收启动参数。`native/android.cpp` 管理 JNI 会话，使用 AImageDecoder 和 Bitmap 绘制 320 × 240 游戏画面。Kotlin 的 GameView 负责缩放、输入、文本和 SoundPool 音效。
