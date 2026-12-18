$ErrorActionPreference = 'Stop'
$builder = Join-Path $PSScriptRoot New-NoraWindowsStablePayloadManifest.ps1
$root = Join-Path ([IO.Path]::GetTempPath()) "nora-payload-$([Guid]::NewGuid().ToString('N'))"
$app = 'Desktop/NoraProxy.exe'
$broker = 'TunnelRuntime/NoraProxy.TunnelBroker.exe'
$normal = @($broker, $app)
function Reject([scriptblock]$Run, [string]$Expected) {
    try { & $Run | Out-Null }
    catch {
        if ($_.Exception.Message -notlike "*$Expected*") { throw }
        return
    }
    throw "Expected rejection: $Expected."
}
try {
    [IO.Directory]::CreateDirectory((Join-Path $root Desktop)) | Out-Null
    [IO.Directory]::CreateDirectory((Join-Path $root TunnelRuntime)) | Out-Null
    $appFile = Join-Path $root $app
    $brokerFile = Join-Path $root $broker
    [IO.File]::WriteAllBytes($appFile, [byte[]]@(1, 2, 3))
    [IO.File]::WriteAllBytes($brokerFile, [byte[]]@(2, 1, 3))
    $json = & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles $normal
    $repeat = & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles @($app, $broker)
    $manifest = $json | ConvertFrom-Json
    if ($json -cne $repeat -or $manifest.Schema -cne 'noraproxy-windows-stable-payload-v1' -or
        $manifest.UpgradeCode -cne 'EB39AB03-CA2E-4408-8C09-21B4F3CECF22' -or
        $manifest.ProductVersion -cne '1.2.3' -or $manifest.Files.Count -ne 2 -or
        $manifest.Files[0].Path -cne $app -or $manifest.Files[0].Bytes -ne 3 -or
        $manifest.Files[0].Sha256 -cne '039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81' -or
        $json.Contains($root)) { throw 'Invalid deterministic stable payload manifest.' }

    Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles ($normal + 'desktop/NORAPROXY.EXE') } 'payload path'
    Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles ($normal + 'Desktop/NORAPROXY.EXE') } 'Duplicate'
    foreach ($path in @('Desktop/../secret.exe', 'Desktop/a.dll:ads', 'Desktop/NUL.dll', 'Desktop/file.',
            'Desktop/dir/name ', 'Desktop/a\b.dll', 'Desktop/NoraProxy.exe/x')) {
        Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles ($normal + $path) } 'path'
    }
    Reject { & $builder -StageRoot $root -ProductVersion 256.2.3 -ExpectedFiles $normal } 'product version'
    Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles ($normal + 'Desktop/Missing.dll') } 'missing'
    [IO.File]::WriteAllBytes((Join-Path $root 'Desktop/unexpected.exe'), [byte[]]@(1))
    Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles $normal } 'Unexpected'
    Remove-Item -LiteralPath (Join-Path $root 'Desktop/unexpected.exe')
    if (!$IsWindows) {
        $link = Join-Path $root 'Desktop/linked.exe'
        [IO.File]::CreateSymbolicLink($link, $appFile) | Out-Null
        Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles ($normal + 'Desktop/linked.exe') } 'Linked'
        Remove-Item -LiteralPath $link
        $backslash = Join-Path $root 'Desktop' | ForEach-Object { [IO.Path]::Combine($_, 'a\b.dll') }
        [IO.File]::WriteAllBytes($backslash, [byte[]]@(1))
        Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles $normal } 'path'
        [IO.File]::Delete($backslash)
    }
    [IO.File]::WriteAllBytes($appFile, [byte[]]@())
    Reject { & $builder -StageRoot $root -ProductVersion 1.2.3 -ExpectedFiles $normal } 'file size'
}
finally {
    if ([IO.Directory]::Exists($root)) { [IO.Directory]::Delete($root, $true) }
}
Write-Host 'PASS: stable payload determinism, SHA-256, version, allowlist, path and link guards.'
