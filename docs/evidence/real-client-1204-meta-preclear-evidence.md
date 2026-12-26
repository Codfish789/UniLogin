# Real Forge 1.20.4 client evidence — task-219 join-time pre-existing metadata pre-clear (2026-12-26)

Same scratch dev `runClient` harness as task-171/task-195 (`D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\worktree`;
real Minecraft 1.20.4 + Forge 49.2.13 client, real `ClientPacketListener`/Forge channel negotiation, against the real
Forge 1.20.4 dedicated server running the final task-219 jar `91335a61…`; scratch worktree synced with the
`ForgeBridge.metadataRestore` pre-clear). Scratch-only `[E2E-1204]` probes / `e2e.E2EDriver` are not in the product jar.

## What the fix does

`ForgeBridge.metadataRestore` now begins (inside its `runOnMain` try) with a metadata-only
`clearClientMetadata(p)`: team `createRemovePacket(team)`, objective scores `ClientboundResetScorePacket` +
`METHOD_REMOVE`, every `DisplaySlot` `(slot, null)`, viewer `CustomBossEvent` `createRemovePacket(bar.getId())`;
then the original restore runs unchanged (player-list initializing, permission, team createAddOrModify, objective
start-tracking, display, bossbar add, Tab). The helper does not touch player list / Tab / server state / metadataBypass;
`metadataClear` (`/logout`) is unchanged. This makes restore idempotent even if the client already holds
team/objective/score/display/bossbar objects from join-time pre-existing metadata.

## real14 — metapre (metadata pre-set via RCON BEFORE the client launches)

Setup: before starting the client, RCON:
`team add t219team`, `team modify t219team color red`, `scoreboard objectives add t219obj dummy`,
`scoreboard objectives setdisplay sidebar t219obj`, `bossbar add t219bar {"text":"Task219 Bar"}`, `bossbar set t219bar color red`,
`bossbar set t219bar visible true` (created server-side while no player was online). Client (username E2EChat8, CHAT
client.json, driver waits 15s in CHAT_MODE before `/register` so a watcher can join metadata after the player is online):
after `E2EChat8 joined the game`, RCON `team join t219team E2EChat8`, `scoreboard players set E2EChat8 t219obj 7`,
`bossbar set t219bar players @a`, `bossbar set t219bar visible true` (objects NOT recreated; viewer membership/score only).

Client scratch probes (`real-client-1204-meta-metapre.log`, tick lines trimmed):

```
[E2E-1204] meta locked-waiting(before auth): phase=CHAT_MODE locked=true team=null sidebar=null score=null bossbars=0
[E2E-1204] driver: metapre delay over, sending chat command /register <pw> <pw>
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: AUTHENTICATED observed locked=false pos=16.5,72.0,86.5 screen=ReceivingLevelScreen mode=metapre
[E2E-1204] meta after-auth: phase=AUTHENTICATED locked=false team=t219team sidebar=t219obj score=E2EChat8=7 bossbars=1
[E2E-1204] driver: metapre sending /logout
[E2E-1204] onChallenge phase=AUTHENTICATED attempts=3 timeout=60
[E2E-1204] sent ClientHello locale=en_us preferredUiMode=2
[E2E-1204] onModeState mode=2 guiOpen=0
[E2E-1204] meta after-logout: phase=CHAT_MODE locked=true team=null sidebar=null score=null bossbars=0
[E2E-1204] driver: metapre sending chat /login <pw>
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] meta after-relogin: phase=AUTHENTICATED locked=false team=t219team sidebar=t219obj score=E2EChat8=7 bossbars=1
```

Server log (`real14-metapre-server-console.log`): `E2EChat8 joined`, `void isolation -> unilogin:void`, RCON
`Added E2EChat8 to team [t219team]`, `Set [t219obj] for E2EChat8 to 7`, `Custom bossbar [Task219 Bar] now has 1 player(s):
E2EChat8`, registered (returned to overworld) at 11:53:19; `/logout` -> void at 11:53:23, `/login` -> overworld 11:53:25;
only the ordinary `moved too quickly!` WARNs for the return teleport delta.

