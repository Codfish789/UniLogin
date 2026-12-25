# 1.9.4-Forge raw E2E harness (protocol 110)

These scripts drive a **real Forge 1.9.4-12.17.0.1920 dedicated server** (JDK 8) with a
vanilla-style raw client (`minecraft-protocol` 1.68.0, `version: '1.9.4'`, offline auth, no
UniLogin mod loaded). They are the source of the evidence in `docs/evidence/`.

## Requirements

- Node.js 18+ (verified with Node 24) and `minecraft-protocol@1.68.0` resolvable via
  `NODE_PATH` (or a local `node_modules`; not vendored).
- A running 1.9.4 Forge dedicated server with the built `UniLogin-1.0.0-1.9.4-Forge.jar` in
  `mods/`, `online-mode=false`, port `25594`, RCON `25595` (password passed explicitly).
- Default config: `authTimeoutSeconds=120`, `chatReminderIntervalSeconds=10`,
  `chatReminderDisplay=title`, `isolationMode=lockdown` (this branch's defaults).
- RCON args: `--rconPort=25595 --rconPassword=<test password>`; config path for the extra/timeout
  phases: `--cfgPath=<server>/config/unilogin/config.json`.

```powershell
$env:NODE_PATH='<node_modules containing minecraft-protocol>'
node tests/e2e/raw-e2e-194.js             --port=25594 --label=baseline     --outDir=... --logDir=...
node tests/e2e/raw-e2e-194-ux.js          --port=25594 --label=ux           --outDir=... --logDir=...
node tests/e2e/raw-e2e-194-retrofit.js    --port=25594 --label=retrofit     --outDir=... --logDir=...
node tests/e2e/raw-e2e-194-submit-chat.js --port=25594 --label=submit-chat  --outDir=... --logDir=...
node tests/e2e/raw-e2e-194-meta.js        --port=25594 --user=MdA194 --otherUser=MdbB194 \
     --rconPort=25595 --rconPassword=<pw> --label=meta --outDir=... --logDir=...
node tests/e2e/raw-e2e-194-bossbar.js     --port=25594 --rconPort=25595 --rconPassword=<pw> --label=bossbar ...
node tests/e2e/raw-e2e-194-extra.js       --port=25594 --rconPort=25595 --rconPassword=<pw> \
     --cfgPath=<server>/config/unilogin/config.json --label=extra ...
```

`raw-e2e-194-extra.js` edits the live config via `--cfgPath` and calls `/unilogin reload` for
`display=chat`, `interval=0`, `isolationMode=void` (hot-reloadable). **`protocol.authTimeoutSeconds`
is restart-required in 1.9.4** (reload reports `1 invalid key(s) kept previous values`): the
timeout probe expects the server to have been started with `authTimeoutSeconds=10`:

```powershell
# edit config/unilogin/config.json protocol.authTimeoutSeconds = 10, restart the server, then:
node tests/e2e/raw-e2e-194-timeout.js --port=25594 --timeoutSeconds=10 --label=timeout ...
# restore authTimeoutSeconds=120 afterwards
```

All scripts generate ephemeral test passwords where needed (the extra probe uses a random
`Ex<hex>!A` password); they never log passwords or plaintext AuthSubmit payloads. Use disposable
test accounts and a scratch database only.

## Coverage (144 checks on the final artifact (138 default-config + 6 timeout) on the 10s-configured restart)

| script | checks | coverage |
| --- | --- | --- |
| `raw-e2e-194.js` | 20 | FML channel `unilogin:auth`, Challenge framing/vector prefix, ClientHello→ModeState, LOGIN unknown→REGISTER→auto-login OK, registered LOGIN OK, wrong password→remaining 2+rotated Challenge→correct OK |
| `raw-e2e-194-ux.js` | 26 | native `SPacketChat` type-2 actionbar (`Time left: Ns · Attempts left: 3`), persistent coloured title, command-only subtitle (no seconds), per-second actionbar only (title/subtitle/TIMES sent once), single initial guide, no chat reminders in title mode, locked `block_dig` drop + `SPacketBlockChange` resync, `/register` one green line + CLEAR+empty actionbar, `/changepassword`, `/logout` single line + `[ Login ]`/actionbar restart, `/login` new password CLEAR, 3-wrong chat kick KICK25 + CLEAR+empty before disconnect, attempts 3→2→1 |
| `raw-e2e-194-retrofit.js` | 21 | no-ClientHello path: grace guide + native title/subtitle/actionbar after grace, countdown decreases, late `CPacketClientSettings zh_cn` refreshes trio in Chinese without deadline reset or duplicate guide, `/reg` `/cp` `/l` aliases, `/ul` admin gate, no-hello `/logout` single zh line, chat `/login` wrong 1/2 immediate actionbar 2/1, 3rd wrong KICK25 + localized disconnect + CLEAR/empty, attempts 3→2→1 |
| `raw-e2e-194-submit-chat.js` | 9 | GUI negotiated (ModeState+OpenGui), AuthSubmit REGISTER/LOGIN OK one-line green confirmation, wrong password no green line, AuthSubmit action 0 → ERR_UNSUPPORTED_ACTION(19) no green line |
| `raw-e2e-194-meta.js` | 25 | locked stateful meta: Tab self only, 0 teams/objectives/display(19)/scores/header-footer, no other chat/join-leave/death, C18 spectate denied, negative C07 resync; auth restore PlayerList+Team+Scoreboard(display/scores); logout single line + active Team/Scoreboard/display/header clear + Tab self-only; `/l` relogin restore; same-name & lower-case dup refused with old session preserved; normal reconnect after old leaves succeeds |
| `raw-e2e-194-bossbar.js` | 9 | real `WitherBoss` BossBar: locked ADD dropped (client model empty, server truth alive), auth restore re-sends tracked ADD, `/logout` active `SPacketUpdateBossInfo(REMOVE)` empties model, no leaks while re-locked, `/login` re-adds, kill while authenticated forwards REMOVE |
| `raw-e2e-194-extra.js` | 28 | lockdown: title/actionbar/guide and no respawn; negative-coordinate locked `block_dig` + `block_place` dropped and S23 resync (clicked+adjacent) with RCON truth unchanged; locked `use_item` dropped; auth creative break (stone→air) and place (air→stone) at negative coords persist; concurrent C03 movement spam + `/logout` replies <2.5s, RCON main thread responsive, `/login` works (2 rounds, deadlock regression); mid-air `/logout` anchors on ground (teleport Y 71→59, solid below), 13s+ `onGround=false` packets cause no floating kick (2 rounds), ground logout keeps position (anchor unchanged, no vertical jump); `display=chat` single guide + 10s one-line `(Ns)` reminder with zero title/actionbar; `interval=0` guide only; explicit `isolationMode=void` fail-safe lockdown (no respawn/void teleport, title/actionbar work, position/chunks still overworld) |
| `raw-e2e-194-timeout.js` | 6 | `authTimeoutSeconds=10` (restart config): Challenge advertises 10, title/actionbar countdown, disconnect at deadline with localized "Login timed out" (not earlier), protocol KICK frame reason=26, CLEAR+empty actionbar before disconnect, no false green confirmation |

`rcon.js`: optional minimal RCON client for graceful-stop checks:
`node tests/e2e/rcon.js --password=<pw> [--cmd='list'] [--port=25595] [--host=127.0.0.1]`.
RCON is a local test convenience only, never a shipped feature.
