[CmdletBinding()]
param(
    [ValidateSet("InitProvenance", "PublicKey", "Build")]
    [string]$Action,
    [int]$VersionCode = 0,
    [int]$MinimumExclusiveVersion = 0,
    [string]$Output
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$devConfiguration = Join-Path $env:LOCALAPPDATA "WearTAK\DevSigning\signing.clixml"
$directory = Join-Path $env:LOCALAPPDATA "WearTAK\DevProvenance"
$configuration = Join-Path $directory "signing.clixml"
$keystore = Join-Path $directory "provenance.p12"
$certificate = Join-Path $directory "provenance.der"
$publicKey = Join-Path $directory "public-spki.der"
$names = @(
    "WEARTAK_DEBUG_KEYSTORE_FILE", "WEARTAK_DEBUG_STORE_PASSWORD",
    "WEARTAK_DEBUG_KEY_ALIAS", "WEARTAK_DEBUG_KEY_PASSWORD", "WEARTAK_DEV_CERT_SHA256",
    "WEARTAK_PROVENANCE_KEYSTORE_FILE", "WEARTAK_PROVENANCE_STORE_PASSWORD",
    "WEARTAK_PROVENANCE_KEY_ALIAS", "WEARTAK_PROVENANCE_KEY_PASSWORD",
    "WEARTAK_PROVENANCE_CERT_FILE", "WEARTAK_PROVENANCE_CERT_SHA256"
)
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, "Process") }

try {
    if ($Action -eq "InitProvenance") {
        if (Test-Path -LiteralPath $directory) {
            throw "Existing provenance directory preserved; inspect it before proceeding."
        }
        $null = Get-Command keytool -ErrorAction Stop
        $null = Get-Command openssl -ErrorAction Stop
        $null = New-Item -ItemType Directory -Path $directory
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
        $acl = New-Object Security.AccessControl.DirectorySecurity
        $acl.SetOwner($sid)
        $acl.SetAccessRuleProtection($true, $false)
        $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(
            $sid, "FullControl", "ContainerInherit,ObjectInherit", "None", "Allow"
        )))
        Set-Acl -Path $directory -AclObject $acl
        $bytes = New-Object byte[] 48
        $random = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $random.GetBytes($bytes) } finally { $random.Dispose() }
        $password = [Convert]::ToBase64String($bytes)
        $env:WEARTAK_PROVENANCE_STORE_PASSWORD = $password
        $env:WEARTAK_PROVENANCE_KEY_PASSWORD = $password
        [pscustomobject]@{
            Keystore = $keystore
            Alias = "weartak-dev-provenance"
            Certificate = $certificate
            Password = ConvertTo-SecureString $password -AsPlainText -Force
        } | Export-Clixml -Path $configuration
        & keytool -genkeypair -keystore $keystore -storetype PKCS12 `
            -storepass:env WEARTAK_PROVENANCE_STORE_PASSWORD `
            -keypass:env WEARTAK_PROVENANCE_KEY_PASSWORD -alias weartak-dev-provenance `
            -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=WearTAK Dev Provenance"
        if ($LASTEXITCODE -ne 0) { throw "Provenance key generation failed; inspect preserved directory." }
        & keytool -exportcert -keystore $keystore -storepass:env WEARTAK_PROVENANCE_STORE_PASSWORD `
            -alias weartak-dev-provenance -file $certificate
        if ($LASTEXITCODE -ne 0) { throw "Provenance certificate export failed; inspect preserved directory." }
        $publicPem = Join-Path $directory "public.pem"
        & openssl x509 -inform DER -in $certificate -pubkey -noout -out $publicPem
        if ($LASTEXITCODE -ne 0) { throw "Provenance public key export failed; inspect preserved directory." }
        & openssl pkey -pubin -in $publicPem -outform DER -out $publicKey
        if ($LASTEXITCODE -ne 0) { throw "Provenance SPKI export failed; inspect preserved directory." }
        Write-Output "Independent Dev provenance key created. Back up the keystore and recoverable credentials securely."
        Write-Output "Review and pin its public SPKI in Market before any publication."
        return
    }

    if (-not (Test-Path -LiteralPath $configuration) -or
            -not (Test-Path -LiteralPath $keystore) -or
            -not (Test-Path -LiteralPath $certificate) -or
            -not (Test-Path -LiteralPath $publicKey)) {
        throw "Missing provenance identity. Run InitProvenance only after inspecting existing files."
    }
    if ($Action -eq "PublicKey") {
        $pem = (& openssl x509 -inform DER -in $certificate -pubkey -noout) -join "`n"
        if ($LASTEXITCODE -ne 0) { throw "Cannot read provenance certificate public key." }
        $derived = [Convert]::FromBase64String(($pem -replace "-----[^-]+-----", "" -replace "\s", ""))
        $encoded = [Convert]::ToBase64String($derived)
        if ($encoded -ne [Convert]::ToBase64String([IO.File]::ReadAllBytes($publicKey))) {
            throw "Provenance public key differs from certificate; do not approve it."
        }
        Write-Output $encoded
        return
    }
    if ($Action -ne "Build" -or $VersionCode -le 0 -or
            $MinimumExclusiveVersion -le 0 -or -not $Output) {
        throw "Build requires VersionCode, MinimumExclusiveVersion, and a new Output directory."
    }
    if (-not (Test-Path -LiteralPath $devConfiguration)) {
        throw "Missing existing Dev signing configuration."
    }
    $dev = Import-Clixml $devConfiguration
    $provenance = Import-Clixml $configuration
    $devCredential = New-Object Management.Automation.PSCredential("dev", $dev.Password)
    $provenanceCredential = New-Object Management.Automation.PSCredential("provenance", $provenance.Password)
    $env:WEARTAK_DEBUG_KEYSTORE_FILE = $dev.Keystore
    $env:WEARTAK_DEBUG_STORE_PASSWORD = $devCredential.GetNetworkCredential().Password
    $env:WEARTAK_DEBUG_KEY_ALIAS = $dev.Alias
    $env:WEARTAK_DEBUG_KEY_PASSWORD = $env:WEARTAK_DEBUG_STORE_PASSWORD
    $env:WEARTAK_DEV_CERT_SHA256 = $dev.CertificateSha256
    $env:WEARTAK_PROVENANCE_KEYSTORE_FILE = $provenance.Keystore
    $env:WEARTAK_PROVENANCE_STORE_PASSWORD = $provenanceCredential.GetNetworkCredential().Password
    $env:WEARTAK_PROVENANCE_KEY_ALIAS = $provenance.Alias
    $env:WEARTAK_PROVENANCE_KEY_PASSWORD = $env:WEARTAK_PROVENANCE_STORE_PASSWORD
    $env:WEARTAK_PROVENANCE_CERT_FILE = $provenance.Certificate
    $env:WEARTAK_PROVENANCE_CERT_SHA256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $provenance.Certificate).Hash.ToLowerInvariant()
    & python (Join-Path $PSScriptRoot "dev_local_update.py") --version-code $VersionCode `
        --minimum-exclusive-version $MinimumExclusiveVersion --output $Output
    if ($LASTEXITCODE -ne 0) { throw "Local Dev update build failed; no verified output prepared." }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], "Process") }
    $password = $null
    $devCredential = $null
    $provenanceCredential = $null
}
