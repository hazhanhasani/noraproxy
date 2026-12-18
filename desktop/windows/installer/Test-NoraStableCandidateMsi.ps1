[CmdletBinding()]
param([Parameter(Mandatory)][switch]$DisposableGitHubRunner)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$DisposableGitHubRunner -or !$IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or
    $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or $env:RUNNER_OS -cne 'Windows' -or
    $env:RUNNER_ARCH -cne 'X64') { throw 'A disposable Windows x64 Actions runner is required.' }
$principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if (!$principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'An elevated runner is required.' }

Add-Type -TypeDefinition @'
using System.Runtime.InteropServices;
public static class NoraFixtureMsi {
  [DllImport("msi.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
  public static extern int MsiQueryProductStateW(string product);
}
'@
$old = '{3E2EDDDE-C483-4A6D-9C1C-84B6BC277B69}'
$new = '{DC741F70-9F02-415D-BD6F-C90F9D1D3C77}'
$broken = '{2F6B86F4-33E7-4557-8714-482037756E9F}'
$base = Join-Path $env:RUNNER_TEMP "nora-msi-fixture-$([Guid]::NewGuid().ToString('N'))"
$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy-Leased-CI-MSI-Fixture'
$prod = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy'
$preview = Join-Path $env:LOCALAPPDATA 'Programs/NoraProxy'
$wixSource = Join-Path $PSScriptRoot 'NoraStableCandidateFixture.wxs'
$manifestBuilder = Join-Path $PSScriptRoot 'New-NoraWindowsStablePayloadManifest.ps1'
$engine = Join-Path ([Environment]::GetFolderPath('System')) 'msiexec.exe'
$files = @('Desktop/NoraProxy.exe','TunnelRuntime/NoraProxy.TunnelBroker.exe')
foreach ($path in @($root, $prod, $preview)) {
    if (Test-Path -LiteralPath $path) { throw 'The disposable runner is not at a clean Nora baseline.' }
}
foreach ($id in @($old,$new,$broken)) {
    if ([NoraFixtureMsi]::MsiQueryProductStateW($id) -ne -1) { throw 'Unexpected fixture product registration.' }
}
New-Item -ItemType Directory -Path $base | Out-Null

function Assert-Registered([string]$Code, [int]$Expected) {
    if ([NoraFixtureMsi]::MsiQueryProductStateW($Code) -ne $Expected) { throw 'Unexpected runtime MSI product state.' }
}
function Invoke-FixtureMsi([string]$Verb, [string]$Target, [string]$Name, [switch]$OptIn) {
    $logFile = Join-Path $base "$Name.log"
    $arguments = @($Verb, ('"{0}"' -f $Target), '/qn', '/norestart', '/L*V', ('"{0}"' -f $logFile))
    if ($OptIn) { $arguments += 'NORAFIXTURECI=1' }
    $process = Start-Process -FilePath $engine -ArgumentList $arguments -Wait -PassThru
    Write-Host ("Fixture {0}: Windows Installer exit {1}." -f $Name, $process.ExitCode)
    return $process.ExitCode
}
function Assert-Exit([int]$Actual, [int]$Expected, [string]$Step) {
    if ($Actual -ne $Expected) {
        $logFile = Join-Path $base "$Step.log"
        if (Test-Path -LiteralPath $logFile) {
            foreach ($tag in @('RemoveExistingProducts', 'FixtureAbortUpgrade', 'Installed', 'Return value 3')) {
                Write-Host ("Fixture log phase {0} seen: {1}" -f $tag, [bool](Select-String -LiteralPath $logFile -SimpleMatch $tag -Quiet))
            }
        }
        throw "Unexpected Windows Installer exit in $Step."
    }
}
function New-FixtureMsi([string]$Version, [string]$Code, [string]$Name, [bool]$ForceFailure) {
    $stage = Join-Path $base "stage-$Name"
    foreach ($rel in $files) {
        $path = Join-Path $stage $rel
        [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path)) | Out-Null
        [IO.File]::WriteAllText($path, "NoraProxy synthetic fixture $Name $rel", [Text.UTF8Encoding]::new($false))
    }
    $manifest = (& $manifestBuilder -StageRoot $stage -ProductVersion $Version -ExpectedFiles $files) | ConvertFrom-Json
    if ($manifest.UpgradeCode -cne 'EB39AB03-CA2E-4408-8C09-21B4F3CECF22' -or
        $manifest.ProductVersion -cne $Version -or $manifest.Files.Count -ne 2) { throw 'Unexpected stable payload contract.' }
    $msi = Join-Path $base "NoraProxy-CI-ONLY-$Name.msi"
    $rollback = [int]$ForceFailure
    & $wix build -arch x64 -d "FixtureVersion=$Version" -d "FixtureProductCode=$Code" -d "FixturePayload=$stage" -d "FixtureForceRollback=$rollback" -o $msi $wixSource | Out-Host
    if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $msi -PathType Leaf)) { throw 'WiX fixture build failed.' }
    return [pscustomobject]@{ Package = $msi; Manifest = $manifest }
}
function Assert-InstalledPayload($Manifest) {
    foreach ($item in $Manifest.Files) {
        $path = Join-Path $root $item.Path
        $file = Get-Item -LiteralPath $path
        if ($file.Length -ne $item.Bytes -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ine $item.Sha256) {
            throw 'An installed fixture file differs from the canonical payload.'
        }
    }
}

