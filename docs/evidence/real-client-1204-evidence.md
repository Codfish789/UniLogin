# Real Forge 1.20.4 client evidence — task-171 (2026-12-26)

Environment: real Minecraft **1.20.4** + Forge **49.2.13** **client**, launched with ForgeGradle
**6.0.54** `runClient` from a scratch copy of the worktree
(`D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\worktree`, dev runtime, JDK 17, TW
`--quickPlayMultiplayer 127.0.0.1:25904`), against the real Forge 1.20.4 dedicated server
(`.work/server-1.20.4`, only this mod installed). Real `Minecraft.getInstance()` client thread,
real `ClientPacketListener`/Forge channel negotiation — not a raw client.

Harness notes (all in the **scratch copy only**; product code untouched except the two fixes):
- `gradle.properties` dev run needed `-Dmixin.env.remapRefMap=true` +
  `mixin.env.refMapRemappingFile=build/createSrgToMcp/output.srg` (dev runtime is Mojmap-named;
  production jar uses SRG names + refmap as before);
- `sourceSets.main.output.resourcesDir = build/classes/java/main` (dev run scans that folder for
  mods; otherwise "constructed 0 mods");
- exclude duplicate `commons-logging` (1.1.3 + 1.2 both on dev module path → ResolutionException)
  + `-DignoreList=commons-logging-1.1.3.jar`;
- `run/options.txt` with `onboardAccessibility:false`, `skipMultiplayerWarning:true`,
  `joinedFirstServer:true` (first-run onboarding otherwise blocks quickPlay);
- scratch-only `[E2E-1204]` `System.out` probes in `ClientState.onChallenge/onModeState/onOpenGui/
  onAuthResult` and a scratch `e2e.E2EDriver` (sends chat `/register` via
  `player.connection.sendCommand(...)`, or calls `ClientState.submit(true,pw,pw)` in GUI mode;
  after AUTHENTICATED waits for `ReceivingLevelScreen` to clear then injects W into
  `MovementInputUpdateEvent` for 60 ticks — real key state is released when the dev window is
  unfocused on the shared desktop). These probes are **not** in the product jar.
- `run/config/unilogin/client.json` `lastUiMode:"CHAT"` used for the chat-path runs (GUI runs use
  the default AUTO → server sends `ModeState GUI` + `OpenGui`).

| run | state | observed |
| --- | --- | --- |
| real1 | first dev launch | duplicate `commons-logging` module ResolutionException (dev env only) |
| real2 | after commons-logging fix | refmap SRG targets not found in dev (`m_91152_` InvalidInjection) → added `mixin.env.remapRefMap` |
| real3/4 | after mixin.env fix | "constructed 0 mods" (dev run scans `build/resources/main`) → `resourcesDir` patch |
| real5 | after resourcesDir patch | `Connecting to 127.0.0.1, 25904` → `Connected to a modded server.` → server `DevPlayer joined the game` + `void isolation: DevPlayer -> unilogin:void`; no mismatch; after 60s server `Login timed out (60s)` disconnect reached client. |
| **real6** | P0 verified (default AUTO/GUI) | `onChallenge phase=DISCONNECTED attempts=3 timeout=60`; `sent ClientHello ... preferredUiMode=0`; `onModeState mode=1 guiOpen=1`; `onOpenGui form=2` → GUI opened. |
| **real7** | **pre-P1** (old `parseAuthResult`, CHAT mode) | onChallenge → ModeState mode=2 (CHAT) → driver chat `/register` → server: `E2EChat ... joined`, void, **`returned to minecraft:overworld`**, client chat: `[UniLogin] Registration successful. You are now logged in.` — but **no `onAuthResult`**, `driver.tick phase=CHAT_MODE locked=true` repeatedly (local lock never released; stuck until reconnect). Reproduces the P1 bug on a real Forge client. |
| real8 | P1 fix in scratch, CHAT | `onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE` → `onAuthResult -> AUTHENTICATED locked=false`; AUTHENTICATED observed at overworld pos; W injected immediately while `ReceivingLevelScreen` was open → dz=0 (too early, harness timing). |
| **real9** | P1 fix, CHAT, driver waits for screen | same proactive OK → `AUTHENTICATED locked=false`; `start W movement (locked=false screen=null) pos=25.5,71.0,83.5` → `after W 60 ticks dx=0.0 dz=1.2 locked=false screen=null pos=25.5,71.0,84.7` (server accepted the walk; no snap). |
| **real10** | GUI submit path | `onOpenGui form=2`; `GUI OPEN -> ClientState.submit(register) returned null` (pendingId=3578739676869755110); `onAuthResult action=2 rid=3578739676869755110 code=0 method=1 proactive=false phase=SUBMITTING` → `AUTHENTICATED locked=false`; W → `dz=2.2` (pos 6.5,71,78.5 → 6.5,69,80.7; walked off a ledge). |

