$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if (-not (Get-Command python -ErrorAction SilentlyContinue)) { throw '請使用已安裝的 Python 3.12。' }
if (-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)) { throw '請確認現有 FFmpeg 可用。' }
if (Get-Command lms -ErrorAction SilentlyContinue) {
    $status = (& lms server status 2>&1 | Out-String)
    if ($status -match 'not running|stopped|not started') {
        & lms server start --bind 127.0.0.1 --port 1234
        if ($LASTEXITCODE -ne 0) { Write-Warning 'LM Studio 尚未啟動，語音仍可離線辨識。' }
    }
}
python -X utf8 "$PSScriptRoot/relay.py"
