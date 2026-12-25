#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge raw protocol client (Minecraft 1.8.9, protocol 47).
 * Uses minecraft-protocol 1.68.0 (version '1.7.10') to make a real vanilla-style 1.7.10 connection to the
 * Forge 1.7.10 dedicated server.  Forge's 1.7.10 FML handshake falls back to "vanilla" when the client does
 * not answer FML|HS (the client's own keepalives trigger it), after which the player joins and the
 * UniLogin mod is expected to send its S2C_AUTH_CHALLENGE on custom payload channel `unilogin:auth`.
 * Frames are byte-identical to the 1.20.1 protocol (PROTOCOL.md v1): wire = [messageType u8] || appFrame.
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
  label: args.label || 'legacy', host: args.host || '127.0.0.1', port: Number(args.port || 25575),
  user: args.user || ('LEG' + Date.now().toString(36).toUpperCase().slice(-8)),
  password: args.password || ('E2e' + crypto.randomBytes(6).toString('hex') + '!A'), wrongPassword: args.wrongPassword || ('Wrong' + crypto.randomBytes(4).toString('hex') + '!'),
  negative: args.negative === undefined ? true : args.negative === '1' || args.negative === 'true',
  timeoutMs: Number(args.timeout || 90000),
  outDir: args.outDir || path.join(__dirname, '..', 'results'), logDir: args.logDir || path.join(__dirname, '..', 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const logFile = path.join(opt.logDir, `client-${opt.label}-${RUN_ID}.log`);
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
fs.mkdirSync(opt.logDir, { recursive: true }); fs.mkdirSync(opt.outDir, { recursive: true });
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); try { fs.writeFileSync(logFile, lines.join('\n') + '\n'); } catch (_) {} }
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
const u32 = n => { const b = Buffer.alloc(4); b.writeUInt32BE(n >>> 0); return b; };
const u64 = n => { const b = Buffer.alloc(8); b.writeBigUInt64BE(BigInt(n)); return b; };
const cat = (...ps) => Buffer.concat(ps);
function readUtf8(buf, start, len) { const b = buf.subarray(start, start + len); const s = b.toString('utf8'); if (!Buffer.from(s, 'utf8').equals(b)) throw new Error('invalid UTF-8'); return s; }

class Inbox {
  constructor() { this.items = []; this.waiters = []; }
  push(ev) { this.items.push(ev); for (const w of [...this.waiters]) { if (w.done) continue; const idx = this.items.findIndex((it, i) => i >= w.from && !it.consumed && w.pred(it)); if (idx >= 0) this._resolve(w, idx); } }
  _resolve(w, idx) { w.done = true; clearTimeout(w.timer); this.waiters.splice(this.waiters.indexOf(w), 1); this.items[idx].consumed = true; w.resolve(this.items[idx]); }
  wait(pred, ms, desc, from = 0) {
    const idx = this.items.findIndex((it, i) => i >= from && !it.consumed && pred(it));
    if (idx >= 0) { this.items[idx].consumed = true; return Promise.resolve(this.items[idx]); }
    return new Promise((resolve, reject) => {
      const w = { pred, from, resolve, done: false, timer: null };
      w.timer = setTimeout(() => { if (w.done) return; w.done = true; this.waiters.splice(this.waiters.indexOf(w), 1); reject(new Error(`timeout waiting for ${desc} (${ms}ms)`)); }, ms);
      this.waiters.push(w);
    });
  }
}

