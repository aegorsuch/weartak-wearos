[CmdletBinding()]
param(
    [ValidateSet("Build")]
    [string]$Action = "Build",
    [int]$VersionCode = 0,
    [int]$MinimumExclusiveVersion = 0,
    [string]$Output
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$devConfiguration = Join-Path $env:LOCALAPPDATA "WearTAK\DevSigning\signing.clixml"
$names = @(
    "WEARTAK_DEBUG_KEYSTORE_FILE", "WEARTAK_DEBUG_STORE_PASSWORD",
    "WEARTAK_DEBUG_KEY_ALIAS", "WEARTAK_DEBUG_KEY_PASSWORD", "WEARTAK_DEV_CERT_SHA256"
)
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, "Process") }

try {
    if ($Action -ne "Build" -or $VersionCode -le 0 -or
            $MinimumExclusiveVersion -le 0 -or -not $Output) {
        throw "Build requires VersionCode, MinimumExclusiveVersion, and a new Output directory."
    }
    if (-not (Test-Path -LiteralPath $devConfiguration)) {
        throw "Missing existing Dev signing configuration."
    }
    $dev = Import-Clixml $devConfiguration
    $devCredential = New-Object Management.Automation.PSCredential("dev", $dev.Password)
    $env:WEARTAK_DEBUG_KEYSTORE_FILE = $dev.Keystore
    $env:WEARTAK_DEBUG_STORE_PASSWORD = $devCredential.GetNetworkCredential().Password
    $env:WEARTAK_DEBUG_KEY_ALIAS = $dev.Alias
    $env:WEARTAK_DEBUG_KEY_PASSWORD = $env:WEARTAK_DEBUG_STORE_PASSWORD
    $env:WEARTAK_DEV_CERT_SHA256 = $dev.CertificateSha256
    & python (Join-Path $PSScriptRoot "dev_local_update.py") --version-code $VersionCode `
        --minimum-exclusive-version $MinimumExclusiveVersion --output $Output
    if ($LASTEXITCODE -ne 0) { throw "Local Dev update build failed; no verified output prepared." }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], "Process") }
    $devCredential = $null
}