try {
    $toolsDir = Join-Path $base 'tools'
    dotnet tool install wix --version 5.0.2 --tool-path $toolsDir | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Cannot install pinned WiX 5.0.2.' }
    $wix = Join-Path $toolsDir 'wix.exe'
    $first = New-FixtureMsi '1.0.0' $old 'old' $false
    $second = New-FixtureMsi '1.1.0' $new 'new' $false
    $rollbackCandidate = New-FixtureMsi '1.2.0' $broken 'rollback' $true

    Assert-Exit (Invoke-FixtureMsi '/i' $first.Package 'opt-in-refusal') 1603 'opt-in-refusal'
    Assert-Registered $old -1
    if (Test-Path -LiteralPath $root) { throw 'Opt-in refusal left installed files.' }
    Assert-Exit (Invoke-FixtureMsi '/i' $first.Package 'install' -OptIn) 0 'install'
    Assert-Registered $old 5
    Assert-InstalledPayload $first.Manifest

    Assert-Exit (Invoke-FixtureMsi '/i' $second.Package 'upgrade' -OptIn) 0 'upgrade'
    Assert-Registered $old -1
    Assert-Registered $new 5
    Assert-InstalledPayload $second.Manifest

    Assert-Exit (Invoke-FixtureMsi '/i' $first.Package 'downgrade-refusal' -OptIn) 1603 'downgrade-refusal'
    Assert-Registered $old -1
    Assert-Registered $new 5
    Assert-InstalledPayload $second.Manifest

    Assert-Exit (Invoke-FixtureMsi '/i' $rollbackCandidate.Package 'rollback' -OptIn) 1603 'rollback'
    $rollbackLog = Join-Path $base 'rollback.log'
    if (!(Select-String -LiteralPath $rollbackLog -SimpleMatch 'NORA-CI-EXPECTED-ROLLBACK-MARKER' -Quiet)) {
        throw 'Rollback fixture failed for a different reason.'
    }
    Assert-Registered $broken -1
    Assert-Registered $new 5
    Assert-InstalledPayload $second.Manifest

    Assert-Exit (Invoke-FixtureMsi '/x' $new 'uninstall') 0 'uninstall'
    Assert-Registered $new -1
    foreach ($path in @($root, $prod, $preview)) {
        if (Test-Path -LiteralPath $path) { throw 'Fixture cleanup or product separation was not preserved.' }
    }
    Write-Host 'PASS: MSI opt-in, clean install, major upgrade, downgrade refusal, forced rollback and uninstall.'
}
finally {
    foreach ($code in @($broken,$new,$old)) {
        if ([NoraFixtureMsi]::MsiQueryProductStateW($code) -eq 5) {
            Assert-Exit (Invoke-FixtureMsi '/x' $code 'cleanup') 0 'cleanup'
        }
    }
}
