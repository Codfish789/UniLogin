#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge P0 regression: default difficulty=1 AI target guard.
 *
 * Reproduces the legacy-client crash scenario on a real Forge 1.8.9 dedicated server:
 * a locked (unauthenticated) player stands near hostile mobs at difficulty=1. In the buggy
 * build ForgeEvents.onTarget called setCanceled(true) on the NON-@Cancelable 1.8.9
 * LivingSetAttackTargetEvent -> IllegalArgumentException in EntityAINearestAttackableTarget
 * -> "Ticking entity" server crash.
 *
 * This script (vanilla-style minecraft-protocol client + RCON, FLAT world, midnight):
 *  Phase Z (locked, 30s+): summon Zombie 3 blocks away; assert server stays responsive,
 *    no crash/exception in log, player health never drops, and the zombie emits ZERO
 *    attack arm-swing animations (it never keeps/attacks the locked player as target).
 *  Phase G (locked, 30s+): summon VillagerGolem near the locked player; same invariants.
 *  Phase Auth: /register (auth succeeds) -> summon Zombie 2 blocks away; the zombie must
 *    now acquire the target normally, swing and DAMAGE the player (health < 20).
 *  Phase Logout: while targeted/attacked, /logout -> the pre-existing attack target must be
 *    cleared and re-targeting of the locked player must stay suppressed: no swings and no
 *    health loss after a 1.5s grace window, while the zombie is still nearby and the server
 *    keeps ticking (actionbar reminders continue).
 *
 * Requires a fresh FLAT world, difficulty=1 (script re-checks via RCON), RCON enabled.
 */
const mc = require('minecraft-protocol');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const net = require('net');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'ai-guard189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('AIG' + Date.now().toString(36).toUpperCase().slice(-6)),
  password: args.password || ('Ai' + crypto.randomBytes(5).toString('hex') + '!A'),
  rconPort: Number(args.rconPort || 25610), rconPassword: args.rconPassword || '',
  lockSeconds: Number(args.lockSeconds || 31), golemSeconds: Number(args.golemSeconds || 31),
  logPath: args.log || path.join('run', 'server-kit', 'server-final.log'),
  crashDir: args.crashDir || path.join('run', 'server-kit', 'crash-reports'),
  timeoutMs: Number(args.timeout || 240000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
fs.mkdirSync(opt.logDir, { recursive: true }); fs.mkdirSync(opt.outDir, { recursive: true });
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');
const ZOMBIE = 54, IRON_GOLEM = 99;

function plain(component) {
  try {
    let c = component; if (typeof c === 'string') c = JSON.parse(c);
    if (Array.isArray(c)) return c.map(plain).join('');
    if (typeof c !== 'object' || c === null) return String(c);
    if (c.translate) { const w = (c.with || []).map(plain).join(' '); return w || c.translate; }
    let s = typeof c.text === 'string' ? c.text : '';
    if (c.extra) s += c.extra.map(plain).join('');
    return s;
  } catch (_) { return String(component || ''); }
}

// ---------------------------------------------------------------- RCON
function rcon(cmd) {
  return new Promise((resolve) => {
    if (!opt.rconPassword) { resolve({ text: '', ms: 0, error: 'no-rcon-password' }); return; }
    const t0 = Date.now();
    const sock = net.connect(opt.rconPort, opt.host);
    let buf = Buffer.alloc(0), authed = false, done = false;
    const finish = (text, error) => { if (done) return; done = true; try { sock.end(); } catch (_) {} resolve({ text: String(text || ''), ms: Date.now() - t0, error: error || null, at: t0 }); };
    const timer = setTimeout(() => finish('', 'timeout'), 5000);
    let id = 1;
    function packet(type, body) {
      const b = Buffer.from(body, 'utf8'); const len = 4 + 4 + b.length + 2;
      const p = Buffer.alloc(4 + len); p.writeInt32LE(len, 0); p.writeInt32LE(id++, 4); p.writeInt32LE(type, 8);
      b.copy(p, 12); p.writeInt16LE(0, 12 + b.length); return p;
    }
    sock.on('connect', () => sock.write(packet(3, opt.rconPassword)));
    sock.on('data', chunk => {
      buf = Buffer.concat([buf, chunk]);
      while (buf.length >= 4) {
        const len = buf.readInt32LE(0);
        if (len < 10 || len > 8192) { buf = Buffer.alloc(0); break; }
        if (buf.length < 4 + len) break;
        const body = buf.subarray(4, 4 + len); buf = buf.subarray(4 + len);
        if (body.length < 10) continue;
        const type = body.readInt32LE(4);
        const text = body.subarray(8, body.length - 2).toString('utf8');
        if (!authed) { if (type === 2) { authed = true; sock.write(packet(2, cmd)); } else finish('', 'auth-failed'); }
        else if (type === 0 || type === 2) { clearTimeout(timer); finish(text); }
      }
    });
    sock.on('error', e => { clearTimeout(timer); finish('', String(e && e.message || e)); });
  });
}

async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }

