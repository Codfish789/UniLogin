# UniLogin

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **日本語** · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 目的

UniLogin は、Minecraft Java Edition 向けのサーバー権威型ログイン・登録 MOD ファミリーです。認証または登録が完了するまで、未認証・未登録のプレイヤーをすべてロック状態に保ち、オフラインモードや混在認証のサーバーを不正なプレイから保護します。

Minecraft のバージョンと MOD ローダーの組み合わせごとに専用のブランチがあります。下の一覧から利用するプロジェクトを選び、ソースコード、導入手順、ダウンロード先を確認してください。

## 使い方

### 対応プロジェクト

- Minecraft 1.6.4 — Forge ([`1.6.4-Forge`](https://github.com/Codfish789/UniLogin/blob/1.6.4-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge))
- Minecraft 1.7.10 — Forge ([`1.7.10-Forge`](https://github.com/Codfish789/UniLogin/blob/1.7.10-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.7.10-Forge))
- Minecraft 1.8.9 — Forge ([`1.8.9-Forge`](https://github.com/Codfish789/UniLogin/blob/1.8.9-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.8.9-Forge))
- Minecraft 1.9.4 — Forge ([`1.9.4-Forge`](https://github.com/Codfish789/UniLogin/blob/1.9.4-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.9.4-Forge))
- Minecraft 1.10.2 — Forge ([`1.10.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.10.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.10.2-Forge))
- Minecraft 1.11.2 — Forge ([`1.11.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.11.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.11.2-Forge))
- Minecraft 1.12.2 — Forge ([`1.12.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.12.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.12.2-Forge))
- Minecraft 1.13.2 — Forge ([`1.13.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.13.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.13.2-Forge)), Legacy Fabric ([`1.13.2-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.13.2-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.13.2-Fabric))
- Minecraft 1.14.4 — Forge ([`1.14.4-Forge`](https://github.com/Codfish789/UniLogin/blob/1.14.4-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.14.4-Forge))
- Minecraft 1.15.2 — Forge ([`1.15.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.15.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.15.2-Forge))
- Minecraft 1.16.5 — Forge ([`1.16.5-Forge`](https://github.com/Codfish789/UniLogin/blob/1.16.5-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.16.5-Forge)), Fabric ([`1.16.5-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.16.5-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.16.5-Fabric))
- Minecraft 1.17.1 — Forge ([`1.17.1-Forge`](https://github.com/Codfish789/UniLogin/blob/1.17.1-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.17.1-Forge)), Fabric ([`1.17.1-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.17.1-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.17.1-Fabric))
- Minecraft 1.18.2 — Forge ([`1.18.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.18.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.18.2-Forge)), Fabric ([`1.18.2-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.18.2-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.18.2-Fabric))
- Minecraft 1.19.4 — Forge ([`1.19.4-Forge`](https://github.com/Codfish789/UniLogin/blob/1.19.4-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.19.4-Forge)), Fabric ([`1.19.4-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.19.4-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.19.4-Fabric))
- Minecraft 1.20.1 — Forge ([`1.20.1-Forge`](https://github.com/Codfish789/UniLogin/blob/1.20.1-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.1-Forge)), NeoForge ([`1.20.1-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.20.1-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.1-NeoForge)), Fabric ([`1.20.1-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.20.1-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.1-Fabric))
- Minecraft 1.20.2 — Forge ([`1.20.2-Forge`](https://github.com/Codfish789/UniLogin/blob/1.20.2-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.2-Forge)), NeoForge ([`1.20.2-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.20.2-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.2-NeoForge)), Fabric ([`1.20.2-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.20.2-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.2-Fabric))
- Minecraft 1.20.4 — Forge ([`1.20.4-Forge`](https://github.com/Codfish789/UniLogin/blob/1.20.4-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.4-Forge)), NeoForge ([`1.20.4-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.20.4-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.4-NeoForge)), Fabric ([`1.20.4-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.20.4-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.4-Fabric))
- Minecraft 1.20.6 — Forge ([`1.20.6-Forge`](https://github.com/Codfish789/UniLogin/blob/1.20.6-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.6-Forge)), NeoForge ([`1.20.6-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.20.6-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.6-NeoForge)), Fabric ([`1.20.6-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.20.6-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.20.6-Fabric))
- Minecraft 1.21.1 — Forge ([`1.21.1-Forge`](https://github.com/Codfish789/UniLogin/blob/1.21.1-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.21.1-Forge)), NeoForge ([`1.21.1-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.21.1-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.21.1-NeoForge)), Fabric ([`1.21.1-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.21.1-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.21.1-Fabric))
- Minecraft 1.21.11 — NeoForge ([`1.21.11-NeoForge`](https://github.com/Codfish789/UniLogin/blob/1.21.11-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-NeoForge)), Fabric ([`1.21.11-Fabric`](https://github.com/Codfish789/UniLogin/blob/1.21.11-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-Fabric))
- Minecraft 26.4.1 — Forge ([`26.4.1-Forge`](https://github.com/Codfish789/UniLogin/blob/26.4.1-Forge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/26.4.1-Forge)), NeoForge ([`26.4.1-NeoForge`](https://github.com/Codfish789/UniLogin/blob/26.4.1-NeoForge/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/26.4.1-NeoForge)), Fabric ([`26.4.1-Fabric`](https://github.com/Codfish789/UniLogin/blob/26.4.1-Fabric/README.ja-JP.md) · [ダウンロード](https://github.com/Codfish789/UniLogin/releases/tag/26.4.1-Fabric))

### インストール

導入前に JAR の SHA-256 が添付の `SHA256SUMS.txt` の値と一致することを確認してください。更新前にはサーバーを停止し、ワールド、設定、データベースをまとめてバックアップしてください。

専用サーバーで `online-mode=true` の場合、既定では UniLogin のログイン認証を省略します。`server.properties` のこの設定は変更しないでください。追加のパスワードを求めるには、初回起動後に `config/unilogin/config.json` で `auth.enableInOnlineMode` を `true` に設定します。さらに `premium.policy` を既定の `"PREMIUM_AUTO_PASS"` から `"REQUIRE_ALL"` に変更します。Forge 1.6.4 では `auth.enableInOnlineMode` の設定だけが必要で、`premium.policy` は使用しません。

- `UniLogin-1.0.0-<version>-<loader>.jar` をサーバーの `mods/` ディレクトリに入れます。
- 1.16.5 以降の Fabric 版には、対応する Fabric API も必要です。
- **Forge 1.6.4 版の UniLogin はサーバーにのみ導入します。** プレイヤーにはサーバーと互換性のある Forge/FML クライアントが必要です。バニラのクライアントでは接続できません。UniLogin のクライアント GUI はありません。登録とログインにはチャットコマンドを使い、リマインダーもチャットに表示されます。
- 1.7.10 以降では、クライアントにも同じ jar を入れると、`/login gui` でログイン画面を開けます。
- `/register <password> <confirm>` で登録し、`/login <password>` または `/l <password>` でログインします。`/logout` で再びロックされます。
- 管理者は `/unilogin` でアカウントを管理できます。
- デフォルトの認証タイムアウトは 60 秒、デフォルトの試行回数上限は 3 です。
- 隔離：Minecraft 1.16.5 以降では `void` がデフォルトです（`unilogin:void` データパックディメンション内でスペクテイターとして凍結）。データパックのカスタムディメンションがない旧バージョンでは `lockdown` を使用します（元のワールドのその場でロック）。
- インストール、設定、コマンド、バージョン固有の注意事項については、選択したプロジェクトの README を参照してください。

## 動作の仕組み

- 同じ Minecraft バージョンの各ローダー版は Protocol 1、Schema 1、API 1.0.0 を共有します。既存のデータを引き継ぐ前に、データベースの種類、スキーマ、ファイル形式を確認してください。クライアント用アドオンを使う場合は、サーバーと同じ Minecraft バージョンとローダーを選んでください。
- **サーバー権威。** アカウント状態、チャレンジ、期限、試行カウンター、BAN はサーバー側にあります。クライアント GUI は表示のみを担当し、クライアントが提示する「認証済み」フラグは決して信用されません。
- Protocol 1 対応のクライアントは、`unilogin:auth` (1.6.4 Forge — `unilogin`) で送る認証リクエストを RSA-2048 OAEP-SHA-256 と AES-128-GCM で保護します。チャットコマンドにはこの暗号化は適用されません。
- サーバーはパスワードをソルト付きの `bcrypt-sha256` ハッシュとして保存します。
- **パスワードを記憶する**を有効にすると、クライアントはパスワードを可逆的に難読化して `config/unilogin/client.json` に保存します。このファイルを読める人はパスワードを復元できます。共有パソコンでは無効のままにしてください。
- **隔離とプライバシー。** 未認証のプレイヤーは通常のプレイが始まる前に凍結されます。`void` では純粋なデータパックディメンション内のスペクテイターとして、`lockdown` では移動、操作、コンテナへのアクセスをブロックされた状態でその場に留まります。ロック中は、他のプレイヤーのタブリストの項目、スコアボード、チーム、ボスバーの情報が非表示になります。認証後、サーバーはそのプレイヤーが閲覧できる情報を再同期します。UniLogin は、ロック中のプレイヤー宛ての公開チャットとプライベートメッセージを破棄します。認証後に届くのは新しいメッセージだけです。`void` は Java のディメンション登録を伴わず、データパックの JSON のみで定義されます。
- Minecraft 1.7.10 にはタイトルやアクションバー用の標準パケットがありません。UniLogin を入れていないクライアントにはチャットでリマインダーが届きます。導入済みのクライアントでは HUD にも表示できます。
- **ストレージと運用。** デフォルトのバックエンドは SQLite です。設定により H2、MySQL/MariaDB、PostgreSQL もサポートします。この MOD はほかに、アカウント/IP の一時 BAN、IP セッション、監査ログ、設定可能なリマインダー、読み取り専用 API も提供します。
- 直接接続では `proxy.mode` を `NONE` に設定します。UniLogin は `BUNGEE` と `VELOCITY` の IP 転送に未対応です。どちらのモードでもプロキシのアドレスをプレイヤーの IP として扱わず、IP セッション、IP による接続禁止、IP ごとの登録数制限を無効にします。
- アップグレードやローダーの変更前に、サーバーを停止してデータベースをバックアップしてください。H2 エンジンのバージョン、ファイル形式、JAR 内のクラス名に互換性があるか確認してください。同じ H2 バージョンでもクラス名が異なる場合があります。互換性がない場合は、元のバージョンと元の JAR を使ってデータベースのコピーから SQL をエクスポートし、移行先のバージョンで新しいデータベースにインポートしてください。元のファイルは上書きしないでください。

## ビルド

- 選択したプロジェクトのブランチをチェックアウトし、同梱の Gradle ラッパーでビルドします：

```bash
./gradlew clean build
```

Windows では `gradlew.bat clean build` を使用します。

- `build/libs/UniLogin-1.0.0-<version>-<loader>.jar` のみをインストールします。`dev` または `dev-shadow` の付いたファイルは開発用です。
- 要件はプロジェクトによって異なります（JDK 8、17、21、25 のいずれか。同梱の Gradle ラッパーと初回ビルド時のネットワークアクセスが必要です）。正確なツールチェーンについてはプロジェクトの README を参照してください。
- テストを実行します：`./gradlew test`。

## ライセンス

MITNC-1.0 — [LICENSE](LICENSE) を参照してください。個々のプロジェクトはサードパーティコンポーネントを同梱している場合があります。それらは存在する場合、プロジェクトの `THIRD_PARTY_NOTICES.md` に記載されています。
