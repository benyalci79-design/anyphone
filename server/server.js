'use strict';

/*
 * AnyPhone relay sunucusu
 * -----------------------
 * Telefonlar NAT arkasinda oldugu icin iki taraf da bu sunucuya DISARI baglanir.
 * Sunucu sadece aktarim yapar (AnyDesk'in relay/TURN fallback mantigi).
 *
 * Roller:
 *   host   = eski telefon (ekrani yayinlayan, kontrolu uygulayan)
 *   viewer = yeni telefon / tarayici (izleyen, dokunma gonderen)
 *
 * Kimlik dogrulama: oda adi + PIN. PIN sunucuda tanimli, iki taraf da ayni PIN'i gonderir.
 */

const http = require('http');
const https = require('https');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { execFile } = require('child_process');
const { WebSocketServer } = require('ws');

const PORT = parseInt(process.env.PORT || '8787', 10);
const HOST = process.env.BIND || '0.0.0.0';
const MAX_PAYLOAD = 8 * 1024 * 1024;

// ---- Oda / PIN tanimi -------------------------------------------------------
// config.json: { "rooms": { "home": "123456" } }
// veya ortam degiskeni: ANYPHONE_ROOMS='{"home":"123456"}'
let roomsConfig = { home: '123456' };
try {
  // Ortam degiskeni varsa once o (bulut kurulumlarda PIN'i depoya yazmamak icin)
  if (process.env.ANYPHONE_ROOMS) {
    roomsConfig = JSON.parse(process.env.ANYPHONE_ROOMS);
  } else {
    const cfgPath = path.join(__dirname, 'config.json');
    if (fs.existsSync(cfgPath)) {
      const raw = JSON.parse(fs.readFileSync(cfgPath, 'utf8'));
      if (raw && raw.rooms) roomsConfig = raw.rooms;
    }
  }
} catch (e) {
  console.error('[config] okunamadi:', e.message);
}

const rooms = new Map(); // roomId -> { pin, host, viewers:Set }

// ---- adb yardimcilari (uzaktan kilit acma) ----------------------------------
function findAdb() {
  if (process.env.ADB) return process.env.ADB;
  const exe = process.platform === 'win32' ? 'adb.exe' : 'adb';
  const candidates = [
    process.env.ANDROID_HOME && path.join(process.env.ANDROID_HOME, 'platform-tools', exe),
    process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'Android', 'Sdk', 'platform-tools', exe),
    '/usr/bin/adb',
    '/usr/local/bin/adb',
  ].filter(Boolean);
  for (const c of candidates) {
    try {
      if (fs.existsSync(c)) return c;
    } catch { /* yoksay */ }
  }
  return 'adb'; // PATH'te ara
}

