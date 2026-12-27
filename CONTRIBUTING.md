# 参与贡献

感谢对 **Tyranor-Next-WOLF** 与 **wolf-core** 的支持。在提交 Issue 或 Pull Request 前，请留意以下约定：

## 核心原则

1. **只修通用语义，严禁单游戏特判**：所有引擎修复必须面向 WOLF RPG 或 Android 宿主的通用行为，禁止按游戏名、地图编号或特定素材名编写特判分支，禁止修改原游戏目录或封包。
2. **仓库零版权素材**：严禁提交任何游戏本体、`.wolf` 封包、商业图片/音频或字体文件。`tests/tas/` 仅保存纯文本用户输入回放脚本。
3. **修复必带回归验证**：
   - 修改 `wolf-core` 语义时，请在 `wolf-core/tests/script_test.cpp` 补充最小合成单测，并确保 `wolf-vm-test` 全量通过。
   - 修改 Android 宿主时，请执行构建与检查：
     ```powershell
     .\gradlew.bat assembleDebug lintDebug assembleRelease lintRelease assembleStandalone lintStandalone
     python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk --variant release
     python tools/check_release.py android/build/outputs/apk/standalone/Tyranor-Next-WOLF-standalone.apk --variant standalone
     ```
4. **诚实标注验收范围**：编译通过或离线模拟通过不等于真机验收；PR 说明中请写清实测命令、设备/模拟器环境以及未覆盖的范围。

## 提交与仓库边界

- `wolf-core`（Apache-2.0）保持平台无关，不引入 Android、Compose 或 TYN 依赖；核心改动请先在 `wolf-core` 仓库提交，再在 `Tyranor-Next-WOLF` 中更新子模块指针。
- `Tyranor-Next-WOLF`（GPL-3.0-or-later）仅负责 Android Activity、JNI、输入、渲染、音频、权限与 TYN 协议接入。
- Commit 标题使用小写英文类型前缀（如 `feat:`、`fix:`、`docs:`、`build:`、`refactor:`），描述简洁清晰。
