param(
  [Parameter(Mandatory)][string] $BuiltRuntime,
  [Parameter(Mandatory)][string] $StageDirectory
)

$ErrorActionPreference = 'Stop'
$runtime = (Resolve-Path $BuiltRuntime).Path
$coreArchiveHash = '1262522266337b824f07beb8e1375786b437683b3890105469088f8e17e0a69d'
$driverHash = 'e5da8447dc2c320edc0fc52fa01885c103de8c118481f683643cacc3220dafce'
$archive = Join-Path $runtime 'xray.zip'
$helper = Join-Path $runtime 'nora-xray-helper.exe'
$driver = Join-Path $runtime 'wintun.dll'
if ((Get-FileHash -Algorithm SHA256 $archive).Hash.ToLowerInvariant() -cne $coreArchiveHash) { throw 'Unexpected Xray archive digest.' }
if ((Get-FileHash -Algorithm SHA256 $driver).Hash.ToLowerInvariant() -cne $driverHash) { throw 'Unexpected Wintun DLL digest.' }
if ((Get-AuthenticodeSignature -LiteralPath $driver).Status -ne 'Valid') { throw 'Wintun DLL Authenticode verification failed.' }
foreach ($file in @($helper, $driver)) {
    $item = Get-Item -LiteralPath $file
    if ($item.Length -lt 1 -or $item.Length -gt 67108864 -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Unexpected runtime file attributes.'
    }
}
if (Test-Path $StageDirectory) { throw 'Runtime staging directory already exists.' }
New-Item -ItemType Directory -Path $StageDirectory | Out-Null
Copy-Item -LiteralPath $helper, $driver -Destination $StageDirectory
$checksums = Join-Path $StageDirectory 'runtime-build.sha256'
foreach ($name in @('nora-xray-helper.exe','wintun.dll')) {
    $file = Join-Path $StageDirectory $name
    $digest = (Get-FileHash -Algorithm SHA256 $file).Hash.ToLowerInvariant()
    "$digest  $name" | Add-Content -Path $checksums -Encoding ascii
}
# This manifest records build outputs, not publisher trust. Embed the helper hash in the
# installer/launcher build and use an administrator-owned install path before elevation.
Write-Host 'Staged pinned x64 runtime and verified official Wintun signer; no installer changed.'
