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

用 `room.tas` 单独验证儿童房宝石物品栏。拾取后按 X 开包，检查 91000 号图层的图标 100，再按 X 退出并走到床边。保留 `room-fixed.tas` 原时序供走廊及跨进程存档路线衔接。

固定帧脚本用于回归。需要扩展路线时先编辑带 auto 的版本，然后录制到另一个文件。先检查新旧帧号和操作差异，确认行为再更新固定版。录制对象是脚本执行产生的输入，手动操作会中止回放。

~~~powershell
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/doll.tas --record "$env:TEMP/doll-next.tas"
~~~

| 指令 | 语义 |
| --- | --- |
| title 0 | 从零开始的菜单选项编号。以确认时刻为回放第 0 帧。 |
| returned 3 1 | 检查自上次断言以来有过脚本返回标题，且当前在标题菜单，有 3 项，光标位于从零开始的第 1 项。 |
| at 6240 D | 推进到绝对逻辑帧再按下。U、D、L、R、Z、X、S 对应方向、确认、取消和 Shift。省略按键只推进。 |
| keys 12 SZ | 按 Shift，推进 12 帧，再按确认并推进 12 帧。可在 at、wait 和 keys 中使用 S。 |
| wait 12 L | 先推进相对帧数，再按左。wait 0 表示当前帧。 |
| at 900 confirm | 仅在对白或支持的按键等待时确认。若时机不符就报错。 |
| auto 12000 | 最多推进指定帧数，每 30 帧检查一次，遇到确认等待就按确认。到达自由行动、选项或其它按键等待即交给下一条指令。 |
| auto 3000 63 | 以同样的规则自动确认，在观察到地图 63 时立即交给下一条指令。提前到达其它输入点或超时会失败。适合检查自动剧情中途的变量，短于检查间隔的转场可能无法观测。 |
| auto-text 4200 1 BAD END | 自动确认，直到第 1 号文字图片的可见文本（已去掉 `\i[n]` 行内图标控制符）与给定文本相同且不透明度大于零。只检查提交到绘制路径的图片，无法证明字体或遮挡正确；图标编号用 `icons` 核对。 |
| icons 91000 100 | 按顺序核对文字图片中成功找到素材的图标编号。可在图层号后列多个编号。检查的是提交到绘制路径的图标，像素效果仍需截图核对。 |
| event 4 | 核对正在执行的地图事件编号。事件已经结束、仅保留之前的编号时也会失败。 |
| check 3 9 7 key 99100 99101 | 比对地图、格坐标、状态和必需图层。状态有 walk、message、key、menu、busy。图层编号可省略。 |
| save / load | 在地图场景保存或恢复单个内存快照，下一次 save 覆盖旧快照。load 后绝对帧号回到保存时刻，可以跨地图恢复。 |
| camera 0 128 | 检查本帧绘制地图时视口左上角的像素位置。 |
| gold 100 | 比对核心读取的持有金钱。适用于使用标准金钱字段的项目。 |
| mouse 213 120 1 | 将指针移到游戏画面像素 (213,120) 并按下左键。指令本身不推进时间，状态保持到下一次 mouse。用 wait 4 等待 4 帧后再松开。 |
| mouse 213 120 0 | 在同一位置松开按键。坐标范围为 0 到 65535，按键掩码为 0 到 7，目前事件只支持查询左键。 |
| mouse -1 -1 0 | 将指针移出画面并释放所有按键。 |
| text saeki | 在游戏请求文字输入时提交答案，不推进逻辑帧。需要在提交后等待一帧时显式写 `wait 1`。 |
| cdb 1 9 1 0 | 比对可变数据库的表、行、字段与期望整数。只读取，不修改。 |
| var 0 8 | 断言普通变量 0 等于 8。只读取，不修改。 |
| actor 3 28 22 8 | 比对当前地图事件 3 的半格横坐标、半格纵坐标、朝向。仅写 `actor 3` 可记录当前值，录制脚本会保留完整断言。 |
| erased 8 18 | 精确比较当前地图被指令 173 暂时消除的事件编号，忽略顺序。单独写 `erased` 断言集合为空。只在调试回放中采集。 |
| saves 3 0 | 检查游戏指令 220 的累计成功保存、载入次数，包括游戏自己的自动保存。调试快照不计入。 |
| allow 124 20 250 | 只容许指定公共事件、原始指令下标和操作码的已知并行错误。仅用于带已知缺陷的局部测试。错误仍然存在，脚本没有补写数据。 |

