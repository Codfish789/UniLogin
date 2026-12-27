# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · **Deutsch** · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Zweck

UniLogin ist eine serverautoritative Mod für Anmeldung und Registrierung für Minecraft Java Edition 1.6.4 auf Forge 9.11.1.1345. Sie hält jeden nicht authentifizierten oder nicht registrierten Spieler gesperrt, bis er die Registrierung oder Anmeldung abschließt, und schützt so Server im Offline-Modus sowie Server mit gemischter Authentifizierung vor unbefugtem Spielen.

Dasselbe Universal Jar wird auf dem Server und optional auch auf dem Client installiert. Das Client-Add-on ist optional: Vanilla-Clients können sich vollständig über Chat-Befehle authentifizieren.

- Registrierung und Anmeldung über Chat-Befehle oder eine optionale In-Game-GUI.
- Verschlüsseltes Authentifizierungsprotokoll; Passwörter werden nur als gesalzene Hashes gespeichert.
- Konfigurierbare Spielerisolierung, Versuchslimits, Authentifizierungs-Timeout, zeitlich begrenzte Konten-/IP-Sperren, IP-Sitzungen, Audit-Logging, Lokalisierung und Administrationsbefehle.
- Version: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · Mod-Version 1.0.0.
- Artefakt: `UniLogin-1.0.0-1.6.4-Forge.jar`.

## Verwendung

### Installation

1. Installiere Minecraft 1.6.4 mit Forge 9.11.1.1345.
2. Lege `UniLogin-1.0.0-1.6.4-Forge.jar` in das Verzeichnis `mods/` des Servers. Diese einzelne Datei ist sowohl der Server- als auch der Client-Build.
3. Wenn du die optionale Anmelde-GUI nutzen möchtest, lege dasselbe Jar auch in das Verzeichnis `mods/` des Clients.
4. Starte den Server. Beim ersten Start erstellt UniLogin seine Konfiguration und Datenbank unter `config/unilogin/`.

Dieser Branch ist ausschließlich serverseitig: Es gibt keine Client-GUI. Verwende Chat-Befehle für Registrierung und Anmeldung; der Server sendet in dieser Version chatbasierte Erinnerungen.

### Erste Verbindung

Der standardmäßige Isolierungsmodus ist `lockdown`: Der Spieler bleibt an seiner ursprünglichen Position und in seinem ursprünglichen Spielmodus und kann sich bis zur Authentifizierung weder bewegen noch interagieren. `void` ist in dieser Minecraft-Version nicht verfügbar (es gibt keine Unterstützung für benutzerdefinierte Dimensionen über Datenpakete); eine ausdrückliche Einstellung `void` fällt auf `lockdown` zurück.

- Im Chat registrieren: `/register <password> <confirm>`.
- Im Chat anmelden: `/login <password>` (Alias: `/l <password>`).
- Mit installiertem Client-Add-on öffnet `/login gui` (oder die Aufforderung) den Anmeldebildschirm. Der Bildschirm kann zu Chat-Befehlen wechseln oder die Verbindung trennen.
- Nach erfolgreicher Authentifizierung kehrt der Spieler an seine ursprüngliche Position und in seinen ursprünglichen Spielmodus zurück und kann sich normal bewegen und interagieren.
- `/logout` versetzt den Spieler zurück in den gesperrten Zustand.
- Der standardmäßige Authentifizierungs-Timeout beträgt 60 Sekunden und das standardmäßige Versuchslimit 3.

### Befehle

| Befehl | Beschreibung |
|---|---|
| `/register <password> <confirm>` | Konto erstellen und anmelden. |
| `/login <password>`, `/l <password>` | Mit einem Passwort anmelden. |
| `/login gui`, `/unilogin gui` | Anmeldebildschirm öffnen (erfordert das Client-Add-on). |
| `/logout` | Abmelden und in den gesperrten Zustand zurückkehren. |
| `/changepassword <old> <new>` | Kontopasswort ändern. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Administrationsbefehle (standardmäßig Berechtigungsstufe 4). |