No `mismatched mod channel list` / `rejected their server side version number` appears in any of
real5–real10 client logs (client latest.log). `real6` client `latest.log` around connect:

```
[26Dec2026 08:59:18.626] [Render thread/INFO] [net.minecraft.client.gui.screens.ConnectScreen/]: Connecting to 127.0.0.1, 25904
[26Dec2026 08:59:21.315] [Render thread/INFO] [net.minecraftforge.common.ForgeHooks/]: Connected to a modded server.
```

Server log for real6:

```
[08:59:21] [Server thread/INFO] [minecraft/PlayerList]: DevPlayer[/127.0.0.1:61134] logged in with entity id 339 at (17.5, 70.0, 75.5)
[08:59:21] [Server thread/INFO] [minecraft/MinecraftServer]: DevPlayer joined the game
[08:59:21] [Server thread/INFO] [UniLogin/]: UniLogin void isolation: DevPlayer -> unilogin:void at (-37887.5,100.0,-324607.5) [return minecraft:overworld (17.5,70.0,75.5) gamemode=SURVIVAL]
```

Server log for real9 (chat register) and real10 (GUI register):

```
[09:07:40] [minecraft/PlayerList]: E2EChat3[/127.0.0.1:53993] logged in ... at (25.5, 71.0, 83.5)
[09:07:42] [UniLogin/]: UniLogin void isolation: E2EChat3 returned to minecraft:overworld at (25.5,71.0,83.5) gamemode=SURVIVAL
[09:09:28] [minecraft/PlayerList]: E2EChat4[/127.0.0.1:60117] logged in ... at (6.5, 71.0, 78.5)
[09:09:31] [UniLogin/]: UniLogin void isolation: E2EChat4 returned to minecraft:overworld at (6.5,71.0,78.5) gamemode=SURVIVAL
```

Limits of this evidence:
- This is a **dev runClient** real client (Mojmap-named dev runtime), not the official Forge
  installer production client; production jar is reobf/SRG + refmap and was not launched by an
  installer in this run. Connection/auth logic (Forge channel negotiation, ClientState frames) is
  the same code; the dev harness needed the `mixin.env.remapRefMap` property for the existing
  refmap-based client mixins. No on-screen screenshot was captured (CUA application approval was
  unavailable in this delegated session); state is from real client logs + scratch-only probes.
- Driver-triggered register/submit uses the real client code paths (`sendCommand` →
  ServerboundChatCommandPacket; `ClientState.submit` → AuthSubmit channel frame), but was not
  typed by hand through the GUI.
- Full raw logs (with repeated driver.tick lines) are in
  `D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\logs\` (`real6-challenge-gui-console.log`,
  `real7-prechatfix-console.log`, `real8-postfix-chat-console.log`,
  `real9-postfix-chat-move-console.log`, `real10-gui-submit-console.log`, matching server consoles).
  Excerpts are copied next to this file as `real-client-1204-*.log`.
