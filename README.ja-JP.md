# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **日本語** · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 目的

UniLogin は、Minecraft Java Edition 1.6.4（Forge 9.11.1.1345）向けのサーバー権威型ログイン・登録 MOD です。認証または登録が完了するまで、未認証・未登録のプレイヤーをすべてロック状態に保ち、オフラインモードや混在認証のサーバーを不正なプレイから保護します。

**Forge 1.6.4 版の UniLogin はサーバーにのみ導入します。** プレイヤーにはサーバーと互換性のある Forge/FML クライアントが必要です。バニラのクライアントでは接続できません。UniLogin のクライアント GUI はありません。登録とログインにはチャットコマンドを使い、リマインダーもチャットに表示されます。

- `/register <password> <confirm>` で登録し、`/login <password>` または `/l <password>` でログインします。`/logout` で再びロックされます。
- サーバーはパスワードをソルト付きの `bcrypt-sha256` ハッシュとして保存します。
- 設定可能なプレイヤー隔離、試行回数上限、認証タイムアウト、アカウント/IP の一時 BAN、IP セッション、監査ログ、ローカライズ、管理コマンド。
- バージョン：Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · Mod バージョン 1.0.0。
- [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

導入前に JAR の SHA-256 が添付の `SHA256SUMS.txt` の値と一致することを確認してください。更新前にはサーバーを停止し、ワールド、設定、データベースをまとめてバックアップしてください。

専用サーバーで `online-mode=true` の場合、既定では UniLogin のログイン認証を省略します。`server.properties` のこの設定は変更しないでください。追加のパスワードを求めるには、初回起動後に `config/unilogin/config.json` で `auth.enableInOnlineMode` を `true` に設定します。Forge 1.6.4 ではチャットコマンドで認証し、`premium.policy` は使用しません。

## 使い方

### インストール

1. Minecraft 1.6.4 と Forge 9.11.1.1345 をインストールします。
2. `UniLogin-1.0.0-1.6.4-Forge.jar` をサーバーの `mods/` ディレクトリに入れます。
3. サーバーを起動します。初回起動時、UniLogin は `config/unilogin/` 配下に設定とデータベースを作成します。

### 初回接続

このバージョンで使える隔離モードは `lockdown` のみです。プレイヤーは元のワールドとゲームモードのまま、認証が完了するまで移動、操作、コンテナの開閉ができません。`void` を指定しても `lockdown` が適用されます。

- チャットで登録：`/register <password> <confirm>`。
- チャットでログイン：`/login <password>`（エイリアス：`/l <password>`）。
- `/logout` でロック状態に戻ります。
- デフォルトの認証タイムアウトは 60 秒、デフォルトの試行回数上限は 3 です。

### コマンド

| コマンド | 説明 |
|---|---|
| `/register <password> <confirm>` | アカウントを作成してログインします。 |
| `/login <password>`, `/l <password>` | パスワードでログインします。 |
| `/logout` | ログアウトしてロック状態に戻ります。 |
| `/changepassword <old> <new>` | アカウントのパスワードを変更します。 |
| `/unregister <password>` | 自分でアカウントを削除できる設定の場合に、アカウントを削除します。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | コンソール、RCON、または認証済みのオペレーターが実行できる管理者コマンドです。 |

- パスワードは 6～64 文字で、英字、数字、および `_ . - ! @ # % ^ & * + = ?` を使用できます。パスワードはユーザー名と同じもの、または組み込みのよくあるパスワードリストにあるものは使用できません。
- 設定：`config/unilogin/config.json`。認証タイムアウトと試行回数、隔離モード、リマインダーの表示と間隔、ストレージ、BAN、セッション、ローカライズおよび関連オプションを扱います。対応する変更を適用するには、サーバーを再起動するか `/unilogin reload` を実行します。
- ストレージ：デフォルトでは `config/unilogin/` 配下の SQLite を使用します。設定により H2、MySQL/MariaDB、PostgreSQL もサポートします。
- 直接接続では `proxy.mode` を `NONE` に設定します。UniLogin は `BUNGEE` と `VELOCITY` の IP 転送に未対応です。どちらのモードでもプロキシのアドレスをプレイヤーの IP として扱わず、IP セッション、IP による接続禁止、IP ごとの登録数制限を無効にします。
- このビルドには **H2 2.1.214** が含まれています。アップグレードやローダーの変更前に、サーバーを停止してデータベースをバックアップしてください。H2 エンジンのバージョン、ファイル形式、JAR 内のクラス名に互換性があるか確認してください。同じ H2 バージョンでもクラス名が異なる場合があります。互換性がない場合は、元のバージョンと元の JAR を使ってデータベースのコピーから SQL をエクスポートし、移行先のバージョンで新しいデータベースにインポートしてください。元のファイルは上書きしないでください。

## 動作の仕組み

- Protocol 1 対応のクライアントは、`unilogin` で送る認証リクエストを RSA-2048 OAEP-SHA-256 と AES-128-GCM で保護します。チャットコマンドにはこの暗号化は適用されません。
- ロック中は、プレイヤーリストにある他のプレイヤーの項目とスコアボードのデータが非表示になります。認証後、サーバーはそのプレイヤーが閲覧できる情報を再同期します。UniLogin は、ロック中のプレイヤー宛ての公開チャットとプライベートメッセージを破棄します。認証後に届くのは新しいメッセージだけです。
- このバージョンは Schema 1 と API 1.0.0 を使用します。Minecraft 1.6.4 にはプレイヤー UUID がないため、アカウントは小文字に変換したユーザー名で識別します。`binduuid` と `migrate` は使えません。

## ビルド

- 同梱の Gradle 9.5.0 ラッパーを **JDK 25** で実行します。初回ビルドには依存関係のダウンロード用にインターネット接続が必要です。
- コンパイルには **JDK 8** を使用します。
- Universal Jar をビルドします：

```bash
./gradlew clean build
```

Windows では `gradlew.bat clean build` を使用します。

- `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` のみをインストールします。`dev` または `dev-shadow` の付いたファイルは開発用です。
- テストを実行します：`./gradlew test`。

## ライセンス

MITNC-1.0 — [LICENSE](LICENSE) を参照してください。

jar に同梱されているサードパーティコンポーネントとそのライセンスは [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) に記載されています。
