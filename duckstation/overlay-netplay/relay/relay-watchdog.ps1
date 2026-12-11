# PS1App netplay relay watchdog (hidden, runs forever, self-healing).
# v2 SYMMETRIC: keeps alive relayW (Windows UDP 8123 + TCP 9000), adb reverse
# tunnels on BOTH BlueStacks instances, and relayA inside each — so either
# device can be the host.
$relayDir = $PSScriptRoot
$relayPs1 = Join-Path $relayDir 'relay-w.ps1'

while ($true) {
    try {
        # 1) Windows relay (relayW)
        $udp = Get-NetUDPEndpoint -LocalPort 8123 -ErrorAction SilentlyContinue
        $tcp = Get-NetTCPConnection -LocalPort 9000 -State Listen -ErrorAction SilentlyContinue
        if (-not $udp -or -not $tcp) {
            Start-Process -FilePath 'powershell' -WindowStyle Hidden `
                -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File',('"{0}"' -f $relayPs1)
            Start-Sleep -Seconds 4
        }

        adb start-server 2>$null | Out-Null
        # 2+3) per-device: adb reverse tunnel + relayA inside
        foreach ($serial in @('127.0.0.1:5555', '127.0.0.1:5575')) {
            adb connect $serial 2>$null | Out-Null
            $pat = [regex]::Escape($serial) + '\s+device'
            $dev = (adb devices 2>$null) -match $pat
            if ($dev) {
                $rev = (adb -s $serial reverse --list 2>$null) -match '9000'
                if (-not $rev) {
                    adb -s $serial reverse tcp:9000 tcp:9000 2>$null | Out-Null
                }

                $relayA = adb -s $serial shell "ps -A 2>/dev/null | grep -w relay" 2>$null
                if (-not ($relayA -match '\brelay\b')) {
                    adb -s $serial shell "nohup /data/local/tmp/relay 10.0.2.15 8123 127.0.0.1 9000 > /data/local/tmp/relayA.log 2>&1 &" 2>$null
                }
            }
        }
    } catch { }
    Start-Sleep -Seconds 10
}
