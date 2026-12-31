# Tyranor-Next-WOLF

Copyright 2026 Tyranor-Next-WOLF contributors

本仓库原创宿主代码及随附工具采用 [GNU Affero General Public License 第 3 版（AGPL-3.0）](LICENSE)。独立依赖沿用各自许可。分发 APK 时请向接收者提供对应版本的完整源码，包含构建脚本和所固定的核心源码。

| 组件 | 用途与许可 |
| --- | --- |
| [wolf-core](wolf-core) | 独立 C++20 核心，AGPL-3.0。具体提交由 Git 子模块记录 |
| [LZ4 1.10.0](wolf-core/licenses/lz4.txt) | 核心压缩与解压，BSD-2-Clause |
| [nlohmann/json 3.12.0](wolf-core/licenses/nlohmann-json.txt) | JNI 状态序列化，MIT |
| Kotlin 标准库 | Android 宿主，Apache-2.0 |
| Android NDK libc++ | 静态链接的 C++ 运行库，Apache-2.0 with LLVM Exceptions，详见 NDK 声明 |
| Gradle Wrapper | 仓库构建工具，Apache-2.0，不打入 APK |

APK 的 `assets/licenses/` 内附宿主及核心许可、第三方文本和 NDK 工具链声明。核心的 SDL、stb 和 dr_libs 桌面组件不参与 Android 构建。

本项目独立开发，未附带原版程序、游戏素材、字体、存档或 Tyranor Next 主应用。名称、商标与游戏内容归各自权利人所有。
