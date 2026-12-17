$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or !$IsWindows) {
    throw 'Only a disposable hosted Windows runner may execute this fixture.'
}
# This is a filesystem test of text fixtures in a new private scratch directory.
# These directories and manifests are never trusted by the real broker/installer.
$root = Join-Path $env:RUNNER_TEMP ('nora-runtime-transaction-fixture-' + [Guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path $root -ErrorAction Stop)
$names = @(
    'NoraProxy.TunnelBroker.exe', 'nora-xray-helper.exe', 'wintun.dll',
    'notices/Modules.txt', 'notices/NoraProxy.txt', 'notices/Sources.txt',
    'notices/Wintun.txt', 'notices/Xray-Core.txt'
)
$curve = [Security.Cryptography.ECCurve+NamedCurves]::nistP256
$algorithm = [Security.Cryptography.HashAlgorithmName]::SHA256
$format = [Security.Cryptography.DSASignatureFormat]::IeeeP1363FixedFieldConcatenation
$signer = [Security.Cryptography.ECDsa]::Create($curve)
$impostor = [Security.Cryptography.ECDsa]::Create($curve)
$verifier = [Security.Cryptography.ECDsa]::Create()
# Independent fixture anchor: import only the fixture signer's public parameters.
$verifier.ImportParameters($signer.ExportParameters($false))
$encoding = [Text.UTF8Encoding]::new($false)
$reparse = [IO.FileAttributes]::ReparsePoint

function Digest([string]$text) {
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($text)))
}
function FixtureManifest([string]$version) {
    $expected = @{}
    foreach ($name in $names) { $expected[$name] = Digest "Nora fixture $version $name" }
    return $expected
}
function New-Fixture([string]$path, [string]$version) {
    [void](New-Item -ItemType Directory -Path $path -ErrorAction Stop)
    [void](New-Item -ItemType Directory -Path (Join-Path $path 'notices') -ErrorAction Stop)
    foreach ($name in $names) { [IO.File]::WriteAllText((Join-Path $path $name), "Nora fixture $version $name", $encoding) }
}
function Verified-Fixture([string]$path, [hashtable]$manifest) {
    if (!(Test-Path -LiteralPath $path -PathType Container)) { return $false }
    if (((Get-Item -LiteralPath $path -Force).Attributes -band $reparse) -ne 0) { return $false }
    $notices = Join-Path $path 'notices'
    if (!(Test-Path -LiteralPath $notices -PathType Container) -or
        ((Get-Item -LiteralPath $notices -Force).Attributes -band $reparse) -ne 0) { return $false }
    $entries = @(
        Get-ChildItem -LiteralPath $path -Force | Where-Object { $_.Name -cne 'notices' }
        Get-ChildItem -LiteralPath $notices -Force
    )
    if ($entries.Count -ne $manifest.Count) { return $false }
    foreach ($entry in $entries) {
        $name = [IO.Path]::GetRelativePath($path, $entry.FullName).Replace('\', '/')
        if ($entry.PSIsContainer -or ($entry.Attributes -band $reparse) -ne 0 -or $name -cnotin $names -or
            (Get-FileHash -LiteralPath $entry.FullName -Algorithm SHA256).Hash -cne $manifest[$name]) { return $false }
    }
    return $true
}
function Canonical-Manifest([string]$version, [hashtable]$manifest) {
    $lines = @('NORA-RUNTIME-MANIFEST-V1', 'channel=nora-runtime-review', 'architecture=win-x64', "version=$version")
    $lines += foreach ($name in $names) { "$name=$($manifest[$name])" }
    return ,($encoding.GetBytes(($lines -join "`n") + "`n"))
}
function Verify-StagedCandidate([string]$staged, [string]$installedVersion, [string]$candidateVersion,
    [hashtable]$expected, [byte[]]$message, [byte[]]$signature) {
    if ($installedVersion -cnotmatch '\A(?:0|[1-9][0-9]{0,8})\.[0-9]\.[0-9]\z' -or
        $candidateVersion -cnotmatch '\A(?:0|[1-9][0-9]{0,8})\.[0-9]\.[0-9]\z' -or
        [Version]$candidateVersion -le [Version]$installedVersion -or $message.Length -gt 4096 -or $signature.Length -ne 64) {
        return $false
    }
    [byte[]]$canonical = Canonical-Manifest $candidateVersion $expected
    if ([Convert]::ToHexString($canonical) -cne [Convert]::ToHexString($message) -or
        !$verifier.VerifyData($message, $signature, $algorithm, $format)) { return $false }
    return (Verified-Fixture $staged $expected)
}
function Set-Phase([string]$path, [string]$phase) {
    $temp = $path + '.next'
    [IO.File]::WriteAllText($temp, $phase, $encoding)
    [IO.File]::Move($temp, $path, $true)
}
function Restore-Fixture([string]$case, [hashtable]$previousManifest, [hashtable]$candidateManifest) {
    $current = Join-Path $case 'active'
    $backup = Join-Path $case 'previous'
    $rejected = Join-Path $case 'rejected'
    $journal = Join-Path $case 'journal.txt'
    $phase = [IO.File]::ReadAllText($journal, $encoding)
    if ($phase -notin @('prepared','candidate-active') -or !(Verified-Fixture $backup $previousManifest)) {
        throw 'Unknown journal or unverified backup: keep existing files, refuse recovery.'
    }
    if (Test-Path -LiteralPath $current) {
        if (!(Verified-Fixture $current $candidateManifest)) {
            throw 'Unexpected active files: keep both directories, refuse recovery.'
        }
        [IO.Directory]::Move($current, $rejected)
    }
    [IO.Directory]::Move($backup, $current)
    if (!(Verified-Fixture $current $previousManifest)) { throw 'Restored fixture failed byte verification.' }
    Set-Phase $journal 'restored'
}
try {
    $old = FixtureManifest '0.2.2'
    $next = FixtureManifest '0.2.3'
    [byte[]]$message = Canonical-Manifest '0.2.3' $next
    [byte[]]$signature = $signer.SignData($message, $algorithm, $format)
    [byte[]]$untrustedSignature = $impostor.SignData($message, $algorithm, $format)
    foreach ($scenario in @('wrong-signer','tampered-stage','completed','interrupted-after-backup','failed-readiness','unknown-active')) {
        $case = Join-Path $root $scenario
        [void](New-Item -ItemType Directory -Path $case)
        $current = Join-Path $case 'active'
        $staged = Join-Path $case 'staged'
        $backup = Join-Path $case 'previous'
        $journal = Join-Path $case 'journal.txt'
        New-Fixture $current '0.2.2'
        New-Fixture $staged '0.2.3'
        if ($scenario -ceq 'tampered-stage') {
            Add-Content -LiteralPath (Join-Path $staged $names[0]) -Value 'not expected'
        }
        $candidateSignature = if ($scenario -ceq 'wrong-signer') { $untrustedSignature } else { $signature }
        $verified = Verify-StagedCandidate $staged '0.2.2' '0.2.3' $next $message $candidateSignature
        if ($scenario -cin @('wrong-signer','tampered-stage')) {
            if ($verified -or !(Verified-Fixture $current $old) -or (Test-Path -LiteralPath $backup) -or
                (Test-Path -LiteralPath $journal)) {
                throw 'Untrusted candidate was not rejected before any journal or active move.'
            }
            continue
        }
        if (!$verified -or !(Verified-Fixture $current $old)) { throw 'Synthetic candidate or prior payload was not verified.' }
        Set-Phase $journal 'prepared'
        [IO.Directory]::Move($current, $backup)
        if ($scenario -ceq 'interrupted-after-backup') {
            Restore-Fixture $case $old $next
        } else {
            [IO.Directory]::Move($staged, $current)
            Set-Phase $journal 'candidate-active'
            if ($scenario -ceq 'completed') {
                if (!(Verified-Fixture $current $next) -or !(Verified-Fixture $backup $old)) { throw 'Promotion lost a verified payload.' }
                Set-Phase $journal 'committed'
                continue
            }
            if ($scenario -ceq 'unknown-active') {
                Add-Content -LiteralPath (Join-Path $current $names[0]) -Value 'unknown content'
                $blocked = $false
                try { Restore-Fixture $case $old $next }
                catch { if ($_.Exception.Message -like 'Unexpected active files:*') { $blocked = $true } else { throw } }
                if (!$blocked -or !(Verified-Fixture $backup $old) -or (Test-Path -LiteralPath (Join-Path $case 'rejected'))) {
                    throw 'Ambiguous recovery must protect both the unknown directory and the known backup.'
                }
                continue
            }
            Restore-Fixture $case $old $next
            if (!(Verified-Fixture (Join-Path $case 'rejected') $next)) { throw 'Rollback lost the candidate fixture.' }
        }
        if (!(Verified-Fixture $current $old) -or [IO.File]::ReadAllText($journal, $encoding) -cne 'restored') {
            throw 'Rollback did not restore the previous fixture and journal state.'
        }
    }
    Write-Host 'Synthetic runtime filesystem under exclusive barrier: independent P-256 signer and hash gate, successful stage/promotion, interruption/recovery, readiness rollback, and ambiguous-state refusal verified.'
} finally {
    $verifier.Dispose()
    $impostor.Dispose()
    $signer.Dispose()
    # Delete only this run's generated scratch fixture; never a requested/user path.
    Remove-Item -LiteralPath $root -Recurse -Force
}
