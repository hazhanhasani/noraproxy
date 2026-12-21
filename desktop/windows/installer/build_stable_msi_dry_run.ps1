[CmdletBinding()]
param([Parameter(Mandatory)][switch]$DisposableDryRun,[Parameter(Mandatory)][string]$VerifiedRuntime,[Parameter(Mandatory)][string]$CoreSource,[switch]$ExercisePackagedOpenVpn)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-StrictMode -Version Latest
if (!$DisposableDryRun -or !$IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or
    $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or $env:RUNNER_ARCH -cne 'X64') { throw 'Disposable Windows x64 dry run required.' }
$base = Join-Path $env:RUNNER_TEMP "nora-stable-dry-$([Guid]::NewGuid().ToString('N'))"
$desktop = Join-Path $base 'desktop-build'
$broker = Join-Path $base 'broker-build'
$openVpn = Join-Path $base 'openvpn-pinned'
$stage = Join-Path $base 'payload'
$tools = Join-Path $base 'tools'
$wix = Join-Path $tools 'wix.exe'
$stableRoot = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy Stable'
if (Test-Path -LiteralPath $stableRoot) { throw 'Existing stable install is outside the dry run scope.' }
New-Item -ItemType Directory -Path $base, $stage | Out-Null
function Get-Sha([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}
$inventory = [Collections.Generic.List[string]]::new()
function Add-Payload([string]$Source, [string]$Relative) {
    $item = Get-Item -LiteralPath $Source -Force
    if ($item -isnot [IO.FileInfo] -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Unexpected candidate input file.'
    }
    $target = Join-Path $stage $Relative
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target)) | Out-Null
    [IO.File]::Copy($item.FullName, $target, $false)
    $inventory.Add($Relative)
}

$helper = Join-Path $VerifiedRuntime 'nora-xray-helper.exe'
$wintun = Join-Path $VerifiedRuntime 'wintun.dll'
if ((Get-Sha $wintun) -cne 'e5da8447dc2c320edc0fc52fa01885c103de8c118481f683643cacc3220dafce' -or
    (Get-AuthenticodeSignature -LiteralPath $wintun).Status -ne 'Valid') { throw 'Pinned Wintun failed verification.' }
$helperSha = Get-Sha $helper
$expectedRuntime = @("$helperSha  nora-xray-helper.exe", "$(Get-Sha $wintun)  wintun.dll")
if (((Get-Content -LiteralPath (Join-Path $VerifiedRuntime 'runtime-build.sha256')) -join ';') -cne ($expectedRuntime -join ';')) {
    throw 'The helper bytes do not match the tested runtime manifest.'
}

$project = [xml](Get-Content 'desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj' -Raw)
$version = [version]::Parse($project.Project.PropertyGroup.Version)
if ($version.Revision -ge 0 -or $version.Build -lt 0 -or $version.Major -gt 255 -or $version.Minor -gt 255 -or $version.Build -gt 65535) {
    throw 'Desktop project version is incompatible with MSI.'
}
dotnet publish desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:NoraWindowsInstallChannel=Stable -o $desktop
dotnet publish desktop/windows/NoraProxy.TunnelBroker/NoraProxy.TunnelBroker.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:NoraWindowsInstallChannel=Stable "-p:NoraXrayHelperSha256=$helperSha" "-p:Version=$version" -o $broker

