$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'Requires a disposable hosted Windows agent.'
}
$root = Join-Path $env:ProgramFiles 'WireGuard'
if ((Test-Path $root) -or (Get-Service 'WireGuard*') -or
    (Get-NetRoute -DestinationPrefix '198.18.92.1/32','198.18.92.2/32','198.18.93.1/32','198.18.93.2/32' -ErrorAction SilentlyContinue)) {
    throw 'Refusing to modify existing services, files or routes.'
}
$msi = Join-Path $env:RUNNER_TEMP 'wg-msi.msi'
Invoke-WebRequest 'https://download.wireguard.com/windows-client/wireguard-amd64-1.1.1.msi' -OutFile $msi
# Microsoft winget-pkgs WireGuard.WireGuard 1.1.1, x64.
if ((Get-FileHash $msi).Hash -cne '7BFED60AD61B785C914B38B61555A975488E1D3EC472DBFB2FCDF498FCA75242' -or
    (Get-AuthenticodeSignature $msi).Status -ne 'Valid') { throw 'Unexpected WireGuard installer.' }
$binary = Join-Path $root 'wireguard.exe'
function Invoke-Manager([string]$Argument) {
    $process = Start-Process $binary -ArgumentList $Argument -PassThru
    if (!$process.WaitForExit(20000) -or $process.ExitCode -ne 0) { throw 'Manager lifecycle command failed.' }
}
$setup = Start-Process msiexec.exe -ArgumentList @('/i', $msi, '/qn', '/norestart', 'DO_NOT_LAUNCH=1') -Wait -PassThru
if ($setup.ExitCode -ne 0) { throw 'WireGuard installation failed.' }
try {
    Invoke-Manager '/installmanagerservice'
    $directory = Join-Path $root 'Data\Configurations'
    for ($i = 0; $i -lt 50 -and !(Test-Path $directory); $i++) { Start-Sleep -Milliseconds 250 }
    if (!(Test-Path $directory)) { throw 'Configuration directory missing.' }
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release --no-build -- --wireguard-loopback
    if ($LASTEXITCODE -ne 0) { throw 'WireGuard handshake integration failed.' }
    Start-Sleep -Seconds 2
    if ((Get-Service 'WireGuardTunnel$Nora*') -or (Get-ChildItem $directory -Filter 'Nora*') -or
        (Get-NetRoute -DestinationPrefix '198.18.92.1/32','198.18.92.2/32','198.18.93.1/32','198.18.93.2/32' -ErrorAction SilentlyContinue)) {
        throw 'Session service, configuration or route was left behind.'
    }
} finally {
    try { Invoke-Manager '/uninstallmanagerservice' }
    finally {
        $removed = Start-Process msiexec.exe -ArgumentList @('/x', $msi, '/qn', '/norestart') -Wait -PassThru
        if ($removed.ExitCode -ne 0) { throw 'WireGuard removal failed.' }
    }
}