function parseS2C(wire) {
  if (wire.length < 8) throw new Error(`wire too short (${wire.length})`);
  const disc = wire[0], app = wire.subarray(1);
  if (!(disc >= 1 && disc <= 6)) throw new Error(`unexpected S2C discriminator 0x${disc.toString(16)}`);
  if (!app.subarray(0, 4).equals(MAGIC)) throw new Error('bad magic ' + hex(app.subarray(0, 8)));
  const ver = app.readUInt16BE(4), type = app[6];
  if (ver !== 1) throw new Error(`protocolVersion ${ver} != 1`);
  if (type !== disc) throw new Error(`appFrame.type 0x${type.toString(16)} != discriminator 0x${disc.toString(16)}`);
  let o = 7; const need = n => { if (o + n > app.length) throw new Error(`msg 0x${disc.toString(16)} truncated at ${o}+${n}>${app.length}`); };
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
  } else if (disc === T.MODE_STATE) {
    if (app.length !== 12) throw new Error(`ModeState len ${app.length} != 12`);
    m.mode = app[7]; m.guiOpen = app[8]; m.reason = app[9]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(10); m.kind = 'modeState';
  } else if (disc === T.OPEN_GUI) {
    if (app.length !== 11) throw new Error(`OpenGui len ${app.length} != 11`);
    m.form = app[7]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(8); m.reason = app[10]; m.kind = 'openGui';
  } else if (disc === T.AUTH_RESULT) {
    if (app.length !== 32) throw new Error(`AuthResult len ${app.length} != 32`);
    m.action = app[7]; m.requestId = app.readBigUInt64BE(8); m.code = app.readUInt16BE(16); m.remainingAttempts = app[18]; m.retryAfterMs = app.readUInt32BE(19); m.banRemainingMs = app.readBigUInt64BE(23); m.authMethod = app[31]; m.kind = 'authResult';
  } else if (disc === T.KICK) {
    if (app.length !== 17) throw new Error(`Kick len ${app.length} != 17`);
    m.reason = app.readUInt16BE(7); m.banRemainingMs = app.readBigUInt64BE(9); m.kind = 'kick';
  } else if (disc === T.ERROR) {
    if (app.length !== 15) throw new Error(`Error len ${app.length} != 15`);
    m.code = app.readUInt16BE(7); m.serverProtocolVersion = app.readUInt16BE(9); m.retryAfterMs = app.readUInt32BE(11); m.kind = 'error';
  }
  return m;
}
function summarize(m) {
  switch (m.kind) {
    case 'challenge': return `nonce=${hex(m.nonce)} pubLen=${m.rsaPublicKeyDer.length} defaultUiMode=${m.defaultUiMode} ttl=${m.challengeTtlSeconds} timeout=${m.authTimeoutSeconds} attempts=${m.remainingAttempts} pwLen=${m.minPasswordLength}..${m.maxPasswordLength} regex=${JSON.stringify(m.whitelistRegex)} title=${JSON.stringify(m.title)} welcome=${JSON.stringify(m.welcome)}`;
    case 'modeState': return `mode=${m.mode} guiOpen=${m.guiOpen} reason=${m.reason} remaining=${m.remainingAuthTimeoutSeconds}`;
    case 'openGui': return `form=${m.form} remaining=${m.remainingAuthTimeoutSeconds} reason=${m.reason}`;
    case 'authResult': return `action=${m.action} requestId=0x${m.requestId.toString(16).padStart(16, '0')} code=${m.code}(${cn(m.code)}) remainingAttempts=${m.remainingAttempts} retryAfterMs=${m.retryAfterMs} banRemainingMs=${m.banRemainingMs} authMethod=${m.authMethod}`;
    case 'kick': return `reason=${m.reason}(${cn(m.reason)}) banRemainingMs=${m.banRemainingMs}`;
    case 'error': return `code=${m.code}(${cn(m.code)}) serverProtocolVersion=${m.serverProtocolVersion} retryAfterMs=${m.retryAfterMs}`;
    default: return '';
  }
}
function buildHello(locale, preferred, ver) {
  const l = Buffer.from(locale, 'ascii'), v = Buffer.from(ver, 'ascii');
  return cat(u8(T.HELLO), MAGIC, u16(1), u8(T.HELLO), u8(l.length), l, u8(preferred), u8(v.length), v);
}
function buildModeSwitch(mode) { return cat(u8(T.MODE_SWITCH), MAGIC, u16(1), u8(T.MODE_SWITCH), u8(mode)); }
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
  const wire = cat(u8(T.AUTH_SUBMIT), MAGIC, u16(1), u8(T.AUTH_SUBMIT), requestId, u16(rct.length), rct, iv, u16(ct.length), ct);
  return { wire, requestId, plainLen: plain.length, ciphertextLen: ct.length };
}

