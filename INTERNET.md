# İnternet üzerinden erişim (ücretsiz, aynı Wi-Fi gerekmez)

Telefon başka bir ağdaysa sunucuyu dışarı açmak yeterli. **Cloudflare Tunnel** bunu ücretsiz ve
port yönlendirme olmadan yapar (modem / CGNAT derdi yok).

## Başlatma

```powershell
cd C:\Users\YLCBAYRAM\Documents\deepseek-harness\default-workspace\anyphone
.\start-all.ps1
```

Script relay sunucusunu başlatır ve `cloudflared` ile tünel açar; konsolda şuna benzer bir adres yazar:

```
https://rastgele-kelimeler.trycloudflare.com
```

- Uygulamada (host) **sunucu adresi**: `wss://rastgele-kelimeler.trycloudflare.com`
- Tarayıcıda (viewer): `https://rastgele-kelimeler.trycloudflare.com/?room=home&pin=482913`

`cloudflared.exe` `tools\` altında; yoksa indir:
`https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe`

## Ölçülen sonuçlar (bu makine)

| Ölçüm | Sonuç |
|---|---|
| WSS bağlantı | ~410 ms |
| İlk kare | ~450 ms |
| Akış | ~13 kare/sn, ~1,2 MB / 8 sn |

## Sınırlar

- **Quick Tunnel adresi her açılışta değişir.** Adres değişince uygulamadaki sunucu adresini
  güncellemek gerekir (viewer'daki `?room=&pin=` linki de değişir).
- PC açık kalmak zorunda: sunucu ve tünel orada çalışıyor.
- Cloudflare quick tunnel'ın uptime garantisi yok; kişisel/deneme kullanımı için uygundur.
- Bağlantı Cloudflare üzerinden geçtiği için ev LAN'ına göre ~40-80 ms ek gecikme olur.

## Kalıcı (sabit) adres isteyenler

| Yol | Ücret | Not |
|---|---|---|
| **Tailscale Funnel** | Ücretsiz | Sabit `https://<makine>.<tailnet>.ts.net`; Tailscale hesabı gerekir |
| Cloudflare **named tunnel** | Ücretsiz | Kendi alan adınız + Cloudflare hesabı gerekir |
| VPS (Oracle free tier vb.) | Ücretsiz/ücretli | Sunucu 7/24 orada çalışır, PC'ye ihtiyaç kalmaz |

## Notlar

- Yeniden başlatmada `adb reverse` gerekmez; bu yol tamamen Wi-Fi/internet üzerinden çalışır.
- `tools\cloudflared.exe` ~53 MB; silinirse yukarıdaki adresten yeniden indirilir.
- Güvenlik: PIN `server\config.json` içinde; internete açıkken mutlaka değiştir ve güçlü tut.
