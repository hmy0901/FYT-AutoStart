<#
.SYNOPSIS
  FYT-AutoStart Optional Read-Only ADB Diagnostic Collector (Windows PowerShell)

.DESCRIPTION
  Strictly read-only ADB collector for comparing FYT OEM one-click cleanup vs FYT-AutoStart.
  - Uses pre-installed adb only (never modifies system environment).
  - NEVER scans LAN/subnets, NEVER enables wireless ADB, NEVER auto-pairs, NEVER runs adb root.
  - NEVER runs am kill, am force-stop, am broadcast, am start, or pm clear.
  - Locally redacts sensitive tokens and writes to gitignored local-fyt-private\.
#>
param(
    [string]$Serial = "",
    [string]$TestPkgs = "",
    [string]$OutBase = "",
    [string]$AdbBin = "adb"
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Resolve-Path (Join-Path $ScriptDir "..\..")
if ([string]::IsNullOrWhiteSpace($OutBase)) {
    $OutBase = Join-Path $RepoRoot "local-fyt-private"
}

if (-not (Get-Command $AdbBin -ErrorAction SilentlyContinue)) {
    Write-Error "找不到 adb 指令 ($AdbBin)。本腳本不會自動修改系統環境，請先確認 Android Platform-Tools 已加入 PATH。"
    exit 10
}

function Sanitize-Text([string]$Text) {
    if ($null -eq $Text) { return "" }
    $t = [regex]::Replace($Text, '([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}', '<REDACTED_MAC>')
    $t = [regex]::Replace($t, '(?<!\d)(\d{1,3}\.){3}\d{1,3}(?!\d)', '<REDACTED_IP>')
    $t = [regex]::Replace($t, '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}', '<REDACTED_EMAIL>')
    $t = [regex]::Replace($t, '(dat|uri|extra|extras|ssid|SSID|password|token|secret)=[^ ,}\]]+', '$1=<REDACTED>')
    $t = [regex]::Replace($t, '[0-9A-Fa-f]{16,}', '<REDACTED_HEX>')
    return $t
}

$devicesOut = & $AdbBin devices | Select-Object -Skip 1 | Where-Object { $_ -match '\S' }
if (-not $devicesOut) {
    Write-Error "[BLOCKED] 目前沒有任何已連接的 ADB 裝置。請先以合法方式連接並授權裝置後重試。"
    exit 11
}

$online = @()
$unauth = @()
$offline = @()
foreach ($line in $devicesOut) {
    $parts = ($line -split '\s+') | Where-Object { $_ -ne "" }
    if ($parts.Length -ge 2) {
        if ($parts[1] -eq "device") { $online += $parts[0] }
        elseif ($parts[1] -eq "unauthorized") { $unauth += $parts[0] }
        elseif ($parts[1] -eq "offline") { $offline += $parts[0] }
    }
}

if (-not [string]::IsNullOrWhiteSpace($Serial)) {
    if ($unauth -contains $Serial) {
        Write-Error "[BLOCKED] 裝置 $Serial 為 unauthorized，請先在車機螢幕允許 USB 偵錯。"
        exit 12
    }
    if ($offline -contains $Serial) {
        Write-Error "[BLOCKED] 裝置 $Serial 為 offline，請檢查連線後重試。"
        exit 13
    }
    if ($online -notcontains $Serial) {
        Write-Error "[BLOCKED] 找不到指定的線上裝置序號：$Serial"
        exit 14
    }
} else {
    if ($online.Count -eq 0) {
        if ($unauth.Count -gt 0) {
            Write-Error "[BLOCKED] 偵測到未授權裝置：$($unauth -join ', ')。請在螢幕核准授權後重試。"
            exit 12
        }
        Write-Error "[BLOCKED] 找不到已授權線上 ADB 裝置。"
        exit 11
    }
    if ($online.Count -gt 1) {
        Write-Error "[BLOCKED] 偵測到多台線上裝置 ($($online -join ', '))，請以 -Serial <ID> 明確指定目標。"
        exit 15
    }
    $Serial = $online[0]
}

$validPkgs = @()
if (-not [string]::IsNullOrWhiteSpace($TestPkgs)) {
    foreach ($p in ($TestPkgs -split ',')) {
        $trimmed = $p.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed)) { continue }
        if ($trimmed -notmatch '^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$') {
            Write-Error "[ERROR] 不合法的套件名稱格式：$trimmed"
            exit 16
        }
        $validPkgs += $trimmed
    }
}

function Invoke-AdbShellRo([string[]]$ShellArgs) {
    $raw = (& $AdbBin -s $Serial shell @ShellArgs 2>&1 | Out-String)
    return (Sanitize-Text $raw).TrimEnd()
}

$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $OutBase "fyt-adb-diag-$ts"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

Write-Host "[INFO] 目標裝置：$Serial（純唯讀模式）"
Write-Host "[INFO] 輸出目錄：$outDir"

