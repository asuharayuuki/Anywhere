# Anywhere

Root または Shizuku（shell）で Xray を起動し、`http_proxy` をシステムに設定する Android アプリです。

- パッケージ名: `app.anywhere`
- 対応 Android: 8.0（API 26）以上。アプリ別の言語設定は Android 13 以上
- 言語: 英語（既定）、日本語、簡体字中国語
- UI: Material 3 Expressive（Compose Material3 1.5.0、`MaterialExpressiveTheme`）

## ビルド

JDK 17 以上（Android Studio 付属の JBR でよい）と Android SDK Platform 37 を用意して、次を実行します。

```powershell
.\gradlew.bat :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testDebugUnitTest      # ユニットテスト
```

リリースビルド（`assembleRelease`）は署名していません。署名の設定は別途追加してください。

## 仕組み

| 項目 | 内容 |
|---|---|
| 作業ディレクトリ | `/data/local/tmp/xray/`（`drwx------ shell:shell`）。`xray`、`geosite.dat`、`geoip.dat`、`config.json`、`versions.json`、`xray.log` を置きます |
| 接続 | Xray を `setsid nohup` で起動し、ポートの待ち受けを確認してから `settings put global http_proxy 127.0.0.1:PORT` を実行します |
| 切断 | `http_proxy` を `:0` にしてから、Xray に SIGTERM を送ります（3 秒たっても残っていれば SIGKILL） |
| 特権プロセス | 操作ごとに開いて閉じます。Root は libsu の新しいシェル、Shizuku は `daemon(false)` の UserService を `remove=true` で解除します |
| アプリの終了 | MainActivity が破棄されたら（構成変更を除く）プロセスを終了します。タスク一覧に残っているだけでは終了しません |
| Xray | ユーザーが切断するまで、アプリとは独立して動き続けます |

### 状態

エラーの番号は「Xray が動いているか、`http_proxy` が設定されているか」の 2 ビットで表します。

| 表示 | 条件 |
|---|---|
| 接続中 | Xray が動作中で、`http_proxy` が `127.0.0.1:PORT` を指している |
| 未接続 | Xray が停止していて、`http_proxy` も未設定 |
| エラー (01) | Xray が停止しているのに、`http_proxy` が残っている |
| エラー (10) | Xray が動作中なのに、`http_proxy` が Xray を指していない |
| 権限なし | Root または Shizuku を使えない |
| Xray 未導入 | `xray` バイナリがない |
| 処理中 / Root 確認中 / Shizuku 確認中 | 操作中、またはバックエンドを確認中 |

### クイック設定タイル

ラベルは「Proxy / プロキシ / 代理」で、表示はオン・オフ・エラーの 3 種類です（エラーコードは表示しません）。

タイル自身は状態を判定しません。アプリが状態を保存し、タイルはそれを表示するだけです。保存される状態が更新されるのは次の 3 つのときだけです。

- タイルをタップしたとき
- メイン画面を開いたとき
- アプリ内で接続状態を変えたとき

### 起動時のリセット

設定画面のトグル（既定はオン）で切り替えます。端末の起動時に `WRITE_SECURE_SETTINGS` を使って `http_proxy` を `:0` に戻します。この権限はこの用途だけに使います。

Android 15 以降では、強制終了したアプリが次に起動したときにも、端末の起動時と同じ通知が届きます。そのため、接続時に端末の起動回数（`BOOT_COUNT`）を記録し、同じ起動の間に設定した `http_proxy` は戻しません。

### コンポーネントの更新

アプリが通信する相手は、設定画面に表示される 9 個の URL（3 つのコンポーネント × 更新確認・ダウンロード・チェックサム）だけです。

| URL | 内容 |
|---|---|
| 更新確認 URL | 応答が `tag_name` を持つ JSON（GitHub / Gitea / Forgejo のリリース API）なら、その値をバージョンとします。それ以外の応答は、空でない最初の行をバージョンとします |
| ダウンロード URL | `{tag}`（更新確認 URL から得たバージョン）と `{arch}`（端末に合うビルド名）を使えます |
| チェックサム URL | Xray は `.dgst`（`SHA2-256=` の行）、Geo ファイルは `.sha256sum` の形式で読みます。空欄にすると検証しません |

- URL を保存すると、その場で 3 つの URL に実際に接続して確認します。
- どの URL にも接続できない環境では、「ファイルから導入」を使います（SHA-256 の貼り付けは任意）。

## 未確認の点

このリポジトリでは、ビルド、ユニットテスト、Lint まで確認しています。実機（Root / Shizuku）での動作は、まだ確認していません。
