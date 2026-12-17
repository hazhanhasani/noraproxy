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
$coreRevision = '676eaf66f8f05d4d558ee7a74b4736623d3feeb9'
if ((git -C $CoreSource rev-parse HEAD) -cne $coreRevision -or
    $env:GITHUB_SHA -cnotmatch '^[0-9a-f]{40}$') { throw 'Unexpected exact source revision for review package.' }
$licenseInputs = [ordered]@{
    'Wintun.txt' = Join-Path $dist 'wintun/LICENSE.txt'
    'Xray-Core.txt' = Join-Path $CoreSource 'LICENSE'
    'NoraProxy.txt' = 'LICENSE'
}
$expectedNotices = @{}
foreach ($name in $licenseInputs.Keys) {
    $source = $licenseInputs[$name]
    if (!(Test-Path -LiteralPath $source -PathType Leaf) -or (Get-Item -LiteralPath $source).Length -lt 100) {
        throw 'Missing or empty pinned license input.'
    }
    $expectedNotices[$name] = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash
    Copy-Item -LiteralPath $source -Destination (Join-Path $notices $name)
}
$inputs = @(Get-ChildItem -LiteralPath 'desktop/windows/xray-helper' -Filter '*.go' -File | Sort-Object Name)
if ($inputs.Count -eq 0) { throw 'Missing Nora helper source overlay.' }
$wrapperEvidence = foreach ($wrapper in $inputs) {
    $copy = Join-Path $CoreSource ('norahelper/' + $wrapper.Name)
    $hash = (Get-FileHash -LiteralPath $wrapper.FullName -Algorithm SHA256).Hash
    if ((Get-FileHash -LiteralPath $copy -Algorithm SHA256).Hash -cne $hash) { throw 'Nora wrapper source staging mismatch.' }
    "Nora helper overlay input SHA-256: $hash  $($wrapper.Name)"
}
$headerDigest = (Get-FileHash -LiteralPath (Join-Path $dist 'wintun/include/wintun.h') -Algorithm SHA256).Hash
$driverDigest = (Get-FileHash -LiteralPath $dll -Algorithm SHA256).Hash
@(
    "NoraProxy desktop and helper sources https://github.com/hazhanhasani/noraproxy/tree/$env:GITHUB_SHA/desktop/windows",
    "Xray-core source https://github.com/XTLS/Xray-core/tree/$coreRevision",
    'Wintun official unmodified AMD64 release https://www.wintun.net/builds/wintun-0.14.1.zip',
    'Wintun upstream archive SHA-256: 07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51',
    "Wintun AMD64 DLL SHA-256: $driverDigest",
    "Wintun permitted API reference header SHA-256: $headerDigest",
    'Modules.txt is the Go helper executable build inventory, not a dependency license bundle.',
    'The .NET broker has a separate runtime and dependency notice audit.',
    'Review build only. This package has no verified public publisher signature or distribution clearance.'
) + $wrapperEvidence | Set-Content (Join-Path $notices 'Sources.txt') -Encoding utf8
$builtModules = @(go version -m (Join-Path $VerifiedRuntime 'nora-xray-helper.exe'))
if (@($builtModules | Where-Object { $_ -match '^\s*path\s+github.com/xtls/xray-core/norahelper\s*$' }).Count -ne 1 -or
    @($builtModules | Where-Object { $_ -match '^\s*dep\s+\S+\s+\S+' }).Count -eq 0) {
    throw 'The verified Go helper is missing its expected wrapper identity or linked module inventory.'
}
$recordedRevisions = @($builtModules | Where-Object { $_ -match '\bvcs\.revision=' })
if ($recordedRevisions.Count -gt 1 -or ($recordedRevisions.Count -eq 1 -and $recordedRevisions[0] -notmatch "vcs\.revision=$coreRevision\s*$")) {
    throw 'The Go helper embeds an unexpected upstream revision.'
}
$builtModules | Set-Content (Join-Path $notices 'Modules.txt') -Encoding utf8
foreach ($name in @('Sources.txt', 'Modules.txt')) {
    $expectedNotices[$name] = (Get-FileHash -LiteralPath (Join-Path $notices $name) -Algorithm SHA256).Hash
}
function Assert-ReviewNotices([string]$path) {
    $files = @(Get-ChildItem -LiteralPath $path -Force)
    if ($files.Count -ne $expectedNotices.Count) { throw 'Unexpected review notice count.' }
    foreach ($item in $files) {
        if ($item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
            $item.Name -cnotin @($expectedNotices.Keys) -or
            (Get-FileHash -LiteralPath $item.FullName -Algorithm SHA256).Hash -cne $expectedNotices[$item.Name]) {
            throw 'A required notice was changed, omitted, or unexpectedly added.'
        }
    }
}
Assert-ReviewNotices $notices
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
    Assert-ReviewNotices (Join-Path $runtime 'notices')
    Write-Host 'Pinned Xray, Nora and Wintun notice bytes and Go source/module provenance verified at installed path.'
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
