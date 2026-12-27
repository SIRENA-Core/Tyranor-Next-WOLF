# 更新记录

## 0.1.0 · 未发布

- Android 宿主由 wolf-runtime-android 更名为 Tyranor-Next-WOLF。沿用包名 `com.tyranor.runtime.wolf`、Intent v1 和原有存档路径。
- 通过 Git 子模块锁定独立的 wolf-core，增加根目录 Gradle 入口、双 ABI 构建检查与签名发布工作流。
- 正式包保留普通游玩和事件音效设置。样例任务调试、F6–F8 与静音 TAS 仅在 Debug 提供。
- 支持虚拟按键、实体键盘、画面触摸、文字输入及按游戏目录隔离的实验性 WCS 存档。
- 宿主采用 GPL-3.0-or-later，核心采用 Apache-2.0。APK 随附许可文本。

各路线的版本、设备与验证范围见[历史记录](docs/android-validation.md)。
