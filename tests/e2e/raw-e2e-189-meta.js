#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge retrofit security/meta raw E2E (real Forge 1.8.9 dedicated server).
 *
 * Stateful raw client model verifies the locked-player metadata privacy baseline:
 *  - locked (unauthenticated) player only sees themself in Tab; Teams / Scoreboard
 *    objectives+scores / display slots / Tab header-footer are 0/empty; other players'
 *    chat, join/leave broadcasts and death messages are hidden; C18 spectate denied;
 *    C07 at negative coordinates still dropped + S23 resync;
 *  - authenticated OTHER keeps chatting / stays online; RCON scoreboard/team state exists
 *    server-side and is hidden from the locked target;
 *  - after /register (auth) the target receives restored PlayerList + Team + Scoreboard
 *    (objective/score/display) and other chat; C07 no longer resynced;
 *  - /logout actively clears Tab(others)/Team/Scoreboard/display/header again;
 *  - /l <pw> alias re-login restores them once more;
 *  - pre-login duplicate guard: same-name (and lower-case variant) new connection is refused
 *    while the old session stays online; reconnect after old leaves works.
 *
 * Requires: --user, --otherUser, --password and RCON --rconPort/--rconPassword.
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
  label: args.label || 'meta189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('MTG' + Date.now().toString(36).toUpperCase().slice(-5)),
  otherUser: args.otherUser || ('MOT' + Date.now().toString(36).toUpperCase().slice(-5)),
  victimUser: args.victimUser || ('VIC' + Date.now().toString(36).toUpperCase().slice(-5)),
  joinerUser: args.joinerUser || ('JON' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('Mta' + crypto.randomBytes(5).toString('hex') + '!A'),
  rconPort: Number(args.rconPort || 25592), rconPassword: args.rconPassword || '',
  timeoutMs: Number(args.timeout || 180000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
fs.mkdirSync(opt.logDir, { recursive: true }); fs.mkdirSync(opt.outDir, { recursive: true });
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
// task-130: C03 "flying" flood during /logout and re-login (deadlock regression). `flying` is
// C03PacketPlayer with no position change, so it only stresses PacketThreadUtil scheduling.
function startC03Flood(st, ms) {
  let sent = 0;
  const timer = setInterval(() => {
    try { if (!st.closed) { st.client.write('flying', { onGround: true }); sent++; } } catch (_) {}
  }, 3);
  setTimeout(() => { clearInterval(timer); log(`C03 flood done: sent=${sent}`); }, ms);
  return timer;
}
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');

function plain(component) {
  try {
    let c = component; if (typeof c === 'string') c = JSON.parse(c);
    if (Array.isArray(c)) return c.map(plain).join('');
    if (typeof c !== 'object' || c === null) return String(c);
    if (c.translate) {
      const args = (c.with || []).map(plain).join(' ');
      return args.length ? args : String(c.translate);
    }
    let s = typeof c.text === 'string' ? c.text : '';
    if (c.extra) s += c.extra.map(plain).join('');
    return s;
  } catch (_) { return String(component || ''); }
}
function rawText(component) { return typeof component === 'string' ? component : JSON.stringify(component); }

// ---------------------------------------------------------------- RCON
function rcon(cmd) {
  return new Promise((resolve) => {
    if (!opt.rconPassword) { resolve(''); return; }
    const sock = net.connect(opt.rconPort, opt.host);
    let buf = Buffer.alloc(0), authed = false, done = false;
    const finish = (v) => { if (done) return; done = true; try { sock.end(); } catch (_) {} resolve(v); };
    const timer = setTimeout(() => finish(''), 5000);
    let id = 100;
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
        if (!authed) {
          if (type === 2) { authed = true; sock.write(packet(2, cmd)); }
          else finish('');
        } else if (type === 0 || type === 2) {
          clearTimeout(timer); finish(text);
        }
      }
    });
    sock.on('error', () => { clearTimeout(timer); finish(''); });
  });
}

