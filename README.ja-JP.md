# UniLogin — Minecraft 1.13.2 Legacy Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **日本語** · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 目的

UniLogin は、Minecraft Java Edition 1.13.2（Legacy Fabric 0.18.3）向けのサーバー権威型ログイン・登録 MOD です。認証または登録が完了するまで、未認証・未登録のプレイヤーをすべてロック状態に保ち、オフラインモードや混在認証のサーバーを不正なプレイから保護します。

サーバーに Universal Jar をインストールします。クライアントに UniLogin を入れなくても、チャットコマンドで認証できます。

- チャットコマンドまたは任意のゲーム内 GUI による登録とログイン。
- サーバーはパスワードをソルト付きの `bcrypt-sha256` ハッシュとして保存します。
- 設定可能なプレイヤー隔離、試行回数上限、認証タイムアウト、アカウント/IP の一時 BAN、IP セッション、監査ログ、ローカライズ、管理コマンド。
- バージョン：Minecraft 1.13.2 · Legacy Fabric 0.18.3 · Java 8 · Mod バージョン 1.0.0。
- [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.13.2-Fabric) · [`UniLogin-1.0.0-1.13.2-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.13.2-Fabric/UniLogin-1.0.0-1.13.2-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.13.2-Fabric/SHA256SUMS.txt)

導入前に JAR の SHA-256 が添付の `SHA256SUMS.txt` の値と一致することを確認してください。更新前にはサーバーを停止し、ワールド、設定、データベースをまとめてバックアップしてください。

専用サーバーで `online-mode=true` の場合、既定では UniLogin のログイン認証を省略します。`server.properties` のこの設定は変更しないでください。追加のパスワードを求めるには、初回起動後に `config/unilogin/config.json` で `auth.enableInOnlineMode` を `true` に設定します。さらに `premium.policy` を既定の `"PREMIUM_AUTO_PASS"` から `"REQUIRE_ALL"` に変更します。

## 使い方

### インストール

1. Minecraft 1.13.2 と Legacy Fabric 0.18.3 をインストールします。
2. `UniLogin-1.0.0-1.13.2-Fabric.jar` をサーバーの `mods/` ディレクトリに入れます。
3. 任意のログイン GUI を使用する場合は、同じ jar をクライアントの `mods/` ディレクトリにも配置します。
4. サーバーを起動します。初回起動時、UniLogin は `config/unilogin/` 配下に設定とデータベースを作成します。

クライアント用アドオンがインストールされている場合、サーバーの要求に応じてログイン画面が表示されます。クライアント用アドオンがない場合でも、チャットコマンドは完全に利用できます。

> **パスワードを記憶する**を有効にすると、クライアントはパスワードを可逆的に難読化して `config/unilogin/client.json` に保存します。このファイルを読める人はパスワードを復元できます。共有パソコンでは無効のままにしてください。

### 初回接続

このバージョンで使える隔離モードは `lockdown` のみです。プレイヤーは元のワールドとゲームモードのまま、認証が完了するまで移動、操作、コンテナの開閉ができません。`void` を指定しても `lockdown` が適用されます。

- チャットで登録：`/register <password> <confirm>`。
- チャットでログイン：`/login <password>`（エイリアス：`/l <password>`）。
- クライアント用アドオンをインストールしている場合、`/login gui`（またはプロンプト）でログイン画面を開けます。画面からチャットコマンドに切り替えたり、切断したりできます。
- `/logout` でロック状態に戻ります。
- デフォルトの認証タイムアウトは 60 秒、デフォルトの試行回数上限は 3 です。

### コマンド

| コマンド | 説明 |
|---|---|
| `/register <password> <confirm>` | アカウントを作成してログインします。 |
| `/login <password>`, `/l <password>` | パスワードでログインします。 |
| `/login gui`, `/unilogin gui` | ログイン画面を開きます（クライアント用アドオンが必要）。 |
| `/logout` | ログアウトしてロック状態に戻ります。 |
| `/changepassword <old> <new>` | アカウントのパスワードを変更します。 |
| `/unregister <password>` | 自分でアカウントを削除できる設定の場合に、アカウントを削除します。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 管理者コマンド（デフォルトの権限レベルは 4）。 |

- パスワードは 6～64 文字で、英字、数字、および `_ . - ! @ # % ^ & * + = ?` を使用できます。パスワードはユーザー名と同じもの、または組み込みのよくあるパスワードリストにあるものは使用できません。
- 設定：`config/unilogin/config.json`。認証タイムアウトと試行回数、隔離モード、リマインダーの表示と間隔、ストレージ、BAN、セッション、ローカライズおよび関連オプションを扱います。対応する変更を適用するには、サーバーを再起動するか `/unilogin reload` を実行します。
- ストレージ：デフォルトでは `config/unilogin/` 配下の SQLite を使用します。設定により H2、MySQL/MariaDB、PostgreSQL もサポートします。
- 直接接続では `proxy.mode` を `NONE` に設定します。UniLogin は `BUNGEE` と `VELOCITY` の IP 転送に未対応です。どちらのモードでもプロキシのアドレスをプレイヤーの IP として扱わず、IP セッション、IP による接続禁止、IP ごとの登録数制限を無効にします。
- このビルドには **H2 2.1.214** が含まれています。アップグレードやローダーの変更前に、サーバーを停止してデータベースをバックアップしてください。H2 エンジンのバージョン、ファイル形式、JAR 内のクラス名に互換性があるか確認してください。同じ H2 バージョンでもクラス名が異なる場合があります。互換性がない場合は、元のバージョンと元の JAR を使ってデータベースのコピーから SQL をエクスポートし、移行先のバージョンで新しいデータベースにインポートしてください。元のファイルは上書きしないでください。

## 動作の仕組み

- **サーバー権威。** アカウント状態、チャレンジ、期限、試行カウンター、BAN はすべてサーバー側で保持されます。クライアント GUI は表示のみを担当し、サーバーはクライアントが提示する「認証済み」フラグを一切信用しません。
- Protocol 1 対応のクライアントは、`unilogin:auth` で送る認証リクエストを RSA-2048 OAEP-SHA-256 と AES-128-GCM で保護します。チャットコマンドにはこの暗号化は適用されません。
- ロック中は、プレイヤーリストにある他のプレイヤーの項目とスコアボードのデータが非表示になります。認証後、サーバーはそのプレイヤーが閲覧できる情報を再同期します。UniLogin は、ロック中のプレイヤー宛ての公開チャットとプライベートメッセージを破棄します。認証後に届くのは新しいメッセージだけです。
- **チャットと GUI。** サーバーはチャットコマンドとローカライズされたバニラのタイトル/アクションバーメッセージで同じフローを進行します。クライアント用アドオンがインストールされている場合は `/login gui` でログイン画面を開けます。インストールされていなくてもチャットフローは完全に利用できます。
- 同じ Minecraft バージョンの各ローダー版は Protocol 1、Schema 1、API 1.0.0 を共有します。既存のデータを引き継ぐ前に、データベースの種類、スキーマ、ファイル形式を確認してください。クライアント用アドオンを使う場合は、サーバーと同じ Minecraft バージョンとローダーを選んでください。

## ビルド

- 同梱の Gradle 9.5.0 ラッパーを **JDK 21** で実行します。初回ビルドには依存関係のダウンロード用にインターネット接続が必要です。
- 生成されるバイトコードは Java 8 に対応しています。
- Universal Jar をビルドします：

```bash
./gradlew clean build
```

Windows では `gradlew.bat clean build` を使用します。

- `build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar` のみをインストールします。`dev` または `dev-shadow` の付いたファイルは開発用です。
- テストを実行します：`./gradlew test`。

## ライセンス

MITNC-1.0 — [LICENSE](LICENSE) を参照してください。

jar に同梱されているサードパーティコンポーネントとそのライセンスは [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) に記載されています。
