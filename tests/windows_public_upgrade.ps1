param(
  [Parameter(Mandatory)][string]$Candidate,
  [Parameter(Mandatory)][string]$DesktopPayload,
  [ValidateSet('0.2.4', '0.2.5', '0.2.6')][string]$BaselineVersion = '0.2.4',
  [ValidateSet('0.2.5', '0.2.6', '0.2.7')][string]$CandidateVersion = '0.2.5'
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
if (($BaselineVersion -ceq '0.2.4' -and $CandidateVersion -cne '0.2.5') -or
    ($BaselineVersion -ceq '0.2.5' -and $CandidateVersion -cne '0.2.6') -or
    ($BaselineVersion -ceq '0.2.6' -and $CandidateVersion -cne '0.2.7')) {
    throw 'Only the reviewed consecutive Preview migration lanes are allowed.'
}
$pin = switch ($BaselineVersion) {
    '0.2.4' { @{ sha256 = 'c220b8b50e769c2812bdca768154452ab57d25f8a8dcbd6b02de821733770f4e' } }
    '0.2.5' { @{ sha256 = 'ef992384c164088185a178dba6ec27e1599ebed4a9d5de6c1fd89655b49d1000'; size = 62640024 } }
    '0.2.6' { @{ sha256 = '021d99525ddcc3092f0a2d0c2ef80f994bae9400207470fb2dc735381f5d7b57'; size = 68809978 } }
}
$name = "NoraProxy-Setup-$BaselineVersion-win-x64.exe"
$previous = Join-Path $env:RUNNER_TEMP $name
$from = "https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v$BaselineVersion/$name"
Invoke-WebRequest -Uri $from -OutFile $previous
if ((Get-FileHash -LiteralPath $previous -Algorithm SHA256).Hash -ine $pin.sha256 -or
    ($pin.ContainsKey('size') -and (Get-Item -LiteralPath $previous).Length -ne $pin.size)) {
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
if ((Get-Item -LiteralPath $app).VersionInfo.FileVersion -notmatch ('^' + [regex]::Escape($BaselineVersion) + '(?:\.0)?$') -or
    (Get-ItemProperty -LiteralPath $registration).DisplayVersion -cne $BaselineVersion) {
    throw 'The exact public per-user installation is missing.'
}
Invoke-StateFixture 'seed'
Invoke-StateFixture 'verify'
$vaultHash = (Get-FileHash -LiteralPath $vault).Hash
$themeHash = (Get-FileHash -LiteralPath $theme).Hash

# No uninstall, manual cleanup or deletion between old and new installers.
Invoke-VerifiedTestSetup $Candidate
if ((Get-Item -LiteralPath $app).VersionInfo.FileVersion -notmatch ('^' + [regex]::Escape($CandidateVersion) + '(?:\.0)?$') -or
    (Get-ItemProperty -LiteralPath $registration).DisplayVersion -cne $CandidateVersion -or
    (Get-FileHash -LiteralPath $app).Hash -cne (Get-FileHash -LiteralPath $DesktopPayload).Hash) {
    throw 'The candidate did not replace the per-user app using the same installed identity.'
}
if ((Get-FileHash -LiteralPath $vault).Hash -cne $vaultHash -or
    (Get-FileHash -LiteralPath $theme).Hash -cne $themeHash -or
    (Test-Path -LiteralPath $runtime)) {
    throw 'The upgrade changed user files or installed a protected runtime.'
}
Invoke-StateFixture 'verify'
"Exact public per-user Preview $BaselineVersion → unpublished $CandidateVersion CI fixture: in-place registration, encrypted profile/subscription and appearance verified. No Stable or combined upgrade was tested." |
    Out-File -LiteralPath $env:GITHUB_STEP_SUMMARY -Append -Encoding utf8
