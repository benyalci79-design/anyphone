# AnyPhone

İki Android telefon arasında, **bilgisayar ve internet gerektirmeyen** uzaktan ekran + kontrol sistemi.

Eski telefonu yayınlayan host, yeni telefonu izleyen istemci yapar. İki telefon aynı Wi-Fi ağındaysa
doğrudan konuşurlar: arada sunucu, bulut veya relay yoktur.

```
[ Eski telefon ]                              [ Yeni telefon ]
 AnyPhone (host)                              AnyPhone İzleyici
 MediaProjection → H.264  ────  Wi-Fi  ────►  MediaCodec → ekran
 AccessibilityService     ◄───  Wi-Fi  ────   dokunma / tus / metin
 :8787 gömülü WebSocket sunucusu + mDNS
```

## İki uygulama

| Uygulama | Paket | Görev |
|---|---|---|
| **AnyPhone** (host) | `com.ylc.anyphone` | Ekranı yakalar, H.264'e kodlar, telefonda WebSocket sunucusu çalıştırır, gelen komutları uygular |
| **AnyPhone İzleyici** | `com.ylc.anyphone.viewer` | mDNS ile host'u bulur, H.264'ü MediaCodec ile çözer, dokunma/tuş gönderir |

Kurulum için: [kurulum.txt](kurulum.txt) (adım adım, düz metin) veya [SETUP.md](SETUP.md).

## Ebeveyn kontrolü modeli

- Host uygulamasının simgesi çekmecede **görünür** ve gizlenemez.
- Ayarlar ekranı **ebeveyn şifresi** ile korunur: ilk açılışta belirlenir, sonraki girişlerde sorulur.
  Şifre düz metin olarak saklanmaz; rastgele tuz + PBKDF2-HMAC-SHA256 ile türetilen özet tutulur.
- İzleyici bağlantısı PIN ile sınırlıdır ve aynı anda tek izleyici bağlanabilir.
- Yalnızca kendi cihazlarında veya velayetin altındaki çocuğun cihazında kullan.

## Gereksinimler

- Android 8.0+ (API 26)
- İki telefon aynı Wi-Fi'da; modemde istemci izolasyonu kapalı
- Host'ta: erişilebilirlik izni (dokunma için), pil muafiyeti, ekran üstü izni
- Xiaomi/HyperOS'ta ek olarak: otomatik başlatma + "arka planda pencere açma" izni

## Derleme

```powershell
cd android
.\gradlew.bat :app:assembleDebug      # host  → app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :viewer:assembleDebug   # viewer → viewer/build/outputs/apk/debug/viewer-debug.apk
```

Gereksinim: JDK 17, Android SDK (platform 36, build-tools 36), `local.properties` içinde `sdk.dir`.

Hazır APK'lar: `dist/` klasöründe.

## Proje yapısı

```
android/
  app/            host uygulaması (Java)
    .../CaptureService.java     ekran yakalama + kodlama + sunucu yönetimi
    .../ScreenEncoder.java      MediaCodec H.264 kodlayıcı
    .../LocalWsServer.java      telefondaki WebSocket sunucusu (izleyici bağlanır)
    .../NsdAdvertiser.java      mDNS tanıtımı (_anyphone._tcp)
    .../ControlService.java     AccessibilityService: jest/tuş/metin enjeksiyonu
    .../AutoStartActivity.java  açılışta görünmez tetikleyici
    .../SetupActivity.java      ayar/izin ekranı
  viewer/         izleyici uygulaması (Java)
    .../MainActivity.java       UI + WebSocket istemcisi + mDNS keşfi
    .../PlayerDecoder.java      MediaCodec H.264 çözücü
server/           (opsiyonel) PC relay'i + tarayıcı istemcisi
tools/            cloudflared (repoda yok, indirilir)
dist/             derlenmiş APK'lar
```

## Opsiyonel: PC / tarayıcı modu

Telefonlar farklı ağlardaysa veya bilgisayardan izlemek istiyorsan `server/` klasörü kullanılabilir:

```powershell
cd server
npm install
node server.js          # http://<ip>:8787  (host ws://)
                        # https://<ip>:8443 (tarayıcı izleyici, WebCodecs için)
```

`server/gen-cert.ps1` kendinden imzalı sertifika üretir. Host uygulamasındaki "Sunucu adresi"
alanı boşsa uygulama tamamen telefon içi modda çalışır.

## Bilinen sınırlar

- Aynı ağ zorunlu (yerel modda)
- Android 14+ her oturumda ekran izni ister; otomatik onayda diyalog ~0,5 sn görünür
- Yeniden başlatma sonrası cihazın bir kez kilidinin açılması gerekir
- Ekran kapalıyken görüntü siyah olur; DRM içerik yayınlanmaz
- Aynı anda tek izleyici
- iOS host olamaz

## Lisans

Kişisel kullanım için geliştirilmiş bir araçtır. Yalnızca kendi cihazlarında kullan.
