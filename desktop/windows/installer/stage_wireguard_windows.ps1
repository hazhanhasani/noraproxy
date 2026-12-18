[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string]$OutputDirectory,
    [Parameter()]
    [ValidateNotNullOrEmpty()]
    [string]$LocalMsi
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'Windows is required for Authenticode validation.'
}

# Keep validation independent of download. This is the upstream x64 package
# pinned by the Microsoft winget manifest; never derive trust from HTTPS alone.
$name = 'wireguard-amd64-1.1.1.msi'
$url = 'https://download.wireguard.com/windows-client/' + $name
$digest = '7BFED60AD61B785C914B38B61555A975488E1D3EC472DBFB2FCDF498FCA75242'
$output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
$temporary = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid().ToString('N') + '.msi')

try {
    if ($PSBoundParameters.ContainsKey('LocalMsi')) {
        Copy-Item -LiteralPath $LocalMsi -Destination $temporary
    } else {
        Invoke-WebRequest -Uri $url -OutFile $temporary -MaximumRedirection 0
    }

    if ((Get-FileHash -LiteralPath $temporary -Algorithm SHA256).Hash -cne $digest) {
        throw 'Unexpected WireGuard x64 MSI checksum.'
    }
    if ((Get-AuthenticodeSignature -LiteralPath $temporary).Status -ne 'Valid') {
        throw 'WireGuard x64 MSI Authenticode verification failed.'
    }

    $null = New-Item -ItemType Directory -Path $output
    Copy-Item -LiteralPath $temporary -Destination (Join-Path $output $name)
    Set-Content -LiteralPath (Join-Path $output ($name + '.sha256')) -Encoding Ascii -Value ($digest.ToLowerInvariant() + '  ' + $name)
} finally {
    Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
}