// ---------------------------------------------------------------- raw client with stateful metadata model
function newModel(client, username) {
  return {
    client, username, frames: [], chats: [], actionbars: [], titles: [], blockChanges: [], positions: [],
    kicks: [], errors: [], closed: false, loggedIn: false,
    tab: new Map(), teams: new Set(), objectives: new Set(), display: [null, null, null], scores: new Map(),
    header: '', footer: '', metaPackets: 0,
  };
}
function attachModel(st) {
  const client = st.client;
  client.on('login', () => { st.loggedIn = true; });
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data); if (!w.subarray(1, 5).equals(MAGIC) || w[0] > 6) return;
        const f = { kind: w[0], wireLen: w.length };
        if (f.kind === 1) { f.authTimeoutSeconds = w.readUInt16BE(28); f.nonce = w.subarray(8, 24); }
        if (f.kind === 5) f.reason = w.readUInt16BE(8);
        st.frames.push(f);
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position;
        const text = plain(data.message), raw = rawText(data.message), at = Date.now();
        if (pos === 2) st.actionbars.push({ text, raw, at });
        else { st.chats.push({ text, raw, pos, at }); if (/^MTG|^MT/.test(st.username)) log(`${st.username} chat(pos=${pos}): ${JSON.stringify(text).slice(0, 120)}`); }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, at: Date.now() });
      } else if (meta.name === 'block_change') {
        st.blockChanges.push({ loc: data.location, type: data.type, at: Date.now() });
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data);
      } else if (meta.name === 'position') {
        st.positions.push({ x: data.x, y: data.y, z: data.z, at: Date.now() });
      } else if (meta.name === 'player_info') {
        st.metaPackets++;
        for (const e of (data.data || [])) {
          const u = String(e.uuid || '').toLowerCase();
          if (data.action === 'remove_player') st.tab.delete(u);
          else if (data.action === 'add_player') st.tab.set(u, e.name || st.tab.get(u) || '');
        }
      } else if (meta.name === 'scoreboard_team') {
        st.metaPackets++;
        const name = String(data.team || data.name || '');
        log(`${st.username} scoreboard_team ${JSON.stringify(data).slice(0, 160)}`);
        if (data.mode === 1) st.teams.delete(name); else if (data.mode === 0 || data.mode === 2) st.teams.add(name);
      } else if (meta.name === 'scoreboard_objective') {
        st.metaPackets++;
        if (data.action === 1) st.objectives.delete(data.name); else st.objectives.add(data.name);
      } else if (meta.name === 'scoreboard_display_objective') {
        st.metaPackets++;
        const slot = data.position;
        if (slot >= 0 && slot < 3) st.display[slot] = (data.name === undefined || data.name === null || data.name === '') ? null : data.name;
      } else if (meta.name === 'scoreboard_score') {
        st.metaPackets++;
        const key = String(data.scoreName || '') + '|' + String(data.itemName || '');
        if (data.action === 1) st.scores.delete(key); else st.scores.set(key, data.value);
      } else if (meta.name === 'playerlist_header') {
        st.metaPackets++;
        st.header = plain(data.header || ''); st.footer = plain(data.footer || '');
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => { st.errors.push(String(e && e.message || e)); });
  client.on('end', r => { st.closed = true; });
  return st;
}
async function connect(username, hello) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = attachModel(newModel(client, username));
  await sleep(1400);
  if (hello) {
    const ch = await waitFor(() => st.frames.find(f => f.kind === 1), 12000, 'Challenge ' + username);
    const l = Buffer.from('en_us'), v = Buffer.from('1.0.0');
    const pkt = Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([2, v.length]), v]);
    client.write('custom_payload', { channel: CHANNEL, data: pkt });
    await waitFor(() => st.frames.some(f => f.kind === 2), 5000, 'ModeState ' + username);
    return { st, challenge: ch };
  }
  return { st, challenge: null };
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
function selfUuidOf(st, name) { for (const [u, n] of st.tab) if (String(n).toLowerCase() === name.toLowerCase()) return u; return null; }
function metaEmpty(st) { return st.teams.size === 0 && st.objectives.size === 0 && st.display.every(x => !x) && st.scores.size === 0 && st.header === '' && st.footer === ''; }
function metaSummary(st) { return `tab=${JSON.stringify(Array.from(st.tab.values()))} teams=${JSON.stringify(Array.from(st.teams))} objectives=${JSON.stringify(Array.from(st.objectives))} display=${JSON.stringify(st.display)} scores=${JSON.stringify(Array.from(st.scores.entries()))} header=${JSON.stringify(st.header)} footer=${JSON.stringify(st.footer)}`; }
function nonUniChats(st) { return st.chats.filter(c => !/\[UniLogin\]/.test(c.text)); }

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, otherUser: opt.otherUser, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 retrofit metadata/dup raw E2E === label=${opt.label} user=${opt.user} other=${opt.otherUser} rcon=${opt.rconPort}`);
  let other = null, target = null, victim = null;
  try {
    // negative world spawn for deterministic negative-coordinate resync (best-effort via RCON).
    const sw = await rcon('setworldspawn -8 80 -8');
    log('RCON setworldspawn -> ' + JSON.stringify(sw));

    // ---------- OTHER: authenticated player (stays online)
    const o = await connect(opt.otherUser, true);
    other = o.st;
    await waitFor(() => other.titles.some(x => x.action === 0), 8000, 'OTHER title');
    let cm = other.chats.length;
    other.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => other.chats.length > cm, 10000, 'OTHER register reply');
    await waitFor(() => other.titles.some(x => x.action === 3 || x.action === 4), 6000, 'OTHER CLEAR');
    await sleep(500);
    const otherUuid = selfUuidOf(other, opt.otherUser);
    step('OTHER registered via /register, authenticated & visible to self', !!otherUuid && /Registration successful|注册成功/i.test(other.chats[cm].text), `uuid=${otherUuid} reply=${JSON.stringify(other.chats[cm].text).slice(0, 100)}`);

    // server-side Team + Scoreboard + display state (global, not target-specific)
    for (const c of ['scoreboard teams add red', 'scoreboard teams join red ' + opt.otherUser, 'scoreboard teams option red color red',
      'scoreboard objectives add sidebar dummy', 'scoreboard players set ' + opt.otherUser + ' sidebar 7',
      'scoreboard objectives setdisplay sidebar sidebar', 'scoreboard objectives add list dummy']) {
      const r = await rcon(c); log(`RCON ${c} -> ${JSON.stringify(String(r).slice(0, 80))}`);
    }

    // ---------- TARGET joins locked (with ClientHello CHAT so the reminder title/actionbar are active)
    const t = await connect(opt.user, true);
    target = t.st;
    await waitFor(() => { const self = selfUuidOf(target, opt.user); return self && target.tab.size >= 1 && target.actionbars.length >= 1; }, 9000, 'TARGET locked state');
    await sleep(900);
    const selfUuid = selfUuidOf(target, opt.user);
    step('TARGET locked: Tab contains ONLY self (0 other players)',!!selfUuid && target.tab.size === 1 && String(target.tab.get(selfUuid)).toLowerCase() === opt.user.toLowerCase(), metaSummary(target));
    step('TARGET locked: initial metadata empty (0 teams / 0 objectives / display empty / 0 scores / empty header+footer)', metaEmpty(target), metaSummary(target));
    step('TARGET locked: no other-player chat / join-leave / system chat delivered (only UniLogin guide)', nonUniChats(target).length === 0 && target.chats.every(c => /\[UniLogin\]/.test(c.text)), `chats=${JSON.stringify(target.chats.map(c => c.text))}`);

    // C18 spectate must be denied (no teleport position packet)
    const posMark = target.positions.length;
    target.client.write('spectate', { target: otherUuid });
    await sleep(900);
    step('TARGET locked: C18 spectate denied (no teleport/position packet)', target.positions.length === posMark && !target.closed, `positionsBefore=${posMark} after=${target.positions.length}`);

    // locked C07 at negative coordinates -> dropped + S23 resync
    const pos = target.positions.length ? target.positions[target.positions.length - 1] : { x: 8.5, y: 68, z: 120.5 };
    const bx = Math.floor(pos.x) - 2, by = Math.floor(pos.y) - 1, bz = Math.floor(pos.z) - 2;
    const bcMark = target.blockChanges.length;
    target.client.write('block_dig', { status: 0, location: { x: bx, y: by, z: bz }, face: 1 });
    let rs = null;
    try { rs = await waitFor(() => target.blockChanges.slice(bcMark).find(b => b.loc && b.loc.x === bx && b.loc.y === by && b.loc.z === bz), 4000, 'negative coord S23 resync'); } catch (_) {}
    step('TARGET locked: C07 at negative coords dropped + S23 resync', !!rs && (bx < 0 || bz < 0), `playerPos=(${pos.x},${pos.y},${pos.z}) dig=(${bx},${by},${bz}) resync=${JSON.stringify(rs && rs.loc)}`);

    // OTHER chat hidden from locked target
    let targetChatMark = target.chats.length;
    other.client.write('chat', { message: 'hello-while-locked-secret' });
    await sleep(900);
    step('TARGET locked: OTHER chat message hidden', target.chats.length === targetChatMark && !target.chats.some(c => /hello-while-locked-secret/.test(c.text)), `chats=${JSON.stringify(target.chats.map(c => c.text))}`);

    // join/leave broadcasts hidden from locked target
    targetChatMark = target.chats.length;
    const jc = mc.createClient({ host: opt.host, port: opt.port, username: opt.joinerUser, version: '1.8.9', auth: 'offline', hideErrors: true });
    let joinerClosed = false; jc.on('end', () => { joinerClosed = true; }); jc.on('error', () => {});
    await sleep(1600); jc.end('bye'); await sleep(1000);
    step('TARGET locked: other player join/leave broadcasts hidden', target.chats.length === targetChatMark && joinerClosed, `chatsAdded=${target.chats.length - targetChatMark} joinerClosed=${joinerClosed}`);

    // death message hidden from locked target (VICTIM registers then is killed via RCON)
    targetChatMark = target.chats.length;
    const v = await connect(opt.victimUser, true);
    victim = v.st;
    await waitFor(() => victim.titles.some(x => x.action === 0), 8000, 'VICTIM title');
    cm = victim.chats.length;
    victim.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => victim.chats.length > cm, 10000, 'VICTIM register');
    await sleep(500);
    const killResp = await rcon('kill ' + opt.victimUser);
    log('RCON kill -> ' + JSON.stringify(String(killResp).slice(0, 100)));
    await sleep(1000);
    step('TARGET locked: death message hidden (kill broadcast dropped)', target.chats.length === targetChatMark && !target.chats.some(c => /died|slain|被杀|死亡/i.test(c.text)), `chatsAdded=${target.chats.length - targetChatMark}`);
    try { victim.client.end('done'); } catch (_) {}

    // ---------- TARGET authenticates via /register -> active restore
    cm = target.chats.length;
    target.client.write('chat', { message: '/register ' + opt.password + ' ' + opt.password });
    await waitFor(() => target.chats.length > cm, 10000, 'TARGET register reply');
    step('TARGET /register -> green success line', /Registration successful|注册成功/i.test(target.chats[cm].text) && /"color":"green"/.test(target.chats[cm].raw), `text=${JSON.stringify(target.chats[cm].text)}`);
    try { await waitFor(() => target.teams.has('red') && target.objectives.has('sidebar') && target.display[1] === 'sidebar' && target.tab.size >= 2, 5000, 'metadata restore after auth'); } catch (_) {}
    const tabNamesAfter = Array.from(target.tab.values()).map(s => String(s).toLowerCase());
    step('AUTH restore: Tab shows other players again (self + OTHER)', target.tab.size >= 2 && tabNamesAfter.includes(opt.otherUser.toLowerCase()) && tabNamesAfter.includes(opt.user.toLowerCase()), metaSummary(target));
    step('AUTH restore: Team + Scoreboard objective/score/display restored', target.teams.has('red') && target.objectives.has('sidebar') && target.display[1] === 'sidebar' && Array.from(target.scores.keys()).some(k => k.includes(opt.otherUser) && k.includes('sidebar')), metaSummary(target));
    step('AUTH restore: display slots show sidebar; header/footer stay empty', target.display[1] === 'sidebar' && target.header === '' && target.footer === '', `display=${JSON.stringify(target.display)} header=${JSON.stringify(target.header)}`);

    // OTHER chat now visible after auth
    cm = target.chats.length;
    other.client.write('chat', { message: 'visible-after-auth-ok' });
    await waitFor(() => target.chats.slice(cm).some(c => /visible-after-auth-ok/.test(c.text)), 4000, 'post-auth chat');
    step('AUTH: OTHER chat messages visible again', true, 'received visible-after-auth-ok');

    // authenticated: C07 at the same coordinates is no longer dropped/resynced
    const authBcMark = target.blockChanges.length;
    target.client.write('block_dig', { status: 0, location: { x: bx, y: by, z: bz }, face: 1 });
    await sleep(900);
    const authRs = target.blockChanges.slice(authBcMark).find(b => b.loc && b.loc.x === bx && b.loc.y === by && b.loc.z === bz);
    step('AUTH: same C07 no longer intercepted (no forced resync for that coord)', !authRs, `resyncAfterAuth=${JSON.stringify(authRs || null)}`);

    // ---------- /logout: single line + active clear of PlayerList(others)/Team/Scoreboard/header + title Login
    cm = target.chats.length;
    target.client.write('chat', { message: '/logout' });
    startC03Flood(target, 1500);
    await waitFor(() => target.chats.length > cm, 6000, '/logout reply');
    await sleep(700);
    const logoutLines = target.chats.slice(cm);
    step('LOGOUT: exactly one short chat line with [Window login]', logoutLines.length === 1 && /Logged out\.|\u5df2\u767b\u51fa/.test(logoutLines[0].text) && /Window login|\u7a97\u53e3\u767b\u5f55/.test(logoutLines[0].text), `lines=${JSON.stringify(logoutLines.map(c => c.text))}`);
    step('LOGOUT: Tab back to self-only (others actively removed)', target.tab.size === 1 && selfUuidOf(target, opt.user) !== null, metaSummary(target));
    step('LOGOUT: Team/Scoreboard/display/header actively cleared on client', metaEmpty(target), metaSummary(target));
    await waitFor(() => target.titles.some(x => x.action === 0 && /Login/.test(plain(x.text))), 5000, 'Login title after logout');
    step('LOGOUT: persistent [ Login ] title shown again', target.titles.some(x => x.action === 0 && /Login/.test(plain(x.text))), 'Login title');

    // ---------- re-login with alias /l -> restore again
    cm = target.chats.length;
    target.client.write('chat', { message: '/l ' + opt.password });
    startC03Flood(target, 1500);
    await waitFor(() => target.chats.length > cm, 10000, '/l reply');
    step('RE-LOGIN /l alias -> green success', /Login successful|\u767b\u5f55\u6210\u529f/.test(target.chats[cm].text) && /"color":"green"/.test(target.chats[cm].raw), `text=${JSON.stringify(target.chats[cm].text)}`);
    try { await waitFor(() => target.teams.has('red') && target.objectives.has('sidebar') && target.display[1] === 'sidebar' && target.tab.size >= 2, 5000, 'metadata restore after /l'); } catch (_) {}
    step('RE-LOGIN restore: PlayerList + Team + Scoreboard/display restored again', target.tab.size >= 2 && target.teams.has('red') && target.objectives.has('sidebar') && target.display[1] === 'sidebar', metaSummary(target));

    // ---------- pre-login duplicate guard: same name + lowercase variant refused, old session preserved
    async function tryDup(name) {
      const d = attachModel(newModel(mc.createClient({ host: opt.host, port: opt.port, username: name, version: '1.8.9', auth: 'offline', hideErrors: true }), name));
      await sleep(2600);
      const logged = d.loggedIn || d.positions.length > 0 || d.frames.length > 0;
      const denied = !logged && (d.closed || d.kicks.length > 0 || d.errors.length > 0);
      const detail = `logged=${logged} closed=${d.closed} positions=${d.positions.length} frames=${d.frames.length} kicks=${d.kicks.length} errors=${JSON.stringify(d.errors).slice(0, 120)}`;
      try { d.client.end('dupdone'); } catch (_) {}
      return { denied, detail };
    }
    const oldChatMark = target.chats.length;
    const d1 = await tryDup(opt.otherUser);
    step('DUP: same-name new connection refused while old session online', d1.denied, d1.detail);
    const d2 = await tryDup(opt.otherUser.toLowerCase());
    step('DUP: lower-case name variant refused while old session online', d2.denied, d2.detail);
    other.client.write('chat', { message: 'old-session-still-alive' });
    let oldAlive = false;
    try { await waitFor(() => target.chats.slice(oldChatMark).some(c => /old-session-still-alive/.test(c.text)), 3000, 'old OTHER still alive'); oldAlive = true; } catch (_) {}
    step('DUP: OLD session preserved & still able to chat after refused duplicates', oldAlive && !other.closed, `oldClosed=${other.closed}`);

    // after OLD OTHER leaves, a normal reconnect with the same name succeeds
    other.client.end('done'); await sleep(1800);
    const recon = await connect(opt.otherUser, true);
    step('DUP: normal reconnect after old session left succeeds', !!recon.challenge && recon.st.frames.some(f => f.kind === 2), `frames=${JSON.stringify(recon.st.frames.map(f => f.kind))}`);
    try { recon.st.client.end('done'); } catch (_) {}
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const x of [other, target, victim]) { try { if (x && !x.closed) x.client.end('cleanup'); } catch (_) {} }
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
