# Smoke test for the netlobby server: simulates two users end-to-end.
$ErrorActionPreference = "Stop"
$server = "188.213.196.103"
$port = 8100

function New-Client {
    $c = [Net.Sockets.TcpClient]::new($server, $port)
    $c.ReceiveTimeout = 20000
    $s = $c.GetStream()
    return @{ C = $c; S = $s; R = [IO.StreamReader]::new($s, [Text.Encoding]::UTF8) ; W = [IO.StreamWriter]::new($s, [Text.UTF8Encoding]::new($false)) ; Buf = [Text.StringBuilder]::new() }
}

function Send-Msg($cl, $obj) {
    $line = $obj | ConvertTo-Json -Compress
    $cl.W.WriteLine($line); $cl.W.Flush()
}

function Recv-All($cl) {
    $out = @()
    $cl.S.ReadTimeout = 15000
    while ($true) {
        try {
            $line = $cl.R.ReadLine()
            if ($null -eq $line) { break }
            if ($line.Trim()) { $out += , ($line | ConvertFrom-Json) }
        } catch { break }
    }
    return $out
}

function Expect-Op($cl, $op, $label) {
    $msgs = Recv-All $cl
    $hit = $msgs | Where-Object { $_.op -eq $op }
    if ($hit) { Write-Host "PASS  $label (op=$op)" -ForegroundColor Green; return $msgs }
    Write-Host "FAIL  $label -- expected op=$op got: $(($msgs | ForEach-Object { $_.op }) -join ",")" -ForegroundColor Red
    foreach ($mm in $msgs) { Write-Host "      <<$($mm.op)>> $($mm.msg)$($mm.text)" -ForegroundColor DarkYellow }
    return $null
}

$A = New-Client; $B = New-Client
$stamp = Get-Date -Format "HHmmss"
$ua = "testa$stamp"; $ub = "testb$stamp"

Send-Msg $A @{ op = "register"; username = $ua; display = "Ali Test"; password = "1234"; ver = 1; secq = "Pet?"; seca = "Box" }
$null = Expect-Op $A "auth_ok" "A register ($ua)"
Send-Msg $B @{ op = "register"; username = $ub; display = "Reza Test"; password = "1234"; ver = 1; secq = "Pet?"; seca = "Cat" }
$null = Expect-Op $B "auth_ok" "B register ($ub)"

Send-Msg $A @{ op = "create"; priv = $false; capacity = 2 }
$st = Expect-Op $A "room_state" "A create room"
if (-not $st) { exit 1 }
$code = ($st | Where-Object { $_.op -eq "room_state" })[0].code
Write-Host "      room code: $code" -ForegroundColor Cyan

Send-Msg $B @{ op = "list"; search = $ua }
$rl = Expect-Op $B "room_list" "B list+search by username"
if (-not ($rl | Where-Object { $_.op -eq "room_list" } | ForEach-Object { $_.rooms } | Where-Object { $_.code -eq $code })) { Write-Host "FAIL  room not found in list" -ForegroundColor Red; exit 1 }

Send-Msg $B @{ op = "join"; code = $code }
$null = Expect-Op $B "room_state" "B join"
$null = Expect-Op $A "room_state" "A sees join broadcast"

Send-Msg $B @{ op = "chat"; text = "Hello!" }
$null = Expect-Op $A "chat" "chat A<-B"

Send-Msg $B @{ op = "ready"; v = $true }
$null = Expect-Op $B "room_state" "B ready"
$null = Expect-Op $A "room_state" "A sees ready"

Send-Msg $A @{ op = "start" }
$gsA = Expect-Op $A "game_start" "A game_start"
$gsB = Expect-Op $B "game_start" "B game_start"
if (-not $gsA -or -not $gsB) { exit 1 }
$rport = ($gsA | Where-Object { $_.op -eq "game_start" })[0].port
Write-Host "      relay port: $rport" -ForegroundColor Cyan

$C = New-Client
$uc = "testc$stamp"
Send-Msg $C @{ op = "register"; username = $uc; display = "Sara Test"; password = "1234"; ver = 1; secq = "Pet?"; seca = "Pig" }
$null = Expect-Op $C "auth_ok" "C register ($uc)"
Send-Msg $C @{ op = "join"; code = $code; role = "spectator" }
$js = Expect-Op $C "room_state" "C joins as spectator"
$specOk = $false
if ($js) {
    $rs0 = @($js | Where-Object { $_.op -eq "room_state" })[-1]
    foreach ($x in @($rs0.members)) { if ($x.username -eq $uc -and $x.role -eq "spectator") { $specOk = $true } }
}
if ($specOk) { Write-Host "PASS  C is spectator in room state" -ForegroundColor Green } else { Write-Host "FAIL  C role not spectator" -ForegroundColor Red }
$histOk = $false
if ($js) { $histOk = [bool]($js | Where-Object { $_.op -eq "chat_history" }) }
if ($histOk) { Write-Host "PASS  chat history delivered on join" -ForegroundColor Green } else { Write-Host "FAIL  no chat history on join" -ForegroundColor Red }
Send-Msg $A @{ op = "promote"; username = $uc }
$null = Expect-Op $A "error" "promote rejected while player slots full"
Send-Msg $C @{ op = "ready"; v = $true }
$null = Expect-Op $C "error" "spectator ready rejected"

