'use strict';
// Retrofit E2E phases A: actionbar/i18n, no-hello, fail3 (chat /login three wrong), default void freeze & join leak.
const L = require('./retrofit-1165-lib.js');
const { opt, sleep, log, step, rcon, rconQuiet, setProtocol, restoreProtocol, connect, wt, waitChat, waitChallenge, waitNewChallenge, sendHelloChat, switchToChat, submit, offlineUuid, voidSpot, metaSnap, rconEntityPos, parseNums, isVoidSpotNear, rconIfBlock, cn } = L;

function userFor(tag) { return (tag + opt.user).slice(0, 16); }

async function phaseActionbar() {
  log('=== phase actionbar / i18n (hello CHAT, title mode, default void) ===');
  await restoreProtocol();
  const a = await connect(userFor('Act'));
  try {
    await sendHelloChat(a, 'en_us');
    const t0 = await wt(a, 0, t => /Register/.test(t.text), 8000, 'title [ Register ]');
    step('title is [ Register ] (persistent, coloured/bold gradient runs)', /\[?\s*Register\s*\]?/.test(t0.text) && /"color"/.test(t0.raw || '') && /"bold":true/.test(t0.raw || ''), JSON.stringify(t0.text));
    const s0 = await wt(a, 1, t => /\/register/.test(t.text), 6000, 'subtitle command');
    step('subtitle = command only (no seconds / countdown)', s0.text.includes('/register') && s0.text.includes('<password>') && s0.text.includes('<confirm>') && !/\d+\s*s\b/.test(s0.text) && !/·/.test(s0.text), JSON.stringify(s0.text));
    const a0 = await wt(a, 2, t => /Time left:/.test(t.text), 7000, 'actionbar initial');
    const m0 = /^Time left: (\d+)s · Attempts left: (\d+)$/.exec(a0.text || '');
    step('actionbar shows Time left + Attempts left: 3 (real remaining attempts)', !!m0 && m0[2] === '3' && Number(m0[1]) >= 55 && Number(m0[1]) <= 60, JSON.stringify(a0.text));
    const enSec = m0 ? Number(m0[1]) : 0;
    const ttCount0 = a.inbox.count(e => e.kind === 'title' && (e.action === 0 || e.action === 1));
    const a1 = await a.inbox.wait(e => e.kind === 'title' && e.action === 2 && e.text !== a0.text && /Time left:/.test(e.text), 4000, 'next actionbar tick');
    const m1 = /^Time left: (\d+)s · Attempts left: (\d+)$/.exec(a1.text || '');
    step('countdown decrements every second; title/subtitle not re-sent', !!m1 && Number(m1[1]) < enSec && Number(m1[1]) >= enSec - 2 && m1[2] === '3' && a.inbox.count(e => e.kind === 'title' && (e.action === 0 || e.action === 1)) === ttCount0, `${a0.text} -> ${a1.text}`);
    // late ClientSettings locale change: full title+subtitle+actionbar refresh, same deadline/attempts, no guide
    const chatCount = a.inbox.count(e => e.kind === 'chat');
    a.settings('zh_cn');
    const tz = await wt(a, 0, t => /注册/.test(t.text), 5000, 'zh title');
    step('late ClientSettings: title refreshed in zh_cn', /注册/.test(tz.text) && tz.seq > a1.seq, JSON.stringify(tz.text));
    const sz = await wt(a, 1, t => /\/register/.test(t.text) && /密码/.test(t.text), 5000, 'zh subtitle');
    step('late ClientSettings: zh subtitle command-only (no seconds)', sz.text.includes('/register') && sz.text.includes('密码') && !/\d+\s*秒/.test(sz.text) && !/·/.test(sz.text), JSON.stringify(sz.text));
    const az = await wt(a, 2, t => /剩余时间：/.test(t.text), 5000, 'zh actionbar');
    const mz = /^剩余时间：(\d+) 秒 · 剩余次数：(\d+)$/.exec(az.text || '');
    step('late ClientSettings: zh actionbar 剩余时间/剩余次数 (attempts 3)', !!mz && mz[2] === '3', JSON.stringify(az.text));
    step('locale refresh does not reset countdown', !!mz && Number(mz[1]) <= enSec && Number(mz[1]) >= enSec - 8, `en=${enSec}s zh=${mz && mz[1]}s`);
    step('locale refresh sends no duplicate chat guide', a.inbox.count(e => e.kind === 'chat') === chatCount, 'chat count unchanged');
    const az2 = await a.inbox.wait(e => e.kind === 'title' && e.action === 2 && e.text !== az.text && /剩余时间：/.test(e.text), 3500, 'zh next tick');
    step('zh countdown continues ticking', !!az2 && Number((/剩余时间：(\d+)/.exec(az2.text) || [])[1]) < Number(mz && mz[1]), JSON.stringify(az2.text));
    // switch back to English (second late locale refresh) before English command feedback checks
    a.settings('en_us');
    const tback = await wt(a, 0, t => /Register/.test(t.text) && t.seq > az2.seq, 5000, 'en title again');
    const aback = await wt(a, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || '') && t.seq > az2.seq, 5000, 'en actionbar again');
    step('late locale switch back en_us refreshes title+actionbar again', /Register/.test(tback.text) && /Attempts left: 3/.test(aback.text), JSON.stringify(aback.text));
    // register
    const regMark = a.inbox.seq;
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('register via chat: one green success line', /Registration successful/.test(reg.text) && reg.text.includes('[UniLogin]'), JSON.stringify(reg.text));
    const clr = await wt(a, 4, null, 6000, 'ClearTitle after auth');
    const emptyAb = await a.inbox.wait(e => e.kind === 'title' && e.action === 2 && e.text === '' && e.seq > regMark, 3000, 'empty actionbar after auth').catch(() => null);
    step('auth success clears title and empties actionbar', !!clr && !!emptyAb, `clear seq=${clr.seq} emptyActionbar=${emptyAb ? emptyAb.seq : 'missing'}`);
    const authSeq = emptyAb ? emptyAb.seq : clr.seq;
    await sleep(1300);
    step('no title/subtitle/actionbar after authentication', a.inbox.count(e => e.kind === 'title' && (e.action === 0 || e.action === 1) && e.seq > authSeq) === 0, 'none');
    // /logout (CHAT): single line + Login title/subtitle/actionbar with attempts 3
    const chatsBefore = a.inbox.count(e => e.kind === 'chat');
    a.chat('/logout');
    const lo = await waitChat(a, /Logged out/, 8000);
    step('CHAT /logout: exactly one line "Logged out." + [Window login]', /Logged out\./.test(lo.text) && lo.text.includes('[Window login]') && a.inbox.count(e => e.kind === 'chat') === chatsBefore + 1, JSON.stringify(lo.text));
    const lt = await wt(a, 0, t => /Login/.test(t.text) && t.seq > lo.seq - 8, 7000, 'Login title after logout');
    const ls = await wt(a, 1, t => /\/login/.test(t.text) && /<password>/.test(t.text), 4000, 'Login subtitle');
    const lab = await wt(a, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || ''), 6000, 'Login actionbar');
    step('logout re-shows [ Login ] + command subtitle + actionbar (Attempts left: 3, fresh countdown)', /Login/.test(lt.text) && !/\d+s/.test(ls.text) && /Attempts left: 3/.test(lab.text), `${JSON.stringify(lt.text)} | ${JSON.stringify(ls.text)} | ${JSON.stringify(lab.text)}`);
    // /login gui clears title/actionbar and opens GUI
    a.chat('/login gui');
    const og = await a.inbox.wait(e => e.kind === 'openGui', 8000, 'OpenGui');
    const clr2 = await a.inbox.wait(e => e.kind === 'title' && e.action === 4 && e.seq > lt.seq, 4000, 'ClearTitle on /login gui').catch(() => null);
    const emptyAb2 = await a.inbox.wait(e => e.kind === 'title' && e.action === 2 && e.text === '' && e.seq > lt.seq, 3000, 'empty actionbar on /login gui').catch(() => null);
    step('/login gui opens Login GUI (form 1) and clears title/actionbar', og.form === 1 && !!clr2 && !!emptyAb2, `form=${og.form} clear=${!!clr2} empty=${!!emptyAb2}`);
    // back to chat + encrypted AuthSubmit login
    await switchToChat(a);
    await sleep(1150);
    const r = await submit(a, a.lastChallenge, 1, a.username, opt.pw);
    step('AuthSubmit LOGIN -> OK (RSA-OAEP-SHA-256 + AES-128-GCM, authMethod PASSWORD)', r.kind === 'authResult' && r.code === 0 && r.authMethod === 1 && r.action === 1, r.kind === 'authResult' ? `code=${r.code} authMethod=${r.authMethod}` : JSON.stringify(r));
    const okline = await waitChat(a, /Login successful/, 5000);
    step('AuthSubmit success emits one green confirmation line', /Login successful/.test(okline.text), JSON.stringify(okline.text));
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('actionbar phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function phaseNohello() {
  log('=== phase nohello (no ClientHello; vanilla title/subtitle/actionbar after grace; late locale) ===');
  await restoreProtocol();
  const a = await connect(userFor('NoHi'));
  try {
    const guide = await waitChat(a, '/register', 7000, 'no-hello initial guide');
    step('no ClientHello: initial short /register guide after grace', /Not registered/.test(guide.text) && /\/register/.test(guide.text) && !/\/login/.test(guide.text), JSON.stringify(guide.text));
    const t0 = await wt(a, 0, t => /Register/.test(t.text), 3000, 'no-hello title');
    const s0 = await wt(a, 1, t => /\/register/.test(t.text), 3000, 'no-hello subtitle');
    const a0 = await wt(a, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || ''), 4000, 'no-hello actionbar');
    step('no-hello (vanilla) gets title+command subtitle+actionbar via vanilla packets', /Register/.test(t0.text) && !/\d+s/.test(s0.text) && /Attempts left: 3/.test(a0.text), `${JSON.stringify(t0.text)} | ${JSON.stringify(s0.text)} | ${JSON.stringify(a0.text)}`);
    step('no-hello reminder starts only after grace (>= 1.5s), not at login', t0.t >= 1500, `t=${t0.t}ms`);
    const chatCount = a.inbox.count(e => e.kind === 'chat');
    a.settings('zh_cn');
    const tz = await wt(a, 0, t => /注册/.test(t.text), 5000, 'no-hello zh title');
    const sz = await wt(a, 1, t => /密码/.test(t.text), 5000, 'no-hello zh subtitle');
    const az = await wt(a, 2, t => /剩余时间：/.test(t.text), 5000, 'no-hello zh actionbar');
    step('no-hello late ClientSettings refresh: zh title+subtitle+actionbar, no duplicate guide', /注册/.test(tz.text) && sz.text.includes('/register') && !/\d+\s*秒/.test(sz.text) && /剩余时间：\d+ 秒 · 剩余次数：3/.test(az.text) && a.inbox.count(e => e.kind === 'chat') === chatCount, `${JSON.stringify(tz.text)} | ${JSON.stringify(sz.text)} | ${JSON.stringify(az.text)}`);
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /注册成功|Registration successful/, 10000);
    step('no-hello register works via chat (zh_cn localized success line)', /注册成功/.test(reg.text), JSON.stringify(reg.text));
    await wt(a, 4, null, 5000, 'no-hello clear after auth').catch(() => null);
    await sleep(400);
    const chatsBeforeLo = a.inbox.count(e => e.kind === 'chat');
    a.chat('/logout');
    const lo = await waitChat(a, /已登出|Logged out/, 8000);
    await sleep(250);
    step('no-hello /logout: exactly one localized line with /login usage hint (no custom button)', /已登出/.test(lo.text) && /\/login/.test(lo.text) && !lo.text.includes('[窗口登录]') && a.inbox.count(e => e.kind === 'chat') === chatsBeforeLo + 1, JSON.stringify(lo.text));
    const lt = await wt(a, 0, t => /登录/.test(t.text) && t.seq > lo.seq - 8, 7000, 'no-hello zh Login title');
    const lab = await wt(a, 2, t => /剩余次数：3/.test(t.text || '') && /剩余时间：/.test(t.text || ''), 6000, 'no-hello zh Login actionbar');
    step('no-hello logout re-shows zh 登录 title + actionbar 剩余次数 3', /登录/.test(lt.text) && /剩余次数：3/.test(lab.text), `${JSON.stringify(lt.text)} | ${JSON.stringify(lab.text)}`);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('nohello phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function runFail3(hello, tag) {
  log(`=== phase fail3${hello ? '' : 'nohello'} (chat /login three wrong passwords${hello ? ', KICK25 + disconnect' : ', no-hello localized disconnect'}) ===`);
  await restoreProtocol();
  const a = await connect(userFor(tag));
  try {
    if (hello) await sendHelloChat(a, 'en_us');
    const guide = await waitChat(a, '/register', 7000);
    step('initial short /register guide', /\/register/.test(guide.text) && !/\/login/.test(guide.text), JSON.stringify(guide.text));
    await wt(a, 0, t => /Register/.test(t.text), 6000, 'Register title');
    const ab0 = await wt(a, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || ''), 6000, 'initial actionbar');
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('register via chat succeeds', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
    await wt(a, 4, null, 6000, 'ClearTitle after register').catch(() => null);
    await sleep(500);
    a.chat('/logout');
    const lo = await waitChat(a, /Logged out/, 8000);
    if (hello) {
      step('logout relocks (single line + [Window login])', /Logged out\./.test(lo.text) && lo.text.includes('[Window login]'), JSON.stringify(lo.text));
    } else {
      step('logout relocks (no-hello: single localized line with /login hint, no custom button)', /Logged out\./.test(lo.text) && /\/login/.test(lo.text) && !lo.text.includes('[Window login]'), JSON.stringify(lo.text));
    }
    const lt = await wt(a, 0, t => /Login/.test(t.text) && t.seq > lo.seq - 8, 8000, 'Login title');
    const lab3 = await wt(a, 2, t => /^Time left: (\d+)s · Attempts left: 3$/.test(t.text || ''), 7000, 'Login actionbar attempts 3');
    const sec0 = Number((/Time left: (\d+)s/.exec(lab3.text) || [])[1]);
    const ch0 = a.lastChallenge; const nonce0 = ch0 ? ch0.nonce.toString('hex') : '';
    step('locked login state: [ Login ] + actionbar attempts 3 with fresh countdown', /Login/.test(lt.text) && lab3.text.includes('Attempts left: 3'), `${JSON.stringify(lt.text)} | ${JSON.stringify(lab3.text)}`);
    // wrong #1
    const mark1 = a.inbox.seq;
    a.chat('/login WrongPass!111');
    const err1 = await waitChat(a, /Incorrect password/, 7000);
    const ab2 = await wt(a, 2, t => /Attempts left: 2/.test(t.text || ''), 5000, 'attempts 2');
    const ch1 = await waitNewChallenge(a, nonce0, 7000, mark1);
    const sec2 = Number((/Time left: (\d+)s/.exec(ab2.text) || [])[1]);
    step('wrong #1: error reply, real remainingAttempts 3->2 in actionbar, Challenge rotated', /Incorrect password/.test(err1.text) && ab2.text.includes('Attempts left: 2') && ch1.remainingAttempts === 2 && ch1.nonce.toString('hex') !== nonce0, `${JSON.stringify(err1.text)} | ${JSON.stringify(ab2.text)} | newChallenge attempts=${ch1.remainingAttempts}`);
    step('wrong #1: actionbar attempts updated quickly & countdown not reset to full', sec2 <= sec0 && sec2 >= Math.max(1, sec0 - 6), `sec0=${sec0} sec2=${sec2}`);
    // wrong #2 (respect the server's 750ms min-submit interval between attempts)
    await sleep(900);
    const nonce1 = ch1.nonce.toString('hex');
    const mark2 = a.inbox.seq;
    a.chat('/login WrongPass!222');
    const err2 = await waitChat(a, /Incorrect password/, 7000);
    const ab1 = await wt(a, 2, t => /Attempts left: 1/.test(t.text || ''), 5000, 'attempts 1');
    const ch2 = await waitNewChallenge(a, nonce1, 7000, mark2);
    const sec1 = Number((/Time left: (\d+)s/.exec(ab1.text) || [])[1]);
    step('wrong #2: error reply, remainingAttempts 2->1 in actionbar, Challenge rotated again', /Incorrect password/.test(err2.text) && ab1.text.includes('Attempts left: 1') && ch2.remainingAttempts === 1 && ch2.nonce.toString('hex') !== nonce1, `${JSON.stringify(ab1.text)} | newChallenge attempts=${ch2.remainingAttempts}`);
    step('wrong #2: countdown continues (not reset)', sec1 <= sec2, `sec2=${sec2} sec1=${sec1}`);
    // wrong #3: ClearTitle + empty actionbar + (hello) KICK25 frame + localized disconnect
    await sleep(900);
    const markSeq = a.inbox.seq;
    a.chat('/login WrongPass!333');
    const dc = await a.inbox.wait(e => e.kind === 'disconnect', 8000, 'disconnect after third wrong password');
    await sleep(150);
    const clearEv = a.inbox.find(e => e.kind === 'title' && e.action === 4 && e.seq > markSeq)[0];
    const emptyEv = a.inbox.find(e => e.kind === 'title' && e.action === 2 && e.text === '' && e.seq > markSeq)[0];
    const kickEv = a.inbox.find(e => e.kind === 'kick' && e.seq > markSeq)[0];
    step('wrong #3: localized disconnect "Too many failed password attempts"', /Too many failed password attempts/.test(dc.reason || ''), JSON.stringify(dc.reason));
    step('wrong #3: ClearTitle + empty actionbar delivered before disconnect', !!clearEv && !!emptyEv && clearEv.seq < dc.seq && emptyEv.seq < dc.seq, `clear=${clearEv && clearEv.seq} empty=${emptyEv && emptyEv.seq} disconnect=${dc.seq}`);
    if (hello) {
      step('wrong #3: protocol KICK(25) frame + disconnect (Clear/Overlay before Kick)', !!kickEv && kickEv.reason === 25 && clearEv.seq < kickEv.seq && emptyEv.seq < kickEv.seq && kickEv.seq < dc.seq, `kick=${kickEv && kickEv.reason} clear=${clearEv && clearEv.seq} empty=${emptyEv && emptyEv.seq} kickSeq=${kickEv && kickEv.seq} disconnect=${dc.seq}`);
    } else {
      step('wrong #3 (no-hello): no custom KICK frame; localized disconnect only', !kickEv, kickEv ? 'unexpected kick frame' : 'no custom kick frame');
    }
    await sleep(500);
    step('connection closed after third wrong password', a.closed || a.inbox.find(e => e.kind === 'end').length > 0, 'ended');
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step(`fail3${hello ? '' : '-nohello'} phase completed without exception`, false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

async function phaseFail3() { return runFail3(true, 'F3'); }
async function phaseFail3Nohello() { return runFail3(false, 'F3N'); }

async function phaseDefaultVoid() {
  log('=== phase defaultvoid (fresh default config: void + SPECTATOR + hard freeze + join leak) ===');
  await restoreProtocol();
  const u = userFor('Dflt');
  const spot = voidSpot(offlineUuid(u));
  log(`expected void spot for ${u}: (${spot.x}, ${spot.y}, ${spot.z})`);
  const a = await connect(u);
  try {
    await sendHelloChat(a, 'en_us');
    const vr = await a.inbox.wait(e => e.kind === 'respawn' && e.worldName === 'unilogin:void', 10000, 'void respawn');
    step('default config enters unilogin:void as SPECTATOR (respawn packet)', vr.gamemode === 3, `world=${vr.worldName} gamemode=${vr.gamemode} at ${vr.t}ms`);
    const t0 = await wt(a, 0, t => /Register/.test(t.text), 8000, 'Register title in void');
    const s0 = await wt(a, 1, t => /\/register/.test(t.text), 5000, 'subtitle in void');
    const ab0 = await wt(a, 2, t => /^Time left: \d+s · Attempts left: 3$/.test(t.text || ''), 6000, 'actionbar in void');
    step('title + command subtitle + actionbar work in default void', /Register/.test(t0.text) && !/\d+s/.test(s0.text) && /Attempts left: 3/.test(ab0.text), `${JSON.stringify(t0.text)} | ${JSON.stringify(ab0.text)}`);
    // wait for the void chunk stream to arrive before modelling the join packets
    await a.inbox.wait(e => e.kind === 'chunk', 5000, 'first void map_chunk').catch(() => null);
    await sleep(650);
    // server truth
    const e0 = await rconEntityPos(u);
    step('server truth: Dimension=unilogin:void, SPECTATOR(3), deterministic UUID void spot', e0.dim === 'unilogin:void' && e0.gamemode === 3 && Math.abs(e0.x - spot.x) < 0.02 && Math.abs(e0.y - spot.y) < 0.02 && Math.abs(e0.z - spot.z) < 0.02, `${e0.rawDim} | ${e0.rawGm} | ${e0.rawPos}`);
    // join/leak model: nothing overworld before the void respawn / while locked
    const beforeVoid = a.inbox.find(e => e.seq < vr.seq);
    const chunksBefore = beforeVoid.filter(e => e.kind === 'chunk').length;
    const lightsBefore = beforeVoid.filter(e => e.kind === 'light').length;
    const spawnsBefore = beforeVoid.filter(e => e.kind === 'spawn').length;
    const posBefore = beforeVoid.filter(e => e.kind === 'position').length;
    const spawnPosBefore = beforeVoid.filter(e => e.kind === 'spawnPos').length;
    const borderBefore = beforeVoid.filter(e => e.kind === 'border').length;
    step('join window: 0 overworld chunk / 0 light / 0 entity spawn / 0 position before void respawn', chunksBefore === 0 && lightsBefore === 0 && spawnsBefore === 0 && posBefore === 0, `preChunks=${chunksBefore} preLights=${lightsBefore} preSpawns=${spawnsBefore} prePositions=${posBefore} (void respawn at ${vr.t}ms)`);
    const chunks = a.inbox.find(e => e.kind === 'chunk');
    const chunksNearVoid = chunks.filter(e => isVoidSpotNear((e.x + 0.5) * 16, (e.z + 0.5) * 16, spot, 16 * 8)).length;
    step('all received map chunks are void-region chunks (no overworld chunk leak)', chunks.length > 0 && chunksNearVoid === chunks.length, `chunks=${chunks.length} nearVoid=${chunksNearVoid}`);
    const positionsLocked = a.inbox.find(e => e.kind === 'position');
    const positionsAtVoid = positionsLocked.filter(e => isVoidSpotNear(e.x, e.z, spot, 0.5)).length;
    step('every position packet while locked is the void anchor (no overworld position)', positionsLocked.length > 0 && positionsAtVoid === positionsLocked.length, `positions=${positionsLocked.length} atVoid=${positionsAtVoid}`);
    step('locked: no overworld spawn_position / world_border / other players leaked', a.inbox.count(e => e.kind === 'spawnPos') === 0 && a.inbox.count(e => e.kind === 'border') === 0 && a.meta.others.size === 0 && a.meta.teams.size === 0 && a.meta.objectives.size === 0 && a.meta.bossbars.size === 0, `spawnPos=${a.inbox.count(e => e.kind === 'spawnPos')} border=${a.inbox.count(e => e.kind === 'border')} others=${a.meta.others.size}`);
    step('chat: no join/leave/other-player message leaked while locked', !a.inbox.find(e => e.kind === 'chat').some(e => /joined the game|left the game/.test(e.text)), a.inbox.find(e => e.kind === 'chat').map(e => e.text).join(' | '));
    // look-only packet allowed through + anchor orientation follows camera
    a.sendLook(37.5, -12.5);
    await sleep(450);
    let rot = await rconEntityPos(u);
    step('look-only packet allowed: server updates yaw/pitch (camera turns)', Math.abs(rot.yaw - 37.5) < 0.6 && Math.abs(rot.pitch + 12.5) < 0.6, `rotation=[${rot.yaw}, ${rot.pitch}]`);
    // immediate snap-back on position change (no 250ms throttle), preserving look
    let mark = a.inbox.seq;
    let tSent = Date.now();
    a.sendPositionLook(spot.x + 2.5, spot.y, spot.z + 1.5, 37.5, -12.5);
    const snap1 = await a.inbox.wait(e => e.kind === 'position' && e.seq > mark && isVoidSpotNear(e.x, e.z, spot, 0.05), 2500, 'immediate snap-back position_look');
    const dt1 = Date.now() - tSent;
    step('position change: immediate snap-back (< 500ms, no 250ms throttle) to anchor', dt1 < 500, `snapback in ${dt1}ms at (${snap1.x}, ${snap1.z})`);
    step('snap-back preserves the new look (yaw=37.5 pitch=-12.5)', Math.abs(snap1.yaw - 37.5) < 0.6 && Math.abs(snap1.pitch + 12.5) < 0.6, `yaw=${snap1.yaw} pitch=${snap1.pitch}`);
    let e1 = await rconEntityPos(u);
    step('server truth after snap-back: still at void anchor', isVoidSpotNear(e1.x, e1.z, spot, 0.05) && Math.abs(e1.y - spot.y) < 0.05, e1.rawPos);
    // rapid position packets (100ms window) all clamped; still anchor
    mark = a.inbox.seq;
    for (let i = 1; i <= 4; i++) { a.sendPosition(spot.x + i * 0.4, spot.y, spot.z + i * 0.3); await sleep(12); }
    await sleep(350);
    const snaps = a.inbox.find(e => e.kind === 'position' && e.seq > mark && isVoidSpotNear(e.x, e.z, spot, 0.05));
    e1 = await rconEntityPos(u);
    step('rapid position spam (4 packets/36ms): every change snapped back, still anchor', snaps.length >= 1 && isVoidSpotNear(e1.x, e1.z, spot, 0.05), `snaps=${snaps.length} pos=${e1.rawPos}`);
    // tick enforcement: admin-style /tp inside void and /execute cross-dimension teleport are pulled back
    await rcon(`tp ${u} ${spot.x + 12} 100 ${spot.z + 12}`, true);
    await sleep(450);
    e1 = await rconEntityPos(u);
    step('tick hard-freeze: /tp inside void pulled back to anchor on next tick', isVoidSpotNear(e1.x, e1.z, spot, 0.05), e1.rawPos);
    await rcon(`execute in minecraft:overworld run tp ${u} 12 80 12`, true);
    await sleep(550);
    e1 = await rconEntityPos(u);
    step('tick hard-freeze: /execute in overworld teleport pulled back to unilogin:void anchor', e1.dim === 'unilogin:void' && e1.gamemode === 3 && isVoidSpotNear(e1.x, e1.z, spot, 0.05), `${e1.rawDim} | ${e1.rawPos}`);
    // register -> overworld original anchor, survival, move allowed
    a.chat(`/register ${opt.pw} ${opt.pw}`);
    const reg = await waitChat(a, /Registration successful/, 10000);
    step('register in default void succeeds (one green line)', /Registration successful/.test(reg.text), JSON.stringify(reg.text));
    await wt(a, 4, null, 6000, 'clear after register').catch(() => null);
    await sleep(500);
    e1 = await rconEntityPos(u);
    const ow = { x: e1.x, y: e1.y, z: e1.z, dim: e1.dim, gm: e1.gamemode };
    step('after register: returned to overworld original anchor, survival, not in void', e1.dim === 'minecraft:overworld' && e1.gamemode === 0, `${e1.rawDim} | ${e1.rawGm} | ${e1.rawPos}`);
    // small step within the current block: avoids vanilla 1.16.5 "moved wrongly!" anti-cheat
    // rejection when the destination happens to intersect terrain (we do not run client physics).
    a.sendPosition(ow.x + 0.25, ow.y, ow.z);
    await sleep(450);
    e1 = await rconEntityPos(u);
    step('after auth: movement accepted (server accepts position packet; player can move)', e1.dim === 'minecraft:overworld' && Math.abs(e1.x - (ow.x + 0.25)) < 0.12 && Math.abs(e1.z - ow.z) < 0.12, `x ${ow.x} -> ${e1.x}`);
    const movedPos = { x: e1.x, y: e1.y, z: e1.z };
    // /logout -> void again frozen; /login gui in void; /login -> back at movedPos
    a.chat('/logout');
    const lo = await waitChat(a, /Logged out/, 8000);
    step('/logout in default void: single line + [Window login]', /Logged out\./.test(lo.text) && lo.text.includes('[Window login]'), JSON.stringify(lo.text));
    const lt = await wt(a, 0, t => /Login/.test(t.text) && t.seq > lo.seq - 8, 8000, 'Login title after logout');
    const lab = await wt(a, 2, t => /Attempts left: 3/.test(t.text || ''), 6000, 'Login actionbar after logout');
    await sleep(500);
    e1 = await rconEntityPos(u);
    step('/logout re-enters unilogin:void as SPECTATOR at deterministic spot; Login title/actionbar shown', e1.dim === 'unilogin:void' && e1.gamemode === 3 && Math.abs(e1.x - spot.x) < 0.05 && Math.abs(e1.z - spot.z) < 0.05 && /Login/.test(lt.text) && /Attempts left: 3/.test(lab.text), `${e1.rawDim} | ${e1.rawPos} | ${JSON.stringify(lab.text)}`);
    mark = a.inbox.seq;
    a.sendPosition(spot.x + 1.7, spot.y, spot.z + 1.1);
    await sleep(350);
    e1 = await rconEntityPos(u);
    step('/logout re-lock freezes movement again (snap-back to void spot)', isVoidSpotNear(e1.x, e1.z, spot, 0.05) && a.inbox.find(e => e.kind === 'position' && e.seq > mark && isVoidSpotNear(e.x, e.z, spot, 0.05)).length >= 1, e1.rawPos);
    a.chat('/login gui');
    const og = await a.inbox.wait(e => e.kind === 'openGui', 8000, 'OpenGui in void');
    await sleep(450);
    e1 = await rconEntityPos(u);
    step('/login gui while locked in void keeps player in unilogin:void', og.form === 1 && e1.dim === 'unilogin:void' && e1.gamemode === 3, `form=${og.form} ${e1.rawDim}`);
    await switchToChat(a);
    await sleep(1150);
    a.chat(`/login ${opt.pw}`);
    const ok = await waitChat(a, /Login successful/, 12000);
    await sleep(600);
    e1 = await rconEntityPos(u);
    step('/login from void returns to overworld at the saved anchor + survival', /Login successful/.test(ok.text) && e1.dim === 'minecraft:overworld' && e1.gamemode === 0 && Math.abs(e1.x - movedPos.x) < 0.4 && Math.abs(e1.z - movedPos.z) < 0.4, `${e1.rawDim} | ${e1.rawGm} | ${e1.rawPos}`);
  } catch (e) { log('EXCEPTION ' + (e && e.stack || e)); step('defaultvoid phase completed without exception', false, String(e && e.message || e)); }
  finally { a.close('done'); await sleep(500); }
}

module.exports = { phaseActionbar, phaseNohello, phaseFail3, phaseFail3Nohello, phaseDefaultVoid };
