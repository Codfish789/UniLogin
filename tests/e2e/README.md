# 1.8.9-Forge raw E2E harness

These scripts drive a **real Forge 1.8.9 dedicated server** with a vanilla-style raw client
(`minecraft-protocol` 1.68.0, `version: '1.8.9'`, offline auth, no UniLogin mod loaded).
They are the source of the evidence in `docs/evidence/raw-e2e-189-*.json`.

## Requirements

- Node.js 18+ (verified with Node 24) and `minecraft-protocol@1.68.0` resolvable via
  `NODE_PATH` or a local `node_modules` (the dependency is not vendored in this repo).
- A running 1.8.9 Forge dedicated server (Forge 11.15.1.2318 + the built
  `UniLogin-1.0.0-1.8.9-Forge.jar` in `mods/`), `online-mode=false`, default config
  (`authTimeoutSeconds=120`, `chatReminderIntervalSeconds=10`, `chatReminderDisplay=title`).
  A fresh world/DB is recommended for repeatable results.

```powershell
$env:NODE_PATH='<path-to-node_modules-containing-minecraft-protocol>'
node tests/e2e/raw-e2e-189.js    --port=25589 --label=baseline --outDir=run/e2e/results --logDir=run/e2e/logs
node tests/e2e/raw-e2e-189-ux.js --port=25589 --label=ux       --outDir=run/e2e/results --logDir=run/e2e/logs
node tests/e2e/raw-e2e-189-submit-chat.js --port=25589 --label=submit-chat --outDir=run/e2e/results --logDir=run/e2e/logs
```

Passwords are generated per run unless `--password` / `--newPassword` are supplied; the
scripts never log passwords or plaintext AuthSubmit payloads (only authenticated-encryption
ciphertext bytes and public protocol fields). Use disposable test accounts only.

## What is covered

- `raw-e2e-189.js` (20 checks): FML channel `unilogin:auth`, S2C Challenge framing/prefix
  (`01 || "ULGN" || 0001 || 01`), ClientHello → ModeState, LOGIN unknown → REGISTER →
  auto-login OK, new-connection LOGIN OK, wrong password → `remainingAttempts=2` + rotated
  Challenge → correct password OK.
- `raw-e2e-189-ux.js` (23 checks): CHAT-mode native `S45PacketTitle` persistent coloured
  `[ Register ]` / `[ Login ]` + per-second `SUBTITLE` countdown, single short initial chat
  guide (`/register` only), locked `block_dig` drop + `S23PacketBlockChange` resync,
  vanilla chat `/register` green line + title CLEAR, `/changepassword`, single-line CHAT
  `/logout` + Login title restart, `/login` new password + CLEAR, and 3 wrong passwords →
  `Kick(ERR_TOO_MANY_ATTEMPTS=25)` + disconnect.
- `raw-e2e-189-submit-chat.js` (9 checks, 2026-12-25 patch): GUI (AuthSubmit) success sends
  exactly ONE green chat line (`register.success` after REGISTER auto-login, `login.success`
  after LOGIN); wrong password emits no green line; unsupported/REAUTH action 0 returns
  `ERR_UNSUPPORTED_ACTION(19)` and emits no green line (never a false confirmation).
- `rcon.js`: optional minimal RCON client used to `stop` the test server and verify graceful
  shutdown; requires `--password` explicitly. RCON is a local test convenience, never a
  shipped feature.

## Retrofit 2026-12-25 update

The suite now has five scripts (101 checks on the final jar):

- `raw-e2e-189-meta.js` (25): locked-player metadata privacy with a stateful model
  (Tab self-only, 0 teams/objectives/scores/display, empty header/footer, other chat /
  join-leave / death hidden), C18 spectate denied, negative-coordinate C07 resync,
  auth restore (PlayerList + Team + Scoreboard/display), `/logout` single line + active
  clear + Login title, `/l` re-login restore, same-name and lower-case duplicate refusal
  with the old session preserved, normal reconnect after it leaves. Needs
  `--rconPort`/`--rconPassword` (the script uses RCON only to set a negative world spawn,
  create Team/Scoreboard state and kill a victim for the death-message check).
- `raw-e2e-189-ux.js` (26, updated): persistent title, command-only subtitle, native
  1.8.9 action bar (`S02PacketChat type 2`) `Time left: Ns · Attempts left: 3`, per-second
  refresh, CLEAR + empty actionbar, chat commands, AuthSubmit 3-attempt kick with
  actionbar 3->2->1 and CLEAR + empty actionbar before disconnect.
- `raw-e2e-189-retrofit.js` (21): no-ClientHello pure-vanilla path, late C15 `zh_cn` trio
  refresh without deadline reset, `/reg` `/cp` `/l` aliases and `/ul` admin gate, chat
  `/login` wrong passwords -> immediate actionbar 2 then 1, third -> KICK25 + localized
  disconnect + CLEAR + empty actionbar.
- `raw-e2e-189-submit-chat.js` (9) and `raw-e2e-189.js` (20): unchanged GUI
  success-confirmation and protocol/account baselines (re-run on the final jar).

`raw-e2e-189-ux.js` and `raw-e2e-189-baseline.js` names/CLI are unchanged; result files are
copied verbatim into `docs/evidence/raw-e2e-189-*.json`. All scripts default to generated
ephemeral passwords unless `--password`/`--newPassword` is supplied.

## P0 hotfix 2026-12-26 (task-122): AI target guard

- `raw-e2e-189-ai-guard.js` (19 checks): requires a fresh FLAT world at **difficulty=1**
  and RCON; runs midnight (`time set 18000` + doDaylightCycle false) so mobs do not burn.
  - Phase Z (31s locked + Zombie 3 blocks away) and Phase G (31s locked + VillagerGolem):
    no crash / Ticking entity / Attempted to cancel in the log, no crash-report file,
    server keeps ticking (actionbar), **zero entity_status(2) hurt events** on the player.
  - Phase Auth: `/register` then summon a Zombie 2 blocks away; raw `entity_status` hurt event
    proves normal targeting/damage after auth. `/logout` is sent immediately on the first hurt
    (so a pre-existing attackTarget exists on relock).
  - Phase Logout: zero hurt events in the 8s window after a 1.5s grace; Zombie not destroyed
    (no entity_destroy packet), no death message; actionbar reminders resume.
  - Start the server with `-Dunilogin.aiDiag=true` to log each target-guard decision
    (`UniLogin AI-DIAG onTarget: ... locked=true cleared=true targetAfter=null`, the
    lock-transition sweep count and `locked=false` after auth). Evidence:
    `docs/evidence/ai-guard-diagnostic-excerpt.txt`.
  - Optional `--lockSeconds` / `--golemSeconds` (default 31 each) for shorter smoke runs.
- 1.8.9 raw flow notes: S06 update_health was not emitted in this server flow; the
  authoritative hurt signal is `S1BPacketEntityStatus(self, 2)`. S0B mob swing animation was
  also not emitted for melee; do not use it as the attack proof.
