[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$StageRoot,
    [Parameter(Mandatory)][version]$ProductVersion,
    [Parameter(Mandatory)][string[]]$ExpectedFiles
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ($ProductVersion.Revision -ge 0 -or $ProductVersion.Build -lt 0 -or
    $ProductVersion.Major -gt 255 -or $ProductVersion.Minor -gt 255 -or
    $ProductVersion.Build -gt 65535 -or $ProductVersion -eq [version]'0.0.0') {
    throw 'Invalid stable MSI product version.'
}
if ($ExpectedFiles.Count -lt 2 -or $ExpectedFiles.Count -gt 512) { throw 'Invalid payload inventory size.' }

function Assert-CanonicalPayloadPath([string]$Path) {
    if ($Path.Length -gt 180 -or $Path -cnotmatch '\A(?:Desktop|TunnelRuntime)(?:/[A-Za-z0-9_][A-Za-z0-9_. -]{0,79})+\z') {
        throw 'Invalid stable payload path.'
    }
    foreach ($segment in $Path.Split('/')) {
        if ($segment.EndsWith('.') -or $segment.EndsWith(' ') -or
            $segment -match '\A(?:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(?:\z|\.)') {
            throw 'Windows reserved payload path.'
        }
    }
}
$expected = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::OrdinalIgnoreCase)
$expectedDirs = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($path in $ExpectedFiles) {
    Assert-CanonicalPayloadPath $path
    if (!$expected.TryAdd($path, $path)) { throw 'Duplicate Windows payload path.' }
    $parent = $path
    while (($index = $parent.LastIndexOf('/')) -ge 0) {
        $parent = $parent.Substring(0, $index)
        if (!$expectedDirs.TryAdd($parent, $parent) -and $expectedDirs[$parent] -cne $parent) {
            throw 'Conflicting Windows payload directory casing.'
        }
    }
}
foreach ($path in $expected.Keys) {
    if ($expectedDirs.ContainsKey($path)) { throw 'A payload path cannot be both a file and a directory.' }
}
foreach ($required in @('Desktop/NoraProxy.exe', 'TunnelRuntime/NoraProxy.TunnelBroker.exe')) {
    if (!$expected.ContainsKey($required) -or $expected[$required] -cne $required) {
        throw 'Missing canonical stable application or broker.'
    }
}

$root = Get-Item -LiteralPath $StageRoot -Force
if ($root -isnot [IO.DirectoryInfo]) { throw 'Stable staging root must be a filesystem directory.' }
for ($dir = $root; $null -ne $dir; $dir = $dir.Parent) {
    if (($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) { throw 'Linked payload staging is not allowed.' }
}

$found = [Collections.Generic.Dictionary[string,IO.FileInfo]]::new([StringComparer]::OrdinalIgnoreCase)
$pending = [Collections.Generic.Stack[IO.DirectoryInfo]]::new()
$pending.Push($root)
while ($pending.Count -gt 0) {
    $directory = $pending.Pop()
    foreach ($entry in $directory.EnumerateFileSystemInfos()) {
        if (($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) { throw 'Linked stable payload entry.' }
        $relative = [IO.Path]::GetRelativePath($root.FullName, $entry.FullName)
        # On Unix a literal backslash is not a directory separator and must be rejected.
        if ([IO.Path]::DirectorySeparatorChar -eq '\') { $relative = $relative.Replace('\', '/') }
        if ($entry -isnot [IO.DirectoryInfo] -or $relative -cnotin @('Desktop', 'TunnelRuntime')) {
            Assert-CanonicalPayloadPath $relative
        }
        if ($entry -is [IO.DirectoryInfo]) {
            if (!$expectedDirs.ContainsKey($relative) -or $expectedDirs[$relative] -cne $relative) {
                throw 'Unexpected stable payload directory.'
            }
            $pending.Push($entry)
        }
        elseif ($entry -isnot [IO.FileInfo] -or !$expected.ContainsKey($relative) -or
                $expected[$relative] -cne $relative -or !$found.TryAdd($relative, $entry)) {
            throw 'Unexpected or aliased stable payload file.'
        }
    }
}
if ($found.Count -ne $expected.Count) { throw 'Expected stable payload files are missing.' }

[string[]]$paths = @($expected.Values)
[Array]::Sort($paths, [StringComparer]::Ordinal)
$entries = foreach ($path in $paths) {
    $file = $found[$path]
    # The protected build owns and freezes the stage; these shared-read handles
    # prevent other Windows processes changing/deleting a file during its hash.
    $stream = [IO.File]::Open($file.FullName, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read)
    try {
        $length = $stream.Length
        if ($length -le 0 -or $length -gt 536870912) { throw 'Invalid stable payload file size.' }
        $digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream)).ToLowerInvariant()
        [ordered]@{ Path = $path; Bytes = $length; Sha256 = $digest }
    }
    finally { $stream.Dispose() }
}
[ordered]@{
    Schema = 'noraproxy-windows-stable-payload-v1'
    UpgradeCode = 'EB39AB03-CA2E-4408-8C09-21B4F3CECF22'
    ProductVersion = $ProductVersion.ToString()
    Files = @($entries)
} | ConvertTo-Json -Depth 4 -Compress
