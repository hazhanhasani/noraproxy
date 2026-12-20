# Offline developer check only. Build the Windows tests first and supply the official ZIP.
param(
    [Parameter(Mandatory)] [string] $Archive
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'Use this fixture on disposable Windows x64 only.' }
if ([System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64') {
    throw 'The verified schema fixture expects Windows x64.'
}
$root = Join-Path ([System.IO.Path]::GetTempPath()) ('nora-sing-box-schema-' + [Guid]::NewGuid().ToString('N'))
$temp = [System.IO.Directory]::CreateDirectory($root)
$stream = $null
$zip = $null
try {
    # Authenticate the same live read handle subsequently used by the ZIP reader.
    $path = (Resolve-Path -LiteralPath $Archive).ProviderPath
    $stream = [System.IO.File]::Open($path, 'Open', 'Read', 'Read')
    $expected = 'd7511909646e200c4e37ca518755d9c111d890eb41db7314e88c92c5f8005a77'
    if ($stream.Length -gt 67108864 -or [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData($stream)) -ine $expected) {
        throw 'Official sing-box 1.14.10 Windows x64 archive SHA-256 mismatch.'
    }
    $stream.Position = 0
    $zip = [System.IO.Compression.ZipArchive]::new($stream, 'Read', $true)
    $entry = @($zip.Entries | Where-Object { $_.FullName -ceq 'sing-box-1.14.10-windows-amd64/sing-box.exe' })
    if ($entry.Count -ne 1 -or ($entry[0].Length -lt 1 -or $entry[0].Length -gt 536870912)) {
        throw 'Expected one bounded Windows x64 executable.'
    }
    $exe = Join-Path $temp.FullName 'sing-box.exe'
    $src = $entry[0].Open()
    try {
        $dst = [System.IO.File]::Open($exe, 'CreateNew', 'Write', 'None')
        try { $src.CopyTo($dst) } finally { $dst.Dispose() }
    } finally { $src.Dispose() }

    $project = Join-Path $PSScriptRoot '../desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj'
    $config = & dotnet run --no-build -c Release --project $project -- --sing-box-schema-fixture
    if ($LASTEXITCODE -ne 0 -or @($config).Count -ne 1) { throw 'Synthetic C# fixture unavailable; build tests in Release first.' }
    $json = Join-Path $temp.FullName 'synthetic-only.json'
    [System.IO.File]::WriteAllText($json, [string] $config, [System.Text.UTF8Encoding]::new($false))
    $version = & $exe version
    if ($LASTEXITCODE -ne 0 -or !($version -ccontains 'sing-box version 1.14.10') -or
        !($version -ccontains 'Revision: b6687472371b340a3eb800beeba34d899c5df659')) {
        throw 'Unexpected upstream version or revision.'
    }
    # check parses the synthetic configuration; it does not start a client or tunnel.
    & $exe check -c $json
    if ($LASTEXITCODE -ne 0) { throw 'Pinned sing-box rejected the synthetic Hysteria2 schema.' }
    Write-Output 'Pinned upstream schema check passed. No listener, tunnel or Windows routes created.'
} finally {
    if ($null -ne $zip) { $zip.Dispose() }
    if ($null -ne $stream) { $stream.Dispose() }
    Remove-Item -LiteralPath $temp.FullName -Recurse -Force
}