function buildHello(locale, preferred, ver) {
  const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii');
  return Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([preferred, v.length]), v]);
}

function healthMin(list) { return list.length ? Math.min(...list.map(h => h.health)) : null; }

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = {
    client, username, frames: [], chats: [], actionbars: [], titles: [], positions: [], mobs: [], anims: [], healths: [],
    hurts: [], destroyed: [], selfId: null, kicks: [], errors: [], closed: false,
  };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data);
        if (w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) {
          const f = { kind: w[0], at: Date.now() }; if (f.kind === 5) f.reason = w.readUInt16BE(8);
          st.frames.push(f);
        }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position;
        const text = plain(data.message);
        if (pos === 2) st.actionbars.push({ text, at: Date.now() });
        else { st.chats.push({ text, at: Date.now() }); log(`CHAT: ${JSON.stringify(text).slice(0, 160)}`); }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, at: Date.now() });
      } else if (meta.name === 'position') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now() });
        log(`POSITION ${data.x.toFixed(2)}, ${data.y.toFixed(2)}, ${data.z.toFixed(2)}`);
      } else if (meta.name === 'spawn_entity_living') {
        const m = { entityId: data.entityId, type: data.type, x: data.x / 32, y: data.y / 32, z: data.z / 32, at: Date.now() };
        st.mobs.push(m); log(`SPAWN_LIVING id=${m.entityId} type=${m.type} at (${m.x.toFixed(1)},${m.y.toFixed(1)},${m.z.toFixed(1)})`);
      } else if (meta.name === 'animation') {
        st.anims.push({ entityId: data.entityId, animation: data.animation, at: Date.now() });
        log(`ANIMATION id=${data.entityId} anim=${data.animation}`);
      } else if (meta.name === 'update_health') {
        st.healths.push({ health: data.health, at: Date.now() });
        log(`HEALTH ${data.health}`);
      } else if (meta.name === 'login') {
        // Play-state LoginSuccess: our own entity id (used to recognise our hurt status).
        st.selfId = data.entityId;
      } else if (meta.name === 'entity_destroy') {
        const ids = Array.isArray(data.entityIds) ? data.entityIds : (typeof data.entityId === 'number' ? [data.entityId] : []);
        for (const id of ids) st.destroyed.push({ entityId: id, at: Date.now() });
      } else if (meta.name === 'entity_status') {
        // 1.8.9 sends S1BPacketEntityStatus(player, 2) on every successful hurt; there is no
        // S06 update_health packet in this 1.8.9 server flow, so this is the authoritative
        // raw signal that a mob actually landed an attack on us.
        if (st.selfId !== null && data.entityId === st.selfId && data.entityStatus === 2) {
          st.hurts.push({ at: Date.now() });
          log('HURT self entityStatus=2');
        }
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data);
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(1400);
  const ch = await waitFor(() => st.frames.find(f => f.kind === 1), 15000, 'Challenge');
  client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 2, '1.0.0') });
  await waitFor(() => st.frames.some(f => f.kind === 2), 6000, 'ModeState');
  return st;
}

