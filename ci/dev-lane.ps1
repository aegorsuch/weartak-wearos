[CmdletBinding()]
param(
    [ValidateSet("Init", "Build", "Sync", "Publish")]
    [string]$Action = "Build",
    [ValidateSet("armeabi-v7a", "arm64-v8a", "x86_64")]
    [string]$Abi = "arm64-v8a",
    [ValidateSet(1, 2)]
    [int]$Repeat = 1,
    [string]$SourceBase = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$directory = Join-Path $env:LOCALAPPDATA "WearTAK\DevSigning"
$configuration = Join-Path $directory "signing.clixml"
$keystore = Join-Path $directory "internal-dev.p12"

if ($Action -eq "Sync") {
    Push-Location $root
    try {
        & python (Join-Path $PSScriptRoot "dev_lane.py") sync
        if ($LASTEXITCODE -ne 0) { throw "Dev baseline synchronization failed." }
    } finally { Pop-Location }
    return
}

$names = @(
    "WEARTAK_DEBUG_KEYSTORE_FILE", "WEARTAK_DEBUG_STORE_PASSWORD",
    "WEARTAK_DEBUG_KEY_ALIAS", "WEARTAK_DEBUG_KEY_PASSWORD", "WEARTAK_DEV_CERT_SHA256"
)
$previous = @{}
foreach ($name in $names) {
    $previous[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
}

try {
    if ($Action -eq "Init") {
        if ((Test-Path $configuration) -or (Test-Path $keystore)) {
            throw "Existing Dev identity preserved. Load existing configuration; never regenerate per build."
        }
        $null = Get-Command keytool -ErrorAction Stop
        $null = New-Item -ItemType Directory -Force -Path $directory
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
        $acl = New-Object Security.AccessControl.DirectorySecurity
        $acl.SetOwner($sid)
        $acl.SetAccessRuleProtection($true, $false)
        $rule = New-Object Security.AccessControl.FileSystemAccessRule(
            $sid, "FullControl", "ContainerInherit,ObjectInherit", "None", "Allow"
        )
        $acl.AddAccessRule($rule)
        Set-Acl -Path $directory -AclObject $acl
        $bytes = New-Object byte[] 48
        $random = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $random.GetBytes($bytes) } finally { $random.Dispose() }
        $password = [Convert]::ToBase64String($bytes)
        $env:WEARTAK_DEBUG_STORE_PASSWORD = $password
        & keytool -genkeypair -keystore $keystore -storetype PKCS12 `
            -storepass:env WEARTAK_DEBUG_STORE_PASSWORD -alias weartak-internal-dev `
            -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=WearTAK Internal Dev"
        if ($LASTEXITCODE -ne 0) { throw "Dedicated Dev key generation failed; inspect local provisioning." }
        $pem = (& keytool -exportcert -rfc -keystore $keystore `
            -storepass:env WEARTAK_DEBUG_STORE_PASSWORD -alias weartak-internal-dev) -join "`n"
        if ($LASTEXITCODE -ne 0) { throw "Cannot verify newly generated Dev certificate." }
        $der = [Convert]::FromBase64String(($pem -replace "-----[^-]+-----", "" -replace "\s", ""))
        $sha = [Security.Cryptography.SHA256]::Create()
        try { $fingerprint = ([BitConverter]::ToString($sha.ComputeHash($der))).Replace("-", "").ToLowerInvariant() }
        finally { $sha.Dispose() }
        [pscustomobject]@{
            Keystore = $keystore
            Alias = "weartak-internal-dev"
            CertificateSha256 = $fingerprint
            Password = ConvertTo-SecureString $password -AsPlainText -Force
        } | Export-Clixml -Path $configuration
        Write-Output "Dedicated Dev identity created outside source; password protected with Windows user DPAPI."
        Write-Output "Back up keystore and recoverable credentials securely before distributing Dev APKs."
        return
    }

    if (-not (Test-Path $configuration)) {
        throw "Missing dedicated signing configuration. Run ci\dev-lane.ps1 -Action Init once."
    }
    $config = Import-Clixml $configuration
    $credential = New-Object Management.Automation.PSCredential("dev", $config.Password)
    $env:WEARTAK_DEBUG_KEYSTORE_FILE = $config.Keystore
    $env:WEARTAK_DEBUG_STORE_PASSWORD = $credential.GetNetworkCredential().Password
    $env:WEARTAK_DEBUG_KEY_ALIAS = $config.Alias
    $env:WEARTAK_DEBUG_KEY_PASSWORD = $env:WEARTAK_DEBUG_STORE_PASSWORD
    $env:WEARTAK_DEV_CERT_SHA256 = $config.CertificateSha256
    Push-Location $root
    try {
        if ($Action -eq "Publish") {
            & python (Join-Path $PSScriptRoot "publish_dev_release.py") --publish
            if ($LASTEXITCODE -ne 0) { throw "Dev publication incomplete; inspect reported failure." }
        } else {
            $buildArgs = @("build", "--abi", $Abi, "--repeat", $Repeat)
            if ($SourceBase) { $buildArgs += @("--source-base", $SourceBase) }
            & python (Join-Path $PSScriptRoot "dev_lane.py") @buildArgs
            if ($LASTEXITCODE -ne 0) { throw "Dev build failed; no verified APK produced." }
        }
    } finally { Pop-Location }
} finally {
    foreach ($name in $names) {
        [Environment]::SetEnvironmentVariable($name, $previous[$name], "Process")
    }
    $password = $null
    $credential = $null
}
