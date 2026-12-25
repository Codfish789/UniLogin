#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.9.4-Forge extra raw E2E (protocol 110) — timeout, display=chat, interval=0,
 * explicit isolationMode=void fail-safe WARN, lockdown protection + negative-coordinate resync
 * and authenticated break/place persistence, and the concurrency/deadlock regression
 * (authenticated /logout while C03 movement is streaming).
 *
 * Run with --cfgPath pointing at the live server's config/unilogin/config.json and RCON args.
 * The script restores the default protocol config (lockdown/title/10/120) at the end.
 */
const mc = require('minecraft-protocol');
const net = require('net');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'extra194', host: args.host || '127.0.0.1', port: Number(args.port || 25594),
  rconPort: Number(args.rconPort || 25595), rconPassword: args.rconPassword || '',
  cfgPath: args.cfgPath || 'D:/Project/UniLogin-scratch/impl-1165-forge/server-194/config/unilogin/config.json',
  timeoutMs: Number(args.timeout || 180000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const sfx = Date.now().toString(36).slice(-4).toUpperCase();
const PASSWORD = 'Ex' + crypto.randomBytes(5).toString('hex') + '!A';
fs.mkdirSync(opt.outDir, { recursive: true }); fs.mkdirSync(opt.logDir, { recursive: true });
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');

function rcon(cmd) {
  return new Promise((resolve) => {
    if (!opt.rconPassword) { resolve(''); return; }
    const sock = net.connect(opt.rconPort, opt.host);
    let buf = Buffer.alloc(0), authed = false, done = false, id = 100;
    const finish = v => { if (done) return; done = true; try { sock.end(); } catch (_) {} resolve(v); };
    const timer = setTimeout(() => finish(''), 5000);
    function packet(type, body) { const b = Buffer.from(body, 'utf8'); const len = 4 + 4 + b.length + 2; const p = Buffer.alloc(4 + len); p.writeInt32LE(len, 0); p.writeInt32LE(id++, 4); p.writeInt32LE(type, 8); b.copy(p, 12); p.writeInt16LE(0, 12 + b.length); return p; }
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
        if (!authed) { if (type === 2) { authed = true; sock.write(packet(2, cmd)); } else finish(''); }
        else if (type === 0 || type === 2) { clearTimeout(timer); finish(text); }
      }
    });
    sock.on('error', () => { clearTimeout(timer); finish(''); });
  });
}
async function setProtocol(over) {
  const cfg = JSON.parse(fs.readFileSync(opt.cfgPath, 'utf8'));
  Object.assign(cfg.protocol, over);
  fs.writeFileSync(opt.cfgPath, JSON.stringify(cfg, null, 2));
  const r = await rcon('unilogin reload');
  await sleep(500);
  log('config => ' + JSON.stringify(over) + ' ; reload=' + String(r).slice(0, 90));
  return r;
}
function plain(c) {
  try {
    let x = c; if (typeof x === 'string') x = JSON.parse(x);
    if (Array.isArray(x)) return x.map(plain).join('');
    if (!x || typeof x !== 'object') return String(x);
    if (x.translate) { const a = (x.with || []).map(plain).join(' '); return a || String(x.translate); }
    let s = typeof x.text === 'string' ? x.text : '';
    if (x.extra) s += x.extra.map(plain).join('');
    return s;
  } catch (_) { return String(c || ''); }
}

