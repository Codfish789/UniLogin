# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 用途

UniLogin 是一款適用於 Minecraft Java 版 1.6.4（Forge 9.11.1.1345）的伺服器權威型登入與註冊模組。它會讓所有未認證或未註冊的玩家保持鎖定，直到其完成註冊或登入，從而保護離線模式與混合認證伺服器免受未經授權的遊玩。

同一個 Universal Jar 安裝在伺服器端，並可選擇安裝到用戶端。用戶端附加元件是可選的：原版用戶端完全可以透過聊天指令完成認證。

- 透過聊天指令或可選的遊戲內 GUI 完成註冊與登入。
- 加密的認證協定；密碼僅以加鹽雜湊形式儲存。
- 可設定的玩家隔離、嘗試次數上限、認證逾時、帳戶/IP 暫時封禁、IP 工作階段、稽核日誌、在地化以及管理指令。
- 版本：Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · 模組版本 1.0.0。
- 產物：`UniLogin-1.0.0-1.6.4-Forge.jar`。

## 使用方式

### 安裝

1. 安裝 Minecraft 1.6.4 與 Forge 9.11.1.1345。
2. 將 `UniLogin-1.0.0-1.6.4-Forge.jar` 放入伺服器的 `mods/` 目錄。這單一檔案即同時是伺服器與用戶端的建置。
3. 若需使用可選的登入 GUI，請將同一個 jar 也放入用戶端的 `mods/` 目錄。
4. 啟動伺服器。首次啟動時，UniLogin 會在 `config/unilogin/` 下建立其設定與資料庫。

此分支僅包含伺服器端：沒有用戶端 GUI。請使用聊天指令進行註冊與登入；此版本中伺服器會傳送以聊天為基礎的提醒。

### 首次連線

預設隔離模式為 `lockdown`：玩家會留在原來的位置與遊戲模式，在完成認證前無法移動或互動。此 Minecraft 版本不提供 `void`（不支援資料包自訂維度）；即使明確設定為 `void`，也會退回至 `lockdown`。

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
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 管理員指令（預設權限等級為 4）。 |

- 密碼長度為 6–64 個字元，可包含字母、數字以及 `_ . - ! @ # % ^ & * + = ?`。密碼不得與使用者名稱相同，也不得位於內建的常見密碼清單中。
- 設定：`config/unilogin/config.json`。其中涵蓋認證逾時與嘗試次數、隔離模式、提醒的顯示與間隔、儲存、封禁、工作階段、在地化及相關選項。重新啟動伺服器或執行 `/unilogin reload` 以套用支援的變更。
- 儲存：預設在 `config/unilogin/` 下使用 SQLite；也可透過設定使用 H2、MySQL/MariaDB 與 PostgreSQL。

## 運作原理

- **伺服器權威。** 帳戶狀態、挑戰、截止時間、嘗試計數器與封禁均保存在伺服器端。用戶端 GUI 僅用於顯示；伺服器從不信任用戶端提供的「已認證」旗標。
- **加密交換。** 原版加入流程完成後，伺服器透過 `unilogin:auth` 自訂負載傳送加密挑戰。用戶端以受 RSA-2048 OAEP-SHA-256 與 AES-128-GCM 保護的請求回應；請求 ID、關聯資料與一次性隨機數可防止重播。密碼以 `bcrypt-sha256` 雜湊儲存。
- **隔離。** 未認證玩家會在正常遊戲開始前被鎖定。在 `void` 模式下，模組使用純資料包維度（`unilogin:void`；不進行 Java 維度註冊），將玩家以 SPECTATOR 模式置於私有錨點，並凍結其移動與互動。在 `lockdown` 模式下，玩家留在原來的位置與遊戲模式，所有移動、互動與容器存取均被封鎖。允許轉動滑鼠視角；任何位置偏移都會立即被拉回。
- **鎖定狀態下的隱私與復原。** 鎖定期間，其他玩家的 Tab 清單、計分板、隊伍與 Boss 血條中繼資料以及聊天都會被隱藏，畫面上會持續顯示標題/副標題/動作列提醒。認證完成後，原來的位置、遊戲模式與中繼資料會被還原；`/logout` 會再次將其隱藏。重新連線復原會將滯留在 void 中的玩家送回安全位置。
- **聊天與 GUI。** 伺服器透過聊天指令與在地化的原版標題/動作列訊息驅動同一流程。若安裝了用戶端附加元件，`/login gui` 會開啟登入畫面；否則聊天流程仍完全可用。
- **相容性。** 對於同一 Minecraft 版本，Forge、Fabric 與 NeoForge 建置（若提供）共用 Protocol 1、Schema 1 與 API 1.0.0，因此同一組帳戶與資料庫可跨載入器使用。不同 Minecraft 版本之間無法在協定層互通。用戶端附加元件必須與伺服器的 Minecraft 版本及載入器相符。

## 建置

- 需求：**JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**、儲存庫中包含的 Gradle wrapper（Gradle 9.5.0），以及首次建置時下載 Minecraft/載入器相依性所需的網路存取。
- 建置 Universal Jar：

```bash
./gradlew clean build
```

在 Windows 上使用 `gradlew.bat clean build`。

- 結果：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` —— 唯一的產物，即同時用於伺服器與用戶端的 Universal Jar。
- 使用 `./gradlew test` 執行測試。

## 授權條款

MITNC-1.0 —— 請參見 [LICENSE](LICENSE)。

jar 中隨附的第三方元件及其授權條款列於 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
