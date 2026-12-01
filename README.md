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

## Sürümleme ve otomatik derleme

- Sürüm bilgisinin tek kaynağı: [`version.json`](version.json) (`versionCode`, `versionName`, APK adresleri).
- `main` dalına her push'ta GitHub Actions (`.github/workflows/build.yml`):
  1. `versionCode`'u bir artırır (`1.0.<code>`),
  2. iki APK'yı derler (host + izleyici),
  3. `v<version>` etiketiyle GitHub Release oluşturur, APK'ları ve `SHA256SUMS.txt`'i ekler,
  4. güncellenmiş `version.json`'u depoya geri işler (`[skip ci]`).
- APK'lara erişim: **Actions → son çalışma → artifacts** veya **Releases** sayfası.
- Yerel derlemede sürümü elle vermek için: `./gradlew :app:assembleDebug "-PversionCode=5" "-PversionName=1.0.5"`.
- Not: depo **özel** olduğu için Release/artifact indirmeleri GitHub oturumu ister; uygulama içi
  otomatik güncelleme için herkese açık bir adres (public repo, kendi sunucun veya bir dosya deposu) gerekir.

### Uygulama içi güncelleme

Depo **public** olduğunda güncelleme tamamen otomatiktir:

- Host uygulaması açılışta `version.json`'u okur (`raw.githubusercontent.com`).
- Yeni `versionCode` varsa **güncelleme ekranı** açılır: sürüm karşılaştırması, indirme çubuğu,
  ardından Android kurulum ekranı. Güncelleme yapılmadan ayar ekranına girilemez.
- Hedef cihazda APK **arka planda indirilir** (servis başlarken); kurulum onayı kullanıcıya aittir —
  Android, APK kurulumunu uygulamaya bırakmaz.
- Bir kez **"Bilinmeyen kaynaklardan yükleme"** izni verilmelidir
  (Ayarlar → Uygulamalar → AnyPhone → Özel izinler).
- İnternet yoksa sürüm kontrolü sessizce atlanır ve uygulama normal açılır.

## Lisans

Kişisel kullanım için geliştirilmiş bir araçtır. Yalnızca kendi cihazlarında kullan.