回放从标题进入正常解释器，按 60 Hz 逻辑时钟推进。一次最多推进 30 帧，期间逐帧执行核心逻辑，仅在输入和推进边界绘制。图层检查验证 ID 存在，不证明像素、声音或时序和原版一致。支持 # 注释。脚本最多 36000 字节、4096 条命令和 216000 个推进帧。运行器默认等待 90 秒，可传 --timeout 调整。

脚本直启时默认使用内存游戏存档，音频关闭。快照复制 World 和地图场景的移动、队列及跟随状态，回放时间一起回退。不会复制纹理、锁定的位图或播放器。进程退出后快照清除，固定帧文件可以跨启动复现。PASS、FAIL、CANCEL 在 WolfTAS 日志中，失败和取消返回非零值。脚本结束后保持当前会话及其存档模式。

## 跨进程回归

同一游戏的不同路线可在每次启动时指定同一个 `--profile N`，N 为 1 到 9999。运行器只把开头的 `persist` 改为 `persist N`，使用 `files/wolf-replay-saves/profile-N/<游戏标识>`。未指定编号时沿用原目录。已录制的 `persist N` 脚本直接运行即可，再传编号会报错。内存回放不能用该选项切换到磁盘。

首条有效指令可写一次 `persist`，使用应用私有 `files/wolf-replay-saves` 下的独立游戏目录。它与正常游玩的 `files/wolf-saves` 隔离，禁止混用 `save`、`load`，录制时保留此前缀。重复运行会更新同一测试目录中的槽。图层列表支持用 `!550` 断言编号 550 已消失。

依次执行下面两条命令。第一条从新游戏写第二槽，第二条由运行器重新启动进程，选择 CONTINUE 和第二槽。验证读档计数和移动后，重新打开乌鸦菜单接回 west。只验证冷启动时可省略 west 和 doll-room。

~~~powershell
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/persist.tas tests/tas/room-fixed.tas tests/tas/hall-fixed.tas
python tools/replay.py --serial 127.0.0.1:16384 --folder /sdcard/TynCheck178/MadFather201 tests/tas/crow-cold.tas tests/tas/west.tas tests/tas/doll-room.tas
~~~

## 从 DATA2 到实验室

在已生成 DATA2 的同一测试目录执行。第一条经卧室、书库、保险柜、浴室、厨房、推椅和拆箱取得道具，带雪球进储藏库并给打火机加油。书库调查童话后，地下楼梯出现点火选项。最后在实验室外写入测试槽 DATA3。重复运行会覆盖该测试槽。如需停在保存前，省略 lab-save。第二条重启并读 DATA3，调查玛丽亚，穿过停尸间并取得折叠梯。

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
python tools/replay.py --serial 127.0.0.1:16384 --timeout 200 --folder $game tests/tas/crow-cold.tas tests/tas/library.tas tests/tas/safe.tas tests/tas/kitchen.tas tests/tas/chair.tas tests/tas/snowball.tas tests/tas/lighter.tas tests/tas/stairs.tas tests/tas/lab-save.tas
python tools/replay.py --serial 127.0.0.1:16384 --timeout 200 --folder $game tests/tas/lab-cold.tas tests/tas/lab-entry.tas tests/tas/ladder.tas
~~~

日志中的 `MISSING_TILES` 表示本帧引用的基础图块超出图集。回放仍可验证事件状态，不能据此判定画面一致。

## 从 DATA3 到地下大厅

第一条命令在标本室拿水桶和眼球瓶，再到阁楼使用折叠梯取得电锯。追逐时连续按确认，随后按 Shift 装备电锯，破坏两个木桶。抵达地下大厅后收起电锯，通过乌鸦保存到独立测试槽 DATA4，重跑会覆盖该槽。第二条命令强停后读回 DATA4 并检查两件物品。此路线中的阁楼菜单依赖标本室取得的物品。

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
python tools/replay.py --serial 127.0.0.1:16384 --timeout 200 --folder $game tests/tas/lab-cold.tas tests/tas/specimen.tas tests/tas/lab-entry.tas tests/tas/ladder.tas tests/tas/attic.tas tests/tas/escape.tas tests/tas/barrels.tas tests/tas/basement.tas tests/tas/basement-save.tas
python tools/replay.py --serial 127.0.0.1:16384 --timeout 200 --folder $game tests/tas/basement-cold.tas
~~~

## 从 DATA4 到地下三层

