[CmdletBinding(DefaultParameterSetName='Previous')]
param(
    [Parameter(Mandatory)][string]$Tag,
    [Parameter(Mandatory,ParameterSetName='Previous')][string]$PreviousStableTag,
    [Parameter(Mandatory,ParameterSetName='First')][switch]$FirstStable,
    [Parameter(Mandatory)][string]$Msi,
    [Parameter(Mandatory)][string]$Checksum,
    [Parameter(Mandatory)][string]$PayloadManifest,
    [Parameter(Mandatory)][string]$ExpectedMsiSha256,
    [Parameter(Mandatory)][string]$ExpectedManifestSha256,
    [Parameter(Mandatory)][string]$WixExe,
    [Parameter(Mandatory)][string]$WixExeSha256,
    [string]$ExpectedPublisher = $env:NORA_SIGN_PUBLISHER_SUBJECT
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$IsWindows) { throw 'Native Windows verification is required; there is no substitute PASS.' }
if ([string]::IsNullOrWhiteSpace($ExpectedPublisher)) { throw 'An expected public-trust publisher subject is required.' }

function Get-PlainFile([string]$Path) {
    $file = Get-Item -LiteralPath $Path -Force
    if ($file -isnot [IO.FileInfo] -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'An input is not a regular non-linked file.'
    }
    for ($dir = $file.Directory; $null -ne $dir; $dir = $dir.Parent) {
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Input path directory is redirected.' }
    }
    return $file.FullName
}

$msiPath = Get-PlainFile $Msi
$checksumPath = Get-PlainFile $Checksum
$manifestPath = Get-PlainFile $PayloadManifest
$wixPath = Get-PlainFile $WixExe
if ($WixExeSha256 -cnotmatch '\A[a-f0-9]{64}\z' -or
    (Get-FileHash -LiteralPath $wixPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $WixExeSha256) {
    throw 'WiX executable does not match its independently trusted SHA-256.'
}
$portable = Join-Path $PSScriptRoot 'nora_windows_stable_artifact.py'
$argv = @($portable,'--tag',$Tag,'--msi',$msiPath,'--checksum',$checksumPath,'--manifest',$manifestPath,
    '--msi-sha',$ExpectedMsiSha256,'--manifest-sha',$ExpectedManifestSha256)
if ($PSCmdlet.ParameterSetName -eq 'First') { $argv += '--first-stable' }
else { $argv += @('--previous-tag',$PreviousStableTag) }
$raw = & python @argv
if ($LASTEXITCODE -ne 0) { throw 'Portable Windows Stable identity and digest verification failed.' }
$identity = $raw | ConvertFrom-Json
& (Join-Path $PSScriptRoot 'verify_windows_publisher.ps1') -ExpectedSubject $ExpectedPublisher -Paths @($msiPath)

# Open the verified MSI database read-only; never invoke msiexec or load any custom action.
Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;

public static class NoraStableAcceptanceMsi
{
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiOpenDatabaseW(string path, IntPtr mode, out uint handle);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiDatabaseOpenViewW(uint handle, string sql, out uint view);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiViewExecute(uint view, uint record);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiViewFetch(uint view, out uint record);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiRecordGetStringW(uint record, uint field, StringBuilder value, ref uint size);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiGetSummaryInformationW(uint handle, string path, uint updateCount, out uint summary);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiSummaryInfoGetPropertyW(uint summary, uint property, out uint type, out int integerValue,
        out System.Runtime.InteropServices.ComTypes.FILETIME fileTime, StringBuilder value, ref uint size);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiCloseHandle(uint handle);

    static void Verify(uint status) {
        if (status != 0) throw new InvalidOperationException("MSI read-only query failed: " + status);
    }
    public static string Read(string path, string sql) {
        uint db=0, view=0, record=0;
        try {
            Verify(MsiOpenDatabaseW(path,IntPtr.Zero,out db));
            Verify(MsiDatabaseOpenViewW(db,sql,out view));
            Verify(MsiViewExecute(view,0));
            uint result=MsiViewFetch(view,out record);
            if(result==259) return null;  // no matching row
            Verify(result);
            var value = new StringBuilder(2048);
            uint limit=2048;
            Verify(MsiRecordGetStringW(record,1,value,ref limit));
            return value.ToString();
        } finally {
            if(record!=0) MsiCloseHandle(record);
            if(view!=0) MsiCloseHandle(view);
            if(db!=0) MsiCloseHandle(db);
        }
    }
    public static string Template(string path) {
        uint info=0;
        try {
            Verify(MsiGetSummaryInformationW(0,path,0,out info));
            var value=new StringBuilder(2048);
            uint limit=2048;
            Verify(MsiSummaryInfoGetPropertyW(info,7,out _,out _,out _,value,ref limit));
            return value.ToString();
        } finally { if(info!=0) MsiCloseHandle(info); }
    }
}
'@
function Read-Cell([string]$Statement) { return [NoraStableAcceptanceMsi]::Read($msiPath, $Statement) }
$product = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''ProductVersion'''
$upgrade = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''UpgradeCode'''
$allUsers = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''ALLUSERS'''
$installBlock = Read-Cell 'SELECT `Condition` FROM `LaunchCondition` WHERE `Condition`=''0'''
if ($product -cne $identity.ProductVersion -or $null -eq $upgrade -or
    $upgrade.Trim('{}') -ine $identity.UpgradeCode -or $allUsers -cne '1' -or
    [NoraStableAcceptanceMsi]::Template($msiPath) -cnotmatch '\Ax64;' -or $null -ne $installBlock) {
    throw 'MSI identity, x64 per-machine scope or dry-run-block condition is not valid for publication.'
}
$begin = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallInitialize''')
$remove = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''RemoveExistingProducts''')
$end = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallFinalize''')
$downgrade = Read-Cell 'SELECT `Condition` FROM `LaunchCondition` WHERE `Condition`=''NOT WIX_DOWNGRADE_DETECTED'''
if ($begin -le 0 -or $begin -ge $remove -or $remove -ge $end -or $null -eq $downgrade) {
    throw 'Missing MSI downgrade refusal or transactional major-upgrade sequencing.'
}
function Get-WixFileId([string]$Relative) {
    return 'F' + [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData(
        [Text.Encoding]::UTF8.GetBytes($Relative))).Substring(0, 32)
}