function adb(args, timeoutMs = 8000) {
  const bin = findAdb();
  return new Promise((resolve) => {
    execFile(bin, args, { timeout: timeoutMs, windowsHide: true }, (err, stdout, stderr) => {
      resolve({ ok: !err, out: (stdout || '').trim(), err: err ? (stderr || err.message).trim() : '' });
    });
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let unlockBusy = false;
let lastUnlockAt = 0;

/** Ekrani uyandirir, kilit ekranini kaydirir, PIN'i girer ve Enter'a basar. */
async function unlockDevice(pin) {
  const now = Date.now();
  if (unlockBusy || now - lastUnlockAt < 4000) {
    return { ok: false, message: 'cok sik deneme, biraz bekle' };
  }
  unlockBusy = true;
  lastUnlockAt = now;
  try {
    const dev = await adb(['devices']);
    if (!/device\s*$/m.test(dev.out)) {
      return { ok: false, message: 'adb cihazi bulunamadi (USB baglantisi?)' };
    }

    const sizeRes = await adb(['shell', 'wm', 'size']);
    const m = sizeRes.out.match(/(\d+)x(\d+)/);
    const w = m ? parseInt(m[1], 10) : 720;
    const h = m ? parseInt(m[2], 10) : 1600;

    // Cihaz zaten aciksa ekrana dokunma (launcher'da istenmeyen hareket olmasin).
    const before = await adb(['shell', 'dumpsys', 'trust']);
    const beforeLocked = /deviceLocked=1/.test(before.out);
    if (!beforeLocked) {
      return { ok: true, message: 'cihaz zaten acik' };
    }

    await adb(['shell', 'input', 'keyevent', 'KEYCODE_WAKEUP']);
    await sleep(500);
    // Sifresiz kilitta dogrudan kaldirir; sifreli kilitta yok sayilir.
    await adb(['shell', 'wm', 'dismiss-keyguard']);
    await sleep(400);
    // Yukari kaydir: PIN alanini ortaya cikarir.
    await adb(['shell', 'input', 'swipe',
      String(Math.round(w / 2)), String(Math.round(h * 0.85)),
      String(Math.round(w / 2)), String(Math.round(h * 0.35)), '220']);
    await sleep(700);

    if (pin && /^[0-9]{4,12}$/.test(pin)) {
      await adb(['shell', 'input', 'text', pin]);
      await sleep(350);
      await adb(['shell', 'input', 'keyevent', '66']);
      await sleep(900);
    }

    const trust = await adb(['shell', 'dumpsys', 'trust']);
    const lockedMatch = trust.out.match(/deviceLocked=(\d)/);
    const locked = lockedMatch ? lockedMatch[1] === '1' : true;

    if (locked) {
      return { ok: false, message: pin ? 'PIN kabul edilmedi ya da ekran uyanmadi' : 'PIN gerekli' };
    }
    return { ok: true, message: 'kilit acildi' };
  } finally {
    unlockBusy = false;
  }
}

function getRoom(id) {
  let r = rooms.get(id);
  if (!r) {
    r = { pin: roomsConfig[id], host: null, viewers: new Set() };
    rooms.set(id, r);
  }
  return r;
}

function safeEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  const ba = Buffer.from(a);
  const bb = Buffer.from(b);
  if (ba.length !== bb.length) return false;
  return crypto.timingSafeEqual(ba, bb);
}

// ---- Statik dosyalar --------------------------------------------------------
const PUBLIC_DIR = path.join(__dirname, 'public');
const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.json': 'application/json; charset=utf-8',
};

function serveStatic(req, res) {
  const url = new URL(req.url, 'http://localhost');
  let pathname = decodeURIComponent(url.pathname);
  if (pathname === '/' || pathname === '') pathname = '/index.html';

  if (pathname === '/healthz') {
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ ok: true, rooms: [...rooms.keys()] }));
    return;
  }

  // Tarayici decode testi sonucu (public/probe.html)
  if (pathname === '/probe') {
    const q = url.searchParams;
    console.log(`[probe] status=${q.get('status')} frames=${q.get('frames')} keys=${q.get('keys')}`
      + ` codec=${q.get('codec')} ${q.get('w')}x${q.get('h')} err=${q.get('err') || '-'}`);
    res.writeHead(200, { 'content-type': 'text/plain' });
    res.end('ok');
    return;
  }

  const safe = path.normalize(pathname).replace(/^([/\\])+/, '');
  const file = path.join(PUBLIC_DIR, safe);
  if (!file.startsWith(PUBLIC_DIR)) {
    res.writeHead(403).end('forbidden');
    return;
  }
  fs.readFile(file, (err, data) => {
    if (err) {
      res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
      res.end('bulunamadi');
      return;
    }
    res.writeHead(200, {
      'content-type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream',
      'cache-control': 'no-store',
    });
    res.end(data);
  });
}

// ---- HTTP + HTTPS (tarayici icin guvenli baglam gerekir) -------------------
// WebCodecs yalnizca guvenli baglamda (https veya localhost) calisir. Bu yuzden
// ayni relay hem http (host uygulamasi) hem https (tarayici) uzerinden yayin yapar.
const HTTPS_PORT = parseInt(process.env.HTTPS_PORT || '8443', 10);
const CERT_DIR = path.join(__dirname, 'certs');
const CERT_FILE = process.env.TLS_CERT || path.join(CERT_DIR, 'cert.pem');
const KEY_FILE = process.env.TLS_KEY || path.join(CERT_DIR, 'key.pem');

const httpServer = http.createServer(serveStatic);

let httpsServer = null;
try {
  if (fs.existsSync(CERT_FILE) && fs.existsSync(KEY_FILE)) {
    httpsServer = https.createServer(
      { cert: fs.readFileSync(CERT_FILE), key: fs.readFileSync(KEY_FILE) },
      serveStatic);
  }
} catch (e) {
  console.warn('[tls] sertifika yuklenemedi:', e.message);
}

// ---- WebSocket --------------------------------------------------------------
const wssList = [];

function attachWs(server) {
  const w = new WebSocketServer({ server, path: '/ws', maxPayload: MAX_PAYLOAD });
  w.on('connection', onConnection);
  wssList.push(w);
  return w;
}

function sendJson(ws, obj) {
  if (ws && ws.readyState === ws.OPEN) {
    ws.send(JSON.stringify(obj));
  }
}