- Client `latest.log` scan for `Requested creation|already exists|Network Protocol|Invalid move|Invalid player|Disconnected|Exception`:
  **0 matches**; server console scan for `Requested creation|already exists|Network Protocol|Invalid move|Invalid player`:
  **0 matches**. No disconnect/kick; no duplicate-ADD protocol error; locked state hid all metadata; auth restored; logout
  cleared; login re-restored.

## real15 — meta created AFTER join via RCON

Setup: nothing pre-created for these names; after `E2EChat9 joined the game` (while locked in void), RCON created everything:
`team add t219bteam`, `team modify ... color red`, `team join t219bteam E2EChat9`,
`scoreboard objectives add t219bobj dummy`, `scoreboard objectives setdisplay sidebar t219bobj`,
`scoreboard players set E2EChat9 t219bobj 7`, `bossbar add t219bbar {"text":"Task219 Meta Bar"}`, `bossbar set ... color red`,
`visible true`, `bossbar set t219bbar players @a`. Same 15s driver delay before chat `/register`.

```
[E2E-1204] meta locked-waiting(before auth): phase=CHAT_MODE locked=true team=null sidebar=null score=null bossbars=0
[E2E-1204] meta after-auth: phase=AUTHENTICATED locked=false team=t219bteam sidebar=t219bobj score=E2EChat9=7 bossbars=1
[E2E-1204] meta after-logout: phase=CHAT_MODE locked=true team=null sidebar=null score=null bossbars=0
[E2E-1204] meta after-relogin: phase=AUTHENTICATED locked=false team=t219bteam sidebar=t219bobj score=E2EChat9=7 bossbars=1
```

Server log: `E2EChat9 joined` at 11:55:24; RCON created team/objective/bossbar 11:55:27-28; returned to overworld 11:55:40;
`/logout` void 11:55:44; `/login` overworld 11:55:47; no errors. Client `latest.log` error scan: **0 matches**.
Evidence: `real-client-1204-meta-after-join.log`, `real15-meta-after-join-server-console.log`.

## Raw regression on the final task-219 jar (`91335a61…`, `.work/e2e/t219/`, evidence JSON replaced)

raw full **23/23**, command main **26/26**, raw89-ux **30/30**, raw89-meta **9/9** (join then RCON create -> lock hidden ->
auth restore -> logout clear -> login restore), raw89-i18n **11/11**, raw89-sec **15/15**, raw89-alias **6/6**,
raw89-lockdown **9/9**, raw38 chat **13/13**, raw0 **3/3**.

Note on raw89-lockdown: after the metadata pre-clear build, before the anchor self-heal, three consecutive attempts
showed `lockdown_movement_snapped_back=[]` (no POSITION: per-run anchor-null early-join race — early `finishJoin` could
not resolve `bridge.position`, so lockdown had no snap target; void mode was masked by the existing enter self-heal).
A targeted `tickSession` anchor recovery (recover anchor from live player when `!anchorSet`; incidental hardening in
`dcbeaac`) fixed it: next run 9/9 PASS. The pre-clear change itself is auth-path only and not implicated.

## Limits

- Real client: dev `runClient` (Mojmap runtime + scratch-only `mixin.env.remapRefMap`), not installer production client;
  no screenshots (CUA app approval unavailable in delegated session). Chat/GUI auth driven through real client APIs by the
  scratch driver. Metadata state read via client-side Scoreboard + reflective `BossHealthOverlay.events` in scratch probes.
- Fresh world was NOT recreated for these runs: the existing test world carried leftover teams/objectives/bossbars from
  earlier raw89-meta runs; `t219team`/`t219bteam` were created new as described. Restore sends current server state for
  all of them after pre-clearing; observed client state matches (score/team/sidebar/bossbar).
- Only `t219team`/`t219obj`/`t219bar` (and `t219b*`) are asserted by name; all recorded team/sidebar/score/bars are
  actual client-side values.
