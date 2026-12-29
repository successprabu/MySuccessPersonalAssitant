# Connect a single trusted Android phone to the Windows loopback Ollama service.
param([switch] $Disconnect)
$ErrorActionPreference = 'Stop'
$adb = (Get-Command adb.exe -ErrorAction SilentlyContinue).Source
if (!$adb) { $adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
if (!(Test-Path $adb)) { throw 'Install Android SDK Platform Tools and put adb.exe on PATH.' }
if ($Disconnect) {
    & $adb -d reverse --remove tcp:11434
    if ($LASTEXITCODE -ne 0) { throw 'Could not remove USB forwarding. Check your connection.' }
    Write-Host 'USB forwarding removed.'
    return
}
$models = (Invoke-RestMethod -Uri 'http://127.0.0.1:11434/api/tags' -TimeoutSec 8).models
if (!$models) { throw 'Start Ollama and download a model first.' }
& $adb -d reverse tcp:11434 tcp:11434
if ($LASTEXITCODE -ne 0) { throw 'Connect one USB phone and approve USB debugging on it.' }
Write-Host 'Choose Laptop in MySuccess Voice 3 and use one of these installed model names.'
$models | Select-Object -ExpandProperty name
Write-Host 'Run this script with -Disconnect when finished.'
