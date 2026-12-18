param(
    [Parameter(Mandatory)][string] $VerifiedRuntime,
    [Parameter(Mandatory)][string] $Broker,
    [Parameter(Mandatory)][string] $OutputPath,
    [Parameter(Mandatory)][string] $CoreSource,
    [switch] $CombinedDesktop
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
$desktopArgs = @()
$setupName = 'NoraProxy-TunnelRuntime-Review-win-x64.exe'
$desktop = Join-Path $root 'Desktop'
$shortcut = Join-Path ([Environment]::GetFolderPath('CommonPrograms')) 'NoraProxy with Xray (Review).lnk'
if ($CombinedDesktop) {
    if (Test-Path -LiteralPath $shortcut) { throw 'Existing review shortcut is outside this test scope.' }
    $desktopSource = Join-Path $env:RUNNER_TEMP 'nora-xray-combined-desktop'
    if (Test-Path -LiteralPath $desktopSource) { throw 'Desktop staging must be fresh.' }
    dotnet publish desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o $desktopSource
    $desktopHash = (Get-FileHash -LiteralPath (Join-Path $desktopSource 'NoraProxy.exe') -Algorithm SHA256).Hash
    $openVpnSource = Join-Path $env:RUNNER_TEMP 'nora-combined-openvpn'
    & 'desktop/windows/installer/stage_openvpn_runtime.ps1' `
        -WorkDirectory (Join-Path $env:RUNNER_TEMP 'nora-combined-openvpn-work') -Destination $openVpnSource
    $desktopArgs = @("/DDesktopSource=$desktopSource", "/DOpenVpnSource=$openVpnSource")
    $setupName = 'NoraProxy-Xray-Combined-Review-win-x64.exe'
}
& $iscc @desktopArgs "/DRuntimeSource=$VerifiedRuntime" "/DBrokerSource=$Broker" "/DOutputPath=$OutputPath" 'desktop/windows/installer/NoraTunnelRuntime.iss'
$setup = Join-Path $OutputPath $setupName
$runtime = Join-Path $root 'TunnelRuntime'
$options = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
try {
    $installed = Start-Process -FilePath $setup -ArgumentList $options -PassThru -Wait
    if ($installed.ExitCode -ne 0) { throw 'Review installer failed.' }
    if ($CombinedDesktop) {
        $desktopExe = Join-Path $desktop 'NoraProxy.exe'
        if ((Get-FileHash -LiteralPath $desktopExe -Algorithm SHA256).Hash -cne $desktopHash) { throw 'Installed desktop differs from tested publish output.' }
        if (!(Test-Path -LiteralPath $shortcut)) { throw 'Review Start menu shortcut missing.' }
        $target = (New-Object -ComObject WScript.Shell).CreateShortcut($shortcut).TargetPath
        if ($target -ine $desktopExe) { throw 'Review Start menu shortcut targets the wrong executable.' }
        $openVpnInstalled = Join-Path $runtime 'OpenVPN'
        $expected = @(Get-ChildItem (Join-Path $openVpnSource 'bin') -File | Sort-Object Name)
        $actual = @(Get-ChildItem (Join-Path $openVpnInstalled 'bin') -File | Sort-Object Name)
        if ($actual.Count -ne $expected.Count) { throw 'Installed OpenVPN runtime file count differs from staged files.' }
        foreach ($file in $expected) {
            $installedFile = Join-Path (Join-Path $openVpnInstalled 'bin') $file.Name
            if ((Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -cne
                (Get-FileHash -LiteralPath $installedFile -Algorithm SHA256).Hash) { throw 'Installed OpenVPN runtime digest mismatch.' }
        }
        $openVpn = Join-Path $openVpnInstalled 'bin/openvpn.exe'
        if ((Get-AuthenticodeSignature -LiteralPath $openVpn).Status -ne 'Valid') { throw 'Installed OpenVPN signature did not verify.' }
        if (!(Test-Path -LiteralPath (Join-Path $openVpnInstalled 'notices/Sources.txt'))) { throw 'OpenVPN source notices not installed.' }
        dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -- --openvpn-owned-loopback
        if ($LASTEXITCODE -ne 0) { throw 'Installed OpenVPN local TLS verification failed.' }
    }
    $binary = Join-Path $runtime 'NoraProxy.TunnelBroker.exe'
    $checked = Start-Process -FilePath $binary -ArgumentList '--check-installed-runtime' -PassThru -Wait
    if ($checked.ExitCode -ne 0) { throw "Broker rejected installed runtime ($($checked.ExitCode))." }
    # This review package refuses an in-place replacement. Verify the actual installer
    # fails closed without changing the existing payload before exercising the tunnel.
    $ownedNames = @('NoraProxy.TunnelBroker.exe', 'nora-xray-helper.exe', 'wintun.dll')
    $before = @{}
    if ($CombinedDesktop) {
        $ownedNames += @(Get-ChildItem (Join-Path $runtime 'OpenVPN/bin') -File | ForEach-Object { Join-Path 'OpenVPN/bin' $_.Name })
    }
    foreach ($name in $ownedNames) {
        $before[$name] = (Get-FileHash -LiteralPath (Join-Path $runtime $name) -Algorithm SHA256).Hash
    }
    $retry = Start-Process -FilePath $setup -ArgumentList $options -PassThru
    try {
        if (!$retry.WaitForExit(30000)) {
            $retry.Kill($true)
            throw 'Review installer did not promptly refuse a repeat installation.'
        }
        if ($retry.ExitCode -eq 0) { throw 'Review installer accepted an unsupported in-place install.' }
    } finally { $retry.Dispose() }
    foreach ($name in $ownedNames) {
        if ((Get-FileHash -LiteralPath (Join-Path $runtime $name) -Algorithm SHA256).Hash -cne $before[$name]) {
            throw 'A rejected repeat installation changed the protected runtime.'
        }
    }
    $checked = Start-Process -FilePath $binary -ArgumentList '--check-installed-runtime' -PassThru -Wait
    if ($checked.ExitCode -ne 0) { throw 'The previously installed runtime was invalidated by a rejected repeat install.' }
    Write-Host 'Repeat installation declined without changing the protected runtime.'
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
if ($CombinedDesktop -and ((Test-Path -LiteralPath $desktop) -or (Test-Path -LiteralPath $shortcut))) { throw 'Review setup failed to remove its desktop files and shortcut.' }
if (Test-Path -LiteralPath $runtime) { throw 'Review runtime failed to remove its owned files.' }
$hash = (Get-FileHash $setup -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $(Split-Path -Leaf $setup)" | Set-Content "$setup.sha256" -Encoding ascii
Write-Host 'Review package installed, verified, started with isolated test routes and removed.'
