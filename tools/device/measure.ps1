<#
.SYNOPSIS
Read-only ADB device measurement collector for Saarthi perception benchmarks (P7).

.DESCRIPTION
Runs read-only `adb shell dumpsys` queries (`meminfo`, `batterystats`, `gfxinfo`) and
reads 5c debug timings (`files/perception_eval/timings.jsonl`), writing one CSV summary
into a private folder strictly OUTSIDE the git repository.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$OutDir,

    [string]$Serial = "",

    [string]$Package = "ai.saarthi"
)

$ErrorActionPreference = "Stop"

function Find-RepoRoot([string]$StartDir) {
    $cur = Resolve-Path $StartDir
    while ($null -ne $cur) {
        if (Test-Path (Join-Path $cur.Path ".git")) {
            return $cur.Path
        }
        $parent = Split-Path $cur.Path -Parent
        if ([string]::IsNullOrEmpty($parent) -or $parent -eq $cur.Path) {
            return $null
        }
        $cur = Resolve-Path $parent
    }
    return $null
}

$repoRoot = Find-RepoRoot $PSScriptRoot
$resolvedOut = [System.IO.Path]::GetFullPath($OutDir)
if ($null -ne $repoRoot) {
    $resolvedRepo = [System.IO.Path]::GetFullPath($repoRoot).TrimEnd('\', '/')
    if ($resolvedOut.StartsWith($resolvedRepo, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to write device measurements inside git repository: $resolvedOut"
    }
}

New-Item -ItemType Directory -Force -Path $resolvedOut | Out-Null

function Invoke-AdbReadOnly([string[]]$AdbArgs) {
    $prefix = @()
    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        $prefix += @("-s", $Serial)
    }
    $all = $prefix + $AdbArgs
    $out = & adb @all 2>&1
    return @{
        ExitCode = $LASTEXITCODE
        Text = ($out -join "`n")
    }
}

function Get-Percentile([double[]]$Values, [double]$Pct) {
    if ($null -eq $Values -or $Values.Count -eq 0) { return "" }
    $sorted = $Values | Sort-Object
    $idx = [Math]::Ceiling($Pct / 100.0 * $sorted.Count) - 1
    $idx = [Math]::Max(0, [Math]::Min($sorted.Count - 1, [int]$idx))
    return [Math]::Round($sorted[$idx], 3)
}

$memRes = Invoke-AdbReadOnly @("shell", "dumpsys", "meminfo", $Package)
$batRes = Invoke-AdbReadOnly @("shell", "dumpsys", "batterystats", "--charged", $Package)
$gfxRes = Invoke-AdbReadOnly @("shell", "dumpsys", "gfxinfo", $Package)
$timRes = Invoke-AdbReadOnly @("shell", "run-as", $Package, "cat", "files/perception_eval/timings.jsonl")

$totalPssKb = ""
$nativeHeapKb = ""
if ($memRes.ExitCode -eq 0) {
    if ($memRes.Text -match "TOTAL PSS:\s+(\d+)") { $totalPssKb = $Matches[1] }
    elseif ($memRes.Text -match "TOTAL\s+(\d+)") { $totalPssKb = $Matches[1] }
    if ($memRes.Text -match "Native Heap\s+(\d+)") { $nativeHeapKb = $Matches[1] }
}

$totalFrames = ""
$jankyFrames = ""
if ($gfxRes.ExitCode -eq 0) {
    if ($gfxRes.Text -match "Total frames rendered:\s+(\d+)") { $totalFrames = $Matches[1] }
    if ($gfxRes.Text -match "Janky frames:\s+(\d+)") { $jankyFrames = $Matches[1] }
}

$batteryEstimateMah = ""
if ($batRes.ExitCode -eq 0 -and $batRes.Text -match "Uid [^\r\n:]+:\s+([0-9.]+)") {
    $batteryEstimateMah = $Matches[1]
}

$ocrMs = New-Object System.Collections.Generic.List[double]
$detMs = New-Object System.Collections.Generic.List[double]
$fusMs = New-Object System.Collections.Generic.List[double]
$totMs = New-Object System.Collections.Generic.List[double]

if ($timRes.ExitCode -eq 0 -and -not [string]::IsNullOrWhiteSpace($timRes.Text)) {
    foreach ($line in ($timRes.Text -split "`r?`n")) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrEmpty($trimmed)) { continue }
        try {
            $obj = $trimmed | ConvertFrom-Json
            if ($null -ne $obj.ocr_ms) { $ocrMs.Add([double]$obj.ocr_ms) }
            if ($null -ne $obj.detector_ms) { $detMs.Add([double]$obj.detector_ms) }
            if ($null -ne $obj.fusion_ms) { $fusMs.Add([double]$obj.fusion_ms) }
            if ($null -ne $obj.total_ms) { $totMs.Add([double]$obj.total_ms) }
        } catch {
            # Ignore truncated JSONL tail line if capture stopped mid-write.
        }
    }
}

$timestamp = (Get-Date).ToUniversalTime().ToString("yyyyMMddTHHmmssZ")
$csvPath = Join-Path $resolvedOut "saarthi_device_$timestamp.csv"

$row = [PSCustomObject]@{
    timestamp_utc = $timestamp
    package = $Package
    serial = if ([string]::IsNullOrWhiteSpace($Serial)) { "default" } else { $Serial }
    total_pss_kb = $totalPssKb
    native_heap_kb = $nativeHeapKb
    total_frames = $totalFrames
    janky_frames = $jankyFrames
    battery_est_mah = $batteryEstimateMah
    timing_samples = $totMs.Count
    ocr_ms_p50 = Get-Percentile $ocrMs.ToArray() 50
    ocr_ms_p95 = Get-Percentile $ocrMs.ToArray() 95
    detector_ms_p50 = Get-Percentile $detMs.ToArray() 50
    detector_ms_p95 = Get-Percentile $detMs.ToArray() 95
    fusion_ms_p50 = Get-Percentile $fusMs.ToArray() 50
    total_ms_p50 = Get-Percentile $totMs.ToArray() 50
    total_ms_p95 = Get-Percentile $totMs.ToArray() 95
}

$row | Export-Csv -Path $csvPath -NoTypeInformation -Encoding UTF8
Write-Output "Wrote $csvPath"
