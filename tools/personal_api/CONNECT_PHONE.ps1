param([switch]$Disconnect)
$ErrorActionPreference = 'Stop'
$adb = Get-Command adb.exe -ErrorAction SilentlyContinue
$path = if ($adb) { $adb.Source } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe' }
if (-not (Test-Path -LiteralPath $path)) { throw '請先使用已安裝的 Android Platform Tools，並在手機正常確認 USB 偵錯授權。' }
$devices = @(& $path devices | ForEach-Object { if ($_ -match '^([^\s]+)\s+device$') { $Matches[1] } })
if ($devices.Count -eq 0) { throw '沒有已授權的裝置。請以 USB 連線並在本人手機上確認正常 ADB 授權。' }
if ($devices.Count -gt 1) {
    for ($i=0; $i -lt $devices.Count; $i++) { Write-Host "裝置 $($i+1): $($devices[$i])" }
    $choice = [int](Read-Host '認明自己的手機後輸入編號')
    if ($choice -lt 1 -or $choice -gt $devices.Count) { throw '選擇無效' }
    $serial = $devices[$choice-1]
} else { $serial = $devices[0] }
if ((Read-Host "確認僅操作本人手機 $serial，輸入 YES") -cne "YES") { Write-Host "已取消"; return }
if ($Disconnect) { & $path -s $serial reverse --remove tcp:18765 } else { & $path -s $serial reverse tcp:18765 tcp:18765 }
if ($LASTEXITCODE -ne 0) { throw '轉發未成功，請確認手機正常授權及 USB 線路' }
if ($Disconnect) { Write-Host '已移除這個本機轉發' } else { Write-Host '個人 API USB 轉發完成；請開啟 App 進行一次性配對。' }
