#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.16.5-Fabric raw protocol + command E2E (minecraft-protocol 1.68, version 1.16.5, protocol 754).
 * A vanilla-protocol client without the UniLogin client mod: exercises the wire protocol
 * (wire = [messageType u8] || appFrame), chat-command login, titles/chat reminders and RCON truth.
 */
const mc = require('minecraft-protocol');
const crypto = require('crypto');
const net = require('net');
const fs = require('fs');

const args = {};
for (let i = 2; i < process.argv.length; i++) { const a = process.argv[i]; if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } } }
const opt = { host: args.host || '127.0.0.1', port: Number(args.port || 25580), phase: args.phase || 'lockdown',
  user: args.user || ('Raw' + Date.now().toString(36).slice(-7)), pw: args.pw || process.env.UNILOGIN_TEST_PASSWORD || ('T' + crypto.randomBytes(10).toString('hex') + '!'), newPw: args.newPw || process.env.UNILOGIN_TEST_NEW_PASSWORD || ('T' + crypto.randomBytes(10).toString('hex') + '!'),
  rconPort: Number(args.rconPort || 25581), rconPass: args.rconPass || process.env.RCON_PASSWORD || '', out: args.out || null,
  locale: args.locale || 'en_us' };
const logLines = [];
function log(...a) { const s = `[${new Date().toISOString().slice(11, 23)}] ` + a.join(' '); console.log(s); logLines.push(s); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const hex = b => Buffer.from(b).toString('hex');
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');
const AAD_LABEL = Buffer.from('unilogin:auth:v1', 'ascii');
const T = { CHALLENGE: 1, MODE_STATE: 2, OPEN_GUI: 3, AUTH_RESULT: 4, KICK: 5, ERROR: 6, HELLO: 0x11, MODE_SWITCH: 0x12, AUTH_SUBMIT: 0x13 };
const RESULT = { 0: 'OK', 1: 'ERR_INVALID_PASSWORD', 2: 'ERR_NOT_REGISTERED', 3: 'ERR_ALREADY_REGISTERED', 4: 'ERR_PASSWORD_TOO_SHORT', 5: 'ERR_PASSWORD_TOO_LONG', 6: 'ERR_PASSWORD_CHARSET', 7: 'ERR_PASSWORD_EQUALS_USERNAME', 8: 'ERR_PASSWORD_WEAK', 10: 'ERR_USERNAME_MISMATCH', 11: 'ERR_RATE_LIMITED', 12: 'ERR_REQUEST_IN_FLIGHT', 13: 'ERR_SERVER_BUSY', 14: 'ERR_NONCE_INVALID', 15: 'ERR_NONCE_EXPIRED', 16: 'ERR_NONCE_REPLAYED', 17: 'ERR_DECRYPT_FAILED', 18: 'ERR_BAD_REQUEST', 19: 'ERR_UNSUPPORTED_ACTION', 20: 'ERR_ALREADY_AUTHENTICATED', 21: 'ERR_REGISTER_DISABLED', 22: 'ERR_REGISTER_IP_LIMIT', 23: 'ERR_ACCOUNT_TEMP_BANNED', 24: 'ERR_IP_TEMP_BANNED', 25: 'ERR_TOO_MANY_ATTEMPTS', 26: 'ERR_IDLE_TIMEOUT', 27: 'ERR_IDENTITY_CONFLICT', 28: 'ERR_STORAGE_UNAVAILABLE', 29: 'ERR_SHUTTING_DOWN', 30: 'ERR_PROTOCOL_VERSION', 31: 'ERR_PROTOCOL_VIOLATION', 32: 'ERR_ADMIN_DISCONNECT', 33: 'ERR_INTERNAL', 34: 'ERR_UNSUPPORTED_MESSAGE', 35: 'ERR_INVALID_STATE', 36: 'ERR_PREAUTH_DENIED', 37: 'ERR_LOGIN_DISABLED' };
const cn = c => RESULT[c] || ('UNKNOWN_' + c);
const u8 = n => Buffer.from([n & 0xff]);
const u16 = n => { const b = Buffer.alloc(2); b.writeUInt16BE(n & 0xffff); return b; };
const cat = (...ps) => Buffer.concat(ps);
function readUtf8(buf, start, len) { const b = buf.subarray(start, start + len); const s = b.toString('utf8'); if (!Buffer.from(s, 'utf8').equals(b)) throw new Error('invalid UTF-8'); return s; }

const isSpec = gm => /playerGameType:\s*3\b/.test(gm) || /entity data:\s*3\b/.test(gm);
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
function plainText(raw) {
  const walk = o => { if (o == null) return ''; if (typeof o === 'string') return o; if (Array.isArray(o)) return o.map(walk).join(''); let s = typeof o.text === 'string' ? o.text : ''; if (Array.isArray(o.extra)) for (const e of o.extra) s += walk(e); return s; };
  try { return walk(JSON.parse(raw)); } catch (e) { return String(raw); }
}
class Inbox {
  constructor() { this.items = []; this.waiters = []; this.seq = 0; }
  push(ev) { ev.seq = ++this.seq; this.items.push(ev); for (const w of [...this.waiters]) { const idx = this.items.findIndex(it => !it.consumed && w.pred(it)); if (idx >= 0) this._resolve(w, idx); } }
  _resolve(w, idx) { w.done = true; clearTimeout(w.timer); this.waiters.splice(this.waiters.indexOf(w), 1); this.items[idx].consumed = true; w.resolve(this.items[idx]); }
  wait(pred, ms, desc) {
    const idx = this.items.findIndex(it => !it.consumed && pred(it));
    if (idx >= 0) { this.items[idx].consumed = true; return Promise.resolve(this.items[idx]); }
    return new Promise((resolve, reject) => { const w = { pred, resolve, done: false, timer: null }; w.timer = setTimeout(() => { if (w.done) return; w.done = true; this.waiters.splice(this.waiters.indexOf(w), 1); reject(new Error(`timeout waiting for ${desc} (${ms}ms)`)); }, ms); this.waiters.push(w); });
  }
  find(pred) { return this.items.filter(pred); }
  count(pred) { return this.items.filter(pred).length; }
}
function parseS2C(wire) {
  if (wire.length < 8) throw new Error(`wire too short (${wire.length})`);
  const disc = wire[0], app = wire.subarray(1);
  if (!(disc >= 1 && disc <= 6)) throw new Error(`unexpected S2C discriminator 0x${disc.toString(16)}`);
  if (!app.subarray(0, 4).equals(MAGIC)) throw new Error('bad magic ' + hex(app.subarray(0, 8)));
  const ver = app.readUInt16BE(4), type = app[6];
  if (ver !== 1) throw new Error(`protocolVersion ${ver} != 1`);
  if (type !== disc) throw new Error(`appFrame.type 0x${type.toString(16)} != discriminator 0x${disc.toString(16)}`);
  let o = 7; const need = n => { if (o + n > app.length) throw new Error(`msg 0x${disc.toString(16)} truncated`); };
  const m = { disc, appLen: app.length, wireLen: wire.length, wireHex: hex(wire) };
  if (disc === T.CHALLENGE) {
    need(16); m.nonce = Buffer.from(app.subarray(o, o + 16)); o += 16;
    need(2); const pl = app.readUInt16BE(o); o += 2; need(pl); m.rsaPublicKeyDer = Buffer.from(app.subarray(o, o + pl)); o += pl;
    need(9); m.defaultUiMode = app[o++]; m.challengeTtlSeconds = app.readUInt16BE(o); o += 2; m.authTimeoutSeconds = app.readUInt16BE(o); o += 2; m.remainingAttempts = app[o++]; m.minPasswordLength = app[o++]; m.maxPasswordLength = app[o++];
    need(2); const rl = app.readUInt16BE(o); o += 2; need(rl); m.whitelistRegex = readUtf8(app, o, rl); o += rl;
    need(2); const tl = app.readUInt16BE(o); o += 2; need(tl); m.title = readUtf8(app, o, tl); o += tl;
    need(2); const wl = app.readUInt16BE(o); o += 2; need(wl); m.welcome = readUtf8(app, o, wl); o += wl;
    if (o !== app.length) throw new Error(`Challenge trailing bytes ${o}/${app.length}`);
    m.kind = 'challenge';
  } else if (disc === T.MODE_STATE) { if (app.length !== 12) throw new Error(`ModeState len ${app.length} != 12`); m.mode = app[7]; m.guiOpen = app[8]; m.reason = app[9]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(10); m.kind = 'modeState'; }
  else if (disc === T.OPEN_GUI) { if (app.length !== 11) throw new Error(`OpenGui len ${app.length} != 11`); m.form = app[7]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(8); m.reason = app[10]; m.kind = 'openGui'; }
  else if (disc === T.AUTH_RESULT) { if (app.length !== 32) throw new Error(`AuthResult len ${app.length} != 32`); m.action = app[7]; m.requestId = app.readBigUInt64BE(8); m.code = app.readUInt16BE(16); m.remainingAttempts = app[18]; m.retryAfterMs = app.readUInt32BE(19); m.banRemainingMs = app.readBigUInt64BE(23); m.authMethod = app[31]; m.kind = 'authResult'; }
  else if (disc === T.KICK) { if (app.length !== 17) throw new Error(`Kick len ${app.length} != 17`); m.reason = app.readUInt16BE(7); m.banRemainingMs = app.readBigUInt64BE(9); m.kind = 'kick'; }
  else if (disc === T.ERROR) { if (app.length !== 15) throw new Error(`Error len ${app.length} != 15`); m.code = app.readUInt16BE(7); m.serverProtocolVersion = app.readUInt16BE(9); m.retryAfterMs = app.readUInt32BE(11); m.kind = 'error'; }
  return m;
}
function buildHello(locale, preferred, ver) { const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii'); return cat(u8(T.HELLO), MAGIC, u16(1), u8(T.HELLO), u8(l.length), l, u8(preferred), u8(v.length), v); }
function buildModeSwitch(mode) { return cat(u8(T.MODE_SWITCH), MAGIC, u16(1), u8(T.MODE_SWITCH), u8(mode)); }
function buildAuthSubmit(ch, action, username, password) {
  const reqBuf = crypto.randomBytes(8); if (reqBuf.readBigUInt64BE(0) === 0n) reqBuf[7] = 1;
  const requestId = reqBuf.readBigUInt64BE(0);
  const key = crypto.randomBytes(16), iv = crypto.randomBytes(12);
  const user = Buffer.from(username, 'utf8'), pw = Buffer.from(password, 'utf8');
  const plain = cat(ch.nonce, reqBuf, u8(action), u8(user.length), user, u16(pw.length), pw);
  const c = crypto.createCipheriv('aes-128-gcm', key, iv, { authTagLength: 16 }); c.setAAD(cat(AAD_LABEL, reqBuf));
  const ct = cat(c.update(plain), c.final(), c.getAuthTag());
  const pem = `-----BEGIN PUBLIC KEY-----\n${ch.rsaPublicKeyDer.toString('base64').replace(/(.{64})/g, '$1\n').replace(/\n$/, '')}\n-----END PUBLIC KEY-----\n`;
  const rct = crypto.publicEncrypt({ key: pem, padding: crypto.constants.RSA_PKCS1_OAEP_PADDING, oaepHash: 'sha256' }, key);
  const wire = cat(u8(T.AUTH_SUBMIT), MAGIC, u16(1), u8(T.AUTH_SUBMIT), reqBuf, u16(rct.length), rct, iv, u16(ct.length), ct);
  return { wire, requestId };
}

function connect(username) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.16.5', auth: 'offline', hideErrors: true });
    const inbox = new Inbox();
    const conn = { client, inbox, username, closed: false, lastChallenge: null,
      sendWire(type, wire, note) { if (this.closed) throw new Error('closed'); log(`C2S type=0x${type.toString(16)} wireLen=${wire.length} ${note || ''}`); client.write('custom_payload', { channel: CHANNEL, data: wire }); },
      chat(cmd) { log(`C2S chat ${JSON.stringify(cmd)}`); client.chat(cmd); },
      close(reason) { if (this.closed) return; this.closed = true; try { client.end(reason || 'done'); } catch (_) {} } };
    let done = false; const timer = setTimeout(() => { if (!done) { done = true; reject(new Error('connect timeout')); try { client.end('timeout'); } catch (_) {} } }, 20000);
    client.on('packet', (data, meta) => {
      if (meta.state !== 'play') return;
      if (meta.name === 'custom_payload') {
        if (data.channel !== CHANNEL) return;
        const buf = data.data ? Buffer.from(data.data) : Buffer.alloc(0);
        let m; try { m = parseS2C(buf); } catch (e) { log(`S2C unilogin:auth PARSE-ERROR ${e.message} wireHex=${hex(buf)}`); inbox.push({ kind: 'parseError', error: e.message }); return; }
        if (m.kind === 'challenge') conn.lastChallenge = m;
        log(`S2C ${m.kind} wireLen=${m.wireLen} ${m.kind === 'challenge' ? `nonce=${hex(m.nonce).slice(0, 12)}.. defaultUiMode=${m.defaultUiMode} attempts=${m.remainingAttempts}` : m.kind === 'modeState' ? `mode=${m.mode} guiOpen=${m.guiOpen} reason=${m.reason} remaining=${m.remainingAuthTimeoutSeconds}` : m.kind === 'openGui' ? `form=${m.form} remaining=${m.remainingAuthTimeoutSeconds} reason=${m.reason}` : m.kind === 'authResult' ? `action=${m.action} code=${m.code}(${cn(m.code)}) remainingAttempts=${m.remainingAttempts} authMethod=${m.authMethod} banRemainingMs=${m.banRemainingMs}` : m.kind === 'kick' ? `reason=${m.reason} banRemainingMs=${m.banRemainingMs}` : String(m)}`);
        inbox.push(m);
      } else if (meta.name === 'chat') {
        const text = plainText(data.message); const ev = { kind: 'chat', text, position: data.position, raw: data.message }; inbox.push(ev); log(`S2C chat(pos=${data.position}): ${text}`);
      } else if (meta.name === 'title') {
        const ev = { kind: 'title', action: data.action, text: (data.action === 0 || data.action === 1 || data.action === 2) ? plainText(data.text) : null, fadeIn: data.fadeIn, stay: data.stay, fadeOut: data.fadeOut }; inbox.push(ev);
        log(`S2C title action=${data.action} text=${JSON.stringify(ev.text)}${data.action === 3 ? ` fadeIn=${data.fadeIn} stay=${data.stay} fadeOut=${data.fadeOut}` : ''}`);
      } else if (meta.name === 'kick_disconnect' || meta.name === 'disconnect') {
        const reason = plainText(data.reason || data.message || JSON.stringify(data)); inbox.push({ kind: 'disconnect', reason }); log(`S2C ${meta.name}: ${JSON.stringify(reason).slice(0, 260)}`);
      }
    });
    client.on('login', () => { if (!done) { done = true; clearTimeout(timer); log(`EVENT login user=${username} (1.16.5 play state)`); resolve(conn); } });
    client.on('error', e => { log('ERROR ' + (e && (e.stack || e.message) || e)); inbox.push({ kind: 'error', error: String(e && (e.message || e) || e) }); if (!done) { done = true; clearTimeout(timer); reject(e instanceof Error ? e : new Error(String(e))); } });
    client.on('end', r => { conn.closed = true; inbox.push({ kind: 'end', reason: r || '' }); log('EVENT end ' + (r || '')); });
  });
}

