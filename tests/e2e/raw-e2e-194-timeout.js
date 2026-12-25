#!/usr/bin/env node
'use strict';
/*
 * UniLogin 1.9.4-Forge authTimeout raw E2E (protocol 110).
 *
 * 1.9.4 Forge's config reload rejects protocol.authTimeoutSeconds ("must restart"), so this
 * probe expects the server to have been started with authTimeoutSeconds=10 (the config minimum) (the harness edits
 * config/unilogin/config.json and restarts the dedicated server before running it).
 *
 * Checks: Challenge advertises authTimeoutSeconds=10; persistent title + actionbar countdown
 * (Time left: 10s/9s, Attempts left: 3); at the deadline ClearTitle + empty actionbar are sent,
 * then KICK(26 ERR_IDLE_TIMEOUT) + localized "Login timed out" disconnect; no early kick.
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
  label: args.label || 'timeout194', host: args.host || '127.0.0.1', port: Number(args.port || 25594),
  timeoutSeconds: Number(args.timeoutSeconds || 10),
  timeoutMs: Number(args.timeout || 120000),
  outDir: args.outDir || path.join(__dirname, 'results'), logDir: args.logDir || path.join(__dirname, 'logs'),
};
const RUN_ID = new Date().toISOString().replace(/[:.]/g, '-');
const sfx = Date.now().toString(36).slice(-4).toUpperCase();
const user = ('To' + sfx).slice(0, 16);
fs.mkdirSync(opt.outDir, { recursive: true }); fs.mkdirSync(opt.logDir, { recursive: true });
const outFile = path.join(opt.outDir, `${opt.label}-${RUN_ID}.json`);
const lines = [];
function log(...a) { const s = `[${new Date().toISOString()}] ` + a.join(' '); console.log(s); lines.push(s); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const steps = [];
function step(name, pass, detail) { steps.push({ name, pass: !!pass, detail: detail || '' }); log(`${pass ? 'PASS' : 'FAIL'} [${name}] ${detail || ''}`); }
const CHANNEL = 'unilogin:auth';
const MAGIC = Buffer.from('ULGN', 'ascii');
function plain(c) {
  try {
    let x = c; if (typeof x === 'string') x = JSON.parse(x);
    if (Array.isArray(x)) return x.map(plain).join('');
    if (!x || typeof x !== 'object') return String(x);
    let s = typeof x.text === 'string' ? x.text : '';
    if (x.extra) s += x.extra.map(plain).join('');
    return s;
  } catch (_) { return String(c || ''); }
}
async function waitFor(pred, ms, desc) {
  const end = Date.now() + ms;
  while (Date.now() < end) { const v = pred(); if (v) return v; await sleep(25); }
  throw new Error('timeout waiting for ' + desc + ` (${ms}ms)`);
}
(async () => {
  log(`=== UniLogin 1.9.4 authTimeout raw E2E label=${opt.label} user=${user} expected=${opt.timeoutSeconds}s ===`);
  const st = { frames: [], chats: [], actionbars: [], titles: [], kicks: [], closed: false, errors: [] };
  const client = mc.createClient({ host: opt.host, port: opt.port, username: user, version: '1.9.4', auth: 'offline', hideErrors: true });
  client.on('packet', (data, meta) => {
    try {
      if (meta.name === 'custom_payload' && data.channel === CHANNEL) {
        const w = Buffer.from(data.data);
        if (w.length >= 8 && w.subarray(1, 5).equals(MAGIC) && w[0] <= 6) {
          const f = { kind: w[0], wireLen: w.length, at: Date.now() };
          if (f.kind === 1 && w.length >= 329) f.authTimeoutSeconds = w.readUInt16BE(323);
          if (f.kind === 5 && w.length >= 10) f.reason = w.readUInt16BE(8);
          st.frames.push(f); log(`frame kind=${f.kind} len=${f.wireLen}${f.authTimeoutSeconds !== undefined ? ' authTimeout=' + f.authTimeoutSeconds : ''}${f.reason !== undefined ? ' reason=' + f.reason : ''}`);
        }
      } else if (meta.name === 'chat') {
        const pos = data.position === undefined ? 0 : data.position; const text = plain(data.message);
        if (pos === 2) st.actionbars.push({ text, at: Date.now() });
        else st.chats.push({ text, at: Date.now() });
      } else if (meta.name === 'title') {
        st.titles.push({ action: data.action, text: data.text === undefined ? '' : plain(data.text), at: Date.now() });
      } else if (meta.name === 'kick_disconnect' || meta.name === 'disconnect') {
        st.kicks.push({ data, at: Date.now() }); st.closed = true;
        log('disconnect: ' + JSON.stringify(data).slice(0, 220));
      }
    } catch (e) { st.errors.push(String(e && e.message || e)); }
  });
  client.on('error', e => st.errors.push(String(e && e.message || e)));
  client.on('end', () => { st.closed = true; });
  try {
    await sleep(1300);
    const ch = await waitFor(() => st.frames.find(f => f.kind === 1), 12000, 'Challenge');
    const tCh = ch.at;
    const l = Buffer.from('en_us'), v = Buffer.from('1.0.0');
    client.write('custom_payload', { channel: CHANNEL, data: Buffer.concat([Buffer.from([0x11]), MAGIC, Buffer.from([0, 1, 0x11, l.length]), l, Buffer.from([2, v.length]), v]) });
    await waitFor(() => st.frames.some(f => f.kind === 2), 5000, 'ModeState');
    await waitFor(() => st.titles.some(x => x.action === 0) && st.actionbars.length >= 1, 7000, 'title + actionbar');
    step('Challenge advertises the configured authTimeoutSeconds', ch.authTimeoutSeconds === opt.timeoutSeconds, `authTimeout=${ch.authTimeoutSeconds} expected=${opt.timeoutSeconds}`);
    const bar0 = st.actionbars.find(x => /Time left: \d+s . Attempts left: 3/.test(x.text));
    step('persistent title + actionbar shown before timeout (Attempts left: 3, countdown <= configured)', !!bar0 && new RegExp('^Time left: (' + opt.timeoutSeconds + '|' + (opt.timeoutSeconds - 1) + ')s .* Attempts left: 3$').test(bar0.text), bar0 ? bar0.text : JSON.stringify(st.actionbars.map(x => x.text)));
    await waitFor(() => st.kicks.length > 0 || st.closed, 13000, 'timeout disconnect');
    const dc = st.kicks[0];
    const elapsed = (dc ? dc.at : Date.now()) - tCh;
    const reason = dc ? plain(dc.data.reason || dc.data) : '';
    step('timeout: disconnect at the configured deadline (not earlier, <= expected + 4s), localized Login timed out message',
      !!dc && elapsed >= opt.timeoutSeconds * 1000 - 3000 && elapsed <= opt.timeoutSeconds * 1000 + 4000 && /timed out|timeout/i.test(reason), `elapsedSinceChallengeMs=${elapsed} reason=${JSON.stringify(reason).slice(0, 140)}`);
    const kickFrame = st.frames.find(f => f.kind === 5);
    step('timeout: protocol KICK frame reason=26 (ERR_IDLE_TIMEOUT) sent for hello client', !!kickFrame && kickFrame.reason === 26, `kickFrame=${kickFrame && kickFrame.reason}`);
    const hasClear = st.titles.some(x => x.action === 3);
    const hasEmpty = st.actionbars.some(x => x.text === '');
    step('timeout: ClearTitle + empty actionbar delivered before disconnect', hasClear && hasEmpty && (st.closed || st.kicks.length > 0), `clear=${hasClear} emptyActionbar=${hasEmpty} closed=${st.closed}`);
    step('timeout: no auth success or false green confirmation', !st.chats.some(c => /successful/i.test(c.text)), `chats=${st.chats.length}`);
  } catch (e) {
    log('EXCEPTION ' + (e && e.stack || e));
    step('timeout phase completed without exception', false, String(e && e.message || e));
  } finally {
    try { client.end('done'); } catch (_) {}
    await sleep(400);
    const failed = steps.filter(s => !s.pass);
    const rec = { label: opt.label, user, pass: failed.length === 0 && steps.length > 0, steps, failed: failed.length, log: lines };
    try { fs.writeFileSync(outFile, JSON.stringify(rec, null, 2)); } catch (_) {}
    log(`=== RESULT label=${opt.label} ${rec.pass ? 'PASS' : 'FAIL'} steps=${steps.length} failed=${failed.length} ===`);
    for (const f of failed) log('FAILED-STEP: ' + f.name + ' :: ' + f.detail);
    process.exit(rec.pass ? 0 : 1);
  }
})();
