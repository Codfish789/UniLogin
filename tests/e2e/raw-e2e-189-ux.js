#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge UX raw protocol E2E (retrofit 2026-12-25).
 *
 * Real Forge 1.8.9 dedicated server + vanilla-style minecraft-protocol 1.8.9 client (no Mod).
 * Verifies the updated reminder UX: persistent coloured title, command-only subtitle, native
 * 1.8.9 action bar (S02PacketChat type 2) with "Time left: Ns · Attempts left: N" every
 * second, initial single short guide, vanilla chat commands (/register, /changepassword,
 * /logout, /login), title CLEAR + empty action bar on auth, negative/no ghost resync and
 * the AuthSubmit 3-wrong-attempts kick (Attempts 3 -> 2 -> 1 -> 0, KICK25).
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
  label: args.label || 'ux189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('UX189' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('Ux' + crypto.randomBytes(5).toString('hex') + '!A'),
  newPassword: args.newPassword || ('UxNew' + crypto.randomBytes(5).toString('hex') + '!A'),
  wrongPassword: args.wrongPassword || ('Wrong' + crypto.randomBytes(4).toString('hex') + '!A'),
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
const AAD_LABEL = Buffer.from('unilogin:auth:v1', 'ascii');
const T = { CHALLENGE: 1, MODE_STATE: 2, OPEN_GUI: 3, AUTH_RESULT: 4, KICK: 5, ERROR: 6, HELLO: 0x11, MODE_SWITCH: 0x12, AUTH_SUBMIT: 0x13 };
const TITLE = { TITLE: 0, SUBTITLE: 1, TIMES: 2, CLEAR: 3, RESET: 4 };
const u8 = n => Buffer.from([n & 0xff]);
const u16 = n => { const b = Buffer.alloc(2); b.writeUInt16BE(n & 0xffff); return b; };
const cat = (...ps) => Buffer.concat(ps);

function parseS2C(wire) {
  if (wire.length < 8) throw new Error(`wire too short (${wire.length})`);
  const disc = wire[0], app = wire.subarray(1);
  if (!(disc >= 1 && disc <= 6)) throw new Error(`unexpected S2C discriminator 0x${disc.toString(16)}`);
  if (!app.subarray(0, 4).equals(MAGIC)) throw new Error('bad magic');
  if (app.readUInt16BE(4) !== 1 || app[6] !== disc) throw new Error('bad version/type');
  let o = 7; const need = n => { if (o + n > app.length) throw new Error(`truncated msg 0x${disc.toString(16)}`); };
  const m = { disc, appLen: app.length, wireLen: wire.length, wireHex: wire.toString('hex') };
  if (disc === T.CHALLENGE) {
    need(16); m.nonce = Buffer.from(app.subarray(o, o + 16)); o += 16;
    need(2); const pl = app.readUInt16BE(o); o += 2; need(pl); m.rsaPublicKeyDer = Buffer.from(app.subarray(o, o + pl)); o += pl;
    need(9); m.defaultUiMode = app[o++]; m.challengeTtlSeconds = app.readUInt16BE(o); o += 2; m.authTimeoutSeconds = app.readUInt16BE(o); o += 2; m.remainingAttempts = app[o++]; m.minPasswordLength = app[o++]; m.maxPasswordLength = app[o++];
    need(2); let l = app.readUInt16BE(o); o += 2; need(l); m.whitelistRegex = app.subarray(o, o + l).toString('utf8'); o += l;
    need(2); l = app.readUInt16BE(o); o += 2; need(l); m.title = app.subarray(o, o + l).toString('utf8'); o += l;
    need(2); l = app.readUInt16BE(o); o += 2; need(l); m.welcome = app.subarray(o, o + l).toString('utf8'); o += l;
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
function parseActionbar(text) {
  const m = text.match(/Time left: (\d+)s\s*[^\d]*Attempts left: (\d+)/);
  return m ? { seconds: Number(m[1]), attempts: Number(m[2]) } : null;
}

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], actionbars: [], titles: [], blockChanges: [], kicks: [], position: null, errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload') {
        if (data.channel === CHANNEL) {
          const m = parseS2C(Buffer.from(data.data)); m.at = Date.now(); st.frames.push(m);
          log(`S2C ${m.kind}` + (m.kind === 'challenge' ? ` nonce=${m.nonce.toString('hex')} timeout=${m.authTimeoutSeconds}` : m.kind === 'authResult' ? ` action=${m.action} requestId=0x${m.requestId.toString(16)} code=${m.code} remaining=${m.remainingAttempts} authMethod=${m.authMethod}` : m.kind === 'kick' ? ` reason=${m.reason}` : ` mode=${m.mode} guiOpen=${m.guiOpen}`));
        }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position;
        const text = plain(data.message); const raw = rawText(data.message);
        if (pos === 2) {
          st.actionbars.push({ text, raw, at: Date.now() });
          log(`S2C actionbar: ${text}`);
        } else {
          st.chats.push({ text, raw, pos, at: Date.now() });
          log(`S2C chat(pos=${pos}): ${text}`);
        }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, fadeIn: data.fadeIn, stay: data.stay, fadeOut: data.fadeOut, at: Date.now() });
        log(`S2C title action=${data.action}${data.text !== undefined ? ' text=' + JSON.stringify(plain(data.text)) : ''}${data.action === 2 ? ` fadeIn=${data.fadeIn} stay=${data.stay} fadeOut=${data.fadeOut}` : ''}`);
      } else if (meta.name === 'block_change') {
        st.blockChanges.push({ loc: data.location, type: data.type, at: Date.now() }); log(`S2C block_change ${JSON.stringify(data.location)} type=${data.type}`);
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data); log(`S2C kick_disconnect ${plain(data.reason || '')}`.slice(0, 200));
      } else if (meta.name === 'position') {
        st.position = data; log(`S2C position ${JSON.stringify(data).slice(0, 160)}`);
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); log('PACKET-ERROR ' + (e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); log('ERROR ' + (e && e.message || e)); });
  client.on('end', r => { st.closed = true; log('EVENT end ' + (r || '')); });
  await sleep(1400);
  return st;
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
function frameAfter(st, idx, kind) { for (let i = idx; i < st.frames.length; i++) if (st.frames[i].kind === kind) return st.frames[i]; return null; }
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }

