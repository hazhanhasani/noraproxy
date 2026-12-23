function Stage-UnsignedPreviewCandidate([string] $setup, [string] $beforeHash, [string] $stage, [string] $name, [ValidateSet("0.2.5", "0.2.6", "0.2.7")][string] $candidateVersion = "0.2.5") {
    if ($name -cnotin @("NoraProxy-Setup-$candidateVersion-win-x64.exe", "NoraProxy-Xray-Setup-$candidateVersion-win-x64.exe") -or
        [IO.Path]::GetFileName($setup) -cne $name -or $beforeHash -cnotmatch '^[A-F0-9]{64}$') {
        throw 'Unexpected release candidate name or original digest.'
    }
    if ((Get-FileHash -LiteralPath $setup).Hash -cne $beforeHash -or
        (Get-AuthenticodeSignature -LiteralPath $setup).Status -ne 'NotSigned') {
        throw 'Candidate changed during acceptance or is not the expected unsigned Preview.'
    }
    $null = New-Item -ItemType Directory -Path $stage
    $copy = Join-Path $stage $name
    [IO.File]::Copy($setup, $copy)
    if ((Get-FileHash -LiteralPath $copy).Hash -cne $beforeHash) { throw 'Staged copy mismatch.' }
    [IO.File]::WriteAllText("$copy.sha256", ($beforeHash.ToLowerInvariant() + "  $name" + [char]10), [Text.UTF8Encoding]::new($false))
    "sha256=$($beforeHash.ToLowerInvariant())" | Out-File -LiteralPath $env:GITHUB_OUTPUT -Append -Encoding utf8
}
