# UniLogin — Minecraft 1.13.2 Legacy Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · **Deutsch** · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Zweck

UniLogin ist eine serverautoritative Mod für Anmeldung und Registrierung für Minecraft Java Edition 1.13.2 auf Legacy Fabric 0.18.3. Sie hält jeden nicht authentifizierten oder nicht registrierten Spieler gesperrt, bis er die Registrierung oder Anmeldung abschließt, und schützt so Server im Offline-Modus sowie Server mit gemischter Authentifizierung vor unbefugtem Spielen.

Installiere die Universal Jar auf dem Server. Spieler können Chatbefehle auch ohne UniLogin auf dem Client verwenden.

- Registrierung und Anmeldung über Chat-Befehle oder eine optionale In-Game-GUI.
- Der Server speichert Passwörter als `bcrypt-sha256`-Hashes mit individuellem Salt.
- Konfigurierbare Spielerisolierung, Versuchslimits, Authentifizierungs-Timeout, zeitlich begrenzte Konten-/IP-Sperren, IP-Sitzungen, Audit-Logging, Lokalisierung und Administrationsbefehle.
- Version: Minecraft 1.13.2 · Legacy Fabric 0.18.3 · Java 8 · Mod-Version 1.0.0.
- Artefakt: `UniLogin-1.0.0-1.13.2-Fabric.jar`.

## Verwendung

### Installation

1. Installiere Minecraft 1.13.2 mit Legacy Fabric 0.18.3.
2. Lege `UniLogin-1.0.0-1.13.2-Fabric.jar` im Ordner `mods/` des Servers ab.
3. Wenn du die optionale Anmelde-GUI nutzen möchtest, lege dasselbe Jar auch in das Verzeichnis `mods/` des Clients.
4. Starte den Server. Beim ersten Start erstellt UniLogin seine Konfiguration und Datenbank unter `config/unilogin/`.

Wenn das Client-Add-on installiert ist, wird der Anmeldebildschirm angezeigt, sobald der Server ihn anfordert; ohne das Client-Add-on bleiben Chat-Befehle vollständig nutzbar.

> **Passwort merken** speichert das Passwort reversibel verschleiert in `config/unilogin/client.json`. Wer diese Datei lesen kann, kann das Passwort wiederherstellen. Lass die Option auf gemeinsam genutzten Rechnern deaktiviert.

### Erste Verbindung

Diese Version unterstützt nur `lockdown`. Spieler bleiben in ihrer bisherigen Welt und ihrem Spielmodus. Bis zur Anmeldung sind Bewegungen, Interaktionen und Zugriffe auf Behälter gesperrt. Auch bei der Einstellung `void` greift `lockdown`.

- Im Chat registrieren: `/register <password> <confirm>`.
- Im Chat anmelden: `/login <password>` (Alias: `/l <password>`).
- Mit installiertem Client-Add-on öffnet `/login gui` (oder die Aufforderung) den Anmeldebildschirm. Der Bildschirm kann zu Chat-Befehlen wechseln oder die Verbindung trennen.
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
| `/unregister <password>` | Das eigene Konto löschen, sofern die Funktion aktiviert ist. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Administrationsbefehle (standardmäßig Berechtigungsstufe 4). |

- Passwörter sind 6–64 Zeichen lang und dürfen Buchstaben, Ziffern und `_ . - ! @ # % ^ & * + = ?` enthalten. Ein Passwort darf nicht mit dem Benutzernamen übereinstimmen und nicht auf der integrierten Liste gängiger Passwörter stehen.
- Konfiguration: `config/unilogin/config.json`. Sie umfasst Authentifizierungs-Timeout und -Versuche, Isolierungsmodus, Anzeige und Intervall der Erinnerungen, Speicherung, Sperren, Sitzungen, Lokalisierung und verwandte Optionen. Starte den Server neu oder führe `/unilogin reload` aus, um unterstützte Änderungen anzuwenden.
- Speicherung: Standardmäßig wird SQLite unter `config/unilogin/` verwendet; H2, MySQL/MariaDB und PostgreSQL werden per Konfiguration unterstützt.
- Verwende bei direkten Verbindungen `NONE` für `proxy.mode`. UniLogin unterstützt die IP-Weiterleitung für `BUNGEE` und `VELOCITY` noch nicht. In beiden Modi erkennt der Server die Proxy-Adresse nicht als Spieler-IP an und deaktiviert IP-Sitzungen, IP-Sperren und Registrierungslimits pro IP.
- Diese Version enthält **H2 2.1.214**. Stoppe vor einem Upgrade oder einem Wechsel des Modloaders den Server und sichere die Datenbank. Prüfe, ob die Version der H2-Engine, das Dateiformat und die Klassennamen in den JAR-Dateien kompatibel sind. Auch bei gleicher H2-Version können die Klassennamen abweichen. Bei Inkompatibilitäten nutze die bisherige Version und die ursprüngliche JAR-Datei für einen SQL-Export aus einer Kopie der Datenbank. Importiere die SQL-Datei in eine neue Datenbank der Zielversion. Überschreibe die Originaldateien nicht.

## Funktionsweise

- **Serverautorität.** Kontostatus, Challenges, Fristen, Versuchszähler und Sperren werden auf dem Server geführt. Die Client-GUI ist nur eine Ansicht; der Server vertraut niemals einem vom Client gelieferten „authentifiziert“-Flag.
- Mit Protokoll 1 schützen Clients Anmeldeanfragen auf `unilogin:auth` durch RSA-2048 OAEP-SHA-256 und AES-128-GCM. Diese Verschlüsselung gilt nicht für Chatbefehle.
- Während der Sperre blendet der Server Chatnachrichten, Spielerlisteinträge und Anzeigetafeldaten anderer Spieler aus. Nach der Anmeldung sind sie wieder sichtbar.
- **Chat und GUI.** Der Server steuert denselben Ablauf über Chat-Befehle und lokalisierte Vanilla-Titel-/Actionbar-Nachrichten. Wenn das Client-Add-on installiert ist, öffnet `/login gui` den Anmeldebildschirm; andernfalls bleibt der Chat-Ablauf vollständig nutzbar.
- Für jede Minecraft-Version verwenden alle unterstützten Modloader Protokoll 1, Schema 1 und API 1.0.0. Prüfe vor der Übernahme vorhandener Daten den Datenbanktyp, das Schema und das Dateiformat. Verwende für die optionale Client-Mod dieselbe Minecraft-Version und denselben Modloader wie auf dem Server.

## Build

- Starte den mitgelieferten Gradle-Wrapper (Gradle 9.5.0) mit **JDK 21**. Der erste Build benötigt Netzwerkzugriff zum Herunterladen der Abhängigkeiten.
- Der erzeugte Bytecode ist mit Java 8 kompatibel.
- Universal Jar bauen:

```bash
./gradlew clean build
```

Unter Windows `gradlew.bat clean build` verwenden.

- Installiere nur `build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`. Dateien mit `dev` oder `dev-shadow` sind für die Entwicklung bestimmt.
- Tests mit `./gradlew test` ausführen.

## Lizenz

MITNC-1.0 — siehe [LICENSE](LICENSE).

Im Jar enthaltene Drittanbieter-Komponenten und ihre Lizenzen sind in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) aufgeführt.
