param(
    [int]$GamePid,
    [string]$ModsDir,
    [string]$OldJars,
    [string]$NewJars,
    [string]$RelaunchFile
)
# MiniHub updater: waits for the game to exit, swaps the mod jars, starts the instance again.
# Only touches the listed old jars inside ModsDir and the new jars next to this script.
$ErrorActionPreference = 'Continue'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$log = Join-Path $here 'update.log'
function Write-Log([string]$m) {
    try { Add-Content -LiteralPath $log -Value ((Get-Date -Format 's') + ' ' + $m) -Encoding UTF8 } catch {}
}
function Same-Dir([string]$file, [string]$dir) {
    $p = Split-Path -Parent $file
    return ($p.TrimEnd('\','/') -ieq $dir.TrimEnd('\','/'))
}
Write-Log "start pid=$GamePid"
try {
    $proc = Get-Process -Id $GamePid -ErrorAction SilentlyContinue
    if ($proc) {
        if (-not $proc.WaitForExit(120000)) { Write-Log 'game did not exit, abort'; exit 1 }
    }
} catch { Write-Log ("wait: " + $_) }
Start-Sleep -Milliseconds 1500

$olds = @($OldJars -split '\|' | Where-Object { $_ })
$news = @($NewJars -split '\|' | Where-Object { $_ })
for ($i = 0; $i -lt $news.Count; $i++) {
    $new = $news[$i]
    $old = if ($i -lt $olds.Count) { $olds[$i] } else { '' }
    if (-not (Test-Path -LiteralPath $new -PathType Leaf) -or $new -notlike '*.jar' -or -not (Same-Dir $new $here)) { Write-Log "skip new $new"; continue }
    if ($old) {
        if ($old -notlike '*.jar' -or -not (Same-Dir $old $ModsDir)) { Write-Log "skip old $old"; continue }
        $deleted = $false
        for ($try = 0; $try -lt 20 -and -not $deleted; $try++) {
            try {
                if (Test-Path -LiteralPath $old) { Remove-Item -LiteralPath $old -Force -ErrorAction Stop }
                $deleted = $true
            } catch { Start-Sleep -Milliseconds 500 }
        }
        if (-not $deleted) { Write-Log "cannot delete $old, keeping it"; continue }
    }
    try {
        Move-Item -LiteralPath $new -Destination (Join-Path $ModsDir (Split-Path -Leaf $new)) -Force -ErrorAction Stop
        Write-Log "updated $old -> $new"
    } catch { Write-Log ("move failed: " + $_) }
}
if ($RelaunchFile -and (Test-Path -LiteralPath $RelaunchFile)) {
    try {
        $lines = @(Get-Content -LiteralPath $RelaunchFile -Encoding UTF8)
        Remove-Item -LiteralPath $RelaunchFile -Force -ErrorAction SilentlyContinue # holds the session token
        $dirx = $lines[0]; $exe = $lines[1]
        $quoted = @()
        foreach ($a in $lines[2..($lines.Count - 1)]) {
            $quoted += ('"' + ($a -replace '(\\*)"', '$1$1\"' -replace '(\\+)$', '$1$1') + '"')
        }
        Start-Process -FilePath $exe -ArgumentList ($quoted -join ' ') -WorkingDirectory $dirx
        Write-Log 'relaunch started'
    } catch { Write-Log ("relaunch failed: " + $_) }
} else { Write-Log 'no relaunch' }
