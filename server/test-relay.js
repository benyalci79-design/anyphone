'use strict';

/*
 * Relay duman testi:  node test-relay.js [ws://127.0.0.1:8787]
 * Host + viewer baglar, video aktarimini ve kontrol mesajlarini dogrular.
 */

const WebSocket = require('ws');

const BASE = process.argv[2] || 'ws://127.0.0.1:8787';
const ROOM = process.env.ROOM || 'home';
const PIN = process.env.PIN || '482913';

function connect(role, pin = PIN) {
  const url = `${BASE}/ws?room=${ROOM}&role=${role}&pin=${encodeURIComponent(pin)}&device=test-${role}`;
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    const timer = setTimeout(() => reject(new Error(`${role}: zaman asimi`)), 5000);
    ws.on('open', () => { clearTimeout(timer); resolve(ws); });
    ws.on('error', (e) => { clearTimeout(timer); reject(e); });
  });
}

function nextMessage(ws, predicate, timeoutMs = 5000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      ws.off('message', onMsg);
      reject(new Error('mesaj beklenirken zaman asimi'));
    }, timeoutMs);
    function onMsg(data, isBinary) {
      if (predicate && !predicate(data, isBinary)) return;
      clearTimeout(timer);
      ws.off('message', onMsg);
      resolve({ data, isBinary });
    }
    ws.on('message', onMsg);
  });
}

function assert(cond, label) {
  if (!cond) throw new Error('BASARISIZ: ' + label);
  console.log('  ok  ' + label);
}

async function main() {
  console.log('relay testi:', BASE, 'oda:', ROOM);

  // Yanlis PIN reddedilmeli
  const bad = await connect('viewer', 'yanlis-pin');
  const badClose = await new Promise((r) => bad.on('close', (code) => r(code)));
  assert(badClose === 4003, 'yanlis PIN 4003 ile reddedildi');

  // Viewer once baglanir (host yok)
  const viewer = await connect('viewer');
  const hello = JSON.parse((await nextMessage(viewer, (d, b) => !b && JSON.parse(d).type === 'hello')).data);
  assert(hello.hostOnline === false, 'viewer hello: host cevrimdisi');

  // Host baglanir, viewer host-joined alir
  const host = await connect('host');
  const joined = JSON.parse((await nextMessage(viewer, (d, b) => !b && JSON.parse(d).type === 'host-joined')).data);
  assert(joined.type === 'host-joined', 'viewer host-joined aldi');
  const hostHello = JSON.parse((await nextMessage(host, (d, b) => !b && JSON.parse(d).type === 'hello')).data);
  assert(hostHello.role === 'host', 'host hello aldi');

  // Host -> viewer video paketi
  const payload = Buffer.from([0x01, 0, 0, 0, 0, 0, 0, 0x10, 0x00, 0x01, 0xde, 0xad, 0xbe, 0xef]);
  host.send(payload);
  const video = await nextMessage(viewer, (d, b) => b === true);
  assert(Buffer.compare(Buffer.from(video.data), payload) === 0, 'video paketi host->viewer aynen gecti');

  // Viewer -> host kontrol mesaji
  viewer.send(JSON.stringify({ t: 'tap', x: 100, y: 200 }));
  const tap = JSON.parse((await nextMessage(host, (d, b) => !b && JSON.parse(d).t === 'tap')).data);
  assert(tap.x === 100 && tap.y === 200, 'kontrol mesaji viewer->host gecti');

  // Host -> viewer config
  host.send(JSON.stringify({ type: 'config', codec: 'avc1.42E01E', width: 720, height: 1280, description: 'AQ==' }));
  const cfg = JSON.parse((await nextMessage(viewer, (d, b) => !b && JSON.parse(d).type === 'config')).data);
  assert(cfg.width === 720, 'config host->viewer gecti');

  // Ikinci host reddedilmeli
  const second = await connect('host').catch(() => null);
  if (second) {
    const code = await new Promise((r) => second.on('close', (c) => r(c)));
    assert(code === 4009, 'ikinci host 4009 ile reddedildi');
  }

  // Host ayrilinca viewer host-left alir
  const leftPromise = nextMessage(viewer, (d, b) => !b && JSON.parse(d).type === 'host-left');
  host.close();
  await leftPromise;
  console.log('  ok  host ayrilinca viewer host-left aldi');

  viewer.close();
  console.log('TUM TESTLER GECTI');
  process.exit(0);
}

main().catch((e) => {
  console.error('TEST HATASI:', e.message);
  process.exit(1);
});