$temp = Join-Path ([IO.Path]::GetTempPath()) ('nora-msi-accept-' + [Guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $temp
try {
    $export = Join-Path $temp 'cabinet'
    $xml = Join-Path $temp 'verified.wxs'
    & $wixPath msi decompile -x $export -o $xml $msiPath
    if ($LASTEXITCODE -ne 0) { throw 'Read-only MSI cabinet export failed.' }
    $files = Join-Path $export 'File'
    & python @argv --cabinet $files
    if ($LASTEXITCODE -ne 0) { throw 'Frozen payload manifest does not match the MSI cabinet.' }
    $identities = @('Desktop/NoraProxy.exe','TunnelRuntime/NoraProxy.TunnelBroker.exe','TunnelRuntime/nora-xray-helper.exe')
    # WiX's File IDs have no file extension. Copy only verified bytes to canonical
    # names so Windows selects the PE Authenticode subject provider consistently.
    $certPaths = foreach ($logical in $identities) {
        $leaf = Get-PlainFile (Join-Path $files (Get-WixFileId $logical))
        $dest = Join-Path $temp ([IO.Path]::GetFileName($logical))
        [IO.File]::Copy($leaf, $dest, $false)
        if ((Get-FileHash -LiteralPath $leaf).Hash -cne (Get-FileHash -LiteralPath $dest).Hash) {
            throw 'Authenticode verification copy changed.'
        }
        $dest
    }
    & (Join-Path $PSScriptRoot 'verify_windows_publisher.ps1') -ExpectedSubject $ExpectedPublisher -Paths $certPaths
    if ((Get-FileHash -LiteralPath $msiPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $ExpectedMsiSha256) {
        throw 'MSI changed during read-only inspection.'
    }
    Write-Host 'PASS: artifact identity, signer and cabinet bytes verified. Runtime install/upgrade/traffic acceptance remains separate.'
} finally {
    if ((Get-Item -LiteralPath $temp -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'Refusing to remove redirected verification directory.'
    }
    Remove-Item -LiteralPath $temp -Recurse -Force
}
