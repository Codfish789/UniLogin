# Real Forge 1.20.4 client evidence — task-195 MoveGuard A fix (2026-12-26)

Follow-up to `real-client-1204-evidence.md` (same scratch dev `runClient` harness:
`D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\worktree`, real Minecraft 1.20.4 + Forge
49.2.13 client, real `ClientPacketListener`/Forge channel negotiation, against the real Forge
1.20.4 dedicated server with the final `59696d13…` jar). The product fix (`MoveGuardPolicy.java`,
`ServerGamePacketListenerImplMixin.handleMovePlayer`, `ForgeIsolationGuard.handleLockedMove`) was
synced into the scratch worktree; the scratch-only `[E2E-1204]` probes / `e2e.E2EDriver` are not
part of the jar.

## What changed (task-195 / audit ADDENDUM14 A)

`handleMovePlayer` HEAD injection runs on the **Netty thread** before vanilla
`PacketUtils.ensureRunningOnSameThread`. Previously it called `handleLockedMove -> snap ->
connection.teleport` (+setYRot/setXRot/setDeltaMovement/setOnGround) directly; racing the server
thread's relock teleport on `++awaitingTeleport` could lose an update and send two
`ClientboundPlayerPositionPacket`s with the same id, so the real client's second
`accept_teleportation` hits vanilla `handleAcceptTeleportPacket` with
`awaitingPositionFromClient == null` → `Invalid move player packet received` kick.

Now: `MoveGuardPolicy.decide(locked, onServerThread)` → off-thread `DEFER_TO_SERVER_THREAD` ⇒ the
mixin **returns without cancel/teleport/state mutation**; vanilla
`ensureRunningOnSameThread` re-dispatches (`isSameThread()==false` → `executeIfPossible(...)` whose
lambda calls `shouldHandleMessage(packet)` then `packet.handle(listener)`, then throws
`RunningOnDifferentThreadException` — 1.20.4 bytecode verified) → HEAD runs again on the server
thread → `HANDLE_NOW` → guard cancel+snap. `ForgeIsolationGuard.handleLockedMove` also returns
false before reading/mutating state if not on the server thread (defence in depth). All
`onDeniedPacket` interaction-resync branches already used `schedule()` → `player.getServer()
.execute(task)`.

## Real-client runs on the MoveGuard-fix jar (`59696d13…`)

Driver (`E2E_SCENARIO=movedlogout`, CHAT mode): chat `/register` → AUTHENTICATED → hold W
(injected via `MovementInputUpdateEvent`, after `KeyboardInput.tick`) → send `/logout` **while
moving** → keep injecting W throughout the locked/void phase (deliberately bypassing the scratch
local-clear so `moved=true` position packets keep arriving and snapping) → chat `/login` →
verify AUTHENTICATED/unlocked → repeat the whole moving `/logout` cycle a second time → `/login`
again.

### real11 — moved + concurrent relock ×2 (username E2EChat5)

Client console (`real-client-1204-moveguard-moved-logout.log`, tick lines trimmed):

```
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: AUTHENTICATED observed locked=false pos=12.5,71.0,80.5 screen=ReceivingLevelScreen mode=movedlogout
[E2E-1204] driver: start cycle1 W movement (locked=false phase=AUTHENTICATED pos=12.5,71.0,80.5)
[E2E-1204] driver: cycle1 sending /logout WHILE MOVING (moving=true phase=AUTHENTICATED)
[E2E-1204] onChallenge phase=AUTHENTICATED attempts=3 timeout=60
[E2E-1204] sent ClientHello locale=en_us preferredUiMode=2
[E2E-1204] onModeState mode=2 guiOpen=0
[E2E-1204] driver: cycle1 set client look yaw=123 pitch=15 while locked=true phase=CHAT_MODE
[E2E-1204] driver: cycle1 post-logout state (still moving) phase=CHAT_MODE locked=true screen=null pos=345088.5,100.0,388608.4509999983 yaw=-180.0 pitch=0.0
[E2E-1204] driver: stop cycle1 W (cycle1 locked phase done) ... locked=true phase=CHAT_MODE pos=345088.5,100.0,388608.4509999983
[E2E-1204] driver: cycle1 sending chat /login <pw>
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: cycle1 after re-login phase=AUTHENTICATED locked=false screen=null pos=12.5,71.0,84.69999998807907 yaw=0.0 pitch=0.0
[E2E-1204] driver: start cycle2 W movement (locked=false phase=AUTHENTICATED pos=12.5,71.0,84.69999998807907)
[E2E-1204] driver: cycle2 sending /logout WHILE MOVING (moving=true phase=AUTHENTICATED)
[E2E-1204] onChallenge phase=AUTHENTICATED attempts=3 timeout=60
...
[E2E-1204] driver: cycle2 post-logout state (still moving) phase=CHAT_MODE locked=true screen=null pos=345088.5,100.0,388608.4509999983 yaw=-180.0 pitch=0.0
[E2E-1204] driver: stop cycle2 W (cycle2 locked phase done) ... locked=true phase=CHAT_MODE pos=345088.5,100.0,388608.4509999983
[E2E-1204] driver: cycle2 sending chat /login <pw>
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: FINAL after cycle2 re-login phase=AUTHENTICATED locked=false screen=null pos=12.5,71.0,84.69999998807907 yaw=0.0 pitch=0.0
```

While locked, repeated W position packets were snapped back (client stayed at the void anchor
345088.5,100,388608.45; 0.05-granularity drift only) every tick; both `/logout` relock teleports
and the snaps happened without any kick. Server log for E2EChat5 (`real11-moved-logout-server-console.log`):

