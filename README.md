# Tyranor-Next-WOLF

目标是开发可由 Tyranor Next 启动的独立 WOLF RPG 运行时。当前可用的是 Python 只读检查工具，尚无 Android APK，也不能运行游戏。

## 检查本地样本

使用 Python 3.11+ 和 uv，在仓库根目录执行以下 PowerShell 命令。将路径换成游戏根目录，即包含 `Data` 或 `Data.wolf` 的那一层。

```powershell
uv run --locked python wolf_probe.py 'D:\Games\WOLF_RPG_Editor3'
uv run --locked python -m unittest discover -s tests -v
```

工具只读游戏目录，输出 JSON。散装目录需同时包含 `Data/BasicData/Game.dat` 和 `Data/MapData/`。当前只解析与 [WOLF RPG Editor 3.739 官方样例](https://github.com/smokingwolf/tool_wolf_rpg_editor/releases/tag/v3.739) 相同文件头的 LZ4 压缩地图。单张地图压缩前后各限 64 MiB。事件数来自地图头，尚未解析事件指令。

| 官方样例地图 | 尺寸 | 图层 | 声明事件数 |
| --- | --- | --- | --- |
| TitleMap.mps | 20 × 15 | 3 | 1 |
| SampleMapA.mps | 40 × 30 | 3 | 25 |
| SampleMapB.mps | 30 × 30 | 3 | 6 |
| Dungeon.mps | 40 × 30 | 3 | 5 |

遇到 `Data.wolf` 只报告文件大小及 `unparsed`，无法判断封包版本和游戏兼容性。退出码 0 表示完成检查，1 表示部分地图读取失败，2 表示参数或目录错误。测试使用合成数据，请将游戏素材和存档保留在仓库外。

## 开发顺序

1. 用 Python 读取标题地图的事件页和指令，建立可重复验证的预期输出。
2. 用 Rust 实现地图读取和事件执行，先在桌面验证。旧版 `Data.wolf` 的读取单独测试。
3. 用 Kotlin 实现 Android 宿主，按 [TYN 第三方 APK 运行时模块协议](https://github.com/SIRENA-Core/Tyranor-Next/blob/beta-1.78/docs/第三方APK运行时模块接入指南.md) 接收启动参数，在模拟器验证扫描与启动。
