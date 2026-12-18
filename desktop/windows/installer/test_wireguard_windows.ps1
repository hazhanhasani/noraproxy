$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'wireguard_fixture_ownership.ps1')
$root = Join-Path $env:ProgramFiles 'WireGuard'
$binary = Join-Path $root 'wireguard.exe'
$fixtureRoutes = @('198.18.92.1/32','198.18.92.2/32','198.18.93.1/32','198.18.93.2/32')
Assert-EmptyWireGuardFixtureMachine $root
if (Get-NetRoute -DestinationPrefix $fixtureRoutes -ErrorAction SilentlyContinue) {
    throw 'Refusing to modify existing fixture routes.'
}

$stage = Join-Path $env:RUNNER_TEMP ([Guid]::NewGuid().ToString('N'))
$ownedMsi = $false
$managerAttempted = $false
$primaryError = $null
try {
    & (Join-Path $PSScriptRoot 'stage_wireguard_windows.ps1') -OutputDirectory $stage
    $msi = Join-Path $stage 'wireguard-amd64-1.1.1.msi'
    # Reconfirm just before MSI execution and never use a PATH-based executable.
    Assert-EmptyWireGuardFixtureMachine $root
    Invoke-WireGuardFixtureMsi @('/i', $msi, '/qn', '/norestart', 'DO_NOT_LAUNCH=1')
    if (-not (Test-WireGuardFixtureInstalled)) { throw 'Official x64 product registration was not found.' }
    $ownedMsi = $true
    $managerAttempted = $true
    Invoke-WireGuardFixtureManager $binary '/installmanagerservice'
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
} catch {
    $primaryError = $_
} finally {
    try {
        if ($ownedMsi) {
            Remove-OwnedWireGuardFixture $binary $managerAttempted
            if (Get-NetRoute -DestinationPrefix $fixtureRoutes -ErrorAction SilentlyContinue) {
                throw 'A fixture route remains after cleanup.'
            }
        }
    } catch {
        if ($null -eq $primaryError) { throw }
        Write-Warning ('WireGuard ownership cleanup also failed: ' + $_.Exception.Message)
    } finally {
        if (Test-Path -LiteralPath $stage) {
            Remove-Item -LiteralPath $stage -Recurse -Force
        }
    }
}
if ($null -ne $primaryError) { throw $primaryError }
