# UniLogin — Minecraft 1.21.11 Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 用途

UniLogin 是一款適用於 Minecraft Java 版 1.21.11（Fabric 0.20.1）的伺服器權威型登入與註冊模組。它會讓所有未認證或未註冊的玩家保持鎖定，直到其完成註冊或登入，從而保護離線模式與混合認證伺服器免受未經授權的遊玩。

在伺服器端安裝 Universal Jar 後，玩家無需在用戶端安裝 UniLogin 即可使用聊天指令完成認證。

- 透過聊天指令或可選的遊戲內 GUI 完成註冊與登入。
- 伺服器儲存密碼的 `bcrypt-sha256` 加鹽雜湊值。
- 可設定的玩家隔離、嘗試次數上限、認證逾時、帳戶/IP 暫時封禁、IP 工作階段、稽核日誌、在地化以及管理指令。
- 版本：Minecraft 1.21.11 · Fabric 0.20.1 · Java 21 · 模組版本 1.0.0。
- [下載](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-Fabric) · [`UniLogin-1.0.0-1.21.11-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/UniLogin-1.0.0-1.21.11-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/SHA256SUMS.txt)

安裝前，請核對 JAR 檔的 SHA-256 是否與附件 `SHA256SUMS.txt` 中的值相同。升級前請先關閉伺服器，並一併備份世界存檔、設定與資料庫。

專用伺服器啟用 `online-mode=true` 時，UniLogin 預設會略過自身的登入驗證。請保留 `server.properties` 中的這項設定。如需額外驗證密碼，首次啟動後在 `config/unilogin/config.json` 中將 `auth.enableInOnlineMode` 設為 `true`。同時將 `premium.policy` 從預設的 `"PREMIUM_AUTO_PASS"` 改為 `"REQUIRE_ALL"`。

## 使用方式

### 安裝

1. 安裝 Minecraft 1.21.11 與 Fabric 0.20.1。安裝 UniLogin 的伺服器或用戶端也必須安裝相容的 Fabric API。
2. 將 `UniLogin-1.0.0-1.21.11-Fabric.jar` 放入伺服器的 `mods/` 目錄。
3. 若需使用可選的登入 GUI，請將同一個 jar 也放入用戶端的 `mods/` 目錄。
4. 啟動伺服器。首次啟動時，UniLogin 會在 `config/unilogin/` 下建立其設定與資料庫。

安裝用戶端附加元件後，伺服器要求時會顯示登入畫面；未安裝用戶端附加元件時，聊天指令仍完全可用。

> 啟用 **記住密碼** 後，用戶端會將密碼以可逆混淆的方式儲存在 `config/unilogin/client.json` 中。任何能讀取此檔案的人都能還原密碼。請勿在共用電腦上啟用此選項。

### 首次連線

預設隔離模式為 `void`：玩家會被移動到 `unilogin:void` 資料包維度，並處於 SPECTATOR 模式，在完成認證前無法移動或互動。`lockdown` 可作為明確的替代模式使用。

- 在聊天中註冊：`/register <password> <confirm>`。
- 在聊天中登入：`/login <password>`（別名：`/l <password>`）。
- 安裝用戶端附加元件後，`/login gui`（或提示）會開啟登入畫面。該畫面可切換至聊天指令，或中斷連線。
- 認證成功後，玩家會回到原來的位置與遊戲模式，並可正常移動與互動。
- `/logout` 會讓玩家回到鎖定狀態。
- 預設認證逾時為 60 秒，預設嘗試次數上限為 3。

### 指令

| 指令 | 說明 |
|---|---|
| `/register <password> <confirm>` | 建立帳戶並登入。 |
| `/login <password>`, `/l <password>` | 使用密碼登入。 |
| `/login gui`, `/unilogin gui` | 開啟登入畫面（需要用戶端附加元件）。 |
| `/logout` | 登出並回到鎖定狀態。 |
| `/changepassword <old> <new>` | 變更帳戶密碼。 |
| `/unregister <password>` | 啟用自助刪除功能後，刪除自己的帳戶。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 管理員指令（預設權限等級為 4）。 |

- 密碼長度為 6–64 個字元，可包含字母、數字以及 `_ . - ! @ # % ^ & * + = ?`。密碼不得與使用者名稱相同，也不得位於內建的常見密碼清單中。
- 設定：`config/unilogin/config.json`。其中涵蓋認證逾時與嘗試次數、隔離模式、提醒的顯示與間隔、儲存、封禁、工作階段、在地化及相關選項。重新啟動伺服器或執行 `/unilogin reload` 以套用支援的變更。
- 儲存：預設在 `config/unilogin/` 下使用 SQLite；也可透過設定使用 H2、MySQL/MariaDB 與 PostgreSQL。
- 直接連線時，請將 `proxy.mode` 設為 `NONE`。UniLogin 尚未實作 `BUNGEE` 和 `VELOCITY` 的 IP 轉送功能。在這兩種模式下，伺服器不會將代理伺服器位址視為玩家的真實 IP，並會停用 IP 工作階段、IP 封鎖及每個 IP 的註冊數量限制。
- 此分支內含 **H2 2.2.224**。升級或更換載入器前，請先關閉伺服器並備份資料庫。請確認 H2 引擎版本、檔案格式及 JAR 內的類別名稱是否相容。即使 H2 版本相同，類別名稱也可能不同。若不相容，請在原版本中使用原本的 JAR，從資料庫副本匯出 SQL，再匯入目標版本的新資料庫。請勿覆寫原始檔案。

## 運作原理

- **伺服器權威。** 帳戶狀態、挑戰、截止時間、嘗試計數器與封禁均保存在伺服器端。用戶端 GUI 僅用於顯示；伺服器從不信任用戶端提供的「已認證」旗標。
- 相容於 Protocol 1 的用戶端會使用 RSA-2048 OAEP-SHA-256 和 AES-128-GCM 保護透過 `unilogin:auth` 傳送的驗證請求。聊天指令不使用這層加密。
- **隔離。** 未認證玩家會在正常遊戲開始前被鎖定。在 `void` 模式下，模組使用純資料包維度（`unilogin:void`；不進行 Java 維度註冊），將玩家以 SPECTATOR 模式置於私有錨點，並凍結其移動與互動。在 `lockdown` 模式下，玩家留在原來的位置與遊戲模式，所有移動、互動與容器存取均被封鎖。允許轉動滑鼠視角；任何位置偏移都會立即被拉回。
- **鎖定狀態下的隱私與復原。** UniLogin 會捨棄鎖定期間傳給該玩家的公開聊天與私人訊息。通過認證後，玩家只會收到新訊息。鎖定期間，玩家看不到其他玩家的 Tab 清單項目、計分板、隊伍與 Boss 血條資訊，畫面上會持續顯示標題、副標題與動作列提醒。認證完成後，原來的位置、遊戲模式與中繼資料會被還原；`/logout` 會再次將其隱藏。重新連線復原會將滯留在 void 中的玩家送回安全位置。
- **聊天與 GUI。** 伺服器透過聊天指令與在地化的原版標題/動作列訊息驅動同一流程。若安裝了用戶端附加元件，`/login gui` 會開啟登入畫面；否則聊天流程仍完全可用。
- 同一 Minecraft 版本的各載入器分支共用 Protocol 1、Schema 1 和 API 1.0.0。沿用現有資料前，請核對資料庫類型、資料表結構和檔案格式。如需安裝用戶端元件，請選擇與伺服器端相同的 Minecraft 版本和載入器。

## 建置

- 請用 **JDK 25** 執行專案隨附的 Gradle Wrapper（Gradle 9.9.4）。首次建置需要連上網路以下載相依套件。
- 編譯時使用 **JDK 21**。
- 建置 Universal Jar：

```bash
./gradlew clean build
```

在 Windows 上使用 `gradlew.bat clean build`。

- 請只安裝 `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`。標有 `dev` 或 `dev-shadow` 的檔案僅供開發使用。
- 使用 `./gradlew test` 執行測試。

## 授權條款

MITNC-1.0 —— 請參見 [LICENSE](LICENSE)。

jar 中隨附的第三方元件及其授權條款列於 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
