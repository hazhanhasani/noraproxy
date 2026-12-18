param(
    [Parameter(Mandatory)][string] $WorkDirectory,
    [Parameter(Mandatory)][string] $Destination
)
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or ![Environment]::Is64BitProcess) {
    throw 'OpenVPN staging is restricted to the disposable x64 packaging runner.'
}
$pin = '77B20C83628280422CA04D8979FF61E5871592283231B258EEC63AFD1E8F3BC3'
$url = 'https://swupdate.openvpn.org/community/releases/OpenVPN-2.7.10-I001-amd64.msi'
foreach ($directory in @($WorkDirectory, $Destination)) {
    if (Test-Path -LiteralPath $directory) { throw 'OpenVPN staging paths must be fresh.' }
}
New-Item -ItemType Directory -Path $WorkDirectory | Out-Null
$msi = Join-Path $WorkDirectory 'OpenVPN-2.7.10-I001-amd64.msi'
$extract = Join-Path $WorkDirectory 'expanded'
Invoke-WebRequest $url -OutFile $msi
if ((Get-FileHash -LiteralPath $msi -Algorithm SHA256).Hash -cne $pin -or
    (Get-AuthenticodeSignature -LiteralPath $msi).Status -ne 'Valid') {
    throw 'Unexpected OpenVPN MSI. No runtime will be staged.'
}
# Administrative extraction only: do not install a vendor service or modify existing drivers.
$installer = Join-Path ([Environment]::SystemDirectory) 'msiexec.exe'
$p = Start-Process -FilePath $installer -ArgumentList @('/a', ('"{0}"' -f $msi), '/qn', ('TARGETDIR="{0}"' -f $extract)) -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "OpenVPN administrative extraction failed ($($p.ExitCode))." }
$files = @(Get-ChildItem -LiteralPath $extract -Recurse -File)
if (@($files | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count -ne 0) {
    throw 'Unexpected redirected file in extracted runtime.'
}
$binaries = @($files | Where-Object { $_.Name -ieq 'openvpn.exe' })
if ($binaries.Count -ne 1 -or $binaries[0].Directory.Name -ine 'bin' -or
    (Get-AuthenticodeSignature -LiteralPath $binaries[0].FullName).Status -ne 'Valid') {
    throw 'Expected exactly one signed OpenVPN client in the bin directory.'
}
$binary = $binaries[0]
$bin = Join-Path $Destination 'bin'
$notices = Join-Path $Destination 'notices'
New-Item -ItemType Directory -Path $bin, $notices | Out-Null
Copy-Item -LiteralPath $binary.FullName -Destination $bin
foreach ($dll in @(Get-ChildItem -LiteralPath $binary.DirectoryName -File -Filter '*.dll')) {
    Copy-Item -LiteralPath $dll.FullName -Destination $bin
}
# Retain vendor-provided terms; fail closed rather than emit an unlicensed package.
$license = Join-Path $notices 'OpenVPN-COPYING.txt'
Invoke-WebRequest 'https://raw.githubusercontent.com/OpenVPN/openvpn/fa51f369c51806271a75be813169e368dc13885d/COPYING' -OutFile $license
if ((Get-FileHash -LiteralPath $license -Algorithm SHA256).Hash.ToLowerInvariant() -cne '2bb17fe225c16734912c86003329ff44981ddae5f3a55bb2fa55b6938a12241b') {
    throw 'OpenVPN source license hash did not match.'
}
$vendorNotices = @($files | Where-Object {
    $_.Name -match '^(?:COPYING|COPYRIGHT|LICENSE|NOTICE)(?:[-_.][a-zA-Z0-9_.-]+)?$'
})
if ($vendorNotices.Count -eq 0) { throw 'Vendor licensing files are missing from the extracted package.' }
for ($i = 0; $i -lt $vendorNotices.Count; $i++) {
    Copy-Item -LiteralPath $vendorNotices[$i].FullName -Destination (Join-Path $notices ("{0}-{1}" -f $i, $vendorNotices[$i].Name))
}
@(
    'OpenVPN Community 2.7.10, unmodified x64 user-mode binaries'
    "Original signed MSI: $url"
    "Original MSI SHA-256: $pin"
    'OpenVPN source: https://github.com/OpenVPN/openvpn/tree/fa51f369c51806271a75be813169e368dc13885d'
    'Corresponding release source: https://swupdate.openvpn.org/community/releases/openvpn-2.7.10.tar.gz'
    'Windows build/packaging instructions: https://github.com/OpenVPN/openvpn-build/tree/master/windows-msi'
    'This review package does not provision a DCO or TAP driver.'
) | Set-Content -LiteralPath (Join-Path $notices 'Sources.txt') -Encoding utf8
Get-ChildItem -LiteralPath $bin -File | Sort-Object Name | ForEach-Object {
    "{0}  bin/{1}" -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), $_.Name
} | Set-Content -LiteralPath (Join-Path $Destination 'runtime.sha256') -Encoding ascii