$udpA = [Net.Sockets.UdpClient]::new(); $udpA.Client.ReceiveTimeout = 3000; $udpA.Connect($server, $rport)
$udpB = [Net.Sockets.UdpClient]::new(); $udpB.Client.ReceiveTimeout = 3000; $udpB.Connect($server, $rport)
$anyA = [Net.IPEndPoint]::new([Net.IPAddress]::Any, 0); $anyB = $anyA
for ($i = 0; $i -lt 3; $i++) {
    [void]$udpA.Send([Text.Encoding]::ASCII.GetBytes("WARM_A$i"), 7); Start-Sleep -Milliseconds 120
    [void]$udpB.Send([Text.Encoding]::ASCII.GetBytes("WARM_B$i"), 7); Start-Sleep -Milliseconds 120
}
Start-Sleep -Milliseconds 300
$udpA.Client.ReceiveTimeout = 300; try { while ($true) { [void]$udpA.Receive([ref]$anyB) } } catch { }
$udpB.Client.ReceiveTimeout = 300; try { while ($true) { [void]$udpB.Receive([ref]$anyA) } } catch { }
$udpA.Client.ReceiveTimeout = 3000; $udpB.Client.ReceiveTimeout = 3000
[void]$udpA.Send([Text.Encoding]::ASCII.GetBytes("MSG_FROM_A"), 10); Start-Sleep -Milliseconds 150
[void]$udpB.Send([Text.Encoding]::ASCII.GetBytes("MSG_FROM_B"), 10)
$gotA = "<timeout>"; $gotB = "<timeout>"
foreach ($try in 1..2) {
    if ($gotA -eq "<timeout>") { try { $gotA = [Text.Encoding]::ASCII.GetString($udpA.Receive([ref]$anyB)) } catch { } }
    if ($gotB -eq "<timeout>") { try { $gotB = [Text.Encoding]::ASCII.GetString($udpB.Receive([ref]$anyA)) } catch { } }
    if ($gotA -ne "<timeout>" -and $gotB -ne "<timeout>") { break }
}
if ($gotA -eq "MSG_FROM_B" -and $gotB -eq "MSG_FROM_A") { Write-Host "PASS  UDP relay A<->B through room port" -ForegroundColor Green } else { Write-Host "FAIL  UDP relay (A got: $gotA / B got: $gotB)" -ForegroundColor Red }
$udpA.Close(); $udpB.Close()

Send-Msg $A @{ op = "leave" }
$lm = Expect-Op $B "room_state" "A left, B gets state"
$hostFlag = $false
if ($lm) {
    foreach ($rs in @($lm | Where-Object { $_.op -eq "room_state" })) {
        foreach ($m in @($rs.members)) { if ($m.username -eq $ub -and $m.host) { $hostFlag = $true } }
    }
}
if ($hostFlag) { Write-Host "PASS  host migrated to B" -ForegroundColor Green } else { Write-Host "FAIL  host migration flag not seen" -ForegroundColor Red }

Send-Msg $B @{ op = "promote"; username = $uc }
$pg = Expect-Op $C "game_start" "C promoted -> game_start"
$promRole = $null
if ($pg) {
    $gsC = @($pg | Where-Object { $_.op -eq "game_start" })
    if ($gsC) { $promRole = $gsC[-1].role }
}
if ($promRole -eq "player") { Write-Host "PASS  C game_start role=player" -ForegroundColor Green } else { Write-Host "FAIL  C game_start role=$promRole" -ForegroundColor Red }

$A2 = New-Client
Send-Msg $A2 @{ op = "login"; username = $ua; password = "1234"; ver = 1 }
$null = Expect-Op $A2 "auth_ok" "A login again (persistence)"

$A3 = New-Client
Send-Msg $A3 @{ op = "login"; username = $ua; password = "WRONG"; ver = 1 }
$null = Expect-Op $A3 "error" "wrong password rejected"

