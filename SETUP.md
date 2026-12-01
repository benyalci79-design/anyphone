# AnyPhone — Kurulum Kılavuzu

İki telefon arasında çalışan uzaktan ekran ve kontrol sistemi.
Bilgisayar gerekmez, internet gerekmez. İki telefon aynı Wi-Fi'da olur, yeter.

---

## Ne kuracağız?

**Eski telefon** → `AnyPhone.apk`
Ekranı yayınlar, gelen dokunmaları uygular.

**Yeni telefon** → `AnyPhoneIzleyici.apk`
Eski telefonun ekranını gösterir, dokunmaları gönderir.

Her iki telefon da **Android 8 veya üstü** olmalı.

---

# BÖLÜM 1 — Host telefon (eski telefon)

## Adım 1. Uygulamayı kur

1. `AnyPhone.apk` dosyasını telefona kopyala.
   USB ile yapacaksan: **Dahili depolama → Download** klasörüne at.
2. Telefonda **Dosyalar → İndirilenler** klasörünü aç.
3. `AnyPhone.apk` dosyasına dokun.
4. **Yükle**'ye bas.

Kurulum sırasında iki uyarı çıkabilir:

- *"Bilinmeyen kaynaklara izin verilmiyor"* → **Ayarlar**'a git, izni ver.
- *Play Protect uyarısı* → **Ayrıntılar → Yine de yükle**.

Kurulum bitince **Aç**'a bas. Çekmecede **AnyPhone** simgesi görünür ve görünür kalır.

Uygulama ilk açılışta **ebeveyn şifresi** belirlemeni ister.
En az 4 karakter gir, ikinci alana tekrar yaz, **Kaydet**.

Bu şifre her girişte sorulur; çocuk uygulamayı açsa bile ayarları göremez.
Şifreyi unutursan tek çözüm uygulamayı kaldırıp yeniden kurmaktır.

## Adım 2. Üç izni ver

Uygulamanın içindeki düğmelerle sırayla:

**Erişilebilirlik iznini ver**
Açılan listede *AnyPhone Uzaktan Kontrol*'ü bul ve aç.
Bu izin olmadan sadece izlersin, dokunamazsın.

**Pil optimizasyonundan çıkar**
İzin ver. Bu olmadan sistem uygulamayı arka planda kapatır.

**Otomatik başlatma izni (ekran üstü)**
Aç. Yeniden başlatma sonrası kendini başlatabilmesi için gerekli.

## Adım 3. Xiaomi kullanıyorsan iki ayar daha

**Otomatik başlatma**
Ayarlar → Uygulamalar → AnyPhone → Otomatik başlatma → açık.

**Arka planda pencere açma**
Uygulama bilgisi → Diğer izinler → *Arka planda çalışırken yeni pencereler açın* → **Her zaman izin ver**.

Xiaomi, Redmi veya Poco değilse bu adımı atla.

## Adım 4. Ayarları kontrol et

Uygulama açıkken üstteki alanlar:

- **Sunucu adresi** → boş bırak
- **Oda** → `home`
- **PIN** → `482913`
- **Ekranı açık tut** → işaretli

**Kaydet**'e bas.

## Adım 5. Yayını başlat

**Ekran iznini ver ve başlat** düğmesine bas.

Android "AnyPhone ile kayıt veya yayınlama başlatılsın mı?" diye sorar.
**Şimdi başlat**'a bas.

Bu kadar. Yayın başladı, bildirim çıkmıyor, simge çekmecede duruyor.
Telefon artık aynı ağdaki izleyicilere açık.

---

# BÖLÜM 2 — İzleyici telefon (yeni telefon)

## Adım 1. Uygulamayı kur

1. `AnyPhoneIzleyici.apk` dosyasını telefona kopyala.
2. **Dosyalar → İndirilenler** klasöründen aç.
3. **Yükle**'ye bas, sonra **Aç**.

## Adım 2. Bağlan

