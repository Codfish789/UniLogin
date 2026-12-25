#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.10.2-Forge raw UX E2E (protocol 316 via minecraft-protocol 1.68.0, offline).
 * Uses VANILLA-style connections (no UniLogin client mod): Forge 1.10.2 falls back to a
 * vanilla handshake for a client that does not answer FML|HS, and the mod sends native
 * SPacketTitle TITLE/SUBTITLE/TIMES + S02PacketChat(component,(byte)2) GAME_INFO actionbar
 * to every client (1.10.2 SPacketTitle has no ACTIONBAR type; added in 1.11).
 * Covers: native persistent title + command-only subtitle + per-second actionbar
 * (attempts 3->2->1, immediate on wrong password), nohello + ClientHello paths, late
 * CPacketClientSettings locale refresh (en->zh), CLEAR + empty actionbar on auth,
 * /logout re-show, chat display single-line, interval=0 only guide, 3-wrong kick,
 * timeout kick, aliases.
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
  label: args.label || 'ux1112', host: args.host || '127.0.0.1', port: Number(args.port || 25793),
  rconPort: Number(args.rconPort || 25794), rconPassword: args.rconPassword || 'unilogin-smoke-1102',
  configFile: args.configFile || 'D:/Project/UniLogin-scratch/impl-1102-forge/server1102/config/unilogin/config.json',
  timeoutMs: Number(args.timeout || 240000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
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
const u8 = n => Buffer.from([n & 0xff]);
const u16 = n => { const b = Buffer.alloc(2); b.writeUInt16BE(n & 0xffff); return b; };
const cat = (...ps) => Buffer.concat(ps);
function readUtf8(buf, start, len) { const b = buf.subarray(start, start + len); const s = b.toString('utf8'); if (!Buffer.from(s, 'utf8').equals(b)) throw new Error('invalid UTF-8'); return s; }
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
    m.kind = 'challenge';
  } else if (disc === T.MODE_STATE) {
    m.mode = app[7]; m.guiOpen = app[8]; m.reason = app[9]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(10); m.kind = 'modeState';
  } else if (disc === T.OPEN_GUI) {
    m.form = app[7]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(8); m.reason = app[10]; m.kind = 'openGui';
  } else if (disc === T.AUTH_RESULT) {
    m.action = app[7]; m.requestId = app.readBigUInt64BE(8); m.code = app.readUInt16BE(16); m.remainingAttempts = app[18]; m.retryAfterMs = app.readUInt32BE(19); m.banRemainingMs = app.readBigUInt64BE(23); m.authMethod = app[31]; m.kind = 'authResult';
  } else if (disc === T.KICK) {
    m.reason = app.readUInt16BE(7); m.banRemainingMs = app.readBigUInt64BE(9); m.kind = 'kick';
  } else if (disc === T.ERROR) {
    m.code = app.readUInt16BE(7); m.serverProtocolVersion = app.readUInt16BE(9); m.retryAfterMs = app.readUInt32BE(11); m.kind = 'error';
  }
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
  const pl = cat(ch.nonce, requestId, u8(action), u8(user.length), user, u16(pw.length), pw);
  const c = crypto.createCipheriv('aes-128-gcm', key, iv, { authTagLength: 16 }); c.setAAD(cat(AAD_LABEL, requestId));
  const ct = cat(c.update(pl), c.final(), c.getAuthTag());
  const b64 = ch.rsaPublicKeyDer.toString('base64').replace(/(.{64})/g, '$1\n').replace(/\n$/, '');
  const pem = `-----BEGIN PUBLIC KEY-----\n${b64}\n-----END PUBLIC KEY-----\n`;
  const rct = crypto.publicEncrypt({ key: pem, padding: crypto.constants.RSA_PKCS1_OAEP_PADDING, oaepHash: 'sha256' }, key);
  return { wire: cat(u8(T.AUTH_SUBMIT), MAGIC, u16(1), u8(T.AUTH_SUBMIT), requestId, u16(rct.length), rct, iv, u16(ct.length), ct), requestId };
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
async function waitFor(pred, ms, desc) { const end = Date.now() + ms; while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); } throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`); }

// ---------------------------------------------------------------- RCON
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
function setConfig(patch) { const j = JSON.parse(fs.readFileSync(opt.configFile, 'utf8')); Object.assign(j.protocol, patch); fs.writeFileSync(opt.configFile, JSON.stringify(j, null, 2)); }
function curConfig() { return JSON.parse(fs.readFileSync(opt.configFile, 'utf8')).protocol; }
let savedCfg = null;
async function reload() { await rcon('unilogin reload'); await sleep(600); }

// ---------------------------------------------------------------- raw vanilla client with title/actionbar model
async function connect(username, settingsLocale) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.10.2', auth: 'offline', hideErrors: true });
  const st = { client, username, chats: [], titles: [], actionbars: [], frames: [], blockChanges: [], kicks: [], position: null, errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload') {
        if (data.channel === CHANNEL) { const m = parseS2C(Buffer.from(data.data)); m.at = Date.now(); st.frames.push(m); }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position;
        const text = plain(data.message), raw = rawText(data.message);
        if (pos === 2) { st.actionbars.push({ text, raw, at: Date.now() }); log('S2C actionbar(chat): ' + text); }
        else { st.chats.push({ text, raw, pos, at: Date.now() }); log(`S2C chat(pos=${pos}): ` + text); }
      } else if (meta.name === 'title') {
        const t = { action: Number(data.action), text: data.text === undefined ? undefined : plain(data.text), raw: data.text === undefined ? '' : rawText(data.text), fadeIn: data.fadeIn, stay: data.stay, fadeOut: data.fadeOut, at: Date.now() };
        st.titles.push(t);
        log(`S2C title action=${t.action}` + (t.text !== undefined ? ` text=${JSON.stringify(t.text)}` : '') + (t.action === 2 ? ` fade=${t.fadeIn}/${t.stay}/${t.fadeOut}` : ''));
      } else if (meta.name === 'block_change') {
        st.blockChanges.push({ loc: data.location, type: data.type, at: Date.now() });
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push({ text: plain(data.reason), raw: rawText(data.reason), at: Date.now() }); log('S2C kick_disconnect: ' + plain(data.reason));
      } else if (meta.name === 'position' || meta.name === 'position_look') {
        st.position = data;
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); log('PACKET-ERROR ' + (e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); log('CLIENT-ERROR ' + (e && e.message || e)); });
  client.on('end', () => { st.closed = true; });
  await sleep(1000);
  try { client.write('settings', { locale: settingsLocale || 'en_us', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127, mainHand: 1 }); } catch (_) {}
  return st;
}
// 1.10.2 SPacketTitle.Type ordinals: TITLE=0, SUBTITLE=1, TIMES=2, CLEAR=3, RESET=4 (no ACTIONBAR).
const TITLE = 0, SUBTITLE = 1, TIMES = 2, CLEAR = 3;
const tAfter = (st, mark, action) => st.titles.slice(mark).filter(t => t.action === action);
const abAfter = (st, mark) => st.actionbars.slice(mark);
function parseAbEn(text) { const m = /^Time left: (\d+)s · Attempts left: (\d+)$/.exec(text || ''); return m ? { seconds: +m[1], attempts: +m[2] } : null; }
function parseAbZh(text) { const m = /^剩余时间：(\d+) 秒 · 剩余次数：(\d+)$/.exec(text || ''); return m ? { seconds: +m[1], attempts: +m[2] } : null; }

let rec = { label: opt.label, host: opt.host, port: opt.port, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function registerViaChat(st, pw, marker) {
  let cm = st.chats.length, tm = st.titles.length, bm = st.actionbars.length;
  st.client.write('chat', { message: '/register ' + pw + ' ' + pw });
  await waitFor(() => st.chats.slice(cm).some(c => marker.test(c.text)), 8000, 'register success chat');
  await sleep(350);
  return { cm, tm, bm };
}

async function main() {
  log(`=== UniLogin 1.10.2-Forge raw UX E2E (S02 GAME_INFO actionbar + SPacketTitle) === label=${opt.label} port=${opt.port}`);
  savedCfg = JSON.parse(JSON.stringify(curConfig()));
  const base = Date.now().toString(36).toUpperCase().slice(-5);
  const userA = 'UxA' + base, userB = 'UxB' + base, userC = 'UxC' + base, userD = 'UxD' + base, userG = 'UxG' + base;
  const pw = 'E2ePass_1112!';
  let a = null, b = null;
  try {
    // ================= A: hello CHAT, title trio, per-second actionbar, CLEAR, logout re-show
    a = await connect(userA);
    let ch = await waitFor(() => a.frames.find(f => f.kind === 'challenge'), 15000, 'challenge');
    step('A: Challenge on unilogin:auth (1.10.2, protocol 316)', ch.wireLen === 370 && ch.wireHex.startsWith('01554c474e000101') && ch.rsaPublicKeyDer.length === 294 && ch.authTimeoutSeconds === 60 && ch.remainingAttempts === 3, `wireLen=${ch.wireLen} timeout=${ch.authTimeoutSeconds} attempts=${ch.remainingAttempts}`);
    let idx = a.frames.length;
    a.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 2, '1.0.0') });
    await waitFor(() => a.frames.slice(idx).some(f => f.kind === 'modeState' && f.mode === 2), 6000, 'ModeState CHAT');
    step('A: ClientHello preferred CHAT => ModeState(CHAT)', true);
    await waitFor(() => a.chats.length >= 1, 7000, 'initial guide');
    await waitFor(() => a.titles.some(t => t.action === TIMES) && a.titles.some(t => t.action === TITLE) && a.titles.some(t => t.action === SUBTITLE) && a.actionbars.length >= 1, 8000, 'title trio + actionbar');
    const guide = a.chats[0];
    step('A: initial guide is ONE short /register-only line', a.chats.length === 1 && /\/register/.test(guide.text) && !/\/login/.test(guide.text) && /\[UniLogin\]/.test(guide.text), `text=${JSON.stringify(guide.text)} count=${a.chats.length}`);
    const times = a.titles.find(t => t.action === TIMES);
    const title0 = a.titles.find(t => t.action === TITLE);
    const sub0 = a.titles.find(t => t.action === SUBTITLE);
    const ab0 = parseAbEn(a.actionbars[0].text) || { seconds: -1, attempts: -1 };
    step('A: SPacketTitle TIMES(0,1000000,0) persistent timer', times.fadeIn === 0 && times.stay === 1000000 && times.fadeOut === 0, `fade=${times.fadeIn}/${times.stay}/${times.fadeOut}`);
    const palette = ['"color":"dark_aqua"', '"color":"aqua"', '"color":"blue"', '"color":"light_purple"'];
    step('A: big title "[ Register ]" bold multi-colour (teal-cyan-blue-violet palette)', title0.text === '[ Register ]' && /"bold":true/.test(title0.raw) && palette.filter(c => title0.raw.includes(c)).length >= 3, `text=${JSON.stringify(title0.text)}`);
    step('A: subtitle is COMMAND-ONLY (no seconds/attempts)', sub0.text === '/register <password> <confirm>', `text=${JSON.stringify(sub0.text)}`);
    step('A: S02PacketChat GAME_INFO actionbar shows "Time left: Ns · Attempts left: 3" gray/gold', /^Time left: \d+s · Attempts left: 3$/.test(a.actionbars[0].text) && ab0.seconds > 0 && ab0.seconds <= 60 && ab0.attempts === 3 && /"color":"gray"/.test(a.actionbars[0].raw) && /"color":"gold"/.test(a.actionbars[0].raw) && /"bold":true/.test(a.actionbars[0].raw), `text=${JSON.stringify(a.actionbars[0].text)}`);
    await waitFor(() => a.actionbars.length >= 3, 7000, 'actionbar per-second refresh');
    await sleep(150);
    const abs = a.actionbars, abLast = parseAbEn(abs[abs.length - 1].text) || { seconds: -1, attempts: -1 };
    step('A: actionbar countdown decreases every second; attempts stays 3', abLast.seconds < ab0.seconds && abLast.attempts === 3 && abs.length >= 3, `seconds ${ab0.seconds} -> ${abLast.seconds}, count=${abs.length}`);
    step('A: title/subtitle/times sent once (persistent; only actionbar refreshed)', a.titles.filter(t => t.action === TITLE).length === 1 && a.titles.filter(t => t.action === SUBTITLE).length === 1 && a.titles.filter(t => t.action === TIMES).length === 1, `TITLE=${a.titles.filter(t => t.action === TITLE).length} SUBTITLE=${a.titles.filter(t => t.action === SUBTITLE).length} TIMES=${a.titles.filter(t => t.action === TIMES).length}`);
    step('A: no periodic chat reminder in title mode (chat stays 1 guide)', a.chats.length === 1, `chats=${a.chats.length}`);

    // /register via chat -> green line + CLEAR + empty actionbar + silence
    let tm = a.titles.length, cm = a.chats.length, bm = a.actionbars.length;
    a.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => a.chats.slice(cm).some(c => /Registration successful/.test(c.text)), 8000, 'register success chat');
    await sleep(400);
    const afterAuthTitles = a.titles.slice(tm);
    step('A: auth success => CLEAR title + empty actionbar', afterAuthTitles.some(t => t.action === CLEAR) && a.actionbars.slice(bm).some(x => x.text === ''), `titles=${afterAuthTitles.map(t => t.action + ':' + JSON.stringify(t.text || '')).join(',')} bars=${JSON.stringify(a.actionbars.slice(bm).map(x => x.text))}`);
    const markT = a.titles.length, markB = a.actionbars.length, markC = a.chats.length;
    await sleep(2400);
    step('A: after auth no more reminders (titles/actionbar/chat silent)', a.titles.length === markT && a.actionbars.length === markB && a.chats.length === markC, `titles+${a.titles.length - markT} bars+${a.actionbars.length - markB} chats+${a.chats.length - markC}`);

    // /logout -> single line + Login title trio (attempts 3, new deadline)
    tm = a.titles.length; cm = a.chats.length; bm = a.actionbars.length;
    a.client.write('chat', { message: '/logout' });
    await waitFor(() => a.chats.slice(cm).some(c => /Logged out/.test(c.text)), 6000, 'logout line');
    await waitFor(() => tAfter(a, tm, TITLE).some(t => t.text === '[ Login ]') && tAfter(a, tm, SUBTITLE).some(t => t.text === '/login <password>'), 6000, 'Login title trio');
    await waitFor(() => abAfter(a, bm).some(x => { const p = parseAbEn(x.text); return p && p.attempts === 3; }), 4000, 'Login actionbar attempts 3');
    const logoutChats = a.chats.slice(cm).filter(c => /Logged out|UniLogin/.test(c.text));
    step('A: /logout => one short line + [ Login ] title + command-only subtitle + attempts 3 actionbar', logoutChats.length === 1 && /Logged out/.test(logoutChats[0].text), `logoutLines=${logoutChats.length} text=${JSON.stringify(logoutChats[0] && logoutChats[0].text)}`);

    // login again -> success + CLEAR + silence
    tm = a.titles.length; cm = a.chats.length; bm = a.actionbars.length;
    await sleep(900);
    a.client.write('chat', { message: '/login ' + pw });
    await waitFor(() => a.chats.slice(cm).some(c => /Login successful/.test(c.text)), 8000, 'login success chat');
    await sleep(400);
    step('A: /login => green success + CLEAR + empty actionbar', a.titles.slice(tm).some(t => t.action === CLEAR) && a.actionbars.slice(bm).some(x => x.text === ''), '');
    const mt2 = a.titles.length, mb2 = a.actionbars.length;
    await sleep(1800);
    step('A: after login no reminders', a.titles.length === mt2 && a.actionbars.length === mb2, '');
    try { a.client.end('done'); } catch (_) {}

    // ================= B: no-ClientHello vanilla path + late locale (en -> zh) trio refresh
    b = await connect(userB, 'en_us');
    await waitFor(() => b.titles.some(t => t.action === TITLE) && b.titles.some(t => t.action === SUBTITLE) && b.actionbars.length >= 1, 9000, 'nohello en trio');
    const bEnTitle = b.titles.find(t => t.action === TITLE), bEnAb = parseAbEn(b.actionbars[0].text) || { seconds: -1, attempts: -1 };
    step('B: no-ClientHello (vanilla) client receives title+subtitle+actionbar (no Mod needed)', bEnTitle.text === '[ Register ]' && !!parseAbEn(b.actionbars[0].text) && bEnAb.attempts === 3, `title=${JSON.stringify(bEnTitle.text)} ab=${JSON.stringify(b.actionbars[0].text)}`);
    const bt = b.titles.length, bc = b.chats.length, bb = b.actionbars.length;
    b.client.write('settings', { locale: 'zh_cn', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127, mainHand: 1 });
    await waitFor(() => tAfter(b, bt, TITLE).some(t => t.text === '[ 注册 ]'), 5000, 'zh title refresh');
    await waitFor(() => tAfter(b, bt, SUBTITLE).some(t => t.text === '/register <密码> <确认密码>'), 3000, 'zh subtitle refresh');
    await waitFor(() => abAfter(b, bb).some(x => parseAbZh(x.text)), 4000, 'zh actionbar refresh');
    const zhAbs = abAfter(b, bb).filter(x => parseAbZh(x.text)), zhAb = parseAbZh(zhAbs[zhAbs.length - 1].text);
    step('B: late CPacketClientSettings (en->zh) refreshes TITLE+SUBTITLE+ACTIONBAR immediately', tAfter(b, bt, TITLE).some(t => t.text === '[ 注册 ]') && tAfter(b, bt, SUBTITLE).some(t => t.text === '/register <密码> <确认密码>') && !!zhAb, `zhActionbar=${JSON.stringify(zhAb)}`);
    step('B: zh actionbar exact wording + gray/gold style', /^剩余时间：\d+ 秒 · 剩余次数：3$/.test(zhAbs[zhAbs.length - 1].text) && /"color":"gold"/.test(zhAbs[zhAbs.length - 1].raw) && /"bold":true/.test(zhAbs[zhAbs.length - 1].raw), `text=${JSON.stringify(zhAbs[zhAbs.length - 1].text)}`);
    step('B: locale refresh does not duplicate guide, does not reset deadline/attempts', b.chats.length === bc && zhAb.attempts === 3 && zhAb.seconds <= bEnAb.seconds, `chats ${bc}->${b.chats.length} seconds ${bEnAb.seconds}->${zhAb.seconds}`);
    await waitFor(() => b.actionbars.filter(x => parseAbZh(x.text)).length >= 2, 3000, 'zh per-second refresh');
    step('B: zh actionbar keeps ticking per second', true);
    // register in zh
    cm = b.chats.length; tm = b.titles.length;
    b.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => b.chats.slice(cm).some(c => /注册成功/.test(c.text)), 8000, 'zh register success');
    await sleep(350);
    step('B: zh register success line + CLEAR', b.titles.slice(tm).some(t => t.action === CLEAR), '');
    try { b.client.end('done'); } catch (_) {}

    // ================= C: display=chat single-line + interval=0 only guide
    setConfig({ chatReminderDisplay: 'chat', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 60 }); await reload();
    const c = await connect(userC);
    await waitFor(() => c.chats.length >= 1, 9000, 'chat mode guide');
    await waitFor(() => c.chats.slice(1).some(x => /\(\d+s\)/.test(x.text)), 14000, 'single-line chat reminder');
    const rem = c.chats.slice(1).filter(x => /\(\d+s\)/.test(x.text));
    step('C: display=chat => 10s single-line chat reminder, no title/actionbar', rem.length >= 1 && c.titles.length === 0 && c.actionbars.length === 0 && /\/register <password> <confirm>/.test(rem[0].text), `rem=${JSON.stringify(rem[0] && rem[0].text)} titles=${c.titles.length} bars=${c.actionbars.length}`);
    try { c.client.end('done'); } catch (_) {}

    setConfig({ chatReminderIntervalSeconds: 0 }); await reload();
    const d = await connect(userD);
    await waitFor(() => d.chats.length >= 1, 9000, 'interval0 guide');
    await sleep(11500);
    step('C: interval=0 => only initial guide, no periodic reminder, no title/actionbar', d.chats.length === 1 && d.titles.length === 0 && d.actionbars.length === 0, `chats=${d.chats.length} titles=${d.titles.length} bars=${d.actionbars.length}`);
    try { d.client.end('done'); } catch (_) {}

    setConfig({ chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 60 }); await reload();
    const e1 = await connect(userG);
    await waitFor(() => e1.titles.some(t => t.action === TITLE) && e1.actionbars.length >= 1, 9000, 'title restored after config reload');
    step('C: reload back to display=title restores native title+actionbar', e1.titles.some(t => t.action === TITLE && t.text === '[ Register ]'), '');
    try { e1.client.end('done'); } catch (_) {}

    // ================= D: chat /login 3 wrong passwords -> actionbar attempts 3->2->1 -> CLEAR + empty actionbar -> kick
    const f = await connect(userA);
    await waitFor(() => f.titles.some(t => t.action === TITLE) && f.actionbars.length >= 1, 9000, 'fail3 login form');
    await waitFor(() => !!(f.actionbars[0] && parseAbEn(f.actionbars[0].text)), 2000, 'fail3 initial actionbar');
    let prevAb = parseAbEn(f.actionbars[0].text);
    step('D: registered account sees [ Login ] + /login subtitle + attempts 3', f.titles.find(t => t.action === TITLE)?.text === '[ Login ]' && f.titles.find(t => t.action === SUBTITLE)?.text === '/login <password>' && prevAb.attempts === 3, `ab=${JSON.stringify(prevAb)}`);
    for (let i = 1; i <= 3; i++) {
      await sleep(950);
      const cmark = f.chats.length, mark = f.actionbars.length, tmark = f.titles.length;
      f.client.write('chat', { message: '/login WrongPass_' + i + '!' });
      if (i < 3) {
        await waitFor(() => f.chats.slice(cmark).some(c => /Incorrect password/.test(c.text)), 7000, 'incorrect password ' + i);
        await waitFor(() => abAfter(f, mark).some(x => { const p = parseAbEn(x.text); return p && p.attempts === 3 - i; }), 3000, 'attempts ' + (3 - i));
        const p = parseAbEn(abAfter(f, mark).find(x => { const q = parseAbEn(x.text); return q && q.attempts === 3 - i; }).text);
        step(`D: wrong password #${i} => "Incorrect password." + actionbar Attempts left: ${3 - i} (immediate)`, p.attempts === 3 - i && p.seconds <= prevAb.seconds, `ab=${JSON.stringify(p)} prevSeconds=${prevAb.seconds}`);
        prevAb = p;
      } else {
        await waitFor(() => f.kicks.length >= 1, 7000, 'kick after 3 wrong passwords');
        const tk = f.titles.slice(tmark), ak = f.actionbars.slice(mark);
        const emptyBar = ak.some(x => x.text === '');
        step('D: 3rd wrong password => actionbar Attempts left: 1, then CLEAR + empty actionbar, then disconnect', prevAb.attempts === 1 && tk.some(t => t.action === CLEAR) && emptyBar && /Too many failed password attempts/.test(f.kicks[0].text), `prev=${JSON.stringify(prevAb)} clear=${tk.some(t => t.action === CLEAR)} empty=${emptyBar} kick=${JSON.stringify(f.kicks[0].text)}`);
      }
    }
    await sleep(400);
    const alive = await rcon('list');
    step('D: server alive after 3-wrong kick (no crash)', /players online|There are/i.test(alive), `list=${JSON.stringify(alive).slice(0, 120)}`);
    try { f.client.end('done'); } catch (_) {}

    // ===== D2: reconnect after 3-wrong kick with ClientHello(GUI) => fresh hello honored, GUI form path works
    const rc = await connect(userA);
    await waitFor(() => rc.frames.some(f => f.kind === 'challenge'), 12000, 'reconnect challenge');
    rc.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 1, '1.0.0') });
    await waitFor(() => rc.frames.some(f => f.kind === 'modeState' && f.mode === 1), 6000, 'reconnect ModeState GUI');
    await waitFor(() => rc.frames.some(f => f.kind === 'openGui'), 6000, 'reconnect OpenGui');
    step('D2: reconnect after kick + ClientHello(preferred GUI) => ModeState(UI_GUI)+OpenGui (first Challenge honors hello)', true);
    await sleep(900);
    const chR = rc.frames.find(f => f.kind === 'challenge');
    const rcT = rc.chats.length;
    rc.client.write('custom_payload', { channel: CHANNEL, data: buildAuthSubmit(chR, 1, userA, pw).wire });
    await waitFor(() => rc.frames.some(f => f.kind === 'authResult' && f.action === 1 && f.code === 0), 9000, 'reconnect AuthSubmit OK');
    await waitFor(() => rc.chats.slice(rcT).some(c => /Login successful/.test(c.text)), 4000, 'reconnect gui success chat');
    step('D2: GUI-hello reconnected session: AuthSubmit(LOGIN) => OK + green success', true);
    try { rc.client.end('done'); } catch (_) {}

    // ================= E: timeout kick (12s config override, restored to 60)
    setConfig({ authTimeoutSeconds: 12 }); await reload();
    const t = await connect('UxT' + base);
    await waitFor(() => t.kicks.length >= 1, 20000, 'timeout kick');
    step('E: auth timeout (12s override) => localized timeout kick + disconnect', /Login timed out \(12s\)/.test(t.kicks[0].text), `kick=${JSON.stringify(t.kicks[0].text)}`);
    try { t.client.end('done'); } catch (_) {}
    setConfig({ authTimeoutSeconds: 60 }); await reload();

    // ================= F: aliases /reg /cp /l /ul
    const g = await connect(userG);
    await waitFor(() => g.chats.length >= 1, 9000, 'alias guide');
    await sleep(900);
    g.client.write('chat', { message: '/reg ' + pw + ' ' + pw });
    await waitFor(() => g.chats.some(c => /Registration successful/.test(c.text)), 8000, 'alias /reg');
    await sleep(900);
    g.client.write('chat', { message: '/ul help' });
    await waitFor(() => g.chats.some(c => /UniLogin commands|permission/i.test(c.text)), 4000, 'alias /ul help');
    await sleep(900);
    g.client.write('chat', { message: '/cp ' + pw + ' ' + pw + 'X' });
    await waitFor(() => g.chats.some(c => /Password changed/.test(c.text)), 8000, 'alias /cp');
    await sleep(500);
    g.client.write('chat', { message: '/logout' });
    await waitFor(() => g.chats.some(c => /Logged out/.test(c.text)), 5000, 'alias logout');
    await sleep(1000);
    g.client.write('chat', { message: '/l ' + pw + 'X' });
    await waitFor(() => g.chats.some(c => /Login successful/.test(c.text)), 8000, 'alias /l');
    step('F: aliases /reg /ul /cp /l work (startup registration)', true);
    try { g.client.end('done'); } catch (_) {}

    rec.pass = steps.every(s => s.pass);
  } catch (e) {
    log('SCENARIO ERROR: ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    try { if (savedCfg) { setConfig({ authTimeoutSeconds: 60, chatReminderIntervalSeconds: 10, chatReminderDisplay: 'title' }); await reload(); } } catch (_) {}
    try { if (a) a.client.end('x'); } catch (_) {}
    try { if (b) b.client.end('x'); } catch (_) {}
  }
  rec.steps = steps; rec.pass = steps.every(s => s.pass);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${steps.filter(s => !s.pass).length} resultFile=${outFile}`);
  clearTimeout(wd);
  process.exit(rec.pass ? 0 : 1);
}
main();