$A4 = New-Client
Send-Msg $A4 @{ op = "secq_get"; username = $ua }
$sq = Expect-Op $A4 "secq_ok" "security question lookup"
Send-Msg $A4 @{ op = "reset_pass"; username = $ua; answer = "Wrong"; newpass = "5678" }
$null = Expect-Op $A4 "error" "wrong security answer rejected"
$A5 = New-Client
Send-Msg $A5 @{ op = "reset_pass"; username = $ua; answer = "Box"; newpass = "5678" }
$null = Expect-Op $A5 "auth_ok" "password reset with correct answer"
$A6 = New-Client
Send-Msg $A6 @{ op = "login"; username = $ua; password = "5678"; ver = 1 }
$null = Expect-Op $A6 "auth_ok" "login with new password"

$A7 = New-Client
Send-Msg $A7 @{ op = "login"; username = $ua; password = "5678"; ver = 1 }
$null = Expect-Op $A7 "auth_ok" "A7 login (session takeover)"
$kicked = Recv-All $A6
if ($kicked | Where-Object { $_.op -eq "session_kicked" }) { Write-Host "PASS  old session kicked (single-session)" -ForegroundColor Green } else { Write-Host "FAIL  old session not kicked" -ForegroundColor Red }

# ============================================================
# --- friends system ---
# ============================================================
$FA = $A7; $FB = $B
$ud = "testd$stamp"; $ue = "teste$stamp"

$D = New-Client
Send-Msg $D @{ op = "register"; username = $ud; display = "Mehdi Test"; password = "1234"; ver = 1; secq = "Pet?"; seca = "Horse" }
$null = Expect-Op $D "auth_ok" "D register ($ud)"
$D.C.Close(); Start-Sleep -Milliseconds 500
$E = New-Client
Send-Msg $E @{ op = "register"; username = $ue; display = "Nima Test"; password = "1234"; ver = 1; secq = "Pet?"; seca = "Parrot" }
$null = Expect-Op $E "auth_ok" "E register ($ue)"
$E.C.Close(); Start-Sleep -Milliseconds 500

Send-Msg $FA @{ op = "friend_add"; username = $ub }
Start-Sleep -Milliseconds 500
$null = Expect-Op $FB "friend_req" "B pushed friend_req from A"

Send-Msg $FB @{ op = "friend_add"; username = $ua }
$null = Expect-Op $FA "friend_added" "A friend_added (mutual add)"
$null = Expect-Op $FB "friend_added" "B friend_added (mutual add)"

Send-Msg $FA @{ op = "friends" }
$flA = Expect-Op $FA "friends" "A friends list"
$presOk = $false
if ($flA) {
    $f0 = @($flA | Where-Object { $_.op -eq "friends" })[-1]
    foreach ($fr in @($f0.friends)) { if ($fr.username -eq $ub -and $fr.state -in @("online", "room", "playing")) { $presOk = $true } }
}
if ($presOk) { Write-Host "PASS  B presence live in list" -ForegroundColor Green } else { Write-Host "FAIL  B presence not live" -ForegroundColor Red }

Send-Msg $FA @{ op = "msg"; to = $ub; text = "Hi Reza" }
$null = Expect-Op $FB "dm" "DM delivered online (B)"
$null = Expect-Op $FA "dm_sent" "DM sender ack (A)"

Send-Msg $FA @{ op = "friend_add"; username = $ue }
$E2 = New-Client
Send-Msg $E2 @{ op = "login"; username = $ue; password = "1234"; ver = 1 }
$null = Expect-Op $E2 "auth_ok" "E login"
Send-Msg $E2 @{ op = "friend_deny"; username = $ua }
Send-Msg $FA @{ op = "friends" }
$flA2 = Expect-Op $FA "friends" "A list after deny"
$denyOk = $false
if ($flA2) { $f1 = @($flA2 | Where-Object { $_.op -eq "friends" })[-1]; if (-not (@($f1.outgoing) -contains $ue)) { $denyOk = $true } }
if ($denyOk) { Write-Host "PASS  deny removed outgoing" -ForegroundColor Green } else { Write-Host "FAIL  outgoing survived deny" -ForegroundColor Red }

Send-Msg $FA @{ op = "friend_add"; username = $ue }
Send-Msg $FA @{ op = "friend_cancel"; username = $ue }
Start-Sleep -Milliseconds 300
Send-Msg $FA @{ op = "friends" }
$flA3 = Expect-Op $FA "friends" "A list after cancel"
$cancelOk = $false
if ($flA3) { $f1 = @($flA3 | Where-Object { $_.op -eq "friends" })[-1]; if (-not (@($f1.outgoing) -contains $ue)) { $cancelOk = $true } }
if ($cancelOk) { Write-Host "PASS  cancel removed outgoing" -ForegroundColor Green } else { Write-Host "FAIL  outgoing survived cancel" -ForegroundColor Red }