Uygulama açılınca aynı ağdaki host telefonu kendi bulur.

Birkaç saniye içinde şu düğme çıkar:

> 📱 192.168.1.37:8787 (bağlan)

Dokun. Görüntü 1-2 saniye içinde gelir.

Bulamazsa düğme yerine elle gir:

- **Host IP** → `192.168.1.37:8787`
- **PIN** → `482913`
- **Bağlan**

Host telefonun IP'sini şuradan öğrenirsin: Ayarlar → Wi-Fi → bağlı ağ → IP adresi.

## Adım 3. Kullan

| Ne yaparsın | Ne olur |
|---|---|
| Ekrana dokunursun | Host'ta dokunma |
| Parmağını sürüklersin | Host'ta kaydırma |
| `◀` | Geri |
| `●` | Ana ekran |
| `▣` | Son uygulamalar |
| `≡` | Bildirim paneli |
| `⌨` | Metin gönder |
| `⛓` | Bağlantı paneli |

---

# BÖLÜM 3 — Ağ

İki telefon **aynı Wi-Fi** ağında olmalı.

Bir şey çalışmıyorsa ilk bakılacak yer modem ayarıdır:
**İstemci izolasyonu / AP isolation** kapalı olmalı.
Misafir ağları bunu genelde açık tutar; normal ağa bağlan.

İnternet gerekmiyor. Hotspot da olur: host telefonda hotspot aç, izleyici ona bağlansın.

---

# BÖLÜM 4 — Sorun giderme

**İzleyici host'u bulamıyor**
IP'yi elle gir. Modemde istemci izolasyonunu kapat.

**PIN hatalı diyor**
İki tarafta da aynı PIN olmalı: `482913`.

**Görüntü gelmiyor**
Host telefonda yayın başlamamış. Uygulamayı aç, *Ekran iznini ver ve başlat*.

**Görüntü siyah**
Host telefonun ekranı kapalı. Ekranı aç, uyku süresini uzat.

**Dokunma çalışmıyor**
Erişilebilirlik izni kapalı. Ayarlar → Erişilebilirlik → AnyPhone → kapat, tekrar aç.

**Ebeveyn şifresini unuttum**
Uygulamayı kaldırıp yeniden kur. İzinleri ve ayarları tekrar yapman gerekir.

**Yeniden başlatınca kendisi başlamadı**
Telefonun kilidini bir kez aç. İlk açılışta sistem şifreleme yüzünden bunu senin yapman gerekiyor.

---

# BÖLÜM 5 — Bilmen gerekenler

- **Ekran kapalıyken görüntü siyah olur.** Telefonu şarjda tut, ekranı açık bırak.
- **Sürükleme gecikmelidir.** Parmak kalkınca uygulanır, canlı değildir.
- **DRM içerik siyah görünür.** Netflix, bazı bankacılık uygulamaları.
- **Tek izleyici** aynı anda bağlanabilir.
- **iOS host olamaz.** iPhone ekranını yayınlayamaz.
- **Aynı ağ zorunlu.** Farklı ağlardan bağlanmak için PC'deki sunucu modu gerekir.

**Güvenlik**

PIN varsayılanı `482913`. Aynı ağdaki biri tahmin edebilir; istersen değiştir.
Yayın trafiği LAN içinde şifresiz.
Sadece kendi cihazlarında kullan.

---

# Ek — İsteğe bağlı: bilgisayardan izleme

Telefon yerine bilgisayardan izlemek istersen:

1. Bilgisayarda `anyphone\server` klasöründe `node server.js` çalıştır.
2. Host uygulamasında sunucu adresine `ws://PC-IP:8787` yaz.
3. Tarayıcıda `https://PC-IP:8443/?room=home&pin=482913` aç.
   Sertifika uyarısında *Gelişmiş → devam* de.

Bu mod isteğe bağlıdır. İki telefon arası kullanım için gerekmez.
