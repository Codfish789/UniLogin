'use strict';
// UniLogin 1.16.5-Fabric retrofit raw E2E runner (task-107).
const L = require('./retrofit-1165-lib.js');
const fs = require('fs');
const phases = Object.assign({}, require('./retrofit-1165-phases-a.js'), require('./retrofit-1165-phases-b.js'));
(async () => {
  const phase = L.opt.phase;
  L.log(`UniLogin 1.16.5-Fabric RETROFIT raw E2E phase=${phase} userSuffix=${L.opt.user} target=${L.opt.host}:${L.opt.port}`);
  try {
    const names = { actionbar: 'phaseActionbar', nohello: 'phaseNohello', fail3: 'phaseFail3', fail3nohello: 'phaseFail3Nohello', defaultvoid: 'phaseDefaultVoid', lockdown: 'phaseLockdown', chat: 'phaseChat', zero: 'phaseZero', timeout: 'phaseTimeout', alias: 'phaseAlias', dup: 'phaseDup', spectate: 'phaseSpectate', meta: 'phaseMeta', rejoin: 'phaseRejoin' };
    const fn = names[phase] && phases[names[phase]];
    if (typeof fn !== 'function') throw new Error('unknown phase ' + phase);
    await fn();
  } catch (e) { L.log('FATAL ' + (e && e.stack || e)); L.step('runner completed without exception', false, String(e && e.message || e)); }
  const failed = L.steps.filter(s => !s.pass);
  const rec = { phase, user: L.opt.user, pass: failed.length === 0 && L.steps.length > 0, total: L.steps.length, failed: failed.length, failedSteps: failed, steps: L.steps, log: L.logLines };
  if (L.opt.out) fs.writeFileSync(L.opt.out, JSON.stringify(rec, null, 2));
  L.log(`=== RESULT phase=${phase} ${rec.pass ? 'PASS' : 'FAIL'} steps=${L.steps.length} failed=${failed.length} ===`);
  for (const f of failed) L.log(`FAILED-STEP: ${f.name} :: ${f.detail}`);
  process.exit(rec.pass ? 0 : 1);
})();
