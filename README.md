# Anglers-Route
釣行記録アプリ

## Android 開発環境

Linux x86_64 の Bash 環境で実行します。インストールには `curl`、`unzip`、`tar`、`sha256sum` と公式配布元への HTTPS アクセスが必要です。各配布物の SHA-256 を検証してから、このディレクトリの `.android-toolchain/` に展開します。再実行時は導入済みの同じ版を再利用します。

```bash
./install-android.sh
source ./android-env.sh
java -version
sdkmanager --version
sdkmanager --list_installed
printf 'ANDROID_HOME=%s\n' "$ANDROID_HOME"
adb version
"$ANDROID_HOME/build-tools/34.0.0/aapt2" version
gradle --version
```

新しいシェルでは `source ./android-env.sh` を実行します。配布ファイルを事前に取得した場合は、ファイル名をインストーラー内の指定と揃え、`ANDROID_DOWNLOAD_CACHE=/path/to/cache ./install-android.sh` で再利用できます。

| ツール | 固定バージョン |
| --- | --- |
| Eclipse Temurin JDK | 17.0.17+10 |
| Android SDK Command-line Tools | 12.0 |
| Android SDK Platform Tools | 35.0.2 |
| Android SDK Build Tools | 34.0.0 |
| Android SDK Platform | API 35 リビジョン 2 |
| Gradle | 8.9 |

Android Gradle Plugin 8.7 系を互換性の基準に選定しました。公式の互換性表は Gradle 8.9、JDK 17、Build Tools 34.0.0、最大 API 35 を指定しています。[AGP 8.7 リリースノート](https://developer.android.com/build/releases/past-releases/agp-8-7-0-release-notes)

Gradle からプロキシ経由で依存を取得する場合は、その環境のホストとポートを `$GRADLE_USER_HOME/gradle.properties` の `systemProp.https.proxyHost` と `systemProp.https.proxyPort` に設定します。Cloud でシステムの Java 信頼ストアが必要な場合は、同じファイルに `systemProp.javax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts` を追加します。

### APK のビルドと実機確認

```bash
source ./android-env.sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

GitHub Actions の Android ワークフローでも同じ Gradle タスクを実行し、デバッグ APK を `anglers-route-debug` として公開します。ローカルの出力先は `app/build/outputs/apk/debug/app-debug.apk` です。

USB デバッグを有効にした Android 端末を接続して、次を実行します。

```bash
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n dev.anglersroute/.MainActivity
```

端末で `Anglers Route` が画面中央に表示されることを確認します。

`adb install -r` で更新するには、端末に入っている APK と同じ署名鍵が必要です。Cloud と GitHub Actions のデバッグ APK は、ビルド環境ごとの鍵で署名されることがあります。`INSTALL_FAILED_UPDATE_INCOMPATIBLE` が出たら、同じ鍵で署名した APK を使ってください。既存のアプリデータを削除してよい場合は、端末から `dev.anglersroute` をアンインストールしてからインストールし直せます。

### ブランチ運用

`main` を起点に、変更ごとの作業ブランチから PR を作成します。未マージの先行 PR に依存する場合だけ PR を積み重ね、親から順にマージします。作業手順は [AGENTS.md](AGENTS.md) に記載しています。

### Pstack

Pstack 0.15.50 の全62スキルをこのプロジェクトに導入しています。通常の59スキルに加えて、Benny 用の3スキルも含みます。Anglers-Route を作業ディレクトリとする Codex セッションで、たとえば `$poteto-mode`、`$architect`、`$tdd` を指定できます。Android 開発向けの入口として `$pstack` も使えます。

上流のファイルと MIT ライセンスは `.agents/pstack-upstream/`、Codex が検出する各スキルの入口は `.agents/skills/` にあります。外部サービス連携やスケジュール実行を利用する場合は、該当スキルに記載の設定が必要です。

[固定した上流コミット](https://github.com/cursor/plugins/tree/49bee94fc8ff73daa26479d9e228131f4ade5d49/pstack)
