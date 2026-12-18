# Runs only on a disposable, clean Windows x64 GitHub-hosted runner.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][switch]$DisposableGitHubRunner,
    [Parameter(Mandatory)][string]$PreviousSetup,
    [Parameter(Mandatory)][string]$CandidateSetup,
    [Parameter(Mandatory)][version]$PreviousVersion,
    [Parameter(Mandatory)][version]$CandidateVersion,
    [Parameter(Mandatory)][string]$PublisherSubject
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$DisposableGitHubRunner -or !$IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or
    $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or $env:RUNNER_OS -cne 'Windows' -or
    $env:RUNNER_ARCH -cne 'X64') { throw 'A disposable Windows x64 Actions runner is required.' }
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (!$principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'The fixture requires an elevated runner.'
}
if ($CandidateVersion -le $PreviousVersion) { throw 'The candidate version must strictly increase.' }

$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) NoraProxy
$runtime = Join-Path $root TunnelRuntime
$desktop = Join-Path $root 'Desktop/NoraProxy.exe'
$broker = Join-Path $runtime 'NoraProxy.TunnelBroker.exe'
$uninstall = Join-Path $runtime 'unins000.exe'
$data = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) NoraProxy
$verifier = Join-Path $PSScriptRoot verify_windows_publisher.ps1
if ((Test-Path -LiteralPath $root) -or (Test-Path -LiteralPath $data)) {
    throw 'An existing installation or user data is outside the fixture scope.'
}
$shortcut = Join-Path ([Environment]::GetFolderPath('CommonPrograms')) 'NoraProxy.lnk'
if (Test-Path -LiteralPath $shortcut) { throw 'An existing shortcut is outside the fixture scope.' }
$previous = (Resolve-Path -LiteralPath $PreviousSetup).ProviderPath
$candidate = (Resolve-Path -LiteralPath $CandidateSetup).ProviderPath
& $verifier -ExpectedSubject $PublisherSubject -Paths @($previous, $candidate)
if ((Get-FileHash -LiteralPath $previous).Hash -eq (Get-FileHash -LiteralPath $candidate).Hash) {
    throw 'Two distinct versioned installers are required.'
}

function Invoke-Setup([string]$Path) {
    $process = Start-Process -FilePath $Path -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART','/SP-') -Wait -PassThru
    return $process.ExitCode
}

function Assert-Installed([version]$Expected) {
    & $verifier -ExpectedSubject $PublisherSubject -Paths @($desktop, $broker, $uninstall)
    $file = Get-Item -LiteralPath $desktop
    $version = $file.VersionInfo
    if ([version]::new($version.FileMajorPart, $version.FileMinorPart, $version.FileBuildPart) -ne $Expected) {
        throw 'Installed executable file version did not match the expected version.'
    }
    # Bound rollback/downgrade assertions to the files owned by this fixture.
    return @((Get-FileHash -LiteralPath $desktop).Hash, (Get-FileHash -LiteralPath $broker).Hash,
        (Get-FileHash -LiteralPath $uninstall).Hash) -join ':'
}

# Prove rejected preflight leaves a foreign tree unchanged before any legitimate install.
$foreign = Join-Path $root "foreign-$([Guid]::NewGuid().ToString('N')).txt"
New-Item -Path $root -ItemType Directory | Out-Null
try {
    Set-Content -LiteralPath $foreign -Value 'unowned fixture marker' -Encoding ascii
    $before = (Get-FileHash -LiteralPath $foreign).Hash
    if ((Invoke-Setup $candidate) -eq 0) { throw 'Candidate reported success over an unowned Program Files tree.' }
    if ((Get-FileHash -LiteralPath $foreign).Hash -ne $before -or @(Get-ChildItem -LiteralPath $root -Force).Count -ne 1) {
        throw 'Rejected preflight modified foreign installation state.'
    }
}
finally {
    if (Test-Path -LiteralPath $foreign -PathType Leaf) { Remove-Item -LiteralPath $foreign }
    if ((Test-Path -LiteralPath $root -PathType Container) -and !(Get-ChildItem -LiteralPath $root -Force)) {
        Remove-Item -LiteralPath $root
    }
}

if ((Invoke-Setup $previous) -ne 0) { throw 'The signed prior version failed to install on a clean runner.' }
$priorHash = Assert-Installed $PreviousVersion
$profileMarker = Join-Path $data "upgrade-fixture-$([Guid]::NewGuid().ToString('N')).txt"
New-Item -ItemType Directory -Path $data -Force | Out-Null
Set-Content -LiteralPath $profileMarker -Value 'preserve per-user state' -Encoding ascii
$markerHash = (Get-FileHash -LiteralPath $profileMarker).Hash

$exit = Invoke-Setup $candidate
if ($exit -ne 0) {
    if ((Assert-Installed $PreviousVersion) -ne $priorHash -or (Get-FileHash -LiteralPath $profileMarker).Hash -ne $markerHash) {
        throw 'Failed upgrade damaged the prior owned install or user data.'
    }
    throw ('Upgrade was rejected (exit {0}); prior signed installation and user data remained intact.' -f $exit)
}
$upgradedHash = Assert-Installed $CandidateVersion
if ($upgradedHash -eq $priorHash -or (Get-FileHash -LiteralPath $profileMarker).Hash -ne $markerHash) {
    throw 'Upgrade did not replace the prior version cleanly or preserve user data.'
}
if ((Invoke-Setup $previous) -eq 0) { throw 'The prior setup accepted a downgrade over the candidate.' }
if ((Assert-Installed $CandidateVersion) -ne $upgradedHash -or (Get-FileHash -LiteralPath $profileMarker).Hash -ne $markerHash) {
    throw 'Rejected downgrade damaged the installed version or user data.'
}

# Run only the publisher-verified installed uninstaller and never recursively delete a tree.
if ((Invoke-Setup $uninstall) -ne 0) { throw 'Candidate uninstall failed.' }
if ((Test-Path -LiteralPath $desktop) -or (Test-Path -LiteralPath $broker) -or
    (Test-Path -LiteralPath $uninstall) -or (Test-Path -LiteralPath $shortcut)) {
    throw 'Owned application files or shortcut survived uninstall.'
}
if ((Get-FileHash -LiteralPath $profileMarker).Hash -ne $markerHash) {
    throw 'Uninstall unexpectedly modified per-user state.'
}
Remove-Item -LiteralPath $profileMarker
Write-Host 'Verified trusted-publisher in-place upgrade, foreign-install refusal, downgrade refusal, and owned uninstall.'
