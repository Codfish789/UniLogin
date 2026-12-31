#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.11.2-Forge raw Meta/Dup/Leave/Death E2E (protocol 316, vanilla-style clients).
 * Stateful model: locked Tab self-only + 0 objectives/teams/scores/display; other chat,
 * RCON say, join/leave and death messages hidden; auth restores PlayerList + Team + Scoreboard;
 * /logout actively clears them; re-login restores; duplicate-name (case-insensitive) login is
 * refused while the old session (authenticated or locked) stays connected; normal reconnect
 * after the old session ends is allowed.
 */
const mc = require('minecraft-protocol');
const fs = require('fs');
const path = require('path');
const net = require('net');
const crypto = require('crypto');

const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const opt = {
  label: args.label || 'meta1112', host: args.host || '127.0.0.1', port: Number(args.port || 25797),
  rconPort: Number(args.rconPort || 25798), rconPassword: args.rconPassword || 'unilogin-smoke-1112',
  timeoutMs: Number(args.timeout || 180000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const logFile = path.join(opt.logDir, `client-${opt.label}-${RUN_ID}.log`);
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
fs.mkdirSync(opt.logDir, { recursive: true }); fs.mkdirSync(opt.outDir, { recursive: true });
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); try { fs.writeFileSync(logFile, lines.join('\n') + '\n'); } catch (_) {} }
const sleep = ms => new Promise(r => setTimeout(r, ms));
function plain(component) {
  try {
    let c = component; if (typeof c === 'string') c = JSON.parse(c);
    if (Array.isArray(c)) return c.map(plain).join('');
    if (typeof c !== 'object' || c === null) return String(c);
    let s = typeof c.text === 'string' ? c.text : '';
    if (typeof c.translate === 'string') {
      const args = c.with || c.using || [];
      s += '[' + c.translate + '] ' + args.map(plain).join(' ');
    }
    if (c.extra) s += c.extra.map(plain).join('');
    return s;
  } catch (_) { return String(component || ''); }
}
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }
async function waitFor(pred, ms, desc) { const end = Date.now() + ms; while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); } throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`); }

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

function newModel() {
  return { tab: new Map(), objectives: new Map(), display: [null, null, null], teams: new Map(), scores: new Map(), header: '', footer: '', chats: [], titles: [], actionbars: [], kicks: [], blockChanges: [], position: null, errors: [], closed: false };
}
function tabNames(m) { return [...m.tab.values()].sort(); }
function snap(m) { return `tab=${JSON.stringify(tabNames(m))} objectives=${JSON.stringify([...m.objectives.keys()])} display=${JSON.stringify(m.display)} teams=${JSON.stringify([...m.teams.keys()].map(k => [k, [...m.teams.get(k)].sort()]))} scores=${JSON.stringify([...m.scores.entries()])} header=${JSON.stringify(m.header)} footer=${JSON.stringify(m.footer)}`; }
function isCleanLocked(m) {
  const tn = tabNames(m);
  return tn.length === 1 && m.objectives.size === 0 && m.teams.size === 0 && m.scores.size === 0 && m.display.every(x => x === null || x === '') && m.header === '' && m.footer === '';
}
function attach(m, client) {
  client.on('packet', (data, meta) => {
    try {
      const n = meta.name;
      if (n === 'player_info') {
        const act = data.action, arr = data.data || [];
        for (const it of arr) {
          if (act === 'add_player') m.tab.set(it.uuid, it.name || (it.displayName && plain(it.displayName)) || it.uuid);
          else if (act === 'remove_player') m.tab.delete(it.uuid || it.name);
          else if (act === 'update_display_name' && m.tab.has(it.uuid)) m.tab.set(it.uuid, plain(it.displayName));
        }
        log(`S2C player_info action=${act} -> tab=${JSON.stringify(tabNames(m))}`);
      } else if (n === 'teams') {
        const mode = Number(data.mode); const t = data.team;
        if (!m.teams.has(t)) m.teams.set(t, new Set());
        if (mode === 0 || mode === 2) { /* create/update */ if (data.players) for (const p of data.players) m.teams.get(t).add(p); }
        if (mode === 1) m.teams.delete(t);
        if (mode === 3 && data.players) for (const p of data.players) m.teams.get(t).add(p);
        if (mode === 4 && data.players) for (const p of data.players) m.teams.get(t).delete(p);
        log(`S2C teams mode=${mode} team=${t} players=${JSON.stringify(data.players || [])} -> teams=${JSON.stringify([...m.teams.keys()])}`);
      } else if (n === 'scoreboard_objective') {
        const act = Number(data.action); if (act === 1) m.objectives.delete(data.name); else m.objectives.set(data.name, data.displayText || '');
        log(`S2C objective action=${act} name=${data.name} display=${JSON.stringify(data.displayText || '')} -> objectives=${JSON.stringify([...m.objectives.keys()])}`);
      } else if (n === 'scoreboard_display_objective') {
        m.display[Number(data.position)] = data.name || null; log(`S2C display pos=${data.position} name=${JSON.stringify(data.name || '')} -> display=${JSON.stringify(m.display)}`);
      } else if (n === 'scoreboard_score') {
        const act = Number(data.action);
        if (act === 1) { for (const k of [...m.scores.keys()]) if (k.endsWith('/' + data.itemName)) m.scores.delete(k); }
        else m.scores.set(data.scoreName + '/' + data.itemName, data.value);
        log(`S2C score action=${data.action} item=${data.itemName} obj=${data.scoreName || ''} value=${data.value} -> scores=${JSON.stringify([...m.scores.entries()])}`);
      } else if (n === 'player_list_header_footer') {
        m.header = data.header === undefined ? '' : plain(data.header); m.footer = data.footer === undefined ? '' : plain(data.footer);
        log(`S2C header_footer header=${JSON.stringify(m.header)} footer=${JSON.stringify(m.footer)}`);
      } else if (n === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos === 2) m.actionbars.push({ text, at: Date.now() }); else m.chats.push({ text, pos, at: Date.now() });
        log(`S2C chat(pos=${pos}): ` + text);
      } else if (n === 'title') {
        const t = { action: Number(data.action), text: data.text === undefined ? '' : plain(data.text), at: Date.now() };
        m.titles.push(t); if (t.action === 2 && t.text) m.actionbars.push({ text: t.text, at: Date.now() });
        log(`S2C title action=${t.action} text=${JSON.stringify(t.text)}`);
      } else if (n === 'block_change') {
        m.blockChanges.push({ loc: data.location, type: data.type, at: Date.now() });
      } else if (n === 'position' || n === 'position_look') {
        m.position = data;
      } else if (n === 'kick_disconnect' || n === 'disconnect') {
        m.kicks.push({ text: plain(data.reason), at: Date.now() }); log('S2C kick: ' + plain(data.reason));
      }
    } catch (e) { m.errors.push(String(e && e.message || e)); log('PACKET-ERROR ' + (e && e.message || e)); }
  });
  client.on('error', e => { m.errors.push(String(e && e.message || e)); log('CLIENT-ERROR ' + (e && e.message || e)); });
  client.on('end', () => { m.closed = true; });
  return m;
}
async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.11.2', auth: 'offline', hideErrors: true });
  const m = attach(newModel(), client);
  m.client = client; m.username = username;
  await sleep(1200);
  try { client.write('settings', { locale: 'en_us', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127, mainHand: 1 }); } catch (_) {}
  return m;
}
async function rconSay(text) { await rcon('say ' + text); }

let rec = { label: opt.label, host: opt.host, port: opt.port, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.11.2-Forge raw Meta E2E === port=${opt.port}`);
  const base = Date.now().toString(36).toUpperCase().slice(-6);
  const otherName = 'MetaOther' + base, targetName = 'MetaTarget' + base, joinName = 'MetaJoin' + base, vicName = 'MetaVictim' + base;
  const pw = 'E2ePass_1112!';
  let other = null, target = null, join = null, victim = null;
  try {
    await rcon('setworldspawn -8 80 -8');
    await rcon('time set 6000');
    await rcon('difficulty 1');
    await rcon('scoreboard objectives add uxobj dummy UXSidebar');
    await rcon('scoreboard objectives setdisplay sidebar uxobj');
    await rcon('scoreboard teams add uxred');

    // Other: authenticated player who chats and is in the team/scoreboard.
    other = await connect(otherName);
    await waitFor(() => other.chats.some(c => /register/i.test(c.text)) || other.titles.length > 0, 8000, 'other guide');
    await sleep(900);
    other.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => other.chats.some(c => /Registration successful/.test(c.text)), 8000, 'other registered');
    await rcon('scoreboard players set ' + otherName + ' uxobj 7');
    await rcon('scoreboard teams join uxred ' + otherName);
    await sleep(300);

    // Target: fresh vanilla client (no ClientHello -> nohello path); MUST start with 0 meta.
    target = await connect(targetName);
    await waitFor(() => target.titles.some(t => t.action === 0) && target.actionbars.length >= 1, 9000, 'target locked title/actionbar');
    await sleep(900);
    log('TARGET locked-initial: ' + snap(target));
    step('TARGET locked: Tab has only self (PlayerList other players hidden)', tabNames(target).length === 1 && tabNames(target)[0] === targetName, `tab=${JSON.stringify(tabNames(target))}`);
    step('TARGET locked: 0 objectives / 0 teams / 0 scores / empty display / empty header/footer', target.objectives.size === 0 && target.teams.size === 0 && target.scores.size === 0 && target.display.every(x => !x) && target.header === '' && target.footer === '', snap(target));
    step('TARGET locked: native title + actionbar still shown', target.titles.some(t => t.action === 0 && t.text === '[ Register ]') && target.actionbars.some(x => /Attempts left: 3/.test(x.text)), `title=${JSON.stringify(target.titles.find(t => t.action === 0)?.text)} ab=${JSON.stringify(target.actionbars[0]?.text)}`);

    // Hidden while locked: other player's chat, RCON say, join/leave, death message.
    let cmark = target.chats.length;
    other.client.write('chat', { message: 'other-locked-secret-' + base });
    await rconSay('LOCKED_RCON_SECRET_' + base);
    await sleep(600);
    step('TARGET locked: other player chat + RCON broadcast are hidden', !target.chats.slice(cmark).some(c => /other-locked-secret|LOCKED_RCON_SECRET/.test(c.text)), `chats=${JSON.stringify(target.chats.slice(cmark).map(c => c.text))}`);

    join = await connect(joinName);
    await sleep(700);
    step('TARGET locked: join message hidden + joiner not in Tab', !target.chats.some(c => /joined the game/.test(c.text) && c.text.includes(joinName)) && !tabNames(target).includes(joinName), `tab=${JSON.stringify(tabNames(target))}`);
    await rcon('kill ' + joinName);
    await sleep(700);
    step('TARGET locked: death message hidden', !target.chats.some(c => /MetaJoin|was killed|died|slain|shot|blew up|hit the ground/i.test(c.text)), `chats=${JSON.stringify(target.chats.map(c => c.text).slice(-4))}`);
    try { join.client.end('dead'); } catch (_) {}
    await sleep(600);
    step('TARGET locked: leave message hidden', !target.chats.some(c => c.text.includes('left the game')), '');
    log('TARGET locked-after: ' + snap(target));
    step('TARGET locked: meta still clean after other join/leave', isCleanLocked(target), snap(target));

    // Auth: /register -> meta restored (PlayerList, Team, Scoreboard, display) + chats visible.
    cmark = target.chats.length;
    await sleep(900);
    target.client.write('chat', { message: '/register ' + pw + ' ' + pw });
    await waitFor(() => target.chats.slice(cmark).some(c => /Registration successful/.test(c.text)), 8000, 'target registered');
    await sleep(700);
    log('TARGET auth: ' + snap(target));
    step('TARGET auth: PlayerList restored (self + other online)', tabNames(target).includes(otherName) && tabNames(target).includes(targetName), `tab=${JSON.stringify(tabNames(target))}`);
    step('TARGET auth: Team + members restored', target.teams.has('uxred') && target.teams.get('uxred').has(otherName), `teams=${JSON.stringify([...target.teams.keys()].map(k => [k, [...target.teams.get(k)]]))}`);
    step('TARGET auth: objective + score + sidebar display restored', target.objectives.has('uxobj') && target.scores.get('uxobj/' + otherName) === 7 && target.display[1] === 'uxobj', snap(target));
    cmark = target.chats.length;
    await rconSay('AUTH_RCON_VISIBLE_' + base);
    other.client.write('chat', { message: 'other-auth-visible-' + base });
    await waitFor(() => target.chats.slice(cmark).some(c => c.text.includes('AUTH_RCON_VISIBLE_' + base)) && target.chats.slice(cmark).some(c => c.text.includes('other-auth-visible-' + base)), 4000, 'auth-visible chats');
    step('TARGET auth: RCON + other-player chat visible again', true);
    step('TARGET auth: title/actionbar cleared + chat success only', target.titles.some(t => t.action === 4) && target.titles.some(t => t.action === 2 && t.text === '') && target.chats.some(c => /Registration successful/.test(c.text)), '');

    // /logout -> single line + active CLEAR of Team/Scoreboard/display/other player_info; re-shown Login title.
    cmark = target.chats.length; let tmark = target.titles.length; let abmark = target.actionbars.length;
    await sleep(900);
    target.client.write('chat', { message: '/logout' });
    await waitFor(() => target.chats.slice(cmark).some(c => /Logged out/.test(c.text)), 6000, 'logout line');
    await waitFor(() => isCleanLocked(target), 4000, 'logout meta clear');
    await waitFor(() => target.titles.slice(tmark).some(t => t.action === 0 && t.text === '[ Login ]') && target.actionbars.slice(abmark).some(x => /Attempts left: 3/.test(x.text)), 5000, 'logout Login title');
    log('TARGET logout: ' + snap(target));
    step('TARGET /logout: actively clears team/objective/score/display + removes others from Tab', isCleanLocked(target), snap(target));
    step('TARGET /logout: single logout line + Login title/actionbar re-shown', target.chats.slice(cmark).filter(c => c.pos !== 2).length === 1 && target.titles.slice(tmark).filter(t => t.action === 0).some(t => t.text === '[ Login ]'), `lines=${target.chats.slice(cmark).length}`);
    cmark = target.chats.length;
    await rconSay('AFTER_LOGOUT_SECRET_' + base);
    other.client.write('chat', { message: 'other-after-logout-secret-' + base });
    await sleep(600);
    step('TARGET relocked: RCON + other chat hidden again', !target.chats.slice(cmark).some(c => /AFTER_LOGOUT_SECRET|other-after-logout-secret/.test(c.text)), '');

    // Re-login -> restore again.
    await sleep(900);
    target.client.write('chat', { message: '/login ' + pw });
    await waitFor(() => target.chats.some(c => /Login successful/.test(c.text)), 8000, 'target login');
    await waitFor(() => target.teams.has('uxred') && target.objectives.has('uxobj') && target.display[1] === 'uxobj' && target.scores.get('uxobj/' + otherName) === 7 && tabNames(target).includes(otherName), 4000, 'relogin restore');
    step('TARGET /login: Team + Scoreboard + display + PlayerList restored again', true, snap(target));

    // Duplicate login while OLD session is AUTHENTICATED: new connection refused, old stays.
    let otherChatsBefore = target.chats.length;
    const dupAuth = mc.createClient({ host: opt.host, port: opt.port, username: otherName.toUpperCase(), version: '1.11.2', auth: 'offline', hideErrors: true });
    const dupAuthM = attach(newModel(), dupAuth);
    await waitFor(() => dupAuthM.kicks.length >= 1 || dupAuthM.closed || dupAuthM.tab.size > 0, 9000, 'dup-auth refused');
    await sleep(500);
    step('DUP (authenticated old session): second login with same name (case variant) refused with already-online kick', dupAuthM.kicks.some(k => /already online/i.test(k.text)), `kicks=${JSON.stringify(dupAuthM.kicks.map(k => k.text))} closed=${dupAuthM.closed}`);
    try { dupAuth.end('x'); } catch (_) {}
    await sleep(500);
    otherChatsBefore = target.chats.length;
    other.client.write('chat', { message: 'old-session-still-alive-' + base });
    await waitFor(() => target.chats.slice(otherChatsBefore).some(c => c.text.includes('old-session-still-alive-' + base)), 4000, 'old session still chats');
    step('DUP (authenticated): old session stays connected and can still chat', !other.closed && target.chats.some(c => c.text.includes('old-session-still-alive-' + base)), `oldClosed=${other.closed}`);

    // Duplicate while OLD session is LOCKED (new locked client, never authenticated).
    const lockOld = await connect(joinName + 'L');
    await waitFor(() => lockOld.chats.length >= 1 || lockOld.titles.length > 0, 8000, 'lockOld guide');
    await sleep(900);
    const dupLocked = mc.createClient({ host: opt.host, port: opt.port, username: (joinName + 'L').toLowerCase(), version: '1.11.2', auth: 'offline', hideErrors: true });
    const dupLockedM = attach(newModel(), dupLocked);
    await waitFor(() => dupLockedM.kicks.length >= 1 || dupLockedM.closed, 9000, 'dup-locked refused');
    const abBefore = lockOld.actionbars.length;
    await sleep(1600);
    step('DUP (locked old session): second login refused; old locked session still online (keeps title/actionbar)', dupLockedM.kicks.some(k => /already online/i.test(k.text)) && !lockOld.closed && lockOld.actionbars.length > abBefore, `kicks=${JSON.stringify(dupLockedM.kicks.map(k => k.text))} oldClosed=${lockOld.closed} bars ${abBefore}->${lockOld.actionbars.length}`);
    try { dupLocked.end('x'); } catch (_) {}
    try { lockOld.client.end('x'); } catch (_) {}

    // Normal reconnect after old session left.
    other.client.end('bye');
    await waitFor(() => other.closed || true, 2000, 'other closed');
    await sleep(700);
    const reOther = await connect(otherName);
    await waitFor(() => reOther.chats.length >= 1 || reOther.titles.length > 0, 6000, 'reconnect');
    await sleep(700);
    step('DUP: normal reconnect after old session left is allowed (no false positive)', reOther.kicks.length === 0 && !reOther.closed, `kicks=${JSON.stringify(reOther.kicks.map(k => k.text))} closed=${reOther.closed}`);
    try { reOther.client.end('x'); } catch (_) {}
    try { target.client.end('x'); } catch (_) {}

    const alive = await rcon('list');
    step('Server alive after meta/dup scenario (no crash)', /players online|There are/i.test(alive), `list=${JSON.stringify(alive).slice(0, 120)}`);
    rec.pass = steps.every(s => s.pass);
  } catch (e) {
    log('SCENARIO ERROR: ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const c of [other, target, join, victim]) { try { if (c && c.client) c.client.end('x'); } catch (_) {} }
  }
  rec.steps = steps; rec.pass = steps.every(s => s.pass);
  fs.writeFileSync(outFile, JSON.stringify(rec, null, 2));
  log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${steps.filter(s => !s.pass).length} resultFile=${outFile}`);
  clearTimeout(wd);
  process.exit(rec.pass ? 0 : 1);
}
main();
