param([Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'Requires disposable Windows CI'
}
function Expand-VerifiedClient([string]$Name, [string]$Url, [string]$Hash) {
    $msi = Join-Path $env:RUNNER_TEMP "$Name-nora.msi"
    $stage = Join-Path $env:RUNNER_TEMP "$Name-nora-source"
    Invoke-WebRequest $Url -OutFile $msi
    if ((Get-FileHash $msi).Hash -cne $Hash -or (Get-AuthenticodeSignature $msi).Status -ne 'Valid') {
        throw "Unexpected $Name payload"
    }
    $p = Start-Process msiexec.exe -ArgumentList @('/a', $msi, '/qn', "TARGETDIR=$stage") -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "$Name extraction failed" }
    Get-ChildItem $stage -File -Recurse | ForEach-Object { Write-Host "$Name package: $($_.Name)" }
    return $stage
}
$ov = Expand-VerifiedClient 'OpenVPN' 'https://swupdate.openvpn.org/community/releases/OpenVPN-2.7.10-I001-amd64.msi' '77B20C83628280422CA04D8979FF61E5871592283231B258EEC63AFD1E8F3BC3'
$wg = Expand-VerifiedClient 'WireGuard' 'https://download.wireguard.com/windows-client/wireguard-amd64-1.1.1.msi' '7BFED60AD61B785C914B38B61555A975488E1D3EC472DBFB2FCDF498FCA75242'
$ovBin = Join-Path $Destination 'OpenVPN/bin'
$wgBin = Join-Path $Destination 'WireGuard'
$driver = Join-Path $Destination 'TAP'
New-Item -ItemType Directory -Path $ovBin,$wgBin,$driver | Out-Null
function Get-UniqueFile([string]$Root,[string]$Name) {
    $items = @(Get-ChildItem $Root -Filter $Name -Recurse -File)
    if ($items.Count -ne 1) { throw "Expected exactly one $Name" }
    return $items[0].FullName
}
foreach ($name in 'openvpn.exe','tapctl.exe') { Copy-Item (Get-UniqueFile $ov $name) $ovBin }
foreach ($name in 'wireguard.exe','wg.exe') { Copy-Item (Get-UniqueFile $wg $name) $wgBin }
Copy-Item (Join-Path (Split-Path (Get-UniqueFile $ov 'openvpn.exe')) '*.dll') $ovBin
# This MSI installs TAP via a custom action, outside its administrative image.
$msi = Join-Path $env:RUNNER_TEMP 'OpenVPN-nora.msi'
$p = Start-Process msiexec.exe -ArgumentList @('/i',$msi,'/qn','/norestart','ADDLOCAL=Drivers.TAPWindows6') -Wait -PassThru
if ($p.ExitCode -ne 0) { throw "TAP staging failed ($($p.ExitCode))" }
try {
    $packages = @(Get-WindowsDriver -Online | Where-Object {
        $_.OriginalFileName -like '*\OemVista.inf' -and $_.ClassName -eq 'Net' -and
        (Select-String -LiteralPath $_.OriginalFileName -SimpleMatch 'tap0901' -Quiet)
    })
    if ($packages.Count -ne 1) { throw "Expected one TAP package, got $($packages.Count)" }
    pnputil.exe /export-driver $packages[0].Driver $driver
    if ($LASTEXITCODE -ne 0) { throw 'TAP export failed' }
    $inf = Get-UniqueFile $driver 'OemVista.inf'
    if ((Split-Path $inf) -ne $driver) {
        $nested = Split-Path $inf
        Copy-Item (Join-Path $nested '*') $driver -Recurse
        Remove-Item $nested -Recurse -Force
    }
} finally {
    $p = Start-Process msiexec.exe -ArgumentList @('/x',$msi,'/qn','/norestart') -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw 'TAP build dependency removal failed' }
}
if (!(Test-Path "$driver/OemVista.inf")) { throw 'Missing TAP driver' }
foreach ($file in (Get-ChildItem $Destination -Recurse -Filter '*.exe')) {
    if ((Get-AuthenticodeSignature $file.FullName).Status -ne 'Valid') { throw "Untrusted binary $($file.Name)" }
}
foreach ($name in 'OpenVPN','WireGuard') {
    $source = if ($name -eq 'OpenVPN') { $ov } else { $wg }
    $notice = Join-Path $Destination "$name/Notices"
    New-Item -ItemType Directory -Path $notice | Out-Null
    Get-ChildItem $source -File -Recurse | Where-Object { $_.Name -match 'license|copying|copyright' } | Copy-Item -Destination $notice
}
@(
    'OpenVPN Community 2.7.10-I001 https://github.com/OpenVPN/openvpn/tree/v2.7.10'
    'TAP-Windows https://github.com/OpenVPN/tap-windows6'
    'WireGuard for Windows 1.1.1 https://git.zx2c4.com/wireguard-windows/'
) | Set-Content "$Destination/Sources.txt"
