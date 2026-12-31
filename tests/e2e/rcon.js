#!/usr/bin/env node
'use strict';
/* Minimal Source RCON client for graceful-stop verification (local throw-away test only). */
const net = require('net');
const args = {};
for (let i = 2; i < process.argv.length; i++) {
  const a = process.argv[i];
  if (a.startsWith('--')) { const eq = a.indexOf('='); if (eq > 0) args[a.slice(2, eq)] = a.slice(eq + 1); else { args[a.slice(2)] = process.argv[i + 1]; i++; } }
}
const host = args.host || '127.0.0.1';
const port = Number(args.port || 25595);
const password = args.password || '';
if (!password) { console.error('--password is required'); process.exit(1); }
const command = args.cmd || 'list';
let id = 1;
function packet(type, body) {
  const b = Buffer.from(body, 'utf8');
  const len = 4 + 4 + b.length + 2;
  const p = Buffer.alloc(4 + len);
  p.writeInt32LE(len, 0); p.writeInt32LE(id++, 4); p.writeInt32LE(type, 8);
  b.copy(p, 12); p.writeInt16LE(0, 12 + b.length);
  return p;
}
const sock = net.connect(port, host, () => sock.write(packet(3, password)));
let buf = Buffer.alloc(0);
let authed = false;
sock.on('data', chunk => {
  buf = Buffer.concat([buf, chunk]);
  while (buf.length >= 4) {
    const len = buf.readInt32LE(0);
    if (len < 10 || len > 8192) { break; }
    if (buf.length < 4 + len) break;
    const body = buf.subarray(4, 4 + len); buf = buf.subarray(4 + len);
    if (body.length < 10) continue;
    const type = body.readInt32LE(4);
    const text = body.subarray(8, body.length - 2).toString('utf8');
    if (!authed) {
      if (type === 2) { authed = true; sock.write(packet(2, command)); }
      else { console.error('RCON auth failed (type=' + type + ')'); process.exit(2); }
    } else if (type === 0 || type === 2) {
      if (text.length) console.log('RCON< ' + text);
      if (type === 0) { sock.end(); clearTimeout(timer); }
    }
  }
});
sock.on('error', e => { console.error('RCON error', e.message); process.exit(3); });
const timer = setTimeout(() => { console.error('RCON timeout'); process.exit(4); }, 15000);
