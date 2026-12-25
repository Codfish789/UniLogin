#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.8.9-Forge retrofit raw E2E: no-ClientHello (pure vanilla) reminders,
 * late ClientSettings zh_cn trio refresh, actionbar attempts 3->2->1 on chat /login
 * failures with localized disconnect, command aliases (/reg /cp /l /ul) and kick cleanup.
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
  label: args.label || 'retrofit189', host: args.host || '127.0.0.1', port: Number(args.port || 25589),
  user: args.user || ('RTF' + Date.now().toString(36).toUpperCase().slice(-5)),
  password: args.password || ('Rtf' + crypto.randomBytes(5).toString('hex') + '!A'),
  newPassword: args.newPassword || ('RtfNew' + crypto.randomBytes(5).toString('hex') + '!A'),
  wrongPassword: args.wrongPassword || ('RtfWrong' + crypto.randomBytes(3).toString('hex') + '!A'),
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
const T = { CHALLENGE: 1, MODE_STATE: 2, OPEN_GUI: 3, AUTH_RESULT: 4, KICK: 5, ERROR: 6 };

function parseS2C(wire) {
  const disc = wire[0], app = wire.subarray(1);
  if (!app.subarray(0, 4).equals(MAGIC) || app.readUInt16BE(4) !== 1 || app[6] !== disc) throw new Error('bad frame');
  const m = { disc, wireLen: wire.length, wireHex: wire.toString('hex') };
  if (disc === T.CHALLENGE) { m.kind = 'challenge'; m.nonce = Buffer.from(app.subarray(7, 23)); m.authTimeoutSeconds = app.readUInt16BE(27); m.remainingAttempts = app[31]; }
  else if (disc === T.MODE_STATE) { m.kind = 'modeState'; m.mode = app[7]; m.guiOpen = app[8]; }
  else if (disc === T.KICK) { m.kind = 'kick'; m.reason = app.readUInt16BE(7); }
  else if (disc === T.ERROR) { m.kind = 'error'; m.code = app.readUInt16BE(7); }
  else if (disc === T.AUTH_RESULT) { m.kind = 'authResult'; m.code = app.readUInt16BE(16); }
  else m.kind = 'other';
  return m;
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
  let m = text.match(/Time left: (\d+)s\s*[^\d]*Attempts left: (\d+)/);
  if (m) return { seconds: Number(m[1]), attempts: Number(m[2]) };
  m = text.match(/\u5269\u4f59\u65f6\u95f4\uff1a(\d+) \u79d2\s*[^\d]*\u5269\u4f59\u6b21\u6570\uff1a(\d+)/);
  if (m) return { seconds: Number(m[1]), attempts: Number(m[2]) };
  return null;
}

async function connect(username) {
  const client = mc.createClient({ host: opt.host, port: opt.port, username, version: '1.8.9', auth: 'offline', hideErrors: true });
  const st = { client, username, frames: [], chats: [], actionbars: [], titles: [], kicks: [], position: null, errors: [], closed: false };
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const m = parseS2C(Buffer.from(data.data)); m.at = Date.now(); st.frames.push(m);
        log(`S2C ${m.kind}` + (m.kind === 'kick' ? ` reason=${m.reason}` : m.kind === 'modeState' ? ` mode=${m.mode}` : ''));
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position;
        const text = plain(data.message); const raw = rawText(data.message);
        if (pos === 2) { st.actionbars.push({ text, raw, at: Date.now() }); log(`S2C actionbar: ${text}`); }
        else { st.chats.push({ text, raw, pos, at: Date.now() }); log(`S2C chat(pos=${pos}): ${text}`); }
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text, fadeIn: data.fadeIn, stay: data.stay, fadeOut: data.fadeOut, at: Date.now() });
        log(`S2C title action=${data.action}${data.text !== undefined ? ' text=' + JSON.stringify(plain(data.text)) : ''}`);
      } else if (meta.name === 'kick_disconnect') {
        st.kicks.push(data); log(`S2C kick_disconnect ${plain(data.reason || '')}`.slice(0, 200));
      } else if (meta.name === 'position') {
        st.position = data;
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
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); return !!pass; }

const rec = { label: opt.label, host: opt.host, port: opt.port, user: opt.user, runId: RUN_ID, steps, pass: false };
const wd = setTimeout(() => { try { fs.writeFileSync(outFile, JSON.stringify({ ...rec, steps, watchdog: true }, null, 2)); } catch (_) {} log('WATCHDOG TIMEOUT'); process.exit(2); }, opt.timeoutMs);