$propKeys = @(
    "ro.build.version.release", "ro.build.version.sdk", "ro.build.version.security_patch",
    "ro.product.manufacturer", "ro.product.brand", "ro.product.model", "ro.product.device",
    "ro.product.board", "ro.product.name", "ro.hardware", "ro.build.display.id",
    "ro.build.fingerprint", "ro.build.type", "ro.build.tags", "ro.product.cpu.abilist"
)

$propLines = @("# Whitelisted ROM / Device Properties (Sanitized)")
foreach ($k in $propKeys) {
    $v = Invoke-AdbShellRo @("getprop", $k)
    $propLines += "$k=$v"
}
$propLines += ""
$propLines += "# Filtered FYT / SYU non-secret properties"
$allProps = (Invoke-AdbShellRo @("getprop")) -split "`n"
$propLines += ($allProps | Where-Object { $_ -match '^\[(ro|sys|persist)\.(fyt|syu)\.' -and $_ -notmatch 'serial|mac|imei|token|key|pass|wifi|bt\.addr' } | Select-Object -First 80)
$propLines | Set-Content -Encoding UTF8 (Join-Path $outDir "01_rom_props.txt")

$pkgAll = (Invoke-AdbShellRo @("pm", "list", "packages", "-f")) -split "`n"
$oemPkgs = $pkgAll | Where-Object { $_ -match 'com\.syu\.|com\.fyt\.|systemui|launcher|com\.sprd\.|com\.unisoc\.|quickstep' } | Select-Object -First 120
@("# Relevant OEM / SystemUI / Launcher / FYT-AutoStart packages") + $oemPkgs | Set-Content -Encoding UTF8 (Join-Path $outDir "02_oem_packages.txt")

function Capture-Snapshot([string]$PhaseName, [string]$OutFile) {
    $buf = @("=== SNAPSHOT: $PhaseName ($(Get-Date -Format 'o')) ===", "")
    $buf += "--- FYT-AutoStart PID ---"
    $buf += "com.fyt.autostart pidof: $(Invoke-AdbShellRo @('pidof', 'com.fyt.autostart'))"
    $buf += "com.fyt.autostart.debug pidof: $(Invoke-AdbShellRo @('pidof', 'com.fyt.autostart.debug'))"
    $buf += ""
    $buf += "--- Selected Test Apps ---"
    if ($validPkgs.Count -eq 0) {
        $buf += "(未指定 -TestPkgs)"
    } else {
        foreach ($pkg in $validPkgs) {
            $buf += "[PKG] $pkg"
            $buf += "  pidof: $(Invoke-AdbShellRo @('pidof', $pkg))"
            $pkgDump = (Invoke-AdbShellRo @("dumpsys", "package", $pkg)) -split "`n"
            $buf += ($pkgDump | Where-Object { $_ -match 'versionName=|versionCode=|pkgFlags=|stopped=|launched=' } | Select-Object -First 10)
        }
    }
    $buf += ""
    $buf += "--- Recent Tasks Summary (Headers only) ---"
    $recents = (Invoke-AdbShellRo @("dumpsys", "activity", "recents")) -split "`n"
    $buf += ($recents | Where-Object { $_ -match 'Recent #|TaskRecord|affinity=|baseActivity=|realActivity=|origActivity=|numActivities=|lastActiveTime=' } | Select-Object -First 120)
    $buf | Set-Content -Encoding UTF8 $OutFile
}

Write-Host ""
Write-Host "步驟 A：請確認車輛已停妥並已開啟 2-3 個無害普通測試 App。"
Read-Host "準備收集【原廠清理前】快照後請按 Enter"
$logStart = Invoke-AdbShellRo @("date", "+%m-%d %H:%M:%S.000")
Capture-Snapshot "BEFORE_OEM_CLEANUP" (Join-Path $outDir "03_before_oem_cleanup.txt")
Write-Host "[OK] 已保存 03_before_oem_cleanup.txt"

Write-Host ""
Write-Host "步驟 B：請親自到車機畫面手動點擊一次「原廠一鍵清理」按鈕（腳本不會自動執行清理）。"
Read-Host "完成原廠清理並等待 2 秒後請按 Enter 收集【原廠清理後】快照"
Capture-Snapshot "AFTER_OEM_CLEANUP" (Join-Path $outDir "04_after_oem_cleanup.txt")
Write-Host "[OK] 已保存 04_after_oem_cleanup.txt"

$logRaw = if ($logStart) { Invoke-AdbShellRo @("logcat", "-d", "-v", "time", "-T", $logStart) } else { Invoke-AdbShellRo @("logcat", "-d", "-v", "time", "-t", "200") }
$logFiltered = ($logRaw -split "`n") | Where-Object { $_ -match 'ActivityManager|ActivityTaskManager|WindowManager|SystemUI|Recents|syu|fyt|AutoStart|Force stopping|Killing |removeTask|clearAll' } | Select-Object -First 300
@("# Bounded & Filtered Logcat (since: $logStart)") + $logFiltered | Set-Content -Encoding UTF8 (Join-Path $outDir "05_filtered_logcat.txt")

Write-Host ""
Write-Host "[DONE] 唯讀診斷資料已存於：$outDir"
Write-Host "       提供給 AGY 前請先人工檢查輸出檔確認不含個人隱私資訊。"
