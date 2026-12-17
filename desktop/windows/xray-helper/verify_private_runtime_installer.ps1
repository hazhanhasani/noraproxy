param(
    [Parameter(Mandatory)][string] $VerifiedRuntime,
    [Parameter(Mandatory)][string] $Broker,
    [Parameter(Mandatory)][string] $OutputPath
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or ![Environment]::Is64BitProcess) {
    throw 'Run this prototype only on a disposable GitHub-hosted Windows runner.'
}
$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy'
$runtime = Join-Path $root 'TunnelRuntime'
if (Test-Path -LiteralPath $root) { throw 'Refusing to touch an existing Nora installation.' }
$iscc = Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'
if (!(Test-Path -LiteralPath $iscc)) {
    choco install innosetup --yes --no-progress
}
if (!(Test-Path -LiteralPath $iscc)) { throw 'Inno Setup compiler missing.' }
& $iscc "/DRuntimeSource=$VerifiedRuntime" "/DBrokerSource=$Broker" "/DOutputPath=$OutputPath" 'desktop/windows/installer/NoraRuntimeCiOnly.iss'
function Invoke-CheckedProcess([string] $Executable, [string[]] $Arguments) {
    $p = Start-Process -FilePath $Executable -ArgumentList $Arguments -PassThru
    try {
        if (!$p.WaitForExit(90000)) { $p.Kill(); throw 'Installer or readiness process timed out.' }
        return $p.ExitCode
    } finally { $p.Dispose() }
}

function Test-InstalledOfflinePipe([string] $Executable, [bool] $wrongPid) {
    # Use the real broker with the same local pipe ACL as the desktop. Never send a profile.
    $name = 'NoraProxy-Tun-' + [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $security = [IO.Pipes.PipeSecurity]::new()
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $security.SetOwner($identity.User)
    $security.SetAccessRuleProtection($true, $false)
    $security.AddAccessRule([IO.Pipes.PipeAccessRule]::new($identity.User, 'FullControl', 'Allow'))
    $identity.Dispose()
    $pipe = [IO.Pipes.NamedPipeServerStreamAcl]::Create($name, 'InOut', 1, 'Byte', 'Asynchronous, WriteThrough', 4096, 4096, $security)
    $cancel = [Threading.CancellationTokenSource]::new([TimeSpan]::FromSeconds(8))
    $proc = $null
    try {
        $connect = $pipe.WaitForConnectionAsync($cancel.Token)
        $claimedPid = if ($wrongPid) { [uint32]::MaxValue } else { $PID }
        $proc = Start-Process -FilePath $Executable -ArgumentList @($name, "$claimedPid") -PassThru
        $connect.GetAwaiter().GetResult()
        if (!$wrongPid) {
            if ($proc.WaitForExit(750)) { throw 'Same-owner broker rejected the authenticated offline pipe before EOF.' }
            $pipe.Dispose()
        }
        if (!$proc.WaitForExit(5000) -or $proc.ExitCode -ne 1) {
            throw 'Installed broker did not stop on a wrong caller PID or authenticated pre-start EOF.'
        }
    } finally {
        $pipe.Dispose()
        $cancel.Dispose()
        if ($null -ne $proc) {
            if (!$proc.HasExited) { $proc.Kill(); $null = $proc.WaitForExit(3000) }
            $proc.Dispose()
        }
    }
}

$setup = Join-Path $OutputPath 'NoraRuntimeCiSetup.exe'
$argsSetup = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
try {
    if ((Invoke-CheckedProcess $setup $argsSetup) -ne 0) { throw 'Fresh runtime install failed.' }
    if ((Invoke-CheckedProcess (Join-Path $runtime 'NoraProxy.TunnelBroker.exe') @('--check-installed-runtime')) -ne 0) {
        throw 'Installed runtime did not pass the actual broker ownership and digest checks.'
    }
    $installed = Join-Path $runtime 'NoraProxy.TunnelBroker.exe'
    Test-InstalledOfflinePipe $installed $true
    Test-InstalledOfflinePipe $installed $false
    Write-Host 'Installed broker rejected a mismatched caller PID and stopped on authenticated pre-start EOF.'
    if ((Invoke-CheckedProcess $setup $argsSetup) -eq 0) { throw 'Prototype permitted overwriting an existing install.' }
} finally {
    $uninstaller = Join-Path $runtime 'unins000.exe'
    if (Test-Path -LiteralPath $uninstaller) {
        if ((Invoke-CheckedProcess $uninstaller $argsSetup) -ne 0) { throw 'Runtime uninstall failed.' }
    }
}
# The Inno launcher can exit before its temporary uninstall process finishes.
# https://jrsoftware.org/inno-setup/faq
$elapsed = [Diagnostics.Stopwatch]::StartNew()
while ((Test-Path -LiteralPath $runtime) -and $elapsed.Elapsed.TotalSeconds -lt 20) {
    Start-Sleep -Milliseconds 250
}
if (Test-Path -LiteralPath $runtime) {
    $knownNames = @('NoraProxy.TunnelBroker.exe', 'nora-xray-helper.exe', 'wintun.dll', 'unins000.exe', 'unins000.dat', 'unins000.msg')
    $entries = @(Get-ChildItem -LiteralPath $runtime -Force -ErrorAction SilentlyContinue)
    $known = @($entries | Where-Object { $_.Name -in $knownNames } | ForEach-Object Name)
    $other = @($entries | Where-Object { $_.Name -notin $knownNames }).Count
    throw "Protected runtime folder left behind after 20 seconds. Known entries: [$($known -join ', ')]; other entry count: $other."
}
Write-Host 'Fresh install, actual broker readiness, repeat-install refusal and removal verified.'