function onConnection(ws, req) {
  const url = new URL(req.url, 'http://localhost');
  const roomId = url.searchParams.get('room') || '';
  const role = url.searchParams.get('role') || '';
  const pin = url.searchParams.get('pin') || '';
  const device = (url.searchParams.get('device') || '').slice(0, 64);

  if (!roomId || (role !== 'host' && role !== 'viewer')) {
    ws.close(4000, 'room ve role gerekli');
    return;
  }

  const room = getRoom(roomId);
  if (!room.pin) {
    ws.close(4004, 'boyle bir oda yok');
    return;
  }
  if (!safeEqual(pin, String(room.pin))) {
    ws.close(4003, 'PIN hatali');
    return;
  }

  ws.roomId = roomId;
  ws.role = role;
  ws.device = device;
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; });

  console.log(`[+] ${role} baglandi room=${roomId} device=${device || '-'} peer=${req.socket.remoteAddress}`);

  if (role === 'host') {
    if (room.host && room.host.readyState === room.host.OPEN) {
      ws.close(4009, 'odada zaten host var');
      return;
    }
    room.host = ws;
    for (const v of room.viewers) sendJson(v, { type: 'host-joined', device });
    sendJson(ws, { type: 'hello', role: 'host', viewers: room.viewers.size });
  } else {
    room.viewers.add(ws);
    sendJson(ws, { type: 'hello', role: 'viewer', hostOnline: !!room.host, device: room.host ? room.host.device : '' });
    if (room.host) sendJson(room.host, { type: 'viewer-joined', device });
  }

  ws.on('message', (data, isBinary) => {
    if (isBinary) {
      // Sadece host video gonderir; viewer'lara aktar.
      if (role !== 'host') return;
      for (const v of room.viewers) {
        if (v.readyState === v.OPEN) v.send(data, { binary: true });
      }
      return;
    }
    // Metin: JSON kontrol/sinyal mesaji
    let msg;
    try {
      msg = JSON.parse(data.toString('utf8'));
    } catch {
      return;
    }
    if (!msg || typeof msg !== 'object') return;

    if (role === 'viewer') {
      // Kilit acma komutu host uygulamasina degil, bu makinedeki adb'ye gider.
      if (msg.t === 'unlock') {
        const pin = typeof msg.pin === 'string' ? msg.pin : '';
        unlockDevice(pin)
          .then((res) => sendJson(ws, { type: 'unlock-result', ok: res.ok, message: res.message }))
          .catch((e) => sendJson(ws, { type: 'unlock-result', ok: false, message: 'hata: ' + e.message }));
        return;
      }
      // Diger kontrol komutlari sadece host'a gider.
      if (room.host) sendJson(room.host, msg);
      return;
    }
    // host -> tum viewer'lar
    for (const v of room.viewers) sendJson(v, msg);
  });

  ws.on('close', () => {
    if (role === 'host') {
      if (room.host === ws) room.host = null;
      for (const v of room.viewers) sendJson(v, { type: 'host-left' });
    } else {
      room.viewers.delete(ws);
      if (room.host) sendJson(room.host, { type: 'viewer-left', device });
    }
    console.log(`[-] ${role} ayrildi room=${roomId}`);
  });

  ws.on('error', (err) => console.warn(`[!] ws hata: ${err.message}`));
}

// Kacak baglantilari temizle
const heartbeat = setInterval(() => {
  for (const w of wssList) {
    for (const ws of w.clients) {
      if (ws.isAlive === false) {
        ws.terminate();
        continue;
      }
      ws.isAlive = false;
      try { ws.ping(); } catch { /* yoksay */ }
    }
  }
}, 20000);

// HTTP her zaman acilir (host uygulamasi ws:// ile baglanir)
const wssHttp = attachWs(httpServer);
httpServer.listen(PORT, HOST, () => {
  console.log('AnyPhone relay calisiyor');
  console.log(`  http  : http://<ip>:${PORT}          (host uygulamasi icin)`);
  console.log(`  saglik: http://<ip>:${PORT}/healthz`);
  if (httpsServer) {
    wssHttps = attachWs(httpsServer);
    httpsServer.listen(HTTPS_PORT, HOST, () => {
      console.log(`  https : https://<ip>:${HTTPS_PORT}       (tarayici izleyici icin)`);
      printRooms();
    });
  } else {
    console.warn('  https : YOK — tarayici WebCodecs icin https gerekir (certs/cert.pem).');
    printRooms();
  }
});

let wssHttps = null;

function printRooms() {
  console.log('  odalar:');
  for (const [id, pin] of Object.entries(roomsConfig)) {
    const shown = String(pin).length > 2
      ? String(pin).slice(0, 1) + '*'.repeat(String(pin).length - 2) + String(pin).slice(-1)
      : '**';
    console.log(`   - ${id} (pin ${shown})`);
  }
  if (roomsConfig.home === '123456') {
    console.warn('  UYARI: varsayilan PIN kullaniliyor. config.json ile degistirin.');
  }
}

