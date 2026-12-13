# Tyranor-Next-WOLF

目标是开发可由 Tyranor Next 启动的独立 WOLF RPG 运行时。当前提供 Python 地图检查工具和桌面标题事件预览，尚无 Android APK，不能运行完整游戏。

## 预览官方样例

准备 [WOLF RPG Editor 3.739 完整版](https://github.com/smokingwolf/tool_wolf_rpg_editor/releases/tag/v3.739) 的散装样例。使用带 Tk 的 Python 3.11+ 和 uv，在仓库根目录执行以下 PowerShell 命令。将路径换成含 `Data` 的游戏根目录。

```powershell
$env:WOLF_SAMPLE = 'D:\Games\WOLF_RPG_Editor3'
uv run --locked python title_preview.py "$env:WOLF_SAMPLE"
```

用鼠标或 ↑ ↓ 选择，Enter、空格或 Z 确认，Esc 或 X 返回标题。

- 开始分支从系统数据库查找地图，显示目标地图的图块编号示意、落点和事件。将鼠标移到圆点上可查看事件名称。按确认键逐条查看对白。
- 继续分支停在公共事件调用处，显示参数。退出分支关闭预览窗口。
- 预览静态读取标题事件中的图片、选项、转移和消息。未计算事件页条件、执行变量和公共事件，也未实现游戏画面渲染、角色移动或存取档。色块只区分部分图块组合，不表示通行性。

## 检查本地样本

以下命令依次查看地图摘要、解析全部事件、执行回归测试。详细 JSON 含样例原文，请勿将其提交到仓库。

```powershell
uv run --locked python wolf_probe.py "$env:WOLF_SAMPLE"
uv run --locked python wolf_probe.py "$env:WOLF_SAMPLE" --events
uv run --locked python -m unittest discover -s tests -v
```

工具只读游戏目录，输出 JSON。散装目录需同时包含 `Data/BasicData/Game.dat` 和 `Data/MapData/`。当前只解析与官方 3.739 样例相同文件头的 LZ4 压缩地图。单张地图压缩前后各限 64 MiB。默认读取地图头，`--events` 按声明数量顺序解析事件页、指令、移动路线并校验结束标记。统计包含注释和空指令。未设置 `WOLF_SAMPLE` 时跳过两项官方样例文件测试。

| 官方样例地图 | 尺寸 | 图层 | 事件 | 事件页 | 指令 |
| --- | --- | --- | --- | --- | --- |
| TitleMap.mps | 20 × 15 | 3 | 1 | 1 | 89 |
| SampleMapA.mps | 40 × 30 | 3 | 25 | 26 | 685 |
| SampleMapB.mps | 30 × 30 | 3 | 6 | 6 | 36 |
| Dungeon.mps | 40 × 30 | 3 | 5 | 6 | 79 |

遇到 `Data.wolf` 只报告文件大小及 `unparsed`，无法判断封包版本和游戏兼容性。退出码 0 表示完成检查，1 表示部分地图读取失败，2 表示参数或目录错误。测试使用合成数据，请将游戏素材和存档保留在仓库外。

## 开发顺序

1. 已用 Python 读取官方样例的事件页和指令，建立标题分支和地图统计回归测试。
2. 用 Rust 实现地图读取和事件执行，先在桌面验证。旧版 `Data.wolf` 的读取单独测试。
3. 用 Kotlin 实现 Android 宿主，按 [TYN 第三方 APK 运行时模块协议](https://github.com/SIRENA-Core/Tyranor-Next/blob/beta-1.78/docs/第三方APK运行时模块接入指南.md) 接收启动参数，在模拟器验证扫描与启动。
