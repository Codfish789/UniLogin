#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge P0 concurrency regression (task-130): /logout deadlock.
 *
 * Old build: server thread inside /logout -> lockHideMetadata -> runSendOnEventLoop called
 * submit(task).syncUninterruptibly(); at the same time Netty was processing client C03 moves
 * whose PacketThreadUtil.addScheduledTask takes the main-thread queue lock -> deadlock ->
 * 60s watchdog "Watching Server" kill. Ordinary C03 movement could trigger it (not just
 * knockback).
 *
 * This probe runs a persistent C03 `flying` flood from the raw client (every 3ms) through
 * authenticated play + zombie hits + repeated /logout -> /login rounds on a real Forge 1.8.9
 * server (FLAT, difficulty=1 Easy, midnight):
 *   - /register, Zombie near: hurt arrives normally (auth + targeting works)
 *   - 3 rounds: under C03 flood /logout -> single logout line + Login title/actionbar + RCON
 *     responsive + 8s after 1.5s grace zero hurt events + actionbar ticking; re-/login works
 *   - final /login succeeds; no crash/deadlock/watchdog markers; no new crash report.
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
  label: args.label || 'concurrency189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('CNC' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('Cn' + crypto.randomBytes(5).toString('hex') + '!A'),
  rconPort: Number(args.rconPort || 25630), rconPassword: args.rconPassword || '',
  rounds: Number(args.rounds || 3), observeMs: Number(args.observeMs || 8000),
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
const ZOMBIE = 54;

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

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], actionbars: [], titles: [], positions: [], mobs: [], hurts: [], selfId: null, kicks: [], errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data); if (w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) st.frames.push({ kind: w[0], at: Date.now() });
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos === 2) st.actionbars.push({ text, at: Date.now() });
        else { st.chats.push({ text, at: Date.now() }); log(`CHAT: ${JSON.stringify(text).slice(0, 140)}`); }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, at: Date.now() });
      } else if (meta.name === 'position') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now() });
      } else if (meta.name === 'spawn_entity_living') {
        st.mobs.push({ entityId: data.entityId, type: data.type, at: Date.now() });
      } else if (meta.name === 'login') {
        st.selfId = data.entityId;
      } else if (meta.name === 'entity_status') {
        if (st.selfId !== null && data.entityId === st.selfId && data.entityStatus === 2) { st.hurts.push({ at: Date.now() }); log('HURT self entityStatus=2'); }
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data);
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