$desktopFiles = @('NoraProxy.exe','NoraTunnelNotices.txt','FlagIcons.LICENSE.txt','Vazirmatn-OFL.txt')
foreach ($file in @('D3DCompiler_47_cor3.dll','PenImc_cor3.dll','PresentationNative_cor3.dll','vcruntime140_cor3.dll','wpfgfx_cor3.dll')) {
    if (Test-Path -LiteralPath (Join-Path $desktop $file) -PathType Leaf) { $desktopFiles += $file }
}
foreach ($file in Get-ChildItem -LiteralPath $desktop -Force) {
    if ($file -isnot [IO.FileInfo] -or ($file.Name -cnotin $desktopFiles -and $file.Name -cne 'NoraProxy.pdb')) {
        throw ('Unreviewed desktop publish output: ' + $file.Name)
    }
}
foreach ($file in $desktopFiles) { Add-Payload (Join-Path $desktop $file) "Desktop/$file" }
foreach ($file in Get-ChildItem -LiteralPath $broker -Force) {
    if ($file -isnot [IO.FileInfo] -or $file.Name -cnotin @('NoraProxy.TunnelBroker.exe','NoraProxy.TunnelBroker.pdb')) {
        throw ('Unreviewed broker publish output: ' + $file.Name)
    }
}
Add-Payload (Join-Path $broker 'NoraProxy.TunnelBroker.exe') 'TunnelRuntime/NoraProxy.TunnelBroker.exe'
Add-Payload $helper 'TunnelRuntime/nora-xray-helper.exe'
Add-Payload $wintun 'TunnelRuntime/wintun.dll'
Add-Payload (Join-Path $CoreSource 'LICENSE') 'TunnelRuntime/notices/Xray-Core.txt'
Add-Payload 'LICENSE' 'TunnelRuntime/notices/NoraProxy.txt'
$zip = Join-Path $base 'wintun.zip'
$wintunDist = Join-Path $base 'wintun-dist'
Invoke-WebRequest 'https://www.wintun.net/builds/wintun-0.14.1.zip' -OutFile $zip
if ((Get-Sha $zip) -cne '07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51') { throw 'Unexpected Wintun license archive.' }
Expand-Archive -LiteralPath $zip -DestinationPath $wintunDist
if ((Get-Sha (Join-Path $wintunDist 'wintun/bin/amd64/wintun.dll')) -cne (Get-Sha $wintun)) { throw 'Wintun licensed archive mismatch.' }
Add-Payload (Join-Path $wintunDist 'wintun/LICENSE.txt') 'TunnelRuntime/notices/Wintun.txt'
$sourceNotice = Join-Path $base 'Sources.txt'
@(
    "NoraProxy sources: https://github.com/hazhanhasani/noraproxy/tree/$env:GITHUB_SHA",
    'Xray-core: https://github.com/XTLS/Xray-core/tree/676eaf66f8f05d4d558ee7a74b4736623d3feeb9',
    'Wintun source and release: https://www.wintun.net/',
    'Dry-run candidate only; not installable and not signed for public release.'
) | Set-Content -LiteralPath $sourceNotice -Encoding utf8NoBOM
Add-Payload $sourceNotice 'TunnelRuntime/notices/Sources.txt'

# Revalidate the inventory emitted by the exact pinned, signature-checked MSI extractor.
& (Join-Path $PSScriptRoot 'stage_openvpn_runtime.ps1') -WorkDirectory (Join-Path $base 'openvpn-extract') -Destination $openVpn
$vendorManifest = Join-Path $openVpn 'runtime.sha256'
$openFiles = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($line in Get-Content -LiteralPath $vendorManifest) {
    if ($line -cnotmatch '\A([a-f0-9]{64})  (bin/(?:openvpn\.exe|[A-Za-z0-9_.-]+\.dll))\z') { throw 'Unexpected OpenVPN inventory format.' }
    $digest = $Matches[1]; $relative = $Matches[2]
    $vendorFile = Join-Path $openVpn $relative
    if (!$openFiles.Add($relative) -or (Get-Sha $vendorFile) -cne $digest) { throw 'OpenVPN payload inventory mismatch.' }
    Add-Payload $vendorFile "TunnelRuntime/OpenVPN/$relative"
}
if (!$openFiles.Contains('bin/openvpn.exe') -or $openFiles.Count -lt 2 -or
    @(Get-ChildItem -LiteralPath (Join-Path $openVpn 'bin') -Force).Count -ne $openFiles.Count) { throw 'OpenVPN runtime incomplete.' }