```
[10:08:49] UniLogin void isolation: E2EChat5 -> unilogin:void at (345088.5,100.0,388608.5) [return ... (12.5,71.0,80.5) gamemode=SURVIVAL]
[10:08:50] UniLogin void isolation: E2EChat5 returned to minecraft:overworld at (12.5,71.0,80.5) gamemode=SURVIVAL
[10:08:54] UniLogin void isolation: E2EChat5 -> unilogin:void at (345088.5,100.0,388608.5) [return ... (12.5,71.0,84.7) ...]   <- cycle1 /logout while moving
[10:08:57] UniLogin void isolation: E2EChat5 returned to minecraft:overworld at (12.5,71.0,84.69999998807907) gamemode=SURVIVAL
[10:09:00] UniLogin void isolation: E2EChat5 -> unilogin:void at (345088.5,100.0,388608.5) [return ...]                      <- cycle2 /logout while moving
[10:09:02] UniLogin void isolation: E2EChat5 returned to minecraft:overworld at (12.5,71.0,84.69999998807907) gamemode=SURVIVAL
[10:09:02] WARN ServerGamePacketListenerImpl: E2EChat5 moved too quickly! -345076.0,-29.0,-388523.8000000119   (x2)
```

- Server console scan for `Invalid move|Invalid player|Invalid move player packet`: **0 matches**.
- Client `latest.log`: no `Invalid move`, no disconnect/kick, no exception.
- Only the two ordinary `moved too quickly!` WARNs for the return-to-overworld teleport delta
  (same warning already present in earlier real10 runs; vanilla movement check of the teleport
  jump, not a kick; the session continued and re-authenticated twice afterwards).
- **Look nudge is inconclusive on the real client**: `setYRot(123)/setXRot(15)` at t=95 was read
  back as yaw=-180.0 / pitch=0.0 at t=120 (shared unfocused dev window mouse input / teleport
  interaction; it was not reset to the anchor yaw 0). Do NOT count this as a real-client look
  pass. Look preservation is verified at packet level on the same jar by raw89-ux
  (`snap_preserves_look_yaw` ⇒ yaw=90/pitch=12 in the snap; `look_only_not_snapped`;
  `look_only_after_snaps_still_allowed`; 30/30) and by the unchanged `movedBeyond` gating.
- Note: this run demonstrates two moved+/logout cycles pass with the fix. The audit A risk was a
  static/thread-race finding (pre-fix reproduction was not attempted; a lost update is timing
  dependent). The thread gate itself is pinned by `MoveGuardPolicyTest` (decision matrix +
  source-order: `decide` strictly before `handleLockedMove`/`ci.cancel`; guard returns before state
  mutation off-thread) and 1.20.4 bytecode proof of the server-thread re-dispatch.

### real12 — GUI submit regression (E2EChat6, AUTO/GUI)

```
[E2E-1204] onOpenGui form=2
[E2E-1204] driver: GUI OPEN -> ClientState.submit(register) returned null locked=true pendingId=3505321138202464750
[E2E-1204] onAuthResult action=2 rid=3505321138202464750 code=0 method=1 proactive=false phase=SUBMITTING
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: start cycle W movement (locked=false phase=AUTHENTICATED pos=12.5,71.0,84.5)
[E2E-1204] driver: stop cycle W (after 60 ticks) dx=0.0 dz=0.19999998807907104 locked=false phase=AUTHENTICATED pos=12.5,71.0,84.69999998807907
```

### real13 — chat register regression (E2EChat7, CHAT)

```
[E2E-1204] onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE
[E2E-1204] onAuthResult -> AUTHENTICATED locked=false
[E2E-1204] driver: start cycle W movement (locked=false phase=AUTHENTICATED pos=24.5,71.0,82.5)
[E2E-1204] driver: stop cycle W (after 60 ticks) dx=0.0 dz=1.199999988079071 locked=false phase=AUTHENTICATED pos=24.5,71.0,83.69999998807907
```

Full raw logs with tick lines: `D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\logs\`
(`real11-moved-logout-console.log`, `real12-post-moveguard-gui-console.log`,
`real13-post-moveguard-chat-console.log` and `-server-console.log` counterparts). Trimmed copies
are next to this file: `real-client-1204-moveguard-*.log`.

## Raw regression on the same MoveGuard-fix jar (`59696d13…`)

`.work/e2e/t195/`: raw full **23/23**, command main **26/26**, raw89-ux **30/30** (includes
`position_snapped_immediately_each_time` 3/3 immediate snaps, `snap_preserves_look_yaw` yaw=90
pitch=12, look-only allowed, actionbar/i18n, register/logout/reconnect), raw89-meta **9/9**,
raw89-i18n **11/11**, raw89-sec **15/15**, raw89-alias **6/6**, raw89-lockdown **9/9**
(a first run hit the known raw-client 0.5-block jump vanilla `moved wrongly` flake in
`lockdown_movement_allowed_after_auth`; immediate rerun passed 9/9 — same harness limitation as
documented in VERIFICATION §4), raw38 chat **13/13**, raw0 **3/3**. Evidence JSONs under
`docs/evidence/` were replaced with these task-195 results.

## Limits

- Dev `runClient` client (Mojmap runtime + scratch-only `mixin.env.remapRefMap`), not an official
  installer production client; no screenshots (CUA app approval unavailable in this delegated
  session).
- A-race pre-fix dynamic repro not attempted; success here plus unit/source/bytecode evidence is
  the basis. Look nudge on the real client inconclusive (see above).
- Chat/GUI auth and W injection are driven through real client APIs by the scratch driver.
