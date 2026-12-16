# MuMu 调试回放

在 wolf-runtime-android 根目录执行，使用已装好调试 APK、已授权访问测试目录的 MuMu。先用 adb devices 核对序列号。运行器需要 Python 3.9 以上和 adb（PATH 或 ANDROID_HOME）。每次开始会停止模拟器里当前 WOLF 模块进程，未保存的会话会结束。

~~~powershell
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/WolfSample tests/tas/sample-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/WolfSample tests/tas/sample-fixed.tas tests/tas/sample-battle.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/LiEat106 tests/tas/lieat-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/doll-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/room-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/room-fixed.tas tests/tas/hall-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/room-fixed.tas tests/tas/hall-fixed.tas tests/tas/west.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/room-fixed.tas tests/tas/hall-fixed.tas tests/tas/return-title.tas
~~~

`lieat-fixed.tas` 使用英文 1.06，检查两段序章对白、切图和首次向左走。官方样例和该脚本都已移除先前的并行错误豁免。`west.tas` 接续第二次打开的乌鸦存档菜单，从二层东边走廊经门厅、西边走廊进入服装屋，检查跨图、衣柜交互和每个检查点指定的已消除事件集合。

`west.tas` 和 `return-title.tas` 是两条独立分支。后者在 Game Over 菜单保存调试快照，先测试直接继续，恢复快照后改选返回标题，再用游戏自己的读档菜单选第二槽。快照会回滚游戏存档和计数器。返回标题时清除调试快照，保留内存中的游戏存档，回放帧号继续累计。

`sample-battle.tas` 接续官方 3.739 样例的 `sample-fixed.tas`。第 456 帧到达地图 2，确认初始金钱为 0。第 1020 帧检查战斗菜单等待按键和必需图层。第 2610 帧检查战后恢复自由移动、金钱增加到 100，第 2622 帧确认成功下移一格且金钱不变。

多个脚本按给定顺序连接，保留同一时钟和游戏状态。仅首段应包含 title。hall.tas 从 room.tas 最后一条床边对白继续，固定版同理。用 --record 录制得到合并后的完整脚本。调试时若遇到指令 230 允许移动，auto 会继续推进正在执行的剧情，直到事件结束或需要其他输入。

固定帧脚本用于回归。需要扩展路线时先编辑带 auto 的版本，然后录制到另一个文件。先检查新旧帧号和操作差异，确认行为再更新固定版。录制对象是脚本执行产生的输入，手动操作会中止回放。

~~~powershell
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/doll.tas --record "$env:TEMP/doll-next.tas"
~~~

| 指令 | 语义 |
| --- | --- |
| title 0 | 从零开始的菜单选项编号。以确认时刻为回放第 0 帧。 |
| returned 3 1 | 检查自上次断言以来有过脚本返回标题，且当前在标题菜单，有 3 项，光标位于从零开始的第 1 项。 |
| at 6240 D | 推进到绝对逻辑帧再按下。U、D、L、R、Z、X 对应方向、确认、取消。省略按键只推进。 |
| wait 12 L | 先推进相对帧数，再按左。wait 0 表示当前帧。 |
| at 900 confirm | 仅在对白或支持的按键等待时确认。若时机不符就报错。 |
| auto 12000 | 最多推进指定帧数，每 30 帧检查一次，遇到确认等待就按确认。到达自由行动、选项或其它按键等待即交给下一条指令。 |
| check 3 9 7 key 99100 99101 | 比对地图、格坐标、状态和必需图层。状态有 walk、message、key、menu、busy。图层编号可省略。 |
| save / load | 在地图场景保存或恢复单个内存快照，下一次 save 覆盖旧快照。load 后绝对帧号回到保存时刻，可以跨地图恢复。 |
| camera 0 128 | 检查本帧绘制地图时视口左上角的像素位置。 |
| gold 100 | 比对核心读取的持有金钱。适用于使用标准金钱字段的项目。 |
| erased 8 18 | 精确比较当前地图被指令 173 暂时消除的事件编号，忽略顺序。单独写 `erased` 断言集合为空。只在调试回放中采集。 |
| saves 3 0 | 检查游戏指令 220 的累计成功保存、载入次数，包括游戏自己的自动保存。调试快照不计入。 |
| allow 124 20 250 | 只容许指定公共事件、原始指令下标和操作码的已知并行错误。仅用于带已知缺陷的局部测试。错误仍然存在，脚本没有补写数据。 |

回放从标题进入正常解释器，按 60 Hz 逻辑时钟推进。一次最多推进 30 帧，期间逐帧执行核心逻辑，仅在输入和推进边界绘制。图层检查验证 ID 存在，不证明像素、声音或时序和原版一致。支持 # 注释。脚本最多 36000 字节、4096 条命令和 216000 个推进帧。运行器默认等待 90 秒，可传 --timeout 调整。

脚本直启时强制使用内存游戏存档，音频关闭。快照复制 World 和地图场景的移动、队列及跟随状态，回放时间一起回退。不会复制纹理、锁定的位图或播放器。进程退出后快照清除，固定帧文件可以跨启动复现。PASS、FAIL、CANCEL 在 WolfTAS 日志中，失败和取消返回非零值。脚本结束后保持当前会话，可继续操作，该次会话仍是静音、内存存档模式。

普通调试启动的 F6 依次切换 2、4、8、1 倍。正常速度下进入剧情按 F7 自动推进，再按 F7 或手动输入中断。倍速下按 F7 恢复正常速度。临时加速不改变存档位置，快速推进时丢弃音效，不作为音频验收。正式构建和任务调试模式禁用这些入口。
