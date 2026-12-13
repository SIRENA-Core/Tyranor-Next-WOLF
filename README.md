# Tyranor-Next-WOLF

目标是开发可由 Tyranor Next 启动的独立 WOLF RPG 运行时。C++20 核心负责地图、事件和标题分支读取。Windows 桌面工具使用 SDL3 和 SDL3_ttf，运行时无需 Python。当前能检查地图、预览标题事件，尚无 Android APK，不能运行完整游戏。

## 预览官方样例

准备 [WOLF RPG Editor 3.739 完整版](https://github.com/smokingwolf/tool_wolf_rpg_editor/releases/tag/v3.739) 的散装样例。Windows x64 构建需要 Visual Studio 的桌面 C++ 工作负载和 CMake 3.24 以上（需支持所用 VS 版本）。在仓库根目录执行以下 PowerShell 命令，将路径换成含 `Data` 的游戏根目录。已有编译产物时可跳过第一行。

```powershell
.\build.ps1
$env:WOLF_SAMPLE = 'D:\Games\WOLF_RPG_Editor3'
.\build\Release\wolf-preview.exe "$env:WOLF_SAMPLE"
```

用鼠标或 ↑ ↓ 选择，Enter、空格或 Z 确认，Esc 或 X 返回标题。

首次配置会下载并校验 LZ4 1.10.0、nlohmann/json 3.12.0、SDL 3.4.2、SDL_ttf 3.2.2。保留同目录的 `SDL3.dll` 和 `SDL3_ttf.dll`。默认字体为 Windows 微软雅黑，可用环境变量 `WOLF_FONT` 指定支持中日文字形的字体文件。标题图片用 [SDL_LoadPNG](https://wiki.libsdl.org/SDL3/SDL_LoadPNG) 读取，预览仅用于可信样例。

- 开始分支从系统数据库查找地图，显示目标地图的图块编号示意、落点和事件。将鼠标移到圆点上可查看事件名称。按确认键逐条查看对白。
- 继续分支停在公共事件调用处，显示参数。退出分支关闭预览窗口。
- 预览静态读取标题事件中的图片、选项、转移和消息。未计算事件页条件、执行变量和公共事件，也未实现游戏画面渲染、角色移动或存取档。色块只区分部分图块组合，不表示通行性。

## 检查本地样本

以下命令依次查看地图摘要、解析全部事件、导出标题分支。详细 JSON 含样例原文，请勿将其提交到仓库。

```powershell
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE"
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE" --events
.\build\Release\wolf-probe.exe "$env:WOLF_SAMPLE" --title
```

工具只读游戏目录，输出 UTF-8 JSON。散装目录需同时包含 `Data/BasicData/Game.dat` 和 `Data/MapData/`。当前只解析与官方 3.739 样例相同文件头的 LZ4 压缩地图。单张地图压缩前后各限 64 MiB。默认读取地图头，`--events` 按声明数量顺序解析事件页、指令、移动路线并校验结束标记。统计包含注释和空指令。

| 官方样例地图 | 尺寸 | 图层 | 事件 | 事件页 | 指令 |
| --- | --- | --- | --- | --- | --- |
| TitleMap.mps | 20 × 15 | 3 | 1 | 1 | 89 |
| SampleMapA.mps | 40 × 30 | 3 | 25 | 26 | 685 |
| SampleMapB.mps | 30 × 30 | 3 | 6 | 6 | 36 |
| Dungeon.mps | 40 × 30 | 3 | 5 | 6 | 79 |

遇到 `Data.wolf` 只报告文件大小及 `unparsed`，无法判断封包版本和游戏兼容性。退出码 0 表示完成检查，1 表示部分地图读取失败，2 表示参数或目录错误。测试使用合成数据，请将游戏素材和存档保留在仓库外。

## 验证与开发

第一行在隐藏窗口用 SDL 软件渲染测试官方样例。其余命令需要 Python 3.11+ 和 uv。Python 实现保留为独立对照，测试会比较地图、完整指令、移动路线、目标地图图块和对白。未设置 `WOLF_SAMPLE` 或 `WOLF_PROBE` 时会跳过对应的集成测试。

```powershell
.\build\Release\wolf-preview.exe "$env:WOLF_SAMPLE" --smoke-test
$env:WOLF_PROBE = (Resolve-Path '.\build\Release\wolf-probe.exe').Path
uv run --locked python -m unittest discover -s tests -v
```

- `native/map.cpp` 和 `native/title.cpp` 组成 `wolf_core`。可用 `cmake -S . -B build/core -DWOLF_PREVIEW=OFF -DWOLF_PROBE=OFF` 单独配置核心，依赖只有 LZ4。
- `native/preview.cpp` 为桌面宿主，`native/probe.cpp` 为 JSON 检查工具。当前使用 SDL_Renderer，未实现自定义 SDL_GPU 管线。
- 后续计划在 C++ 核心实现事件执行、图块渲染和移动。旧版 `Data.wolf` 的读取单独验证。Android 宿主计划用 Kotlin 按 [TYN 第三方 APK 运行时模块协议](https://github.com/SIRENA-Core/Tyranor-Next/blob/beta-1.78/docs/第三方APK运行时模块接入指南.md) 接入。
