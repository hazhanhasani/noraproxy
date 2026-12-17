param(
    [Parameter(Mandatory)][string] $VerifiedRuntime,
    [Parameter(Mandatory)][string] $Broker,
    [Parameter(Mandatory)][string] $OutputPath,
    [Parameter(Mandatory)][string] $CoreSource
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or ![Environment]::Is64BitProcess) {
    throw 'Installation tests require a disposable hosted x64 runner.'
}
$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy'
if (Test-Path -LiteralPath $root) { throw 'An existing Nora installation is outside the test scope.' }
$notices = Join-Path $VerifiedRuntime 'notices'
New-Item -ItemType Directory -Path $OutputPath, $notices -ErrorAction Stop | Out-Null
$zip = Join-Path $env:RUNNER_TEMP 'wintun-notices.zip'
Invoke-WebRequest 'https://www.wintun.net/builds/wintun-0.14.1.zip' -OutFile $zip
if ((Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant() -cne '07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51') {
    throw 'Unexpected Wintun archive'
}
$dist = Join-Path $env:RUNNER_TEMP 'wintun-license-source'
Expand-Archive $zip $dist
$dll = Join-Path $VerifiedRuntime 'wintun.dll'
if ((Get-FileHash $dll).Hash -cne (Get-FileHash (Join-Path $dist 'wintun/bin/amd64/wintun.dll')).Hash) {
    throw 'Driver must be identical to the official signed Wintun release'
}
Copy-Item (Join-Path $dist 'wintun/LICENSE.txt') (Join-Path $notices 'Wintun.txt')
Copy-Item (Join-Path $CoreSource 'LICENSE') (Join-Path $notices 'Xray-Core.txt')
Copy-Item 'LICENSE' (Join-Path $notices 'NoraProxy.txt')
@(
    "NoraProxy desktop and helper sources https://github.com/hazhanhasani/noraproxy/tree/$env:GITHUB_SHA/desktop/windows",
    'Xray-core source https://github.com/XTLS/Xray-core/tree/676eaf66f8f05d4d558ee7a74b4736623d3feeb9',
    'Wintun official unmodified AMD64 release https://www.wintun.net/builds/wintun-0.14.1.zip',
    'Review build only. This package has no verified public publisher signature.'
) | Set-Content (Join-Path $notices 'Sources.txt') -Encoding utf8
go version -m (Join-Path $VerifiedRuntime 'nora-xray-helper.exe') | Set-Content (Join-Path $notices 'Modules.txt')
$iscc = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 6\ISCC.exe'
if (!(Test-Path -LiteralPath $iscc)) { choco install innosetup --yes --no-progress }
& $iscc "/DRuntimeSource=$VerifiedRuntime" "/DBrokerSource=$Broker" "/DOutputPath=$OutputPath" 'desktop/windows/installer/NoraTunnelRuntime.iss'
$setup = Join-Path $OutputPath 'NoraProxy-TunnelRuntime-Review-win-x64.exe'
# Build a distinct, newer candidate for the refusal rehearsal. Its notice bytes
# differ deliberately; never upload the candidate or use it for the first install.
$upgradeInput = Join-Path $env:RUNNER_TEMP 'nora-review-upgrade-input'
$upgradeOutput = Join-Path $env:RUNNER_TEMP 'nora-review-upgrade-output'
Copy-Item -LiteralPath $VerifiedRuntime -Destination $upgradeInput -Recurse
Add-Content -LiteralPath (Join-Path $upgradeInput 'notices/Sources.txt') -Value 'Synthetic review-only newer package.'
& $iscc "/DRuntimeSource=$upgradeInput" "/DBrokerSource=$Broker" "/DOutputPath=$upgradeOutput" '/DReviewVersion=0.2.3' 'desktop/windows/installer/NoraTunnelRuntime.iss'
$upgradeSetup = Join-Path $upgradeOutput 'NoraProxy-TunnelRuntime-Review-win-x64.exe'
if ((Get-FileHash -LiteralPath $setup).Hash -ceq (Get-FileHash -LiteralPath $upgradeSetup).Hash) {
    throw 'The candidate installer must differ from the installed review package.'
}
$runtime = Join-Path $root 'TunnelRuntime'
$options = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
try {
    $installed = Start-Process -FilePath $setup -ArgumentList $options -PassThru -Wait
    if ($installed.ExitCode -ne 0) { throw 'Review installer failed.' }
    $binary = Join-Path $runtime 'NoraProxy.TunnelBroker.exe'
    $checked = Start-Process -FilePath $binary -ArgumentList '--check-installed-runtime' -PassThru -Wait
    if ($checked.ExitCode -ne 0) { throw "Broker rejected installed runtime ($($checked.ExitCode))." }
    # Rehearse a newer install over the known working runtime. This package
    # intentionally does not support in-place upgrades; it must fail closed.
    $ownedNames = @('NoraProxy.TunnelBroker.exe', 'nora-xray-helper.exe', 'wintun.dll', 'notices/Sources.txt')
    $before = @{}
    foreach ($name in $ownedNames) {
        $item = Join-Path $runtime $name
        $before[$name] = @((Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash, (Get-Acl -LiteralPath $item).Sddl)
    }
    $retry = Start-Process -FilePath $upgradeSetup -ArgumentList $options -PassThru
    try {
        if (!$retry.WaitForExit(30000)) {
            $retry.Kill($true)
            throw 'Review installer did not promptly refuse the newer package.'
        }
        if ($retry.ExitCode -eq 0) { throw 'Review installer accepted an unsupported in-place install.' }
    } finally { $retry.Dispose() }
    foreach ($name in $ownedNames) {
        $item = Join-Path $runtime $name
        if ((Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash -cne $before[$name][0] -or
            (Get-Acl -LiteralPath $item).Sddl -cne $before[$name][1]) {
            throw 'A rejected upgrade changed protected runtime content or permissions.'
        }
    }
    $checked = Start-Process -FilePath $binary -ArgumentList '--check-installed-runtime' -PassThru -Wait
    if ($checked.ExitCode -ne 0) { throw 'The previously installed runtime was invalidated by a rejected upgrade.' }
    Write-Host 'Newer review package refused without changing the protected files or permissions.'
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -- --xray-owner-smoke $runtime
    if ($LASTEXITCODE -ne 0) { throw 'Installed tunnel exercise failed.' }
} finally {
    $uninstaller = Join-Path $runtime 'unins000.exe'
    if (Test-Path -LiteralPath $uninstaller) {
        $removed = Start-Process -FilePath $uninstaller -ArgumentList $options -PassThru -Wait
        if ($removed.ExitCode -ne 0) { throw 'Review runtime removal failed.' }
    }
}
for ($i=0; $i -lt 100 -and (Test-Path -LiteralPath $runtime); $i++) { Start-Sleep -Milliseconds 250 }
if (Test-Path -LiteralPath $runtime) { throw 'Review runtime failed to remove its owned files.' }
$hash = (Get-FileHash $setup -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $(Split-Path -Leaf $setup)" | Set-Content "$setup.sha256" -Encoding ascii
Write-Host 'Review package installed, verified, started with isolated test routes and removed.'
