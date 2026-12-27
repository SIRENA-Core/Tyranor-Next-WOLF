# Tyranor-Next-WOLF 开发约定

## 仓库边界

这是独立的 WOLF RPG Android 宿主，通过 TYN 模块协议启动。先读 [README](README.md)、[设备验证记录](docs/android-validation.md) 和 wolf-core 子模块的 docs/compatibility-goal.md。若使用自定义核心路径，以 Gradle 的 wolfCoreSourceDir 为准。检查两个仓库的 git status --short 和相关 diff，保留已有工作。修改核心时遵守其 AGENTS.md。

- android/src/main/java/com/tyranor/runtime/wolf/ 下的 LaunchActivity 管理启动参数、权限和生命周期，GameView 管理输入、画面呈现与平台音频，TextCodec 对接平台字符集。native/android.cpp 负责 JNI、资源缓存、图像解码和平台绘制。
- 文件格式、事件、变量、数据库、菜单行为、音频指令和时序归 wolf-core。禁止在 Kotlin 或 JNI 按游戏名、特定素材、文字、地图或坐标修补单款游戏。禁止替代菜单、伪造流程或静默吞掉未实现指令。调试模式与真实验收分开。
- 通过 CMake 引用锁定的 wolf-core 子模块，联调可覆盖 wolfCoreSourceDir。Release 不得包含调试入口、样例任务配置、TAS 回放与测试存档通道。避免把核心源码和二进制再复制一份。只有协议确实缺失时才改 TYN 主仓库，先读其 AGENTS.md。
- 游戏目录和原始存档只读。缓存和测试存档按游戏隔离。后台、恢复、退出和重启检查资源释放、音频、输入状态与时钟。不得提交素材、APK、截图、设备隐私数据或签名密钥。

## 构建与设备验收

在本仓库根目录使用 Android SDK 和兼容的 JDK。按 android/build.gradle.kts 中指定的 SDK、NDK、CMake 和 ABI 构建。

~~~powershell
git status --short
git submodule update --init --recursive
.\gradlew.bat assembleDebug lintDebug assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
Get-FileHash .\android\build\outputs\apk\debug\Tyranor-Next-WOLF-debug.apk -Algorithm SHA256
git diff --check
~~~

- 仅在用户授权的测试设备部署。先列出 adb devices，所有设备命令显式传入 -s 和已核实的 MuMu 序列号，避免操作连接的手机。不要清除用户存档或覆盖原始游戏。
- 分开记录 Activity 直启调试和 TYN 游戏库端到端验证。后者从 TYN 扫描、启动、交互、返回、重启并核对启动方。关闭任务调试，使用官方样例和授权封包交叉回归，按核心验收矩阵比较同一输入下的实际画面、事件和声音。
- 在 docs/android-validation.md 记录 Android、ABI、TYN、模块版本、APK 哈希、核心版本与未提交改动、路线、首个差异及未测范围。仅构建 ARM64 不能计为真机通过。更新 README 中的能力边界。未经用户授权不推送或发布。
