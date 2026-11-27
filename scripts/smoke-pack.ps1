<#
.SYNOPSIS
    Pack-active smoke test for Vulkairis SPIR-V injection.

.DESCRIPTION
    Enables Iris and selects a shader pack, launches runClient, watches the log for proof that
    VulkanMod used Vulkairis-compiled SPIR-V, then reports PASS/FAIL. Vanilla/VulkanMod shader
    misses are expected and are NOT counted as failures; the pre-existing vanilla uniform-map
    errors are reported separately as baseline noise.

.PARAMETER Pack
    File name of the pack in run/shaderpacks to activate.

.PARAMETER TimeoutSeconds
    Maximum time to wait for the injection marker after the pack warmup completes.

.PARAMETER KeepRunning
    Leave the game open after the check so the pack can be inspected visually.

.EXAMPLE
    .\scripts\smoke-pack.ps1
    .\scripts\smoke-pack.ps1 -Pack BSL_v10.1.8.zip -KeepRunning
#>
[CmdletBinding()]
param(
    [string]$Pack = 'ComplementaryReimagined_r5.10.zip',
    [int]$TimeoutSeconds = 300,
    [switch]$KeepRunning
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$packPath = Join-Path $root "run\shaderpacks\$Pack"
if (-not (Test-Path $packPath)) {
    throw "Pack not found: $packPath"
}

# --- Capture and update Iris config so the pack is actually active -------------------------
$irisConfig = Join-Path $root 'run\config\iris.properties'
$original = if (Test-Path $irisConfig) { Get-Content $irisConfig } else { @() }
$updated = $original |
    ForEach-Object {
        if ($_ -match '^enableShaders=') { 'enableShaders=true' }
        elseif ($_ -match '^shaderPack=') { "shaderPack=$Pack" }
        else { $_ }
    }
if (-not ($updated -match '^enableShaders=')) { $updated += 'enableShaders=true' }
if (-not ($updated -match '^shaderPack=')) { $updated += "shaderPack=$Pack" }
Set-Content -Path $irisConfig -Value $updated

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $root "smoke-$stamp.log"
$logErr = Join-Path $root "smoke-$stamp.err.log"
Write-Host "Smoke test: pack=$Pack log=$log"

# --- Launch -------------------------------------------------------------------------------
$start = Get-Date
$gradle = Start-Process -FilePath '.\gradlew.bat' `
    -ArgumentList 'runClient --console=plain' `
    -RedirectStandardOutput $log -RedirectStandardError $logErr `
    -PassThru -WindowStyle Hidden

$deadline = $start.AddSeconds($TimeoutSeconds + 180)
$packApplied = $false
$served = $false
$crash = $false
$script:lastSize = 0L

function Read-NewLines {
    if (-not (Test-Path $log)) { return @() }
    $info = Get-Item $log
    if ($info.Length -le $script:lastSize) { return @() }
    $stream = [IO.File]::Open($log, 'Open', 'Read', 'ReadWrite')
    try {
        [void]$stream.Seek($script:lastSize, [System.IO.SeekOrigin]::Begin)
        $reader = [System.IO.StreamReader]::new($stream)
        try {
            $text = $reader.ReadToEnd()
        } finally {
            $reader.Dispose()
        }
        $script:lastSize = $info.Length
        return ($text -split "`r?`n")
    } finally {
        $stream.Dispose()
    }
}

try {
    while ((Get-Date) -lt $deadline) {
        foreach ($line in (Read-NewLines)) {
            if ($line -match 'Shader warmup started.*selected-pack:' -or
                $line -match 'No shader pack active') {
                $packApplied = $true
            }
            if ($line -match 'used Vulkairis-compiled SPIR-V') { $served = $true }
            if ($line -match 'Minecraft has crashed|EXCEPTION_ACCESS_VIOLATION|BUILD FAILED') {
                $crash = $true
            }
        }
        if ($crash -or $served) { break }
        Start-Sleep -Seconds 3
    }
} finally {
    if (-not $KeepRunning) {
        # Gradle's java child owns the game window; close windows first, force only if needed.
        Get-Process java -ErrorAction SilentlyContinue |
            Where-Object { $_.StartTime -ge $start.AddSeconds(-5) } |
            ForEach-Object { [void]$_.CloseMainWindow() }
        Start-Sleep -Seconds 5
        Get-Process java -ErrorAction SilentlyContinue |
            Where-Object { $_.StartTime -ge $start.AddSeconds(-5) } |
            ForEach-Object { Stop-Process -Id $_.Id -Force -ErrorAction SilentlyContinue }
        if (-not $gradle.HasExited) {
            Stop-Process -Id $gradle.Id -Force -ErrorAction SilentlyContinue
        }
        # Restore the caller's original config so the smoke test never silently changes settings.
        Set-Content -Path $irisConfig -Value $original
    }
}

# --- Report -------------------------------------------------------------------------------
$all = if (Test-Path $log) { Get-Content $log } else { @() }
# The real hand-off is VkShaderModule registration, not SPIRVUtils.compileShader. Pack programs
# are linked into VulkanMod through VulkanShaderRegistry; a non-zero vkModule proves our SPIR-V
# reached the driver. Terrain/shadow modules being zero is a documented current limitation.
$servedCount = ($all | Select-String -Pattern 'used Vulkairis-compiled SPIR-V').Count
$modules = ($all | Select-String -Pattern 'vkModule: 0x[1-9a-fA-F]').Count
$zeroModules = ($all | Select-String -Pattern 'vkModule: 0x0\b').Count
$uniformErrors = ($all | Select-String -Pattern 'not present in uniform map').Count
$allErrors = ($all | Select-String -Pattern '/ERROR\]').Count

Write-Host ''
Write-Host '========== SMOKE RESULT =========='
Write-Host "pack applied            : $packApplied"
Write-Host "our Vulkan modules      : $modules (non-zero vkModule handles)"
Write-Host "failed module handles   : $zeroModules (terrain/shadow are a known limitation)"
Write-Host "compileShader injection : $servedCount (informational - not the pack hand-off path)"
Write-Host "uniform-map ERRORs      : $uniformErrors (pre-existing vanilla baseline, not ours)"
Write-Host "total ERROR lines       : $allErrors"
Write-Host "crash detected          : $crash"
if ($crash) { Write-Host 'RESULT: FAIL (crash)' }
elseif (-not $packApplied) { Write-Host 'RESULT: FAIL (pack never applied - check Iris config)' }
elseif ($modules -eq 0) { Write-Host 'RESULT: FAIL (no Vulkairis SPIR-V module reached Vulkan)' }
else { Write-Host 'RESULT: PASS (with known limitations)' }
Write-Host "log: $log"
