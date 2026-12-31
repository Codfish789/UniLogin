'use strict';
// Shared raw-client helpers for UniLogin 1.16.5-Fabric retrofit E2E.
const net = require('net');
const fs = require('fs');
const crypto = require('crypto');
const mc = require('minecraft-protocol');

const opt = {
  host: '127.0.0.1', port: 25580, rconPort: 25581, rconPass: process.env.RCON_PASSWORD || '',
  cfgPath: process.env.UNILOGIN_TEST_CONFIG,
  phase: 'actionbar', user: '', pw: process.env.UNILOGIN_TEST_PASSWORD || ('T' + crypto.randomBytes(10).toString('hex') + '!'), newPw: process.env.UNILOGIN_TEST_NEW_PASSWORD || ('T' + crypto.randomBytes(10).toString('hex') + '!'), out: null,
};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) {
    const eq = a.indexOf('=');
    if (eq > 0) { const k = a.slice(2, eq); opt[k] = a.slice(eq + 1); if (k === 'port' || k === 'rconPort') opt[k] = Number(opt[k]); }
    else { const k = a.slice(2); const v = process.argv[i + 1]; opt[k] = v; i++; if (k === 'port' || k === 'rconPort') opt[k] = Number(v); }
  }
}

const sleep = ms => new Promise(r => setTimeout(r, ms));
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');
const AAD_LABEL = Buffer.from('unilogin:auth:v1', 'ascii');
const T = { CHALLENGE: 1, MODE_STATE: 2, OPEN_GUI: 3, AUTH_RESULT: 4, KICK: 5, ERROR: 6, HELLO: 0x11, MODE_SWITCH: 0x12, AUTH_SUBMIT: 0x13 };
const RESULT = { 0: 'OK', 1: 'ERR_INVALID_PASSWORD', 2: 'ERR_NOT_REGISTERED', 3: 'ERR_ALREADY_REGISTERED', 4: 'ERR_PASSWORD_TOO_SHORT', 5: 'ERR_PASSWORD_TOO_LONG', 6: 'ERR_PASSWORD_CHARSET', 7: 'ERR_PASSWORD_EQUALS_USERNAME', 8: 'ERR_PASSWORD_WEAK', 10: 'ERR_USERNAME_MISMATCH', 11: 'ERR_RATE_LIMITED', 12: 'ERR_REQUEST_IN_FLIGHT', 13: 'ERR_SERVER_BUSY', 14: 'ERR_NONCE_INVALID', 15: 'ERR_NONCE_EXPIRED', 16: 'ERR_NONCE_REPLAYED', 17: 'ERR_DECRYPT_FAILED', 18: 'ERR_BAD_REQUEST', 19: 'ERR_UNSUPPORTED_ACTION', 20: 'ERR_ALREADY_AUTHENTICATED', 21: 'ERR_REGISTER_DISABLED', 22: 'ERR_REGISTER_IP_LIMIT', 23: 'ERR_ACCOUNT_TEMP_BANNED', 24: 'ERR_IP_TEMP_BANNED', 25: 'ERR_TOO_MANY_ATTEMPTS', 26: 'ERR_IDLE_TIMEOUT', 27: 'ERR_IDENTITY_CONFLICT', 28: 'ERR_STORAGE_UNAVAILABLE', 29: 'ERR_SHUTTING_DOWN', 30: 'ERR_PROTOCOL_VERSION', 31: 'ERR_PROTOCOL_VIOLATION', 32: 'ERR_ADMIN_DISCONNECT', 33: 'ERR_INTERNAL', 34: 'ERR_UNSUPPORTED_MESSAGE', 35: 'ERR_INVALID_STATE', 36: 'ERR_PREAUTH_DENIED', 37: 'ERR_LOGIN_DISABLED' };
const cn = c => RESULT[c] || ('UNKNOWN_' + c);
const u8 = n => Buffer.from([n & 0xff]);
const u16 = n => { const b = Buffer.alloc(2); b.writeUInt16BE(n & 0xffff); return b; };
const cat = (...ps) => Buffer.concat(ps);
const plainTextCache = new Map();
function plainText(raw) {
  if (raw == null) return '';
  if (typeof raw !== 'string') raw = JSON.stringify(raw);
  const hit = plainTextCache.get(raw);
  if (hit !== undefined) return hit;
  const walk = o => { if (o == null) return ''; if (typeof o === 'string') return o; if (Array.isArray(o)) return o.map(walk).join(' '); let s = typeof o.text === 'string' ? o.text : ''; if (typeof o.translate === 'string') { s += '[' + o.translate + ']'; if (Array.isArray(o.with)) for (const w of o.with) s += ' ' + walk(w); } if (Array.isArray(o.extra)) for (const e of o.extra) s += walk(e); return s; };
  let out;
  try { out = walk(JSON.parse(raw)); } catch (e) { out = String(raw); }
  if (plainTextCache.size < 5000) plainTextCache.set(raw, out);
  return out;
}
function offlineUuid(name) {
  const b = crypto.createHash('md5').update('OfflinePlayer:' + name, 'utf8').digest();
  b[6] = (b[6] & 0x0f) | 0x30; b[8] = (b[8] & 0x3f) | 0x80;
  const h = b.toString('hex');
  return h.slice(0, 8) + '-' + h.slice(8, 12) + '-' + h.slice(12, 16) + '-' + h.slice(16, 20) + '-' + h.slice(20);
}
function voidSpot(uuidStr) {
  const hex = uuidStr.replace(/-/g, '');
  const msb = BigInt('0x' + hex.slice(0, 16));
  const lsb = BigInt('0x' + hex.slice(16, 32));
  const h = msb ^ lsb;
  const ix = Number(h & 0x7FFn);
  const iz = Number((h >> 11n) & 0x7FFn);
  return { x: (ix - 1024) * 512 + 0.5, y: 100, z: (iz - 1024) * 512 + 0.5 };
}