Send-Msg $FA @{ op = "friend_add"; username = $ud }
$D1 = New-Client
Send-Msg $D1 @{ op = "login"; username = $ud; password = "1234"; ver = 1 }
$null = Expect-Op $D1 "auth_ok" "D login (pending)"
Start-Sleep -Milliseconds 300
Send-Msg $D1 @{ op = "friend_accept"; username = $ua }
$null = Expect-Op $D1 "friend_added" "D friend_added (accepted)"
$null = Expect-Op $FA "friend_added" "A friend_added (D accepted)"
$D1.C.Close()

Send-Msg $FA @{ op = "msg"; to = $ud; text = "Offline msg" }
$offSent = Expect-Op $FA "dm_sent" "DM to offline stored"
$offFlag = $false
if ($offSent) { $m0 = @($offSent | Where-Object { $_.op -eq "dm_sent" })[-1]; $offFlag = [bool]$m0.offline }
if ($offFlag) { Write-Host "PASS  offline DM ack has offline=true" -ForegroundColor Green } else { Write-Host "FAIL  offline ack missing flag" -ForegroundColor Red }

$D2 = New-Client
Send-Msg $D2 @{ op = "login"; username = $ud; password = "1234"; ver = 1 }
Start-Sleep -Milliseconds 500
$null = Expect-Op $D2 "dm" "offline DM delivered on login"

Send-Msg $FA @{ op = "friend_block"; username = $ud }
Start-Sleep -Milliseconds 300
Send-Msg $FA @{ op = "msg"; to = $ud; text = "Blocked" }
$null = Expect-Op $FA "error" "DM to blocked rejected"
Send-Msg $FA @{ op = "friend_add"; username = $ud }
$null = Expect-Op $FA "error" "friend_add while blocked rejected"
Send-Msg $D2 @{ op = "friend_add"; username = $ua }
$null = Expect-Op $D2 "error" "blocked side cannot re-add"

Send-Msg $FA @{ op = "friend_unblock"; username = $ud }
Send-Msg $FA @{ op = "friends" }
$flA4 = Expect-Op $FA "friends" "A list after unblock"
$unblockOk = $false
if ($flA4) { $f3 = @($flA4 | Where-Object { $_.op -eq "friends" })[-1]; if ($null -eq $f3.blocked -or @($f3.blocked).Count -eq 0) { $unblockOk = $true } }
if ($unblockOk) { Write-Host "PASS  unblock cleared blocked" -ForegroundColor Green } else { Write-Host "FAIL  blocked not empty" -ForegroundColor Red }

Send-Msg $FB @{ op = "invite"; to = $ua }
$inv = Expect-Op $FA "room_invite" "A pushed room_invite from B"
$invCode = $null
if ($inv) { $m1 = @($inv | Where-Object { $_.op -eq "room_invite" })[-1]; $invCode = $m1.code }
if ($invCode -eq $code) { Write-Host "PASS  room_invite correct code" -ForegroundColor Green } else { Write-Host "FAIL  room_invite code=$invCode expected=$code" -ForegroundColor Red }

Send-Msg $FA @{ op = "join_friend"; username = $ub }
$jo = Expect-Op $FA "join_ok" "join_ok returns friend room"
$joOk = $false
if ($jo) { $m2 = @($jo | Where-Object { $_.op -eq "join_ok" })[-1]; if ($m2.code -eq $code -and $m2.friend) { $joOk = $true } }
if ($joOk) { Write-Host "PASS  join_ok has code+friend" -ForegroundColor Green } else { Write-Host "FAIL  join_ok missing code/friend" -ForegroundColor Red }

Send-Msg $FA @{ op = "friend_remove"; username = $ub }
Send-Msg $FA @{ op = "friends" }
$flA5 = Expect-Op $FA "friends" "A list after remove"
$remA = $false
if ($flA5) { $f4 = @($flA5 | Where-Object { $_.op -eq "friends" })[-1]; if ($null -eq $f4.friends -or @($f4.friends).Count -eq 0) { $remA = $true } }
if ($remA) { Write-Host "PASS  A no friends after remove" -ForegroundColor Green } else { Write-Host "FAIL  A still lists B" -ForegroundColor Red }
Send-Msg $FB @{ op = "friends" }
$flB = Expect-Op $FB "friends" "B list after remove"
$remB = $false
if ($flB) { $f5 = @($flB | Where-Object { $_.op -eq "friends" })[-1]; if ($null -eq $f5.friends -or @($f5.friends).Count -eq 0) { $remB = $true } }
if ($remB) { Write-Host "PASS  B no friends after remove" -ForegroundColor Green } else { Write-Host "FAIL  B still lists A" -ForegroundColor Red }

Write-Host "`n=== SMOKE TEST DONE ===" -ForegroundColor Cyan
$A.C.Close(); $B.C.Close(); $C.C.Close(); $A2.C.Close(); $A3.C.Close()
$A4.C.Close(); $A5.C.Close(); $A6.C.Close(); $A7.C.Close(); $D2.C.Close(); $E2.C.Close()