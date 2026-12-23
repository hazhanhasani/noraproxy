[CmdletBinding()]
param(
    [ValidateSet('0.2.4', '0.2.5', '0.2.6')][string]$BaselineVersion = '0.2.4',
    [ValidateSet('0.2.5', '0.2.6', '0.2.7')][string]$CandidateVersion = '0.2.5',
    [switch]$StageQa
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$newLane = $BaselineVersion -ceq '0.2.5' -and $CandidateVersion -ceq '0.2.6'
$nextLane = $BaselineVersion -ceq '0.2.6' -and $CandidateVersion -ceq '0.2.7'
$oldLane = $BaselineVersion -ceq '0.2.4' -and $CandidateVersion -ceq '0.2.5'
$themePr = $env:GITHUB_EVENT_NAME -ceq 'pull_request' -and
    $env:GITHUB_HEAD_REF -ceq 'integration/nora-dynamic-themes-windows-026' -and
    $env:GITHUB_BASE_REF -cin @('main', 'integration/nora-dynamic-themes-035')
if ($themePr) {
    $event = Get-Content -LiteralPath $env:GITHUB_EVENT_PATH -Raw | ConvertFrom-Json
    $themePr = $event.pull_request.head.repo.full_name -ceq 'hazhanhasani/noraproxy'
}
$mainDispatch = $env:GITHUB_EVENT_NAME -ceq 'workflow_dispatch' -and $env:GITHUB_REF -ceq 'refs/heads/main'
if (-not ($nextLane -or $newLane -or $oldLane) -or ($StageQa -and -not ($newLane -and $themePr)) -or
    ($nextLane -and -not $mainDispatch)) {
    throw 'Only the reviewed consecutive Preview migration lanes are allowed.'
}
if (-not $IsWindows -or $env:GITHUB_REPOSITORY -cne 'hazhanhasani/noraproxy' -or
    $env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or
    $env:RUNNER_ARCH -cne 'X64' -or
    -not (($newLane -and $themePr) -or $mainDispatch -or
          ($env:GITHUB_EVENT_NAME -cin @('workflow_dispatch', 'push') -and $env:GITHUB_REF -ceq 'refs/heads/integration/windows-upgrade-prereqs'))) {
    throw 'Only run this fixture from the restricted canonical disposable Windows workflow.'
}
function Assert-Exit([string] $operation) {
    if ($LASTEXITCODE -ne 0) { throw "$operation failed: $LASTEXITCODE" }
}
$work = Join-Path $env:RUNNER_TEMP 'combined-upgrade-proof'
$null = New-Item -ItemType Directory -Path $work
$source = Join-Path $env:GITHUB_WORKSPACE 'desktop/windows/installer/combined-upgrade'
$vswhere = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Microsoft Visual Studio/Installer/vswhere.exe'
$vc = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -find 'VC\Auxiliary\Build\vcvars64.bat'
if (@($vc).Count -ne 1 -or -not (Test-Path -LiteralPath $vc -PathType Leaf)) { throw 'MSVC x64 toolchain unavailable.' }
$possible = @(
    (Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 6/ISCC.exe'),
    (Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 7/ISCC.exe')
)
$iscc = $possible | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
if (-not $iscc) {
    choco install innosetup --yes --no-progress
    Assert-Exit 'Inno Setup tool installation'
    $iscc = $possible | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
}
if (-not $iscc) { throw 'Inno Setup compiler unavailable.' }

$runtime = (Resolve-Path 'out/combined-proof-runtime').Path
$runtimeManifest = @(Get-Content -LiteralPath (Join-Path $runtime 'runtime-build.sha256'))
$seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
if ($runtimeManifest.Count -ne 2) { throw 'Invalid runtime manifest length.' }
foreach ($line in $runtimeManifest) {
    if ($line -cnotmatch '^([a-f0-9]{64})  (nora-xray-helper\.exe|wintun\.dll)$') { throw 'Invalid runtime manifest.' }
    if (-not $seen.Add($Matches[2]) -or (Get-FileHash -LiteralPath (Join-Path $runtime $Matches[2])).Hash -ine $Matches[1]) {
        throw 'Same-run runtime checksum mismatch.'
    }
}
foreach ($name in @('NoraProxy.TunnelBroker.exe','notices/Wintun.txt')) {
    if (-not (Test-Path -LiteralPath (Join-Path $runtime $name) -PathType Leaf)) { throw "Required same-run file missing: $name" }
}
$desktop = Join-Path $work 'desktop'
dotnet build desktop/windows/NoraProxy.Windows.Tests -c Release
Assert-Exit 'User-state fixture build'
dotnet publish desktop/windows/NoraProxy.Windows -c Release -r win-x64 --self-contained true "-p:Version=$CandidateVersion" '-p:PublishSingleFile=true' '-p:EnableCompressionInSingleFile=true' '-p:PublishTrimmed=false' -o $desktop
Assert-Exit 'Windows desktop fixture build'
New-Item -ItemType Directory -Path (Join-Path $work 'next') | Out-Null

# Installs exact official 0.2.4 (no launch), leaving it available for same-job
# upgrade. The fixture and its JSON remain outside artifacts on this VM.
& './tests/windows_capture_public_combined_024.ps1' -BaselineVersion $BaselineVersion
$snapshot = Join-Path $env:RUNNER_TEMP "nora-public-combined-$BaselineVersion.json"
$header = Join-Path $work 'review-ownership.generated.hpp'
python (Join-Path $source 'emit_combined_public_manifest.py') $snapshot $CandidateVersion $header --baseline $BaselineVersion --pinned-canonical
Assert-Exit 'Pinned canonical hosted manifest'
$guard = Join-Path $work 'guard.exe'
$batch = Join-Path $work 'compile.cmd'
@(
    '@echo off',
    ('call "{0}" || exit /b 1' -f $vc),
    ('cl /nologo /std:c++20 /EHsc /MT /W4 /WX /guard:cf /I"{0}" /Fo"{0}\guard.obj" /Fe"{1}" "{2}" /link /DYNAMICBASE /NXCOMPAT advapi32.lib bcrypt.lib ole32.lib shell32.lib uuid.lib' -f $work, $guard, (Join-Path $source 'guard.cpp'))
) | Set-Content -LiteralPath $batch -Encoding ascii
& $env:ComSpec /d /c $batch
Assert-Exit 'MSVC protected guard compile'
$guardHash = (Get-FileHash -LiteralPath $guard).Hash
$setupDir = Join-Path $work 'next'
$setup = Join-Path $setupDir "NoraProxy-Xray-Setup-$CandidateVersion-win-x64.exe"
$arguments = @('/Q', '/DPreviewBundle', "/DNoraCombinedVersion=$CandidateVersion", "/DNoraCombinedPreviousVersion=$BaselineVersion", "/DDesktopSource=$desktop",
    "/DRuntimeSource=$runtime", "/DBrokerSource=$runtime", "/DOutputPath=$setupDir", "/DNoraCombinedUpgradeGuard=$guard")
& $iscc @arguments "/DNoraCombinedUpgradeGuardSha256=$guardHash" 'desktop/windows/installer/NoraTunnelRuntime.iss'
Assert-Exit 'Inno protected Preview fixture compile'
$candidateBeforeTests = (Get-FileHash -LiteralPath $setup).Hash

function Invoke-State([string] $mode) {
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests -c Release --no-build -- --public-upgrade-state $mode
    Assert-Exit "User-state fixture ($mode)"
}
function Invoke-Setup([string] $log) {
    $flags = @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART','/SP-', ('/LOG="{0}"' -f $log))
    $process = Start-Process -FilePath $setup -ArgumentList $flags -PassThru
    try {
        if (-not $process.WaitForExit(300000)) { throw 'Setup timeout; discard runner.' }
        $process.ExitCode
    } finally { $process.Dispose() }
}
$pk = [Microsoft.Win32.RegistryKey]::OpenBaseKey([Microsoft.Win32.RegistryHive]::LocalMachine, [Microsoft.Win32.RegistryView]::Registry64)
$registration = 'SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}_is1'
function Read-Version {
    $key = $pk.OpenSubKey($registration)
    if ($null -eq $key) { throw 'Exact combined AppId registration missing.' }
    try { [string] $key.GetValue('DisplayVersion') } finally { $key.Dispose() }
}

$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy'
$app = Join-Path $root 'Desktop/NoraProxy.exe'
$data = Join-Path $env:LOCALAPPDATA 'NoraProxy'
$vault = Join-Path $data 'profiles.dpapi'
$theme = Join-Path $data 'appearance.txt'
function Assert-DataUnchanged {
    if ((Get-FileHash -LiteralPath $vault).Hash -cne $vaultHash -or (Get-FileHash -LiteralPath $theme).Hash -cne $themeHash) {
        throw 'User profile/subscription vault or appearance changed.'
    }
    Invoke-State 'verify'
}
$sentinel = Join-Path $root 'proof-foreign-file.txt'
try {
    if ((Read-Version) -cne $BaselineVersion -or (Get-Item -LiteralPath $app).VersionInfo.FileVersion -notmatch ('^' + [regex]::Escape($BaselineVersion) + '(?:\.0)?$')) {
        throw 'Existing public combined installation version mismatch.'
    }
    Invoke-State 'seed'
    Invoke-State 'verify'
    $vaultHash = (Get-FileHash -LiteralPath $vault).Hash
    $themeHash = (Get-FileHash -LiteralPath $theme).Hash
    $oldHash = (Get-FileHash -LiteralPath $app).Hash

    # Negative fixture: add one foreign file in the protected owned root.
    # Require the driver's specific ownership refusal, not just any setup error.
    $null = New-Item -ItemType File -Path $sentinel -Value 'unowned fixture'
    try {
        $denyLog = Join-Path $work 'refusal.log'
        $denied = Invoke-Setup $denyLog
        if ($denied -eq 0 -or -not (Select-String -LiteralPath $denyLog -SimpleMatch 'Protected public combined ownership check status: 14' -Quiet) -or
            (Read-Version) -cne $BaselineVersion -or (Get-FileHash -LiteralPath $app).Hash -cne $oldHash -or
            (Get-Content -LiteralPath $sentinel -Raw) -cne 'unowned fixture') {
            throw 'Unexpected result for foreign protected-root fixture.'
        }
        Assert-DataUnchanged
    } finally { [IO.File]::Delete($sentinel) }

    # Positive proof: same 0.2.4 installation, no legacy uninstaller, same HKLM64 key.
    $okLog = Join-Path $work 'upgrade.log'
    $status = Invoke-Setup $okLog
    if ($status -ne 0 -or -not (Select-String -LiteralPath $okLog -SimpleMatch 'Protected public combined ownership check status: 0' -Quiet) -or
        (Read-Version) -cne $CandidateVersion -or (Get-Item -LiteralPath $app).VersionInfo.FileVersion -notmatch ('^' + [regex]::Escape($CandidateVersion) + '(?:\.0)?$') -or
        (Get-FileHash -LiteralPath $app).Hash -cne (Get-FileHash -LiteralPath (Join-Path $desktop 'NoraProxy.exe')).Hash) {
        throw "Protected in-place successor installation failed (setup exit $status)."
    }
    foreach ($name in @('NoraProxy.TunnelBroker.exe','wintun.dll','nora-xray-helper.exe')) {
        if ((Get-FileHash -LiteralPath (Join-Path $runtime $name)).Hash -cne
            (Get-FileHash -LiteralPath (Join-Path $root "TunnelRuntime/$name")).Hash) { throw "Wrong installed runtime file: $name" }
    }
    Assert-DataUnchanged

    # Same-version reinstallation must refuse. It is not the compiled predecessor.
    $same = Invoke-Setup (Join-Path $work 'same-version.log')
    if ($same -eq 0 -or (Read-Version) -cne $CandidateVersion -or
        (Get-FileHash -LiteralPath $app).Hash -cne (Get-FileHash -LiteralPath (Join-Path $desktop 'NoraProxy.exe')).Hash) {
        throw 'Same version was not refused intact.'
    }
    Assert-DataUnchanged
    if ($env:NORA_UNSIGNED_PREVIEW_RELEASE_STAGE -ceq 'true' -or $StageQa) {
        if ($StageQa -and $env:NORA_UNSIGNED_PREVIEW_RELEASE_STAGE -ceq 'true') { throw 'QA cannot also stage public release.' }
        if (-not $StageQa -and ($env:GITHUB_REF -cne 'refs/heads/main' -or $env:GITHUB_EVENT_NAME -cne 'workflow_dispatch')) { throw 'Release staging is restricted to main manual dispatch.' }
        . './tests/stage_windows_unsigned_preview.ps1'
        Stage-UnsignedPreviewCandidate $setup $candidateBeforeTests (Join-Path $env:RUNNER_TEMP 'combined-preview-candidate') "NoraProxy-Xray-Setup-$CandidateVersion-win-x64.exe" $CandidateVersion
    }
    "Exact public combined $BaselineVersion → unpublished $CandidateVersion fixture: protected in-place setup, same HKLM64 AppId, verified runtime bytes, DPAPI profile/subscription round-trip and appearance preserved. Foreign-file and same-version refusal confirmed. No installer published." |
        Out-File -LiteralPath $env:GITHUB_STEP_SUMMARY -Append -Encoding utf8
} finally {
    $pk.Dispose()
    # Hosted runner teardown removes the fixture; no legacy uninstall or public artifact.
}