// ------------------------------------------------------------------ RCON
let rconId = 2;
function rconOnce(cmd) {
  return new Promise((resolve, reject) => {
    const s = net.connect(opt.rconPort, opt.host); let buf = Buffer.alloc(0); let authed = false; const id = ++rconId;
    const mk = (rid, typ, body) => { const b = Buffer.concat([Buffer.from(body, 'utf8'), Buffer.from([0, 0])]); const out = Buffer.alloc(12 + b.length); out.writeInt32LE(8 + b.length, 0); out.writeInt32LE(rid, 4); out.writeInt32LE(typ, 8); b.copy(out, 12); return out; };
    const timer = setTimeout(() => { s.destroy(); reject(new Error('rcon timeout: ' + cmd)); }, 8000);
    s.on('connect', () => s.write(mk(1, 3, opt.rconPass)));
    s.on('data', d => {
      buf = Buffer.concat([buf, d]);
      while (buf.length >= 4) {
        const len = buf.readInt32LE(0); if (buf.length < 4 + len) break;
        const rid = buf.readInt32LE(4), typ = buf.readInt32LE(8);
        const txt = buf.subarray(12, 4 + len - 2).toString('utf8'); buf = buf.subarray(4 + len);
        if (!authed) { if (typ === 2) { if (rid === -1) { clearTimeout(timer); s.destroy(); reject(new Error('rcon auth failed')); return; } authed = true; s.write(mk(id, 2, cmd)); } continue; }
        if (typ === 0 && rid === id) { clearTimeout(timer); s.end(); resolve(txt); return; }
      }
    });
    s.on('error', e => { clearTimeout(timer); reject(e); });
  });
}
async function rcon(cmd, quiet) {
  const r = await rconOnce(cmd);
  if (!quiet) log('RCON ' + cmd + ' => ' + JSON.stringify(String(r).slice(0, 260)));
  return String(r);
}
async function rconQuiet(cmd) { return rconOnce(cmd); }