每行重新启动进程，从对应的乌鸦存档继续。第一行经过油画、取水、救援和食堂，第二行经过礼拜堂、镜子和日记。若需重建后续回放的起点，分别在第一行末尾追加 `tests/tas/lower-save.tas`（覆盖测试 DATA5）、第二行末尾追加 `tests/tas/b3-save.tas`（覆盖测试 DATA1）。已有这些存档时无需追加。

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
python tools/replay.py --serial 127.0.0.1:16384 --timeout 250 --folder $game tests/tas/basement-cold.tas tests/tas/painting.tas tests/tas/water.tas tests/tas/rescue.tas tests/tas/dining.tas tests/tas/lower.tas
python tools/replay.py --serial 127.0.0.1:16384 --timeout 250 --folder $game tests/tas/lower-cold.tas tests/tas/tongs.tas tests/tas/chapel.tas tests/tas/memory.tas tests/tas/mirror.tas tests/tas/diary.tas
python tools/replay.py --serial 127.0.0.1:16384 --timeout 250 --folder $game tests/tas/b3-cold.tas tests/tas/perfume.tas tests/tas/prison.tas tests/tas/cave.tas
~~~

`meal.tas` 可单独接在 `memory.tas` 后回归进食事件。`mirror.tas` 自带该段输入。礼拜堂首次调查事件 4 时变量 0 为 8，结局页要求后续剧情。洞窟被发现后的失败菜单不计入结局。

## 从 DATA1 到追逐后藏身

从地图 39 北侧乌鸦的 DATA1 开始。首次解开拼图后，游戏会在隔离的测试目录内记住进度。以下命令适用于已解过拼图的环境，`puzzle-again` 选择再次手动解谜。若从未解过，删去该项。脚本由香水、监牢、洞窟、焚化炉前段、吊灯、拼图、锤子、焚化炉后段、入口、母亲和追逐组成。追逐前打开乌鸦菜单后取消，五个手动存档槽保持原样。

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
$route = 'b3-cold perfume prison cave incinerator chandelier panel puzzle-again puzzle hammer furnace portal mother pursuit'.Split(' ') | ForEach-Object { "tests/tas/$_.tas" }
python tools/replay.py --serial 127.0.0.1:16384 --timeout 420 --folder $game @route
python tools/replay.py --serial 127.0.0.1:16384 --timeout 420 --folder $game @route tests/tas/bad-end.tas
~~~

第二行从同一 DATA1 重跑，藏身后直接离开。地图 35 事件 4 执行期间变量 0 为 17，地图 48 中变为 500。验证事件 0 的文字图片 `BAD END`、等待确认和返回标题。早期地图 48 的剧情变量为 4。两个阶段的断言不可互换。

## 玛丽亚日记和救援分支

使用空闲编号，从新游戏开始。每行单独启动，前三行通过游戏存档菜单依次写入该分组的 DATA2、DATA3、DATA1。第三行将 `maria` 放在 `lab-entry` 和 `ladder` 之间，读完日记后变量 23 为 6。已有此前置 DATA1 时只需运行第四行。如果该分组已解过拼图，在 `panel` 和 `puzzle` 之间加上 `puzzle-again`。

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
$profileNumber = 2
function Invoke-WolfProfileReplay([string]$parts) {
    $files = $parts.Split(' ') | ForEach-Object { "tests/tas/$_.tas" }
    python tools/replay.py --serial 127.0.0.1:16384 --timeout 520 --folder $game --profile $profileNumber @files
    if ($LASTEXITCODE) { throw 'TAS failed' }
}
Invoke-WolfProfileReplay 'persist room-fixed hall-fixed'
Invoke-WolfProfileReplay 'crow-cold library safe kitchen chair snowball lighter stairs lab-save'
Invoke-WolfProfileReplay 'lab-cold specimen lab-entry maria ladder attic escape barrels basement painting water rescue dining lower tongs chapel memory mirror diary b3-save'
Invoke-WolfProfileReplay 'b3-cold perfume prison cave incinerator chandelier panel puzzle hammer furnace portal mother pursuit maria-ending'
~~~

救援分支用药后变量 0 为 18，到地图 35 事件 4 时为 19。经地图 76 回到地图 35 后为 20，最后检测地图 80 的片尾图层和返回标题。两条已验证的结局均未进入地图 95。在尚未解锁的分组中运行 `Invoke-WolfProfileReplay 'gallery-locked'`，验证选择第三项仍在标题，上一项可打开读档菜单。

## 全 21 宝石真结局与 GALLERY 解锁（分组 3）

