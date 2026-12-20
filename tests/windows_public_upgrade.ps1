param(
  [Parameter(Mandatory)][string]$Candidate,
  [Parameter(Mandatory)][string]$DesktopPayload
)
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or !$IsWindows) {
    throw 'Only run the installer fixture on a disposable GitHub-hosted Windows runner.'
}
$root = Join-Path $env:LOCALAPPDATA 'Programs\NoraProxy'
$vault = Join-Path $env:LOCALAPPDATA 'NoraProxy\profiles.dpapi'
$theme = Join-Path $env:LOCALAPPDATA 'NoraProxy\appearance.txt'
$runtime = Join-Path $env:ProgramFiles 'NoraProxy\TunnelRuntime'
$registration = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{C1816051-D2AF-4AB6-8BCE-78EAD417DF3D}_is1'
foreach ($path in @($root, $vault, $theme, $runtime, $registration)) {
    if (Test-Path -LiteralPath $path) { throw 'The installer test requires a clean runner.' }
}
$previous = Join-Path $env:RUNNER_TEMP 'NoraProxy-Setup-0.2.4-win-x64.exe'
$from = 'https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.4/NoraProxy-Setup-0.2.4-win-x64.exe'
Invoke-WebRequest -Uri $from -OutFile $previous
if ((Get-FileHash -LiteralPath $previous -Algorithm SHA256).Hash -ine 'c220b8b50e769c2812bdca768154452ab57d25f8a8dcbd6b02de821733770f4e') {
    throw 'The exact public installer failed the pinned SHA-256 check.'
}
$Candidate = (Resolve-Path -LiteralPath $Candidate).Path
$DesktopPayload = (Resolve-Path -LiteralPath $DesktopPayload).Path
$opts = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-')
function Invoke-VerifiedTestSetup([string]$file) {
    $result = Start-Process -FilePath $file -ArgumentList $opts -Wait -PassThru
    if ($result.ExitCode -ne 0) { throw "Setup failed with exit code $($result.ExitCode)." }
}
function Invoke-StateFixture([string]$mode) {
    dotnet run --project desktop/windows/NoraProxy.Windows.Tests -c Release --no-build -- --public-upgrade-state $mode
    if ($LASTEXITCODE -ne 0) { throw "User-state fixture failed: $mode." }
}
$app = Join-Path $root 'NoraProxy.exe'
Invoke-VerifiedTestSetup $previous
if ((Get-Item -LiteralPath $app).VersionInfo.FileVersion -notlike '0.2.4*' -or
    (Get-ItemProperty -LiteralPath $registration).DisplayVersion -cne '0.2.4') {
    throw 'The exact public per-user installation is missing.'
}
Invoke-StateFixture 'seed'
Invoke-StateFixture 'verify'
$vaultHash = (Get-FileHash -LiteralPath $vault).Hash
$themeHash = (Get-FileHash -LiteralPath $theme).Hash

# No uninstall, manual cleanup or deletion between old and new installers.
Invoke-VerifiedTestSetup $Candidate
if ((Get-Item -LiteralPath $app).VersionInfo.FileVersion -notlike '0.2.5*' -or
    (Get-ItemProperty -LiteralPath $registration).DisplayVersion -cne '0.2.5' -or
    (Get-FileHash -LiteralPath $app).Hash -cne (Get-FileHash -LiteralPath $DesktopPayload).Hash) {
    throw 'The candidate did not replace the per-user app using the same installed identity.'
}
if ((Get-FileHash -LiteralPath $vault).Hash -cne $vaultHash -or
    (Get-FileHash -LiteralPath $theme).Hash -cne $themeHash -or
    (Test-Path -LiteralPath $runtime)) {
    throw 'The upgrade changed user files or installed a protected runtime.'
}
Invoke-StateFixture 'verify'
'Exact public per-user Preview 0.2.4 → unpublished 0.2.5 CI fixture: in-place registration, encrypted profile/subscription and appearance verified. No Stable or combined upgrade was tested.' |
    Out-File -LiteralPath $env:GITHUB_STEP_SUMMARY -Append -Encoding utf8