function readNewLog(offset) { try { const all = fs.readFileSync(opt.logPath); return all.subarray(Math.min(offset, all.length)).toString('utf8'); } catch (_) { return ''; } }
function crashFiles() { try { return fs.readdirSync(opt.crashDir).filter(f => f.endsWith('.txt')); } catch (_) { return []; } }
function crashPatterns(text) {
  const pats = [['Watching Server', /Watching Server/g], ['Deadlock', /deadlock/gi], ['syncUninterruptibly', /syncUninterruptibly/g],
    ['Ticking entity', /Ticking entity/g], ['Attempted to cancel', /Attempted to cancel/g], ['Exception in server tick loop', /Exception in server tick loop/g],
    ['Uncaught exception', /Uncaught exception/g], ['crash report', /crash-reports[\\/]crash-/g]];
  return pats.map(([n, re]) => [n, (text.match(re) || []).length]).filter(x => x[1] > 0);
}

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const proof = {};
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 C03-flood /logout deadlock concurrency probe === label=${opt.label} user=${opt.user} rounds=${opt.rounds}`);
  let st = null, floodTimer = null;
  const crashesBefore = crashFiles();
  let logOffset = 0;
  try { logOffset = fs.statSync(opt.logPath).size; } catch (_) {}
  let floodSent = 0;
  try {
    const diff = await rcon('difficulty 1');
    step('RCON: difficulty=1 (Easy) server ready', /1|easy/i.test(diff.text) && !diff.error, `reply=${JSON.stringify(diff.text)} rtt=${diff.ms}ms`);
    for (const c of ['gamerule doDaylightCycle false', 'time set 18000', 'gamerule doMobSpawning false', 'gamerule naturalRegeneration false', 'kill @e[type=Zombie]']) {
      const r = await rcon(c); log(`RCON ${c} -> ${JSON.stringify(String(r.text).slice(0, 90))}`);
    }
    await sleep(500);

    st = await connect(opt.user);
    await waitFor(() => st.positions.length >= 1, 8000, 'player position');
    await waitFor(() => st.titles.some(x => x.action === 0), 9000, 'Register title');
    await waitFor(() => st.actionbars.length >= 1, 9000, 'first actionbar');
    const pos = st.positions[st.positions.length - 1];

    // Persistent C03 flood throughout auth/hits/logout/login rounds (every 3ms).
    floodTimer = setInterval(() => { try { if (!st.closed) { st.client.write('flying', { onGround: true }); floodSent++; } } catch (_) {} }, 3);
    log('C03 flying flood started (3ms interval)');

    let cm = st.chats.length, tm = st.titles.length;
    st.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => st.chats.slice(cm).some(c => /Registration successful|注册成功/.test(c.text)), 10000, '/register success under C03 flood');
    step('Auth under C03 flood: /register succeeds', true, `floodSent=${floodSent}`);
    await waitFor(() => st.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after register');
    await sleep(500);

    const z0 = await rcon(`summon Zombie ${(pos.x + 2).toFixed(2)} ${pos.y.toFixed(2)} ${pos.z.toFixed(2)}`);
    log('RCON summon Zombie -> ' + JSON.stringify(String(z0.text).slice(0, 80)));
    await waitFor(() => st.mobs.some(m => m.type === ZOMBIE && m.at >= z0.at - 1200), 5000, 'Zombie spawn');
    const hurtMark0 = st.hurts.length;
    try { await waitFor(() => st.hurts.length > hurtMark0, 15000, 'first zombie hit after auth'); } catch (_) {}
    step('Auth + C03 flood: Zombie targets and lands a hit (entity_status hurt)', st.hurts.length > hurtMark0, `hurts=${st.hurts.length - hurtMark0} floodSent=${floodSent} selfId=${st.selfId}`);

    let roundsOk = 0, minBars = 999, maxRconMs = 0;
    for (let r = 1; r <= opt.rounds; r++) {
      if (r > 1) {
        // re-login from the locked state produced by the previous round's /logout
        const hm = st.hurts.length, cm2 = st.chats.length;
        st.client.write('chat', { message: '/login ' + opt.password });
        await waitFor(() => st.chats.slice(cm2).some(c => /Login successful|登录成功/.test(c.text)), 12000, `round ${r} /login success`);
        await waitFor(() => st.hurts.length > hm, 15000, `round ${r} zombie re-targets after login`);
      }
      const cMark = st.chats.length, tMark = st.titles.length, aMark = st.actionbars.length, hMark = st.hurts.length;
      const tLogout = Date.now();
      st.client.write('chat', { message: '/logout' });
      await waitFor(() => st.chats.slice(cMark).some(c => /Logged out|已登出/.test(c.text)), 8000, `round ${r} logout line`);
      await waitFor(() => st.titles.slice(tMark).some(x => x.action === 0 && /Login/.test(plain(x.text))), 8000, `round ${r} Login title`);
      await waitFor(() => st.actionbars.slice(aMark).some(x => { const m = x.text.match(/Attempts left: (\d+)/); return m && m[1] === '3'; }), 8000, `round ${r} actionbar attempts=3`);
      const list = await rcon('list');
      maxRconMs = Math.max(maxRconMs, list.ms);
      await sleep(1500); // grace for an in-flight attack right at logout
      const graceEnd = Date.now();
      const barsAtGrace = st.actionbars.length;
      await sleep(opt.observeMs);
      const roundBars = st.actionbars.length - barsAtGrace;
      minBars = Math.min(minBars, roundBars);
      const lateHurts = st.hurts.filter(h => h.at >= graceEnd).length;
      const logoutLines = st.chats.slice(cMark).filter(c => /Logged out|已登出/.test(c.text)).length;
      const ok = !st.closed && st.kicks.length === 0 && !list.error && list.ms < 3000 && lateHurts === 0 && roundBars >= 4 && logoutLines === 1;
      if (ok) roundsOk++;
      step(`Round ${r}: C03 flood + /logout -> responsive, single logout line, Login title, 0 hurt in ${opt.observeMs}ms, actionbar ticking`, ok,
        `rcon=${list.ms}ms bars=${roundBars} lateHurts=${lateHurts} logoutLines=${logoutLines} hurtsAtLogout=${st.hurts.length - hMark} floodSent=${floodSent}`);
    }
    proof.rounds = opt.rounds; proof.roundsOk = roundsOk; proof.maxRconMs = maxRconMs; proof.minBarsAfterLogout = minBars; proof.floodSent = floodSent; proof.hurts = st.hurts.length;

    // final /login after last logout must work (server not wedged), then stop flood and verify
    const fm = st.chats.length, ft = st.titles.length;
    st.client.write('chat', { message: '/login ' + opt.password });
    await waitFor(() => st.chats.slice(fm).some(c => /Login successful|登录成功/.test(c.text)), 12000, 'final /login after repeated logouts');
    await waitFor(() => st.titles.slice(ft).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after final login');
    step('After repeated C03-flood logout/login rounds: final /login succeeds + title CLEAR', true, `roundsOk=${roundsOk}/${opt.rounds}`);
    clearInterval(floodTimer); floodTimer = null;
    await sleep(400);

    await sleep(500);
    const newLog = readNewLog(logOffset);
    const pats = crashPatterns(newLog);
    const crashesAfter = crashFiles().filter(f => !crashesBefore.includes(f));
    step('LOG: no Watching Server / deadlock / syncUninterruptibly / Ticking entity / crash report', pats.length === 0 && crashesAfter.length === 0, `patterns=${JSON.stringify(pats)} newCrashFiles=${crashesAfter.length}`);
    const finalList = await rcon('list');
    step('Server alive & responsive at end (RCON list)', !!(finalList.text) && !finalList.error && finalList.ms < 3000, `${JSON.stringify(String(finalList.text).slice(0, 80))} rtt=${finalList.ms}ms`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    if (floodTimer) clearInterval(floodTimer);
    try { if (st && !st.closed) st.client.end('cleanup'); } catch (_) {}
    await sleep(400); clearTimeout(wd);
  }
  proof.floodSent = floodSent;
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name); rec.evidence = proof;
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
