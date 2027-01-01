param([Parameter(Mandatory=$true)][string]$Device,[switch]$Stop)
$ErrorActionPreference='Stop'
$adb=Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'
if(!(Test-Path $adb)){$adb=(Get-Command adb.exe).Source}
if($Device -match '^[0-9.]+:\d+$'){& $adb connect $Device}
$apk=(& $adb -s $Device shell pm path app.remote.receiver | Select-Object -First 1) -replace '^package:',''
if($apk -notmatch '^/data/app/[\w./=~+-]+/base.apk$'){throw 'TV receiver not installed'}
$pkg=& $adb -s $Device shell cmd package list packages -U app.remote.receiver
if($pkg -notmatch '^package:app\.remote\.receiver uid:(\d+)$'){throw 'Receiver UID missing'}
$uidTV=$Matches[1]
$old=& $adb -s $Device shell pidof tvremote-mouse
if($old -match '^\d+$'){
    & $adb -s $Device shell kill $old
    Start-Sleep -Seconds 1
}
if($Stop){return}
& $adb -s $Device shell "CLASSPATH='$apk' nohup app_process /system/bin --nice-name=tvremote-mouse app.remote.receiver.MouseHelper $uidTV </dev/null >/data/local/tmp/tvremote-mouse.log 2>&1 &"
foreach($attempt in 1..8){
    Start-Sleep -Seconds 1
    & $adb -s $Device shell pidof tvremote-mouse
    if(!$LASTEXITCODE){break}
}
if($LASTEXITCODE){
    & $adb -s $Device shell cat /data/local/tmp/tvremote-mouse.log
    throw 'Mouse helper did not start'
}