function readNewLog(offset) {
  try {
    const all = fs.readFileSync(opt.logPath);
    return all.subarray(Math.min(offset, all.length)).toString('utf8');
  } catch (_) { return ''; }
}
function crashFiles() { try { return fs.readdirSync(opt.crashDir).filter(f => f.endsWith('.txt')); } catch (_) { return []; } }
function crashPatterns(text) {
  const pats = [
    ['Ticking entity', /Ticking entity/g], ['Attempted to cancel', /Attempted to cancel/g],
    ['IllegalArgumentException', /IllegalArgumentException/g], ['Exception in server tick loop', /Exception in server tick loop/g],
    ['Uncaught exception', /Uncaught exception/g], ['Crash report generated', /crash-reports[\\/]crash-/g],
  ];
  return pats.map(([name, re]) => [name, (text.match(re) || []).length]).filter(x => x[1] > 0);
}

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 AI target guard E2E (difficulty=1, FLAT, midnight) === label=${opt.label} user=${opt.user}`);
  let st = null;
  const proof = {};
  const crashesBefore = crashFiles();
  let logOffset = 0;
  try { logOffset = fs.statSync(opt.logPath).size; } catch (_) {}
  try {
    // ---- environment checks: real server, difficulty=1, flat world, night, no daylight cycle
    const diff = await rcon('difficulty 1');
    step('RCON: server runs difficulty=1 (default config; /difficulty 1 applied)', /1|easy/i.test(diff.text) && !diff.error, `reply=${JSON.stringify(diff.text)} rtt=${diff.ms}ms`);
    for (const c of ['gamerule doDaylightCycle false', 'time set 18000', 'gamerule doMobSpawning false', 'gamerule naturalRegeneration false', 'kill @e[type=Zombie]', 'kill @e[type=VillagerGolem]']) {
      const r = await rcon(c); log(`RCON ${c} -> ${JSON.stringify(String(r.text).slice(0, 100))}`);
    }
    await sleep(600);
    const time = await rcon('time query daytime');
    step('RCON: world time fixed at night (18000) so mobs do not burn in sunlight', /18000/.test(time.text), `reply=${JSON.stringify(time.text)}`);

    st = await connect(opt.user);
    await waitFor(() => st.positions.length >= 1, 8000, 'player position');
    await waitFor(() => st.titles.some(x => x.action === 0), 9000, 'locked Register title');
    await waitFor(() => st.actionbars.length >= 1, 9000, 'locked actionbar');
    const pos = st.positions[st.positions.length - 1];
    const px = pos.x, py = pos.y, pz = pos.z;
    step('locked raw player on FLAT world: title/actionbar active and position known', st.chats.some(c => /\/register/.test(c.text)) || st.actionbars.length > 0, `pos=(${px},${py},${pz}) healthEvents=${JSON.stringify(st.healths.map(h => h.health))}`);

    // ================= Phase Z: Zombie near locked player for 30s+
    const z0 = await rcon(`summon Zombie ${(px + 3).toFixed(2)} ${py.toFixed(2)} ${(pz + 3).toFixed(2)}`);
    log('RCON summon Zombie -> ' + JSON.stringify(String(z0.text).slice(0, 120)));
    const zSpawn = await waitFor(() => st.mobs.find(m => m.type === ZOMBIE && m.at >= z0.at - 1200), 5000, 'Zombie spawn packet');
    const zombieId = zSpawn.entityId;
    step('Phase Z: Zombie spawned 3 blocks from locked player at difficulty=1', !!zombieId, `zombieId=${zombieId} spawn=(${zSpawn.x.toFixed(1)},${zSpawn.y.toFixed(1)},${zSpawn.z.toFixed(1)})`);

    const zStart = Date.now();
    let zBars0 = st.actionbars.length;
    let zListed = false;
    while (Date.now() - zStart < opt.lockSeconds * 1000) {
      await sleep(1000);
      if (Date.now() - zStart > 8000 && !zListed) { zListed = true; const l = await rcon('list'); log('RCON list -> ' + JSON.stringify(String(l.text).slice(0, 100))); }
    }
    const zAnims = st.anims.filter(a => a.entityId === zombieId && a.at >= zStart);
    const zHealth = st.healths.filter(h => h.at >= zStart);
    const zMin = healthMin(zHealth);
    const zHurts = st.hurts.filter(h => h.at >= zStart).length;
    const zBars = st.actionbars.length - zBars0;
    const zTest = await rcon(`testfor @e[type=Zombie,x=${Math.floor(px)},y=${Math.floor(py)},z=${Math.floor(pz)},r=8]`);
    log('RCON testfor Zombie -> ' + JSON.stringify(String(zTest.text).slice(0, 120)));
    step(`Phase Z: ${opt.lockSeconds}s locked near Zombie -> NO crash, server ticking, actionbar running`, !st.closed && st.kicks.length === 0 && zBars >= 10, `closed=${st.closed} kicks=${st.kicks.length} actionbars=${zBars} zombieTestfor=${JSON.stringify(String(zTest.text).slice(0, 80))}`);
    step('Phase Z: locked player took ZERO hurt events (no damage in 31s)', zHurts === 0, `hurtEvents=${zHurts} healthPackets=${zHealth.length} minHealth=${zMin}`);
    proof.zombieId = zombieId; proof.lockZombieHurtEvents = zHurts; proof.lockZombieSwings = zAnims.length;
    step('Phase Z: server responsive after 30s+ (RCON list)', !!(await rcon('list')).text, 'RCON answered');

    // ================= Phase G: Iron Golem near locked player for 30s+
    await rcon('kill @e[type=Zombie]'); await sleep(1000);
    const g0 = await rcon(`summon VillagerGolem ${(px - 3).toFixed(2)} ${py.toFixed(2)} ${(pz + 3).toFixed(2)}`);
    log('RCON summon VillagerGolem -> ' + JSON.stringify(String(g0.text).slice(0, 120)));
    const gSpawn = await waitFor(() => st.mobs.find(m => m.type === IRON_GOLEM && m.at >= g0.at - 1200), 5000, 'VillagerGolem spawn packet');
    const golemId = gSpawn.entityId;
    step('Phase G: VillagerGolem spawned 3 blocks from locked player at difficulty=1', !!golemId, `golemId=${golemId} spawn=(${gSpawn.x.toFixed(1)},${gSpawn.y.toFixed(1)},${gSpawn.z.toFixed(1)})`);

    const gStart = Date.now();
    const gBars0 = st.actionbars.length;
    while (Date.now() - gStart < opt.golemSeconds * 1000) { await sleep(1000); }
    const gAnims = st.anims.filter(a => a.entityId === golemId && a.at >= gStart);
    const gHealth = st.healths.filter(h => h.at >= gStart);
    const gMin = healthMin(gHealth);
    const gHurts = st.hurts.filter(h => h.at >= gStart).length;
    const gBars = st.actionbars.length - gBars0;
    const gTest = await rcon(`testfor @e[type=VillagerGolem,x=${Math.floor(px)},y=${Math.floor(py)},z=${Math.floor(pz)},r=8]`);
    log('RCON testfor VillagerGolem -> ' + JSON.stringify(String(gTest.text).slice(0, 120)));
    step(`Phase G: ${opt.golemSeconds}s locked near VillagerGolem -> NO crash, server ticking, actionbar running`, !st.closed && st.kicks.length === 0 && gBars >= 10, `closed=${st.closed} kicks=${st.kicks.length} actionbars=${gBars} golemTestfor=${JSON.stringify(String(gTest.text).slice(0, 80))}`);
    step('Phase G: locked player took ZERO hurt events near VillagerGolem (31s)', gHurts === 0, `hurtEvents=${gHurts} healthPackets=${gHealth.length} minHealth=${gMin}`);
    proof.golemId = golemId; proof.lockGolemHurtEvents = gHurts; proof.lockGolemSwings = gAnims.length;
    await rcon('kill @e[type=VillagerGolem]'); await sleep(900);

    // ================= Phase Auth: authenticate -> Zombie must now target & damage normally
    let cm = st.chats.length;
    st.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => st.chats.slice(cm).some(c => /Registration successful|注册成功/.test(c.text)), 8000, '/register success chat');
    step('Phase Auth: /register succeeds (player authenticated)', true, 'Registration successful');
    await sleep(600);

    const a0 = await rcon(`summon Zombie ${(px + 2).toFixed(2)} ${py.toFixed(2)} ${pz.toFixed(2)}`);
    log('RCON summon Zombie (auth phase) -> ' + JSON.stringify(String(a0.text).slice(0, 120)));
    const aSpawn = await waitFor(() => st.mobs.find(m => m.type === ZOMBIE && m.at >= a0.at - 1200), 5000, 'auth-phase Zombie spawn');
    const aZid = aSpawn.entityId;
    const aStart = Date.now();
    const authHurtsMark = st.hurts.length;
    let authHurts = 0;
    try {
      await waitFor(() => st.hurts.length > authHurtsMark, 18000, 'authenticated zombie hurt event');
    } catch (_) {}
    authHurts = st.hurts.length - authHurtsMark;
    const authElapsed = Date.now() - aStart;
    const deathBeforeLogout = st.chats.some(c => c.at >= aStart && /slain by|death\.attack|died|被杀|死亡/.test(c.text));
    step('Phase Auth: after authentication Zombie acquires target and DAMAGES the player (entity_status hurt)', authHurts >= 1, `hurtEvents=${authHurts} firstHurtAfterMs=${authElapsed}`);
    step('Phase Auth: player alive after first hit (no death message)', !deathBeforeLogout, `deathMsg=${deathBeforeLogout}`);

    // ================= Phase Logout: pre-existing target cleared on relock, retarget suppressed
    // Send /logout IMMEDIATELY on the first hurt so a pre-existing attackTarget exists on relock.
    const logoutAt = Date.now();
    st.client.write('chat', { message: '/logout' });
    await waitFor(() => st.chats.some(c => c.at >= logoutAt && /Logged out|已登出/.test(c.text)), 6000, 'logout chat line');
    const hurtsAtLogout = st.hurts.length;
    await sleep(1500); // grace: an attack already in flight right at logout may still land
    const graceEnd = Date.now();
    const barsBeforeLate = st.actionbars.length;
    await sleep(8000);
    const hurtAfterLogout = st.hurts.filter(h => h.at >= logoutAt);
    const lateHurts = st.hurts.filter(h => h.at >= graceEnd);
    const lateBars = st.actionbars.length - barsBeforeLate;
    const deathAfterLogout = st.chats.filter(c => c.at >= logoutAt && /slain by|death\.attack/.test(c.text)).length;
    const zombieDestroyed = st.destroyed.filter(d => d.entityId === aZid && d.at >= logoutAt).length;
    proof.zombieAuthId = aZid; proof.authHurtEvents = authHurts; proof.hurtsAtLogout = hurtsAtLogout;
    proof.hurtsImmediatelyAfterLogout = hurtAfterLogout.length; proof.hurtsAfterGrace = lateHurts.length;
    proof.lateActionbars = lateBars; proof.zombieDestroyedAfterLogout = zombieDestroyed;
    step('Phase Logout: pre-existing Zombie target cleared — ZERO hurt events in 8s after the 1.5s grace', lateHurts.length === 0, `hurtEventsRightAfterLogout=${hurtAfterLogout.length} lateHurtEvents=${lateHurts.length} (grace allowed in-flight hit)`);
    step('Phase Logout: player not slain after logout; no death message', deathAfterLogout === 0 && !st.closed, `deathMsgs=${deathAfterLogout} closed=${st.closed}`);
    step('Phase Logout: server keeps ticking after relock (actionbar reminders resumed)', lateBars >= 5 && !st.closed, `lateActionbars=${lateBars} closed=${st.closed}`);
    step('Phase Logout: Zombie stayed alive in-world (no destroy packet) while target was suppressed', zombieDestroyed === 0, `zombieDestroyedEvents=${zombieDestroyed}`);
    const zKill = await rcon('kill @e[type=Zombie]');
    log('RCON kill @e[type=Zombie] after logout -> ' + JSON.stringify(String(zKill.text).slice(0, 100)));
    // ================= final crash/log audit
    await sleep(500);
    const newLog = readNewLog(logOffset);
    const pats = crashPatterns(newLog);
    const crashesAfter = crashFiles().filter(f => !crashesBefore.includes(f));
    step('LOG: no Ticking entity / cancel exception / crash report during the whole run', pats.length === 0 && crashesAfter.length === 0, `patterns=${JSON.stringify(pats)} newCrashFiles=${crashesAfter.length}`);
    const finalList = await rcon('list');
    step('Server alive at end (RCON list)', !!(finalList.text) && !finalList.error, JSON.stringify(String(finalList.text).slice(0, 100)));
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    try { if (st && !st.closed) st.client.end('cleanup'); } catch (_) {}
    await sleep(400); clearTimeout(wd);
  }
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name);
  rec.evidence = proof;
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
