# Windows-only test fixture capture. Never run on a developer or user PC.
[CmdletBinding()]
param([ValidateSet("0.2.4", "0.2.5", "0.2.6")][string]$BaselineVersion = "0.2.4")
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (-not $IsWindows -or -not [Environment]::Is64BitProcess -or
    $env:GITHUB_ACTIONS -cne 'true' -or $env:GITHUB_REPOSITORY -cne 'hazhanhasani/noraproxy' -or
    $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or $env:RUNNER_OS -cne 'Windows' -or
    $env:RUNNER_ARCH -cne 'X64' -or [string]::IsNullOrWhiteSpace($env:RUNNER_TEMP)) {
    throw 'Only run on a disposable GitHub-hosted Windows x64 canonical repo runner.'
}
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
if (-not [Security.Principal.WindowsPrincipal]::new($identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'The disposable runner must already be elevated. This script does not request elevation.'
}
$programFiles = [Environment]::GetFolderPath([Environment+SpecialFolder]::ProgramFiles)
$root = Join-Path $programFiles 'NoraProxy'
$keyPath = 'SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall'
$appId = '{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}'
$leaf = $appId + '_is1'
$pin = switch ($BaselineVersion) {
    '0.2.4' { @{ size = 105715715; assetId = 911599458; sha256 = '4a69a70534a6ff39d4d48d1fe8e0c37e8efa0a6ade216be4035552fa12d11ff5' } }
    '0.2.5' { @{ size = 105802001; assetId = 912020830; sha256 = 'f3e1378ccef8ac8c522902fcd88f4cb085d4db715210e2a0b936a6f66b0fff4d' } }
    '0.2.6' { @{ size = 111967356; assetId = 920443128; sha256 = 'd32faec5a04655e4e1ed938bd72a37d2c9afdceb3d80b0c8af70913f253f5971' } }
}
$url = "https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v$BaselineVersion/NoraProxy-Xray-Setup-$BaselineVersion-win-x64.exe"
$size = $pin.size
$hash = $pin.sha256
$temp = Join-Path $env:RUNNER_TEMP ('nora-capture-' + [Guid]::NewGuid().ToString('N'))
$installer = Join-Path $temp 'baseline.exe'
$output = Join-Path $env:RUNNER_TEMP "nora-public-combined-$BaselineVersion.json"

function Assert-Absent([string] $path) {
    try { $null = [IO.File]::GetAttributes($path) } catch {
        if ($_.Exception.GetBaseException() -is [IO.FileNotFoundException] -or
            $_.Exception.GetBaseException() -is [IO.DirectoryNotFoundException]) { return }
        throw
    }
    throw "Not a clean runner: $path already exists."
}
function Get-ProductRegistrations([Microsoft.Win32.RegistryKey] $baseKey) {
    $base = $baseKey.OpenSubKey($keyPath)
    if ($null -eq $base) { return }
    try {
        foreach ($name in $base.GetSubKeyNames()) {
            $entry = $base.OpenSubKey($name)
            if ($null -eq $entry) { throw "Cannot inspect uninstall registration $name." }
            try {
                if ($name -ieq $leaf -or ([string] $entry.GetValue('DisplayName')) -match '\bNoraProxy\b') { $name }
            } finally { $entry.Dispose() }
        }
    } finally { $base.Dispose() }
}

# Open every component without following a reparse point. Hold directory handles
# without delete-sharing and hash files from the verified handles, not the paths.
Add-Type -TypeDefinition @'
using System;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using Microsoft.Win32.SafeHandles;
public static class NoraCaptureFile {
    [StructLayout(LayoutKind.Sequential)] struct Info {
        public uint Attributes, CreationLow, CreationHigh, AccessLow, AccessHigh, WriteLow, WriteHigh,
            Volume, SizeHigh, SizeLow, Links, IndexHigh, IndexLow;
    }
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode, ExactSpelling=true, SetLastError=true)]
    static extern SafeFileHandle CreateFileW(string path, uint access, uint share, IntPtr security,
        uint disposition, uint flags, IntPtr template);
    [DllImport("kernel32.dll", SetLastError=true)]
    static extern bool GetFileInformationByHandle(SafeFileHandle h, out Info i);
    public static SafeFileHandle Open(string path, bool directory) {
        var handle = CreateFileW(path, directory ? 0x80u : 0x80000000u, 1, IntPtr.Zero,
            3, 0x02200000u, IntPtr.Zero);
        if (handle.IsInvalid) { int err=Marshal.GetLastWin32Error(); handle.Dispose(); throw new Win32Exception(err, path); }
        try {
            Info i;
            if (!GetFileInformationByHandle(handle, out i)) throw new Win32Exception(Marshal.GetLastWin32Error(), path);
            if ((i.Attributes & 0x400) != 0 || ((i.Attributes & 0x10) != 0) != directory)
                throw new IOException("Unexpected file type or reparse point: " + path);
            if (!directory && i.Links != 1) throw new IOException("Unexpected hard link: " + path);
            return handle;
        } catch { handle.Dispose(); throw; }
    }
}
'@
function Get-Sha256([IO.Stream] $stream) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)).ToLowerInvariant()
}
$inventory = [Collections.Generic.SortedDictionary[string,object]]::new([StringComparer]::Ordinal)
$names = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
function Read-Tree([string] $full, [string] $relative) {
    $directory = [NoraCaptureFile]::Open($full, $true)
    try {
        foreach ($entry in [IO.Directory]::EnumerateFileSystemEntries($full)) {
            $name = [IO.Path]::GetFileName($entry)
            if ($name -notmatch '\A[A-Za-z0-9._ -]+\z' -or $name.EndsWith(' ') -or $name.EndsWith('.')) {
                throw "Noncanonical inventory component: $name"
            }
            $child = if ($relative) { "$relative/$name" } else { $name }
            if (-not $names.Add($child)) { throw "Case-colliding inventory path: $child" }
            $attributes = [IO.File]::GetAttributes($entry)
            if ($attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Reparse point: $child" }
            if ($attributes -band [IO.FileAttributes]::Directory) {
                $inventory.Add($child, [ordered] @{ path = $child; kind = 'directory' })
                Read-Tree $entry $child
            } else {
                $handle = [NoraCaptureFile]::Open($entry, $false)
                try {
                    $stream = [IO.FileStream]::new($handle, [IO.FileAccess]::Read)
                    try {
                        $generated = $child -cin @('TunnelRuntime/unins000.exe', 'TunnelRuntime/unins000.dat')
                        if ($generated -and $stream.Length -le 0) { throw "Empty generated uninstaller component: $child" }
                        $inventory.Add($child, [ordered] @{ path = $child; kind = 'file'
                            size = $(if (-not $generated) { $stream.Length })
                            sha256 = $(if (-not $generated) { Get-Sha256 $stream })
                            generatedUninstaller = $generated })
                    } finally { $stream.Dispose() }
                } finally { $handle.Dispose() }
            }
        }
    } finally { $directory.Dispose() }
}

$reg64 = [Microsoft.Win32.RegistryKey]::OpenBaseKey([Microsoft.Win32.RegistryHive]::LocalMachine, [Microsoft.Win32.RegistryView]::Registry64)
$reg32 = [Microsoft.Win32.RegistryKey]::OpenBaseKey([Microsoft.Win32.RegistryHive]::LocalMachine, [Microsoft.Win32.RegistryView]::Registry32)
$userKey = [Microsoft.Win32.Registry]::CurrentUser
try {
    Assert-Absent $root
    Assert-Absent $temp
    Assert-Absent $output
    foreach ($dataRoot in @($env:APPDATA, $env:LOCALAPPDATA, $env:ProgramData)) {
        if ([string]::IsNullOrWhiteSpace($dataRoot)) { throw 'Cannot inspect runner data roots.' }
        Assert-Absent (Join-Path $dataRoot 'NoraProxy')
    }
    if (@(Get-ProductRegistrations $reg64).Count -or @(Get-ProductRegistrations $reg32).Count -or
        @(Get-ProductRegistrations $userKey).Count) { throw 'Existing NoraProxy registration on runner.' }
    if (@(Get-Process NoraProxy -ErrorAction SilentlyContinue).Count) { throw 'NoraProxy already running.' }

    $null = [IO.Directory]::CreateDirectory($temp)
    try {
        Invoke-WebRequest -Uri $url -OutFile $installer -TimeoutSec 120
        $hold = [NoraCaptureFile]::Open($installer, $false)
        try {
            $stream = [IO.FileStream]::new($hold, [IO.FileAccess]::Read)
            try {
                if ($stream.Length -ne $size -or (Get-Sha256 $stream) -cne $hash) { throw 'Archived installer identity mismatch.' }
                # Pinned historical setup has no [Run] section. No support for user arguments.
                $p = Start-Process -FilePath $installer -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART','/SP-') -PassThru
                try {
                    if (-not $p.WaitForExit(300000)) { throw 'Installer timed out; discard VM.' }
                    if ($p.ExitCode -ne 0) { throw "Installer exit $($p.ExitCode)." }
                } finally { $p.Dispose() }
            } finally { $stream.Dispose() }
        } finally { $hold.Dispose() }
    } finally {
        # The installed fixture is removed only by disposable runner teardown.
        # Do not execute legacy uninstallers or recursively remove directories/registry.
        [IO.File]::Delete($installer)
        [IO.Directory]::Delete($temp, $false)
    }
    if (@(Get-Process NoraProxy -ErrorAction SilentlyContinue).Count) { throw 'Unexpected desktop launch.' }

    $registered = @(Get-ProductRegistrations $reg64)
    if ($registered.Count -ne 1 -or $registered[0] -ine $leaf -or
        @(Get-ProductRegistrations $reg32).Count -or @(Get-ProductRegistrations $userKey).Count) {
        throw 'Official installer did not corroborate the one expected AppId in HKLM64.'
    }
    $registryPath = $keyPath + '\' + $registered[0]
    $key = $reg64.OpenSubKey($registryPath)
    try {
        $fields = [ordered] @{}
        foreach ($field in @('DisplayName','DisplayVersion','Publisher','InstallLocation','UninstallString')) {
            if ($key.GetValueKind($field) -ne [Microsoft.Win32.RegistryValueKind]::String) { throw "Unexpected type for $field." }
            $fields[$field] = [string] $key.GetValue($field)
            if ([string]::IsNullOrWhiteSpace($fields[$field])) { throw "Empty value for $field." }
        }
        if ($fields.DisplayVersion -cne $BaselineVersion -or
            $fields.InstallLocation.TrimEnd('\') -ine (Join-Path $root 'TunnelRuntime')) { throw 'Unexpected install version or path.' }
    } finally { $key.Dispose() }
    $parent = [NoraCaptureFile]::Open($programFiles, $true)
    try { Read-Tree $root '' } finally { $parent.Dispose() }
    if (-not $inventory.ContainsKey('Desktop/NoraProxy.exe') -or -not $inventory.ContainsKey('TunnelRuntime/unins000.exe')) {
        throw 'This capture is not the combined installation.'
    }
    $capture = [ordered] @{ schema = 1; release = [ordered] @{ tag = "windows-preview-v$BaselineVersion"; assetId = $pin.assetId
            url = $url; size = $size; sha256 = $hash }
        registration = [ordered] @{ hive = 'HKLM'; view = 64; appId = $appId; key = $registryPath; values = $fields }
        inventory = @($inventory.Values | ForEach-Object { $_ }) }
    $nl = [string][char]10
    $json = (ConvertTo-Json -InputObject $capture -Depth 7).Replace(([string][char]13 + $nl), $nl)
    [IO.File]::WriteAllText($output, ($json + $nl), [Text.UTF8Encoding]::new($false))
    Write-Host "Capture complete: $output. Discard the VM; do not invoke the legacy uninstaller."
} finally {
    $reg32.Dispose()
    $reg64.Dispose()
}