async function main() {
  log(`=== UniLogin 1.8.9 no-hello/zh/actionbar-attempts/alias E2E === label=${opt.label} user=${opt.user}`);
  let a = null, b = null;
  try {
    // ============ A: pure vanilla (NO ClientHello) -> grace -> native title/subtitle/actionbar in en
    a = await connect(opt.user);
    const ch = await waitFor(() => a.frames.find(f => f.kind === 'challenge'), 15000, 'Challenge no-hello');
    step('A: no-ClientHello raw client receives Challenge on unilogin:auth', !!ch, `wireLen=${ch && ch.wireLen} timeout=${ch && ch.authTimeoutSeconds}`);
    await waitFor(() => a.chats.length >= 1 && a.titles.some(x => x.action === 0) && a.actionbars.length >= 1, 12000, 'no-hello grace title+actionbar');
    const guide = a.chats[0];
    step('A: no-hello grace sends ONE short /register-only guide', a.chats.length === 1 && /\/register/.test(guide.text) && !/\/login/.test(guide.text), `text=${JSON.stringify(guide.text)}`);
    const title0 = a.titles.find(x => x.action === 0);
    const sub0 = a.titles.find(x => x.action === 1);
    const ab0 = parseActionbar(a.actionbars[0].text);
    step('A: no-hello gets native [ Register ] title + command-only subtitle', /Register/.test(plain(title0.text)) && /^\/register <password> <confirm>$/.test(plain(sub0.text)), `title=${JSON.stringify(plain(title0.text))} subtitle=${JSON.stringify(plain(sub0.text))}`);
    step('A: no-hello gets native actionbar "Time left: Ns · Attempts left: 3"', !!ab0 && ab0.attempts === 3 && ab0.seconds > 0 && ab0.seconds <= 120, `text=${JSON.stringify(a.actionbars[0].text)}`);
    await waitFor(() => a.actionbars.length >= 2, 4000, 'second actionbar');
    const secBeforeZh = parseActionbar(a.actionbars[a.actionbars.length - 1].text).seconds;
    step('A: no-hello actionbar countdown decreases while waiting', secBeforeZh < ab0.seconds, `seconds ${ab0.seconds} -> ${secBeforeZh}`);
    const chatsBeforeZh = a.chats.length;

    // ============ late ClientSettings zh_cn -> title+subtitle+actionbar trio refresh, no guide/clear/deadline reset
    const tmBefore = a.titles.length, abmBefore = a.actionbars.length;
    a.client.write('settings', { locale: 'zh_cn', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127 });
    await waitFor(() => a.titles.slice(tmBefore).some(x => x.action === 0 && /\u6ce8\u518c/.test(plain(x.text))), 4000, 'zh title');
    await waitFor(() => a.titles.slice(tmBefore).some(x => x.action === 1 && /\/register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>/.test(plain(x.text))), 4000, 'zh subtitle');
    await waitFor(() => a.actionbars.slice(abmBefore).some(x => (parseActionbar(x.text) || { attempts: -1 }).attempts === 3 && /^\u5269\u4f59\u65f6\u95f4\uff1a/.test(x.text)), 4000, 'zh actionbar');
    const zhTitle = a.titles.slice(tmBefore).find(x => x.action === 0);
    const zhSub = a.titles.slice(tmBefore).find(x => x.action === 1);
    const zhBars = a.actionbars.slice(abmBefore).map(x => ({ text: x.text, p: parseActionbar(x.text) })).filter(x => x.p);
    step('A: late C15 zh_cn refreshes title+subtitle+actionbar trio in Chinese', /\u6ce8\u518c/.test(plain(zhTitle.text)) && /\/register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>/.test(plain(zhSub.text)) && zhBars.length >= 1 && /^\u5269\u4f59\u65f6\u95f4\uff1a/.test(zhBars[0].text), `title=${JSON.stringify(plain(zhTitle.text))} subtitle=${JSON.stringify(plain(zhSub.text))} actionbar=${JSON.stringify(zhBars[0] && zhBars[0].text)}`);
    step('A: late zh refresh does NOT reset authDeadline (seconds continue, no 120 reset)', zhBars[0].p.seconds <= secBeforeZh + 1 && zhBars[0].p.seconds >= secBeforeZh - 2, `before=${secBeforeZh}s after=${zhBars[0].p.seconds}s`);
    step('A: late zh refresh does NOT duplicate guide/chat or clear title', a.chats.length === chatsBeforeZh && a.titles.slice(tmBefore).every(x => x.action !== 3 && x.action !== 4), `newChats=${a.chats.length - chatsBeforeZh} clear=${a.titles.slice(tmBefore).some(x => x.action === 3 || x.action === 4)}`);

    // ============ aliases: /reg (register), /ul help, /cp (changepassword), /logout, /l (login)
    let cm = a.chats.length, tm = a.titles.length, abm = a.actionbars.length;
    a.client.write('chat', { message: '/reg ' + opt.password + ' ' + opt.password });
    await waitFor(() => a.chats.length > cm, 8000, '/reg reply');
    step('A: alias /reg registers and auto-logs in (zh green line)', /\u6ce8\u518c\u6210\u529f/.test(a.chats[cm].text) && /"color":"green"/.test(a.chats[cm].raw), `text=${JSON.stringify(a.chats[cm].text)}`);
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after /reg');
    await waitFor(() => a.actionbars.slice(abm).some(x => x.text === ''), 6000, 'empty actionbar after /reg');
    await sleep(300); const acA = a.chats.length, atA = a.titles.length, abA = a.actionbars.length; await sleep(2200);
    step('A: /reg auth CLEARs title + empty actionbar, no reminders after', a.chats.length === acA && a.titles.length === atA && a.actionbars.length === abA, `chatsAdded=${a.chats.length - acA} barsAdded=${a.actionbars.length - abA}`);

    cm = a.chats.length;
    a.client.write('chat', { message: '/ul help' });
    await waitFor(() => a.chats.length > cm, 5000, '/ul help reply');
    step('A: alias /ul is registered with admin gate (non-OP denied, not unknown command)', /\u6743\u9650/.test(a.chats[cm].text), `text=${JSON.stringify(a.chats[cm].text).slice(0, 160)}`);

    cm = a.chats.length;
    a.client.write('chat', { message: '/cp ' + opt.password + ' ' + opt.newPassword });
    await waitFor(() => a.chats.length > cm, 12000, '/cp reply');
    step('A: alias /cp changes the password', /\u5bc6\u7801\u4fee\u6539\u6210\u529f/.test(a.chats[cm].text), `text=${JSON.stringify(a.chats[cm].text)}`);

    cm = a.chats.length; tm = a.titles.length; abm = a.actionbars.length;
    a.client.write('chat', { message: '/logout' });
    await waitFor(() => a.chats.length > cm, 6000, '/logout reply');
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 0 && /\u767b\u5f55/.test(plain(x.text))), 9000, 'Login title zh');
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 1 && /^\/login <\u5bc6\u7801>$/.test(plain(x.text))), 7000, 'Login subtitle zh');
    await waitFor(() => a.actionbars.slice(abm).some(x => { const p = parseActionbar(x.text); return p && p.attempts === 3 && /^\u5269\u4f59\u65f6\u95f4\uff1a/.test(x.text); }), 7000, 'Login actionbar zh attempts 3');
    await sleep(400);
    const logoutChats = a.chats.slice(cm);
    // Pure-vanilla (no ClientHello): no GUI is possible, so no [Window login] button is advertised; still exactly ONE short zh logout line (never a second guide).
    step('A: CHAT /logout (no-hello) -> exactly ONE short zh line, no second guide', logoutChats.length === 1 && /已登出/.test(logoutChats[0].text), `lines=${JSON.stringify(logoutChats.map(c => c.text))}`);
    step('A: /logout re-shows zh [ 登录 ] title + command-only /login subtitle', /\u767b\u5f55/.test(plain(a.titles.slice(tm).filter(x => x.action === 0).pop().text)) && /"bold":true/.test(rawText(a.titles.slice(tm).filter(x => x.action === 0).pop().text)), 'zh Login title restored');

    cm = a.chats.length; tm = a.titles.length; abm = a.actionbars.length;
    a.client.write('chat', { message: '/l ' + opt.newPassword });
    await waitFor(() => a.chats.length > cm, 10000, '/l reply');
    step('A: alias /l logs in with the new password (zh green)', /\u767b\u5f55\u6210\u529f/.test(a.chats[cm].text) && /"color":"green"/.test(a.chats[cm].raw), `text=${JSON.stringify(a.chats[cm].text)}`);
    await waitFor(() => a.titles.slice(tm).some(x => x.action === 3 || x.action === 4), 6000, 'CLEAR after /l');
    await waitFor(() => a.actionbars.slice(abm).some(x => x.text === ''), 6000, 'empty actionbar after /l');
    step('A: alias /l auth clears title + actionbar', true, 'CLEAR + empty actionbar observed');
    a.client.end('done'); a.closed = true; await sleep(1500);

    // ============ B: chat /login wrong x3 -> actionbar attempts 3->2->1 (immediate, zh) -> KICK25 + CLEAR + empty actionbar
    b = await connect(opt.user);
    b.client.write('settings', { locale: 'zh_cn', viewDistance: 8, chatFlags: 0, chatColors: true, skinParts: 127 });
    await waitFor(() => b.frames.some(f => f.kind === 'challenge'), 15000, 'Challenge B');
    await waitFor(() => { const ps = b.actionbars.map(x => parseActionbar(x.text)).filter(Boolean); return ps.length >= 1 && ps[ps.length - 1].attempts === 3 && /^\u5269\u4f59\u65f6\u95f4\uff1a/.test(b.actionbars[b.actionbars.length - 1].text); }, 12000, 'initial zh actionbar B attempts 3');
    await sleep(900);
    const remainingObserved = [];
    let clearSeen = false, emptySeen = false, kick25 = false;
    for (let i = 0; i < 3; i++) {
      const markChat = b.chats.length, markBar = b.actionbars.length, markFrame = b.frames.length;
      b.client.write('chat', { message: '/login ' + opt.wrongPassword });
      const exp = 2 - i;
      if (i < 2) {
        await waitFor(() => b.chats.length > markChat, 5000, `/login wrong reply ${i + 1}`);
        const errChat = b.chats[markChat];
        // "错密后尽快刷新": an actionbar with the new attempts must arrive promptly (no waiting a full second required).
        await waitFor(() => b.actionbars.slice(markBar).some(x => { const p = parseActionbar(x.text); return p && p.attempts === exp; }), 2500, `immediate actionbar attempts=${exp}`);
        const bar = b.actionbars.slice(markBar).map(x => ({ x, p: parseActionbar(x.text) })).filter(o => o.p && o.p.attempts === exp).pop();
        remainingObserved.push(bar.p.attempts);
        step(`B: chat /login wrong ${i + 1} -> zh error line + immediate actionbar Attempts left: ${exp}`, /密码错误/.test(errChat.text) && bar.p.seconds > 0 && bar.p.seconds <= 120, `err=${JSON.stringify(errChat.text).slice(0, 110)} actionbar=${JSON.stringify(bar.x.text)}`);
        await sleep(Math.max(950, (i === 0 ? 0 : 0)));
      } else {
        const kick = await waitFor(() => b.frames.slice(markFrame).find(f => f.kind === 'kick'), 5000, 'KICK frame');
        kick25 = kick.reason === 25;
        await waitFor(() => b.kicks.length > 0 || b.closed, 6000, 'disconnect after kick');
        const kickText = b.kicks.length ? plain(b.kicks[0].reason || '') : '';
        step('B: 3rd chat /login wrong -> KICK25 + localized disconnect', kick25 && (b.kicks.length > 0 || b.closed) && /密码错误次数过多|断开/.test(kickText), `reason=${kick.reason} kickText=${JSON.stringify(kickText)} closed=${b.closed}`);
      }
    }
    clearSeen = b.titles.some(x => x.action === 3 || x.action === 4);
    emptySeen = b.actionbars.some(x => x.text === '');
    step('B: chat /login 3rd failure CLEARs title + sends empty actionbar before disconnect', clearSeen && emptySeen, `CLEAR=${clearSeen} emptyActionbar=${emptySeen}`);
    step('B: actionbar attempt values observed 3 -> 2 -> 1 (kick at 0)', remainingObserved.length === 2 && remainingObserved[0] === 2 && remainingObserved[1] === 1, `observed=${JSON.stringify(remainingObserved)}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('scenario completed without exception', false, String(e && e.message || e));
  } finally {
    for (const x of [a, b]) { try { if (x && !x.closed) x.client.end('cleanup'); } catch (_) {} }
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
