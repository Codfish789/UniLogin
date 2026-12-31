# UniLogin — Minecraft 1.21.1 Fabric

**English** · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Purpose

UniLogin is a server-authoritative login and registration mod for Minecraft Java Edition 1.21.1 on Fabric 0.16.14. It keeps every unauthenticated or unregistered player locked until they complete registration or login, protecting offline-mode and mixed-authentication servers from unauthorized play.

Install the Universal Jar on the server. Players can use chat commands without installing UniLogin on the client.

- Registration and login through chat commands or an optional in-game GUI.
- The server stores salted `bcrypt-sha256` password hashes.
- Configurable player isolation, attempt limits, authentication timeout, account/IP temporary bans, IP sessions, audit logging, localization and administrative commands.
- Version: Minecraft 1.21.1 · Fabric 0.16.14 · Java 21 · Mod version 1.0.0.
- [Release](https://github.com/Codfish789/UniLogin/releases/tag/1.21.1-Fabric) · [`UniLogin-1.0.0-1.21.1-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.21.1-Fabric/UniLogin-1.0.0-1.21.1-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.21.1-Fabric/SHA256SUMS.txt)

Before installing, compare the SHA-256 digest of the JAR with the value in the attached `SHA256SUMS.txt`. Before an upgrade, stop the server and back up the world, configuration and database together.

On dedicated servers with `online-mode=true`, UniLogin skips its own login by default. Keep this setting in `server.properties`. To require an extra password, set `auth.enableInOnlineMode` to `true` in `config/unilogin/config.json` after the first start. Also change `premium.policy` from the default `"PREMIUM_AUTO_PASS"` to `"REQUIRE_ALL"`.

## Usage

### Install

1. Install Minecraft 1.21.1 with Fabric 0.16.14. Install a matching version of Fabric API wherever you install UniLogin.
2. Place `UniLogin-1.0.0-1.21.1-Fabric.jar` in the server's `mods/` directory.
3. To use the optional login GUI, also place the same jar in the client's `mods/` directory.
4. Start the server. On first start, UniLogin creates its configuration and database under `config/unilogin/`.

With the client add-on installed, the login screen is shown when the server requests it; without the client add-on, chat commands remain fully usable.

> **Remember password** saves a reversibly obfuscated password in `config/unilogin/client.json`. Anyone who can read this file can recover the password. Leave this option off on shared computers.

### First connection

The default isolation mode is `void`: the player is moved to the `unilogin:void` data-pack dimension in SPECTATOR mode and cannot move or interact until authentication. `lockdown` is available as an explicit alternative.

- Register in chat: `/register <password> <confirm>`.
- Log in in chat: `/login <password>` (alias: `/l <password>`).
- With the client add-on installed, `/login gui` opens the login screen. The screen can switch to chat commands or disconnect.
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
| `/unregister <password>` | Delete your own account when self-service deletion is enabled. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Administrator commands (permission level 4 by default). |

- Passwords are 6–64 characters long and may contain letters, digits and `_ . - ! @ # % ^ & * + = ?`. A password may not equal the username or be on the built-in common-password list.
- Configuration: `config/unilogin/config.json`. It covers the authentication timeout and attempts, isolation mode, reminder display and interval, storage, bans, sessions, localization and related options. Restart the server or run `/unilogin reload` to apply supported changes.
- Storage: SQLite is used by default under `config/unilogin/`; H2, MySQL/MariaDB and PostgreSQL are supported through configuration.
- Set `proxy.mode` to `NONE` for direct connections. UniLogin does not implement IP forwarding for `BUNGEE` or `VELOCITY`. In either mode, it does not trust the proxy address as the player's IP and disables IP sessions, IP bans and per-IP registration limits.
- This build bundles **H2 2.2.224**. Before upgrading or changing mod loaders, stop the server and back up the database. Check the H2 engine version, file format, and bundled class names for compatibility. Class names can differ even with the same H2 version. If incompatible, use the original version and JAR to export SQL from a database copy. Import it into a new database on the target version. Never overwrite the original files.

## How It Works

- **Server authority.** Account state, challenges, deadlines, attempt counters and bans are kept on the server. The client GUI is only a view; the server never trusts a client-provided "authenticated" flag.
- Compatible Protocol 1 clients protect authentication requests on `unilogin:auth` with RSA-2048 OAEP-SHA-256 and AES-128-GCM. Chat commands do not use this encryption.
- **Isolation.** Unauthenticated players are locked before normal gameplay begins. In `void` mode, the mod uses a pure data-pack dimension (`unilogin:void`; no Java dimension registration), puts the player in SPECTATOR at a private anchor and freezes movement and interaction. In `lockdown` mode, the player remains at their original position and game mode with all movement, interaction and container access blocked. Mouse look is allowed; any position deviation is pulled back immediately.
- **Locked-state privacy and recovery.** UniLogin discards public and private chat messages sent to a locked player. Once authenticated, the player receives only new messages. While a player is locked, the server hides other players’ Tab-list entries, scoreboard data, teams and boss bars. Title, subtitle and action bar reminders remain on screen. After authentication, the original position, game mode and metadata are restored; `/logout` hides them again. Reconnect recovery returns players stranded in the void to a safe place.
- **Chat and GUI.** The server drives the same flow with chat commands and localized vanilla title/action-bar messages. If the client add-on is installed, `/login gui` opens the login screen; otherwise the chat flow remains fully usable.
- For each Minecraft version, the available loaders share Protocol 1, Schema 1 and API 1.0.0. Check the database backend, schema and file format before reusing existing data. If you install the client add-on, match the server’s Minecraft version and loader.

## Build

- Requirements: **JDK 21**, the Gradle wrapper included in the repository (Gradle 8.14.9), and network access on the first build to download Minecraft/loader dependencies.
- Build the Universal Jar:

```bash
./gradlew clean build
```

On Windows use `gradlew.bat clean build`.

- Install only `build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`. Files marked `dev` or `dev-shadow` are for development.
- Run the tests with `./gradlew test`.

## License

MITNC-1.0 — see [LICENSE](LICENSE).

Third-party components bundled in the jar and their licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
