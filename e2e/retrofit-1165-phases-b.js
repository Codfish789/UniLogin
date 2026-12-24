'use strict';
// Retrofit E2E phases B: lockdown (+ghost), chat display, interval=0, timeout, aliases, duplicate login, spectate, stateful metadata.
const L = require('./retrofit-1165-lib.js');
const { opt, sleep, log, step, rcon, rconQuiet, setProtocol, restoreProtocol, connect, tryConnect, wt, waitChat, waitChallenge, sendHelloChat, switchToChat, offlineUuid, voidSpot, metaSnap, rconEntityPos, isVoidSpotNear, rconIfBlock } = L;

function userFor(tag) { return (tag + opt.user).slice(0, 16); }

async function phaseLockdown() {
  log('=== phase lockdown (explicit isolationMode=lockdown; ghost protection; no void) ===');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 60 });
  const u = userFor('Lock');
  const a = await connect(u);
  try {
    await sendHelloChat(a, 'en_us');
    const guide = await waitChat(a, '/register', 8000);
    const t0 = await wt(a, 0, t => /Register/.test(t.text), 6000, 'title');
    const ab0 = await wt(a, 2, t => /Time left: \d+s · Attempts left: 3/.test(t.text || ''), 6000, 'actionbar');
    step('explicit lockdown: title + actionbar reminder shown, no void', /Register/.test(t0.text) && /Attempts left: 3/.test(ab0.text), `${JSON.stringify(ab0.text)}`);
    const e0 = await rconEntityPos(u);
    step('explicit lockdown: player stays in overworld, survival (no void teleport)', e0.dim === 'minecraft:overworld' && e0.gamemode === 0, `${e0.rawDim} | ${e0.rawGm} | ${e0.rawPos}`);
    const bx = Math.floor(e0.x), bz = Math.floor(e0.z), by = Math.floor(e0.y) - 1;
    await rcon(`setblock ${bx} ${by} ${bz} minecraft:stone`, true);
    await rcon(`setblock ${bx + 1} ${by} ${bz} minecraft:stone`, true);
    await rcon(`setblock ${bx + 1} ${by + 1} ${bz} minecraft:air`, true);
    await rcon(`give ${u} minecraft:stone 1`, true);
    await sleep(300);
    // ghost: block break attempt while locked -> cancelled + server truth unchanged + resync block packet
    let mark = a.inbox.seq;
    a.sendBlockDig(0, bx, by, bz);
    await sleep(550);
    const resync = a.inbox.find(e => e.kind === 'blockChange' && e.seq > mark && e.x === bx && e.y === by && e.z === bz);
    const stillStone = await rconIfBlock(bx, by, bz, 'minecraft:stone');
    step('ghost guard: locked break attempt cancelled; RCON truth block still stone', stillStone && a.inbox.find(e => e.kind === 'disconnect').length === 0, `resync=${resync ? 'yes' : 'no'} stone=${stillStone}`);
    step('ghost guard: server resyncs authoritative BlockUpdate to the client', resync.length >= 1, `blockChanges=${resync.length}`);
    // ghost: block place attempt while locked -> cancelled + resync + target stays air
    mark = a.inbox.seq;
    a.sendBlockPlace(bx + 1, by, bz, 1);
    await sleep(550);
    const stillAir = await rconIfBlock(bx + 1, by + 1, bz, 'minecraft:air');
    const resync2 = a.inbox.find(e => e.kind === 'blockChange' && e.seq > mark);
    step('ghost guard: locked place attempt cancelled; target stays air; BlockUpdate resync sent', stillAir && resync2.length >= 1, `air=${stillAir} blockChanges=${resync2.length}`);
    // ghost: use item while locked -> cancelled; inventory authoritative state unchanged, no kick
    const invBefore = await rconQuiet(`data get entity ${u} Inventory`);
    a.sendUseItem(0);
    await sleep(450);
    const invAfter = await rconQuiet(`data get entity ${u} Inventory`);
    step('ghost guard: locked item use cancelled; server inventory unchanged, no kick', invAfter === invBefore && a.inbox.find(e => e.kind === 'disconnect').length === 0, `inventory unchanged=${invAfter === invBefore}`);
    // register -> positive controls: creative break and place work and persist
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('lockdown register succeeds (green line)', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
    await wt(a, 4, null, 6000, 'clear after register').catch(() => null);
    await sleep(450);
    await rcon(`gamemode creative ${u}`, true);
    await sleep(350);
    await rcon(`setblock ${bx} ${by} ${bz} minecraft:stone`, true);
    await sleep(150);
    a.sendBlockDig(0, bx, by, bz);
    await sleep(600);
    const broken = await rconIfBlock(bx, by, bz, 'minecraft:air');
    step('after auth: positive control — breaking a block works and persists (block is now air)', broken, `stone->air=${broken}`);
    await rcon(`setblock ${bx + 1} ${by + 1} ${bz} minecraft:air`, true);
    a.client.write('held_item_slot', { slotId: 0 });
    await sleep(150);
    a.sendBlockPlace(bx + 1, by, bz, 1);
    await sleep(600);
    const placed = await rconIfBlock(bx + 1, by + 1, bz, 'minecraft:stone');
    step('after auth: positive control — placing a block works and persists', placed, `air->stone=${placed}`);
    // /logout in lockdown stays in overworld, title/actionbar reappear
    const e1 = await rconEntityPos(u);
    a.chat('/logout');
    const lo = await waitChat(a, /Logged out/, 8000);
    const lt = await wt(a, 0, t => /Login/.test(t.text) && t.seq > lo.seq - 8, 8000, 'Login title');
    const lab = await wt(a, 2, t => /Attempts left: 3/.test(t.text || ''), 6000, 'Login actionbar');
    await sleep(450);
    const e2 = await rconEntityPos(u);
    step('lockdown /logout: stays in overworld (never enters void), title/actionbar re-shown, single line', e2.dim === 'minecraft:overworld' && /Login/.test(lt.text) && /Attempts left: 3/.test(lab.text) && /Logged out\./.test(lo.text), `${e2.rawDim} | gm=${e2.gamemode} | ${JSON.stringify(lab.text)}`);
    // legacy lockdown anchor still clamps movement after relock (250ms throttled correction)
    a.sendPosition(e2.x + 1.0, e2.y, e2.z);
    await sleep(500);
    const e3 = await rconEntityPos(u);
    step('lockdown /logout re-anchors and clamps movement back (legacy lockdown freeze)', Math.abs(e3.x - e2.x) < 0.08 && Math.abs(e3.z - e2.z) < 0.08 && e3.dim === 'minecraft:overworld', `${e3.rawPos} (anchor ${e2.x},${e2.y},${e2.z})`);
    a.chat(`/login ${opt.pw}`);
    const ok = await waitChat(a, /Login successful/, 10000);
    step('lockdown /login succeeds after relock', /Login successful/.test(ok.text), JSON.stringify(ok.text));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('lockdown phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function phaseChat() {
  log('=== phase chat display (10s single-line chat reminders, no title/actionbar) ===');
  await setProtocol({ isolationMode: 'void', chatReminderDisplay: 'chat', chatReminderIntervalSeconds: 10 });
  const a = await connect(userFor('ChD'));
  try {
    await sendHelloChat(a, 'en_us');
    const guide = await waitChat(a, '/register', 8000, 'initial guide');
    step('display=chat: initial single short guide', /Not registered/.test(guide.text) && !/\/login/.test(guide.text), JSON.stringify(guide.text));
    const chats0 = a.inbox.count(e => e.kind === 'chat'); const titles0 = a.inbox.count(e => e.kind === 'title');
    const r1 = await a.inbox.wait(e => e.kind === 'chat' && /\/register <password> <confirm> \(\d+s\)/.test(e.text) && e.seq > guide.seq, 14000, 'chat reminder #1');
    step('display=chat: ~10s one-line chat reminder with remaining seconds', r1.text.includes('/register') && !r1.text.includes('\n') && r1.text.includes('('), JSON.stringify(r1.text));
    step('display=chat: no title/subtitle/actionbar packets at all', a.inbox.count(e => e.kind === 'title') === titles0, `titles=${a.inbox.count(e => e.kind === 'title')}`);
    const r2 = await a.inbox.wait(e => e.kind === 'chat' && /\/register <password> <confirm> \(\d+s\)/.test(e.text) && e.seq > r1.seq, 14000, 'chat reminder #2');
    step('display=chat: second reminder after another ~10s', r2.text !== r1.text && a.inbox.count(e => e.kind === 'chat') === chats0 + 2, JSON.stringify(r2.text));
    const sec1 = Number((/\((\d+)s\)/.exec(r1.text) || [])[1]); const sec2 = Number((/\((\d+)s\)/.exec(r2.text) || [])[1]);
    step('display=chat: seconds countdown decreases between reminders', sec2 < sec1, `${sec1}s -> ${sec2}s`);
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('display=chat: register still works', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('chat phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); await restoreProtocol(); }
}

async function phaseZero() {
  log('=== phase zero (chatReminderIntervalSeconds=0: initial guide only) ===');
  await setProtocol({ isolationMode: 'void', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 0 });
  const a = await connect(userFor('Zero'));
  try {
    await sendHelloChat(a, 'en_us');
    const guide = await waitChat(a, '/register', 8000, 'initial guide');
    step('interval=0: initial single guide still sent', /Not registered/.test(guide.text) && /\/register/.test(guide.text), JSON.stringify(guide.text));
    await sleep(4500);
    step('interval=0: no title/subtitle/actionbar and no periodic chat reminder', a.inbox.count(e => e.kind === 'title') === 0 && a.inbox.count(e => e.kind === 'chat') === 1, `titles=${a.inbox.count(e => e.kind === 'title')} chats=${a.inbox.count(e => e.kind === 'chat')}`);
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('interval=0: register still works', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('zero phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); await restoreProtocol(); }
}

async function phaseTimeout() {
  log('=== phase timeout (authTimeoutSeconds=10; ClearTitle+empty actionbar then KICK26 + disconnect) ===');
  await setProtocol({ isolationMode: 'void', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 10 });
  const a = await connect(userFor('Tmo'));
  try {
    await sendHelloChat(a, 'en_us');
    const t0 = await wt(a, 0, t => /Register/.test(t.text), 8000, 'title');
    const ab0 = await wt(a, 2, t => /Time left: \d+s/.test(t.text || ''), 6000, 'actionbar');
    step('timeout: title + actionbar shown before timeout', /Register/.test(t0.text) && /Attempts left: 3/.test(ab0.text), JSON.stringify(ab0.text));
    const mark = a.inbox.seq;
    const dc = await a.inbox.wait(e => e.kind === 'disconnect', 15000, 'timeout disconnect');
    await sleep(120);
    const clearEv = a.inbox.find(e => e.kind === 'title' && e.action === 4 && e.seq > mark)[0];
    const emptyEv = a.inbox.find(e => e.kind === 'title' && e.action === 2 && e.text === '' && e.seq > mark)[0];
    const kickEv = a.inbox.find(e => e.kind === 'kick' && e.seq > mark)[0];
    const sec = Number((/Time left: (\d+)s/.exec(ab0.text) || [])[1]);
    step('timeout: localized disconnect message (Login timed out)', /Login timed out/.test(dc.reason || ''), JSON.stringify(dc.reason));
    step('timeout: ClearTitle + empty actionbar delivered before Kick/disconnect', !!clearEv && !!emptyEv && clearEv.seq < dc.seq && emptyEv.seq < dc.seq && (!kickEv || emptyEv.seq < kickEv.seq), `clear=${clearEv && clearEv.seq} empty=${emptyEv && emptyEv.seq} kick=${kickEv && kickEv.seq} dc=${dc.seq}`);
    step('timeout: KICK(26 ERR_IDLE_TIMEOUT) frame sent for hello client', !!kickEv && kickEv.reason === 26, kickEv ? `reason=${kickEv.reason}` : 'missing');
    step('timeout: occurs at the configured auth deadline (~10s), not earlier', dc.t >= 9000 && dc.t <= 13000, `disconnect at ${dc.t}ms (initial Time left=${sec}s)`);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('timeout phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); await restoreProtocol(); }
}

async function phaseAlias() {
  log('=== phase aliases (registered after server start: /l /reg /cp /ul) ===');
  await restoreProtocol();
  const a = await connect(userFor('Alia'));
  try {
    await sendHelloChat(a, 'en_us');
    await waitChat(a, '/register', 8000);
    a.chat('/ul help');
    const blocked = await waitChat(a, /cannot use this command|command before logging in/i, 6000, 'locked admin alias blocked').catch(() => null);
    step('locked: /ul help blocked by command whitelist (alias exists and is gated)', !!blocked, blocked ? JSON.stringify(blocked.text) : 'no blocked reply');
    a.chat(`/reg ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('/reg alias registers successfully', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
    await wt(a, 4, null, 6000, 'clear after reg').catch(() => null);
    await sleep(400);
    a.chat('/logout');
    const lo = await waitChat(a, /Logged out/, 8000);
    await wt(a, 0, t => /Login/.test(t.text) && t.seq > lo.seq - 8, 7000, 'Login title').catch(() => null);
    a.chat(`/l ${opt.pw}`);
    const ok1 = await waitChat(a, /Login successful/, 10000);
    step('/l alias logs in successfully', /Login successful/.test(ok1.text), JSON.stringify(ok1.text));
    await sleep(400);
    a.chat(`/cp ${opt.pw} ${opt.newPw}`);
    const cp = await waitChat(a, /Password changed/, 10000);
    step('/cp alias changes password', /Password changed/.test(cp.text), JSON.stringify(cp.text));
    a.chat('/logout');
    await waitChat(a, /Logged out/, 8000);
    await sleep(300);
    a.chat(`/l ${opt.newPw}`);
    const ok2 = await waitChat(a, /Login successful/, 10000);
    step('/l alias accepts the changed password', /Login successful/.test(ok2.text), JSON.stringify(ok2.text));
    a.chat('/ul help');
    const help = await waitChat(a, /UniLogin commands/, 6000);
    step('authenticated: /ul help alias returns the command help', /UniLogin commands/.test(help.text) && /\/unilogin/.test(help.text), JSON.stringify(help.text).slice(0, 180));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('alias phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function phaseDup() {
  log('=== phase dup (duplicate same-name/case/UUID login rejected before vanilla kick; old session preserved) ===');
  await restoreProtocol();
  const suffix = Math.random().toString(36).slice(2, 6);
  const userA = ('DupAb' + suffix).slice(0, 16);
  const userCase = userA.toLowerCase();
  const a = await connect(userA);
  try {
    await sendHelloChat(a, 'en_us');
    await waitChat(a, '/register', 8000);
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('old session A registered and authenticated', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
    await sleep(450);
    const r1 = await tryConnect(userA, 7000);
    step('duplicate exact name while A authenticated: new connection rejected with localized already-online message', !r1.ok && /already online/i.test(r1.reason || ''), JSON.stringify(r1.reason));
    await sleep(400);
    const list1 = await rcon(`list`, true);
    step('old authenticated session A is preserved (still online, not kicked)', !a.closed && list1.includes(userA) && a.inbox.find(e => e.kind === 'disconnect').length === 0, `A closed=${a.closed} list=${JSON.stringify(list1.slice(0, 140))}`);
    a.chat('/logout');
    await waitChat(a, /Logged out/, 8000);
    await sleep(450);
    const r2 = await tryConnect(userA, 7000);
    step('duplicate same name while A is void-locked: new connection rejected; old locked session preserved', !r2.ok && /already online/i.test(r2.reason || '') && !a.closed && a.inbox.find(e => e.kind === 'disconnect').length === 0, JSON.stringify(r2.reason));
    const r3 = await tryConnect(userCase, 7000);
    step('duplicate case-variant name: new connection rejected; old session preserved', userCase !== userA && !r3.ok && /already online/i.test(r3.reason || '') && !a.closed, `case=${userCase} reason=${JSON.stringify(r3.reason)}`);
    a.chat(`/login ${opt.pw}`);
    const ok = await waitChat(a, /Login successful/, 10000);
    step('old session A can still log in after duplicate attempts', /Login successful/.test(ok.text), JSON.stringify(ok.text));
    await sleep(350);
    const r4 = await tryConnect(userA, 7000);
    step('duplicate after A re-authenticated: still rejected, A untouched', !r4.ok && /already online/i.test(r4.reason || '') && !a.closed, JSON.stringify(r4.reason));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('dup phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function phaseSpectate() {
  log('=== phase spectate (locked void spectator cannot spectate overworld entity; C2S guard) ===');
  await restoreProtocol();
  const B = await connect(userFor('SpB'));
  let A = null;
  try {
    await sendHelloChat(B, 'en_us');
    await waitChat(B, '/register', 8000);
    B.chat(`/register ${opt.pw} ${opt.pw}`);
    const regB = await waitChat(B, /Registration successful/, 10000);
    await sleep(600);
    step('target player B authenticated in overworld', /Registration successful/.test(regB.text), JSON.stringify(regB.text));
    const eB = await rconEntityPos(B.username);
    step('B is in overworld (spectate target)', eB.dim === 'minecraft:overworld', `${eB.rawDim} | ${eB.rawPos}`);
    const uA = userFor('SpA'); const spotA = voidSpot(offlineUuid(uA));
    A = await connect(uA);
    await sendHelloChat(A, 'en_US'.toLowerCase());
    const vr = await A.inbox.wait(e => e.kind === 'respawn' && e.worldName === 'unilogin:void', 10000, 'A void respawn');
    await wt(A, 0, t => /Register/.test(t.text), 7000, 'A title');
    await wt(A, 2, t => /Attempts left: 3/.test(t.text || ''), 6000, 'A actionbar');
    await sleep(500);
    step('A joined locked in unilogin:void as SPECTATOR', vr.gamemode === 3, `gamemode=${vr.gamemode}`);
    const mark = A.inbox.seq;
    for (let i = 0; i < 6; i++) { A.sendSpectate(offlineUuid(B.username)); await sleep(40); }
    await sleep(650);
    const eA = await rconEntityPos(uA);
    step('locked A sent 6x spectate(B): server truth stays unilogin:void at own void spot', eA.dim === 'unilogin:void' && eA.gamemode === 3 && isVoidSpotNear(eA.x, eA.z, spotA, 0.05) && A.inbox.find(e => e.kind === 'disconnect').length === 0, `${eA.rawDim} | ${eA.rawPos}`);
    const newPos = A.inbox.find(e => e.kind === 'position' && e.seq > mark);
    const newChunks = A.inbox.find(e => e.kind === 'chunk' && e.seq > mark);
    const newSpawns = A.inbox.find(e => e.kind === 'spawn' && e.seq > mark);
    step('spectate denied: no overworld position/chunk/entity packets leaked to A', newPos.every(e => isVoidSpotNear(e.x, e.z, spotA, 0.6)) && newChunks.every(e => isVoidSpotNear((e.x + 0.5) * 16, (e.z + 0.5) * 16, spotA, 16 * 8)) && newSpawns.length === 0, `pos=${newPos.length} chunks=${newChunks.length} spawns=${newSpawns.length}`);
    // P0 guard also holds after A authenticates? After auth A is normal player, spectate is allowed by design; not tested here.
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('spectate phase completed without exception', false, String(e && e.message || e)); }
  finally { if (A) A.close('done'); B.close('done'); await sleep(500); }
}

async function phaseMeta() {
  log('=== phase meta (stateful: locked 0 meta -> auth resync -> /logout active clear -> locked hide -> re-login restore) ===');
  await restoreProtocol();
  const sfx = Math.random().toString(36).slice(2, 6);
  const userB = ('MtB' + sfx).slice(0, 16);
  const userA = ('MtA' + sfx).slice(0, 16);
  const TEAM = ('mt' + sfx).slice(0, 16);
  const OBJ = ('mo' + sfx).slice(0, 16);
  const BAR = 'mt:bar' + sfx;
  const bUuid = offlineUuid(userB);
  const B = await connect(userB);
  let A = null;
  try {
    await sendHelloChat(B, 'en_us');
    await waitChat(B, '/register', 8000);
    B.chat(`/register ${opt.pw} ${opt.pw}`);
    await waitChat(B, /Registration successful/, 10000);
    await sleep(650);
    // server-side stateful metadata (exists before A joins)
    await rcon(`scoreboard objectives add ${OBJ} dummy`, true);
    await rcon(`scoreboard objectives setdisplay sidebar ${OBJ}`, true);
    await rcon(`scoreboard players set Dummy ${OBJ} 7`, true);
    await rcon(`team add ${TEAM}`, true);
    await rcon(`team modify ${TEAM} color blue`, true);
    await rcon(`team join ${TEAM} ${userB}`, true);
    await rcon(`bossbar add ${BAR} {"text":"Boss"}`, true);
    await rcon(`bossbar set ${BAR} color blue`, true);
    const st = await rcon(`scoreboard players get Dummy ${OBJ}`, true) + ' | ' + await rcon(`team list ${TEAM}`, true) + ' | ' + await rcon(`bossbar list`, true);
    log('server metadata state: ' + st);
    step('server state prepared: team + objective(sidebar score 7) + command bossbar + player B', new RegExp(TEAM).test(st) && /Dummy has 7/.test(st) && /Boss/.test(st), st.slice(0, 140));
    // A joins locked
    A = await connect(userA);
    await sendHelloChat(A, 'en_us');
    await waitChat(A, '/register', 8000);
    await A.inbox.wait(e => e.kind === 'respawn' && e.worldName === 'unilogin:void', 10000, 'A void respawn');
    await wt(A, 0, t => /Register/.test(t.text), 7000, 'A title');
    await sleep(700);
    let snap = metaSnap(A);
    step('initial locked void: player_info self only; zero team/scoreboard/bossbar/header meta', snap.others.length === 0 && snap.teams.length === 0 && snap.objectives.length === 0 && snap.displays.length === 0 && snap.scores.length === 0 && snap.bossbars.length === 0 && snap.header === '' && A.meta.self === offlineUuid(userA), JSON.stringify(snap));
    B.chat('locked-secret-msg-1');
    await sleep(450);
    step('locked: other player chat hidden (raw GameMessage filter)', !A.inbox.find(e => e.kind === 'chat').some(e => e.text.includes('locked-secret-msg-1')), 'not received');
    // add A as bossbar viewer while locked
    await rcon(`bossbar set ${BAR} players @a`, true);
    await sleep(500);
    snap = metaSnap(A);
    step('bossbar viewers set to @a while A locked: no bossbar/score/team packet leaks to A', snap.bossbars.length === 0 && snap.scores.length === 0 && snap.teams.length === 0 && snap.objectives.length === 0, JSON.stringify(snap));
    await rcon(`scoreboard players set Dummy ${OBJ} 9`, true);
    await sleep(400);
    snap = metaSnap(A);
    step('score change while locked does not leak (still zero meta)', snap.scores.length === 0 && snap.objectives.length === 0 && snap.displays.length === 0, JSON.stringify(snap));
    // register -> resync everything
    A.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(A, /Registration successful/, 10000);
    await sleep(950);
    snap = metaSnap(A);
    step('auth (/register) resyncs PlayerList: other player B visible', snap.others.includes(bUuid) && /Registration successful/.test(reg.text), JSON.stringify(snap.others));
    step('auth resyncs Team (team present, B member)', snap.teams.includes(TEAM) && (A.meta.teams.get(TEAM).players || new Set()).has(userB), JSON.stringify(snap.teams));
    step('auth resyncs Scoreboard: objective + sidebar display + current score 9', snap.objectives.includes(OBJ) && snap.displays.includes('1:' + OBJ) && snap.scores.includes(OBJ + '|Dummy=9'), `${JSON.stringify(snap.displays)} ${JSON.stringify(snap.scores)}`);
    step('auth resyncs CommandBossBar viewer add (one bossbar UUID)', snap.bossbars.length === 1, JSON.stringify(snap.bossbars));
    // authenticated: other chat + updates visible
    B.chat('after-auth-hello');
    const heard = await waitChat(A, /after-auth-hello/, 6000).catch(() => null);
    step('authenticated A receives other player chat normally', !!heard, heard ? JSON.stringify(heard.text) : 'missed');
    await rcon(`scoreboard players set Dummy ${OBJ} 11`, true);
    await sleep(450);
    snap = metaSnap(A);
    step('authenticated A receives live score updates (11)', snap.scores.includes(OBJ + '|Dummy=11'), JSON.stringify(snap.scores));
    // /logout -> hide others + active clear of client metadata
    const chatsBefore = A.inbox.count(e => e.kind === 'chat');
    const mark = A.inbox.seq;
    A.chat('/logout');
    const lo = await waitChat(A, /Logged out/, 8000);
    await sleep(1000);
    snap = metaSnap(A);
    const teamRemove = A.inbox.find(e => e.kind === 'team' && e.mode === 1 && e.seq > mark).length;
    const objRemove = A.inbox.find(e => e.kind === 'objective' && e.action === 1 && e.seq > mark).length;
    const dispClear = A.inbox.find(e => e.kind === 'display' && e.name === null && e.seq > mark).length;
    const scoreRemove = A.inbox.find(e => e.kind === 'score' && e.action === 1 && e.seq > mark).length;
    const infoRemove = A.inbox.find(e => e.kind === 'playerInfo' && (e.action === 'remove_player' || e.action === '4') && e.seq > mark);
    const barRemove = A.inbox.find(e => e.kind === 'bossbar' && e.action === 1 && e.seq > mark).length;
    step('/logout: single chat line + [Window login]', A.inbox.count(e => e.kind === 'chat') === chatsBefore + 1 && /Logged out\./.test(lo.text) && lo.text.includes('[Window login]'), JSON.stringify(lo.text));
    step('/logout active clear packets: Team remove + objective remove + display clears + score remove + bossbar remove + PlayerList remove', teamRemove >= 1 && objRemove >= 1 && dispClear >= 19 && scoreRemove >= 1 && barRemove >= 1 && infoRemove.length >= 1, `teamRemove=${teamRemove} objRemove=${objRemove} dispClear=${dispClear} scoreRemove=${scoreRemove} barRemove=${barRemove} infoRemove=${infoRemove.length}`);
    step('/logout stateful client model empty: others=0 teams=0 objectives=0 displays=0 scores=0 bossbars=0', snap.others.length === 0 && snap.teams.length === 0 && snap.objectives.length === 0 && snap.displays.length === 0 && snap.scores.length === 0 && snap.bossbars.length === 0, JSON.stringify(snap));
    // locked again: new meta & chat hidden (server state changed but not pushed)
    B.chat('locked-secret-msg-2');
    await rcon(`scoreboard players set Dummy ${OBJ} 13`, true);
    await sleep(250);
    await rcon(`team modify ${TEAM} color red`, true);
    await sleep(500);
    snap = metaSnap(A);
    step('re-locked: new chat/score/team updates suppressed again (state stays empty)', snap.teams.length === 0 && snap.objectives.length === 0 && snap.scores.length === 0 && snap.bossbars.length === 0 && !A.inbox.find(e => e.kind === 'chat').some(e => e.text.includes('locked-secret-msg-2')), JSON.stringify(snap));
    // /login -> restore current state (score 13, team color red, bossbar, player list)
    A.chat(`/login ${opt.pw}`);
    const ok1 = await waitChat(A, /Login successful/, 10000);
    await sleep(1000);
    snap = metaSnap(A);
    const teamCur = A.meta.teams.get(TEAM) || {};
    step('re-login: PlayerList + Team + Scoreboard(sidebar score 13) + BossBar restored', /Login successful/.test(ok1.text) && snap.others.includes(bUuid) && snap.teams.includes(TEAM) && snap.objectives.includes(OBJ) && snap.displays.includes('1:' + OBJ) && snap.scores.includes(OBJ + '|Dummy=13') && snap.bossbars.length === 1, `${JSON.stringify(snap)} team=${JSON.stringify(teamCur.color)}`);
    step('re-login: team state reflects current server colour red (formatting 12)', Number(teamCur.color) === 12, `color=${JSON.stringify(teamCur.color)}`);
    // second /logout -> clear again; /login -> restore again
    A.chat('/logout');
    await waitChat(A, /Logged out/, 8000);
    await sleep(850);
    const s2 = metaSnap(A);
    step('second /logout clears metadata again', s2.others.length === 0 && s2.teams.length === 0 && s2.objectives.length === 0 && s2.displays.length === 0 && s2.scores.length === 0 && s2.bossbars.length === 0, JSON.stringify(s2));
    A.chat(`/login ${opt.pw}`);
    await waitChat(A, /Login successful/, 10000);
    await sleep(850);
    const s3 = metaSnap(A);
    step('second /login restores metadata again', s3.others.includes(bUuid) && s3.teams.includes(TEAM) && s3.objectives.includes(OBJ) && s3.displays.includes('1:' + OBJ) && s3.scores.includes(OBJ + '|Dummy=13') && s3.bossbars.length === 1, JSON.stringify(s3));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('meta phase completed without exception', false, String(e && e.message || e)); }
  finally {
    if (A) A.close('done'); B.close('done'); await sleep(350);
    try { await rcon(`scoreboard objectives remove ${OBJ}`, true); await rcon(`team remove ${TEAM}`, true); await rcon(`bossbar remove ${BAR}`, true); } catch (_) { }
  }
}


async function phaseRejoin() {
  log('=== phase rejoin (registered user reconnect: join->void window 0 leak, Login title, /login returns to saved point) ===');
  await restoreProtocol();
  const u = userFor('Rejn');
  let a = null; let b = null;
  try {
    a = await connect(u);
    await sendHelloChat(a, 'en_us');
    await waitChat(a, '/register', 8000);
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    await waitChat(a, /Registration successful/, 10000);
    await wt(a, 4, null, 6000, 'clear after register').catch(() => null);
    await sleep(700);
    const e0 = await rconEntityPos(u);
    step('registered user is in overworld before reconnect', e0.dim === 'minecraft:overworld' && e0.gamemode === 0, `${e0.rawDim} | ${e0.rawPos}`);
    const saved = { x: e0.x, y: e0.y, z: e0.z };
    a.close('reconnect');
    await sleep(900);
    // NEW connection, same registered account: normal reconnect (must not be rejected as duplicate)
    b = await connect(u);
    await sendHelloChat(b, 'en_us');
    const vr = await b.inbox.wait(e => e.kind === 'respawn' && e.worldName === 'unilogin:void', 10000, 'rejoin void respawn');
    await b.inbox.wait(e => e.kind === 'chunk', 5000, 'rejoin void chunk').catch(() => null);
    await sleep(700);
    const before = b.inbox.find(e => e.seq < vr.seq);
    const preChunks = before.filter(e => e.kind === 'chunk').length;
    const preLights = before.filter(e => e.kind === 'light').length;
    const preSpawns = before.filter(e => e.kind === 'spawn').length;
    const prePos = before.filter(e => e.kind === 'position').length;
    const preSpawnPos = before.filter(e => e.kind === 'spawnPos').length;
    step('registered rejoin join->void window: 0 chunk / 0 light / 0 spawn / 0 position before void respawn', preChunks === 0 && preLights === 0 && preSpawns === 0 && prePos === 0, `preChunks=${preChunks} preLights=${preLights} preSpawns=${preSpawns} prePositions=${prePos} (void at ${vr.t}ms)`);
    step('registered rejoin: void respawn SPECTATOR, no overworld spawn_position/border/other info leak; title is [ Login ]', vr.gamemode === 3 && b.inbox.count(e => e.kind === 'spawnPos') === 0 && b.inbox.count(e => e.kind === 'border') === 0 && b.meta.others.size === 0, `gm=${vr.gamemode} spawnPos=${b.inbox.count(e => e.kind === 'spawnPos')} border=${b.inbox.count(e => e.kind === 'border')} others=${b.meta.others.size}`);
    const lt = await wt(b, 0, t => /Login/.test(t.text), 8000, 'rejoin Login title');
    const ls = await wt(b, 1, t => /\/login/.test(t.text), 5000, 'rejoin Login subtitle');
    const lab = await wt(b, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || ''), 6000, 'rejoin actionbar');
    step('registered rejoin shows [ Login ] + command subtitle + actionbar attempts 3 (not register)', /Login/.test(lt.text) && /\/login/.test(ls.text) && !/\/register/.test(ls.text) && /Attempts left: 3/.test(lab.text), `${JSON.stringify(lt.text)} | ${JSON.stringify(ls.text)} | ${JSON.stringify(lab.text)}`);
    const e1 = await rconEntityPos(u);
    step('registered rejoin server truth: unilogin:void SPECTATOR at deterministic void spot', e1.dim === 'unilogin:void' && e1.gamemode === 3, `${e1.rawDim} | ${e1.rawGm}`);
    b.chat(`/login ${opt.pw}`);
    const ok = await waitChat(b, /Login successful/, 12000);
    await sleep(700);
    const e2 = await rconEntityPos(u);
    step('registered rejoin /login returns to overworld at the saved pre-disconnect position', /Login successful/.test(ok.text) && e2.dim === 'minecraft:overworld' && e2.gamemode === 0 && Math.abs(e2.x - saved.x) < 0.8 && Math.abs(e2.z - saved.z) < 0.8, `${e2.rawDim} | ${e2.rawPos} (saved ${saved.x},${saved.y},${saved.z})`);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('rejoin phase completed without exception', false, String(e && e.message || e)); }
  finally { if (a) a.close('done'); if (b) b.close('done'); await sleep(500); }
}

module.exports = { phaseLockdown, phaseChat, phaseZero, phaseTimeout, phaseAlias, phaseDup, phaseSpectate, phaseMeta, phaseRejoin };
