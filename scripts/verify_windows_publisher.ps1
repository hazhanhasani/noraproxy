[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$ExpectedSubject,
    [Parameter(Mandatory)][ValidateCount(1, 10)][string[]]$Paths
)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($ExpectedSubject)) { throw 'Release publisher subject is required.' }
foreach ($path in $Paths) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing release file: $path" }
    $signature = Get-AuthenticodeSignature -LiteralPath $path
    if ($signature.Status -ne 'Valid' -or $null -eq $signature.SignerCertificate -or
        $null -eq $signature.TimeStamperCertificate) {
        throw "Expected a valid trusted timestamped Authenticode signature: $path"
    }
    if (![string]::Equals($signature.SignerCertificate.Subject, $ExpectedSubject, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Unexpected Authenticode publisher on $path"
    }
    Write-Host "Verified publisher and timestamp: $(Split-Path -Leaf $path)"
}