function model(client, username) {
  const st = { client, username, frames: [], chats: [], actionbars: [], titles: [], blockChanges: [], positions: [], respawns: 0,
    kicks: [], closed: false, errors: [], position: null, meta: [] };
  client.on('login', () => { st.loggedIn = true; });
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data); if (w.length >= 8 && w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) {
          const f = { kind: w[0], wireLen: w.length, at: Date.now() };
          if (f.kind === 1) f.authTimeoutSeconds = w.readUInt16BE(28);
          if (f.kind === 5) f.reason = w.readUInt16BE(8);
          st.frames.push(f); log(`${username} frame kind=${f.kind} len=${f.wireLen}${f.reason !== undefined ? ' reason=' + f.reason : ''}`);
        }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos === 2) st.actionbars.push({ text, at: Date.now() });
        else st.chats.push({ text, pos, at: Date.now() });
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text === undefined ? '' : plain(data.text), at: Date.now() });
      } else if (meta.name === 'block_change') {
        st.blockChanges.push({ loc: data.location || data.position || {}, type: data.type, at: Date.now() });
      } else if (meta.name === 'position') {
        st.position = { x: data.x, y: data.y, z: data.z }; st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now() });
        // 1.9.4: the server holds targetPos until CPacketConfirmTeleport; vanilla skips right-click\n        // block placement while targetPos != null (raw client must confirm like a real client).
        if (data.teleportId !== undefined) st.teleportId = data.teleportId;
      } else if (meta.name === 'respawn') {
        st.respawns++;
      } else if (meta.name === 'kick_disconnect' || meta.name === 'disconnect') {
        st.kicks.push({ data, at: Date.now() }); st.closed = true;
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => st.errors.push(String(e && e.message || e)));
  client.on('end', () => { st.closed = true; });
  return st;
}
function connect(username, hello) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.9.4', auth: 'offline', hideErrors: true });
    const st = model(client, username);
    setTimeout(async () => {
      try {
        if (hello) {
          await waitFor(() => st.frames.find(f => f.kind === 1), 15000, 'Challenge ' + username);
          const l = Buffer.from('en_us'), v = Buffer.from('1.0.0');
          client.write('custom_payload', { channel: CHANNEL, data: Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([2, v.length]), v]) });
          await waitFor(() => st.frames.some(f => f.kind === 2), 6000, 'ModeState ' + username);
        }
        resolve(st);
      } catch (e) { reject(e); }
    }, 1300);
  });
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
async function sendChat(st, cmd) { st.client.write('chat', { message: cmd }); }
async function waitChat(st, re, ms, what, from) {
  const start = from === undefined ? st.chats.length : from;
  try { await waitFor(() => st.chats.slice(start).some(c => re.test(c.text)), ms, what || 'chat'); } catch (_) {}
  const hit = st.chats.slice(start).find(c => re.test(c.text));
  if (!hit) throw new Error('expected chat ' + re + ' (' + (what || '') + ') got ' + JSON.stringify(st.chats.slice(start).map(c => c.text)).slice(0, 300));
  return hit;
}
function close(st) { try { st.client.end('done'); } catch (_) {} }