// ------------------------------------------------------------------ config helpers
function readCfg() { return JSON.parse(fs.readFileSync(opt.cfgPath, 'utf8')); }
async function setProtocol(patch, quiet) {
  const c = readCfg();
  for (const k of Object.keys(patch)) c.protocol[k] = patch[k];
  fs.writeFileSync(opt.cfgPath, JSON.stringify(c, null, 2) + '\n', 'utf8');
  const r = await rcon('unilogin reload', quiet);
  await sleep(450);
  return r;
}
async function restoreProtocol() {
  return setProtocol({ isolationMode: 'void', chatReminderDisplay: 'title', chatReminderIntervalSeconds: 10, authTimeoutSeconds: 60 }, true);
}

// ------------------------------------------------------------------ logging / steps
const steps = [];
const logLines = [];
function log(...a) { const s = `[${new Date().toISOString().slice(11, 23)}] ` + a.join(' '); console.log(s); logLines.push(s); }
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }

// ------------------------------------------------------------------ protocol wire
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
function parseS2C(wire) {
  if (wire.length < 8) throw new Error(`wire too short (${wire.length})`);
  const disc = wire[0], app = wire.subarray(1);
  if (!(disc >= 1 && disc <= 6)) throw new Error(`unexpected S2C discriminator 0x${disc.toString(16)}`);
  if (!app.subarray(0, 4).equals(MAGIC)) throw new Error('bad magic');
  const ver = app.readUInt16BE(4), type = app[6];
  if (ver !== 1) throw new Error(`protocolVersion ${ver} != 1`);
  if (type !== disc) throw new Error(`appFrame.type 0x${type.toString(16)} != discriminator 0x${disc.toString(16)}`);
  let o = 7; const need = n => { if (o + n > app.length) throw new Error('truncated msg 0x' + disc.toString(16)); };
  const m = { disc, wireLen: wire.length };
  if (disc === T.CHALLENGE) {
    need(16); m.nonce = Buffer.from(app.subarray(o, o + 16)); o += 16;
    need(2); const pl = app.readUInt16BE(o); o += 2; need(pl); m.rsaPublicKeyDer = Buffer.from(app.subarray(o, o + pl)); o += pl;
    need(9); m.defaultUiMode = app[o++]; m.challengeTtlSeconds = app.readUInt16BE(o); o += 2; m.authTimeoutSeconds = app.readUInt16BE(o); o += 2; m.remainingAttempts = app[o++]; m.minPasswordLength = app[o++]; m.maxPasswordLength = app[o++];
    need(2); const rl = app.readUInt16BE(o); o += 2; need(rl); m.whitelistRegex = app.subarray(o, o + rl).toString('utf8'); o += rl;
    need(2); const tl = app.readUInt16BE(o); o += 2; need(tl); m.title = app.subarray(o, o + tl).toString('utf8'); o += tl;
    need(2); const wl = app.readUInt16BE(o); o += 2; need(wl); m.welcome = app.subarray(o, o + wl).toString('utf8'); o += wl;
    m.kind = 'challenge';
  } else if (disc === T.MODE_STATE) { m.mode = app[7]; m.guiOpen = app[8]; m.reason = app[9]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(10); m.kind = 'modeState'; }
  else if (disc === T.OPEN_GUI) { m.form = app[7]; m.remainingAuthTimeoutSeconds = app.readUInt16BE(8); m.reason = app[10]; m.kind = 'openGui'; }
  else if (disc === T.AUTH_RESULT) { m.action = app[7]; m.requestId = app.readBigUInt64BE(8); m.code = app.readUInt16BE(16); m.remainingAttempts = app[18]; m.retryAfterMs = app.readUInt32BE(19); m.banRemainingMs = app.readBigUInt64BE(23); m.authMethod = app[31]; m.kind = 'authResult'; }
  else if (disc === T.KICK) { m.reason = app.readUInt16BE(7); m.banRemainingMs = app.readBigUInt64BE(9); m.kind = 'kick'; }
  else if (disc === T.ERROR) { m.code = app.readUInt16BE(7); m.serverProtocolVersion = app.readUInt16BE(9); m.retryAfterMs = app.readUInt32BE(11); m.kind = 'error'; }
  return m;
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
const ENTITY_SPAWN_NAMES = new Set(['spawn_entity', 'spawn_entity_living', 'named_entity_spawn', 'spawn_entity_painting', 'spawn_entity_experience_orb']);

function newMeta() { return { others: new Set(), self: null, teams: new Map(), objectives: new Map(), displays: new Array(19).fill(null), scores: new Map(), bossbars: new Map(), header: '', footer: '' }; }

function connect(username, label) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.16.5', auth: 'offline', hideErrors: true });
    const inbox = new Inbox(); const t0 = Date.now(); const clog = (...args) => log('[' + (label || username) + '] ' + args.join(' '));
    const conn = { client, inbox, username, label: label || username, t0, closed: false, lastChallenge: null, meta: newMeta(), pos: null, rotation: null, dim: null, gamemode: null, spawnPos: null, packetLog: [], endReason: null,
      sendWire(type, wire, note) { if (this.closed) throw new Error('closed'); clog(`C2S type=0x${type.toString(16)} wireLen=${wire.length} ${note || ''}`); client.write('custom_payload', { channel: CHANNEL, data: wire }); },
      chat(cmd) { clog(`C2S chat ${JSON.stringify(cmd)}`); client.chat(cmd); },
      settings(locale) { clog(`C2S settings locale=${locale}`); client.write('settings', { locale, viewDistance: 2, chatFlags: 0, chatColors: true, skinParts: 0, mainHand: 1 }); },
      sendLook(yaw, pitch) { clog(`C2S look yaw=${yaw} pitch=${pitch}`); client.write('look', { yaw, pitch, onGround: true }); },
      sendPosition(x, y, z) { clog(`C2S position ${x.toFixed(2)},${y.toFixed(2)},${z.toFixed(2)}`); client.write('position', { x, y, z, onGround: true }); },
      sendPositionLook(x, y, z, yaw, pitch) { clog(`C2S position_look ${x.toFixed(2)},${y.toFixed(2)},${z.toFixed(2)} yaw=${yaw} pitch=${pitch}`); client.write('position_look', { x, y, z, yaw, pitch, onGround: true }); },
      sendSpectate(uuid) { clog(`C2S spectate target=${uuid}`); client.write('spectate', { target: uuid }); },
      sendBlockDig(status, x, y, z, face) { clog(`C2S block_dig status=${status} @${x},${y},${z}`); client.write('block_dig', { status, location: { x, y, z }, face: face || 1 }); },
      sendBlockPlace(x, y, z, direction, hand) { clog(`C2S block_place @${x},${y},${z} dir=${direction || 1}`); client.write('block_place', { hand: hand || 0, location: { x, y, z }, direction: direction || 1, cursorX: 0.5, cursorY: 0.5, cursorZ: 0.5, insideBlock: false }); },
      sendUseItem(hand) { clog(`C2S use_item hand=${hand || 0}`); client.write('use_item', { hand: hand || 0 }); },
      close(reason) { if (this.closed) return; this.closed = true; try { client.end(reason || 'done'); } catch (_) { } } };
    let done = false; const timer = setTimeout(() => { if (!done) { done = true; reject(new Error('connect timeout ' + username)); try { client.end('timeout'); } catch (_) { } } }, 20000);
    client.on('packet', (data, meta) => {
      if (meta.state !== 'play') return;
      const n = meta.name; const ev = { t: Date.now() - t0, name: n };
      try {
        if (n === 'custom_payload') {
          if (data.channel !== CHANNEL) { conn.packetLog.push({ t: ev.t, name: n, channel: data.channel }); return; }
          const buf = Buffer.from(data.data || []); let m; try { m = parseS2C(buf); } catch (e) { clog(`S2C unilogin:auth PARSE-ERROR ${e.message}`); inbox.push({ kind: 'parseError', error: e.message, t: ev.t }); return; }
          m.t = ev.t; if (m.kind === 'challenge') conn.lastChallenge = m;
          conn.packetLog.push({ t: ev.t, name: 'unilogin:' + m.kind, wireLen: m.wireLen });
          clog(`S2C ${m.kind} wireLen=${m.wireLen} ${m.kind === 'challenge' ? `nonce=${m.nonce.toString('hex').slice(0, 12)}.. attempts=${m.remainingAttempts} ttl=${m.challengeTtlSeconds} timeout=${m.authTimeoutSeconds}` : m.kind === 'modeState' ? `mode=${m.mode} guiOpen=${m.guiOpen} reason=${m.reason} remaining=${m.remainingAuthTimeoutSeconds}` : m.kind === 'openGui' ? `form=${m.form} remaining=${m.remainingAuthTimeoutSeconds} reason=${m.reason}` : m.kind === 'authResult' ? `action=${m.action} code=${m.code}(${cn(m.code)}) remainingAttempts=${m.remainingAttempts} authMethod=${m.authMethod}` : m.kind === 'kick' ? `reason=${m.reason} banRemainingMs=${m.banRemainingMs}` : JSON.stringify(m).slice(0, 200)}`);
          inbox.push(m);
        } else if (n === 'chat') {
          const text = plainText(data.message);
          const ce = { kind: 'chat', text, position: data.position, sender: data.sender, raw: data.message, t: ev.t };
          inbox.push(ce); clog(`S2C chat(pos=${data.position}): ${text}`);
        } else if (n === 'title') {
          const te = { kind: 'title', action: data.action, text: (data.action === 0 || data.action === 1 || data.action === 2) ? plainText(data.text) : null, raw: (data.action === 0 || data.action === 1 || data.action === 2) ? data.text : null, fadeIn: data.fadeIn, stay: data.stay, fadeOut: data.fadeOut, t: ev.t };
          inbox.push(te); clog(`S2C title action=${data.action} text=${JSON.stringify(te.text)}${data.action === 3 ? ` fadeIn=${data.fadeIn} stay=${data.stay} fadeOut=${data.fadeOut}` : ''}`);
        } else if (n === 'player_info') {
          const action = String(data.action);
          const uuids = [];
          for (const d of data.data) {
            const id = String(d.uuid);
            uuids.push(id);
            if (action === 'add_player' || action === '0') { if (id === offlineUuid(conn.username) || (conn.meta.self && id === conn.meta.self)) conn.meta.self = id; else conn.meta.others.add(id); }
            else if (action === 'remove_player' || action === '4') { conn.meta.others.delete(id); }
          }
          inbox.push({ kind: 'playerInfo', action, uuids, t: ev.t }); clog(`S2C player_info action=${action} n=${uuids.length} uuids=${uuids.join('|').slice(0, 90)}`);
        } else if (n === 'teams') {
          const mode = Number(data.mode); const team = data.team;
          if (mode === 1) conn.meta.teams.delete(team);
          else {
            const cur = conn.meta.teams.get(team) || { players: new Set() };
            if (mode === 0 || mode === 2) { cur.name = data.name; cur.color = data.formatting; cur.prefix = data.prefix; cur.suffix = data.suffix; }
            if (mode === 0 || mode === 3) { for (const p of (data.players || [])) cur.players.add(p); }
            if (mode === 4) { for (const p of (data.players || [])) cur.players.delete(p); }
            conn.meta.teams.set(team, cur);
          }
          inbox.push({ kind: 'team', team, mode, t: ev.t }); clog(`S2C teams team=${team} mode=${mode} players=${(data.players || []).join(',').slice(0, 60)}`);
        } else if (n === 'scoreboard_objective') {
          const action = Number(data.action);
          if (action === 1) conn.meta.objectives.delete(data.name); else conn.meta.objectives.set(data.name, { display: data.displayText, type: data.type });
          if (action === 1) { for (const k of [...conn.meta.scores.keys()]) { if (k.startsWith(data.name + '|')) conn.meta.scores.delete(k); } }
          inbox.push({ kind: 'objective', name: data.name, action, t: ev.t }); clog(`S2C scoreboard_objective name=${data.name} action=${action}`);
        } else if (n === 'scoreboard_display_objective') {
          const slot = Number(data.position); const nm = data.name || null;
          conn.meta.displays[slot] = nm; inbox.push({ kind: 'display', slot, name: nm, t: ev.t }); clog(`S2C scoreboard_display slot=${slot} name=${nm}`);
        } else if (n === 'scoreboard_score') {
          const key = data.scoreName + '|' + data.itemName; const action = Number(data.action);
          if (action === 1) conn.meta.scores.delete(key); else conn.meta.scores.set(key, Number(data.value));
          inbox.push({ kind: 'score', key, action, value: data.value, t: ev.t }); clog(`S2C scoreboard_score item=${data.itemName} objective=${data.scoreName} action=${action} value=${data.value}`);
        } else if (n === 'boss_bar') {
          const action = Number(data.action); const uuid = String(data.entityUUID);
          if (action === 1) conn.meta.bossbars.delete(uuid); else { const cur = conn.meta.bossbars.get(uuid) || {}; cur.action = action; if (data.title != null) cur.title = plainText(data.title); if (data.color != null) cur.color = data.color; conn.meta.bossbars.set(uuid, cur); }
          inbox.push({ kind: 'bossbar', uuid, action, t: ev.t }); clog(`S2C boss_bar uuid=${uuid} action=${action} title=${data.title ? plainText(data.title) : ''}`);
        } else if (n === 'playerlist_header') {
          conn.meta.header = plainText(data.header); conn.meta.footer = plainText(data.footer);
          inbox.push({ kind: 'header', t: ev.t }); clog(`S2C playerlist_header header=${JSON.stringify(conn.meta.header).slice(0, 60)} footer=${JSON.stringify(conn.meta.footer).slice(0, 60)}`);
        } else if (n === 'respawn') {
          conn.dim = data.worldName; conn.gamemode = Number(data.gamemode); conn.pos = null;
          inbox.push({ kind: 'respawn', worldName: data.worldName, gamemode: conn.gamemode, dimension: data.dimension, t: ev.t }); clog(`S2C respawn world=${data.worldName} gamemode=${data.gamemode}`);
        } else if (n === 'join_game') {
          inbox.push({ kind: 'joinGame', t: ev.t });
        } else if (n === 'position' || n === 'position_look') {
          conn.pos = { x: data.x, y: data.y, z: data.z, yaw: data.yaw, pitch: data.pitch }; conn.rotation = [data.yaw, data.pitch];
          // 1.16.5 clientbound teleport packet is 'position' (x,y,z,yaw,pitch,flags,teleportId): a real
          // vanilla client answers every teleport with TeleportConfirmC2SPacket. Without it the server
          // keeps the player in teleportation state and ignores movement/look packets.
          if (data.teleportId !== undefined && data.teleportId >= 0) { try { client.write('teleport_confirm', { teleportId: data.teleportId }); clog(`C2S teleport_confirm id=${data.teleportId}`); } catch (e) { clog('teleport_confirm failed ' + e.message); } }
          inbox.push({ kind: 'position', look: n === 'position_look', x: data.x, y: data.y, z: data.z, yaw: data.yaw, pitch: data.pitch, t: ev.t });
        } else if (n === 'spawn_position') {
          conn.spawnPos = data.location; inbox.push({ kind: 'spawnPos', location: data.location, t: ev.t });
        } else if (n === 'map_chunk') {
          inbox.push({ kind: 'chunk', x: data.x, z: data.z, t: ev.t });
        } else if (n === 'update_light') {
          inbox.push({ kind: 'light', x: data.chunkX, z: data.chunkZ, t: ev.t });
        } else if (ENTITY_SPAWN_NAMES.has(n)) {
          inbox.push({ kind: 'spawn', packet: n, t: ev.t });
        } else if (n === 'world_border') {
          inbox.push({ kind: 'border', t: ev.t });
        } else if (n === 'update_view_position') {
          inbox.push({ kind: 'center', x: data.chunkX !== undefined ? data.chunkX : data.x, z: data.chunkZ !== undefined ? data.chunkZ : data.z, t: ev.t });
        } else if (n === 'block_change') {
          inbox.push({ kind: 'blockChange', x: data.location.x, y: data.location.y, z: data.location.z, blockId: data.blockId, t: ev.t });
        } else if (n === 'kick_disconnect' || n === 'disconnect') {
          const reason = plainText(data.reason || data.message || data); conn.endReason = reason;
          inbox.push({ kind: 'disconnect', reason, t: ev.t }); clog(`S2C ${n}: ${JSON.stringify(reason).slice(0, 240)}`);
        } else if (n === 'set_slot' || n === 'window_items' || n === 'held_item_slot') {
          inbox.push({ kind: 'inventory', packet: n, t: ev.t });
        }
      } catch (e) { clog('PACKET-HANDLER-ERROR ' + n + ': ' + (e && e.stack || e)); }
    });
    client.on('login', () => { if (!done) { done = true; clearTimeout(timer); clog(`EVENT login ${label || username} (play state)`); resolve(conn); } });
    client.on('error', e => { clog('CLIENT-ERROR ' + (e && (e.message || e))); inbox.push({ kind: 'error', error: String(e && (e.message || e)) }); if (!done) { done = true; clearTimeout(timer); reject(e instanceof Error ? e : new Error(String(e))); } });
    client.on('end', r => { conn.closed = true; conn.endReason = conn.endReason || (r || ''); inbox.push({ kind: 'end', reason: r || '' }); clog('EVENT end ' + (r || '')); });
  });
}

