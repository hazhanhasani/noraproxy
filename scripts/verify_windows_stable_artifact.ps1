[CmdletBinding(DefaultParameterSetName='Previous')]
param(
    [Parameter(Mandatory)][string]$Tag,
    [Parameter(Mandatory,ParameterSetName='Previous')][string]$PreviousStableTag,
    [Parameter(Mandatory,ParameterSetName='First')][switch]$FirstStable,
    [Parameter(Mandatory)][string]$Msi,
    [Parameter(Mandatory)][string]$Checksum,
    [Parameter(Mandatory)][string]$PayloadManifest,
    [Parameter(Mandatory)][string]$ExpectedMsiSha256,
    [Parameter(Mandatory)][string]$ExpectedManifestSha256,
    [Parameter(Mandatory)][string]$WixExe,
    [Parameter(Mandatory)][string]$WixExeSha256,
    [string]$ExpectedPublisher = $env:NORA_SIGN_PUBLISHER_SUBJECT
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$IsWindows) { throw 'Native Windows verification is required; there is no substitute PASS.' }
if ([string]::IsNullOrWhiteSpace($ExpectedPublisher)) { throw 'An expected public-trust publisher subject is required.' }

function Get-PlainFile([string]$Path) {
    $file = Get-Item -LiteralPath $Path -Force
    if ($file -isnot [IO.FileInfo] -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'An input is not a regular non-linked file.'
    }
    for ($dir = $file.Directory; $null -ne $dir; $dir = $dir.Parent) {
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Input path directory is redirected.' }
    }
    return $file.FullName
}

$msiPath = Get-PlainFile $Msi
$checksumPath = Get-PlainFile $Checksum
$manifestPath = Get-PlainFile $PayloadManifest
$wixPath = Get-PlainFile $WixExe
if ($WixExeSha256 -cnotmatch '\A[a-f0-9]{64}\z' -or
    (Get-FileHash -LiteralPath $wixPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $WixExeSha256) {
    throw 'WiX executable does not match its independently trusted SHA-256.'
}
$portable = Join-Path $PSScriptRoot 'nora_windows_stable_artifact.py'
$argv = @($portable,'--tag',$Tag,'--msi',$msiPath,'--checksum',$checksumPath,'--manifest',$manifestPath,
    '--msi-sha',$ExpectedMsiSha256,'--manifest-sha',$ExpectedManifestSha256)
if ($PSCmdlet.ParameterSetName -eq 'First') { $argv += '--first-stable' }
else { $argv += @('--previous-tag',$PreviousStableTag) }
$raw = & python @argv
if ($LASTEXITCODE -ne 0) { throw 'Portable Windows Stable identity and digest verification failed.' }
$identity = $raw | ConvertFrom-Json
& (Join-Path $PSScriptRoot 'verify_windows_publisher.ps1') -ExpectedSubject $ExpectedPublisher -Paths @($msiPath)

# Authenticode above precedes parsing; only the metadata helper is exercised on unsigned fixtures.
. (Join-Path $PSScriptRoot 'nora_windows_stable_msi_metadata.ps1')
Assert-NoraWindowsStableMsiMetadata -PackagePath $msiPath -ExpectedVersion $identity.ProductVersion -ExpectedUpgradeCode $identity.UpgradeCode
function Get-WixFileId([string]$Relative) {
    return 'F' + [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData(
        [Text.Encoding]::UTF8.GetBytes($Relative))).Substring(0, 32)
}

$temp = Join-Path ([IO.Path]::GetTempPath()) ('nora-msi-accept-' + [Guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $temp
try {
    $export = Join-Path $temp 'cabinet'
    $xml = Join-Path $temp 'verified.wxs'
    & $wixPath msi decompile -x $export -o $xml $msiPath
    if ($LASTEXITCODE -ne 0) { throw 'Read-only MSI cabinet export failed.' }
    $files = Join-Path $export 'File'
    & python @argv --cabinet $files
    if ($LASTEXITCODE -ne 0) { throw 'Frozen payload manifest does not match the MSI cabinet.' }
    $identities = @('Desktop/NoraProxy.exe','TunnelRuntime/NoraProxy.TunnelBroker.exe','TunnelRuntime/nora-xray-helper.exe')
    # WiX's File IDs have no file extension. Copy only verified bytes to canonical
    # names so Windows selects the PE Authenticode subject provider consistently.
    $certPaths = foreach ($logical in $identities) {
        $leaf = Get-PlainFile (Join-Path $files (Get-WixFileId $logical))
        $dest = Join-Path $temp ([IO.Path]::GetFileName($logical))
        [IO.File]::Copy($leaf, $dest, $false)
        if ((Get-FileHash -LiteralPath $leaf).Hash -cne (Get-FileHash -LiteralPath $dest).Hash) {
            throw 'Authenticode verification copy changed.'
        }
        $dest
    }
    & (Join-Path $PSScriptRoot 'verify_windows_publisher.ps1') -ExpectedSubject $ExpectedPublisher -Paths $certPaths
    if ((Get-FileHash -LiteralPath $msiPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $ExpectedMsiSha256) {
        throw 'MSI changed during read-only inspection.'
    }
    Write-Host 'PASS: artifact identity, signer and cabinet bytes verified. Runtime install/upgrade/traffic acceptance remains separate.'
} finally {
    if ((Get-Item -LiteralPath $temp -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'Refusing to remove redirected verification directory.'
    }
    Remove-Item -LiteralPath $temp -Recurse -Force
}
