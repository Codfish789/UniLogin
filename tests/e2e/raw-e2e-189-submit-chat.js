#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge GUI (AuthSubmit) success-confirmation raw E2E.
 *
 * Verifies the 1.7.10 ruling c19aaa1/fab25615 ported to 1.8.9: a successful GUI
 * AuthSubmit (REGISTER or LOGIN) must produce exactly ONE green chat line
 * (register.success / login.success) in addition to AuthResult OK, while wrong
 * passwords and unsupported/REAUTH action 0 never emit a green confirmation.
 *
 * Real Forge 1.8.9 dedicated server + vanilla-style minecraft-protocol 1.8.9 client.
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
  label: args.label || 'submit-chat', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('GUI189' + Date.now().toString(36).toUpperCase().slice(-4)),
  password: args.password || ('Gui' + crypto.randomBytes(5).toString('hex') + '!A'),
  wrongPassword: args.wrongPassword || ('Wrong' + crypto.randomBytes(4).toString('hex') + '!A'),
  timeoutMs: Number(args.timeout || 150000),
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
const AAD_LABEL = Buffer.from('unilogin:auth:v1', 'ascii');
const T = { CHALLENGE: 1, MODE_STATE: 2, OPEN_GUI: 3, AUTH_RESULT: 4, KICK: 5, ERROR: 6, HELLO: 0x11, AUTH_SUBMIT: 0x13 };
const u8 = n => Buffer.from([n & 0xff]);
const u16 = n => { const b = Buffer.alloc(2); b.writeUInt16BE(n & 0xffff); return b; };
const cat = (...ps) => Buffer.concat(ps);