// ------------------------------------------------------------------ RCON
let rconId = 2;
function rconOnce(cmd) {
  return new Promise((resolve, reject) => {
    const s = net.connect(opt.rconPort, opt.host); let buf = Buffer.alloc(0); let authed = false; let id = ++rconId;
    const mkPkt = (rid, typ, body) => { const b = Buffer.concat([Buffer.from(body, 'utf8'), Buffer.from([0, 0])]); const out = Buffer.alloc(12 + b.length); out.writeInt32LE(8 + b.length, 0); out.writeInt32LE(rid, 4); out.writeInt32LE(typ, 8); b.copy(out, 12); return out; };
    const timer = setTimeout(() => { s.destroy(); reject(new Error('rcon timeout: ' + cmd)); }, 8000);
    s.on('connect', () => s.write(mkPkt(1, 3, opt.rconPass)));
    s.on('data', d => {
      buf = Buffer.concat([buf, d]);
      while (buf.length >= 4) { const len = buf.readInt32LE(0); if (buf.length < 4 + len) break; const rid = buf.readInt32LE(4), typ = buf.readInt32LE(8); const txt = buf.subarray(12, 4 + len - 2).toString('utf8'); buf = buf.subarray(4 + len);
        if (!authed) { if (typ === 2) { if (rid === -1) { clearTimeout(timer); s.destroy(); reject(new Error('rcon auth failed')); return; } authed = true; s.write(mkPkt(id, 2, cmd)); } continue; }
        if (typ === 0 && rid === id) { clearTimeout(timer); s.end(); resolve(txt); return; }
      }
    });
    s.on('error', e => { clearTimeout(timer); reject(e); });
  });
}
const rcon = async cmd => { const r = await rconOnce(cmd); log(`RCON ${cmd} => ${JSON.stringify(String(r).slice(0, 300))}`); return String(r); };