- Passwörter sind 6–64 Zeichen lang und dürfen Buchstaben, Ziffern und `_ . - ! @ # % ^ & * + = ?` enthalten. Ein Passwort darf nicht mit dem Benutzernamen übereinstimmen und nicht auf der integrierten Liste gängiger Passwörter stehen.
- Konfiguration: `config/unilogin/config.json`. Sie umfasst Authentifizierungs-Timeout und -Versuche, Isolierungsmodus, Anzeige und Intervall der Erinnerungen, Speicherung, Sperren, Sitzungen, Lokalisierung und verwandte Optionen. Starte den Server neu oder führe `/unilogin reload` aus, um unterstützte Änderungen anzuwenden.
- Speicherung: Standardmäßig wird SQLite unter `config/unilogin/` verwendet; H2, MySQL/MariaDB und PostgreSQL werden per Konfiguration unterstützt.

## Funktionsweise

- **Serverautorität.** Kontostatus, Challenges, Fristen, Versuchszähler und Sperren werden auf dem Server geführt. Die Client-GUI ist nur eine Ansicht; der Server vertraut niemals einem vom Client gelieferten „authentifiziert“-Flag.
- **Verschlüsselter Austausch.** Nach dem Vanilla-Beitritt sendet der Server eine verschlüsselte Challenge über die benutzerdefinierte Payload `unilogin:auth`. Der Client antwortet mit einer Anfrage, die durch RSA-2048 OAEP-SHA-256 und AES-128-GCM geschützt ist; Anforderungs-IDs, zugehörige Daten und Einmal-Nonces verhindern Replay-Angriffe. Passwörter werden als `bcrypt-sha256`-Hashes gespeichert.
- **Isolierung.** Nicht authentifizierte Spieler werden gesperrt, bevor das normale Spiel beginnt. Im Modus `void` verwendet die Mod eine reine Datenpaket-Dimension (`unilogin:void`; keine Java-Dimensionsregistrierung), versetzt den Spieler an einen privaten Ankerpunkt im SPECTATOR-Modus und friert Bewegung und Interaktion ein. Im Modus `lockdown` bleibt der Spieler an seiner ursprünglichen Position und in seinem ursprünglichen Spielmodus, während sämtliche Bewegung, Interaktion und Containerzugriffe blockiert werden. Das Umsehen mit der Maus ist erlaubt; jede Positionsabweichung wird sofort zurückgezogen.
- **Datenschutz und Wiederherstellung im gesperrten Zustand.** Während der Sperre werden Tab-Liste, Scoreboard-, Team- und Bossbar-Metadaten anderer Spieler sowie der Chat ausgeblendet, und der Bildschirm zeigt dauerhafte Titel-/Untertitel-/Actionbar-Erinnerungen. Nach der Authentifizierung werden ursprüngliche Position, Spielmodus und Metadaten wiederhergestellt; `/logout` blendet sie erneut aus. Die Wiederverbindungs-Wiederherstellung bringt Spieler, die in der Leere gestrandet sind, an einen sicheren Ort zurück.
- **Chat und GUI.** Der Server steuert denselben Ablauf über Chat-Befehle und lokalisierte Vanilla-Titel-/Actionbar-Nachrichten. Wenn das Client-Add-on installiert ist, öffnet `/login gui` den Anmeldebildschirm; andernfalls bleibt der Chat-Ablauf vollständig nutzbar.
- **Kompatibilität.** Für eine Minecraft-Version teilen sich die Forge-, Fabric- und NeoForge-Builds (sofern verfügbar) Protokoll 1, Schema 1 und API 1.0.0, sodass dieselben Konten und dieselbe Datenbank laderseitig übergreifend verwendet werden können. Unterschiedliche Minecraft-Versionen sind nicht drahtkompatibel. Das Client-Add-on muss zur Minecraft-Version und zum Loader des Servers passen.

## Build

- Voraussetzungen: **JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**, der im Repository enthaltene Gradle-Wrapper (Gradle 9.5.0) und Netzwerkzugriff beim ersten Build zum Herunterladen der Minecraft-/Loader-Abhängigkeiten.
- Universal Jar bauen:

```bash
./gradlew clean build
```

Unter Windows `gradlew.bat clean build` verwenden.

- Ergebnis: `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` — das einzige Artefakt. Es ist das Universal Jar für Server und Client.
- Tests mit `./gradlew test` ausführen.

## Lizenz

MITNC-1.0 — siehe [LICENSE](LICENSE).

Im Jar enthaltene Drittanbieter-Komponenten und ihre Lizenzen sind in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) aufgeführt.