async function submitOn(st, ch, action, password) {
  const idx = st.frames.length;
  const b = buildAuthSubmit(ch, action, st.username, password);
  st.client.write('custom_payload', { channel: CHANNEL, data: b.wire });
  return await waitFor(() => st.frames.slice(idx).find(f => f.kind === 'authResult' && f.requestId === BigInt('0x' + b.requestId.toString('hex')) || f.kind === 'error'), 20000, 'AuthResult');
}

let rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 UX raw E2E (retrofit actionbar) === label=${opt.label} port=${opt.port} user=${opt.user}`);
  let a = null, b = null;
  try {
    // ============ Connection A: Hello CHAT, title/subtitle/actionbar, commands
    a = await connect(opt.user);
    let ch = await waitFor(() => a.frames.find(f => f.kind === 'challenge'), 15000, 'first Challenge');
    step('A: Challenge on real 1.8.9 FML channel unilogin:auth', ch.wireLen === 370 && ch.wireHex.startsWith('01554c474e000101') && ch.rsaPublicKeyDer.length === 294 && ch.authTimeoutSeconds >= 118 && ch.authTimeoutSeconds <= 120, `wireLen=${ch.wireLen} nonce=${ch.nonce.toString('hex')} timeout=${ch.authTimeoutSeconds} attempts=${ch.remainingAttempts}`);
    let idx = a.frames.length;
    a.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 2, '1.0.0') });
    const ms = await waitFor(() => frameAfter(a, idx, 'modeState'), 6000, 'ModeState CHAT');
    step('A: ClientHello preferred CHAT => ModeState(CHAT, guiOpen=0)', ms.mode === 2 && ms.guiOpen === 0, `mode=${ms.mode} guiOpen=${ms.guiOpen} remaining=${ms.remainingAuthTimeoutSeconds}`);

    await waitFor(() => a.chats.length >= 1, 7000, 'initial chat guide');
    const guide = a.chats[0];
    step('A: initial chat guide is ONE short /register-only line', a.chats.length === 1 && /\/register/.test(guide.text) && !/\/login/.test(guide.text) && /\[UniLogin\]/.test(guide.text), `text=${JSON.stringify(guide.text)} count=${a.chats.length}`);

    await waitFor(() => { const t = a.titles; return t.some(x => x.action === 0) && t.some(x => x.action === 1) && t.some(x => x.action === 2) && a.actionbars.length >= 1; }, 8000, 'title trio + actionbar');
    const times = a.titles.find(x => x.action === 2);
    const title = a.titles.find(x => x.action === 0);
    const sub0 = a.titles.find(x => x.action === 1);
    const ab0raw = a.actionbars[0];
    const ab0 = parseActionbar(ab0raw.text) || { seconds: -1, attempts: -1 };
    step('A: S45PacketTitle TIMES(0, 1000000, 0) = persistent timer', times.fadeIn === 0 && times.stay === 1000000 && times.fadeOut === 0, `fadeIn=${times.fadeIn} stay=${times.stay} fadeOut=${times.fadeOut}`);
    const titleRaw = rawText(title.text), titlePlain = plain(title.text);
    const gradientColours = ['"color":"dark_aqua"', '"color":"aqua"', '"color":"blue"', '"color":"light_purple"'];
    const gradientFound = gradientColours.filter(c => titleRaw.includes(c));
    step('A: big title "[ Register ]" is ONE gold bold run (no gradient)', /^\[ Register \]$/.test(titlePlain) && /"bold":true/.test(titleRaw) && /"color":"gold"/.test(titleRaw) && gradientFound.length === 0, `plain=${JSON.stringify(titlePlain)} gradientColours=[${gradientFound.join(', ')}]`);
    const sub0Plain = plain(sub0.text);
    step('A: subtitle is COMMAND-ONLY, aqua command/gray args, non-bold (no seconds/attempts)', /^\/register <password> <confirm>$/.test(sub0Plain) && !/\d+s/.test(sub0Plain) && !/seconds|attempts/i.test(sub0Plain) && /"color":"aqua"/.test(rawText(sub0.text)) && /"color":"gray"/.test(rawText(sub0.text)) && !/"bold":true/.test(rawText(sub0.text)), `plain=${JSON.stringify(sub0Plain)} raw=${rawText(sub0.text).slice(0, 180)}`);
    step('A: action bar (S02 pos=2) "Time left: Ns · Attempts left: 3" gray/gold/dark-gray, entirely non-bold', /^Time left: \d+s \u00b7 Attempts left: 3$/.test(ab0raw.text) && ab0.seconds > 0 && ab0.seconds <= 120 && ab0.attempts === 3 && /"color":"gray"/.test(ab0raw.raw) && /"color":"gold"/.test(ab0raw.raw) && /"color":"dark_gray"/.test(ab0raw.raw) && !/"bold":true/.test(ab0raw.raw), `text=${JSON.stringify(ab0raw.text)} raw=${ab0raw.raw.slice(0, 200)}`);

    await waitFor(() => a.actionbars.length >= 3, 6000, 'actionbar per-second refresh');
    await sleep(150);
    const abs = a.actionbars;
    const abLast = parseActionbar(abs[abs.length - 1].text) || { seconds: -1, attempts: -1 };
    step('A: actionbar countdown decreases every second (Attempts stays 3)', abLast.seconds < ab0.seconds && abLast.attempts === 3 && abs.length >= 3, `seconds ${ab0.seconds} -> ${abLast.seconds}, actionbars=${abs.length}`);
    step('A: title/subtitle stay shown across refreshes (TITLE/TIMES/SUBTITLE each sent once)', a.titles.filter(x => x.action === 0).length === 1 && a.titles.filter(x => x.action === 2).length === 1 && a.titles.filter(x => x.action === 1).length === 1, `TITLE=${a.titles.filter(x => x.action === 0).length} TIMES=${a.titles.filter(x => x.action === 2).length} SUBTITLE=${a.titles.filter(x => x.action === 1).length}`);
    step('A: no periodic chat reminder in title mode (chat stays at 1 guide)', a.chats.length === 1, `chats=${a.chats.length}`);

    // ===== Locked block protection: C07 dropped + S23 resync for the same block
    let pos = a.position;
    if (!pos) { try { await waitFor(() => a.position, 3000, 'position'); pos = a.position; } catch (_) {} }
    if (pos) {
      const bx = Math.floor(pos.x), by = Math.floor(pos.y) - 1, bz = Math.floor(pos.z);
      const bcIdx = a.blockChanges.length;
      a.client.write('block_dig', { status: 0, location: { x: bx, y: by, z: bz }, face: 1 });
      let resync = null;
      try { resync = await waitFor(() => a.blockChanges.slice(bcIdx).find(b => b.loc && b.loc.x === bx && b.loc.y === by && b.loc.z === bz), 4500, 'S23 block resync'); } catch (_) {}
      step('A: locked block_dig dropped + S23PacketBlockChange resync for the same block', !!resync, resync ? `pos=${JSON.stringify(resync.loc)} blockState=${resync.type}` : `no resync; dig=(${bx},${by},${bz})`);
    } else { step('A: locked block_dig dropped + S23PacketBlockChange resync for the same block', false, 'no position packet'); }

    // ===== /register via vanilla chat -> green line + CLEAR + empty actionbar + silence
    let cm = a.chats.length, tm = a.titles.length, abm = a.actionbars.length;
    a.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => a.chats.length > cm, 8000, '/register chat reply');
    const regReply = a.chats[cm];
    step('A: vanilla /register -> one green success confirmation', /Registration successful/.test(regReply.text) && /"color":"green"/.test(regReply.raw), `text=${JSON.stringify(regReply.text)}`);
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'title CLEAR after auth');
    await waitFor(() => a.actionbars.slice(abm).some(x => x.text === ''), 6000, 'empty actionbar after auth');
    await sleep(300);
    const afterAuthChats = a.chats.length, afterAuthTitles = a.titles.length, afterAuthBars = a.actionbars.length;
    await sleep(2300);
    step('A: auth success CLEARs title + empty actionbar and stops all reminders', a.chats.length === afterAuthChats && a.titles.length === afterAuthTitles && a.actionbars.length === afterAuthBars, `chatsAdded=${a.chats.length - afterAuthChats} titlesAdded=${a.titles.length - afterAuthTitles} actionbarsAdded=${a.actionbars.length - afterAuthBars}`);

    // ===== /changepassword via vanilla chat
    cm = a.chats.length;
    a.client.write('chat', { message: '/changepassword ' + opt.password + ' ' + opt.newPassword });
    await waitFor(() => a.chats.length > cm, 12000, '/changepassword reply');
    step('A: /changepassword -> success line', /Password changed/.test(a.chats[cm].text), `text=${JSON.stringify(a.chats[cm].text)}`);

    // ===== /logout in CHAT mode: one short line + [Window login], Login title, command-only subtitle, actionbar attempts 3
    cm = a.chats.length; tm = a.titles.length; abm = a.actionbars.length;
    a.client.write('chat', { message: '/logout' });
    await waitFor(() => a.chats.length > cm, 6000, '/logout chat reply');
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 0 && /Login/.test(plain(x.text))), 9000, 'Login title after /logout');
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 1 && /\/login/.test(plain(x.text))), 7000, 'Login subtitle after /logout');
    await waitFor(() => a.actionbars.slice(abm).some(x => { const p = parseActionbar(x.text); return p && p.attempts === 3; }), 7000, 'Login actionbar attempts=3 after /logout');
    await sleep(400);
    const logoutChats = a.chats.slice(cm);
    step('A: CHAT /logout -> exactly ONE short line "Logged out. [Window login]"', logoutChats.length === 1 && /Logged out\./.test(logoutChats[0].text) && /Window login/.test(logoutChats[0].text), `lines=${JSON.stringify(logoutChats.map(c => c.text))}`);
    const loginTitle = a.titles.slice(tm).filter(x => x.action === 0).pop();
    const loginSub = a.titles.slice(tm).filter(x => x.action === 1).pop();
    step('A: /logout restarts [ Login ] gold-bold title + COMMAND-ONLY non-bold /login subtitle', /^\[ Login \]$/.test(plain(loginTitle.text)) && /"bold":true/.test(rawText(loginTitle.text)) && /"color":"gold"/.test(rawText(loginTitle.text)) && /^\/login <password>$/.test(plain(loginSub.text)) && !/"bold":true/.test(rawText(loginSub.text)), `title=${JSON.stringify(plain(loginTitle.text))} subtitle=${JSON.stringify(plain(loginSub.text))}`);
    const logoutChatCount = a.chats.length, logoutSubs = a.titles.filter(x => x.action === 1).length, logoutBars = a.actionbars.length;
    await sleep(2300);
    const newLogoutBars = a.actionbars.slice(logoutBars);
    const parsedLogoutBars = newLogoutBars.map(x => parseActionbar(x.text)).filter(Boolean);
    step('A: after /logout no chat reminder; actionbar refreshes with attempts 3 + countdown', a.chats.length === logoutChatCount && a.titles.filter(x => x.action === 1).length === logoutSubs && parsedLogoutBars.length >= 2 && parsedLogoutBars.every(p => p.attempts === 3), `newChats=${a.chats.length - logoutChatCount} newBars=${parsedLogoutBars.length}`);

    // ===== /login new password via vanilla chat -> green + CLEAR + empty actionbar
    cm = a.chats.length; tm = a.titles.length; abm = a.actionbars.length;
    a.client.write('chat', { message: '/login ' + opt.newPassword });
    await waitFor(() => a.chats.length > cm, 10000, '/login chat reply');
    const loginReply = a.chats[cm];
    step('A: /login with new password after change -> one green success line', /Login successful/.test(loginReply.text) && /"color":"green"/.test(loginReply.raw), `text=${JSON.stringify(loginReply.text)}`);
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'title CLEAR after /login');
    await waitFor(() => a.actionbars.slice(abm).some(x => x.text === ''), 6000, 'empty actionbar after /login');
    await sleep(300);
    const ac2 = a.chats.length, at2 = a.titles.length, ab2 = a.actionbars.length;
    await sleep(2300);
    step('A: title CLEAR + empty actionbar after /login, no reminders afterwards', a.chats.length === ac2 && a.titles.length === at2 && a.actionbars.length === ab2, `chatsAdded=${a.chats.length - ac2} barsAdded=${a.actionbars.length - ab2}`);
    a.client.end('done'); a.closed = true; await sleep(1500);

    // ============ Connection B: Hello CHAT, 3 wrong AuthSubmit attempts -> actionbar 3->2->1, kick 25
    b = await connect(opt.user);
    ch = await waitFor(() => b.frames.find(f => f.kind === 'challenge'), 15000, 'Challenge B');
    idx = b.frames.length;
    b.client.write('custom_payload', { channel: CHANNEL, data: buildHello('en_us', 2, '1.0.0') });
    await waitFor(() => frameAfter(b, idx, 'modeState'), 6000, 'ModeState B');
    await waitFor(() => { const p = b.actionbars.map(x => parseActionbar(x.text)).filter(Boolean); return p.length >= 1 && p[p.length - 1].attempts === 3; }, 9000, 'initial actionbar B');
    await sleep(1000);
    let attemptsSeen = [];
    let kicked = false;
    let clearSeen = false, emptyBarSeen = false;
    for (let i = 0; i < 3; i++) {
      idx = b.frames.length;
      const ev = await submitOn(b, ch, 1, opt.wrongPassword);
      if (ev.kind !== 'authResult' || ev.code !== 1) { step(`B: wrong AuthSubmit attempt ${i + 1} -> ERR_INVALID_PASSWORD`, false, `unexpected ${ev.kind} code=${ev.code}`); break; }
      const exp = 2 - i;
      step(`B: wrong password attempt ${i + 1} -> ERR_INVALID_PASSWORD, remaining=${ev.remainingAttempts}`, ev.remainingAttempts === exp, `action=${ev.action} code=${ev.code} remaining=${ev.remainingAttempts} retryAfterMs=${ev.retryAfterMs}`);
      if (i < 2) {
        attemptsSeen.push(exp);
        const markBar = b.actionbars.length;
        await waitFor(() => b.actionbars.slice(markBar).some(x => { const p = parseActionbar(x.text); return p && p.attempts === exp; }) || b.actionbars.some(x => { const p = parseActionbar(x.text); return p && p.attempts === exp; }), 3000, `actionbar attempts=${exp}`);
        ch = await waitFor(() => frameAfter(b, idx, 'challenge'), 15000, 'rotated Challenge');
        await sleep(Math.max(850, (ev.retryAfterMs || 0) + 180));
      } else {
        const kick = await waitFor(() => frameAfter(b, idx, 'kick'), 5000, 'S2C Kick frame');
        kicked = kick.reason === 25;
        step('B: 3rd wrong password -> Kick frame ERR_TOO_MANY_ATTEMPTS(25)', kicked, `reason=${kick.reason} wireLen=${kick.wireLen}`);
        await waitFor(() => b.kicks.length > 0 || b.closed, 6000, 'disconnect after kick');
        step('B: connection closed after kick', b.kicks.length > 0 || b.closed, `kick_disconnect=${b.kicks.length} closed=${b.closed}`);
      }
    }
    // kick cleanup: CLEAR + empty actionbar must have been delivered before/with the disconnect
    clearSeen = b.titles.some(x => x.action === 3 || x.action === 4);
    emptyBarSeen = b.actionbars.some(x => x.text === '');
    step('B: kick first CLEARs title + sends empty actionbar', clearSeen && emptyBarSeen, `CLEAR=${clearSeen} emptyActionbar=${emptyBarSeen}`);
    step('B: server attempt countdown 3 -> 2 -> 1 -> 0', JSON.stringify(attemptsSeen) === JSON.stringify([2, 1]), `actionbars observed for attempts=${JSON.stringify(attemptsSeen)} remaining=${JSON.stringify([2, 1, 0])}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const x of [a, b]) { try { if (x && !x.closed) { x.client.end('cleanup'); } } catch (_) {} }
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
