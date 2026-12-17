$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or !$IsWindows) {
    throw 'Only a disposable hosted Windows runner may execute this fixture.'
}
# This is a filesystem test of text fixtures in a new private scratch directory.
# These directories and manifests are never trusted by the real broker/installer.
$root = Join-Path $env:RUNNER_TEMP ('nora-runtime-transaction-fixture-' + [Guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path $root -ErrorAction Stop)
$names = @('broker.fixture.txt', 'helper.fixture.txt', 'driver.fixture.txt')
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
    foreach ($name in $names) { [IO.File]::WriteAllText((Join-Path $path $name), "Nora fixture $version $name", $encoding) }
}
function Verified-Fixture([string]$path, [hashtable]$manifest) {
    if (!(Test-Path -LiteralPath $path -PathType Container)) { return $false }
    if (((Get-Item -LiteralPath $path -Force).Attributes -band $reparse) -ne 0) { return $false }
    $entries = @(Get-ChildItem -LiteralPath $path -Force)
    if ($entries.Count -ne $manifest.Count) { return $false }
    foreach ($entry in $entries) {
        if ($entry.PSIsContainer -or ($entry.Attributes -band $reparse) -ne 0 -or !$manifest.ContainsKey($entry.Name) -or
            (Get-FileHash -LiteralPath $entry.FullName -Algorithm SHA256).Hash -cne $manifest[$entry.Name]) { return $false }
    }
    return $true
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
    foreach ($scenario in @('tampered-stage','completed','interrupted-after-backup','failed-readiness','unknown-active')) {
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
            if ((Verified-Fixture $staged $next) -or !(Verified-Fixture $current $old) -or (Test-Path -LiteralPath $backup)) {
                throw 'Staged mismatch was not rejected before any active move.'
            }
            continue
        }
        if (!(Verified-Fixture $current $old) -or !(Verified-Fixture $staged $next)) { throw 'Synthetic payload mismatch.' }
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
    Write-Host 'Synthetic runtime filesystem: hash gate, successful stage/promotion, interruption/recovery, readiness rollback, and ambiguous-state refusal verified.'
} finally {
    # Delete only this run's generated scratch fixture; never a requested/user path.
    Remove-Item -LiteralPath $root -Recurse -Force
}