async function protectionPhase() {
  log('--- phase: default lockdown protection / negative coords / auth persistence ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 });
  const u = ('Pr' + sfx).slice(0, 16);
  const a = await connect(u, true);
  try {
    await waitChat(a, /\/register/, 8000, 'initial guide', 0);
    await waitFor(() => a.titles.some(t => t.action === 0) && a.actionbars.length >= 1 && a.position, 8000, 'title/actionbar/position');
    step('lockdown: title + actionbar + guide shown, player stays in overworld (no respawn packet)', a.titles.some(t => t.action === 0) && a.actionbars.some(x => /Time left: \d+s . Attempts left: 3/.test(x.text)) && a.respawns === 0, `titles=${a.titles.length} bars=${a.actionbars.length} respawns=${a.respawns}`);
    const px = Math.floor(a.position.x), py = Math.floor(a.position.y), pz = Math.floor(a.position.z);
    // Use a high y inside the same loaded chunk (above terrain/water so an explicit air target stays air).
    const bx = Math.min(-3, px - 5), bz = Math.min(-3, pz - 5), by = 120;
    log(`protection block target=(${bx},${by},${bz}) player=(${px},${py},${pz})`);
    step('negative-coordinate block chosen for resync', bx < 0 && bz < 0, `bx=${bx} bz=${bz}`);
    await rcon(`setblock ${bx} ${by} ${bz} minecraft:stone`);
    await rcon(`setblock ${bx} ${by + 1} ${bz} minecraft:air`);
    await sleep(250);

    let mark = a.blockChanges.length;
    a.client.write('block_dig', { status: 0, location: { x: bx, y: by, z: bz }, face: 1 });
    let got = false;
    try { await waitFor(() => a.blockChanges.slice(mark).some(b => b.loc.x === bx && b.loc.y === by && b.loc.z === bz), 1800, 'C07 resync'); got = true; } catch (_) {}
    const stoneStays = /Successfully found/.test(await rcon(`testforblock ${bx} ${by} ${bz} minecraft:stone`));
    step('locked block_dig at negative X/Z dropped + S23 resync for clicked block; RCON truth stays stone', got && stoneStays && !a.closed, `resync=${got} stone=${stoneStays}`);

    mark = a.blockChanges.length;
    a.client.write('block_place', { location: { x: bx, y: by, z: bz }, direction: 1, hand: 0, cursorX: 8, cursorY: 8, cursorZ: 8 });
    let placedResync = false;
    try { await waitFor(() => a.blockChanges.slice(mark).some(b => (b.loc.x === bx && b.loc.y === by && b.loc.z === bz) || (b.loc.x === bx && b.loc.y === by + 1 && b.loc.z === bz)), 1800, 'block_place resync'); placedResync = true; } catch (_) {}
    const airStays = /Successfully found/.test(await rcon(`testforblock ${bx} ${by + 1} ${bz} minecraft:air`));
    step('locked block_place dropped + authoritative S23 resync (clicked/adjacent); target above stays air', placedResync && airStays && !a.closed, `resync=${placedResync} air=${airStays}`);

    a.client.write('use_item', { hand: 0 });
    await sleep(350);
    step('locked use_item dropped without kick; session still locked/unauthenticated', !a.closed && a.frames.some(f => f.kind === 1) && !a.chats.some(c => /successful/i.test(c.text)), `closed=${a.closed}`);

    await sendChat(a, `/register ${PASSWORD} ${PASSWORD}`);
    await waitChat(a, /Registration successful/, 10000, 'register');
    await sleep(600);
    step('authenticated via /register (green line)', a.chats.some(c => /Registration successful/.test(c.text)), 'registered');

    // positive controls: stand on a stone platform A (within vanilla reach); break a separate
    // block B two blocks away (creative, so raw status 0 breaks instantly); then place on a
    // separate support S two blocks away with a real held stone stack. Keeping A intact means
    // the player stays on solid ground for both interactions.
    await rcon(`setblock ${bx} ${by} ${bz} minecraft:stone`);
    log('RCON tp => ' + String(await rcon(`tp ${u} ${bx + 0.5} 121 ${bz + 0.5}`)).slice(0, 70));
    await sleep(350);
    if (a.teleportId !== undefined) { a.client.write('teleport_confirm', { teleportId: a.teleportId }); log('teleport_confirm id=' + a.teleportId); }
    await sleep(200);
    log('RCON gamemode => ' + String(await rcon(`gamemode creative ${u}`)).slice(0, 70));
    const bxB = bx - 2, bxS = bx + 2;
    await rcon(`setblock ${bxB} ${by} ${bz} minecraft:stone`);
    await rcon(`setblock ${bxS} ${by} ${bz} minecraft:stone`);
    await rcon(`setblock ${bxS} ${by + 1} ${bz} minecraft:air`);
    log('supportCheck => ' + String(await rcon(`testforblock ${bxS} ${by} ${bz} minecraft:stone`)).slice(0, 50) + ' | targetCheck => ' + String(await rcon(`testforblock ${bxS} ${by + 1} ${bz} minecraft:air`)).slice(0, 50));
    await sleep(300);
    a.client.write('block_dig', { status: 0, location: { x: bxB, y: by, z: bz }, face: 1 });
    let broken = false;
    for (let i = 0; i < 12; i++) { await sleep(150); if (/Successfully found/.test(await rcon(`testforblock ${bxB} ${by} ${bz} minecraft:air`))) { broken = true; break; } }
    step('after auth (creative): breaking block at negative coords works and server truth persists (stone -> air)', broken, `broken=${broken}`);

    log('RCON replaceitem => ' + String(await rcon(`replaceitem entity ${u} slot.hotbar.0 minecraft:stone 1`)).slice(0, 90));
    a.client.write('held_item_slot', { slotId: 0 });
    await sleep(400);
    // right-click the top face of support S: TryUseItemOnBlock should place stone at S+UP
    a.client.write('block_place', { location: { x: bxS, y: by, z: bz }, direction: 1, hand: 0, cursorX: 8, cursorY: 8, cursorZ: 8 });
    let placed = false;
    for (let i = 0; i < 14; i++) { await sleep(150); if (/Successfully found/.test(await rcon(`testforblock ${bxS} ${by + 1} ${bz} minecraft:stone`))) { placed = true; break; } }
    step('after auth (creative): placing block at negative coords works and server truth persists (air -> stone)', placed, `placed=${placed}`);
    await rcon(`gamemode survival ${u}`);
    await sleep(450);
    const persists = /Successfully found/.test(await rcon(`testforblock ${bxS} ${by + 1} ${bz} minecraft:stone`));
    step('authenticated placement persists after switching back to survival + 450ms', persists, `persist=${persists}`);
  } catch (e) {
    log('PROTECTION EXCEPTION ' + (e && e.stack || e));
    step('protection phase completed without exception', false, String(e && e.message || e));
  } finally { close(a); await sleep(500); }
}

async function deadlockPhase() {
  log('--- phase: concurrent C03 movement + authenticated /logout (no server-thread/event-loop deadlock) ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 });
  let d = null;
  try {
    d = await connect(('Dl' + sfx).slice(0, 16), true);
    await waitChat(d, /\/register/, 8000, 'guide', 0);
    await waitFor(() => d.position, 5000, 'position');
    await sendChat(d, `/register ${PASSWORD} ${PASSWORD}`);
    await waitChat(d, /Registration successful/, 10000, 'register');
    await sleep(500);
    for (let round = 1; round <= 2; round++) {
      let stop = false, sent = 0;
      const base = d.position || { x: 0, y: 64, z: 0 };
      const spam = (async () => {
        let i = 0;
        while (!stop && i < 150) {
          const dx = (i % 2 === 0 ? 0.01 : -0.01);
          try { d.client.write('position_look', { x: base.x + dx, y: base.y, z: base.z, yaw: 30 + (i % 5), pitch: 5, onGround: true }); sent++; } catch (_) {}
          i++; await sleep(15);
        }
      })();
      await sleep(200);
      const c0 = d.chats.length;
      const t0 = Date.now();
      await sendChat(d, '/logout');
      let lo = null;
      try { lo = await waitChat(d, /Logged out/, 2500, 'logout reply under movement spam', c0); } catch (_) {}
      const dt = Date.now() - t0;
      stop = true; await spam;
      step(`round ${round}: /logout during streaming C03 movement replies in <2.5s (no deadlock)`, !!lo && dt < 2500, `logoutReplyMs=${dt} c03Sent=${sent}`);
      const t1 = Date.now();
      let listed = null; try { listed = await Promise.race([rcon('list'), sleep(2500).then(() => null)]); } catch (_) {}
      step(`round ${round}: server main thread remains responsive immediately after concurrent /logout (RCON list)`, !!listed && listed.includes(d.username), `rconMs=${Date.now() - t1} reply=${String(listed).slice(0, 60)}`);
      const t2 = Date.now();
      await sendChat(d, `/login ${PASSWORD}`);
      let ok = null;
      try { ok = await waitChat(d, /Login successful/, 10000, 'login after concurrent logout'); } catch (_) {}
      step(`round ${round}: /login succeeds after the concurrent logout`, !!ok && Date.now() - t2 < 10000, `loginMs=${Date.now() - t2}`);
      await sleep(400);
    }
  } catch (e) {
    log('DEADLOCK PHASE EXCEPTION ' + (e && e.stack || e));
    step('deadlock regression phase completed without exception', false, String(e && e.message || e));
  } finally { if (d) close(d); await sleep(500); }
}

async function chatModePhase() {
  log('--- phase: display=chat (10s one-line reminders; zero title/actionbar) ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'chat', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 });
  const c = await connect(('Ch' + sfx).slice(0, 16), true);
  try {
    await waitChat(c, /\/register/, 8000, 'chat-mode guide', 0);
    step('display=chat: exactly one initial guide, no title/actionbar yet', c.chats.length === 1 && c.titles.length === 0 && c.actionbars.length === 0, `chats=${c.chats.length} titles=${c.titles.length} bars=${c.actionbars.length}`);
    let rem = null;
    try { await waitFor(() => c.chats.slice(1).find(x => /\(\d+s\)/.test(x.text)), 12500, 'chat reminder'); rem = c.chats.slice(1).find(x => /\(\d+s\)/.test(x.text)); } catch (_) {}
    const sec = rem ? Number((/\((\d+)s\)/.exec(rem.text) || [])[1]) : -1;
    step('display=chat: ~10s one-line reminder with remaining seconds (no title/actionbar at all)', !!rem && sec >= 90 && sec <= 120 && c.titles.length === 0 && c.actionbars.length === 0, rem ? `${JSON.stringify(rem.text)} seconds=${sec} titles=${c.titles.length} bars=${c.actionbars.length}` : 'no reminder');
  } catch (e) { log('CHAT MODE EXCEPTION ' + (e && e.stack || e)); step('display=chat phase completed without exception', false, String(e && e.message || e)); }
  finally { close(c); await sleep(500); }
}

async function zeroPhase() {
  log('--- phase: interval=0 (single guide only; no title/actionbar/reminder) ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 0, authTimeoutSeconds: 120 });
  const z = await connect(('Ze' + sfx).slice(0, 16), true);
  try {
    await waitChat(z, /\/register/, 8000, 'interval=0 guide', 0);
    await sleep(5500);
    step('interval=0: exactly one guide, zero title/subtitle/actionbar and no periodic chat reminder', z.chats.length === 1 && z.titles.length === 0 && z.actionbars.length === 0, `chats=${z.chats.length} titles=${z.titles.length} bars=${z.actionbars.length}`);
  } catch (e) { log('ZERO EXCEPTION ' + (e && e.stack || e)); step('interval=0 phase completed without exception', false, String(e && e.message || e)); }
  finally { close(z); await sleep(500); }
}

async function timeoutPhase() {
  log('--- phase: authTimeoutSeconds=7 (ClearTitle + empty actionbar then KICK26 + localized disconnect) ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 7 });
  const t = await connect(('To' + sfx).slice(0, 16), true);
  try {
    await waitFor(() => t.titles.some(x => x.action === 0) && t.actionbars.length >= 1, 6000, 'timeout title/actionbar');
    const ch = t.frames.find(f => f.kind === 1);
    step('timeout: Challenge advertises authTimeoutSeconds=7; title/actionbar shown before timeout',
      !!ch && ch.authTimeoutSeconds === 7 && t.actionbars.some(x => /Time left: [67]s . Attempts left: 3/.test(x.text)), `challengeTimeout=${ch && ch.authTimeoutSeconds} bar=${t.actionbars.length ? t.actionbars[0].text : ''}`);
    const t0 = Date.now();
    let kicked = false;
    try { await waitFor(() => t.kicks.length > 0 || t.closed, 13000, 'timeout disconnect'); kicked = true; } catch (_) {}
    const elapsed = Date.now() - t0;
    const reason = t.kicks.length ? plain(t.kicks[0].data.reason || t.kicks[0].data) : '';
    step('timeout: disconnect at the configured deadline (~7s, not earlier), localized Login timed out message', kicked && elapsed >= 5500 && elapsed <= 11000 && /timed out|timeout/i.test(reason), `elapsedMs=${elapsed} reason=${JSON.stringify(reason).slice(0, 120)}`);
    const kickFrame = t.frames.find(f => f.kind === 5);
    step('timeout: protocol KICK frame reason=26 (ERR_IDLE_TIMEOUT) sent for hello client', !!kickFrame && kickFrame.reason === 26, `kickFrame=${kickFrame && kickFrame.reason}`);
    const hasClear = t.titles.some(x => x.action === 3);
    const hasEmpty = t.actionbars.some(x => x.text === '');
    step('timeout: ClearTitle + empty actionbar delivered before disconnect', hasClear && hasEmpty && kicked, `clear=${hasClear} emptyActionbar=${hasEmpty} closed=${t.closed}`);
  } catch (e) { log('TIMEOUT EXCEPTION ' + (e && e.stack || e)); step('timeout phase completed without exception', false, String(e && e.message || e)); }
  finally { close(t); await sleep(500); }
}

async function voidPhase() {
  log('--- phase: explicit isolationMode=void on 1.9.4 -> single WARN + fail-safe lockdown ---');
  await setProtocol({ isolationMode: 'void', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 });
  const v = await connect(('Vo' + sfx).slice(0, 16), true);
  try {
    await waitFor(() => v.titles.some(x => x.action === 0) && v.actionbars.length >= 1 && v.position, 8000, 'void-fallback title/actionbar/position');
    await sleep(600);
    step('void requested on datapack-less 1.9.4: fail-safe lockdown (no respawn/void teleport, title + actionbar still shown)', v.respawns === 0 && v.titles.some(x => x.action === 0) && v.actionbars.length >= 1, `respawns=${v.respawns} titles=${v.titles.length} bars=${v.actionbars.length}`);
    step('void requested: player still receives overworld chunks/position (lockdown not void)', v.positions.length >= 1 && !v.closed, `positions=${v.positions.length}`);
  } catch (e) { log('VOID EXCEPTION ' + (e && e.stack || e)); step('explicit void fail-safe phase completed without exception', false, String(e && e.message || e)); }
  finally { close(v); await sleep(500); }
}

async function floatingPhase() {
  log('--- phase: mid-air /logout anchors on safe ground (no floating kick after 13s+), ground logout semantics ---');
  await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 });
  let f = null;
  const airRound = async (round) => {
    const u = f.username;
    const p0 = f.position || { x: 0, y: 64, z: 0 };
    const airY = Math.floor(p0.y) + 12;
    await rcon(`tp ${u} ${p0.x.toFixed(2)} ${airY} ${p0.z.toFixed(2)}`);
    // Wait until the client actually received the mid-air teleport before logging out (under
    // server/GC lag a fixed sleep could send /logout before the RCON tp was processed).
    try { await waitFor(() => f.position && Math.abs(f.position.y - airY) < 1.5, 4000, 'air teleport position'); } catch (_) {}
    if (f.teleportId !== undefined) { try { f.client.write('teleport_confirm', { teleportId: f.teleportId }); } catch (_) {} }
    await sleep(150);
    const m0 = f.positions.length;
    const c0 = f.chats.length;
    await sendChat(f, '/logout');
    let lo = null;
    try { lo = await waitChat(f, /Logged out/, 2500, 'logout from air', c0); } catch (_) {}
    await sleep(500);
    const after = f.positions.slice(m0);
    const target = after.length ? after[after.length - 1] : (f.position || p0);
    let groundBelow = false;
    try {
      const r = await rcon(`testforblock ${Math.floor(target.x)} ${Math.floor(target.y) - 1} ${Math.floor(target.z)} minecraft:air`);
      groundBelow = !/Successfully found/.test(r);
    } catch (_) {}
    step(`round ${round}: /logout 12 blocks in the air re-anchors on the ground (teleport Y ${airY} -> ${target.y && target.y.toFixed(2)})`, !!lo && target.y <= airY - 6 && groundBelow, `airY=${airY} anchoredY=${target.y && target.y.toFixed(2)} groundBelow=${groundBelow} positionsAfter=${after.length}`);
    // emulate a client that keeps reporting air movement at the anchor for 13s+ (in 1.9.4 the
    // vanilla "floating too long" check kicks 80 air ticks when no block is below the player).
    const end = Date.now() + 13500;
    let sent = 0;
    while (Date.now() < end) {
      const q = f.position || target;
      try { f.client.write('position', { x: q.x, y: q.y, z: q.z, onGround: false }); sent++; } catch (_) {}
      await sleep(50);
    }
    const kicked = f.kicks.length > 0 || f.closed;
    step(`round ${round}: 13s+ of onGround=false movement packets after airborne relock triggers no floating kick`, !kicked, `airPacketsSent=${sent} kicks=${f.kicks.length} closed=${f.closed}`);
    if (kicked) return false;
    const c1 = f.chats.length;
    await sendChat(f, `/login ${PASSWORD}`);
    let ok = null;
    try { ok = await waitChat(f, /Login successful/, 10000, 'login after air relock', c1); } catch (_) {}
    step(`round ${round}: /login succeeds after the airborne relock`, !!ok, ok ? ok.text.slice(0, 60) : 'no success');
    await sleep(500);
    return !!ok;
  };
  try {
    f = await connect(('Fl' + sfx).slice(0, 16), true);
    await waitChat(f, /\/register/, 8000, 'guide', 0);
    await waitFor(() => f.position, 6000, 'initial position');
    const cReg = f.chats.length;
    await sendChat(f, `/register ${PASSWORD} ${PASSWORD}`);
    await waitChat(f, /Registration successful/, 10000, 'register', cReg);
    await sleep(500);
    const r1 = await airRound(1);
    if (r1) await airRound(2);
    // Ground logout semantics: standing on the ground, the anchor must stay at the same spot.
    await sleep(500);
    const before = Object.assign({}, f.position || { x: 0, y: 64, z: 0 });
    const c2 = f.chats.length;
    await sendChat(f, '/logout');
    try { await waitChat(f, /Logged out/, 2500, 'ground logout', c2); } catch (_) {}
    await sleep(600);
    const anchored = Object.assign({}, f.position || before);
    const groundSame = Math.abs(anchored.x - before.x) <= 1.2 && Math.abs(anchored.z - before.z) <= 1.2 && Math.abs(anchored.y - before.y) <= 1.2;
    step('ground /logout keeps the same position (anchor ground Y unchanged; no vertical jump)', groundSame, `before=(${before.x.toFixed(1)},${before.y.toFixed(1)},${before.z.toFixed(1)}) anchored=(${anchored.x.toFixed(1)},${anchored.y.toFixed(1)},${anchored.z.toFixed(1)})`);
    const c3 = f.chats.length;
    await sendChat(f, `/login ${PASSWORD}`);
    let ok2 = null;
    try { ok2 = await waitChat(f, /Login successful/, 10000, 'login after ground relock', c3); } catch (_) {}
    step('ground relock round-trip: /login still succeeds', !!ok2, ok2 ? ok2.text.slice(0, 60) : 'no success');
  } catch (e) {
    log('FLOATING PHASE EXCEPTION ' + (e && e.stack || e));
    step('floating-anchor phase completed without exception', false, String(e && e.message || e));
  } finally { if (f) close(f); await sleep(500); }
}

async function main() {
  log(`=== UniLogin 1.9.4-Forge EXTRA raw E2E label=${opt.label} port=${opt.port} cfg=${opt.cfgPath} ===`);
  const rec = { label: opt.label, host: opt.host, port: opt.port, runId: RUN_ID };
  if (!opt.rconPassword) { step('RCON credentials supplied', false, 'missing --rconPassword'); finish(rec); return; }
  try {
    const only = args.only || '';
    if (!only || only === 'protection') await protectionPhase();
    if (!only || only === 'deadlock') await deadlockPhase();
    if (!only || only === 'floating') await floatingPhase();
    if (!only || only === 'chat') await chatModePhase();
    if (!only || only === 'zero') await zeroPhase();
    if (!only || only === 'void') await voidPhase();
  } catch (e) {
    log('FATAL PHASE ' + (e && e.stack || e));
    step('extra phase sequence completed without exception', false, String(e && e.message || e));
  } finally {
    try { await setProtocol({ isolationMode: 'lockdown', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 120 }); } catch (_) {}
    finish(rec);
  }
}
function finish(rec) {
  const failed = steps.filter(s => !s.pass);
  rec.pass = failed.length === 0 && steps.length > 0; rec.steps = steps; rec.failed = failed.length; rec.log = lines;
  try { fs.writeFileSync(outFile, JSON.stringify(rec, null, 2)); } catch (_) {}
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} ===`);
  for (const f of failed) log('FAILED-STEP: ' + f.name + ' :: ' + f.detail);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e && e.stack || e); process.exit(3); });