Add-Payload $vendorManifest 'TunnelRuntime/OpenVPN/runtime.sha256'
foreach ($file in Get-ChildItem -LiteralPath (Join-Path $openVpn 'notices') -Force) {
    if ($file -isnot [IO.FileInfo] -or $file.Name -notmatch '\A(?:OpenVPN-COPYING\.txt|Sources\.txt|[0-9]+-(?:COPYING|COPYRIGHT|LICENSE|NOTICE)[-_.A-Za-z0-9]*)\z') {
        throw ('Unexpected pinned OpenVPN licensing entry: ' + $file.Name)
    }
    Add-Payload $file.FullName "TunnelRuntime/OpenVPN/notices/$($file.Name)"
}
$manifestPath = Join-Path $base 'stable-payload.json'
& (Join-Path $PSScriptRoot 'New-NoraWindowsStablePayloadManifest.ps1') -StageRoot $stage -ProductVersion $version -ExpectedFiles @($inventory) |
    Set-Content -LiteralPath $manifestPath -Encoding utf8NoBOM
$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json

dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -p:NoraWindowsInstallChannel=Stable -- --stable-updater-smoke

dotnet tool install wix --version 5.0.2 --tool-path $tools
$wxs = Join-Path $base 'NoraStableDryRun.wxs'
$ns = [Xml.Linq.XNamespace]'http://wixtoolset.org/schemas/v4/wxs'
function New-WixElement([string]$Tag, [hashtable]$Attributes = @{}) {
    $element = [Xml.Linq.XElement]::new($ns.GetName($Tag))
    foreach ($key in $Attributes.Keys) { $element.SetAttributeValue([Xml.Linq.XName]$key, $Attributes[$key]) }
    return ,$element
}
$xml = New-WixElement 'Wix'
$pkg = New-WixElement 'Package' @{
    Name = 'NoraProxy Stable candidate (blocked dry run)'; Manufacturer = 'NoraProxy'; Version = $manifest.ProductVersion
    UpgradeCode = $manifest.UpgradeCode; Scope = 'perMachine'; InstallerVersion = '500'
}
$xml.Add($pkg)
$pkg.Add((New-WixElement 'Launch' @{ Condition = '0'; Message = 'This unsigned NoraProxy inspection package cannot be installed.' }))
$pkg.Add((New-WixElement 'MediaTemplate' @{ EmbedCab = 'yes' }))
$pkg.Add((New-WixElement 'MajorUpgrade' @{
    Schedule = 'afterInstallInitialize'; AllowSameVersionUpgrades = 'no'
    DowngradeErrorMessage = 'A newer stable NoraProxy build is already installed.'
}))
$standard = New-WixElement 'StandardDirectory' @{ Id = 'ProgramFiles64Folder' }
$root = New-WixElement 'Directory' @{ Id = 'NoraStableRoot'; Name = 'NoraProxy Stable' }
$pkg.Add($standard); $standard.Add($root)
$feature = New-WixElement 'Feature' @{ Id = 'StablePayload'; Title = 'Protected NoraProxy payload'; Level = '1' }
$pkg.Add($feature)
$dirs = [Collections.Generic.Dictionary[string,Xml.Linq.XElement]]::new([StringComparer]::Ordinal)
$dirs.Add('', $root)
function Get-WixId([string]$Prefix, [string]$Relative) {
    return $Prefix + [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($Relative))).Substring(0, 32)
}
function Add-MsiFile([string]$Relative, [string]$Source) {
    $parts = $Relative.Split('/')
    $folder = ''
    for ($i = 0; $i -lt $parts.Length - 1; $i++) {
        $previous = $folder
        $folder = (@($parts[0..$i]) -join '/')
        if (!$dirs.ContainsKey($folder)) {
            $dir = New-WixElement 'Directory' @{ Id = (Get-WixId 'D' $folder); Name = $parts[$i] }
            $dirs[$previous].Add($dir)
            $dirs.Add($folder, $dir)
        }
    }
    $key = Get-WixId 'C' $Relative
    $component = New-WixElement 'Component' @{ Id = $key; Guid = '*'; Bitness = 'always64' }
    $component.Add((New-WixElement 'File' @{ Id = (Get-WixId 'F' $Relative); Source = $Source; KeyPath = 'yes' }))
    $dirs[$folder].Add($component)
    $feature.Add((New-WixElement 'ComponentRef' @{ Id = $key }))
}
foreach ($file in $manifest.Files) { Add-MsiFile $file.Path (Join-Path $stage $file.Path) }
Add-MsiFile 'TunnelRuntime/stable-payload.json' $manifestPath
$xml.Save($wxs)
$msi = Join-Path $base 'NoraProxy-BLOCKED-DRY-RUN-win-x64.msi'
& $wix build -arch x64 -o $msi $wxs

