#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.9.4-Forge stateful BossBar privacy raw E2E (retrofit 2026-12-26).
 *
 * 1.9.4 has native BossBar packets (SPacketUpdateBossInfo; a summoned WitherBoss creates one)
 * and no /bossbar command. This probe uses a real WitherBoss near the player (RCON):
 *   locked -> boss_bar ADD from the server is dropped + tracked (client model stays empty;
 *             RCON testfor proves the bar entity exists server-side);
 *   /register -> our restore replays the tracked ADD (client sees the bar);
 *   /logout  -> our relock actively sends REMOVE (client model empty), no further updates leak;
 *   /login   -> restore replays ADD again;
 *   kill WitherBoss while authenticated -> server REMOVE clears the model (tracking updates).
 * Requires RCON (--rconPort/--rconPassword).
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
  label: args.label || 'boss194', host: args.host || '127.0.0.1', port: Number(args.port || 25594),
  rconPort: Number(args.rconPort || 25595), rconPassword: args.rconPassword || '',
  user: args.user || ('Bb' + Date.now().toString(36).slice(-7)).slice(0, 16),
  password: args.password || ('Bb' + crypto.randomBytes(5).toString('hex') + '!A'),
  timeoutMs: Number(args.timeout || 120000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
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

function connect(username) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.9.4', auth: 'offline', hideErrors: true });
    const st = { client, username, chats: [], bossBars: new Map(), bossEvents: [], frames: [], closed: false, errors: [] };
    client.on('packet', (data, meta) => {
      try {
        if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
          const w = Buffer.from(data.data); if (w.length >= 8 && w.subarray(1, 5).equals(MAGIC)) st.frames.push({ kind: w[0], wireLen: w.length });
        } else if (meta.name === 'chat' && data.position !== 2) {
          st.chats.push({ text: plain(data.message), at: Date.now() });
        } else if (meta.name === 'boss_bar') {
          const ev = { action: data.action, uuid: String(data.entityUUID || ''), at: Date.now(), raw: JSON.stringify(data).slice(0, 160) };
          st.bossEvents.push(ev);
          if (data.action === 0 || data.action === 2 || data.action === 4) st.bossBars.set(ev.uuid, ev);
          else if (data.action === 1) st.bossBars.delete(ev.uuid);
          log(`${username} boss_bar action=${data.action} uuid=${ev.uuid}`);
        } else if (meta.name === 'kick_disconnect') {
          st.kick = data;
        }
      } catch (e) { st.errors.push(String(e && e.message || e)); }
    });
    client.on('error', e => st.errors.push(String(e && e.message || e)));
    client.on('end', () => { st.closed = true; });
    client.on('login', () => resolve(st));
    setTimeout(() => reject(new Error('connect timeout')), 15000);
  });
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
async function sendChat(st, cmd) { st.client.write('chat', { message: cmd }); }
async function waitChat(st, re, ms, what) {
  const start = st.chats.length;
  try { await waitFor(() => st.chats.length > start, ms, what || 'chat'); } catch (_) {}
  await sleep(150);
  const hit = st.chats.slice(start).find(c => re.test(c.text));
  if (!hit) throw new Error('expected chat ' + re + ' (' + (what || '') + '), got: ' + JSON.stringify(st.chats.slice(start).map(c => c.text)));
  return hit;
}
async function helloChat(st) {
  const ch = await waitFor(() => st.frames.find(f => f.kind === 1), 15000, 'Challenge');
  const l = Buffer.from('en_us'), v = Buffer.from('1.0.0');
  st.client.write('custom_payload', { channel: CHANNEL, data: Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([2, v.length]), v]) });
  await waitFor(() => st.frames.some(f => f.kind === 2), 5000, 'ModeState');
  return ch;
}

