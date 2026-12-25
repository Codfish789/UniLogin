#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.10.2-Forge raw Protection / negative-coordinate / mob-target E2E.
 *  - locked: C07/C08 dropped + SPacketBlockChange resync at negative coordinates;
 *    movement clamped; spectate dropped; no crash;
 *  - hostile zombie summoned next to the locked player: the mob must not keep the
 *    locked player as attack target (1.10.2 LivingSetAttackTargetEvent is NOT @Cancelable;
 *    target is cleared instead -> server log "cleared attack target", no crash,
 *    no "Attempted to cancel"/IllegalArgumentException);
 *  - auth: player can move (walk) and break the block for real (creative, testforblock air);
 *  - /logout: zombie's existing target is cleared again, title re-shown.
 */
const mc = require('minecraft-protocol');
const fs = require('fs');
const path = require('path');
const net = require('net');
const crypto = require('crypto');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'prot1112', host: args.host || '127.0.0.1', port: Number(args.port || 25793),
  rconPort: Number(args.rconPort || 25794), rconPassword: args.rconPassword || 'unilogin-smoke-1102',
  serverLog: args.serverLog || 'D:/Project/UniLogin-scratch/impl-1102-forge/server1102/logs-runtime.out',
  timeoutMs: Number(args.timeout || 180000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const logFile = path.join(opt.logDir, `client-${opt.label}-${RUN_ID}.log`);
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
fs.mkdirSync(opt.logDir, { recursive: true }); fs.mkdirSync(opt.outDir, { recursive: true });
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); try { fs.writeFileSync(logFile, lines.join('\n') + '\n'); } catch (_) {} }
const sleep = ms => new Promise(r => setTimeout(r, ms));
function plain(component) {
  try {
    let c = component; if (typeof c === 'string') c = JSON.parse(c);
    if (Array.isArray(c)) return c.map(plain).join('');
    if (typeof c !== 'object' || c === null) return String(c);
    let s = typeof c.text === 'string' ? c.text : '';
    if (typeof c.translate === 'string') s += '[' + c.translate + '] ' + (c.with || c.using || []).map(plain).join(' ');
    if (c.extra) s += c.extra.map(plain).join('');
    return s;
  } catch (_) { return String(component || ''); }
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
async function waitFor(pred, ms, desc) { const end = Date.now() + ms; while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); } throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`); }

function rcon(cmd) {
  return new Promise((resolve) => {
    if (!opt.rconPassword) { resolve(''); return; }
    const sock = net.connect(opt.rconPort, opt.host);
    let buf = Buffer.alloc(0), authed = false, done = false, id = 100;
    const finish = (v) => { if (done) return; done = true; try { sock.end(); } catch (_) {} resolve(v); };
    const timer = setTimeout(() => finish(''), 5000);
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
        if (len < 10 || len > 65536) { buf = Buffer.alloc(0); break; }
        if (buf.length < 4 + len) break;
        const body = buf.subarray(4, 4 + len); buf = buf.subarray(4 + len);
        if (body.length < 10) continue;
        const type = body.readInt32LE(4);
        const text = body.subarray(8, body.length - 2).toString('utf8');
        if (!authed) { if (type === 2) { authed = true; sock.write(packet(2, cmd)); } else finish(''); }
        else if (type === 0 || type === 2) { clearTimeout(timer); finish(text); }
      }
    });
    sock.on('error', () => { clearTimeout(timer); finish(''); });
  });
}
function readServerLog() { try { return fs.readFileSync(opt.serverLog, 'utf8'); } catch (_) { return ''; } }

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.10.2', auth: 'offline', hideErrors: true });
  const st = { client, username, chats: [], titles: [], actionbars: [], positions: [], blockChanges: [], kicks: [], health: [], closed: false, errors: [] };
  client.on('packet', (data, meta) => {
    try {
      const n = meta.name;
      if (n === 'chat') { const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message); if (pos === 2) st.actionbars.push({ text, at: Date.now() }); else st.chats.push({ text, pos, at: Date.now() }); }
      else if (n === 'title') { const t = { action: Number(data.action), text: data.text === undefined ? '' : plain(data.text), at: Date.now() }; st.titles.push(t); }
      else if (n === 'position' || n === 'position_look') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now(), kind: n, teleportId: data.teleportId });
        log(`S2C ${n} x=${data.x} y=${data.y} z=${data.z} tp=${data.teleportId}`);
        if (data.teleportId) { try { st.client.write('teleport_confirm', { teleportId: data.teleportId }); } catch (_) {} }
      }
      else if (n === 'block_change') { st.blockChanges.push({ loc: data.location, type: data.type, at: Date.now() }); log(`S2C block_change ${JSON.stringify(data.location)} type=${data.type}`); }
      else if (n === 'kick_disconnect' || n === 'disconnect') { st.kicks.push({ text: plain(data.reason), at: Date.now() }); }
      else if (n === 'update_health') { st.health.push({ health: data.health, at: Date.now() }); }
    } catch (e) { st.errors.push(String(e && e.message || e)); log('PACKET-ERROR ' + (e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(1000);
  try { client.write('settings', { locale: 'en_us', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127, mainHand: 1 }); } catch (_) {}
  return st;
}
const digAt = (st, x, y, z, status) => st.client.write('block_dig', { status: status === undefined ? 0 : status, location: { x, y, z }, face: 1 });
const placeAt = (st, x, y, z) => st.client.write('block_place', { location: { x, y, z }, direction: 1, hand: 0, cursorX: 0.5, cursorY: 0.5, cursorZ: 0.5 });

let rec = { label: opt.label, host: opt.host, port: opt.port, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.10.2-Forge raw Protection E2E === port=${opt.port}`);
  const base = Date.now().toString(36).toUpperCase().slice(-5);
  const name = 'Prot' + base, pw = 'E2ePass_1112!';
  let st = null;
  try {
    const sw = await rcon('setworldspawn -300 90 -300');
    log('RCON setworldspawn -> ' + JSON.stringify(sw));
    await rcon('time set 18000');
    await rcon('difficulty 1'); // default difficulty=1 per task (Easy): zombie must still be cleared/not attack while locked and deal damage after auth
    st = await connect(name);
    await waitFor(() => st.positions.length >= 1, 9000, 'first position');
    await waitFor(() => st.titles.some(t => t.action === 0) && st.actionbars.length >= 1, 9000, 'locked title/actionbar');
    const pos0 = st.positions[0];
    const px = Math.floor(pos0.x), py = Math.floor(pos0.y), pz = Math.floor(pos0.z);
    log(`ANCHOR player=(${pos0.x},${pos0.y},${pos0.z}) block=(${px},${py},${pz})`);
    step('NEG: vanilla raw client spawned at negative world spawn coordinates', pos0.x < 0 && pos0.z < 0, `pos=(${pos0.x},${pos0.y},${pos0.z})`);
    const bx = px, by = py - 1, bz = pz;
    // 5x5 stone platform at feet-1 + air at feet/head so the player stands and a zombie can path/target
    for (let dx = -2; dx <= 2; dx++) for (let dz = -2; dz <= 2; dz++) {
      await rcon(`setblock ${bx + dx} ${by} ${bz + dz} minecraft:stone`);
      await rcon(`setblock ${bx + dx} ${py} ${bz + dz} minecraft:air`);
      await rcon(`setblock ${bx + dx} ${py + 1} ${bz + dz} minecraft:air`);
    }
    await sleep(350);
    // locked C07 at negative coordinates -> dropped + SPacketBlockChange resync
    const bcMark = st.blockChanges.length;
    digAt(st, bx, by, bz, 0);
    let rs = null;
    try { rs = await waitFor(() => st.blockChanges.slice(bcMark).find(b => b.loc && b.loc.x === bx && b.loc.y === by && b.loc.z === bz), 4000, 'C07 resync'); } catch (_) {}
    step('NEG protect: locked C07 at negative coords dropped + SPacketBlockChange resync received', !!rs && bx < 0 && bz < 0, `dig=(${bx},${by},${bz}) resync=${JSON.stringify(rs && rs.loc)} type=${rs && rs.type}`);
    // locked C08 (block_place) -> dropped + resync too
    const bcMark2 = st.blockChanges.length;
    placeAt(st, bx, by, bz);
    let rs2 = null;
    try { rs2 = await waitFor(() => st.blockChanges.slice(bcMark2).find(b => b.loc && b.loc.x === bx && b.loc.y === by && b.loc.z === bz), 4000, 'C08 resync'); } catch (_) {}
    step('protect: locked block_place at negative coords dropped + resync received', !!rs2, `resync=${JSON.stringify(rs2 && rs2.loc)} type=${rs2 && rs2.type}`);
    // locked spectate -> dropped (no crash, no position change)
    const pMarkS = st.positions.length;
    st.client.write('spectate', { target: crypto.randomUUID() });
    await sleep(500);
    step('protect: locked spectate packet dropped (no teleport, no crash)', st.positions.length === pMarkS, `positionsAdded=${st.positions.length - pMarkS}`);
    // locked movement -> clamped back to anchor
    st.client.write('position', { x: pos0.x + 4.0, y: pos0.y, z: pos0.z, onGround: true });
    await sleep(700);
    const clamped = st.positions.slice(pMarkS).find(p => Math.abs(p.x - pos0.x) < 0.01);
    step('protect: locked position jump (+4 blocks) is clamped back to anchor (server teleport)', !!clamped, `positions=${JSON.stringify(st.positions.slice(pMarkS).map(p => p.x))} anchor=${pos0.x}`);

    // hostile mob: summon a zombie next to the locked player; 1.10.2 target event is NOT cancelable ->
    // the guard clears the target instead (no IllegalArgumentException / server crash).
    const logMark = readServerLog().length;
    await rcon(`summon Zombie ${bx + 1} ${py} ${bz}`);
    await sleep(3500);
    const newLog = readServerLog().slice(logMark);
    step('mob: zombie next to locked player does NOT crash the server (no Attempted to cancel / IllegalArgumentException)', !/Attempted to cancel|IllegalArgumentException|Encountered an unexpected exception/.test(newLog), '');
    step('mob: locked player is not targeted/attacked by the adjacent zombie (health stays 20 for 3.5s)', !st.health.some(h => h.health < 20) && st.health.length > 0, `healthEvents=${st.health.length} min=${Math.min(...st.health.map(h => h.health))}`);
    const alive1 = await rcon('list');
    step('mob: server alive after zombie targeting ticks (RCON responsive)', /players online|There are/i.test(alive1), '');

    // auth -> zombie may attack again, player can walk and break the block for real
    await sleep(900);
    const cm = st.chats.length, tm = st.titles.length;
    st.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => st.chats.slice(cm).some(c => /Registration successful/.test(c.text)), 8000, 'register');
    await sleep(700);
    step('auth: registration success + title CLEAR', st.titles.slice(tm).some(t => t.action === 3), '');
    const hMark = st.health.length;
    // authenticated player is a valid mob target again: wait for real damage (no creative yet)
    let dmgSeen = false;
    try { await waitFor(() => st.health.some(h => h.health < 20), 10000, 'zombie damage after auth'); dmgSeen = true; } catch (_) {}
    if (!dmgSeen) {
      log('DEBUG fresh zombie after auth');
      await rcon(`summon Zombie ${bx + 1} ${py} ${bz}`);
      try { await waitFor(() => st.health.some(h => h.health < 20), 6000, 'fresh zombie damage after auth'); dmgSeen = true; } catch (_) {}
    }
    step('auth: zombie can target/attack the authenticated player again (health drops below 20)', dmgSeen, `healthEvents=${st.health.length - hMark} last=${JSON.stringify(st.health[st.health.length - 1] || null)}`);

    // P0 concurrency: authenticated player sends C03 movement while a zombie is attacking and
    // /logout relock runs; server-thread sends must NEVER block on Netty (sync deadlock).
    await sleep(5300);
    const logBeforeLogout = readServerLog().length;
    const tmL = st.titles.length, cmL = st.chats.length;
    await sleep(900);
    let spamCount = 0;
    const spam = setInterval(() => {
      try {
        spamCount++;
        st.client.write('position', { x: pos0.x + Math.sin(spamCount) * 0.25, y: pos0.y, z: pos0.z + Math.cos(spamCount) * 0.25, onGround: true });
      } catch (_) {}
    }, 25);
    const logoutStart = Date.now();
    st.client.write('chat', { message: '/logout' });
    let logoutOk = false, logoutMs = -1;
    try {
      await waitFor(() => st.chats.slice(cmL).some(c => /Logged out/.test(c.text)), 6000, 'logout (mob)');
      await waitFor(() => st.titles.slice(tmL).some(t => t.action === 0 && t.text === '[ Login ]'), 5000, 'login title (mob)');
      logoutOk = true;
    } catch (_) { logoutOk = false; }
    await sleep(1200);
    clearInterval(spam);
    logoutMs = Date.now() - logoutStart;
    const rconAfter = await rcon('list');
    step('P0 concurrency: auth + C03 movement spam + zombie attack + /logout completes without deadlock (RCON responsive)', logoutOk && /players online|There are/i.test(rconAfter) && logoutMs < 8000, `logoutMs=${logoutMs} spamPackets=${spamCount} rcon=${JSON.stringify(rconAfter).slice(0, 60)}`);
    const logoutLog = readServerLog().slice(logBeforeLogout);
    step('mob: /logout clears a zombie target acquired while authenticated (logged, no crash)', /cleared attack target/.test(logoutLog) && !/Attempted to cancel|IllegalArgumentException/.test(logoutLog), (logoutLog.match(/cleared attack target[^\n]*/) || [''])[0].slice(0, 140));
    if (!logoutOk) throw new Error('logout did not complete after movement spam');

    // re-login; creative mode so the negative-coordinate block breaks for real (persistence)
    await sleep(900);
    const cmL2 = st.chats.length;
    st.client.write('chat', { message: '/login ' + pw });
    await waitFor(() => st.chats.slice(cmL2).some(c => /Login successful/.test(c.text)), 8000, 'relogin');
    await sleep(700);
    await rcon('gamemode creative ' + name);
    await sleep(500);
    const tx = bx - 1, ty = by, tz = bz;
    const bcMark3 = st.blockChanges.length;
    digAt(st, tx, ty, tz, 0);
    await sleep(150);
    digAt(st, tx, ty, tz, 2);
    let broke = null;
    try { broke = await waitFor(() => st.blockChanges.slice(bcMark3).find(b => b.loc && b.loc.x === tx && b.loc.y === ty && b.loc.z === tz && b.type === 0), 4000, 'block break'); } catch (_) {}
    const tf = await rcon(`testforblock ${tx} ${ty} ${tz} minecraft:air`);
    step('auth: player can break the negative-coordinate block for real (persisted; testforblock air)', !!broke && /Successfully found/.test(tf), `block=${JSON.stringify(broke && broke.loc)} testforblock=${JSON.stringify(tf)}`);

    // remove the zombie so it cannot knock us back during the walk test
    await rcon('kill @e[type=Zombie,r=8]');
    await sleep(600);

    // walk away in small steps (vanilla anti-cheat + teleport confirm sent in connect), then /logout re-anchors at the NEW position
    let wx = pos0.x;
    for (let i = 1; i <= 20; i++) { wx = pos0.x + 0.12 * i; st.client.write('position', { x: wx, y: pos0.y, z: pos0.z, onGround: true }); await sleep(60); }
    await sleep(500);
    const logoutMark = st.titles.length;
    st.client.write('chat', { message: '/logout' });
    await waitFor(() => st.chats.some(c => /Logged out/.test(c.text)), 6000, 'logout');
    await waitFor(() => st.titles.slice(logoutMark).some(t => t.action === 0 && t.text === '[ Login ]'), 5000, 'login title');
    await sleep(900);
    const pMarkR = st.positions.length;
    st.client.write('position', { x: wx + 5.0, y: pos0.y, z: pos0.z, onGround: true });
    await sleep(800);
    const pulled = st.positions.slice(pMarkR).find(p => Math.abs(p.x - (pos0.x + 2.4)) < 0.4);
    step('auth walk + /logout: new anchor near walked position (x ~ anchor+2.4); locked jump pulled back there', !!pulled, `walked=${wx.toFixed(2)} positions=${JSON.stringify(st.positions.slice(pMarkR).map(p => p.x))} pulled=${pulled && pulled.x}`);
    await sleep(1000);
    await rcon('kill @e[type=Zombie,r=8]');
    try { st.client.end('done'); } catch (_) {}
    rec.pass = steps.every(s => s.pass);
  } catch (e) {
    log('SCENARIO ERROR: ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    try { if (st) st.client.end('x'); } catch (_) {}
  }
  rec.steps = steps; rec.pass = steps.every(s => s.pass);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${steps.filter(s => !s.pass).length} resultFile=${outFile}`);
  clearTimeout(wd);
  process.exit(rec.pass ? 0 : 1);
}
main();
