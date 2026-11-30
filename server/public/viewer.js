'use strict';

/*
 * AnyPhone — tarayıcı istemcisi
 * ----------------------------
 * Sunucudan H.264 (AVCC/length-prefixed) alır, WebCodecs ile çözer, canvas'a çizer.
 * Dokunma hareketlerini tap/swipe olarak host'a gönderir.
 */

const $ = (id) => document.getElementById(id);

const canvas = $('screen');
const ctx = canvas.getContext('2d', { alpha: false, desynchronized: true });

const state = {
  ws: null,
  endpoint: null,
  decoder: null,
  cfg: null,
  lastTs: 0,
  frames: 0,
  bytes: 0,
  fps: 0,
  kbps: 0,
  lastFrameAt: 0,
  droppedDelta: 0,
  manualClose: false,
  retry: 0,
  gotConfig: false,
};

// ---- yardımcılar -----------------------------------------------------------
function b64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function send(obj) {
  if (state.ws && state.ws.readyState === WebSocket.OPEN) {
    state.ws.send(JSON.stringify(obj));
  }
}

function setStatus(text, cls) {
  const el = $('status');
  el.textContent = text;
  el.className = 'pill ' + cls;
}

function showPlaceholder(show, title, sub) {
  const p = $('placeholder');
  p.style.display = show ? 'flex' : 'none';
  if (title) p.querySelector('.ph-title').textContent = title;
  if (sub) p.querySelector('.ph-sub').textContent = sub;
}

