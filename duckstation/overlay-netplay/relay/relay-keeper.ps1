# PS1App netplay relay keeper — double-click launcher target.
# Shows Persian status; heals once; ensures the hidden watchdog is running.
# v2 SYMMETRIC: manages BOTH emulator instances — either device can host.
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
$ErrorActionPreference = 'SilentlyContinue'

$relayDir = $PSScriptRoot
$relayPs1 = Join-Path $relayDir 'relay-w.ps1'
$watchdogPs1 = Join-Path $relayDir 'relay-watchdog.ps1'

function Get-WatchdogPids {
    @(Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
        Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -match 'relay-watchdog\.ps1' } |
        ForEach-Object { [int]$_.ProcessId })
}

Write-Host ''
Write-Host '===== رله نت‌پلی PS1App =====' -ForegroundColor Cyan

# ---- Watchdog (always-alive keeper; dedupe extras, oldest wins) ----
$wdPids = Get-WatchdogPids
if ($wdPids.Count -gt 1) {
    $wdPids | Sort-Object | Select-Object -Skip 1 | ForEach-Object {
        try { Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue } catch { }
    }
    Start-Sleep -Milliseconds 500
    $wdPids = Get-WatchdogPids
}
if ($wdPids.Count -ge 1) {
    Write-Host 'نگهبان رله: فعاله ✅ (هر ۱۰ ثانیه هر دو دستگاه را چک می‌کند)' -ForegroundColor Green
} else {
    Start-Process -FilePath 'powershell' -WindowStyle Hidden `
        -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File',('"{0}"' -f $watchdogPs1)
    Start-Sleep -Seconds 2
    if ((Get-WatchdogPids).Count -ge 1) {
        Write-Host 'نگهبان رله: راه‌اندازی شد ✅' -ForegroundColor Green
    } else {
        Write-Host 'نگهبان رله: راه‌اندازی نشد ❌' -ForegroundColor Red
    }
}

# ---- relayW (Windows) ----
$udp = Get-NetUDPEndpoint -LocalPort 8123 -ErrorAction SilentlyContinue
$tcp = Get-NetTCPConnection -LocalPort 9000 -State Listen -ErrorAction SilentlyContinue
if ($udp -and $tcp) {
    Write-Host 'رله ویندوز (UDP 8123 + TCP 9000): فعاله ✅' -ForegroundColor Green
} else {
    Write-Host 'رله ویندوز: خاموشه — راه‌اندازی می‌کنم…' -ForegroundColor Yellow
    Start-Process -FilePath 'powershell' -WindowStyle Hidden `
        -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File',('"{0}"' -f $relayPs1)
    Start-Sleep -Seconds 4
    $udp = Get-NetUDPEndpoint -LocalPort 8123 -ErrorAction SilentlyContinue
    $tcp = Get-NetTCPConnection -LocalPort 9000 -State Listen -ErrorAction SilentlyContinue
    if ($udp -and $tcp) {
        Write-Host 'رله ویندوز: راه‌اندازی شد ✅' -ForegroundColor Green
    } else {
        Write-Host 'رله ویندوز: راه‌اندازی نشد ❌' -ForegroundColor Red
    }
}

# ---- both devices: connection + tunnel + relayA ----
adb start-server 2>$null | Out-Null
$devices = @(
    @('127.0.0.1:5555', 'بازیکن ۱'),
    @('127.0.0.1:5575', 'بازیکن ۲')
)
foreach ($e in $devices) {
    $serial = $e[0]; $name = $e[1]
    adb connect $serial 2>$null | Out-Null
    $pat = [regex]::Escape($serial) + '\s+device'
    $dev = (adb devices 2>$null) -match $pat
    if (-not $dev) {
        Write-Host "$($name) (BlueStacks): در دسترس نیست ⚠️  — بازش کن؛ نگهبان خودش وصل می‌کند." -ForegroundColor Yellow
        continue
    }
    Write-Host "$($name) (BlueStacks): وصل است ✅" -ForegroundColor Green

    $rev = (adb -s $serial reverse --list 2>$null) -match '9000'
    if ($rev) {
        Write-Host "تونل adb روی $($name): فعاله ✅" -ForegroundColor Green
    } else {
        adb -s $serial reverse tcp:9000 tcp:9000 2>$null | Out-Null
        Start-Sleep -Seconds 1
        $rev = (adb -s $serial reverse --list 2>$null) -match '9000'
        if ($rev) {
            Write-Host "تونل adb روی $($name): راه‌اندازی شد ✅" -ForegroundColor Green
        } else {
            Write-Host "تونل adb روی $($name): راه‌اندازی نشد ❌" -ForegroundColor Red
        }
    }

    $relayA = adb -s $serial shell "ps -A 2>/dev/null | grep -w relay" 2>$null
    if ($relayA -match '\brelay\b') {
        Write-Host "رله داخل $($name): فعاله ✅" -ForegroundColor Green
    } else {
        Write-Host "رله داخل $($name): خاموشه — راه‌اندازی می‌کنم…" -ForegroundColor Yellow
        adb -s $serial shell "nohup /data/local/tmp/relay 10.0.2.15 8123 127.0.0.1 9000 > /data/local/tmp/relayA.log 2>&1 &" 2>$null
        Start-Sleep -Seconds 2
        $relayA = adb -s $serial shell "ps -A 2>/dev/null | grep -w relay" 2>$null
        if ($relayA -match '\brelay\b') {
            Write-Host "رله داخل $($name): راه‌اندازی شد ✅" -ForegroundColor Green
        } else {
            Write-Host "رله داخل $($name): راه‌اندازی نشد ❌" -ForegroundColor Red
        }
    }
}

Write-Host '=============================' -ForegroundColor Cyan
Write-Host ''
Write-Host 'حالا هر دستگاهی می‌تواند میزبان باشد — نقش‌ها آزاد است 🎮' -ForegroundColor Cyan
Write-Host 'این پنجره را می‌توانی ببندی؛ نگهبان مخفی کار می‌کند.' -ForegroundColor Gray
Start-Sleep -Seconds 4