在空白分组（例如 `--profile 3`）中按顺序执行以下 6 条命令，全程不改游戏变量或原始数据，收齐全部 21 颗宝石（`cdb 5 0 1 == 21`）并完成玛丽亚救援分支，进入地图 95 额外场景、写入系统存档 `2000028` 返回标题，最后冷重启验证 `GALLERY` 解锁并进入地图 101（`CE 80` 菜单与 `CHARACTER` 视图）：

~~~powershell
$game = '/sdcard/TynCheck178/MadFather201'
$profileNumber = 3
Invoke-WolfProfileReplay 'persist room-fixed hall-fixed'
Invoke-WolfProfileReplay 'crow-cold library gems-2f-1f chair snowball lighter stairs lab-save'
Invoke-WolfProfileReplay 'lab-cold specimen lab-entry maria gems-lab-attic escape barrels gems-b1f-barrel basement basement-save'
Invoke-WolfProfileReplay 'basement-cold painting gems-water-rescue dining lower gems-b2f memory mirror diary b3-save'
Invoke-WolfProfileReplay 'b3-cold perfume prison cave incinerator chandelier panel puzzle gems-hammer gems-furnace gems-dog mother pursuit true-ending'
Invoke-WolfProfileReplay 'gallery-unlocked'
~~~

如果该分组已解过拼图，第五条命令在 `panel` 和 `puzzle` 之间加上 `puzzle-again`。

## LiEat 30 分钟长稳回放

在 MuMu 上接续 `lieat-fixed.tas` 与 `lieat-town.tas` 执行 28 轮城镇（地图 6）↔ 卡罗尔家（地图 10）往返、菜单开合与 3400 帧驻留，并在末尾执行第二轮菜单存档与读档完整性校验（累计 124,012 逻辑帧 = 60Hz 下 34.45 分钟游戏时长，含 1548 次输入）：

~~~powershell
python tools/replay.py --serial 127.0.0.1:16384 --timeout 600 --folder /sdcard/TynCheck178/LiEat106 tests/tas/lieat-fixed.tas tests/tas/lieat-town.tas tests/tas/lieat-soak.tas
~~~

普通调试启动的 F6 依次切换 2、4、8、1 倍。正常速度下进入剧情按 F7 自动推进，再按 F7 或手动输入中断。倍速下按 F7 恢复正常速度。临时加速不改变存档位置，快速推进时丢弃音效，不作为音频验收。正式构建和任务调试模式禁用这些入口。

## 丝绮拉汉化版分支回放

在运行时仓库根目录执行。先用 `adb devices -l` 核对 MuMu 序列号，将 `$serial` 设为该序列号，`$folder` 设为设备上对应版本的目录。示例使用标准调试包，游戏目录内含 `Data.wolf`。每行路线均从标题开始，使用内存槽，按表中顺序把所列文件交给同一次回放。文件名省略了 `tests/tas/` 和 `.tas`。不要将互斥分支一起传入。

~~~powershell
python tools/replay.py --serial $serial --folder $folder --timeout 500 tests/tas/lieat1-01-town.tas tests/tas/lieat1-02-investigation.tas tests/tas/lieat1-03-good-ending.tas
~~~

