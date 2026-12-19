# ConsoleShare（Android 16+ / 実験版）

PS5に表示される独自のWi-Fi名を作ることを目的としたAndroidアプリです。API 36以上で公開されたローカル専用ホットスポットAPIを使用します。root不要です。実機での動作保証はありません。

## 重要

- ローカル専用ホットスポットは、そのままではインターネットへ接続できません。アプリがHTTP/HTTPSプロキシを追加します。PS5がプロキシを利用する通信のみ共有可能です。PSNのログイン、ダウンロード、オンラインゲーム、音声通話、UDP、NATタイプ、接続診断は動作保証がありません。通常のテザリングの完全な代用品ではありません。
- 一般アプリはAndroidの特権が必要な通常のテザリング設定を独自に書き換えられません。通常方式へのショートカットも用意しました。
- PS5実機接続は未実施です。APKビルドと署名確認はGitHub Actionsで行います。Javaプロキシ部分のみローカルJDKでテスト済みです（HTTP転送・CONNECT双方向中継・対象外ポート拒否）。
- 共有するWi-Fiへのアクセス・共有許可を得て利用してください。Android 16 QPR2 (36.1) 以降でローカルAPの2.4GHz / WPA2を要求します。Android 16.0ではシステム生成のSSIDと設定を使用します。端末の同時Wi-Fi STA/AP機能やメーカー制約に左右されます。プロキシが安全にAPのIPv4を識別できない場合は明示的に停止します。

## ビルド方法（Windows PC / Android Studio）

1. ZIPを展開し、Android Studioで `ConsoleShare` フォルダを開きます。
2. SDK ManagerからAndroid SDK Platform 36.1とBuild Tools 36をインストールします。Gradle 8.13、Android Gradle Plugin 8.13.2、JDK 17以上を使います。
3. IDEでGradle同期を行います。必要ならGradle 8.13を公式配布から用意し、`gradle wrapper --gradle-version 8.13` を実行してください（ラッパーのバイナリは同梱されていません）。
4. Android Studioの Build → Generate App Bundles or APKs → Generate APKs を実行するか、プロジェクトルートで `gradlew.bat assembleDebug`（ラッパー未作成なら `gradle assembleDebug`）を実行します。
5. `app/build/outputs/apk/debug/app-debug.apk` が生成されます。自身のAndroid 16以降のスマホにインストールします。

## PS5接続手順

1. Galaxyの標準Wi-Fiテザリングは停止しておき、共有元のWi-Fiかモバイルデータが正常に動作していることを確認します。
2. ConsoleShareを起動し、共有元を選択して共有を開始し、「付近のデバイス」権限を許可します。
3. Wi-Fi発信中の状態になったら、PS5で 設定 → ネットワーク → 設定 → インターネット接続を設定する。
4. アプリに表示された `ConsoleShare-xxxx` を選び、表示されたWPA2パスワードを入力します。
5. 詳細設定からプロキシサーバーを「使う」にし、アプリに表示されたIPアドレスとポート（8080）を指定します。IPとDNSは自動にします。
6. アプリを開いたまま利用します。画面を閉じる・Wi-Fiを切り替える・通常のテザリングを始めるなどで終了する場合があります。終了するときは「停止」を押します。

## プライバシーと通信

接続情報は端末内で生成し、保存しません。プロキシはホットスポット側のIPのみに接続待ち受けをします。HTTPSはCONNECTで中継し、TLSの内容は復号しません。HTTP(80)とHTTPS CONNECT(443)のみ対応。上流のプライベートIP等への接続は制限しています。ログ・広告・解析SDKはありません。共有元が切れた場合はAPを停止します。VPNを経由するためのアプリではありません。

## 技術資料（公式）

- https://developer.android.com/reference/android/net/wifi/WifiManager#startLocalOnlyHotspotWithConfiguration(android.net.wifi.SoftApConfiguration,java.util.concurrent.Executor,android.net.wifi.WifiManager.LocalOnlyHotspotCallback)
- https://developer.android.com/reference/android/net/wifi/SoftApConfiguration.Builder
- https://developer.android.com/develop/connectivity/wifi/localonlyhotspot
