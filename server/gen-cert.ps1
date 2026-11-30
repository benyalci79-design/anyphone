# Yerel HTTPS sertifikasi uretir (tarayici izleyici icin opsiyonel).
#
# Kullanim:  .\gen-cert.ps1
# Cikti:     certs\cert.pem, certs\key.pem
#
# Not: sertifika kendinden imzalidir; tarayici "guvenli degil" uyarisi verir,
#      "Gelismis -> devam et" denir. PC'nin IP'si degisirse yeniden uretin.

$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot 'certs'
New-Item -ItemType Directory -Force -Path $dir | Out-Null

$openssl = $null
foreach ($c in @(
    'C:\Program Files\Git\usr\bin\openssl.exe',
    'openssl'
)) {
    if ($c -eq 'openssl' -or (Test-Path $c)) { $openssl = $c; break }
}
if (-not $openssl) {
    Write-Host "openssl bulunamadi. Git for Windows kuruluysa genelde vardir." -ForegroundColor Red
    exit 1
}

# Bu makinenin IPv4 adresi
$ip = (Get-NetIPAddress -AddressFamily IPv4 |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
    Select-Object -First 1).IPAddress

& $openssl req -x509 -newkey rsa:2048 -nodes `
    -keyout (Join-Path $dir 'key.pem') `
    -out (Join-Path $dir 'cert.pem') `
    -days 3650 -subj '/CN=AnyPhone' `
    -addext "subjectAltName=IP:$ip,IP:127.0.0.1,DNS:localhost"

Write-Host "Sertifika olusturuldu: $dir (IP: $ip)" -ForegroundColor Green
