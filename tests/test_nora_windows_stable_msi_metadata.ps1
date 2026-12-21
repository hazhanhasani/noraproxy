[CmdletBinding()]
param([Parameter(Mandatory)][string]$WixExe)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$IsWindows -or $env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'Disposable hosted Windows runner required.'
}
. (Join-Path $PSScriptRoot '../scripts/nora_windows_stable_msi_metadata.ps1')
$root = Join-Path $env:RUNNER_TEMP ('nora-stable-verifier-test-' + [guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $root
$fixtureUpgrade = '862918A8-ABE7-4F01-AF32-7AE7C8489C3C'

function Expect-Rejection([scriptblock]$Action,[string]$Reason) {
    try { & $Action }
    catch {
        if ($_.Exception.Message -notmatch $Reason) { throw }
        return
    }
    throw 'The invalid fixture unexpectedly passed.'
}
function Build-Fixture([string]$Destination, [switch]$InstallBlocked) {
    $wxs = Join-Path $root ('test-' + [guid]::NewGuid().ToString('N') + '.wxs')
    $launch = if ($InstallBlocked) { '<Launch Condition="0" Message="Blocked test fixture." />' } else { '' }
    @"
<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">
  <Package Name="Verifier fixture only" Manufacturer="Local QA" Version="1.3.0" Scope="perMachine" InstallerVersion="500" UpgradeCode="$fixtureUpgrade">
    $launch
    <MajorUpgrade Schedule="afterInstallInitialize" AllowSameVersionUpgrades="no" DowngradeErrorMessage="Newer fixture installed." />
    <MediaTemplate EmbedCab="yes" />
    <StandardDirectory Id="ProgramFiles64Folder">
      <Directory Id="SmokeOnly" Name="NoraVerifierFixture-NOT-A-PRODUCT">
        <Component Id="Inert" Guid="*" Bitness="always64"><File Source="$(Join-Path $root 'sample.txt')" KeyPath="yes" /></Component>
      </Directory>
    </StandardDirectory>
    <Feature Id="Exercise" Level="1"><ComponentRef Id="Inert" /></Feature>
  </Package>
</Wix>
"@ | Set-Content -LiteralPath $wxs -Encoding utf8NoBOM
    & $WixExe build -arch x64 -o $Destination $wxs
    if ($LASTEXITCODE -ne 0) { throw 'Unsigned inert fixture build failed.' }
}

try {
    'Inert verifier data. Never install this fixture.' | Set-Content -LiteralPath (Join-Path $root 'sample.txt') -Encoding utf8NoBOM
    $plain = Join-Path $root 'NoraProxy-Windows-Setup-1.3.0-win-x64.msi'
    $blocked = Join-Path $root 'blocked.msi'
    Build-Fixture $plain
    Build-Fixture $blocked -InstallBlocked
    Assert-NoraWindowsStableMsiMetadata -PackagePath $plain -ExpectedVersion '1.3.0' -ExpectedUpgradeCode $fixtureUpgrade
    Expect-Rejection { Assert-NoraWindowsStableMsiMetadata -PackagePath $plain -ExpectedVersion '1.3.1' -ExpectedUpgradeCode $fixtureUpgrade } 'MSI identity'
    Expect-Rejection { Assert-NoraWindowsStableMsiMetadata -PackagePath $plain -ExpectedVersion '1.3.0' -ExpectedUpgradeCode '99CD32CF-826A-4668-AC2C-E3156E650C3A' } 'MSI identity'
    Expect-Rejection { Assert-NoraWindowsStableMsiMetadata -PackagePath $blocked -ExpectedVersion '1.3.0' -ExpectedUpgradeCode $fixtureUpgrade } 'dry-run-block'
    $sha = (Get-FileHash -LiteralPath $plain -Algorithm SHA256).Hash.ToLowerInvariant()
    "$sha  $([IO.Path]::GetFileName($plain))" | Set-Content -LiteralPath "$plain.sha256" -Encoding ascii
    $manifest = Join-Path $root 'stable-payload.json'
    $entries = foreach ($path in @('Desktop/NoraProxy.exe','TunnelRuntime/NoraProxy.TunnelBroker.exe','TunnelRuntime/nora-xray-helper.exe')) {
        @{Path=$path; Bytes=3; Sha256='a'*64}
    }
    @{Schema='noraproxy-windows-stable-payload-v1';UpgradeCode='EB39AB03-CA2E-4408-8C09-21B4F3CECF22';
      ProductVersion='1.3.0';Files=@($entries)} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $manifest -Encoding utf8NoBOM
    $manifestSha = (Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash.ToLowerInvariant()
    $wixSha = (Get-FileHash -LiteralPath $WixExe -Algorithm SHA256).Hash.ToLowerInvariant()
    Expect-Rejection {
        $params = @{Tag='windows-v1.3.0';FirstStable=$true;Msi=$plain;Checksum="$plain.sha256";PayloadManifest=$manifest;
            ExpectedMsiSha256=$sha;ExpectedManifestSha256=$manifestSha;WixExe=$WixExe;WixExeSha256=$wixSha;
            ExpectedPublisher='CN=Never trust this fixture'}
        & (Join-Path $PSScriptRoot '../scripts/verify_windows_stable_artifact.ps1') @params
    } 'Expected a valid trusted timestamped Authenticode signature'
    Write-Host 'PASS: native metadata on inert fixtures only; full verifier refused unsigned MSI at the trust gate. No signing or installation.'
} finally { Remove-Item -LiteralPath $root -Recurse -Force }
