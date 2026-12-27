# 构建与发布

## 仓库布局

`Tyranor-Next-WOLF` 通过 [.gitmodules](../.gitmodules) 的 `../wolf-core` 解析同级仓库。两个仓库放在同一账号或组织下，先让目标核心提交在远端可读，再上传宿主。默认工作流面向公开可读的子模块。私有核心需额外配置有该仓库读取权限的检出凭据。

`git clone --recurse-submodules` 检出宿主记录的精确提交。GitHub 默认的 Source code 压缩包不含子模块内容，请使用发布附件 `Tyranor-Next-WOLF-source.tar.gz`。源码包已包含核心，不需要 Git 历史。

### 更新核心

在独立仓库开发并测试。确认目标提交后，在宿主根目录更新子模块并提交新的指针，保留独立核心仓库自己的历史。以下示例中的 `CORE_COMMIT` 表示目标提交号。

```powershell
git -C wolf-core status --short
git -C wolf-core fetch origin
git -C wolf-core switch --detach CORE_COMMIT
git diff --submodule=log
.\gradlew.bat assembleDebug lintDebug assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
git add wolf-core
git commit -m "build: 更新 wolf-core 子模块版本"
```

如果子模块有未提交的改动，先妥善保留再切换。临时联调用 `-PwolfCoreSourceDir=<绝对路径>`。如果当前工作区由本地目录克隆，子模块的本地 origin 可能仍指向本机的核心仓库。以后配置宿主远端后，运行 `git submodule sync --recursive` 并核对 `git -C wolf-core remote -v`。

## 发布前配置

在 GitHub 仓库的 Actions secrets 中配置以下四项。妥善备份签名密钥，后续版本继续使用同一把密钥。避免在仓库目录存放密钥文件或明文密码。

| 名称 | 值 |
| --- | --- |
| `KEYSTORE_BASE64` | 发布密钥库文件的 Base64 编码 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 发布密钥别名 |
| `KEY_PASSWORD` | 对应私钥密码 |

## 标签与产物

1. 在 [android/build.gradle.kts](../android/build.gradle.kts) 更新 `versionName` 和递增的 `versionCode`，同时更新 README 和 CHANGELOG。
2. 在目标提交上推送与版本匹配的稳定标签，例如 `v0.1.0`。本地创建标签不会触发 Actions。
3. [发布工作流](../.github/workflows/release.yml) 递归检出，执行 `assembleRelease lintRelease`，检查标签、APK 调试标记、TYN 设置、DEX、两种 ABI 的 JNI 导出与许可文件。缺少签名配置、检查失败或验签失败时停止发布。
4. 工作流用 `apksigner` 签名并验证后创建 Latest Release。附件包含 `Tyranor-Next-WOLF.apk`、含固定核心的 `Tyranor-Next-WOLF-source.tar.gz` 和 `SHA256SUMS`。正式包不执行 TAS。回放脚本作为测试源码保留在仓库及源码包内。

工作流不会替代设备验收。请在[验证记录](android-validation.md)中分别标注真实启动、静音回放和未测范围。