function parseS2C(wire) {
  const disc = wire[0], app = wire.subarray(1);
  if (!app.subarray(0, 4).equals(MAGIC) || app.readUInt16BE(4) !== 1 || app[6] !== disc) throw new Error('bad frame');
  let o = 7; const need = n => { if (o + n > app.length) throw new Error('truncated'); };
  const m = { kind: 'unknown', disc, wireLen: wire.length };
  if (disc === T.CHALLENGE) { need(16); m.nonce = Buffer.from(app.subarray(o, o + 16)); o += 16; need(2); const pl = app.readUInt16BE(o); o += 2; need(pl); m.rsaPublicKeyDer = Buffer.from(app.subarray(o, o + pl)); o += pl; m.defaultUiMode = app[o]; m.kind = 'challenge'; }
  else if (disc === T.MODE_STATE) { m.mode = app[7]; m.guiOpen = app[8]; m.reason = app[9]; m.kind = 'modeState'; }
  else if (disc === T.OPEN_GUI) { m.form = app[7]; m.kind = 'openGui'; }
  else if (disc === T.AUTH_RESULT) { if (app.length !== 32) throw new Error('authResult len'); m.action = app[7]; m.requestId = app.readBigUInt64BE(8); m.code = app.readUInt16BE(16); m.remainingAttempts = app[18]; m.retryAfterMs = app.readUInt32BE(19); m.authMethod = app[31]; m.kind = 'authResult'; }
  else if (disc === T.KICK) { m.reason = app.readUInt16BE(7); m.kind = 'kick'; }
  else if (disc === T.ERROR) { m.code = app.readUInt16BE(7); m.kind = 'error'; }
  return m;
}
function buildHello(locale, preferred, ver) {
  const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii');
  return cat(u8(T.HELLO), MAGIC, u16(1), u8(T.HELLO), u8(l.length), l, u8(preferred), u8(v.length), v);
}
function buildAuthSubmit(ch, action, username, password) {
  const requestId = crypto.randomBytes(8); if (requestId.readBigUInt64BE(0) === 0n) requestId[7] = 1;
  const key = crypto.randomBytes(16), iv = crypto.randomBytes(12);
  const user = Buffer.from(username, 'utf8'), pw = Buffer.from(password, 'utf8');
  const plain = cat(ch.nonce, requestId, u8(action), u8(user.length), user, u16(pw.length), pw);
  const c = crypto.createCipheriv('aes-128-gcm', key, iv, { authTagLength: 16 }); c.setAAD(cat(AAD_LABEL, requestId));
  const ct = cat(c.update(plain), c.final(), c.getAuthTag());
  const b64 = ch.rsaPublicKeyDer.toString('base64').replace(/(.{64})/g, '$1\n').replace(/\n$/, '');
  const pem = `-----BEGIN PUBLIC KEY-----\n${b64}\n-----END PUBLIC KEY-----\n`;
  const rct = crypto.publicEncrypt({ key: pem, padding: crypto.constants.RSA_PKCS1_OAEP_PADDING, oaepHash: 'sha256' }, key);
  return { wire: cat(u8(T.AUTH_SUBMIT), MAGIC, u16(1), u8(T.AUTH_SUBMIT), requestId, u16(rct.length), rct, iv, u16(ct.length), ct), requestId };
}
function plain(component) {
  try {
    let c = component; if (typeof c === 'string') c = JSON.parse(c);
    if (Array.isArray(c)) return c.map(plain).join('');
    if (typeof c !== 'object' || c === null) return String(c);
    let s = typeof c.text === 'string' ? c.text : '';
    if (c.extra) s += c.extra.map(plain).join('');
    return s;
  } catch (_) { return String(component || ''); }
}
function rawText(component) { return typeof component === 'string' ? component : JSON.stringify(component); }

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const m = parseS2C(Buffer.from(data.data)); m.at = Date.now(); st.frames.push(m);
        log(`S2C ${m.kind}` + (m.kind === 'authResult' ? ` action=${m.action} code=${m.code} remaining=${m.remainingAttempts} authMethod=${m.authMethod}` : m.kind === 'modeState' ? ` mode=${m.mode} guiOpen=${m.guiOpen}` : m.kind === 'openGui' ? ` form=${m.form}` : ''));
      } else if (meta.name === 'chat') {
        const text = plain(data.message); st.chats.push({ text, raw: rawText(data.message), at: Date.now() }); log(`S2C chat: ${text}`);
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); log('PACKET-ERROR ' + (e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); log('ERROR ' + (e && e.message || e)); });
  client.on('end', r => { st.closed = true; log('EVENT end ' + (r || '')); });
  await sleep(1300);
  return st;
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
function frameAfter(st, idx, kind) { for (let i = idx; i < st.frames.length; i++) if (st.frames[i].kind === kind) return st.frames[i]; return null; }
async function submitOn(st, ch, action, password) {
  const idx = st.frames.length;
  const b = buildAuthSubmit(ch, action, st.username, password);
  st.client.write('custom_payload', { channel: CHANNEL, data: b.wire });
  return await waitFor(() => st.frames.slice(idx).find(f => f.kind === 'authResult' && f.requestId === BigInt('0x' + b.requestId.toString('hex'))) || st.frames.slice(idx).find(f => f.kind === 'error'), 20000, 'AuthResult');
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
function green(chat) { return /"color":"green"/.test(chat.raw); }
const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 GUI AuthSubmit success-confirmation E2E === label=${opt.label} port=${opt.port} user=${opt.user}`);
  let a = null, b = null, c = null;
  try {
    // ---------- Connection A: GUI REGISTER via AuthSubmit => one green register.success
    a = await connect(opt.user);
    let ch = await waitFor(() => a.frames.find(f => f.kind === 'challenge'), 15000, 'Challenge A');
    let idx = a.frames.length;
    a.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 1, '1.0.0') });
    const ms = await waitFor(() => frameAfter(a, idx, 'modeState'), 6000, 'ModeState GUI');
    await waitFor(() => frameAfter(a, idx, 'openGui'), 4000, 'OpenGui');
    step('A: GUI mode negotiated (ModeState GUI guiOpen=1 + OpenGui)', ms.mode === 1 && ms.guiOpen === 1, `mode=${ms.mode} guiOpen=${ms.guiOpen}`);
    const chatsBeforeReg = a.chats.length;
    let ev = await submitOn(a, ch, 2, opt.password);
    step('A: GUI AuthSubmit REGISTER => AuthResult OK (action=2, authMethod=1)', ev.kind === 'authResult' && ev.code === 0 && ev.action === 2 && ev.authMethod === 1, `kind=${ev.kind} code=${ev.code} action=${ev.action} authMethod=${ev.authMethod}`);
    await waitFor(() => a.chats.length >= chatsBeforeReg + 1, 5000, 'register success chat');
    await sleep(1600); // allow any duplicate to arrive
    const regChats = a.chats.slice(chatsBeforeReg);
    step('A: exactly ONE green chat line after GUI REGISTER success', regChats.length === 1 && /Registration successful\. You are now logged in\./.test(regChats[0].text) && green(regChats[0]) && /^\[UniLogin\]/.test(regChats[0].text), `newChats=${regChats.length} lines=${JSON.stringify(regChats.map(c => c.text))}`);
    a.client.end('done'); a.closed = true; await sleep(1500);

    // ---------- Connection B: GUI LOGIN wrong password (no green) then correct (one green login.success)
    b = await connect(opt.user);
    ch = await waitFor(() => b.frames.find(f => f.kind === 'challenge'), 15000, 'Challenge B');
    idx = b.frames.length;
    b.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 1, '1.0.0') });
    await waitFor(() => frameAfter(b, idx, 'modeState'), 6000, 'ModeState GUI B');
    await waitFor(() => frameAfter(b, idx, 'openGui'), 4000, 'OpenGui B');
    let chatMark = b.chats.length;
    ev = await submitOn(b, ch, 1, opt.wrongPassword);
    step('B: GUI AuthSubmit LOGIN wrong password => ERR_INVALID_PASSWORD(1), remaining=2', ev.kind === 'authResult' && ev.code === 1 && ev.remainingAttempts === 2, `code=${ev.code} remaining=${ev.remainingAttempts}`);
    await sleep(1100);
    step('B: wrong password emits NO green success chat', b.chats.length === chatMark && !b.chats.some(c => /Login successful/.test(c.text)), `newChats=${b.chats.length - chatMark}`);
    ch = await waitFor(() => frameAfter(b, idx, 'challenge'), 15000, 'rotated Challenge B');
    await sleep(1000);
    chatMark = b.chats.length;
    ev = await submitOn(b, ch, 1, opt.password);
    step('B: GUI AuthSubmit LOGIN correct => AuthResult OK (action=1, authMethod=1)', ev.kind === 'authResult' && ev.code === 0 && ev.action === 1 && ev.authMethod === 1, `kind=${ev.kind} code=${ev.code} action=${ev.action} authMethod=${ev.authMethod}`);
    await waitFor(() => b.chats.length >= chatMark + 1, 5000, 'login success chat');
    await sleep(1600);
    const loginChats = b.chats.slice(chatMark);
    step('B: exactly ONE green chat line after GUI LOGIN success', loginChats.length === 1 && /Login successful\. Welcome back!/.test(loginChats[0].text) && green(loginChats[0]) && /^\[UniLogin\]/.test(loginChats[0].text), `newChats=${loginChats.length} lines=${JSON.stringify(loginChats.map(c => c.text))}`);
    b.client.end('done'); b.closed = true; await sleep(1500);

    // ---------- Connection C: unsupported/REAUTH action 0 => ERR_UNSUPPORTED_ACTION(19), no green chat
    c = await connect(opt.user);
    ch = await waitFor(() => c.frames.find(f => f.kind === 'challenge'), 15000, 'Challenge C');
    idx = c.frames.length;
    c.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 1, '1.0.0') });
    await waitFor(() => frameAfter(c, idx, 'modeState'), 6000, 'ModeState GUI C');
    chatMark = c.chats.length;
    ev = await submitOn(c, ch, 0, opt.password);
    step('C: AuthSubmit action 0 (REAUTH/non-submit) => ERR_UNSUPPORTED_ACTION(19)', ev.kind === 'authResult' && ev.code === 19, `kind=${ev.kind} code=${ev.code}`);
    await sleep(1200);
    step('C: action 0 emits NO green success chat', c.chats.length === chatMark, `newChats=${c.chats.length - chatMark}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e)); step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const x of [a, b, c]) { try { if (x && !x.closed) x.client.end('cleanup'); } catch (_) {} }
    await sleep(500); clearTimeout(wd);
  }
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
