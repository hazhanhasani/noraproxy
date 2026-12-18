# Imported only by the disposable hosted Windows WireGuard fixture.
Set-StrictMode -Version Latest

$WireGuardFixtureProduct = '{5D46ED04-DEA2-47D0-A957-F82C3EF577FE}'
$WireGuardFixtureRegistry = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall'
$WireGuardFixtureRegistry32 = 'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall'
$WireGuardFixtureMsi = Join-Path ([Environment]::SystemDirectory) 'msiexec.exe'

function Get-WireGuardFixtureServices {
    @(Get-Service -Name 'WireGuard*' -ErrorAction SilentlyContinue)
}

function Test-WireGuardFixtureInstalled {
    (Test-Path -LiteralPath (Join-Path $WireGuardFixtureRegistry $WireGuardFixtureProduct)) -or
    (Test-Path -LiteralPath (Join-Path $WireGuardFixtureRegistry32 $WireGuardFixtureProduct))
}

function Assert-EmptyWireGuardFixtureMachine([string]$Root) {
    if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
        [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne [Runtime.InteropServices.Architecture]::X64 -or
        -not [Environment]::Is64BitProcess) {
        throw 'Requires a disposable hosted native x64 Windows agent.'
    }
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    try {
        $principal = [Security.Principal.WindowsPrincipal]::new($identity)
        if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
            throw 'Requires existing administrator rights on the disposable runner; no elevation is requested.'
        }
    } finally { $identity.Dispose() }

    # Also refuse previous versions and custom MSI install locations.
    $installed = @(foreach ($tree in @($WireGuardFixtureRegistry, $WireGuardFixtureRegistry32)) {
        if (Test-Path -LiteralPath $tree) {
            Get-ChildItem -LiteralPath $tree | ForEach-Object {
                $display = $_.GetValue('DisplayName')
                if ($display -match '^WireGuard(?:\s|$)') { $_.PSChildName }
            }
        }
    })
    if ((Test-WireGuardFixtureInstalled) -or $installed.Count -gt 0 -or
        (Test-Path -LiteralPath $Root) -or @(Get-WireGuardFixtureServices).Count -gt 0) {
        throw 'Refusing to modify a pre-existing WireGuard installation or service.'
    }
}

function Invoke-WireGuardFixtureMsi([string[]]$Arguments) {
    $info = [Diagnostics.ProcessStartInfo]::new($WireGuardFixtureMsi)
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    $process = [Diagnostics.Process]::Start($info)
    if ($null -eq $process) { throw 'Unable to start Windows Installer.' }
    try {
        # Exit code 3010 requires a reboot; the fixture must not continue or claim evidence.
        if (-not $process.WaitForExit(180000)) { throw 'Windows Installer did not complete; machine state is uncertain.' }
        if ($process.ExitCode -ne 0) { throw "Windows Installer failed with status $($process.ExitCode)." }
    } finally { $process.Dispose() }
}

function Assert-WireGuardFixtureManager([string]$Binary) {
    $directory = Get-Item -LiteralPath ([IO.Path]::GetDirectoryName($Binary))
    $file = Get-Item -LiteralPath $Binary
    if (($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
        ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
        (Get-AuthenticodeSignature -LiteralPath $Binary).Status -ne 'Valid') {
        throw 'The installed WireGuard manager could not be trusted.'
    }
}

function Invoke-WireGuardFixtureManager([string]$Binary, [ValidateSet('/installmanagerservice','/uninstallmanagerservice','/uninstalltunnelservice')] [string]$Action, [string]$Name = '') {
    Assert-WireGuardFixtureManager $Binary
    if ($Action -eq '/uninstalltunnelservice' -and $Name -cnotmatch '^Nora[0-9a-f]{10}$') {
        throw 'Refusing to remove a tunnel outside the disposable test namespace.'
    }
    $arguments = if ($Name) { @($Action, $Name) } else { @($Action) }
    $process = Start-Process -FilePath $Binary -ArgumentList $arguments -PassThru
    try {
        if (-not $process.WaitForExit(20000)) {
            if (-not $process.HasExited) { $process.Kill($true) }
            throw 'Manager lifecycle command timed out.'
        }
        if ($process.ExitCode -ne 0) { throw 'Manager lifecycle command failed.' }
    } finally { $process.Dispose() }
}

function Remove-OwnedWireGuardFixture([string]$Binary, [bool]$ManagerAttempted) {
    if (-not (Test-WireGuardFixtureInstalled)) {
        throw 'The owned WireGuard MSI registration is missing; no shared state was changed.'
    }

    foreach ($service in @(Get-WireGuardFixtureServices)) {
        if ($service.Name -ceq 'WireGuardManager') {
            if (-not $ManagerAttempted) { throw 'Unexpected manager owner; refusing cleanup.' }
        } elseif ($service.Name -cnotmatch '^WireGuardTunnel\$Nora[0-9a-f]{10}$') {
            throw 'An unrelated WireGuard service appeared; refusing cleanup.'
        }
    }
    foreach ($service in @(Get-WireGuardFixtureServices | Where-Object { $_.Name -cmatch '^WireGuardTunnel\$Nora[0-9a-f]{10}$' })) {
        Invoke-WireGuardFixtureManager $Binary '/uninstalltunnelservice' ($service.Name.Split('$', 2)[1])
    }
    if ($ManagerAttempted -and (Get-Service -Name 'WireGuardManager' -ErrorAction SilentlyContinue)) {
        Invoke-WireGuardFixtureManager $Binary '/uninstallmanagerservice'
    }
    Invoke-WireGuardFixtureMsi @('/x', $WireGuardFixtureProduct, '/qn', '/norestart')
    if ((Test-WireGuardFixtureInstalled) -or @(Get-WireGuardFixtureServices).Count -gt 0) {
        throw 'Owned MSI or service remains after cleanup.'
    }
}