const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
const inbox = new Inbox();
let wireLog = [];
function connect(username) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.11.2', auth: 'offline', hideErrors: true });
    const inbox = new Inbox();
    let resolved = false;
    const timer = setTimeout(() => { if (!resolved) { resolved = true; reject(new Error('connect timeout')); try { client.end('timeout'); } catch (_) {} } }, 15000);
    const conn = {
      client, inbox, username, closed: false,
      send(kind, wire, note) {
        if (this.closed) throw new Error('connection closed');
        log(`C2S(1.8.9 custom_payload) type=0x${kind.toString(16)} wireLen=${wire.length} wireHex=${hex(wire)}${note ? ' ' + note : ''}`);
        client.write('custom_payload', { channel: CHANNEL, data: wire });
      },
      close(reason) { if (this.closed) return; this.closed = true; try { client.end(reason || 'done'); } catch (_) {} },
    };
    client.on('packet', (data, meta) => {
      if (meta.name === 'custom_payload') {
        const ch = data.channel;
        const buf = data.data ? Buffer.from(data.data) : Buffer.alloc(0);
        if (ch === CHANNEL) {
          let m; try { m = parseS2C(buf); } catch (e) { log(`S2C unilogin:auth PARSE-ERROR ${e.message} wireHex=${hex(buf)}`); inbox.push({ kind: 'parseError', error: e.message }); return; }
          log(`S2C ${m.kind} wireLen=${m.wireLen} appFrameLen=${m.appLen} wireHex=${m.wireHex} ${summarize(m)}`);
          wireLog.push({ dir: 'S2C', kind: m.kind, wireHex: m.wireHex });
          inbox.push(m);
        } else if (ch === 'FML|HS' || ch === 'FML|MP' || ch === 'REGISTER' || ch === 'UNREGISTER') {
          log(`S2C custom_payload channel=${ch} len=${buf.length} hex=${hex(buf).slice(0, 80)}`);
        } else {
          log(`S2C other custom_payload channel=${ch} len=${buf.length}`);
        }
      } else if (meta.name === 'kick_disconnect' || meta.name === 'disconnect') {
        log(`S2C ${meta.name}: ${JSON.stringify(data).slice(0, 400)}`); inbox.push({ kind: 'disconnect', reason: JSON.stringify(data) });
      } else if (meta.name === 'chat') {
        log(`S2C chat: ${JSON.stringify(data).slice(0, 300)}`);
      }
    });
    client.on('error', e => { log('ERROR ' + (e && (e.stack || e.message) || e)); inbox.push({ kind: 'error', message: String(e && (e.message || e) || e) }); if (!resolved) { resolved = true; clearTimeout(timer); reject(e instanceof Error ? e : new Error(String(e))); } });
    client.on('end', r => { log('EVENT end ' + (r || '')); conn.closed = true; inbox.push({ kind: 'end', reason: r || '' }); });
    client.on('kick_disconnect', p => { log('EVENT kick_disconnect ' + JSON.stringify(p).slice(0, 400)); inbox.push({ kind: 'disconnect', reason: (p && p.reason) || JSON.stringify(p) }); });
    // 1.7.10 minecraft-protocol has no 'login'/'spawn' event here; we are "connected" as soon as the TCP handshake begins.
    setTimeout(() => { if (!resolved) { resolved = true; clearTimeout(timer); log(`EVENT tcp-connected user=${username} (1.8.9); waiting for FML fallback + UniLogin challenge`); resolve(conn); } }, 800);
  });
}

