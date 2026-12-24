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
