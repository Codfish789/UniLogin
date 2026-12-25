#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9 server-side reconnect/hello probe (task-128 companion).
 *
 * The client-side helloSent reset is covered by ClientRuntimeReconnectTest; this raw probe
 * verifies the server contract that makes the reconnect work per connection:
 *   A) a vanilla/no-ClientHello connection gets /login gui unavailable;
 *   B) reconnect with ClientHello (zh_cn, CHAT) -> hello locale drives titles/subtitle/chat in
 *      Chinese (no C15 needed), /register + /logout work, 3 wrong /login -> KICK25 + disconnect;
 *   C) reconnect AGAIN after that kick with ClientHello zh_cn -> new challenge/ModeState,
 *      Chinese Login title, and /login gui now yields ModeState(GUI)+OpenGui frame (NOT the
 *      "client not installed / incompatible" reply). This is the server half of kick ->
 *      reconnect -> hello resend -> /login gui usable (real-client retest = legacy-client).
 */
const mc = require('minecraft-protocol');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'reconnect189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('RCN' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('Rc' + crypto.randomBytes(5).toString('hex') + '!A'),
  wrongPassword: args.wrongPassword || ('Wrong' + crypto.randomBytes(4).toString('hex') + '!A'),
  timeoutMs: Number(args.timeout || 120000),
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
function buildHello(locale, preferred, ver) {
  const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii');
  return Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([preferred, v.length]), v]);
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(20); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }

async function connect(username, helloLocale) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], titles: [], actionbars: [], kicks: [], errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data);
        if (w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) {
          const f = { kind: w[0], at: Date.now() };
          if (w[0] === 2 && w.length > 8) { f.mode = w[8]; f.guiOpen = w[9]; }
          if (w[0] === 3 && w.length > 7) { f.form = w[7]; }
          if (w[0] === 5 && w.length > 8) { f.reason = w.readUInt16BE(8); }
          st.frames.push(f);
        }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos !== 2) { st.chats.push({ text, at: Date.now() }); log(`CHAT: ${JSON.stringify(text).slice(0, 120)}`); }
        else st.actionbars.push({ text, at: Date.now() });
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, at: Date.now() });
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data);
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(1400);
  await waitFor(() => st.frames.find(f => f.kind === 1), 15000, 'Challenge ' + username);
  if (helloLocale) {
    client.write('custom_payload', { channel: CHANNEL, data: buildHello(helloLocale, 2, '1.0.0') });
    await waitFor(() => st.frames.some(f => f.kind === 2), 6000, 'ModeState ' + username);
  }
  return st;
}

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 reconnect/hello probe === label=${opt.label} user=${opt.user}`);
  let a = null, b = null, c = null;
  try {
    // ---- A: vanilla/no-hello connection: /login gui must be unavailable
    a = await connect(opt.user, null);
    await waitFor(() => a.titles.some(x => x.action === 0), 9000, 'A Register title');
    let cm = a.chats.length;
    a.client.write('chat', { message: '/login gui' });
    await waitFor(() => a.chats.length > cm, 6000, 'A /login gui reply');
    const aFrames = a.frames.filter(f => f.kind === 2 || f.kind === 3).length;
    const aReply = a.chats[a.chats.length - 1].text;
    step('A: no-ClientHello -> reply is unavailable/error (no ModeState GUI / OpenGui frame)', aFrames === 0 && /不可用|未安装|incompatible|not installed|密码|password|客户端|client/i.test(aReply) && !/注册成功|Login successful/.test(aReply), `reply=${JSON.stringify(aReply).slice(0, 120)}`);
    a.client.end('done'); a.closed = true; await sleep(1300);

    // ---- B: reconnect WITH ClientHello zh_cn (preferred CHAT) -> hello locale applies (zh titles)
    b = await connect(opt.user, 'zh_cn');
    await waitFor(() => b.titles.some(x => x.action === 0 && /\u6ce8\u518c/.test(plain(x.text))), 9000, 'B zh Register title from hello locale');
    step('B: reconnect with ClientHello zh_cn -> ModeState CHAT + Chinese title (hello locale applied, no C15)', b.frames.some(f => f.kind === 2 && f.mode === 2) && b.titles.some(x => x.action === 0 && /\u6ce8\u518c/.test(plain(x.text))), `modeState=${JSON.stringify(b.frames.filter(f => f.kind === 2).map(f => ({ mode: f.mode, guiOpen: f.guiOpen })))} title=${JSON.stringify(b.titles.find(x => x.action === 0) ? plain(b.titles.find(x => x.action === 0).text) : '')}`);
    cm = b.chats.length;
    b.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => b.chats.slice(cm).some(x => /\u6ce8\u518c\u6210\u529f/.test(x.text)), 10000, 'B zh register success');
    step('B: Hello zh_cn locale applies to chat replies (/register zh green)', true, '注册成功');
    await sleep(500);
    b.client.write('chat', { message: '/logout' });
    await waitFor(() => b.chats.some(x => /\u5df2\u767b\u51fa/.test(x.text)), 8000, 'B zh logout');
    await sleep(800);
    for (let i = 0; i < 3; i++) {
      b.client.write('chat', { message: '/login ' + opt.wrongPassword });
      await sleep(900);
    }
    await waitFor(() => b.kicks.length > 0 || b.closed, 8000, 'B KICK25/disconnect');
    step('B: chat /login 3 wrong -> KICK25 + disconnect (as legacy-client kick scenario)', b.kicks.length > 0 && b.frames.some(f => f.kind === 5 && f.reason === 25) && b.closed, `kicks=${b.kicks.length} kickFrameReason=${(b.frames.find(f => f.kind === 5) || {}).reason} closed=${b.closed}`);
    await sleep(800);

    // ---- C: reconnect after KICK with ClientHello zh_cn -> fresh hello, Chinese Login title, /login gui works
    c = await connect(opt.user, 'zh_cn');
    await waitFor(() => c.titles.some(x => x.action === 0 && /\u767b\u5f55/.test(plain(x.text))), 9000, 'C zh Login title after reconnect');
    step('C: reconnect after KICK with ClientHello zh_cn -> new Challenge/hello, Chinese [ 登录 ] title', c.frames.some(f => f.kind === 2 && f.mode === 2) && c.titles.some(x => x.action === 0 && /\u767b\u5f55/.test(plain(x.text))), 'Login title zh');
    const cChatsBefore = c.chats.length, cFramesBefore = c.frames.length;
    c.client.write('chat', { message: '/login gui' });
    await waitFor(() => c.frames.slice(cFramesBefore).some(f => f.kind === 3) || c.chats.length > cChatsBefore, 6000, 'C /login gui response');
    await sleep(400);
    const guiFrames = c.frames.slice(cFramesBefore).filter(f => f.kind === 2 || f.kind === 3);
    const gotGui = guiFrames.some(f => f.kind === 3) && guiFrames.some(f => f.kind === 2 && f.mode === 1);
    const unavailableAfter = c.chats.slice(cChatsBefore).some(x => /\u5f53\u524d\u5ba2\u6237\u7aef\u672a\u5b89\u88c5|unavailable|not installed/i.test(x.text));
    step('C: /login gui after kicked reconnect is available -> ModeState(GUI)+OpenGui frames, NOT unavailable', gotGui && !unavailableAfter, `guiFrames=${JSON.stringify(guiFrames.map(f => ({ kind: f.kind, mode: f.mode, form: f.form })))} chats=${JSON.stringify(c.chats.slice(cChatsBefore).map(x => x.text)).slice(0, 100)}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const x of [a, b, c]) { try { if (x && !x.closed) x.client.end('cleanup'); } catch (_) {} }
    await sleep(400); clearTimeout(wd);
  }
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
