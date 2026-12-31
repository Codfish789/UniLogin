# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 用途

UniLogin 是一款適用於 Minecraft Java 版 1.6.4（Forge 9.11.1.1345）的伺服器權威型登入與註冊模組。它會讓所有未認證或未註冊的玩家保持鎖定，直到其完成註冊或登入，從而保護離線模式與混合認證伺服器免受未經授權的遊玩。

**Forge 1.6.4 版 UniLogin 僅需安裝在伺服器端。** 玩家仍須使用與伺服器相符的 Forge/FML 用戶端，純原版用戶端無法連線。此版本沒有 UniLogin 用戶端 GUI，玩家透過聊天指令註冊和登入，提醒也會顯示在聊天欄中。

- 使用 `/register <password> <confirm>` 註冊，以 `/login <password>` 或 `/l <password>` 登入。執行 `/logout` 可重新鎖定工作階段。
- 伺服器儲存密碼的 `bcrypt-sha256` 加鹽雜湊值。
- 可設定的玩家隔離、嘗試次數上限、認證逾時、帳戶/IP 暫時封禁、IP 工作階段、稽核日誌、在地化以及管理指令。
- 版本：Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · 模組版本 1.0.0。
- [下載](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

安裝前，請核對 JAR 檔的 SHA-256 是否與附件 `SHA256SUMS.txt` 中的值相同。升級前請先關閉伺服器，並一併備份世界存檔、設定與資料庫。

專用伺服器啟用 `online-mode=true` 時，UniLogin 預設會略過自身的登入驗證。請保留 `server.properties` 中的這項設定。如需額外驗證密碼，首次啟動後在 `config/unilogin/config.json` 中將 `auth.enableInOnlineMode` 設為 `true`。1.6.4 Forge 使用聊天指令驗證，`premium.policy` 不會生效。

## 使用方式

### 安裝

1. 安裝 Minecraft 1.6.4 與 Forge 9.11.1.1345。
2. 將 `UniLogin-1.0.0-1.6.4-Forge.jar` 放入伺服器的 `mods/` 目錄。
3. 啟動伺服器。首次啟動時，UniLogin 會在 `config/unilogin/` 下建立其設定與資料庫。

### 首次連線

此版本僅支援 `lockdown`。玩家留在原本的世界並維持原有的遊戲模式，通過認證前無法移動、互動或開啟容器。即使設為 `void`，也會退回 `lockdown`。

- 在聊天中註冊：`/register <password> <confirm>`。
- 在聊天中登入：`/login <password>`（別名：`/l <password>`）。
- `/logout` 會讓玩家回到鎖定狀態。
- 預設認證逾時為 60 秒，預設嘗試次數上限為 3。

### 指令

| 指令 | 說明 |
|---|---|
| `/register <password> <confirm>` | 建立帳戶並登入。 |
| `/login <password>`, `/l <password>` | 使用密碼登入。 |
| `/logout` | 登出並回到鎖定狀態。 |
| `/changepassword <old> <new>` | 變更帳戶密碼。 |
| `/unregister <password>` | 啟用自助刪除功能後，刪除自己的帳戶。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | 管理員指令，可由主控台、RCON 或通過認證的伺服器管理員執行。 |

- 密碼長度為 6–64 個字元，可包含字母、數字以及 `_ . - ! @ # % ^ & * + = ?`。密碼不得與使用者名稱相同，也不得位於內建的常見密碼清單中。
- 設定：`config/unilogin/config.json`。其中涵蓋認證逾時與嘗試次數、隔離模式、提醒的顯示與間隔、儲存、封禁、工作階段、在地化及相關選項。重新啟動伺服器或執行 `/unilogin reload` 以套用支援的變更。
- 儲存：預設在 `config/unilogin/` 下使用 SQLite；也可透過設定使用 H2、MySQL/MariaDB 與 PostgreSQL。
- 直接連線時，請將 `proxy.mode` 設為 `NONE`。UniLogin 尚未實作 `BUNGEE` 和 `VELOCITY` 的 IP 轉送功能。在這兩種模式下，伺服器不會將代理伺服器位址視為玩家的真實 IP，並會停用 IP 工作階段、IP 封鎖及每個 IP 的註冊數量限制。
- 此分支內含 **H2 2.1.214**。升級或更換載入器前，請先關閉伺服器並備份資料庫。請確認 H2 引擎版本、檔案格式及 JAR 內的類別名稱是否相容。即使 H2 版本相同，類別名稱也可能不同。若不相容，請在原版本中使用原本的 JAR，從資料庫副本匯出 SQL，再匯入目標版本的新資料庫。請勿覆寫原始檔案。

## 運作原理

- 相容於 Protocol 1 的用戶端會使用 RSA-2048 OAEP-SHA-256 和 AES-128-GCM 保護透過 `unilogin` 傳送的驗證請求。聊天指令不使用這層加密。
- 鎖定期間，伺服器會隱藏玩家清單中其他玩家的項目與計分板資料。通過認證後，伺服器會重新同步該玩家有權查看的資訊。UniLogin 會捨棄鎖定期間傳給該玩家的公開聊天與私人訊息。通過認證後，玩家只會收到新訊息。
- 本版本採用 Schema 1 和 API 1.0.0。Minecraft 1.6.4 沒有玩家 UUID，帳戶以小寫使用者名稱識別，不支援 `binduuid` 和 `migrate` 指令。

## 建置

- 請用 **JDK 25** 執行專案隨附的 Gradle Wrapper（Gradle 9.5.0）。首次建置需要連上網路以下載相依套件。
- 編譯時使用 **JDK 8**。
- 建置 Universal Jar：

```bash
./gradlew clean build
```

在 Windows 上使用 `gradlew.bat clean build`。

- 請只安裝 `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`。標有 `dev` 或 `dev-shadow` 的檔案僅供開發使用。
- 使用 `./gradlew test` 執行測試。

## 授權條款

MITNC-1.0 —— 請參見 [LICENSE](LICENSE)。

jar 中隨附的第三方元件及其授權條款列於 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
