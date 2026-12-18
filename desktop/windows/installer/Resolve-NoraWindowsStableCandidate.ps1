[CmdletBinding()]
param(
    [Parameter(Mandatory)][switch]$EnableStableCandidate,
    [Parameter(Mandatory)][string]$Version,
    [switch]$FirstStableCandidate,
    [string]$PreviousStableTag
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$EnableStableCandidate) { throw 'Stable candidate must be explicitly enabled.' }

function ConvertTo-MsiProductVersion([string]$Value) {
    if ($Value -cnotmatch '\A(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,4})\z') {
        throw 'Invalid canonical three-part MSI product version.'
    }
    $parsed = [version]::Parse($Value)
    if ($parsed.Major -gt 255 -or $parsed.Minor -gt 255 -or $parsed.Build -gt 65535 -or $parsed -eq [version]'0.0.0') {
        throw 'MSI product version is out of range.'
    }
    return $parsed
}

$candidate = ConvertTo-MsiProductVersion $Version
$hasPrevious = $PSBoundParameters.ContainsKey('PreviousStableTag')
if (($FirstStableCandidate.IsPresent -and $hasPrevious) -or (!$FirstStableCandidate.IsPresent -and !$hasPrevious)) {
    throw 'Specify either the previous stable tag or explicitly assert first stable candidate.'
}
if ($hasPrevious) {
    if (!$PreviousStableTag.StartsWith('windows-v', [StringComparison]::Ordinal)) {
        throw 'Previous release must use the stable Windows tag namespace.'
    }
    $previous = ConvertTo-MsiProductVersion ($PreviousStableTag.Substring('windows-v'.Length))
    if ($candidate -le $previous) { throw 'Stable candidate must be newer than the previous stable release.' }
}

$required = @(
    'NORA_SIGN_ENDPOINT', 'NORA_SIGN_ACCOUNT', 'NORA_SIGN_CERTIFICATE_PROFILE', 'NORA_SIGN_PUBLISHER_SUBJECT',
    'NORA_AZURE_CLIENT_ID', 'NORA_AZURE_TENANT_ID', 'NORA_AZURE_SUBSCRIPTION_ID'
)
foreach ($name in $required) {
    $value = [Environment]::GetEnvironmentVariable($name)
    if ([string]::IsNullOrWhiteSpace($value) -or $value.Length -gt 1024 -or $value -ne $value.Trim() -or $value -match '[\x00-\x1f\x7f]') {
        throw "Missing or invalid protected signing setting: $name."
    }
}
try { $endpoint = [uri]::new($env:NORA_SIGN_ENDPOINT, [UriKind]::Absolute) }
catch { throw 'Unexpected Azure Artifact Signing endpoint.' }
if ($endpoint.Scheme -cne 'https' -or $endpoint.IdnHost -cnotmatch '\A[a-z0-9]+\.codesigning\.azure\.net\z' -or
    !$endpoint.IsDefaultPort -or $endpoint.UserInfo -or $endpoint.Query -or $endpoint.Fragment -or $endpoint.AbsolutePath -cne '/') {
    throw 'Unexpected Azure Artifact Signing endpoint.'
}
foreach ($name in @('NORA_AZURE_CLIENT_ID', 'NORA_AZURE_TENANT_ID', 'NORA_AZURE_SUBSCRIPTION_ID')) {
    $guid = [guid]::Empty
    if (![guid]::TryParseExact([Environment]::GetEnvironmentVariable($name), 'D', [ref]$guid) -or $guid -eq [guid]::Empty) {
        throw "Invalid protected identity setting: $name."
    }
}
try {
    $dn = [System.Security.Cryptography.X509Certificates.X500DistinguishedName]::new($env:NORA_SIGN_PUBLISHER_SUBJECT)
    if (!$dn.Name) { throw 'Missing publisher subject.' }
}
catch { throw 'Invalid protected publisher subject.' }

# Build metadata only. No credentials, paths, registry changes, installation or publication.
# UpgradeCode is distinct from both the desktop preview and protected review Inno AppIds.
$asset = "NoraProxy-Windows-Setup-${candidate}-win-x64.exe"
[pscustomobject]@{
    Channel = 'Stable'
    Tag = "windows-v$candidate"
    ProductVersion = $candidate.ToString()
    UpgradeCode = 'EB39AB03-CA2E-4408-8C09-21B4F3CECF22'
    ReleaseAsset = $asset
    ChecksumAsset = "$asset.sha256"
}