# Read-only inspection: do not use msiexec or execute any packaged code.
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class NoraCandidateMsiReader
{
    [DllImport("msi.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern uint MsiOpenDatabaseW(string file, IntPtr persistence, out uint handle);
    [DllImport("msi.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern uint MsiDatabaseOpenViewW(uint database, string sql, out uint view);
    [DllImport("msi.dll", ExactSpelling = true)]
    private static extern uint MsiViewExecute(uint view, uint parameters);
    [DllImport("msi.dll", ExactSpelling = true)]
    private static extern uint MsiViewFetch(uint view, out uint record);
    [DllImport("msi.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern uint MsiRecordGetStringW(uint record, uint field, StringBuilder value, ref uint size);
    [DllImport("msi.dll", ExactSpelling = true)]
    private static extern uint MsiCloseHandle(uint handle);

    private static void Ensure(uint code)
    {
        if (code != 0) throw new InvalidOperationException("MSI read-only query error " + code + ".");
    }

    public static string Read(string package, string sql)
    {
        uint database = 0, view = 0, record = 0;
        try
        {
            Ensure(MsiOpenDatabaseW(package, IntPtr.Zero, out database));
            Ensure(MsiDatabaseOpenViewW(database, sql, out view));
            Ensure(MsiViewExecute(view, 0));
            Ensure(MsiViewFetch(view, out record));
            var value = new StringBuilder(2048);
            uint size = (uint)value.Capacity;
            Ensure(MsiRecordGetStringW(record, 1, value, ref size));
            return value.ToString();
        }
        finally
        {
            if (record != 0) MsiCloseHandle(record);
            if (view != 0) MsiCloseHandle(view);
            if (database != 0) MsiCloseHandle(database);
        }
    }
}
'@
function Read-Cell([string]$Sql) { return [NoraCandidateMsiReader]::Read($msi, $Sql) }
if ((Read-Cell 'SELECT `Condition` FROM `LaunchCondition` WHERE `Condition`=''0''') -cne '0') { throw 'Dry-run launch refusal absent.' }
$msiVersion = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''ProductVersion'''
if ($msiVersion -cne $version.ToString() -or $msiVersion -cne [string]$manifest.ProductVersion) {
    throw 'Stable MSI ProductVersion differs from the app and payload manifest.'
}
$canonicalStableAssetName = "NoraProxy-Setup-$msiVersion-win-x64.msi"
if ([IO.Path]::GetFileName($msi) -ceq $canonicalStableAssetName) {
    throw 'An inspection MSI must not be written under a public Stable name.'
}

if ((Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''UpgradeCode''').Trim('{}') -ine $manifest.UpgradeCode) {
    throw 'Stable package upgrade identity mismatch.'
}
$launch = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''LaunchConditions''')
$begin = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallInitialize''')
$remove = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''RemoveExistingProducts''')
$end = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallFinalize''')
if ($launch -ge $begin -or $begin -ge $remove -or $remove -ge $end) { throw 'Upgrade removal is not within the MSI transaction.' }

$export = Join-Path $base 'cabinet-readonly'
& $wix msi decompile -x $export -o (Join-Path $base 'candidate-decompiled.wxs') $msi
$actual = @(Get-ChildItem -LiteralPath $export -Recurse -File | ForEach-Object { Get-Sha $_.FullName } | Sort-Object)
$expected = @(@($manifest.Files | ForEach-Object Sha256) + (Get-Sha $manifestPath) | Sort-Object)
if (($actual -join ';') -cne ($expected -join ';')) { throw 'Cabinet bytes do not match the canonical stable payload manifest.' }
if (Test-Path -LiteralPath $stableRoot) { throw 'Dry-run inspection must not create the stable installation root.' }
Write-Host "PASS: real Stable WPF and broker MSI built; $($manifest.Files.Count) payload hashes reverified; install blocked; no package uploaded."
if ($ExercisePackagedOpenVpn) {
    # These are exclusively the vendor files unbound from the candidate cabinet, never the Nora application or broker.
    # Verify each exact WiX file identity, not only the global cabinet digest multiset.
    $selected = @($manifest.Files | Where-Object { $_.Path -clike 'TunnelRuntime/OpenVPN/bin/*' -or
        $_.Path -ceq 'TunnelRuntime/OpenVPN/runtime.sha256' })
    if ($selected.Count -lt 3) { throw 'Packaged OpenVPN fixture inventory is incomplete.' }
    $admins = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')
    $owned = $false
    try {
        New-Item -ItemType Directory -Path $stableRoot | Out-Null
        $owned = $true
        foreach ($file in $selected) {
            $leaf = Get-WixId 'F' $file.Path
            $source = Join-Path (Join-Path $export 'File') $leaf
            if ((Get-Sha $source) -cne $file.Sha256) { throw 'OpenVPN cabinet file identity mismatch.' }
            $dest = Join-Path $stableRoot $file.Path
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dest)) | Out-Null
            [IO.File]::Copy($source, $dest, $false)
        }
        $ownedEntries = @(Get-Item -LiteralPath $stableRoot) + @(Get-ChildItem -LiteralPath $stableRoot -Force -Recurse)
        foreach ($file in $ownedEntries) {
            if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected linked fixture entry.' }
            $acl = Get-Acl -LiteralPath $file.FullName
            $acl.SetOwner($admins)
            Set-Acl -LiteralPath $file.FullName -AclObject $acl
        }
        # The real Stable resolver checks the protected path and ACL before starting only vendor-signed OpenVPN.
        dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -p:NoraWindowsInstallChannel=Stable -- --openvpn-owned-loopback
        $routeTest = Join-Path (Resolve-Path '.').Path 'scripts/test_windows_openvpn_routed.ps1'
        & $routeTest -DisposableGitHubRunner -Driver tap-windows6 -UsePackagedStableRuntime
        Write-Host 'PASS: candidate-cabinet OpenVPN passed Stable resolver, TCP/UDP TLS loopback, real TAP route and cleanup.'
    }
    finally {
        if ($owned) { Remove-Item -LiteralPath $stableRoot -Recurse -Force }
    }
}
if (Test-Path -LiteralPath $stableRoot) { throw 'Stable OpenVPN fixture did not clean its owned path.' }
# Local proof only. Canonical names describe future signed artifacts; the blocked
# MSI keeps its distinct filename and must not be promoted, renamed, or uploaded.
[ordered]@{
    kind = 'nora-windows-stable-build-inspection'
    sourceCommit = $env:GITHUB_SHA
    productVersion = $msiVersion
    publicStableTagConvention = "windows-v$msiVersion"
    publicStableAssetNameConvention = $canonicalStableAssetName
    inspectionFileName = [IO.Path]::GetFileName($msi)
    inspectionSha256 = Get-Sha $msi
    payloadManifestSha256 = Get-Sha $manifestPath
    packageLaunchBlocked = $true
    publisherVerified = $false
    installOrMigrationTested = $false
    publicationAuthorized = $false
} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $base 'stable-build-inspection.json') -Encoding utf8NoBOM