/** Connect attempt for duplicate-login probes: resolves {ok:false, reason} if rejected before play. */
function tryConnect(username, ms) {
  return new Promise((resolve) => {
    const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.16.5', auth: 'offline', hideErrors: true });
    let done = false; let reason = '';
    const finish = (ok) => { if (done) return; done = true; clearTimeout(timer); resolve({ ok, reason }); };
    const timer = setTimeout(() => { if (!done) { reason = reason || 'timeout'; } finish(false); try { client.end('probe-timeout'); } catch (_) { } }, ms || 8000);
    client.on('packet', (data, meta) => {
      log(`TRY-CONNECT ${username} packet state=${meta.state} name=${meta.name}`);
      if (meta.name === 'disconnect' || meta.name === 'kick_disconnect') {
        reason = plainText(data.reason || data.message || data);
        log(`TRY-CONNECT ${username} rejected (${meta.state}): ${JSON.stringify(reason).slice(0, 220)}`);
        finish(false);
      }
    });
    client.on('login', () => { log(`TRY-CONNECT ${username} accepted (play state)`); finish(true); });
    client.on('error', e => { log(`TRY-CONNECT ${username} client-error ${e && (e.message || e)}`); });
    client.on('end', r => { log(`TRY-CONNECT ${username} socket end ${r || ''}`); if (!done) setTimeout(() => { if (!done) { if (!reason) reason = 'end:' + (r || ''); finish(false); } }, 350); });
  });
}

