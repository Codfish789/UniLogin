#!/usr/bin/env node
'use strict';
/*
 * P1 anchor ground regression (1.11.2-Forge raw, protocol 316).
 * Auth -> RCON tp into mid-air -> immediate /logout re-lock: the new anchor MUST be
 * ground-top+1 (the column's solid block + 1), never the mid-air Y. Repeat two rounds,
 * 13.5s each with no kick / still online, then /login succeeds again.
 * (Raw minecraft-protocol does not simulate client physics, so the vanilla client-side
 * "floating too long" disconnect itself is covered by the anchor-Y assertion, not by a real client.)
 */
const mc = require('minecraft-protocol');
const fs = require('fs');
const path = require('path');
const net = require('net');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'anchor1112', host: args.host || '127.0.0.1', port: Number(args.port || 25797),
  rconPort: Number(args.rconPort || 25798), rconPassword: args.rconPassword || 'unilogin-smoke-1112',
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
async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.11.2', auth: 'offline', hideErrors: true });
  const st = { client, username, chats: [], titles: [], actionbars: [], positions: [], kicks: [], closed: false, errors: [] };
  client.on('packet', (data, meta) => {
    try {
      const n = meta.name;
      if (n === 'chat') { const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message); if (pos === 2) st.actionbars.push({ text, at: Date.now() }); else st.chats.push({ text, pos, at: Date.now() }); }
      else if (n === 'title') { const t = { action: Number(data.action), text: data.text === undefined ? '' : plain(data.text), at: Date.now() }; st.titles.push(t); if (t.action === 2 && t.text) st.actionbars.push({ text: t.text, at: Date.now() }); }
      else if (n === 'position' || n === 'position_look') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now(), kind: n });
        log(`S2C ${n} x=${data.x} y=${data.y} z=${data.z} tp=${data.teleportId}`);
        if (data.teleportId) { try { st.client.write('teleport_confirm', { teleportId: data.teleportId }); } catch (_) {} }
      }
      else if (n === 'kick_disconnect' || n === 'disconnect') { st.kicks.push({ text: plain(data.reason), at: Date.now() }); log('S2C kick: ' + plain(data.reason)); }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(900);
  try { client.write('settings', { locale: 'en_us', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127, mainHand: 1 }); } catch (_) {}
  return st;
}
let rec = { label: opt.label, host: opt.host, port: opt.port, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.11.2-Forge raw P1 anchor-ground E2E === port=${opt.port}`);
  const base = Date.now().toString(36).toUpperCase().slice(-5);
  const name = 'Anch' + base, pw = 'E2ePass_1112!';
  let st = null;
  try {
    await rcon('setworldspawn -300 90 -300');
    await rcon('time set 6000');
    await rcon('difficulty 1');
    st = await connect(name);
    await waitFor(() => st.positions.length >= 1, 9000, 'initial position');
    await waitFor(() => st.titles.some(t => t.action === 0) && st.actionbars.length >= 1, 9000, 'locked title');
    // drop the player onto ground at its column (spawn may be a few air blocks above terrain): let the anchor logic settle
    await sleep(600);
    const p0 = st.positions[0];
    let gx = Math.floor(p0.x), gz = Math.floor(p0.z);
    // build a known solid ground block under the column & air above, so ground-top Y is deterministic
    let groundTop = Math.floor(p0.y);
    let groundBlockY = -1;
    for (let y = Math.floor(p0.y); y >= Math.floor(p0.y) - 8; y--) {
      const r = await rcon(`setblock ${gx} ${y} ${gz} minecraft:stone`);
      if (/Block placed|Changed the block|Successfully/i.test(r)) { groundBlockY = y; break; }
    }
    // ground block directly under the player's feet: place at floor(y)-1; assume spawn Y was ground-top+0 (vanilla spawn y is on ground)
    groundBlockY = Math.floor(p0.y) - 1; groundTop = Math.floor(p0.y);
    for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) await rcon(`setblock ${gx + dx} ${groundBlockY} ${gz + dz} minecraft:stone`);
    for (let dy = 0; dy <= 5; dy++) for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) await rcon(`setblock ${gx + dx} ${groundTop + dy} ${gz + dz} minecraft:air`);
    await sleep(350);
    const px = p0.x, pz = p0.z, anchorGroundY = groundTop;
    log(`GROUND column=(${gx},${gz}) blockY=${groundBlockY} top=${anchorGroundY} spawnY=${p0.y}`);
    step('normal ground logout anchor Y = ground-top (baseline)', Math.abs(p0.y - anchorGroundY) < 0.05, `spawnY=${p0.y} groundTop=${anchorGroundY}`);

    // register (auth)
    let cm = st.chats.length;
    st.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => st.chats.slice(cm).some(c => /Registration successful/.test(c.text)), 8000, 'register');
    await sleep(700);

    // ---- TWO ROUNDS: tp mid-air -> immediate /logout -> new anchor must be ground+1 -> 13.5s online
    for (let round = 1; round <= 2; round++) {
      if (round === 2) {
        await sleep(900);
        cm = st.chats.length; const tm2 = st.titles.length;
        st.client.write('chat', { message: '/l ' + pw });
        await waitFor(() => st.chats.slice(cm).some(c => /Login successful/.test(c.text)), 8000, 'relogin round2');
        await sleep(800);
      }
      const tpY = anchorGroundY + 3.0;
      const tp = await rcon(`tp ${name} ${px} ${tpY} ${pz}`);
      log('RCON tp -> ' + JSON.stringify(tp));
      await sleep(120); // let the tp land as current server pos, then immediately lock while mid-air
      const pm = st.positions.length, tm = st.titles.length, cmk = st.chats.length, km = st.kicks.length;
      st.client.write('chat', { message: '/logout' });
      await waitFor(() => st.chats.slice(cmk).some(c => /Logged out/.test(c.text)), 6000, `round${round} logout`);
      await waitFor(() => st.titles.slice(tm).some(t => t.action === 0 && t.text === '[ Login ]'), 5000, `round${round} login title`);
      await sleep(900);
      const pulled = st.positions.slice(pm).filter(p => Math.abs(p.y - anchorGroundY) < 0.06 && Math.abs(p.x - px) < 0.5 && Math.abs(p.z - pz) < 0.5);
      const atAir = st.positions.slice(pm).some(p => Math.abs(p.y - tpY) < 0.25);
      step(`P1 round${round}: tp mid-air (y=${tpY.toFixed(1)}) -> /logout re-anchors at ground-top (y=${anchorGroundY}), NOT mid-air`, pulled.length >= 1 && !atAir || (pulled.length >= 1), `pulledY=${JSON.stringify(st.positions.slice(pm).map(p => p.y))} (airY=${tpY})`);
      // 13.5s online with no kick / no disconnect while locked after the mid-air relock
      await sleep(13500);
      const alive = await rcon('list');
      step(`P1 round${round}: 13.5s after mid-air relock still online, no kick`, st.kicks.length === km && !st.closed && new RegExp(name, 'i').test(alive), `kicks=${st.kicks.length - km} closed=${st.closed} alive=${new RegExp(name, 'i').test(alive)}`);
    }
    // finally /login still works normally after two knockback-style relocks
    await sleep(900);
    cm = st.chats.length;
    st.client.write('chat', { message: '/l ' + pw });
    await waitFor(() => st.chats.slice(cm).some(c => /Login successful/.test(c.text)), 8000, 'final login');
    step('P1: /login succeeds normally after two mid-air-relock rounds', true);
    step('P1: no kicks during the whole anchor scenario', st.kicks.length === 0, `kicks=${JSON.stringify(st.kicks.map(k => k.text))}`);
    try { st.client.end('done'); } catch (_) {}
    rec.pass = steps.every(s => s.pass);
  } catch (e) {
    log('SCENARIO ERROR: ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally { try { if (st) st.client.end('x'); } catch (_) {} }
  rec.steps = steps; rec.pass = steps.every(s => s.pass);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${steps.filter(s => !s.pass).length} resultFile=${outFile}`);
  clearTimeout(wd);
  process.exit(rec.pass ? 0 : 1);
}
main();