async function main() {
  log(`=== UniLogin 1.9.4 stateful BossBar raw E2E label=${opt.label} port=${opt.port} rcon=${opt.rconPort} ===`);
  const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID };
  if (!opt.rconPassword) { step('RCON credentials supplied', false, 'missing --rconPassword'); finish(rec); return; }
  let st = null;
  try {
    // make sure no stale bar exists before the run
    await rcon('kill @e[type=WitherBoss]'); await sleep(300);
    st = await connect(opt.user);
    await helloChat(st);
    await waitFor(() => st.chats.some(c => /\/register/.test(c.text)), 9000, 'initial /register guide');
    await sleep(250);
    for (const cmd of ['effect ' + opt.user + ' resistance 120 4', 'effect ' + opt.user + ' regeneration 120 3', 'effect ' + opt.user + ' absorption 120 3']) {
      log('RCON ' + cmd + ' => ' + String(await rcon(cmd)).slice(0, 80));
    }
    // The wither spawns at loaded world-spawn coordinates near the player; its boss bar ADD
    // is generated by the real server and must be dropped for the locked player.
    const sum = await rcon('summon WitherBoss 0 70 0');
    log('RCON summon WitherBoss 0 70 0 => ' + sum);
    step('server truth: WitherBoss summoned (RCON)', /successfully summoned/i.test(sum), String(sum).slice(0, 80));
    await sleep(1600);
    const found = await rcon('testfor @e[type=WitherBoss]');
    step('server truth: WitherBoss exists (bossbar owner alive, RCON)', /Found Wither/i.test(found), String(found).slice(0, 100));
    step('locked: boss_bar ADD is dropped (client model empty; no boss_bar packet leaked)',
      st.bossBars.size === 0 && st.bossEvents.length === 0, `model=${st.bossBars.size} packets=${st.bossEvents.length}`);

    await sendChat(st, `/register ${opt.password} ${opt.password}`);
    const reg = await waitChat(st, /Registration successful/, 10000, 'registration success');
    step('/register succeeds (green line)', /Registration successful/.test(reg.text), reg.text.slice(0, 80));
    let added = false;
    try { await waitFor(() => st.bossBars.size >= 1, 4000, 'restored bossbar ADD'); added = true; } catch (_) {}
    step('AUTH restore: tracked bossbar ADD is re-sent (client sees the bar again)', added && st.bossBars.size === 1, `model=${st.bossBars.size} events=${JSON.stringify(st.bossEvents.map(e => e.action))}`);

    await sendChat(st, '/logout');
    const lo = await waitChat(st, /Logged out/, 8000, 'logout line');
    let removed = false;
    try { await waitFor(() => st.bossBars.size === 0 && st.bossEvents.some(e => e.action === 1), 4000, 'logout REMOVE'); removed = true; } catch (_) {}
    step('/logout: active REMOVE clears the client bossbar model (single logout line)', removed && st.bossBars.size === 0 && /Logged out/.test(lo.text), `model=${st.bossBars.size} events=${JSON.stringify(st.bossEvents.map(e => e.action))}`);
    const beforeLocked = st.bossEvents.length;
    await sleep(1200);
    step('re-locked: no further bossbar ADD/UPDATE leaks while locked', st.bossBars.size === 0 && st.bossEvents.length === beforeLocked, `newEvents=${st.bossEvents.length - beforeLocked}`);

    await sendChat(st, `/login ${opt.password}`);
    const ok = await waitChat(st, /Login successful/, 10000, 'login success');
    let readded = false;
    try { await waitFor(() => st.bossBars.size === 1, 4000, 're-login ADD'); readded = true; } catch (_) {}
    step('/login: restore re-adds the tracked bossbar (client model has 1 bar)', readded && /Login successful/.test(ok.text), `model=${st.bossBars.size}`);

    const kill = await rcon('kill @e[type=WitherBoss]');
    let killed = false;
    try { await waitFor(() => st.bossBars.size === 0 && st.bossEvents.some(e => e.action === 1), 5000, 'server REMOVE after kill'); killed = true; } catch (_) {}
    step('authenticated: server REMOVE after WitherBoss death clears the model (forwarded normally)', killed && st.bossBars.size === 0, `kill=${String(kill).slice(0, 40)} model=${st.bossBars.size}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('bossbar phase completed without exception', false, String(e && e.message || e));
  } finally {
    try { await rcon('kill @e[type=WitherBoss]'); } catch (_) {}
    if (st) { try { st.client.end('done'); } catch (_) {} }
    await sleep(400);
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
