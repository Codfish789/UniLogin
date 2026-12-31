# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · **Deutsch** · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Zweck

UniLogin ist eine serverautoritative Mod für Anmeldung und Registrierung für Minecraft Java Edition 1.6.4 auf Forge 9.11.1.1345. Sie hält jeden nicht authentifizierten oder nicht registrierten Spieler gesperrt, bis er die Registrierung oder Anmeldung abschließt, und schützt so Server im Offline-Modus sowie Server mit gemischter Authentifizierung vor unbefugtem Spielen.

**UniLogin für Forge 1.6.4 wird nur auf dem Server installiert.** Spieler benötigen weiterhin einen passenden Forge/FML-Client. Mit einem unveränderten Minecraft-Client ist keine Verbindung möglich. UniLogin bietet hier keine grafische Oberfläche für den Client. Registrierung und Anmeldung erfolgen über Chatbefehle. Erinnerungen erscheinen im Chat.

- Registriere dich mit `/register <password> <confirm>` und melde dich mit `/login <password>` oder `/l <password>` an. `/logout` sperrt deine Sitzung wieder.
- Der Server speichert Passwörter als `bcrypt-sha256`-Hashes mit individuellem Salt.
- Konfigurierbare Spielerisolierung, Versuchslimits, Authentifizierungs-Timeout, zeitlich begrenzte Konten-/IP-Sperren, IP-Sitzungen, Audit-Logging, Lokalisierung und Administrationsbefehle.
- Version: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · Mod-Version 1.0.0.
- [Download](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

Vergleiche vor der Installation die SHA-256-Prüfsumme der JAR-Datei mit dem Wert in der beigefügten Datei `SHA256SUMS.txt`. Halte vor einem Upgrade den Server an und sichere die Welt, die Konfiguration und die Datenbank zusammen.

Auf dedizierten Servern mit `online-mode=true` überspringt UniLogin standardmäßig die eigene Anmeldung. Behalte diese Einstellung in `server.properties` bei. Für eine zusätzliche Passwortabfrage setze nach dem ersten Start in `config/unilogin/config.json` die Option `auth.enableInOnlineMode` auf `true`. Forge 1.6.4 verwendet Chatbefehle und ignoriert `premium.policy`.

## Verwendung

### Installation

1. Installiere Minecraft 1.6.4 mit Forge 9.11.1.1345.
2. Lege `UniLogin-1.0.0-1.6.4-Forge.jar` im Ordner `mods/` des Servers ab.
3. Starte den Server. Beim ersten Start erstellt UniLogin seine Konfiguration und Datenbank unter `config/unilogin/`.

### Erste Verbindung

Diese Version unterstützt nur `lockdown`. Spieler bleiben in ihrer bisherigen Welt und ihrem Spielmodus. Bis zur Anmeldung sind Bewegungen, Interaktionen und Zugriffe auf Behälter gesperrt. Auch bei der Einstellung `void` greift `lockdown`.

- Im Chat registrieren: `/register <password> <confirm>`.
- Im Chat anmelden: `/login <password>` (Alias: `/l <password>`).
- `/logout` versetzt den Spieler zurück in den gesperrten Zustand.
- Der standardmäßige Authentifizierungs-Timeout beträgt 60 Sekunden und das standardmäßige Versuchslimit 3.

### Befehle

| Befehl | Beschreibung |
|---|---|
| `/register <password> <confirm>` | Konto erstellen und anmelden. |
| `/login <password>`, `/l <password>` | Mit einem Passwort anmelden. |
| `/logout` | Abmelden und in den gesperrten Zustand zurückkehren. |
| `/changepassword <old> <new>` | Kontopasswort ändern. |
| `/unregister <password>` | Das eigene Konto löschen, sofern die Funktion aktiviert ist. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | Verwaltungsbefehle für Konsole, RCON und angemeldete Operatoren. |

- Passwörter sind 6–64 Zeichen lang und dürfen Buchstaben, Ziffern und `_ . - ! @ # % ^ & * + = ?` enthalten. Ein Passwort darf nicht mit dem Benutzernamen übereinstimmen und nicht auf der integrierten Liste gängiger Passwörter stehen.
- Konfiguration: `config/unilogin/config.json`. Sie umfasst Authentifizierungs-Timeout und -Versuche, Isolierungsmodus, Anzeige und Intervall der Erinnerungen, Speicherung, Sperren, Sitzungen, Lokalisierung und verwandte Optionen. Starte den Server neu oder führe `/unilogin reload` aus, um unterstützte Änderungen anzuwenden.
- Speicherung: Standardmäßig wird SQLite unter `config/unilogin/` verwendet; H2, MySQL/MariaDB und PostgreSQL werden per Konfiguration unterstützt.
- Verwende bei direkten Verbindungen `NONE` für `proxy.mode`. UniLogin unterstützt die IP-Weiterleitung für `BUNGEE` und `VELOCITY` noch nicht. In beiden Modi erkennt der Server die Proxy-Adresse nicht als Spieler-IP an und deaktiviert IP-Sitzungen, IP-Sperren und Registrierungslimits pro IP.
- Diese Version enthält **H2 2.1.214**. Stoppe vor einem Upgrade oder einem Wechsel des Modloaders den Server und sichere die Datenbank. Prüfe, ob die Version der H2-Engine, das Dateiformat und die Klassennamen in den JAR-Dateien kompatibel sind. Auch bei gleicher H2-Version können die Klassennamen abweichen. Bei Inkompatibilitäten nutze die bisherige Version und die ursprüngliche JAR-Datei für einen SQL-Export aus einer Kopie der Datenbank. Importiere die SQL-Datei in eine neue Datenbank der Zielversion. Überschreibe die Originaldateien nicht.

## Funktionsweise

- Mit Protokoll 1 schützen Clients Anmeldeanfragen auf `unilogin` durch RSA-2048 OAEP-SHA-256 und AES-128-GCM. Diese Verschlüsselung gilt nicht für Chatbefehle.
- Während der Sperre blendet der Server die Einträge anderer Spieler in der Spielerliste und ihre Anzeigetafeldaten aus. Nach der Anmeldung synchronisiert er die für den Spieler sichtbaren Daten erneut. UniLogin verwirft öffentliche und private Chatnachrichten für den gesperrten Spieler. Nach der Anmeldung erhält er nur neue Nachrichten.
- Diese Version nutzt Schema 1 und API 1.0.0. Minecraft 1.6.4 kennt keine Spieler-UUIDs. Konten werden anhand des kleingeschriebenen Benutzernamens zugeordnet. `binduuid` und `migrate` stehen nicht zur Verfügung.

## Build

- Starte den mitgelieferten Gradle-Wrapper (Gradle 9.5.0) mit **JDK 25**. Der erste Build benötigt Netzwerkzugriff zum Herunterladen der Abhängigkeiten.
- Verwende **JDK 8** zum Kompilieren.
- Universal Jar bauen:

```bash
./gradlew clean build
```

Unter Windows `gradlew.bat clean build` verwenden.

- Installiere nur `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`. Dateien mit `dev` oder `dev-shadow` sind für die Entwicklung bestimmt.
- Tests mit `./gradlew test` ausführen.

## Lizenz

MITNC-1.0 — siehe [LICENSE](LICENSE).

Im Jar enthaltene Drittanbieter-Komponenten und ihre Lizenzen sind in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) aufgeführt.