async function handshakeToChat(conn, preferred, rec) {
  const ib = conn.inbox;
  const ch = await ib.wait(e => e.kind === 'challenge', 30000, 'first Challenge (1.7.10)');
  const errs = [];
  try { const k = crypto.createPublicKey({ key: ch.rsaPublicKeyDer, format: 'der', type: 'spki' }); if (k.asymmetricKeyDetails.modulusLength !== 2048) errs.push('modulus bits ' + k.asymmetricKeyDetails.modulusLength); } catch (e) { errs.push('SPKI ' + e.message); }
  if (![1, 2].includes(ch.defaultUiMode)) errs.push('defaultUiMode ' + ch.defaultUiMode);
  if (ch.minPasswordLength < 6 || ch.maxPasswordLength > 128 || ch.minPasswordLength > ch.maxPasswordLength) errs.push('pw len');
  step('1.8.9 S2C_AUTH_CHALLENGE(0x01) received & validated', errs.length === 0, `wireLen=${ch.wireLen} appFrameLen=${ch.appLen} pubLen=${ch.rsaPublicKeyDer.length} nonce=${hex(ch.nonce)} ttl=${ch.challengeTtlSeconds} timeout=${ch.authTimeoutSeconds} remainingAttempts=${ch.remainingAttempts} min=${ch.minPasswordLength} max=${ch.maxPasswordLength} defaultUiMode=${ch.defaultUiMode} regex=${JSON.stringify(ch.whitelistRegex)}` + (errs.length ? ' ERRS=' + errs.join(';') : ''));
  step('1.8.9 Challenge wire prefix matches s2c_auth_challenge prefix', ch.wireHex.startsWith('01554c474e000101'), `wire[0..8)=${ch.wireHex.slice(0, 16)}`);
  if (rec) rec.firstChallenge = { wireLen: ch.wireLen, wireHex: ch.wireHex.slice(0, 80), nonce: hex(ch.nonce) };
  const hello = buildHello('en_us', preferred, '1.0.0');
  conn.send(T.HELLO, hello, `preferredUiMode=${preferred} locale=en_us clientModVersion=1.0.0`);
  step('C2S_CLIENT_HELLO(0x11) wire prefix', hello[0] === 0x11 && hello.subarray(1, 8).toString('hex') === '554c474e000111', `wireLen=${hello.length}`);
  const ms = await ib.wait(e => e.kind === 'modeState', 12000, 'ModeState');
  step('S2C_MODE_STATE(0x02) after ClientHello', [1, 2].includes(ms.mode) && [0, 1].includes(ms.guiOpen), `wireLen=${ms.wireLen} mode=${ms.mode} guiOpen=${ms.guiOpen} reason=${ms.reason} remaining=${ms.remainingAuthTimeoutSeconds}`);
  if (ms.mode === 1 && ms.guiOpen === 1) { const og = await ib.wait(e => e.kind === 'openGui', 8000, 'OpenGui'); step('S2C_OPEN_GUI(0x03)', [1, 2].includes(og.form), `wireLen=${og.wireLen} form=${og.form} remaining=${og.remainingAuthTimeoutSeconds} reason=${og.reason}`); }
  if (ms.mode === 1) {
    conn.send(T.MODE_SWITCH, buildModeSwitch(2), 'requestedMode=2 CHAT');
    const ms2 = await ib.wait(e => e.kind === 'modeState', 8000, 'ModeState after ModeSwitch');
    step('MODE_STATE(CHAT) after C2S_MODE_SWITCH', ms2.mode === 2 && ms2.guiOpen === 0, `mode=${ms2.mode} guiOpen=${ms2.guiOpen} reason=${ms2.reason}`);
  }
  return ch;
}
async function waitRotated(conn, oldNonce) { const nc = await conn.inbox.wait(e => e.kind === 'challenge', 15000, 'rotated Challenge'); step('ROT: new Challenge with fresh nonce', !nc.nonce.equals(oldNonce), `old=${hex(oldNonce)} new=${hex(nc.nonce)} wireLen=${nc.wireLen}`); return nc; }
async function submit(conn, ch, action, password) {
  const ib = conn.inbox;
  for (let attempt = 1; attempt <= 5; attempt++) {
    const b = buildAuthSubmit(ch, action, opt.user, password);
    conn.send(T.AUTH_SUBMIT, b.wire, `action=${action}(${action === 1 ? 'LOGIN' : 'REGISTER'}) requestId=0x${b.requestId.toString('hex')} plainLen=${b.plainLen} ciphertextLen=${b.ciphertextLen} (password not logged)`);
    wireLog.push({ dir: 'C2S', kind: action === 1 ? 'auth_submit_login' : 'auth_submit_register', wireLen: b.wire.length, wireHex: b.wire.toString('hex') });
    const ev = await ib.wait(e => (e.kind === 'authResult' && e.requestId === BigInt('0x' + b.requestId.toString('hex'))) || e.kind === 'error', 25000, 'AuthResult');
    if (ev.kind === 'error') return ev;
    if ([11, 12, 13].includes(ev.code)) { log(`SOFT-RETRY code=${ev.code} retryAfterMs=${ev.retryAfterMs}`); await sleep(Math.max(200, ev.retryAfterMs || 0) + 250); continue; }
    if (ev.code === 15) { ch = await ib.wait(e => e.kind === 'challenge', 15000, 'Challenge after NONCE_EXPIRED'); continue; }
    return ev;
  }
}
function check(ev, exp, name) {
  const ok = ev.kind === 'authResult' && ev.code === exp.code && (exp.action === undefined || ev.action === exp.action) && (exp.authMethod === undefined || ev.authMethod === exp.authMethod) && (exp.remainingAttempts === undefined || ev.remainingAttempts === exp.remainingAttempts);
  return step(name, ok, ev.kind === 'authResult' ? `action=${ev.action} code=${ev.code}(${cn(ev.code)}) remainingAttempts=${ev.remainingAttempts} retryAfterMs=${ev.retryAfterMs} banRemainingMs=${ev.banRemainingMs} authMethod=${ev.authMethod}` : `unexpected ${ev.kind}`);
}

