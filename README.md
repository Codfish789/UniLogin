# UniLogin — Minecraft 1.6.4 Forge

**English** · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Purpose

UniLogin is a server-authoritative login and registration mod for Minecraft Java Edition 1.6.4 on Forge 9.11.1.1345. It keeps every unauthenticated or unregistered player locked until they complete registration or login, protecting offline-mode and mixed-authentication servers from unauthorized play.

The same Universal Jar is installed on the server and, optionally, on the client. The client add-on is optional: vanilla clients can authenticate entirely through chat commands.

- Registration and login through chat commands or an optional in-game GUI.
- Encrypted authentication protocol; passwords are stored only as salted hashes.
- Configurable player isolation, attempt limits, authentication timeout, account/IP temporary bans, IP sessions, audit logging, localization and administrative commands.
- Version: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · Mod version 1.0.0.
- Artifact: `UniLogin-1.0.0-1.6.4-Forge.jar`.

## Usage

### Install

1. Install Minecraft 1.6.4 with Forge 9.11.1.1345.
2. Place `UniLogin-1.0.0-1.6.4-Forge.jar` in the server's `mods/` directory. This single file is the server and client build.
3. To use the optional login GUI, also place the same jar in the client's `mods/` directory.
4. Start the server. On first start, UniLogin creates its configuration and database under `config/unilogin/`.

This branch is server-only: there is no client GUI. Use chat commands for registration and login; the server sends chat-based reminders on this version.

### First connection

The default isolation mode is `lockdown`: the player remains at their original position in their original game mode and cannot move or interact until authentication. `void` is not available on this Minecraft version (there is no data-pack custom-dimension support); an explicit `void` setting falls back to `lockdown`.

- Register in chat: `/register <password> <confirm>`.
- Log in in chat: `/login <password>` (alias: `/l <password>`).
- With the client add-on installed, `/login gui` (or the prompt) opens the login screen. The screen can switch to chat commands or disconnect.
- After successful authentication, the player is returned to their original position and game mode and can move and interact normally.
- `/logout` returns the player to the locked state.
- The default authentication timeout is 60 seconds and the default attempt limit is 3.

### Commands

| Command | Description |
|---|---|
| `/register <password> <confirm>` | Create an account and log in. |
| `/login <password>`, `/l <password>` | Log in with a password. |
| `/login gui`, `/unilogin gui` | Open the login screen (requires the client add-on). |
| `/logout` | Log out and return to the locked state. |
| `/changepassword <old> <new>` | Change the account password. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Administrator commands (permission level 4 by default). |

- Passwords are 6–64 characters long and may contain letters, digits and `_ . - ! @ # % ^ & * + = ?`. A password may not equal the username or be on the built-in common-password list.
- Configuration: `config/unilogin/config.json`. It covers the authentication timeout and attempts, isolation mode, reminder display and interval, storage, bans, sessions, localization and related options. Restart the server or run `/unilogin reload` to apply supported changes.
- Storage: SQLite is used by default under `config/unilogin/`; H2, MySQL/MariaDB and PostgreSQL are supported through configuration.

## How It Works

- **Server authority.** Account state, challenges, deadlines, attempt counters and bans are kept on the server. The client GUI is only a view; the server never trusts a client-provided "authenticated" flag.
- **Encrypted exchange.** After the vanilla join, the server sends an encrypted challenge over the `unilogin:auth` custom payload. The client answers with a request protected by RSA-2048 OAEP-SHA-256 and AES-128-GCM; request IDs, associated data and one-time nonces prevent replay. Passwords are stored as `bcrypt-sha256` hashes.
- **Isolation.** Unauthenticated players are locked before normal gameplay begins. In `void` mode, the mod uses a pure data-pack dimension (`unilogin:void`; no Java dimension registration), puts the player in SPECTATOR at a private anchor and freezes movement and interaction. In `lockdown` mode, the player remains at their original position and game mode with all movement, interaction and container access blocked. Mouse look is allowed; any position deviation is pulled back immediately.
- **Locked-state privacy and recovery.** While locked, other players' Tab-list, scoreboard, team and boss-bar metadata and chat are hidden, and the screen shows persistent title/subtitle/action-bar reminders. After authentication, the original position, game mode and metadata are restored; `/logout` hides them again. Reconnect recovery returns players stranded in the void to a safe place.
- **Chat and GUI.** The server drives the same flow with chat commands and localized vanilla title/action-bar messages. If the client add-on is installed, `/login gui` opens the login screen; otherwise the chat flow remains fully usable.
- **Compatibility.** For one Minecraft version, the Forge, Fabric and NeoForge builds (where available) share Protocol 1, Schema 1 and API 1.0.0 so the same accounts and database can be used across loaders. Different Minecraft versions are not wire-compatible. The client add-on must match the server's Minecraft version and loader.

## Build

- Requirements: **JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**, the Gradle wrapper included in the repository (Gradle 9.5.0), and network access on the first build to download Minecraft/loader dependencies.
- Build the Universal Jar:

```bash
./gradlew clean build
```

On Windows use `gradlew.bat clean build`.

- Result: `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` — the only artifact. It is the Universal Jar for both server and client.
- Run the tests with `./gradlew test`.

## License

MITNC-1.0 — see [LICENSE](LICENSE).

Third-party components bundled in the jar and their licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
