# UniLogin — Minecraft 1.6.4 Forge

**English** · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Purpose

UniLogin is a server-authoritative login and registration mod for Minecraft Java Edition 1.6.4 on Forge 9.11.1.1345. It keeps every unauthenticated or unregistered player locked until they complete registration or login, protecting offline-mode and mixed-authentication servers from unauthorized play.

**UniLogin for Forge 1.6.4 runs only on the server.** Players still need a matching Forge/FML client. An unmodified Minecraft client cannot join this server. Players register and log in with chat commands and receive reminders in chat. There is no UniLogin client GUI. Compatible Protocol 1 clients can also authenticate over the `unilogin` channel.

- Registration and login through chat commands (`/register`, `/login`, `/l`, `/logout`, `/changepassword`, `/unregister`).
- Salted `bcrypt-sha256` password hashing and encrypted Protocol 1 support on the 1.6.4 `unilogin` custom payload channel.
- Server-side lockdown isolation, attempt limits, authentication timeout, account/IP temporary bans, IP-session auto-login, audit logging, localization and administrative commands.
- Version: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · Mod version 1.0.0.
- [Release](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

Before installing, compare the SHA-256 digest of the JAR with the value in the attached `SHA256SUMS.txt`. Before an upgrade, stop the server and back up the world, configuration and database together.

On dedicated servers with `online-mode=true`, UniLogin skips its own login by default. Keep this setting in `server.properties`. To require an extra password, set `auth.enableInOnlineMode` to `true` in `config/unilogin/config.json` after the first start. Forge 1.6.4 uses chat commands and ignores `premium.policy`.

## Usage

### Install

1. Install Minecraft 1.6.4 with Forge 9.11.1.1345.
2. Place `UniLogin-1.0.0-1.6.4-Forge.jar` in the server's `mods/` directory. (If placed in a client's `mods/` directory it remains inert.)
3. Start the server. On first start, UniLogin creates its configuration and database under `config/unilogin/`.

### First connection

Isolation uses `lockdown`: the player remains at their original position in their original game mode and cannot move, dig, place, interact, or open containers until authentication. (`void` dimension isolation is not available on Minecraft 1.6.4; an explicit `void` setting falls back to `lockdown`.)

- Register in chat: `/register <password> <confirm>`.
- Log in in chat: `/login <password>` (alias: `/l <password>`).
- After authentication, the player can move and interact normally, see the player list and scoreboard again, and receive new chat messages.
- `/logout` returns the player to the locked state without refilling health, hunger, air, or extinguishing fire.
- The default authentication timeout is 60 seconds and the default attempt limit is 3.

### Commands

| Command | Description |
|---|---|
| `/register <password> <confirm>` | Create an account and log in. |
| `/login <password>`, `/l <password>` | Log in with a password. |
| `/logout` | Log out and return to the locked state. |
| `/changepassword <old> <new>` | Change the account password. |
| `/unregister <password>` | Delete your own account (when enabled). |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | Administrator commands (console, RCON, or authenticated operator). |

- Passwords are 6–64 characters long and may contain letters, digits and `_ . - ! @ # % ^ & * + = ?`. A password may not equal the username or be on the built-in common-password list.
- Configuration: `config/unilogin/config.json`. It covers the authentication timeout and attempts, isolation mode, reminder display and interval, storage, bans, IP sessions, localization and related options. Restart the server or run `/unilogin reload` to apply supported changes.
- Storage: SQLite is used by default under `config/unilogin/`; H2, MySQL/MariaDB and PostgreSQL are supported through configuration.
- Set `proxy.mode` to `NONE` for direct connections. UniLogin does not implement IP forwarding for `BUNGEE` or `VELOCITY`. In either mode, it does not trust the proxy address as the player's IP and disables IP sessions, IP bans and per-IP registration limits.
- This build bundles **H2 2.1.214**. Before upgrading or changing mod loaders, stop the server and back up the database. Check the H2 engine version, file format, and bundled class names for compatibility. Class names can differ even with the same H2 version. If incompatible, use the original version and JAR to export SQL from a database copy. Import it into a new database on the target version. Never overwrite the original files.

## How It Works

- **Server authority.** Account state, challenges, deadlines, attempt counters and bans are kept on the server.
- **Encrypted exchange & chat flow.** On 1.6.4, players authenticate via chat commands with compact chat-based reminders. For compatible Protocol 1 clients, the server also exposes the 8-byte `unilogin` custom payload channel using RSA-2048 OAEP-SHA-256 and AES-128-GCM with request IDs, AAD and one-time nonces. Chat commands do not use this encryption. The server stores salted `bcrypt-sha256` password hashes.
- **Isolation.** Unauthenticated players are locked immediately upon login in `lockdown` mode: position is anchored to safe ground, movement/interaction/container/custom-payload/abilities packets are blocked, mob targeting is cleared, and pre-lock vitals are preserved without healing or refilling.
- **Locked-state privacy.** While a player is locked, the server suppresses join and leave announcements and hides other players’ Tab-list entries, teams, scoreboard objectives and scores. `/logout` clears those entries from the screen. The server synchronizes the visible entries again after authentication. UniLogin discards public and private chat messages sent to a locked player. Once authenticated, the player receives only new messages.
- **Compatibility.** Schema 1 and API 1.0.0 match other UniLogin builds. Minecraft 1.6.4 has no player UUIDs (accounts are keyed by lowercase username; `binduuid`/`migrate` are not supported on 1.6.4).

## Build

- Run the bundled Gradle 9.5.0 wrapper with **JDK 25**. The first build needs network access to download dependencies.
- Compile with **JDK 8**.
- Build the Universal Jar:

```bash
./gradlew clean build
```

On Windows use `gradlew.bat clean build`.

- Install only `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`. Files marked `dev` or `dev-shadow` are for development.
- Run the tests with `./gradlew test`.

## License

MITNC-1.0 — see [LICENSE](LICENSE).

Third-party components bundled in `unilogin-libs.jar` and their licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