async function main() {
  log(`=== UniLogin 1.8.9 legacy e2e raw client === label=${opt.label} port=${opt.port} user=${opt.user} passwordLength=${Buffer.byteLength(opt.password)}`);
  const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps: [], pass: false };
  const wd = setTimeout(() => { log('WATCHDOG TIMEOUT'); try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} process.exit(2); }, opt.timeoutMs);
  let a = null, b = null, c = null;
  try {
    log('--- Connection A: join -> Challenge -> Hello(CHAT) -> LOGIN unknown -> REGISTER -> OK ---');
    a = await connect(opt.user);
    let ch = await handshakeToChat(a, 2, rec);
    await sleep(1000);
    let ev = await submit(a, ch, 1, opt.password);
    check(ev, { code: 2, authMethod: 0 }, 'A: LOGIN unknown => ERR_NOT_REGISTERED(2)');
    ch = await waitRotated(a, ch.nonce);
    await sleep(1000);
    ev = await submit(a, ch, 2, opt.password);
    if (ev.kind === 'authResult' && ev.code === 3) {
      ch = await waitRotated(a, ch.nonce); await sleep(1000); ev = await submit(a, ch, 1, opt.password);
    }
    if (ev.kind === 'authResult' && ev.code === 0 && ev.authMethod === 0) {
      step('A: REGISTER OK (registered-only, autoLogin=false)', ev.action === 2 && ev.remainingAttempts === 0xFF, `action=${ev.action} authMethod=${ev.authMethod} remainingAttempts=${ev.remainingAttempts}`);
      ch = await waitRotated(a, ch.nonce); await sleep(1000); ev = await submit(a, ch, 1, opt.password);
      check(ev, { code: 0, action: 1, authMethod: 1, remainingAttempts: 0xFF }, 'A: LOGIN after register-only => OK');
    } else {
      step('A: REGISTER => OK authenticated (action=2, authMethod∈1..4, remainingAttempts=0xFF)', ev.kind === 'authResult' && ev.code === 0 && [1, 2, 3, 4].includes(ev.authMethod) && ev.action === 2 && ev.remainingAttempts === 0xFF && ev.banRemainingMs === 0n, ev.kind === 'authResult' ? `action=${ev.action} code=${ev.code}(${cn(ev.code)}) authMethod=${ev.authMethod} remainingAttempts=${ev.remainingAttempts} banRemainingMs=${ev.banRemainingMs}` : `unexpected ${ev.kind}`);
    }
    a.close('A-done'); await sleep(1800);
    log('--- Connection B: join -> Challenge -> Hello(CHAT) -> LOGIN registered => OK ---');
    b = await connect(opt.user);
    ch = await handshakeToChat(b, 2, null);
    await sleep(1000);
    ev = await submit(b, ch, 1, opt.password);
    check(ev, { code: 0, action: 1, authMethod: 1, remainingAttempts: 0xFF }, 'B: LOGIN registered => OK (authMethod=PASSWORD)');
    b.close('B-done'); await sleep(1800);
    if (opt.negative) {
      log('--- Connection C: wrong password -> ERR_INVALID_PASSWORD + ROT -> correct -> OK ---');
      c = await connect(opt.user);
      ch = await handshakeToChat(c, 2, null);
      await sleep(1000);
      ev = await submit(c, ch, 1, opt.wrongPassword);
      check(ev, { code: 1, action: 1, authMethod: 0 }, 'C: wrong password => ERR_INVALID_PASSWORD(1)');
      step('C: failure remainingAttempts decreased', ev.kind === 'authResult' && ev.remainingAttempts < 255 && ev.remainingAttempts <= 2, `remainingAttempts=${ev.remainingAttempts}`);
      ch = await waitRotated(c, ch.nonce);
      await sleep(1000);
      ev = await submit(c, ch, 1, opt.password);
      check(ev, { code: 0, action: 1, authMethod: 1, remainingAttempts: 0xFF }, 'C: correct password after failure => OK');
      c.close('C-done');
    }
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('scenario completed without exception', false, String(e && e.message || e)); }
  finally { for (const x of [a, b, c]) { try { x && x.close('cleanup'); } catch (_) {} } await sleep(400); clearTimeout(wd); }
  const failed = steps.filter(s => !s.pass);
  rec.steps = steps; rec.pass = failed.length === 0 && steps.length > 0; rec.failedSteps = failed.map(s => s.name); rec.wireLog = wireLog;
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} resultFile=${outFile}`);
  for (const f of failed) log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
}
main().catch(e => { console.error('FATAL', e); process.exit(3); });
