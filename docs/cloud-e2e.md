# CloudでAndroid E2Eを実行する

合成写真をAndroidのフォトピッカーで選び、撮影日時から記録中の釣行に結び付くことを確認する。釣行を終了し、プロセスを終了してから開き直し、日誌とタイムラインの両方から釣果と写真に到達することを確認する。

API 35以上のテスト専用エミュレーターを使う。実際の写真を入れていないAVDを使い、位置情報を有効にする。既存のAVDをこの環境で起動する場合はAndroid EmulatorとKVMが必要。GitHub Actionsの構成は従来どおり。

```bash
source ./android-env.sh
ANDROID_E2E_AVD=anglers-api35 ./scripts/run-cloud-e2e.sh
```

すでに対象のエミュレーターが起動していれば、`ANDROID_SERIAL=emulator-5556 ./scripts/run-cloud-e2e.sh` で実行する。接続されているエミュレーターが1台なら自動で選ぶ。

実行のたびに試験用パッケージ `dev.anglersroute.e2e` のデータを初期化する。レビュー中の修正が操作や保存に影響する場合は、このスクリプトで再確認し、HEADと結果をPRに記録する。

このシナリオは保存と再起動を対象とする。車載Bluetooth、実環境の測位、OSによるサービス終了からの自動再開は実機で確認する。