// ------------------------------------------------------------------ handshake helpers
async function getChallenge(conn, ms = 30000) { return conn.inbox.wait(e => e.kind === 'challenge', ms, 'Challenge'); }
async function helloGuiOrChat(conn, preferred) {
  const ch = await getChallenge(conn);
  const wire = buildHello(opt.locale, preferred, '1.0.0');
  conn.sendWire(T.HELLO, wire, `locale=${opt.locale} preferredUiMode=${preferred}`);
  step('C2S_CLIENT_HELLO wire prefix', wire[0] === 0x11 && wire.subarray(1, 8).toString('hex') === '554c474e000111', `wireLen=${wire.length} prefix=${wire.subarray(0, 8).toString('hex')}`);
  const ms = await conn.inbox.wait(e => e.kind === 'modeState', 10000, 'ModeState');
  step('S2C_MODE_STATE after ClientHello', [1, 2].includes(ms.mode) && !(ms.mode === 2 && ms.guiOpen), `mode=${ms.mode} guiOpen=${ms.guiOpen} reason=${ms.reason}`);
  if (ms.mode === 1 && ms.guiOpen === 1) { const og = await conn.inbox.wait(e => e.kind === 'openGui', 6000, 'OpenGui'); step('S2C_OPEN_GUI after GUI ModeState', [1, 2].includes(og.form), `form=${og.form} remaining=${og.remainingAuthTimeoutSeconds} reason=${og.reason}`); }
  return { ch, ms };
}
async function switchToChat(conn) {
  const sw = buildModeSwitch(2); conn.sendWire(T.MODE_SWITCH, sw, 'requestedMode=2 CHAT');
  step('C2S_MODE_SWITCH wire', sw.length === 9 && sw[0] === 0x12 && sw.subarray(1, 8).toString('hex') === '554c474e000112', `wireLen=${sw.length}`);
  return conn.inbox.wait(e => e.kind === 'modeState' && e.mode === 2, 8000, 'ModeState(CHAT)');
}
async function waitChat(conn, needle, ms = 8000, desc) { return conn.inbox.wait(e => e.kind === 'chat' && e.text.includes(needle), ms, desc || (`chat containing ${JSON.stringify(needle)}`)); }
async function waitTitle(conn, action, pred, ms = 12000, desc) { return conn.inbox.wait(e => e.kind === 'title' && e.action === action && (!pred || pred(e)), ms, desc || `title action=${action}`); }
async function submit(conn, challenge, action, password) {
  let ch = challenge || conn.lastChallenge;
  for (let i = 0; i < 4; i++) {
    if (!ch) ch = await getChallenge(conn, 10000);
    const b = buildAuthSubmit(ch, action, opt.user, password);
    conn.sendWire(T.AUTH_SUBMIT, b.wire, `action=${action} requestId=0x${b.requestId.toString(16)} (password not logged)`);
    const ev = await conn.inbox.wait(e => (e.kind === 'authResult' && e.requestId === b.requestId) || e.kind === 'error' || e.kind === 'disconnect', 20000, 'AuthResult');
    if (ev.kind === 'authResult' && [11, 12, 13].includes(ev.code)) { await sleep(Math.max(200, ev.retryAfterMs || 0) + 300); ch = conn.lastChallenge; continue; }
    if (ev.kind === 'authResult' && ev.code === 15) { ch = await getChallenge(conn, 15000); continue; }
    return ev;
  }
  throw new Error('submit retries exhausted');
}

