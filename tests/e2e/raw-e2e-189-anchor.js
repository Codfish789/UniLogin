#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge P1 anchor regression (task-130 audit): /logout during zombie
 * knockback (player airborne) must NOT anchor at the mid-air posY. Vanilla
 * NetHandlerPlayServer.floatingTickCount kicks ("floating too long") after 80 C03 ticks
 * without block collision below the bounding box (~8s).
 *
 * Real Forge 1.8.9 server, FLAT ground, difficulty=1 (no zombie needed: we put the
 * authenticated player at groundY+3 with a C04 position packet, then /logout and keep
 * sending C04 positions at the anchor with onGround=false for 13s+).
 *
 * Checks:
 *  - after /logout in mid-air, a server position packet anchors the player at safe ground
 *    top (groundY+1, x/z preserved), NOT at the mid-air posY;
 *  - 13s+ of onGround=false C04 ticks at the anchor: no kick_disconnect, no "floating too
 *    long"/watchdog markers, actionbar keeps ticking, server responsive;
 *  - repeat 2 rounds (re-/login between); final /login succeeds;
 *  - Round 0 control: /logout while standing on ground keeps the original ground anchor Y.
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
  label: args.label || 'anchor189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('ANC' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('An' + crypto.randomBytes(5).toString('hex') + '!A'),
  rconPort: Number(args.rconPort || 25640), rconPassword: args.rconPassword || '',
  observeMs: Number(args.observeMs || 13500),
  logPath: args.log || path.join('run', 'server-kit', 'server-final.log'),
  crashDir: args.crashDir || path.join('run', 'server-kit', 'crash-reports'),
  timeoutMs: Number(args.timeout || 180000),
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
function rcon(cmd) {
  return new Promise((resolve) => {
    if (!opt.rconPassword) { resolve({ text: '', ms: 0, error: 'no-rcon-password', at: Date.now() }); return; }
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
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(20); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
function buildHello(locale, preferred, ver) {
  const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii');
  return Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([preferred, v.length]), v]);
}
function readNewLog(offset) { try { const all = fs.readFileSync(opt.logPath); return all.subarray(Math.min(offset, all.length)).toString('utf8'); } catch (_) { return ''; } }
function crashFiles() { try { return fs.readdirSync(opt.crashDir).filter(f => f.endsWith('.txt')); } catch (_) { return []; } }
function badPatterns(text) {
  const pats = [['floating too long', /floating too long/gi], ['Watching Server', /Watching Server/g], ['deadlock', /deadlock/gi],
    ['syncUninterruptibly', /syncUninterruptibly/g], ['Ticking entity', /Ticking entity/g], ['Attempted to cancel', /Attempted to cancel/g],
    ['Exception in server tick loop', /Exception in server tick loop/g]];
  return pats.map(([n, re]) => [n, (text.match(re) || []).length]).filter(x => x[1] > 0);
}

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], actionbars: [], titles: [], positions: [], kicks: [], errors: [], closed: false };
  let lastLoggedY = null;
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data); if (w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) st.frames.push({ kind: w[0], at: Date.now() });
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos === 2) st.actionbars.push({ text, at: Date.now() });
        else { st.chats.push({ text, at: Date.now() }); log(`CHAT: ${JSON.stringify(text).slice(0, 120)}`); }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, at: Date.now() });
      } else if (meta.name === 'position') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now() });
        if (lastLoggedY === null || Math.abs(lastLoggedY - data.y) > 0.01) {
          lastLoggedY = data.y;
          log(`S08 POSITION ${data.x.toFixed(2)}, ${data.y.toFixed(2)}, ${data.z.toFixed(2)}`);
        }
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data); log(`KICK_DISCONNECT ${plain(data.reason || '').slice(0, 100)}`);
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(1400);
  await waitFor(() => st.frames.find(f => f.kind === 1), 15000, 'Challenge');
  client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 2, '1.0.0') });
  await waitFor(() => st.frames.some(f => f.kind === 2), 6000, 'ModeState');
  return st;
}

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const proof = {};
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 lock-anchor floating regression === label=${opt.label} user=${opt.user} observeMs=${opt.observeMs}`);
  let st = null, floatTimer = null;
  const crashesBefore = crashFiles();
  let logOffset = 0;
  try { logOffset = fs.statSync(opt.logPath).size; } catch (_) {}
  try {
    const diff = await rcon('difficulty 1');
    step('RCON: difficulty=1 Easy server ready', /1|easy/i.test(diff.text) && !diff.error, `reply=${JSON.stringify(diff.text)} rtt=${diff.ms}ms`);
    await sleep(400);

    st = await connect(opt.user);
    await waitFor(() => st.positions.length >= 1, 8000, 'initial position');
    await waitFor(() => st.titles.some(x => x.action === 0), 9000, 'Register title');
    await waitFor(() => st.actionbars.length >= 1, 9000, 'actionbar');
    const ground = st.positions[st.positions.length - 1];
    proof.groundY = ground.y;
    step('locked player spawned on FLAT ground: initial Y known', true, `ground=(${ground.x.toFixed(2)}, ${ground.y.toFixed(2)}, ${ground.z.toFixed(2)})`);

    let cm = st.chats.length, tm = st.titles.length;
    st.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => st.chats.slice(cm).some(c => /Registration successful|注册成功/.test(c.text)), 10000, '/register success');
    await waitFor(() => st.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after register');
    await sleep(500);

    // send onGround=false C04 position packets at (x, y, z) every 50ms for observeMs while locked
    async function floatingFlood(x, y, z) {
      let sent = 0; const t0 = Date.now();
      while (Date.now() - t0 < opt.observeMs) {
        try { if (!st.closed) { st.client.write('position', { x, y, z, onGround: false }); sent++; } } catch (_) {}
        await sleep(50);
      }
      return sent;
    }

    // ================= Round 0 control: /logout while standing on ground -> same anchor Y
    let posMark = st.positions.length, cMark = st.chats.length, tMark = st.titles.length;
    st.client.write('chat', { message: '/logout' });
    await waitFor(() => st.chats.slice(cMark).some(c => /Logged out|已登出/.test(c.text)), 8000, 'round0 logout line');
    await waitFor(() => st.titles.slice(tMark).some(x => x.action === 0 && /Login/.test(plain(x.text))), 8000, 'round0 Login title');
    await sleep(600);
    // If the anchor equals the current position no S08 teleport packet is sent; fall back to
    // the known current position (ground here).
    let anchor = st.positions.slice(posMark).pop() || { x: ground.x, y: ground.y, z: ground.z, at: Date.now() };
    step('Round 0 control: ground /logout keeps original ground anchor Y (and x/z)', !!anchor && Math.abs(anchor.y - ground.y) <= 0.2 && Math.abs(anchor.x - ground.x) <= 0.5 && Math.abs(anchor.z - ground.z) <= 0.5, `anchor=${anchor ? `(${anchor.x.toFixed(2)}, ${anchor.y.toFixed(2)}, ${anchor.z.toFixed(2)})` : 'none'} groundY=${ground.y.toFixed(2)}`);

    // ================= Two mid-air /logout rounds, 13.5s+ each
    for (let r = 1; r <= 2; r++) {
      // re-login (after round0 /logout or after previous mid-air round /logout)
      const lcm = st.chats.length, ltm = st.titles.length;
      st.client.write('chat', { message: '/login ' + opt.password });
      await waitFor(() => st.chats.slice(lcm).some(c => /Login successful|登录成功/.test(c.text)), 10000, `round ${r} /login success`);
      await waitFor(() => st.titles.slice(ltm).some(x => x.action === 3 || x.action === 4), 6000, `round ${r} CLEAR after login`);
      await sleep(400);

      // move the authenticated player 3 blocks up (zombie knockback analogue) -> airborne
      const midY = ground.y + 3.0;
      st.client.write('position', { x: ground.x, y: midY, z: ground.z, onGround: false });
      await sleep(180);
      posMark = st.positions.length; cMark = st.chats.length; tMark = st.titles.length; const aMark = st.actionbars.length;
      const logoutAt = Date.now();
      st.client.write('chat', { message: '/logout' });
      await waitFor(() => st.chats.slice(cMark).some(c => /Logged out|已登出/.test(c.text)), 8000, `round ${r} logout line`);
      await waitFor(() => st.titles.slice(tMark).some(x => x.action === 0 && /Login/.test(plain(x.text))), 8000, `round ${r} Login title after airborne logout`);
      await sleep(500);
      // Old bug: anchorY == midY => no S08 teleport; fall back to the mid-air position so the
      // assertion fails. Fixed: safe ground anchor differs => S08 arrives with ground Y+1.
      anchor = st.positions.slice(posMark).pop() || { x: ground.x, y: midY, z: ground.z, at: Date.now() };
      const anchorValid = !!anchor && Math.abs(anchor.y - ground.y) <= 0.25 && Math.abs(anchor.x - ground.x) <= 1.0 && Math.abs(anchor.z - ground.z) <= 1.0;
      step(`Round ${r}: mid-air (${midY.toFixed(1)}) /logout anchors at safe ground top Y+1, NOT mid-air`, anchorValid, `midY=${midY.toFixed(2)} anchor=${anchor ? `(${anchor.x.toFixed(2)}, ${anchor.y.toFixed(2)}, ${anchor.z.toFixed(2)})` : 'no S08'} groundY=${ground.y.toFixed(2)}`);
      proof['round' + r + 'AnchorY'] = anchor ? anchor.y : null;
      proof['round' + r + 'MidY'] = midY;

      // Keep sending C04 positions at the server's anchor Y with onGround=false for 13.5s+:
      // with the old mid-air anchor this increments floatingTickCount (no block collision below
      // bounding box, deltaY ~ 0) and vanilla kicks "floating too long" after 80 packets (~4s).
      const ax = anchor ? anchor.x : ground.x, ay = anchor ? anchor.y : midY, az = anchor ? anchor.z : ground.z;
      const sentAtStart = st.actionbars.length;
      const flood = floatingFlood(ax, ay, az);
      let floodSent = 0;
      // count flood concurrently via polling
      const poll = setInterval(() => {}, 100000);
      const t0 = Date.now();
      await sleep(opt.observeMs);
      clearInterval(poll);
      const floodRes = await Promise.race([flood, sleep(opt.observeMs + 5000).then(() => -1)]);
      const bars = st.actionbars.length - sentAtStart;
      const list = await rcon('list');
      const ok = !st.closed && st.kicks.length === 0 && st.errors.length === 0 && !list.error && list.ms < 3000 && bars >= 8;
      step(`Round ${r}: ${opt.observeMs}ms onGround=false at anchor -> NO floating kick / disconnect; server ticking`, ok,
        `closed=${st.closed} kicks=${st.kicks.length} actionbars=${bars} rcon=${list.ms}ms floodPositions=${typeof floodRes === 'number' ? floodRes : '?'} anchorY=${ay.toFixed(2)}`);
      proof['round' + r + 'Bars'] = bars;
      proof['round' + r + 'Kicks'] = st.kicks.length;
    }

    // final re-login after second mid-air round
    const fcm = st.chats.length, ftm = st.titles.length;
    st.client.write('chat', { message: '/login ' + opt.password });
    await waitFor(() => st.chats.slice(fcm).some(c => /Login successful|登录成功/.test(c.text)), 10000, 'final /login after 2 airborne rounds');
    await waitFor(() => st.titles.slice(ftm).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after final login');
    step('After 2 mid-air /logout rounds (13.5s+ each): /login succeeds + title CLEAR', true, `kicks=${st.kicks.length} closed=${st.closed}`);

    await sleep(500);
    const pats = badPatterns(readNewLog(logOffset));
    const crashesAfter = crashFiles().filter(f => !crashesBefore.includes(f));
    step('LOG: no floating-too-long / Watching Server / deadlock / syncUninterruptibly / Ticking entity / crash report', pats.length === 0 && crashesAfter.length === 0, `patterns=${JSON.stringify(pats)} newCrashFiles=${crashesAfter.length}`);
    const fl = await rcon('list');
    step('Server alive at end (RCON list)', !!(fl.text) && !fl.error, `${JSON.stringify(String(fl.text).slice(0, 80))} rtt=${fl.ms}ms`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    if (floatTimer) clearInterval(floatTimer);
    try { if (st && !st.closed) st.client.end('cleanup'); } catch (_) {}
    await sleep(400); clearTimeout(wd);
  }
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name); rec.evidence = proof;
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
