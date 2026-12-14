param(
    [Parameter(Mandatory = $true)]
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2
if (-not [IO.Path]::IsPathRooted($OutputDirectory) -or
    -not (Test-Path -LiteralPath $OutputDirectory -PathType Container)) {
    throw 'OutputDirectory must be an existing absolute directory.'
}
$output = (Resolve-Path -LiteralPath $OutputDirectory).ProviderPath
$compiler = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (-not (Test-Path -LiteralPath $compiler -PathType Leaf)) {
    throw 'Windows .NET Framework 64-bit C# compiler not found.'
}
$buildId = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffZ', [Globalization.CultureInfo]::InvariantCulture)
$buildId += '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8)
$destination = Join-Path $output "WEARTAK-SIM-DEV-$buildId-windows-x86_64.exe"
if (Test-Path -LiteralPath $destination) { throw "Output already exists: $destination" }
if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'UpdatePublicKey.xml') -PathType Leaf)) {
    throw 'Pinned launcher update public key not found.'
}
$icon = Join-Path $PSScriptRoot 'WearTAK-Dev.ico'
if (-not (Test-Path -LiteralPath $icon -PathType Leaf)) {
    throw 'WearTAK Dev launcher icon not found.'
}
$buildInfo = Join-Path $output ('.WEARTAK-SIM-DEV-' + [Guid]::NewGuid().ToString('N') + '.cs')
try {
    $literal = $buildId.Replace('\', '\\').Replace('"', '\"')
    [IO.File]::WriteAllText($buildInfo,
        "internal static class BuildInfo { internal const string Id = `"$literal`"; }",
        [Text.Encoding]::ASCII)
    & $compiler /nologo /target:exe /platform:x64 `
        "/win32icon:$icon" `
        /reference:System.Web.Extensions.dll /reference:System.Management.dll /reference:System.Security.dll `
        /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll `
        "/resource:$(Join-Path $PSScriptRoot 'UpdatePublicKey.xml'),WEARTAK_SIM_DEV.UpdatePublicKey.xml" `
        "/out:$destination" (Join-Path $PSScriptRoot 'StandaloneLauncher.cs') `
        (Join-Path $PSScriptRoot 'SimulatorDnsResolver.cs') $buildInfo
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $destination -PathType Leaf)) {
        throw 'Standalone EXE compilation failed.'
    }
} catch {
    if (Test-Path -LiteralPath $destination -PathType Leaf) { Remove-Item -LiteralPath $destination -Force }
    throw
} finally {
    if (Test-Path -LiteralPath $buildInfo -PathType Leaf) { Remove-Item -LiteralPath $buildInfo -Force }
}
Write-Output "EXE: $destination"
Write-Output "SHA-256: $((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash)"