| 游戏版本 | 路线 | 依次使用的脚本 |
| --- | --- | --- |
| LiEat 140702 | 胜利 | `lieat1-01-town` → `lieat1-02-investigation` → `lieat1-03-good-ending` |
| 同上 | 败北 | `lieat1-01-town` → `lieat1-02-investigation` → `lieat1-03-bad-ending` |
| 同上 | 第一夜独行 | `lieat1-01-town` → `lieat1-02-early-ending` |
| 小红帽之狼 150204 | 共同段 | `redhood-01-house-intro` → `redhood-02-moon-medicine` → `redhood-03-chase` |
| 同上 | ED1 / ED3 | 共同段 → `redhood-04-ed1` 或 `redhood-04-ed3` |
| 同上 | ED2 | 共同段 → `redhood-04-dodge` → `redhood-05-ed2` |
| 同上 | 三日月药 | 共同段 → `redhood-04-dodge` → `redhood-05-crescent` |
| 同上 | ED7 真结局 | 共同段 → `redhood-04-dodge` → `redhood-05-crescent` → `redhood-06-clues` → `redhood-07-warehouse` → `redhood-08-mary-room` → `redhood-09-forest-safe` → `redhood-10-true-ending` |
| Alice Mare 140221 | ED7 真结局 | `alicemare-01-prologue` → `alicemare-02-letty-sign` → `alicemare-03-letty-party` → `alicemare-04-letty-end` → `alicemare-05-chelsea-medicine` → `alicemare-06-chelsea-end` → `alicemare-07-joshua-lock` → `alicemare-08-joshua-end` → `alicemare-09-stella-end` → `alicemare-10-final-school` → `alicemare-11-school-rooms` → `alicemare-12-library-trial` → `alicemare-13-final-shard` → `alicemare-14-ed7` |
| 神大人的心脏 150808 | 真结局 | `godheart-01-axe` → `godheart-02-doll` → `godheart-03-library` → `godheart-04-field-maze` → `godheart-05-crossroads` → `godheart-06-boxes` → `godheart-07-trial` → `godheart-08-chase` → `godheart-09-ending-trials` → `godheart-10-final-escape` → `godheart-11-true-ending` |
| LiEat 2 141025 | 食梦龙战胜利结局 | `lieat2-01-day1-to-lie-battle` → `lieat2-02-day2-to-facility` → `lieat2-03-facility` → `lieat2-04-investigation` → `lieat2-05-casino` → `lieat2-06-liar` → `lieat2-07-dragon` → `lieat2-08-good-ending` |
| 樱色物语 151010 | 紫音子真结局 | `sakura-01-prologue-companion` → `sakura-02-first-floor-jades` → `sakura-03-second-floor-keys` → `sakura-04-third-floor-book-powder` → `sakura-05-quiz-and-sakura` → `sakura-06-true-ending` |
| LiEat 3 150414 | 好/真结局 | `lieat3-01-prologue` → `lieat3-02-maids` → `lieat3-03-clues` → `lieat3-04-rooftop` → `lieat3-05-brett` → `lieat3-06-iris` → `lieat3-07-neil-entry` → `lieat3-08-neil-boxes` → `lieat3-09-final-prep` → `lieat3-10-truth-room` → `lieat3-11-level-grind` → `lieat3-12-final-gate` → `lieat3-13-happy-ending` → `lieat3-14-true-ending` |
| 女子高中生和若隐若现的幽灵 140503 | TRUE END | `jkghost-01-opening-title` ～ `jkghost-22-true-ending`（共 22 段，按文件名升序串联） |
| 丧尸千金与魔法使 140812 | 真结局 | `zombiemage-01-prologue-to-silver-key` ～ `zombiemage-12-true-ending`（共 12 段，按文件名升序串联） |
| SecreTalk 160617 | 真结局 | `secretalk-01-prologue-to-button-room` ～ `secretalk-07-true-ending`（共 7 段，按文件名升序串联） |
| 亲鸟之子 130805 | 真结局 | `parentbird-01-prologue-first-floor` ～ `parentbird-12-true-ending`（共 12 段，按文件名升序串联） |
| 救了个命 130427 | 救出孔蒂，选择数码相机，尾声后返回标题 | `saveme-01` 至 `saveme-14-ending`，共 14 段，按文件名升序串联 |
| 偏执狂 131117 | GOOD / BAD 双结局 | `paranoia-01-opening-to-phone` ～ `paranoia-07-cellar-to-choice` → `paranoia-08-good-ending` 或 `paranoia-08-bad-ending` |
| 不停止的雨 150902 | 两人结局（真结局） | `endlessrain-01-to-bridge` ～ `endlessrain-06-two-person-ending`（共 6 段，按文件名升序串联） |
| 幻梦女王 150528 | 真结局 | `dreamqueen-01-prologue-to-jusuma-rescue` ～ `dreamqueen-09-true-ending`（共 9 段，按文件名升序串联） |

《救了个命》07 在地图 24 等待谜题图片出现，依次点蛇、兔、马、虎、狗。每次按下 4 帧，松开 6 帧。完成时检查变量 200022 从 0 变为 1，且图片 21–30 和 40 全部消失。14 核对地图 4 事件 27、地图 42 事件 2 和 `returned 3 0`。

《LiEat 2》八段从标题连续运行。第 06 段击败镇上的骗子，第 07 段先回旅馆休息再挑战食梦龙。第 08 段核对胜利分支变量、两次结局图按键等待和脚本返回标题。

《Alice Mare》的 `auto` 在键盘输入处停下，`text 136` 通过宿主提交答案，不消耗逻辑帧。《小红帽之狼》在剧情内自动写入 99 号槽，以上回放未启用 `persist`。
