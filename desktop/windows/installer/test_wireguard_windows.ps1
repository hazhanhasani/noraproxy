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
    if ($LASTEXITCODE -ne 0) {
        # The disposable runner has no pre-existing WireGuard install. Read its
        # ring log before manager removal; expose only fixed categories/counts.
        # Never print, upload, or persist the raw lines or a configuration.
        # /dumplog is the documented official WireGuard manager diagnostic switch.
        $info = [Diagnostics.ProcessStartInfo]::new($binary, '/dumplog')
        $info.UseShellExecute = $false
        $info.RedirectStandardOutput = $true
        $info.RedirectStandardError = $true
        $log = $null
        try {
            $log = [Diagnostics.Process]::Start($info)
            $out = $log.StandardOutput.ReadToEndAsync()
            $err = $log.StandardError.ReadToEndAsync()
            if (!$log.WaitForExit(8000)) { $log.Kill($true); throw 'Diagnostic process timeout.' }
            [void]$err.GetAwaiter().GetResult()
            if ($log.ExitCode -ne 0) { throw 'Diagnostic process failed.' }
            $lines = $out.GetAwaiter().GetResult() -split "\n"
            $markers = [ordered]@{
                resolving_dns = 'Resolving DNS names'
                creating_adapter = 'Creating network adapter'
                adapter_retry = 'Retrying adapter creation'
                dropping_privileges = 'Dropping privileges'
                configuring_interface = 'Setting interface configuration'
                startup_complete = 'Startup complete'
                shutdown = 'Shutting down'
                address_in_use = 'already in use|address already in use|only one usage'
                access_denied = 'access is denied|access denied'
                service_control_lock = 'SCM locked'
                adapter_or_driver_error = 'unable to create.*adapter|failed to create.*adapter|unable to install.*driver'
            }
            $counts = foreach ($key in $markers.Keys) {
                "$key=$(@($lines | Where-Object { $_ -match $markers[$key] }).Count)"
            }
            Write-Host ('WireGuard fixture diagnostic categories: ' + ($counts -join ', '))
        } catch { Write-Host 'WireGuard fixture diagnostics unavailable; original test failure retained.' }
        finally { if ($null -ne $log) { $log.Dispose() } }
        throw 'WireGuard handshake integration failed.'
    }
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