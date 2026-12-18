$ErrorActionPreference = 'Stop'
$gate = Join-Path $PSScriptRoot Resolve-NoraWindowsStableCandidate.ps1
$id = '3871465c-42a0-4974-a7c1-b637e16da425'
$settings = @{
    NORA_SIGN_ENDPOINT = 'https://eus.codesigning.azure.net/'
    NORA_SIGN_ACCOUNT = 'test-account'
    NORA_SIGN_CERTIFICATE_PROFILE = 'test-profile'
    NORA_SIGN_PUBLISHER_SUBJECT = 'CN=Nora Test, O=Nora Test'
    NORA_AZURE_CLIENT_ID = $id
    NORA_AZURE_TENANT_ID = $id
    NORA_AZURE_SUBSCRIPTION_ID = $id
}
$prior = @{}
foreach ($name in $settings.Keys) {
    $prior[$name] = [Environment]::GetEnvironmentVariable($name)
    [Environment]::SetEnvironmentVariable($name, $settings[$name])
}
function Assert-Rejected([scriptblock]$Action, [string]$Expected) {
    try { & $Action | Out-Null }
    catch {
        if ($_.Exception.Message -notlike "*$Expected*") { throw }
        return
    }
    throw "Expected rejection: $Expected."
}
try {
    $release = & $gate -EnableStableCandidate -Version '1.2.4' -PreviousStableTag 'windows-v1.2.3'
    if ($release.Tag -cne 'windows-v1.2.4' -or $release.ProductVersion -cne '1.2.4' -or
        $release.ReleaseAsset -cne 'NoraProxy-Windows-Setup-1.2.4-win-x64.exe' -or
        $release.ChecksumAsset -cne 'NoraProxy-Windows-Setup-1.2.4-win-x64.exe.sha256' -or
        $release.UpgradeCode -cne 'EB39AB03-CA2E-4408-8C09-21B4F3CECF22' -or
        ($release | ConvertTo-Json -Compress) -match 'test-account|test-profile|3871465c|Nora Test') {
        throw 'Invalid or non-redacted release metadata.'
    }
    & $gate -EnableStableCandidate -Version '255.255.65535' -FirstStableCandidate | Out-Null
    Assert-Rejected { & $gate -EnableStableCandidate:$false -Version '1.2.4' } 'explicitly enabled'
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' } 'previous stable tag'
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -FirstStableCandidate -PreviousStableTag 'windows-v1.2.3' } 'previous stable tag'
    foreach ($v in @('01.2.4','1.2.4.0','1.2.4-rc.1','0.0.0','256.0.1','1.256.1','1.2.65536')) {
        Assert-Rejected { & $gate -EnableStableCandidate -Version $v -FirstStableCandidate } 'version'
    }
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -PreviousStableTag 'windows-preview-v1.2.3' } 'namespace'
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -PreviousStableTag 'windows-v1.2.4' } 'newer'
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -PreviousStableTag 'windows-v2.0.0' } 'newer'
    foreach ($value in @('https://evil.example', 'https://eus.codesigning.azure.net.evil.example',
            'https://name@eus.codesigning.azure.net', 'https://eus.codesigning.azure.net/?x=y',
            'https://eus.codesigning.azure.net:444/', 'https://eus.codesigning.azure.net/sign',
            'http://eus.codesigning.azure.net/')) {
        $env:NORA_SIGN_ENDPOINT = $value
        Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -FirstStableCandidate } 'endpoint'
    }
    $env:NORA_SIGN_ENDPOINT = $settings['NORA_SIGN_ENDPOINT']
    $env:NORA_SIGN_ACCOUNT = ''
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -FirstStableCandidate } 'NORA_SIGN_ACCOUNT'
    $env:NORA_SIGN_ACCOUNT = $settings['NORA_SIGN_ACCOUNT']
    $env:NORA_AZURE_CLIENT_ID = [guid]::Empty.ToString()
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -FirstStableCandidate } 'NORA_AZURE_CLIENT_ID'
    $env:NORA_AZURE_CLIENT_ID = $settings['NORA_AZURE_CLIENT_ID']
    $env:NORA_SIGN_PUBLISHER_SUBJECT = "CN=Nora" + [char]10 + "O=bad"
    Assert-Rejected { & $gate -EnableStableCandidate -Version '1.2.4' -FirstStableCandidate } 'NORA_SIGN_PUBLISHER_SUBJECT'
}
finally {
    foreach ($name in $prior.Keys) { [Environment]::SetEnvironmentVariable($name, $prior[$name]) }
}
Write-Host 'PASS: stable opt-in, release identity, MSI version bounds, downgrade, endpoint and signing input policy.'