// ------------------------------------------------------------------ wait helpers
function wt(conn, action, pred, ms, desc) { return conn.inbox.wait(e => e.kind === 'title' && e.action === action && (!pred || pred(e)), ms || 8000, desc || ('title action=' + action)); }
function waitChat(conn, matcher, ms, desc) {
  const pred = e => { if (e.kind !== 'chat') return false; if (typeof matcher === 'string') return e.text.includes(matcher); if (matcher instanceof RegExp) return matcher.test(e.text); return matcher(e); };
  return conn.inbox.wait(pred, ms || 8000, desc || ('chat ' + matcher));
}
function waitChallenge(conn, ms) { return conn.inbox.wait(e => e.kind === 'challenge', ms || 30000, 'Challenge'); }
function waitNewChallenge(conn, oldNonceHex, ms, fromSeq) { return conn.inbox.wait(e => e.kind === 'challenge' && e.nonce.toString('hex') !== oldNonceHex && e.seq > (fromSeq || 0), ms || 8000, 'rotated Challenge'); }
async function sendHelloChat(conn, locale, preferred) {
  const ch = await waitChallenge(conn);
  const wire = buildHello(locale || 'en_us', preferred === undefined ? 2 : preferred, '1.0.0');
  conn.sendWire(T.HELLO, wire, `locale=${locale || 'en_us'} preferredUiMode=${preferred === undefined ? 2 : preferred}`);
  const ms = await conn.inbox.wait(e => e.kind === 'modeState', 10000, 'ModeState after ClientHello');
  return { ch, ms };
}
async function switchToChat(conn) { conn.sendWire(T.MODE_SWITCH, buildModeSwitch(2), 'requestedMode=2 CHAT'); return conn.inbox.wait(e => e.kind === 'modeState' && e.mode === 2, 8000, 'ModeState(CHAT)'); }
async function submit(conn, challenge, action, username, password) {
  let ch = challenge || conn.lastChallenge;
  for (let i = 0; i < 4; i++) {
    if (!ch) ch = await waitChallenge(conn, 10000);
    const b = buildAuthSubmit(ch, action, username, password);
    conn.sendWire(T.AUTH_SUBMIT, b.wire, `action=${action} requestId=0x${b.requestId.toString(16)} (password not logged)`);
    const ev = await conn.inbox.wait(e => (e.kind === 'authResult' && e.requestId === b.requestId) || e.kind === 'error' || e.kind === 'disconnect', 20000, 'AuthResult');
    if (ev.kind === 'authResult' && [11, 12, 13].includes(ev.code)) { await sleep(Math.max(200, ev.retryAfterMs || 0) + 300); ch = conn.lastChallenge; continue; }
    if (ev.kind === 'authResult' && ev.code === 15) { ch = await waitChallenge(conn, 15000); continue; }
    return ev;
  }
  throw new Error('submit retries exhausted');
}
function parseNums(s) { return (String(s).match(/-?\d+(?:\.\d+)?/g) || []).map(Number); }
async function rconEntityPos(user) {
  const dimR = await rconQuiet(`data get entity ${user} Dimension`);
  const gmR = await rconQuiet(`data get entity ${user} playerGameType`);
  const posR = await rconQuiet(`data get entity ${user} Pos`);
  const rotR = await rconQuiet(`data get entity ${user} Rotation`);
  const dimM = /"([a-z0-9_.:-]+:[a-z0-9_./-]+)"/.exec(dimR);
  const gmM = /entity data:\s*(-?\d+)/.exec(gmR);
  const posM = /\[([^\]]+)\]/.exec(posR);
  const rotM = /\[([^\]]+)\]/.exec(rotR);
  const nums = posM ? parseNums(posM[1]) : [];
  const rot = rotM ? parseNums(rotM[1]) : [];
  const gm = gmM ? Number(gmM[1]) : NaN;
  return { dim: dimM ? dimM[1] : null, gamemode: gm, x: nums[0], y: nums[1], z: nums[2], yaw: rot[0], pitch: rot[1], rawDim: dimR.trim(), rawGm: gmR.trim(), rawPos: posR.trim(), rawRot: rotR.trim() };
}
function metaSnap(c) {
  return { others: [...c.meta.others].sort(), teams: [...c.meta.teams.keys()].sort(), objectives: [...c.meta.objectives.keys()].sort(), displays: c.meta.displays.map((v, i) => v ? i + ':' + v : null).filter(Boolean), scores: [...c.meta.scores.entries()].map(([k, v]) => k + '=' + v).sort(), bossbars: [...c.meta.bossbars.keys()].sort(), header: c.meta.header, footer: c.meta.footer };
}
function isVoidSpotNear(x, z, spot, tol) { return Math.abs(x - spot.x) <= (tol || 0.5) && Math.abs(z - spot.z) <= (tol || 0.5); }
async function rconIfBlock(x, y, z, block) { const r = await rconQuiet(`execute if block ${x} ${y} ${z} ${block}`); return /Test passed/i.test(r) || /passed/i.test(r); }

module.exports = { opt, sleep, log, step, steps, logLines, rcon, rconQuiet, setProtocol, restoreProtocol, connect, tryConnect, wt, waitChat, waitChallenge, waitNewChallenge, sendHelloChat, switchToChat, submit, offlineUuid, voidSpot, plainText, metaSnap, rconEntityPos, parseNums, isVoidSpotNear, rconIfBlock, Inbox, T, cn, ENTITY_SPAWN_NAMES };