// ---- WebSocket -------------------------------------------------------------
function buildUrl(endpoint, room, pin) {
  let base = (endpoint || '').trim();
  if (!base) base = location.host;
  base = base.replace(/^https?:\/\//, '').replace(/\/+$/, '');
  if (!/^[^/]+:\d+$/.test(base) && !base.includes(':')) base = base + ':8787';
  const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
  const q = new URLSearchParams({ room, role: 'viewer', pin, device: 'web' });
  return `${proto}${base}/ws?${q.toString()}`;
}

function connect(endpoint, room, pin) {
  closeSocket();
  state.manualClose = false;
  state.gotConfig = false;
  state.retry = 0;
  const url = buildUrl(endpoint, room, pin);
  state.endpoint = { endpoint, room, pin };
  open(url);
}

function open(url) {
  setStatus('bağlanıyor…', 'pill-wait');
  let ws;
  try {
    ws = new WebSocket(url);
  } catch (e) {
    setStatus('adres hatalı', 'pill-off');
    return;
  }
  ws.binaryType = 'arraybuffer';
  state.ws = ws;

  ws.onopen = () => {
    state.retry = 0;
    setStatus('sunucuya bağlı', 'pill-wait');
    showPlaceholder(true, 'Host bekleniyor', 'Hedef telefonda AnyPhone servisi çalışmıyor ya da ekran izni verilmedi.');
  };

  ws.onmessage = (ev) => {
    if (typeof ev.data === 'string') {
      let msg;
      try { msg = JSON.parse(ev.data); } catch { return; }
      onServerMessage(msg);
    } else {
      onVideoPacket(ev.data);
    }
  };

  ws.onclose = (ev) => {
    const reasons = {
      4003: 'PIN hatalı',
      4004: 'Oda bulunamadı (sunucu config.json)',
      4009: 'Odada zaten bir host var',
      1006: 'Sunucuya ulaşılamadı',
    };
    const why = reasons[ev.code] || `bağlantı kapandı (${ev.code})`;
    setStatus(why, 'pill-off');
    showPlaceholder(true, 'Bağlantı yok', why);
    if (!state.manualClose && state.endpoint && ev.code !== 4003 && ev.code !== 4004) {
      const delay = Math.min(8000, 700 * Math.pow(1.7, state.retry++));
      setTimeout(() => {
        if (!state.manualClose && state.endpoint) open(buildUrl(state.endpoint.endpoint, state.endpoint.room, state.endpoint.pin));
      }, delay);
    }
  };

  ws.onerror = () => { /* onclose hallediyor */ };
}

function closeSocket() {
  state.manualClose = true;
  if (state.ws) {
    try { state.ws.close(); } catch { /* yoksay */ }
    state.ws = null;
  }
  resetDecoder();
  state.cfg = null;
}

function onServerMessage(msg) {
  switch (msg.type) {
    case 'hello':
      if (msg.hostOnline) setStatus('host hazır', 'pill-on');
      else setStatus('host bekleniyor', 'pill-wait');
      break;
    case 'host-joined':
      setStatus('host bağlandı', 'pill-wait');
      break;
    case 'host-left':
      setStatus('host ayrıldı', 'pill-off');
      showPlaceholder(true, 'Host ayrıldı', 'Hedef telefonda servis durdurulmuş olabilir.');
      resetDecoder();
      state.cfg = null;
      break;
    case 'config':
      onConfig(msg);
      break;
    case 'notice':
      setStatus(msg.message || 'host uyarısı', 'pill-wait');
      break;
    case 'unlock-result':
      setStatus(msg.ok ? '🔓 kilit açıldı' : ('🔒 ' + (msg.message || 'açılamadı')), msg.ok ? 'pill-on' : 'pill-off');
      break;
    case 'error':
      setStatus(msg.message || 'sunucu hatası', 'pill-off');
      break;
    default:
      break;
  }
}

// ---- VideoCodec ------------------------------------------------------------
function resetDecoder() {
  if (state.decoder) {
    try { state.decoder.close(); } catch { /* yoksay */ }
    state.decoder = null;
  }
  state.gotConfig = false;
  state.lastTs = 0;
}

function onConfig(cfg) {
  if (!cfg || !cfg.codec || !cfg.description) return;
  if (!('VideoDecoder' in window)) {
    setStatus('tarayıcı WebCodecs desteklemiyor', 'pill-off');
    showPlaceholder(true, 'Desteklenmiyor', 'Chrome/Edge (Android 8+) gerekir. Firefox ve eski Safari çalışmaz.');
    return;
  }

  state.cfg = cfg;
  canvas.width = cfg.width;
  canvas.height = cfg.height;

  if (!state.decoder) {
    state.decoder = new VideoDecoder({
      output: onFrame,
      error: (e) => {
        console.error('[decoder]', e);
        resetDecoder();
      },
    });
  }

  try {
    state.decoder.configure({
      codec: cfg.codec,
      description: b64ToBytes(cfg.description),
      optimizeForLatency: true,
      hardwareAcceleration: 'no-preference',
    });
    state.gotConfig = true;
  } catch (e) {
    console.error('[configure]', e);
  }
}

function onFrame(frame) {
  try {
    ctx.drawImage(frame, 0, 0, canvas.width, canvas.height);
  } finally {
    frame.close();
  }
  state.frames++;
  state.lastFrameAt = performance.now();
  showPlaceholder(false);
}

function onVideoPacket(buf) {
  if (!state.gotConfig || !state.decoder) return;
  const view = new DataView(buf);
  if (view.byteLength < 10 || view.getUint8(0) !== 1) return;

  const tsRaw = Number(view.getBigInt64(1, false));
  const flags = view.getUint8(9);
  const key = (flags & 1) === 1;
  const ts = tsRaw > state.lastTs ? tsRaw : state.lastTs + 1;
  state.lastTs = ts;
  state.bytes += view.byteLength;

  // Aşırı birikme varsa ara kareleri at, keyframe bekle.
  if (!key && state.decoder.decodeQueueSize > 12) {
    state.droppedDelta++;
    return;
  }

  try {
    state.decoder.decode(new EncodedVideoChunk({
      type: key ? 'key' : 'delta',
      timestamp: ts,
      data: new Uint8Array(buf, 10),
    }));
  } catch (e) {
    console.warn('[decode]', e.message);
  }
}

// ---- Durum çubuğu ----------------------------------------------------------
setInterval(() => {
  state.fps = state.frames;
  state.kbps = Math.round((state.bytes * 8) / 1000);
  state.frames = 0;
  state.bytes = 0;
  const bits = [];
  if (state.cfg) bits.push(`${state.cfg.width}×${state.cfg.height}`);
  bits.push(`${state.fps} fps`);
  bits.push(`${state.kbps} kbps`);
  if (state.droppedDelta) bits.push(`atılan ${state.droppedDelta}`);
  $('stats').textContent = bits.join(' · ');

  if (state.gotConfig && performance.now() - state.lastFrameAt > 2500) {
    showPlaceholder(true, 'Görüntü yok', 'Host ekran izni vermemiş olabilir (ekran kapalıysa görüntü siyah olur).');
  }
}, 1000);

// ---- Dokunma ---------------------------------------------------------------
const MAX_SWIPE_POINTS = 32;
let gesture = null;

function toDevice(ev) {
  const r = canvas.getBoundingClientRect();
  const x = ((ev.clientX - r.left) / r.width) * canvas.width;
  const y = ((ev.clientY - r.top) / r.height) * canvas.height;
  return { x: clamp(x, 0, canvas.width - 1), y: clamp(y, 0, canvas.height - 1) };
}

function clamp(v, lo, hi) { return Math.max(lo, Math.min(hi, v)); }

function pushPoint(p) {
  const pts = gesture.points;
  const last = pts[pts.length - 1];
  if (last) {
    const d = Math.hypot(p.x - last.x, p.y - last.y);
    if (d < 6) return;
    gesture.travel += d;
  }
  pts.push(p);
  if (pts.length > MAX_SWIPE_POINTS * 2) {
    // seyrelt
    gesture.points = pts.filter((_, i) => i % 2 === 0 || i === pts.length - 1);
  }
}

canvas.addEventListener('pointerdown', (ev) => {
  if (!ev.isPrimary) return;
  if (ev.pointerType === 'mouse' && ev.button !== 0) return;
  ev.preventDefault();
  canvas.setPointerCapture(ev.pointerId);
  const p = toDevice(ev);
  gesture = { startAt: performance.now(), points: [p], travel: 0 };
});

canvas.addEventListener('pointermove', (ev) => {
  if (!gesture || !ev.isPrimary) return;
  ev.preventDefault();
  pushPoint(toDevice(ev));
});

function finishGesture(ev) {
  if (!gesture || !ev.isPrimary) return;
  const g = gesture;
  gesture = null;
  const p = toDevice(ev);
  const duration = performance.now() - g.startAt;

  if (duration < 320 && g.travel < 14) {
    send({ t: 'tap', x: Math.round(p.x), y: Math.round(p.y) });
    return;
  }
  const pts = g.points.slice();
  const last = pts[pts.length - 1];
  if (!last || Math.hypot(p.x - last.x, p.y - last.y) > 4) pts.push(p);
  if (pts.length < 2) return;
  send({
    t: 'swipe',
    points: pts.map((q) => [Math.round(q.x), Math.round(q.y)]),
    ms: Math.round(clamp(duration, 80, 6000)),
  });
}

canvas.addEventListener('pointerup', finishGesture);
canvas.addEventListener('pointercancel', (ev) => { if (ev.isPrimary) gesture = null; });

// Fare tekerleği -> dikey kaydırma
canvas.addEventListener('wheel', (ev) => {
  if (!state.gotConfig) return;
  ev.preventDefault();
  const r = canvas.getBoundingClientRect();
  const x = ((ev.clientX - r.left) / r.width) * canvas.width;
  const y = ((ev.clientY - r.top) / r.height) * canvas.height;
  const dist = clamp(Math.abs(ev.deltaY) * 2.2, 60, canvas.height * 0.55);
  const dir = ev.deltaY > 0 ? 1 : -1;
  send({
    t: 'swipe',
    points: [
      [Math.round(x), Math.round(clamp(y + dir * dist * 0.5, 0, canvas.height - 1))],
      [Math.round(x), Math.round(clamp(y - dir * dist * 0.5, 0, canvas.height - 1))],
    ],
    ms: 180,
  });
}, { passive: false });

// ---- Kontrol butonları -----------------------------------------------------
document.querySelectorAll('[data-key]').forEach((btn) => {
  btn.addEventListener('click', () => {
    const key = btn.getAttribute('data-key');
    if (key === 'wake') send({ t: 'wake' });
    else send({ t: 'key', key });
  });
});

$('btn-text').addEventListener('click', () => {
  const text = prompt('Hedef telefondaki odaklı metin alanına yazılacak metin:');
  if (text !== null) send({ t: 'text', text });
});

// Kilit acma: PIN yalnizca bu sekmede (sessionStorage) tutulur, sunucuya komutla gider.
$('btn-unlock').addEventListener('click', () => {
  const stored = sessionStorage.getItem('anyphone_lock_pin') || '';
  const entered = prompt('Telefonun kilit PIN’i (yalnız bu sekmede tutulur):', stored);
  if (entered === null) return;
  const pin = entered.trim();
  if (!/^\d{4,12}$/.test(pin)) {
    setStatus('PIN 4-12 haneli sayı olmalı', 'pill-off');
    return;
  }
  sessionStorage.setItem('anyphone_lock_pin', pin);
  setStatus('🔓 kilit açılıyor…', 'pill-wait');
  send({ t: 'unlock', pin });
});

$('btn-full').addEventListener('click', async () => {
  try {
    if (!document.fullscreenElement) await document.documentElement.requestFullscreen();
    else await document.exitFullscreen();
  } catch { /* yoksay */ }
});

// ---- Bağlanma paneli -------------------------------------------------------
const params = new URLSearchParams(location.search);
const roomParam = params.get('room') || '';
const pinParam = params.get('pin') || '';
const serverParam = params.get('server') || '';

$('in-room').value = roomParam || 'home';
if (pinParam) $('in-pin').value = pinParam;
if (serverParam) $('in-server').value = serverParam;
else if (location.protocol.startsWith('http')) $('in-server').value = location.host;

function startFromForm() {
  const room = $('in-room').value.trim();
  const pin = $('in-pin').value;
  const server = $('in-server').value.trim();
  if (!room || !pin) {
    $('connect-error').textContent = 'Oda ve PIN gerekli.';
    return;
  }
  $('connect-panel').classList.add('hidden');
  connect(server, room, pin);
}

$('btn-go').addEventListener('click', startFromForm);
$('btn-connect').addEventListener('click', () => {
  $('connect-panel').classList.remove('hidden');
  closeSocket();
  setStatus('bağlı değil', 'pill-off');
});

if (roomParam && pinParam) {
  $('connect-panel').classList.add('hidden');
  connect(serverParam || location.host, roomParam, pinParam);
} else {
  showPlaceholder(true, 'Bağlantı kurulmadı', 'Sunucu adresi, oda ve PIN girerek başla.');
}

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && state.ws && state.ws.readyState === WebSocket.OPEN) {
    send({ t: 'resume' });
  }
});