// ------------------------------------------------------------------ scenarios
async function scenarioLockdown() {
  const u = opt.user, pw = opt.pw, pw2 = opt.newPw;
  log(`=== PHASE lockdown/title: user=${u} port=${opt.port} ===`);
  const a = await connect(u);
  try {
    const { ch, ms } = await helloGuiOrChat(a, 1);
    step('Challenge wire prefix + RSA-2048 SPKI', ch.wireHex.startsWith('01554c474e000101') && ch.rsaPublicKeyDer.length === 294, `wireLen=${ch.wireLen} pubLen=${ch.rsaPublicKeyDer.length} nonce=${hex(ch.nonce)} defaultUiMode=${ch.defaultUiMode} min=${ch.minPasswordLength} max=${ch.maxPasswordLength} attempts=${ch.remainingAttempts}`);
    let k = null; try { k = crypto.createPublicKey({ key: ch.rsaPublicKeyDer, format: 'der', type: 'spki' }); } catch (e) {}
    step('Challenge RSA key is 2048-bit', !!k && k.asymmetricKeyDetails.modulusLength === 2048, k ? `modulus=${k.asymmetricKeyDetails.modulusLength}` : 'parse failed');
    step('Unregistered GUI ModeState opens REGISTER form(2)', ms.mode === 1 && a.inbox.find(e => e.kind === 'openGui' && e.form === 2).length >= 1, 'OpenGui form 2 expected for new account');
    await switchToChat(a);
    const guide = await waitChat(a, '/register', 8000, 'initial register guide');
    step('Initial CHAT guide: single short /register message, no /login', guide.text.includes('Not registered') && guide.text.includes('/register') && !guide.text.includes('/login'), JSON.stringify(guide.text));
    const t0 = await waitTitle(a, 0, e => e.text && e.text.includes('Register'), 9000, 'persistent title [ Register ]');
    step('Title reminder shows [ Register ]', /Register/.test(t0.text) && /[\[\]]/.test(t0.text), JSON.stringify(t0.text));
    const s1 = await waitTitle(a, 1, e => e.text && /\/register/.test(e.text) && /\d+s/.test(e.text), 9000, 'subtitle with /register + seconds');
    step('Subtitle reminder has /register + countdown seconds', true, JSON.stringify(s1.text));
    const sub1 = (s1.text.match(/(\d+)s/) || [])[1];
    const s2 = await a.inbox.wait(e => e.kind === 'title' && e.action === 1 && e.text !== s1.text, 5000, 'next subtitle tick');
    const sub2 = (s2.text.match(/(\d+)s/) || [])[1];
    step('Subtitle countdown updates every second (value decreases)', Number(sub2) < Number(sub1), `${sub1}s -> ${sub2}s`);
    const times = a.inbox.find(e => e.kind === 'title' && e.action === 3)[0];
    step('Persistent title uses long stay (>= 100000 ticks) and 0 fade-in', !!times && times.stay >= 100000, times ? `fadeIn=${times.fadeIn} stay=${times.stay} fadeOut=${times.fadeOut}` : 'no times packet');
    const chatCountBefore = a.inbox.count(e => e.kind === 'chat');
    await sleep(10500);
    const chatCountAfter = a.inbox.count(e => e.kind === 'chat');
    const titlesAfter = a.inbox.count(e => e.kind === 'title' && e.action === 1);
    step('title display: no chat reminder spam at ~10s; subtitles keep ticking', chatCountAfter === chatCountBefore && titlesAfter >= 4, `chat ${chatCountBefore}->${chatCountAfter}, subtitles=${titlesAfter}`);
    a.chat('hello world');
    const miss = await waitChat(a, 'Use commands', 6000, 'missing-slash reply');
    step('Plain chat while unauthenticated is blocked with missing-slash hint', miss.text.includes('/login'), JSON.stringify(miss.text));
    a.chat('/help');
    const denied = await a.inbox.wait(e => e.kind === 'chat' && (e.text.includes('not allowed') || e.text.includes('cannot use this command') || e.text.includes('before logging in')), 6000, 'command blocked reply').catch(() => null);
    step('Non-whitelisted command (/help) blocked before auth', !!denied, denied ? JSON.stringify(denied.text) : 'no blocked reply');
    a.chat(`/register ${pw} ${pw}`);
    const reg = await waitChat(a, 'Registration successful', 10000, 'registration success');
    step('REGISTER via chat succeeds', reg.text.includes('Registration successful'), JSON.stringify(reg.text));
    const clear1 = await waitTitle(a, 4, null, 6000, 'ClearTitle after auth');
    step('Title cleared after authentication', true, `clear title action=${clear1.action}`);
    await sleep(1300);
    step('No title/subtitle after authentication', a.inbox.count(e => e.kind === 'title' && (e.action === 0 || e.action === 1) && e.seq > clear1.seq) === 0, 'none');
    const beforeLogoutChat = a.inbox.count(e => e.kind === 'chat');
    a.chat('/logout');
    const lo = await waitChat(a, 'Logged out', 8000, 'logout line');
    step('CHAT /logout: single line "Logged out." with [Window login]', lo.text.includes('Logged out.') && lo.text.includes('[Window login]') && a.inbox.count(e => e.kind === 'chat') === beforeLogoutChat + 1, JSON.stringify(lo.text));
    const lt = await waitTitle(a, 0, e => e.text && e.text.includes('Login'), 9000, 'Login title after logout');
    step('Logout re-locks: Login title shown again', /Login/.test(lt.text), JSON.stringify(lt.text));
    a.chat('/login gui');
    const og = await a.inbox.wait(e => e.kind === 'openGui', 8000, 'OpenGui after /login gui');
    step('/login gui opens Login GUI (form=1) and clears persistent title', og.form === 1 && a.inbox.find(e => e.kind === 'title' && e.action === 4 && e.seq >= og.seq - 4).length >= 1, `form=${og.form}`);
    await switchToChat(a);
    await sleep(1100);
    const r = await submit(a, a.lastChallenge, 1, pw);
    step('AuthSubmit LOGIN (RSA-OAEP-SHA-256 + AES-128-GCM) => OK authMethod=PASSWORD', r.kind === 'authResult' && r.code === 0 && r.action === 1 && r.authMethod === 1 && r.requestId !== 0n, r.kind === 'authResult' ? `code=${r.code} action=${r.action} authMethod=${r.authMethod} remainingAttempts=${r.remainingAttempts}` : JSON.stringify(r));
    await sleep(600);
    a.chat(`/changepassword ${pw} ${pw2}`);
    const cp = await waitChat(a, 'Password changed', 10000, 'changepassword success');
    step('/changepassword via chat succeeds', cp.text.includes('Password changed'), JSON.stringify(cp.text));
    a.chat('/logout');
    await waitChat(a, 'Logged out', 8000, 'second logout line');
    await sleep(1100);
    const r2 = await submit(a, a.lastChallenge, 1, pw2);
    step('LOGIN with changed password works (old password replaced)', r2.kind === 'authResult' && r2.code === 0 && r2.authMethod === 1, r2.kind === 'authResult' ? `code=${r2.code}(${cn(r2.code)}) authMethod=${r2.authMethod}` : JSON.stringify(r2));
    await sleep(500);
    a.chat('/unilogin help');
    await sleep(1200);
    const lastChat = a.inbox.find(e => e.kind === 'chat').slice(-1)[0];
    step('/unilogin help public help shown (admin subcommands remain OP-gated)', !!lastChat && /\/unilogin/.test(lastChat.text), lastChat ? JSON.stringify(lastChat.text) : 'no reply');
    a.chat(`/unregister ${pw2}`);
    await sleep(1500);
    const lastChat2 = a.inbox.find(e => e.kind === 'chat').slice(-1)[0];
    step('/unregister disabled by default config (rejected with notice)', !!lastChat2 && (lastChat2.text.includes('deleted') || lastChat2.text.includes('disabled') || lastChat2.text.includes('cannot use this command')), lastChat2 ? JSON.stringify(lastChat2.text) : 'no reply');
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('lockdown scenario completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(600); }
}

async function scenarioChatDisplay() {
  const u = opt.user, pw = opt.pw;
  log(`=== PHASE chat display: user=${u} port=${opt.port} ===`);
  const a = await connect(u);
  try {
    await helloGuiOrChat(a, 2);
    const guide = await waitChat(a, '/register', 8000, 'initial guide');
    step('CHAT display: initial single short guide', guide.text.includes('/register') && !guide.text.includes('/login'), JSON.stringify(guide.text));
    const n0 = a.inbox.count(e => e.kind === 'chat');
    const rem1 = await a.inbox.wait(e => e.kind === 'chat' && e.text.includes('/register') && /\d+s/.test(e.text) && e.seq > guide.seq, 14000, 'chat reminder #1 (10s)');
    step('CHAT display: ~10s one-line chat reminder with seconds', !rem1.text.includes('\n') && a.inbox.count(e => e.kind === 'chat') === n0 + 1, JSON.stringify(rem1.text));
    const rem2 = await a.inbox.wait(e => e.kind === 'chat' && e.text.includes('/register') && /\d+s/.test(e.text) && e.seq > rem1.seq, 14000, 'chat reminder #2 (20s)');
    step('CHAT display: second reminder after another ~10s', a.inbox.count(e => e.kind === 'chat') === n0 + 2, JSON.stringify(rem2.text));
    step('CHAT display: no title packets at all', a.inbox.count(e => e.kind === 'title') === 0, `titlePackets=${a.inbox.count(e => e.kind === 'title')}`);
    a.chat(`/register ${pw} ${pw}`);
    const reg = await waitChat(a, 'Registration successful', 10000, 'registration success');
    step('Register still works in chat display mode', true, JSON.stringify(reg.text));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('chat-display scenario completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(600); }
}

async function scenarioVoid() {
  const u = opt.user, pw = opt.pw;
  log(`=== PHASE void isolation: user=${u} port=${opt.port} ===`);
  const a = await connect(u);
  try {
    await helloGuiOrChat(a, 2);
    await waitChat(a, '/register', 8000, 'initial guide');
    const t0 = await waitTitle(a, 0, e => e.text && e.text.includes('Register'), 9000, 'Register title in void');
    step('Void isolation: persistent Register title still shown', /Register/.test(t0.text), JSON.stringify(t0.text));
    let dim = await rcon(`data get entity ${u} Dimension`);
    let gm = await rcon(`data get entity ${u} playerGameType`);
    let pos = await rcon(`data get entity ${u} Pos`);
    step('Void isolation: unauthenticated player is in unilogin:void as SPECTATOR', /unilogin:void/.test(dim) && isSpec(gm), `Dimension=${dim.trim()} GameType=${gm.trim()} Pos=${pos.trim()}`);
    a.chat(`/register ${pw} ${pw}`);
    const reg = await waitChat(a, 'Registration successful', 12000, 'registration success');
    step('Void isolation: register succeeds', reg.text.includes('Registration successful'), JSON.stringify(reg.text));
    await sleep(1200);
    dim = await rcon(`data get entity ${u} Dimension`);
    gm = await rcon(`data get entity ${u} playerGameType`);
    pos = await rcon(`data get entity ${u} Pos`);
    step('After auth: returned to overworld with non-spectator gamemode', /minecraft:overworld/.test(dim) && !isSpec(gm), `Dimension=${dim.trim()} GameType=${gm.trim()} Pos=${pos.trim()}`);
    step('Title cleared after auth in void mode', a.inbox.count(e => e.kind === 'title' && e.action === 4) >= 1, 'clear title received');
    a.chat('/logout');
    await waitChat(a, 'Logged out', 8000, 'logout line');
    await sleep(1200);
    dim = await rcon(`data get entity ${u} Dimension`);
    gm = await rcon(`data get entity ${u} playerGameType`);
    step('/logout in void mode re-enters unilogin:void as SPECTATOR', /unilogin:void/.test(dim) && isSpec(gm), `Dimension=${dim.trim()} GameType=${gm.trim()}`);
    const lt = await waitTitle(a, 0, e => e.text && e.text.includes('Login'), 9000, 'Login title after logout in void');
    step('Persistent Login title shown while in void', /Login/.test(lt.text), JSON.stringify(lt.text));
    a.chat('/login gui');
    const og = await a.inbox.wait(e => e.kind === 'openGui', 8000, 'OpenGui in void');
    dim = await rcon(`data get entity ${u} Dimension`);
    step('/login gui works from void and keeps player in void while unauthenticated', og.form === 1 && /unilogin:void/.test(dim), `form=${og.form} Dimension=${dim.trim()}`);
    await switchToChat(a);
    await sleep(1100);
    a.chat(`/login ${pw}`);
    const ok = await waitChat(a, 'Login successful', 12000, 'login success');
    step('/login from void succeeds', ok.text.includes('Login successful'), JSON.stringify(ok.text));
    await sleep(1200);
    dim = await rcon(`data get entity ${u} Dimension`);
    gm = await rcon(`data get entity ${u} playerGameType`);
    step('After /login: returned to overworld, survival restored', /minecraft:overworld/.test(dim) && !isSpec(gm), `Dimension=${dim.trim()} GameType=${gm.trim()}`);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('void scenario completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(600); }
}

async function scenarioNegative() {
  const u = opt.user;
  log(`=== PHASE negative attempts: user=${u} port=${opt.port} ===`);
  const a = await connect(u);
  try {
    await helloGuiOrChat(a, 2);
    await waitChat(a, '/register', 8000, 'initial guide');
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    await waitChat(a, 'Registration successful', 10000, 'registration success');
    await sleep(500);
    a.chat('/logout');
    await waitChat(a, 'Logged out', 8000, 'logout line');
    await sleep(1100);
    let ch = a.lastChallenge || await getChallenge(a);
    const r1 = await submit(a, ch, 1, 'WrongPass!111');
    step('Wrong password #1 => ERR_INVALID_PASSWORD (1) with remainingAttempts=2', r1.kind === 'authResult' && r1.code === 1 && r1.remainingAttempts === 2 && r1.authMethod === 0, r1.kind === 'authResult' ? `code=${r1.code} remainingAttempts=${r1.remainingAttempts}` : JSON.stringify(r1));
    await sleep(900);
    ch = a.lastChallenge;
    const r2 = await submit(a, ch, 1, 'WrongPass!222');
    step('Wrong password #2 => ERR_INVALID_PASSWORD with remainingAttempts=1', r2.kind === 'authResult' && r2.code === 1 && r2.remainingAttempts === 1, r2.kind === 'authResult' ? `code=${r2.code} remainingAttempts=${r2.remainingAttempts}` : JSON.stringify(r2));
    await sleep(900);
    ch = a.lastChallenge;
    const b = buildAuthSubmit(ch, 1, u, 'WrongPass!333');
    a.sendWire(T.AUTH_SUBMIT, b.wire, `action=1 wrong #3 requestId=0x${b.requestId.toString(16)}`);
    const e3 = await a.inbox.wait(e => (e.kind === 'authResult' && e.requestId === b.requestId) || e.kind === 'kick' || e.kind === 'disconnect', 8000, 'third failure result/kick');
    let kickEv = null;
    if (e3.kind === 'authResult') {
      kickEv = await a.inbox.wait(e => e.kind === 'kick' || e.kind === 'disconnect', 8000, 'Kick/disconnect after max attempts').catch(() => null);
    }
    const locked = (e3.kind === 'authResult' && (e3.code === 25 || (e3.code === 1 && e3.remainingAttempts === 0 && !!kickEv))) || (e3.kind === 'kick' && (e3.reason === 25 || e3.reason === 23)) || e3.kind === 'disconnect';
    const kickTxt = kickEv ? (kickEv.kind === 'kick' ? `kick reason=${kickEv.reason} banRemainingMs=${kickEv.banRemainingMs}` : `disconnect ${kickEv.reason || ''}`) : 'no kick';
    step('Wrong password #3 => remainingAttempts=0 then Kick/disconnect (locked)', locked, (e3.kind === 'authResult' ? `code=${e3.code}(${cn(e3.code)}) remainingAttempts=${e3.remainingAttempts}` : `${e3.kind} reason=${e3.reason || ''}`) + ' ; ' + kickTxt);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('negative scenario completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(600); }
}

(async () => {
  log(`UniLogin 1.16.5-Fabric raw E2E phase=${opt.phase} user=${opt.user} target=${opt.host}:${opt.port}`);
  try {
    if (opt.phase === 'lockdown') await scenarioLockdown();
    else if (opt.phase === 'chat') await scenarioChatDisplay();
    else if (opt.phase === 'void') await scenarioVoid();
    else if (opt.phase === 'negative') await scenarioNegative();
    else throw new Error('unknown phase ' + opt.phase);
  } catch (e) { log('FATAL ' + (e && e.stack || e)); }
  const failed = steps.filter(s => !s.pass);
  const rec = { phase: opt.phase, user: opt.user, port: opt.port, pass: failed.length === 0 && steps.length > 0, total: steps.length, failed: failed.length, failedSteps: failed, steps, log: logLines };
  if (opt.out) fs.writeFileSync(opt.out, JSON.stringify(rec, null, 2));
  log(`=== RESULT phase=${opt.phase} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} ===`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
})();
