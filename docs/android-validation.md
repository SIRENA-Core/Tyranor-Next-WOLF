# WOLF 模块在 Tyranor Next 的设备验证

2026-12-13 使用 [README 中的构建与安装步骤](../README.md#构建)完成验证。核心来自同级的 wolf-core 仓库。下列结果限于 WOLF RPG Editor 3.739 的散装官方样例。设备测试仅在 MuMu 中进行。

| 项目 | 本次环境 |
| --- | --- |
| 设备 | MuMu，Android 15，API 35，x86_64，横屏 1920 × 1080 |
| 宿主 | `com.tyranor.next` 1.78 (1078000) |
| 模块 | `com.tyranor.runtime.wolf` 0.1.0 (1)，debug，协议 1 |
| 本轮构建 APK SHA-256 | `7cd0281e30c8549888c2de48b1e87dc9bad5ffcb68cb460d26051b469f1c4508` |
| 样例目录 | `/sdcard/TynCheck178/WolfSample` |

拆分前的 APK 曾在同一 MuMu 实例中完成下方 TYN 流程，拆分后的本轮构建包已确认包含 x86_64 和 arm64-v8a 的 `libwolf_android.so`，并通过 Android assembleDebug 与 lintDebug。由于本轮复测时 MuMu ADB 端口已离线，拆分后的包尚未重新安装并从 TYN 启动。哈希用于标识本轮构建包，其他机器的调试签名可能不同。

## 入口和退出

在 TYN「工具 → 引擎模块管理」启用 WOLF RPG，扫描样例父目录，在游戏页打开新出现的 WolfSample 卡片。通过卡片的「引擎设置」保存设置，再点「启动游戏」。两次均从 TYN 游戏库启动，未直接调用模块 Activity。运行时通过以下 PowerShell 命令核对启动方、前台 Activity 和日志。复测时按设备实际情况替换端口。

```powershell
$device = '127.0.0.1:16384'
adb -s $device shell dumpsys activity activities | Select-String 'topResumedActivity|launchedFromPackage'
adb -s $device logcat -d -s WolfRuntime:I
```

前台 Activity 为 `com.tyranor.runtime.wolf/.LaunchActivity`，启动方为 `com.tyranor.next`。在没有对话时从地图按 X 回到标题，再按 X 返回 TYN 游戏库。

## 两条复测路线

箭头后的数字是方向键点按次数，包括最后一次面朝阻挡物。移动完成后再点下一次。两条路线均从标题按 Z 六次进入 SampleMapA (15, 21)。按 Z 推进对白，直到可以移动或需要选择。

### 官方样例任务调试开启

战斗升级和赚钱尚未实现。调试开关将新游戏的主角等级设为 10，金币设为 1。以下流程未用传送定位，也未直接添加道具。

| 从上一步继续移动 | 位置 | 操作和预期结果 |
| --- | --- | --- |
| →12 ↑8 →5 ↑7 | (32, 7) | 向上交谈，等级显示 10，艾迪加入队伍 |
| ↓5 ←9 ↑1 ←5 ↑1 | (18, 11) | 向上与厨师交谈，选择第二项外带，购买一份面包，金币变为 0，面包数量为 1，退出商店 |
| ←6 ↓2 ←1 ↓2 ←2 | (10, 15) | 向左交谈并确认喂鸡，面包消耗，队伍变为 3 人 |
| ←3 | (8, 15) | 向左开箱，取得一把地牢钥匙 |
| →19 ↑2 →7 ↑2 | (34, 12) | 向上按 Z 开门，进入 Dungeon (7, 27) |
| ↓2 | (34, 12) | 回到 SampleMapA，队伍和钥匙保留 |

本次复用样例的商店脚本，由宿主提供购买选项界面。该路线不能证明其他游戏的商城、窗口系统或战斗可用。

### 关闭调试并重新启动

在 TYN「引擎设置」关闭任务调试后保存，再从游戏卡启动。确认不显示任务调试字样，队伍恢复为 1 人，金币为 0，无上局钥匙。

1. →5 ↑3，停在 (20, 19) 面向上方 NPC，按 Z 交谈并读完三段对白。
2. ←5 ↓2 ↑21，进入 SampleMapB (12, 24)。
3. ↓2，返回 SampleMapA (15, 1)。按 X 两次退出到 TYN。复测后保留此默认设置。

## 实测日志摘要

下表按同一设备上 `WolfRuntime` 的日志时间排列，省略地图扩展名。两次启动都收到 `protocol=1`、`folder=WolfSample` 和 `sound=true`。

| 时间 | 任务调试 | 地图顺序 |
| --- | --- | --- |
| 21:17:19 | true | TitleMap → SampleMapA → Dungeon → SampleMapA → TitleMap |
| 21:19:13 | false | TitleMap → SampleMapA → SampleMapB → SampleMapA → TitleMap |

## 尚未验证的部分

- 没有测试 ARM 真机、封包游戏或旧版地图。暂不支持《狂父》2.01 的 `Data.wolf`、战斗与存读档。退出后不保留进度。
- 早期构建的鹦鹉事件测试中，MuMu 曾报告一次 AudioTrack 获取 AudioFlinger 失败（-32），随后音轨恢复，最终两次启动未再观察到这条错误。未验证实体扬声器的音量和左右声道。
- 本次 `lintDebug` 为 0 个错误、12 条警告，涉及存储权限、横屏、无障碍和国际化等。模块使用所有文件访问权限，只建议在测试设备上加载可信数据。
