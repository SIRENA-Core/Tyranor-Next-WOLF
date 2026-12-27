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

## 本地签名

在宿主仓库根目录操作。准备 Python 3、JDK 和 [README](../README.md#构建) 所列 Android 工具。用 `JAVA_HOME` 和 `ANDROID_HOME` 指定安装目录。Windows 下未配置时，脚本也会查找项目所在盘的 `Android\Android Studio\jbr` 和 `Android\Sdk`。

### 独立试用版

```powershell
python tools/sign_release.py test
```

脚本运行 `assembleStandalone lintStandalone` 和 APK 检查。产物是 `android/build/outputs/apk/standalone/Tyranor-Next-WOLF-standalone.apk`。它沿用 Release 的优化和非调试配置，使用本机 Android 测试证书，包名为 `com.tyranor.wolf.standalone.test`。升级时保持测试证书不变，并递增 Gradle 中的 `previewNumber`。更换构建机器时，默认测试签名可能不同。请只在小范围试用，分享 APK 时一并提供对应源码和许可。

### TYN 正式模块

如果以前发布过 `com.tyranor.runtime.wolf`，先找回原密钥，再运行签名命令。新项目只需初始化一次。

```powershell
python tools/sign_release.py init
```

按终端提示两次输入密码。脚本通过 JDK 的 keytool 创建 PKCS12 密钥库，密钥别名为 `wolf`，默认路径为用户主目录下的 `.android/tyranor-next-wolf/release.p12`。使用密码管理器生成并保存长随机密码，把密钥库另做加密离线备份。不要提交密钥、密码或 Base64 文本。初始化拒绝覆盖已有文件。

```powershell
python tools/sign_release.py sign
```

按提示输入密码。脚本构建 Release，执行 lint、检查 APK 内容、调用 apksigner 签名并验签，成功后更新 `build/release/Tyranor-Next-WOLF.apk`。首次发布请记录输出的签名证书 SHA-256 指纹，以后与更新包核对。文件 SHA-256 会随版本变化。若命令失败，原有的已签名文件可能仍在，请勿当成新版本分发。

非默认路径和别名可以通过 `python tools/sign_release.py sign --keystore "D:\Keys\wolf.p12" --alias wolf` 指定。正式模块与同包名的 Debug 默认签名不同，避免在已有存档的设备上卸载重装。

## GitHub Actions 签名配置

在 GitHub 仓库的 Actions secrets 中配置以下四项。妥善备份签名密钥，后续版本继续使用同一把密钥。避免在仓库目录存放密钥文件或明文密码。

| 名称 | 值 |
| --- | --- |
| `KEYSTORE_BASE64` | 发布密钥库文件的 Base64 编码 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 发布密钥别名 |
| `KEY_PASSWORD` | 对应私钥密码 |

本地用 `init` 生成的密钥库使用同一个密码，`KEYSTORE_PASSWORD` 和 `KEY_PASSWORD` 填相同的值，`KEY_ALIAS` 填 `wolf`。配置远端后，可用以下 PowerShell 命令通过 GitHub CLI 将密钥库直接写入目标仓库的 Actions secret。先将 OWNER 替换为实际账号或组织，确认目标仓库及其有发布权限的维护者可信。其余三项在 GitHub 的 Settings → Secrets and variables → Actions 中添加。

```powershell
$key = Join-Path $HOME '.android/tyranor-next-wolf/release.p12'
[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | gh secret set KEYSTORE_BASE64 --repo OWNER/Tyranor-Next-WOLF
```

本地签名不依赖 GitHub。正式签名前检查标签对应的工作流和构建代码，防止密钥交给不可信的任务。

## 标签与产物

1. 在 [android/build.gradle.kts](../android/build.gradle.kts) 更新 `versionName` 和递增的 `versionCode`，同时更新 README 和 CHANGELOG。
2. 在目标提交上推送与版本匹配的稳定标签，例如 `v0.1.0`。本地创建标签不会触发 Actions。
3. [发布工作流](../.github/workflows/release.yml) 递归检出，执行 `assembleRelease lintRelease`，检查标签、APK 调试标记、TYN 设置、DEX、两种 ABI 的 JNI 导出与许可文件。缺少签名配置、检查失败或验签失败时停止发布。
4. 工作流用 `apksigner` 签名并验证后创建 Latest Release。附件包含 `Tyranor-Next-WOLF.apk`、含固定核心的 `Tyranor-Next-WOLF-source.tar.gz` 和 `SHA256SUMS`。正式包不执行 TAS。回放脚本作为测试源码保留在仓库及源码包内。

工作流不会替代设备验收。请在[验证记录](android-validation.md)中分别标注真实启动、静音回放和未测范围。
