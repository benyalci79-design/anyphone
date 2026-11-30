'use strict';

/*
 * Gercek host'a karsi izleyici testi:
 *   node test-viewer.js [ws://127.0.0.1:8787] [saniye]
 * Video paketlerini sayar, ardindan bir sistem tusu gonderip kontrol hattini dogrular.
 */

const WebSocket = require('ws');

const BASE = process.argv[2] || 'ws://127.0.0.1:8787';
const SECONDS = parseInt(process.argv[3] || '6', 10);
const ROOM = process.env.ROOM || 'home';
const PIN = process.env.PIN || '482913';

const url = `${BASE}/ws?room=${ROOM}&role=viewer&pin=${encodeURIComponent(PIN)}&device=test-viewer`;
const ws = new WebSocket(url);
ws.binaryType = 'arraybuffer';

let frames = 0;
let keyFrames = 0;
let bytes = 0;
let config = null;
let firstFrameAt = 0;

ws.on('open', () => console.log('viewer baglandi:', BASE));

ws.on('message', (data, isBinary) => {
  if (!isBinary) {
    const msg = JSON.parse(data.toString('utf8'));
    if (msg.type === 'config') {
      config = msg;
      console.log(`config: codec=${msg.codec} ${msg.width}x${msg.height} avcC=${msg.description.length} b64 karakter`);
    } else if (msg.type === 'host-joined') {
      console.log('host-joined');
    } else if (msg.type === 'notice') {
      console.log('host uyarisi:', msg.message);
    }
    return;
  }
  const view = new DataView(data);
  if (view.getUint8(0) !== 1) return;
  frames++;
  bytes += view.byteLength;
  if ((view.getUint8(9) & 1) === 1) keyFrames++;
  if (!firstFrameAt) firstFrameAt = Date.now();
});

const startedAt = Date.now();
const timer = setInterval(() => {
  const sec = ((Date.now() - startedAt) / 1000).toFixed(0);
  console.log(`  t=${sec}s kare=${frames} keyframe=${keyFrames} toplam=${(bytes / 1024).toFixed(0)} KB`);

  if (frames > 0 && config) {
    console.log(`\nSONUC: video akiyor (${config.width}x${config.height}, ${config.codec})`);
    console.log(`  ${frames} kare, ${keyFrames} keyframe, ${(bytes / 1024).toFixed(0)} KB`);
    console.log('  ilk kare gecikmesi:', firstFrameAt ? (firstFrameAt - startedAt) + ' ms' : 'yok');
    clearInterval(timer);
    console.log('\nkontrol hatti testi: "notifications" tusu gonderiliyor');
    ws.send(JSON.stringify({ t: 'key', key: 'notifications' }));
    setTimeout(() => {
      ws.send(JSON.stringify({ t: 'key', key: 'back' }));
      console.log('kontrol komutlari gonderildi, kapatiliyor');
      setTimeout(() => { ws.close(); process.exit(0); }, 500);
    }, 3000);
  } else if (Date.now() - startedAt > SECONDS * 1000) {
    console.log('\nSONUC: video gelmedi (config=' + !!config + ', kare=' + frames + ')');
    clearInterval(timer);
    ws.close();
    process.exit(2);
  }
}, 1000);
