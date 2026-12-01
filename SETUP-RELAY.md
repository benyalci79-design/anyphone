# Uzak mod: ücretsiz relay kurulumu

Aynı Wi-Fi olmadan çalışmak için arada **herkese açık bir relay** gerekir.
İki telefon da internete çıkar; host relay'e bağlanır, izleyici de aynı relay'e bağlanır.

```
[Çocuğun telefonu]  --wss-->  [Relay (bulut)]  <--wss--  [Ebeveyn telefonu]
```

Bu belge ücretsiz seçenekleri ve kurulumu anlatır.

---

## Seçenek A — Render (en kolay, ücretsiz)

Repo public olduğu için birkaç tıkla kurulur; `render.yaml` hazır.

1. https://render.com → **Get Started** → GitHub ile giriş.
2. **New +** → **Blueprint** → `benyalci79-design/anyphone` deposunu seç → **Connect**.
3. Render `render.yaml`'ı okur; **Apply** de. Build bitince adres verilir:
   `https://anyphone-relay.onrender.com` (sonunda ek olabilir, konsoldan kopyala).
4. Kontrol: tarayıcıda `https://<adres>/healthz` → `{"ok":true,...}` görmelisin.
5. **PIN'i değiştir** (önerilir): Render → servis → Environment → **Add Environment Variable**
   - Key: `ANYPHONE_ROOMS`
   - Value: `{"home":"SENIN-PININ"}`
   → Save (otomatik yeniden deploy eder).

### Uygulamalarda

| Alan | Değer |
|---|---|
| Host (çocuk telefonu) → Sunucu adresi | `wss://<adres>` |
| Host → Oda / PIN | `home` / belirlediğin PIN |
| İzleyici → Sunucu/Relay adresi | `wss://<adres>` |
| İzleyici → Oda / PIN | aynı değerler |

İzleyicide alan `wss://` ile başlıyorsa uygulama **relay moduna** geçer; `IP:port` yazarsan
yerel (LAN) modda çalışır.

### Sınırlar

- Ücretsiz plan: servis **15 dk trafik olmazsa uyur**. Host telefonda uygulama açıkken
  WebSocket + 15 sn ping olduğu için uyanık kalır; bağlantı koparsa ilk bağlanma 30–60 sn sürebilir.
- Aylık 750 saat ücretsiz instance süresi (tek servis için yeterli).
- Relay trafiği şifreli (wss) ama uçtan uca değil; PIN'i güçlü tut.

---

## Seçenek B — Ücretsiz VPS (7/24, uyumaz)

Örnek: **Oracle Cloud Always Free** (ARM VM), Google Cloud e2-micro, AWS t3.micro (12 ay).

```bash
# VM içinde
sudo apt update && sudo apt install -y nodejs npm git
git clone https://github.com/benyalci79-design/anyphone.git
cd anyphone/server
npm install
ANYPHONE_ROOMS='{"home":"PININ"}' PORT=8787 node server.js
```

Kalıcı çalışsın diye systemd:

```ini
# /etc/systemd/system/anyphone.service
[Unit]
Description=AnyPhone Relay
After=network.target

[Service]
WorkingDirectory=/home/ubuntu/anyphone/server
Environment=PORT=8787
Environment=ANYPHONE_ROOMS={"home":"PININ"}
ExecStart=/usr/bin/node server.js
Restart=always

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl enable --now anyphone
```

Güvenlik duvarında **8787** açılmalı. TLS için Caddy/Nginx reverse proxy (`wss://`) önerilir;
proxy yoksa uygulamada `ws://<vps-ip>:8787` kullanılır (şifresiz, önerilmez).

Docker ile alternatif:

```bash
cd anyphone/server
docker build -t anyphone-relay .
docker run -d --restart unless-stopped -p 8787:8787 \
  -e ANYPHONE_ROOMS='{"home":"PININ"}' anyphone-relay
```

---

## Seçenek C — PC + Cloudflare Tunnel (hızlı test)

Bilgisayarda:

```powershell
cd anyphone
.\start-all.ps1
```

Konsolda `https://xxx.trycloudflare.com` çıkar. Host ve izleyicide `wss://xxx.trycloudflare.com`.
Adres her açılışta değişir; kalıcı kullanım için A veya B.

---

## Hangi mod ne zaman?

| Durum | Mod |
|---|---|
| Aynı ev/ağ | Yerel (IP:port) — en düşük gecikme |
| Farklı ağlar, 7/24 | Relay (VPS) |
| Farklı ağlar, hızlı test | Relay (Render veya tünel) |

Yerel mod her zaman çalışmaya devam eder; relay modu ek bir seçenektir.
