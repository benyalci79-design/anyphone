# AnyPhone: relay sunucusu + Cloudflare Tunnel (ucretsiz, ayni Wi-Fi gerekmez)
#
# Kullanim:  .\start-all.ps1
# Kapatmak icin: Ctrl+C (once tunel, sonra sunucu kapanir)
#
# Not: Quick Tunnel adresi her baslatmada degisir. Kalici adres icin
#      Cloudflare named tunnel (alan adi gerekir) veya Tailscale Funnel kullan.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$cf = Join-Path $root 'tools\cloudflared.exe'

if (-not (Test-Path $cf)) {
    Write-Host "cloudflared bulunamadi: $cf" -ForegroundColor Red
    Write-Host "Indir: https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe"
    exit 1
}

# 1) Relay sunucusunu ayri pencerede baslat
Write-Host "Relay sunucusu baslatiliyor..." -ForegroundColor Cyan
$node = Start-Process -FilePath 'node' -ArgumentList 'server.js' `
    -WorkingDirectory (Join-Path $root 'server') -WindowStyle Minimized -PassThru
Start-Sleep -Seconds 2

if ($node.HasExited) {
    Write-Host "Sunucu baslatilamadi (port 8787 dolu olabilir)." -ForegroundColor Red
    exit 1
}

# 2) Yerel adres bilgisi
$ip = (Get-NetIPAddress -AddressFamily IPv4 |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
    Select-Object -First 1).IPAddress
$cfg = Get-Content (Join-Path $root 'server\config.json') -Raw | ConvertFrom-Json
$room = ($cfg.rooms.PSObject.Properties | Select-Object -First 1)
Write-Host ""
Write-Host "Yerel (PC'den):  http://127.0.0.1:8787/?room=$($room.Name)&pin=$($room.Value)" -ForegroundColor Green
Write-Host "LAN (tarayici):  https://${ip}:8443/?room=$($room.Name)&pin=$($room.Value)" -ForegroundColor Green
Write-Host "  (kendinden imzali sertifika: tarayicida 'Gelismis -> devam et')" -ForegroundColor DarkGray
Write-Host "Host uygulamasi: ws://${ip}:8787" -ForegroundColor DarkGray
Write-Host "Tunel adresi birazdan asagida gorunecek (https://....trycloudflare.com)" -ForegroundColor Yellow
Write-Host ""

# 3) Tuneli on planda calistir (URL'yi konsola yazar)
try {
    & $cf tunnel --url http://127.0.0.1:8787 --no-autoupdate
} finally {
    if (-not $node.HasExited) { Stop-Process -Id $node.Id -Force }
}
