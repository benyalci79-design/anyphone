'use strict';

/*
 * Otomatik decode testi: gercek host'a baglanir, WebCodecs ile cozer ve
 * sonucu sunucudaki /probe ucnoktasina bildirir. Headless Chrome ile calistirilir.
 */

const params = new URLSearchParams(location.search);
const room = params.get('room') || 'home';
const pin = params.get('pin') || '';

let decoder = null;
let cfg = null;
let frames = 0;
let keys = 0;
let lastTs = 0;
let done = false;
let errText = '';

function b64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function report(status) {
  if (status !== 'config' && done) return;
  if (status !== 'config') done = true;
  const q = new URLSearchParams({
    status,
    frames: String(frames),
    keys: String(keys),
    codec: cfg ? cfg.codec : '',
    w: cfg ? String(cfg.width) : '0',
    h: cfg ? String(cfg.height) : '0',
    err: errText,
  });
  fetch('/probe?' + q.toString()).catch(() => {});
}

const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
const ws = new WebSocket(`${proto}${location.host}/ws?room=${room}&role=viewer&pin=${encodeURIComponent(pin)}&device=probe`);
ws.binaryType = 'arraybuffer';

ws.onopen = () => console.log('probe: baglandi');

ws.onmessage = (ev) => {
  if (typeof ev.data === 'string') {
    let msg;
    try { msg = JSON.parse(ev.data); } catch { return; }
    if (msg.type !== 'config') return;

    cfg = msg;
    report('config');
    if (!('VideoDecoder' in window)) {
      errText = 'webcodecs-yok';
      report('fail');
      return;
    }
    decoder = new VideoDecoder({
      output: (frame) => {
        frame.close();
        frames++;
        if (frames === 1) console.log('probe: ilk kare cozuldu');
        if (frames >= 10) report('ok');
      },
      error: (e) => {
        errText = String(e && e.message ? e.message : e);
        report('fail');
      },
    });
    try {
      decoder.configure({
        codec: msg.codec,
        description: b64ToBytes(msg.description),
        optimizeForLatency: true,
      });
    } catch (e) {
      errText = 'configure: ' + e.message;
      report('fail');
    }
    return;
  }

  if (!decoder) return;
  const view = new DataView(ev.data);
  if (view.byteLength < 10 || view.getUint8(0) !== 1) return;
  const key = (view.getUint8(9) & 1) === 1;
  const tsRaw = Number(view.getBigInt64(1));
  const ts = tsRaw > lastTs ? tsRaw : lastTs + 1;
  lastTs = ts;
  if (key) keys++;
  try {
    decoder.decode(new EncodedVideoChunk({
      type: key ? 'key' : 'delta',
      timestamp: ts,
      data: new Uint8Array(ev.data, 10),
    }));
  } catch (e) {
    errText = 'decode: ' + e.message;
    report('fail');
  }
};

ws.onerror = () => { errText = 'ws-hata'; report('fail'); };

setTimeout(() => { if (!done) report(frames > 0 ? 'partial' : 'timeout'); }, 10000);

