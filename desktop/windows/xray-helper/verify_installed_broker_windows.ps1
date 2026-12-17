param(
  [Parameter(Mandatory)][string] $VerifiedRuntime,
  [Parameter(Mandatory)][string] $Broker
)
$ErrorActionPreference = 'Stop'

# The fixture briefly provisions a fresh path under Program Files. Never use an existing
# Nora installation or run on an owner's machine; this step tests ACL and digest checks only.
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    ![Environment]::Is64BitProcess) { throw 'This exercise requires a disposable GitHub-hosted Windows runner.' }
$base = [Environment]::GetFolderPath([Environment+SpecialFolder]::ProgramFiles)
$root = Join-Path $base 'NoraProxy'
if ([string]::IsNullOrWhiteSpace($base) -or (Test-Path -LiteralPath $root)) {
    throw 'Refusing to reuse an existing installation path.'
}
$sourceBroker = (Resolve-Path -LiteralPath $Broker).Path
$sourceHelper = Join-Path (Resolve-Path -LiteralPath $VerifiedRuntime).Path 'nora-xray-helper.exe'
$sourceDriver = Join-Path (Resolve-Path -LiteralPath $VerifiedRuntime).Path 'wintun.dll'
$admins = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')

function Invoke-Readiness([string]$Executable) {
    $p = Start-Process -FilePath $Executable -ArgumentList '--check-installed-runtime' -PassThru
    try {
        if (!$p.WaitForExit(12000)) { $p.Kill(); throw 'Broker readiness check did not exit.' }
        return $p.ExitCode
    } finally { $p.Dispose() }
}

# Same verified binary must not accept a writable build directory.
if ((Invoke-Readiness $sourceBroker) -eq 0) { throw 'Broker accepted a location outside the protected installation.' }

$created = $false
try {
    $null = New-Item -ItemType Directory -Path $root
    $created = $true
    $runtime = Join-Path $root 'TunnelRuntime'
    $null = New-Item -ItemType Directory -Path $runtime
    $installed = Join-Path $runtime 'NoraProxy.TunnelBroker.exe'
    $driver = Join-Path $runtime 'wintun.dll'
    $helper = Join-Path $runtime 'nora-xray-helper.exe'
    Copy-Item -LiteralPath $sourceBroker -Destination $installed
    Copy-Item -LiteralPath $sourceHelper -Destination $helper
    Copy-Item -LiteralPath $sourceDriver -Destination $driver
    foreach ($path in @($root, $runtime, $installed, $driver, $helper)) {
        $acl = Get-Acl -LiteralPath $path
        $acl.SetOwner($admins)
        Set-Acl -LiteralPath $path -AclObject $acl
    }
    if ((Invoke-Readiness $installed) -ne 0) { throw 'Valid admin-owned runtime was not accepted.' }

    # Use only the synthetic IPv4 benchmark and unique-local IPv6 test destinations.
    $prefixes = @('198.18.7.3/32', 'fd5e:6e6f:7261:7::3/128')
    foreach ($prefix in $prefixes) {
        if (Get-NetRoute -DestinationPrefix $prefix -ErrorAction SilentlyContinue) { throw 'Installed exercise route already exists.' }
    }
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -- --xray-owner-smoke $runtime
    if ($LASTEXITCODE -ne 0) { throw 'Installed helper route test failed.' }
    foreach ($prefix in $prefixes) {
        if (Get-NetRoute -DestinationPrefix $prefix -ErrorAction SilentlyContinue) { throw 'Installed helper left its route behind.' }
    }

    # A modified file is rejected even in the trusted directory. This does not load the driver.
    Add-Content -LiteralPath $driver -Value 'synthetic mutation' -Encoding ascii
    if ((Invoke-Readiness $installed) -ne 4) { throw 'Tampered runtime did not fail its digest check.' }
    Write-Host 'Protected broker location and pinned runtime accepted; writable copy and tampering rejected.'
} finally {
    if ($created) { Remove-Item -LiteralPath $root -Force -Recurse }
}
