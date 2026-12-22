[CmdletBinding()]
param([Parameter(Mandatory)][ValidateSet('Validate','Build','Verify','Clean')][string]$Mode)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-StrictMode -Version Latest
if (!$IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or
    $env:GITHUB_REPOSITORY -cne 'hazhanhasani/noraproxy' -or $env:GITHUB_REF -cne 'refs/heads/main' -or
    $env:GITHUB_REF_PROTECTED -cne 'true') { throw 'Protected main Windows runner required.' }
$root = Join-Path $env:RUNNER_TEMP 'nora-signing-smoke'
$dest = Join-Path $root 'sign'
$exe = Join-Path $dest 'NoraSigningSmoke.exe'
$msi = Join-Path $dest 'NoraSigningSmoke.msi'
$inventory = Join-Path $root 'unsigned-sha256.txt'
function Get-Sha([string]$Path) {
    return (Get-FileHash -Algorithm SHA256 -LiteralPath $Path).Hash.ToLowerInvariant()
}
if ($Mode -eq 'Clean') {
    if (Test-Path -LiteralPath $root -PathType Container) {
        if ((Get-Item -LiteralPath $root -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'Refusing to remove redirected fixture directory.'
        }
        Remove-Item -LiteralPath $root -Force -Recurse
    }
    return
}

if ($Mode -eq 'Validate') {
    $names = @('NORA_SIGN_ENDPOINT','NORA_SIGN_ACCOUNT','NORA_SIGN_CERTIFICATE_PROFILE','NORA_SIGN_PUBLISHER_SUBJECT',
        'NORA_AZURE_CLIENT_ID','NORA_AZURE_TENANT_ID','NORA_AZURE_SUBSCRIPTION_ID')
    foreach ($name in $names) {
        $value = [Environment]::GetEnvironmentVariable($name)
        if ([string]::IsNullOrWhiteSpace($value) -or $value.Length -gt 1024 -or $value -ne $value.Trim() -or
            $value -match '[\x00-\x1f\x7f]') { throw "Invalid protected setting: $name." }
    }
    try { $endpoint = [uri]::new($env:NORA_SIGN_ENDPOINT, [UriKind]::Absolute) }
    catch { throw 'Invalid protected setting: NORA_SIGN_ENDPOINT.' }
    if ($endpoint.Scheme -cne 'https' -or $endpoint.IdnHost -cnotmatch '\A[a-z0-9]+\.codesigning\.azure\.net\z' -or
        !$endpoint.IsDefaultPort -or $endpoint.UserInfo -or $endpoint.Query -or $endpoint.Fragment -or $endpoint.AbsolutePath -cne '/') {
        throw 'Invalid protected setting: NORA_SIGN_ENDPOINT.'
    }
    foreach ($name in @('NORA_AZURE_CLIENT_ID','NORA_AZURE_TENANT_ID','NORA_AZURE_SUBSCRIPTION_ID')) {
        $id = [guid]::Empty
        if (![guid]::TryParseExact([Environment]::GetEnvironmentVariable($name), 'D', [ref]$id) -or $id -eq [guid]::Empty) {
            throw "Invalid protected setting: $name."
        }
    }
    return
}

if ($Mode -eq 'Build') {
    if (Test-Path -LiteralPath $root) { throw 'Fixture workspace must be fresh.' }
    $source = Join-Path $root 'source'
    $tools = Join-Path $root 'tools'
    New-Item -ItemType Directory -Path $source, $dest | Out-Null
    @'
<Project Sdk="Microsoft.NET.Sdk">
  <PropertyGroup>
    <OutputType>Exe</OutputType><TargetFramework>net8.0</TargetFramework>
    <AssemblyName>NoraSigningSmoke</AssemblyName><UseAppHost>true</UseAppHost>
  </PropertyGroup>
</Project>
'@ | Set-Content -LiteralPath (Join-Path $source 'NoraSigningSmoke.csproj') -Encoding utf8NoBOM
    'internal static class Program { public static int Main() => 0; }' |
        Set-Content -LiteralPath (Join-Path $source 'Program.cs') -Encoding utf8NoBOM
    dotnet build (Join-Path $source 'NoraSigningSmoke.csproj') -c Release -o (Join-Path $root 'out')
    Copy-Item -LiteralPath (Join-Path $root 'out/NoraSigningSmoke.exe') -Destination $exe
    $wxs = Join-Path $source 'Smoke.wxs'
    'NoraProxy signing smoke. Inert fixture.' | Set-Content -LiteralPath (Join-Path $source 'Smoke.txt') -Encoding utf8NoBOM
    @'
<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">
  <Package Name="Nora signing smoke fixture" Manufacturer="NoraProxy CI" Version="1.0.0"
           UpgradeCode="DB906C2A-0979-4D24-8F16-C2FB4F02611E" Scope="perMachine" InstallerVersion="500">
    <Launch Condition="0" Message="This signing smoke fixture cannot be installed." />
    <MediaTemplate EmbedCab="yes" />
    <StandardDirectory Id="ProgramFiles64Folder">
      <Directory Id="SmokeOnly" Name="Nora-Signing-Smoke-NOT-A-PRODUCT">
        <Component Id="InertFile" Guid="*" Bitness="always64"><File Source="$(SourceDirectory)\Smoke.txt" KeyPath="yes" /></Component>
      </Directory>
    </StandardDirectory>
    <Feature Id="Fixture" Level="1"><ComponentRef Id="InertFile" /></Feature>
  </Package>
</Wix>
'@ | Set-Content -LiteralPath $wxs -Encoding utf8NoBOM
    dotnet tool install wix --version 5.0.2 --tool-path $tools --source 'https://api.nuget.org/v3/index.json'
    & (Join-Path $tools 'wix.exe') build -arch x64 -d "SourceDirectory=$source" -o $msi $wxs
    @((Get-Sha $exe),(Get-Sha $msi)) | Set-Content -LiteralPath $inventory -Encoding ascii
    if (@(Get-ChildItem -LiteralPath $dest -Force).Count -ne 2) {
        # WiX also emits debug symbols by default. Retain no extra inputs in the signing directory.
        Get-ChildItem -LiteralPath $dest -File -Filter '*.wixpdb' | Remove-Item -Force
    }
    if (@(Get-ChildItem -LiteralPath $dest -Force).Count -ne 2) { throw 'Unexpected signing fixture inventory.' }
    Write-Host 'Built two local inert smoke inputs; neither will be executed, installed or uploaded.'
    return
}

if ([string]::IsNullOrWhiteSpace($env:NORA_SIGN_PUBLISHER_SUBJECT)) { throw 'Missing protected setting: NORA_SIGN_PUBLISHER_SUBJECT.' }
& (Join-Path $PSScriptRoot 'verify_windows_publisher.ps1') -ExpectedSubject $env:NORA_SIGN_PUBLISHER_SUBJECT -Paths @($exe,$msi)
$pre = @(Get-Content -LiteralPath $inventory)
if ($pre.Count -ne 2) { throw 'Missing unsigned fixture digests.' }
$files = @($exe,$msi)
for ($i = 0; $i -lt $files.Count; $i++) {
    $path = $files[$i]
    $actual = Get-Sha $path
    if ($pre[$i] -notmatch '\A[a-f0-9]{64}\z' -or $actual -ceq $pre[$i]) { throw 'Signing did not change the expected fixture.' }
    $sumFile = "$path.sha256"
    $name = Split-Path -Leaf $path
    "$actual  $name" | Set-Content -LiteralPath $sumFile -Encoding ascii
    $line = Get-Content -LiteralPath $sumFile -Raw
    $record = [regex]::Match($line, '\A([0-9a-f]{64})  ' + [regex]::Escape($name) + '\r?\n?\z')
    if (!$record.Success -or $record.Groups[1].Value -cne (Get-Sha $path)) {
        throw 'Signed fixture SHA-256 manifest verification failed.'
    }
}
Write-Host 'PASS: expected publisher, Windows Authenticode trust, timestamps, and SHA-256 verified for the two inert fixtures.'
