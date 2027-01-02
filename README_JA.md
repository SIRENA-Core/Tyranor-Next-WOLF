<div align="center">

# Tyranor-Next-WOLF

**Android・Tyranor Next 向けオープンソース WOLF RPG ランタイムモジュール**

[![CI](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml/badge.svg)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/SIRENA-Core/Tyranor-Next-WOLF)](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030)-3DDC84.svg)](android/build.gradle.kts)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-informational.svg)](android/build.gradle.kts)

[简体中文](README.md) · [English](README_EN.md) · **日本語**

</div>

---

`Tyranor-Next-WOLF` は **Tyranor Next** 向けの独立した WOLF RPG ランタイムモジュール APK です（ランチャー不要で単体起動できるスタンドアロン試用版も提供しています）。ホスト層は Kotlin + JNI で構成され、プラットフォーム非依存の C++20 コア **[wolf-core](https://github.com/SIRENA-Core/wolf-core)** を Git サブモジュールとして組み込み、ランタイムモジュールプロトコル v1（Intent v1）経由で独立プロセスとして動作します。

| 項目 | 内容 |
| --- | --- |
| ダウンロード | [Tyranor-Next-WOLF.apk](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest/download/Tyranor-Next-WOLF.apk) · [リリース一覧](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases) |
| 動作環境 | Android 11（API 30）以上、`arm64-v8a` または `x86_64` |
| ランチャー | ランタイムモジュールプロトコル v1 対応の Tyranor Next（1.78 で起動確認済み） |
| ゲームデータ | 正当に所持するゲームディレクトリを別途用意（展開データおよび対応済み `Data.wolf`） |
| ライセンス | [ホスト AGPL-3.0](LICENSE) · [コア AGPL-3.0](https://github.com/SIRENA-Core/wolf-core) · [サードパーティ表記](NOTICE.md) |

## アーキテクチャ概要

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
  <img alt="Tyranor-Next-WOLF アーキテクチャ図" src="docs/assets/architecture-light.svg" width="100%">
</picture>

## APK の選び方

| バリアント | 用途 | 起動方法 | 入手・ビルド方法 |
| --- | --- | --- | --- |
| **TYN 正式モジュール** (`release`) | Tyranor Next からの通常プレイ | アプリアイコンなし。Tyranor Next のライブラリから起動 | [GitHub Releases](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/releases/latest) から取得、または `python tools/sign_release.py sign` |
| **スタンドアロン試用版** (`standalone`) | Tyranor Next なしでの単体確認 | ホーム画面アイコンからフォルダを選択して起動 | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) アーティファクト、または `python tools/sign_release.py test` |
| **デバッグ版** (`debug` / `standaloneDebug`) | 互換性調査・ログ計測・TAS リプレイ | デバッグ機能および logcat 計測ログを含む | [GitHub Actions](https://github.com/SIRENA-Core/Tyranor-Next-WOLF/actions/workflows/ci.yml) アーティファクト、またはローカル Gradle ビルド |

> スタンドアロン試用版は独立したパッケージ名と専用セーブ領域を持ち、`Games/WOLF` を優先表示しつつ任意フォルダを参照でき、TYN 正式モジュールと共存可能です。GitHub Releases では署名済み TYN 正式モジュールのみ自動配布されます。詳細は [ビルド・リリース手順](docs/release.md) を参照してください。

## インストールと起動

1. **Tyranor Next** と本モジュール APK をインストールし、Tyranor Next の「ツール → エンジンモジュール管理」で **WOLF RPG** を有効にします。
2. ゲームを元のディレクトリ構造のまま端末ストレージへ展開します（以下はライブラリで `Games` をスキャンする例）：

```text
Games/
├── サンプル作品 A/
│   └── Data/
│       ├── BasicData/
│       │   └── Game.dat
│       └── MapData/
└── サンプル作品 B/
    ├── Data.wolf
    └── Game.dat        # 原作に同梱されている場合のみ保持
```

3. スキャン後、ゲームカードから「起動」を選択します。初回起動時にシステム案内に従って **WOLF RPG** へ「全ファイルへのアクセス権限」を許可して戻ってください。
4. ゲームカードの「エンジン設定」から作品ごとにイベント効果音のオン/オフを切り替えられます。

> 上記ツリーは認識に必要な最小ファイルのみを示しています。画像・音声・フォント等はすべて残してください。`Data.wolf` はモジュール専用キャッシュへ自動展開され、元フォルダは変更しません。

## 操作方法

| 操作 | タッチ画面 | 外部キーボード |
| --- | --- | --- |
| 移動・選択 | 左側仮想十字キー（長押し・スライド方向切替対応） | 方向キー / WASD |
| 決定・調べる | `Z` | `Z` / `Enter` / `Space` |
| キャンセル・メニュー | `X` | `X` / `Esc` |
| 特殊操作 | `Shift` | `Shift` |

- 横画面では十字キーと操作ボタンの同時押しに加え、Bluetooth / USB ゲームパッドにも対応しています（パッド・キーボード入力時は仮想パッドを自動非表示にし、画面タップで再表示）。ゲーム画面のタップはゲーム解像度へ換算した左クリックとして渡されます（クリック・ピクチャ判定中の重複決定は抑止）。
- **ゲーム内設定・仮想パッド調整**：右上のスライダーアイコンで一時停止し、**2× 倍速（早送り）** の切替やボタン透過度（30%–100%）、サイズ（75%–115%）、上下位置、触覚フィードバックを調整できます（設定はアプリごとに自動保存）。

## セーブとアップデート

- ゲーム内のセーブメニューを使用します。モジュール `com.tyranor.runtime.wolf` は実験的な `.wcs` セーブを専用ディレクトリ `files/wolf-saves/<フォルダハッシュ>/` に分離保存します。スタンドアロン試用版では SAF 経由の `.wcs` ZIP バックアップ／復元および PC 原作 `.sav` スロットのインポート／エクスポートにも対応しています。
- **注意**：ゲームフォルダの移動・改名を行うとパスハッシュが変わり既存セーブが表示されなくなります（元のパスに戻すと再認識されます）。アンインストールやアプリデータ消去でセーブは失われます。
- **上書き更新**：同一署名鍵の APK で上書きしてください。セーブがある端末で Debug 版と Release 版を混在させないでください。

## スクリーンショット

<table>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/wolfsample.png" alt="WOLF RPG Editor Official Sample" width="100%"/><br/><sub>WOLF RPG エディター公式サンプル (3.739)</sub></td>
    <td align="center"><img src="docs/assets/screenshots/madfather.png" alt="Mad Father" width="100%"/><br/><sub>マッドファーザー (Mad Father)</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/mermaid.png" alt="Mermaid Swamp" width="100%"/><br/><sub>人魚沼 (Mermaid Swamp)</sub></td>
    <td align="center"><img src="docs/assets/screenshots/lieat.png" alt="LiEat" width="100%"/><br/><sub>LiEat</sub></td>
  </tr>
</table>

## 互換性状況・動作確認済みタイトル

自動回帰および実機・エミュレータ検証では、**WOLF RPG エディター公式 3.739 サンプル（`WolfSample`）** をはじめ、**50 作品以上**の WOLF 2.x / 3.x タイトル（DX v3–v5 / v8 アーカイブ、展開データ、探索・パズル・追跡・マルチエンディング・ターン制戦闘など）を確認しています。演出・音声・バージョン差異への対応は継続中です。詳細は [Android 検証記録](docs/android-validation.md) をご覧ください。

<details>
<summary><b>動作確認済みタイトル一覧を開く（原作タイトル表記）</b></summary>

| カテゴリ | 動作確認済み原作タイトル |
| --- | --- |
| **公式サンプル** | `WOLF RPG Editor Official Sample (3.739)` |
| **うり (Uri) 作品** | `人魚沼 (Mermaid Swamp)` · `Paranoiac` · `The Crooked Man` · `The Sand Man` · `The Boogie Man` · `The Hanged Man` |
| **△○□× (みわしいば)** | `LiEat` · `LiEat II` · `LiEat III` · `Alice Mare` · `1bitHeart` |
| **主要ホラー・探索作品** | `マッドファーザー (Mad Father)` · `MISAO`（旧版 / リメイク）· `明美譚 (Akemi-tan)` · `親鳥の子` · `人体ソザイ` · `真夜中の人形使い` · `赤ずきんの狼` · `かみさまの心臓` · `死ンデル嬢と魔法使い` · `孤島の人魚` · `桜色ものがたり` · `女子高生と時々幽霊ちゃん` · `幻夢の女王` · `止まない雨は` · `少女と魔女` |
| **その他の確認済み作品** | `片道勇者 (One Way Heroics)` · `イキシテル` · `あだしのやしき` · `リフジン` · `追憶病院` · `ドブネズミアクターズ` · `しあわせな黒猫` · `幽霊と青年` · `じゃみじゃみ` · `かんがえるのやめよ` · `覚醒少年` · `罰` · `秘密` · `『』` · `Hash Beat Step` · `AMANI` · `Entity` · `SecreTalk` · `Natural+Complex` · `ChocolatE` |

</details>

> 本リポジトリには**著作権で保護されたゲームデータ・フォント・商用素材は一切含まれていません**。必ずご自身で正当に入手したデータをご利用ください。

## 開発者向けビルド手順

### 必要環境

- **Git**、**JDK 21**（または互換バージョン）
- **Android SDK 36**、**Build Tools 36.0.0**、**NDK 28.0.13004108**、**CMake 3.22.1**
- `JAVA_HOME` と `ANDROID_HOME` を設定（または `android/local.properties` に `sdk.dir` を記載）。初回ビルド時は Gradle プラグイン、LZ4、`nlohmann/json` 取得のためインターネット接続が必要です。

### クローンとビルド

```sh
git clone --recurse-submodules https://github.com/SIRENA-Core/Tyranor-Next-WOLF.git
cd Tyranor-Next-WOLF
./gradlew assembleRelease lintRelease
```

Windows PowerShell の場合（リリースの `Tyranor-Next-WOLF-source.tar.gz` には `wolf-core` ソースが同梱済みです）：

```powershell
git submodule update --init --recursive
.\gradlew.bat assembleRelease lintRelease
python tools/check_release.py android/build/outputs/apk/release/Tyranor-Next-WOLF-release-unsigned.apk
```

### ローカル署名とコア差し替え

- **ローカル署名**：初回のみ `python tools/sign_release.py init` で鍵を作成し、`python tools/sign_release.py sign` で署名済み `build/release/Tyranor-Next-WOLF.apk` を生成します（試用版は `python tools/sign_release.py test`）。
- **ローカル `wolf-core` との結合テスト**：サブモジュールを変更せずビルドプロパティで差し替え可能です：

```powershell
.\gradlew.bat "-PwolfCoreSourceDir=D:\src\wolf-core" assembleDebug lintDebug
```

### デバッグ・自動リプレイ

開発検証専用です。以下は **WOLF RPG エディター公式 3.739 サンプル（`WolfSample`）** を用いた例です（リプレイツールはモジュールプロセスを再起動するため、未保存データのある環境では実行しないでください）：

```powershell
.\gradlew.bat assembleDebug lintDebug
adb devices
adb -s <端末シリアル> install -r android/build/outputs/apk/debug/Tyranor-Next-WOLF-debug.apk
python tools/replay.py --serial <端末シリアル> --folder /sdcard/Games/WolfSample tests/tas/sample-fixed.tas tests/tas/sample-battle.tas
```

## ドキュメント・コントリビュート

- [デバッグ機能](docs/debug.md) · [ビルド・リリース手順](docs/release.md) · [Android 検証記録](docs/android-validation.md) · [TAS リプレイガイド](tests/tas/README.md)
- 互換性レポートや PR を歓迎します。[コントリビューションガイド](CONTRIBUTING.md) と [変更履歴](CHANGELOG.md) をご覧ください。
