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
$setup = Join-Path $OutputPath 'NoraRuntimeCiSetup.exe'
$argsSetup = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
try {
    if ((Invoke-CheckedProcess $setup $argsSetup) -ne 0) { throw 'Fresh runtime install failed.' }
    if ((Invoke-CheckedProcess (Join-Path $runtime 'NoraProxy.TunnelBroker.exe') @('--check-installed-runtime')) -ne 0) {
        throw 'Installed runtime did not pass the actual broker ownership and digest checks.'
    }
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
