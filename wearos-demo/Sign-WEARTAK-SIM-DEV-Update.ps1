param(
    [Parameter(Mandatory = $true)]
    [string]$ExePath,
    [Parameter(Mandatory = $true)]
    [string]$ManifestPath
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2
if (-not [IO.Path]::IsPathRooted($ExePath) -or -not (Test-Path -LiteralPath $ExePath -PathType Leaf)) {
    throw 'ExePath must name an existing absolute EXE path.'
}
if (-not [IO.Path]::IsPathRooted($ManifestPath) -or (Test-Path -LiteralPath $ManifestPath)) {
    throw 'ManifestPath must be an unused absolute output path.'
}
$exe = (Resolve-Path -LiteralPath $ExePath).ProviderPath
$name = [IO.Path]::GetFileName($exe)
$match = [regex]::Match($name, '\AWEARTAK-SIM-DEV-(\d{8}T\d{9}Z-[0-9a-f]{8})-windows-x86_64\.exe\z')
if (-not $match.Success) { throw 'EXE name does not contain a valid standalone build ID.' }
$buildId = $match.Groups[1].Value
$hash = (Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash.ToLowerInvariant()
$keyHome = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WearTAK\WEARTAK-SIM-DEV-UpdateSigning'
$protectedKey = Join-Path $keyHome 'private-key.dpapi'
$publicKey = Join-Path $PSScriptRoot 'UpdatePublicKey.xml'
$entropy = [Text.Encoding]::UTF8.GetBytes('WEARTAK-SIM-DEV-UPDATE-KEY-v1')
Add-Type -AssemblyName System.Security
if (-not (Test-Path -LiteralPath $protectedKey -PathType Leaf)) {
    if (Test-Path -LiteralPath $protectedKey) { throw 'Signing key path is not a regular file.' }
    New-Item -ItemType Directory -Path $keyHome -Force | Out-Null
    $rsa = New-Object Security.Cryptography.RSACryptoServiceProvider(3072)
    try {
        $rsa.PersistKeyInCsp = $false
        $blob = [Security.Cryptography.ProtectedData]::Protect(
            $rsa.ExportCspBlob($true), $entropy, [Security.Cryptography.DataProtectionScope]::CurrentUser)
        $stream = [IO.File]::Open($protectedKey, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
        try { $stream.Write($blob, 0, $blob.Length) } finally { $stream.Dispose() }
        $xml = $rsa.ToXmlString($false)
        [IO.File]::WriteAllText($publicKey, $xml, (New-Object Text.UTF8Encoding($false)))
    } finally { $rsa.Dispose() }
} elseif (-not (Test-Path -LiteralPath $publicKey -PathType Leaf)) {
    throw 'Protected signing key exists but public trust file is missing; do not generate a replacement key.'
}
$keyBytes = [Security.Cryptography.ProtectedData]::Unprotect(
    [IO.File]::ReadAllBytes($protectedKey), $entropy, [Security.Cryptography.DataProtectionScope]::CurrentUser)
$signer = New-Object Security.Cryptography.RSACryptoServiceProvider
try {
    $signer.PersistKeyInCsp = $false
    $signer.ImportCspBlob($keyBytes)
    $expectedPublicKey = [IO.File]::ReadAllText($publicKey)
    if ($signer.ToXmlString($false) -cne $expectedPublicKey) {
        throw 'Protected signing key does not match the pinned public trust key; refusing to sign.'
    }
    $message = "WEARTAK-SIM-DEV-UPDATE-v1`n$buildId`n$name`n$hash`n"
    $signature = [Convert]::ToBase64String($signer.SignData(
        [Text.Encoding]::UTF8.GetBytes($message), [Security.Cryptography.CryptoConfig]::MapNameToOID('SHA256')))
    $manifest = [ordered]@{
        build_id = $buildId
        file = $name
        sha256 = $hash
        signature = $signature
    } | ConvertTo-Json -Compress
    [IO.File]::WriteAllText($ManifestPath, $manifest, (New-Object Text.UTF8Encoding($false)))
} finally {
    $signer.Dispose()
    [Array]::Clear($keyBytes, 0, $keyBytes.Length)
}
Write-Output "Manifest: $ManifestPath"
Write-Output "EXE SHA-256: $hash"
