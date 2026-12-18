param(
    [Parameter(Mandatory)][string] $Runtime,
    [Parameter(Mandatory)][string] $Broker,
    [string] $PriorArchive,
    [long] $PriorArtifactId = 0
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!$IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or
    $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or ![Environment]::Is64BitProcess -or
    $env:PROCESSOR_ARCHITECTURE -cne 'AMD64') {
    throw 'The combined Review upgrade test is permitted on a disposable hosted Windows x64 runner only.'
}
if ([string]::IsNullOrWhiteSpace($PriorArchive) -ne ($PriorArtifactId -eq 0)) {
    throw 'An exact previous archive requires its recognized artifact ID.'
}
$useHistorical = $PriorArtifactId -ne 0
$oldVersion = '0.2.2' 
$nextVersion = '0.2.3'
$root = Join-Path ([Environment]::GetFolderPath('ProgramFiles')) 'NoraProxy'
$reg = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}_is1'
$profileFile = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'NoraProxy\profiles.dpapi'
$testDir = Join-Path $env:RUNNER_TEMP 'nora-review-upgrade-fixture'
$source = 'desktop/windows/installer/review-upgrade'
$project = 'desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj'
$testProject = 'desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj'
foreach ($path in @($root, $reg, $profileFile, $testDir)) {
    if (Test-Path -LiteralPath $path) { throw 'Unexpected pre-existing state: test refuses to proceed.' }
}
$null = New-Item -ItemType Directory -Path $testDir
$oldDesktop = Join-Path $testDir 'previous-desktop'
$nextDesktop = Join-Path $testDir 'next-desktop'
$previousDir = Join-Path $testDir 'previous-setup'
$nextDir = Join-Path $testDir 'next-setup'
$guardDir = Join-Path $testDir 'guard'
$null = New-Item -ItemType Directory -Path $previousDir, $nextDir, $guardDir
$options = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
$desktop = Join-Path $root 'Desktop\NoraProxy.exe'
$brokerExe = Join-Path $root 'TunnelRuntime\NoraProxy.TunnelBroker.exe'
$uninstaller = Join-Path $root 'TunnelRuntime\unins000.exe'

function Invoke-Setup([string] $Path, [string] $Label, [bool] $ShouldInstall) {
    $trace = Join-Path $testDir "$Label.log"
    $process = Start-Process -FilePath $Path -ArgumentList ($options + ('/LOG="' + $trace + '"')) -PassThru
    try {
        if (!$process.WaitForExit(90000)) {
            $process.Kill($true)
            throw "Setup fixture timed out: $Label"
        }
        if (($process.ExitCode -eq 0) -ne $ShouldInstall) {
            if (Test-Path -LiteralPath $trace) { Get-Content -LiteralPath $trace -Tail 35 | Out-Host }
            throw "Unexpected setup result: $Label ($($process.ExitCode))"
        }
        Write-Host "Review setup fixture passed: $Label ($($process.ExitCode))"
    } finally { $process.Dispose() }
}
function Set-FixtureRegistrationDacl([string] $Sddl) {
    $subKey = $reg.Substring('HKLM:\'.Length)
    $base = [Microsoft.Win32.RegistryKey]::OpenBaseKey(
        [Microsoft.Win32.RegistryHive]::LocalMachine, [Microsoft.Win32.RegistryView]::Registry64)
    try {
        $rights = [System.Security.AccessControl.RegistryRights]::ChangePermissions -bor
            [System.Security.AccessControl.RegistryRights]::ReadPermissions
        $target = $base.OpenSubKey($subKey, [Microsoft.Win32.RegistryKeyPermissionCheck]::ReadWriteSubTree, $rights)
        if ($null -eq $target) { throw 'The previously verified fixture registration disappeared.' }
        try {
            $descriptor = [System.Security.AccessControl.RegistrySecurity]::new()
            $descriptor.SetSecurityDescriptorSddlForm($Sddl, [System.Security.AccessControl.AccessControlSections]::Access)
            [Microsoft.Win32.RegistryAclExtensions]::SetAccessControl($target, $descriptor)
        } finally { $target.Dispose() }
    } finally { $base.Dispose() }
}
function Assert-PriorApp {
    if ((Get-FileHash -LiteralPath $desktop).Hash -cne $previousAppHash -or
        (Get-ItemPropertyValue -Path $reg -Name DisplayVersion) -cne $oldVersion) {
        throw 'A refused attempt changed the previous app or its registration.'
    }
}

$priorInstalled = $false
$profileCreated = $false
try {
    if ($useHistorical) {
        $exactOld = (python (Join-Path $source 'pinned_review_archive.py') $PriorArtifactId $PriorArchive (Join-Path $previousDir 'verified'))
        # Only the vetted repository artifact is executed on this disposable machine.
        Invoke-Setup $exactOld 'exact-pinned-historical-install' $true
        $priorInstalled = $true
        $previousAppHash = (Get-FileHash -LiteralPath $desktop).Hash
        Assert-PriorApp
    } else {
        dotnet publish $project -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true "-p:Version=$oldVersion" -o $oldDesktop
        $previousAppHash = (Get-FileHash (Join-Path $oldDesktop 'NoraProxy.exe')).Hash
    }
    dotnet publish $project -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true "-p:Version=$nextVersion" -o $nextDesktop
    $nextAppHash = (Get-FileHash (Join-Path $nextDesktop 'NoraProxy.exe')).Hash
    if ($previousAppHash -ceq $nextAppHash) { throw 'Versioned previous and candidate applications must be distinct.' }

    $entries = [ordered]@{}
    function Add-PinnedFile([string] $Relative, [string] $Path) {
        if ($Relative -cnotmatch '^(Desktop|TunnelRuntime)\\[A-Za-z0-9._ \\-]+$' -or
            $entries.Contains($Relative) -or !(Test-Path -LiteralPath $Path -PathType Leaf)) {
            throw 'Prior review staged inventory invalid.'
        }
        $entries.Add($Relative, (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant())
    }
    if ($useHistorical) {
        Get-ChildItem -LiteralPath $root -Recurse -File | ForEach-Object {
            $relative = [IO.Path]::GetRelativePath($root, $_.FullName)
            if ($relative -in @('TunnelRuntime\unins000.exe', 'TunnelRuntime\unins000.dat')) { return }
            if ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected link in archived installer fixture.' }
            Add-PinnedFile $relative $_.FullName
        }
    } else {
    Get-ChildItem -LiteralPath $oldDesktop -Recurse -File |
        Where-Object Extension -NE '.pdb' | ForEach-Object {
            Add-PinnedFile ('Desktop\' + [IO.Path]::GetRelativePath($oldDesktop, $_.FullName)) $_.FullName
        }
    $names = @('nora-xray-helper.exe', 'wintun.dll')
    foreach ($name in $names) { Add-PinnedFile ('TunnelRuntime\' + $name) (Join-Path $Runtime $name) }
    Add-PinnedFile 'TunnelRuntime\NoraProxy.TunnelBroker.exe' (Join-Path $Broker 'NoraProxy.TunnelBroker.exe')
    $notice = Join-Path $Runtime 'notices'
    Get-ChildItem -LiteralPath $notice -File | ForEach-Object {
        Add-PinnedFile ('TunnelRuntime\notices\' + $_.Name) $_.FullName
    }
    }
    if ($entries.Count -lt 6) { throw 'Incomplete previous package inventory.' }
    $lines = @('#pragma once', '#include <array>', '#include <utility>', 'namespace nora {',
        ('inline constexpr auto kPreviousReviewVersion = L"{0}";' -f $oldVersion),
        ('inline constexpr auto kNextReviewVersion = L"{0}";' -f $nextVersion),
        ('inline constexpr std::array<std::pair<const wchar_t*, const wchar_t*>, {0}> kPreviousReviewFiles{{{{' -f $entries.Count))
    foreach ($entry in $entries.GetEnumerator()) {
        $escaped = $entry.Key.Replace('\', '\\')
        $lines += ('    {{L"{0}", L"{1}"}},' -f $escaped, $entry.Value)
    }
    $lines += '}};', '}'
    $lines | Set-Content -Encoding ascii (Join-Path $guardDir 'review-ownership.generated.hpp')

    $vswhere = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Microsoft Visual Studio\Installer\vswhere.exe'
    $vs = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
    if (!$vs) { throw 'Windows C++ toolchain not available.' }
    Import-Module (Join-Path $vs 'Common7\Tools\Microsoft.VisualStudio.DevShell.dll')
    Enter-VsDevShell -VsInstallPath $vs -SkipAutomaticLocation -DevCmdArguments '-arch=x64 -host_arch=x64'
    $guard = Join-Path $guardDir 'nora-review-upgrade-guard.exe'
    $policyTest = Join-Path $guardDir 'nora-review-upgrade-policy-test.exe'
    Push-Location $guardDir
    try {
        $source = Join-Path $env:GITHUB_WORKSPACE $source
        cl.exe /nologo /std:c++20 /EHsc /MT /W4 /WX "/Fe:$policyTest" (Join-Path $source 'policy_test.cpp')
        & $policyTest
        $cl = @('/nologo', '/std:c++20', '/EHsc', '/MT', '/W4', '/WX', '/guard:cf',
            "/I$guardDir", "/Fe:$guard", (Join-Path $source 'guard.cpp'), '/link', '/DYNAMICBASE',
            '/NXCOMPAT', 'advapi32.lib', 'bcrypt.lib', 'ole32.lib', 'shell32.lib', 'uuid.lib')
        cl.exe @cl
    } finally { Pop-Location }

    $iscc = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 6\ISCC.exe'
    if (!(Test-Path -LiteralPath $iscc)) { throw 'The baseline Review integration must stage Inno Setup first.' }
    $setupName = 'NoraProxy-Xray-Combined-Review-win-x64.exe'
    $iss = 'desktop/windows/installer/NoraTunnelRuntime.iss'
    $guardHash = (Get-FileHash -LiteralPath $guard -Algorithm SHA256).Hash.ToLowerInvariant()
    $common = @("/DRuntimeSource=$Runtime", "/DBrokerSource=$Broker")
    if (!$useHistorical) {
        & $iscc @common "/DDesktopSource=$oldDesktop" "/DOutputPath=$previousDir" "/DNoraReviewVersion=$oldVersion" $iss
    }
    $upgradeDefines = @("/DPreviousReviewVersion=$oldVersion", "/DNoraReviewUpgradeGuard=$guard",
        "/DNoraReviewUpgradeGuardSha256=$guardHash")
    & $iscc @common @upgradeDefines "/DDesktopSource=$nextDesktop" "/DOutputPath=$nextDir" "/DNoraReviewVersion=$nextVersion" $iss
    $priorSetup = Join-Path $previousDir $setupName
    $nextSetup = Join-Path $nextDir $setupName
    if (!$useHistorical) {
        $null = New-Item -ItemType Directory -Path $root
        $sentinel = Join-Path $root 'unowned-fixture.txt'
        'synthetic foreign root' | Set-Content -LiteralPath $sentinel
        try {
            Invoke-Setup $nextSetup 'foreign-unregistered-root-refused' $false
            if ((Get-Content -LiteralPath $sentinel -Raw).Trim() -cne 'synthetic foreign root') {
                throw 'The foreign root was changed.'
            }
        } finally {
            Remove-Item -LiteralPath $sentinel
            [IO.Directory]::Delete($root)
        }

        Invoke-Setup $priorSetup 'valid-previous-install' $true
        $priorInstalled = $true
    }
    Assert-PriorApp
    $registered = Get-ItemProperty -LiteralPath $reg
    $regAcl = Get-Acl -LiteralPath $reg
    $access = [System.Security.AccessControl.AccessControlSections]::Access
    $priorDacl = $regAcl.GetSecurityDescriptorSddlForm($access)
    $parentDacl = (Get-Acl -LiteralPath (Split-Path -Parent $reg)).GetSecurityDescriptorSddlForm($access)
    $owner = $regAcl.GetOwner([System.Security.Principal.SecurityIdentifier]).Value
    $trustedRegistryOwner = $owner -in @('S-1-5-18', 'S-1-5-32-544', 'S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464')
    $writeMask = 0xD0026
    $unknownWrites = @($regAcl.GetAccessRules($true, $true, [System.Security.Principal.SecurityIdentifier]) | Where-Object {
        $_.AccessControlType -eq 'Allow' -and ((([int]$_.RegistryRights) -band $writeMask) -ne 0) -and
        (($_.PropagationFlags -band [System.Security.AccessControl.PropagationFlags]::InheritOnly) -eq 0) -and
        $_.IdentityReference.Value -notin @('S-1-5-18', 'S-1-5-32-544', 'S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464')
    })
    $expectedCommand = '"' + $uninstaller + '"'
    $expectedLocation = Join-Path $root 'TunnelRuntime'
    $commandMatch = $registered.UninstallString -ieq $expectedCommand
    $locationMatch = $registered.InstallLocation.TrimEnd([char]92) -ieq $expectedLocation
    Write-Host "Previous registration (redacted): expected owner=$trustedRegistryOwner non-system write grants=$($unknownWrites.Count) location=$locationMatch uninstaller=$commandMatch publisher=$($registered.Publisher -ceq 'NoraProxy') display-name=$($registered.DisplayName.StartsWith('NoraProxy with Xray (Review)'))"
    $ErrorActionPreferenceBeforeGuard = $PSNativeCommandUseErrorActionPreference
    try {
        $PSNativeCommandUseErrorActionPreference = $false
        & $guard $root $oldVersion $nextVersion verify
        if ($LASTEXITCODE -ne 0) { throw "Read-only verification of the known previous installation refused at stage $LASTEXITCODE." }
    } finally { $PSNativeCommandUseErrorActionPreference = $ErrorActionPreferenceBeforeGuard }
    if ((Get-Acl -LiteralPath $reg).GetSecurityDescriptorSddlForm($access) -cne $priorDacl) {
        throw 'Read-only prior verification modified registry permissions.'
    }
    dotnet run --project $testProject -c Release -- --review-upgrade-profile seed
    $profileCreated = $true
    $profileHash = (Get-FileHash -LiteralPath $profileFile).Hash

    Set-ItemProperty -LiteralPath $reg -Name DisplayVersion -Value '0.2.1'
    try { Invoke-Setup $nextSetup 'unrecognized-registered-version-refused' $false }
    finally { Set-ItemProperty -LiteralPath $reg -Name DisplayVersion -Value $oldVersion }
    Assert-PriorApp

    $knownBroker = [IO.File]::ReadAllBytes($brokerExe)
    try {
        $changed = $knownBroker.Clone()
        $changed[0] = $changed[0] -bxor 1
        [IO.File]::WriteAllBytes($brokerExe, $changed)
        Invoke-Setup $nextSetup 'changed-sha256-refused' $false
        if ((Get-FileHash -LiteralPath $brokerExe).Hash.ToLowerInvariant() -ceq $entries['TunnelRuntime\NoraProxy.TunnelBroker.exe']) {
            throw 'A refusal unexpectedly restored/replaced the protected broker.'
        }
    } finally { [IO.File]::WriteAllBytes($brokerExe, $knownBroker) }
    Assert-PriorApp

    $oldAcl = Get-Acl -LiteralPath $brokerExe
    $writable = Get-Acl -LiteralPath $brokerExe
    $usersSid = [System.Security.Principal.SecurityIdentifier]::new('S-1-5-32-545')
    $rule = [System.Security.AccessControl.FileSystemAccessRule]::new(
        $usersSid, [System.Security.AccessControl.FileSystemRights]::Modify,
        [System.Security.AccessControl.AccessControlType]::Allow)
    $writable.AddAccessRule($rule)
    Set-Acl -LiteralPath $brokerExe -AclObject $writable
    try { Invoke-Setup $nextSetup 'user-writable-broker-refused' $false }
    finally { Set-Acl -LiteralPath $brokerExe -AclObject $oldAcl }
    Assert-PriorApp

    # Even a file link to identical expected bytes must never authorize replacement.
    $linkTarget = Join-Path $testDir 'same-previous-broker.exe'
    [IO.File]::WriteAllBytes($linkTarget, $knownBroker)
    [IO.File]::Delete($brokerExe)
    try {
        $null = New-Item -ItemType SymbolicLink -Path $brokerExe -Target $linkTarget
        Invoke-Setup $nextSetup 'reparse-to-identical-bytes-refused' $false
        if ((Get-Item -LiteralPath $brokerExe).LinkType -cne 'SymbolicLink' -or
            (Get-FileHash -LiteralPath $linkTarget).Hash.ToLowerInvariant() -cne $entries['TunnelRuntime\NoraProxy.TunnelBroker.exe']) {
            throw 'Rejected reparse fixture was changed.'
        }
    } finally {
        if (Test-Path -LiteralPath $brokerExe) { [IO.File]::Delete($brokerExe) }
        [IO.File]::WriteAllBytes($brokerExe, $knownBroker)
        Set-Acl -LiteralPath $brokerExe -AclObject $oldAcl
    }
    Assert-PriorApp

    # Explicit same-principal write is NOT the inherited Windows default and must stay refused.
    $explicitAcl = Get-Acl -LiteralPath $reg
    $terminalSid = [System.Security.Principal.SecurityIdentifier]::new('S-1-5-13')
    $terminalWrite = [System.Security.AccessControl.RegistryAccessRule]::new(
        $terminalSid, [System.Security.AccessControl.RegistryRights]::SetValue,
        [System.Security.AccessControl.AccessControlType]::Allow)
    $explicitAcl.AddAccessRule($terminalWrite)
    Set-FixtureRegistrationDacl ($explicitAcl.GetSecurityDescriptorSddlForm($access))
    try { Invoke-Setup $nextSetup 'explicit-terminal-registry-write-refused' $false }
    finally { Set-FixtureRegistrationDacl $priorDacl }
    Assert-PriorApp

    if ((Get-Acl -LiteralPath $reg).GetSecurityDescriptorSddlForm($access) -cne $priorDacl) {
        throw 'Rejected upgrade or fixture restoration changed old registration permissions.'
    }
    # Interrupt the process after the actual guarded preflight, without launching setup.
    # Prove the old registered product still works if only hardening had time to complete.
    $priorUninstallerHash = (Get-FileHash -LiteralPath $uninstaller).Hash
    try {
        & $guard $root $oldVersion $nextVersion prepare
        $now = Get-Acl -LiteralPath $reg
        if (!$now.AreAccessRulesProtected -or $now.GetSecurityDescriptorSddlForm($access) -ceq $priorDacl -or
            (Get-Acl -LiteralPath (Split-Path -Parent $reg)).GetSecurityDescriptorSddlForm($access) -cne $parentDacl -or
            (Get-FileHash -LiteralPath $uninstaller).Hash -cne $priorUninstallerHash -or
            (Get-FileHash -LiteralPath $profileFile).Hash -cne $profileHash) {
            throw 'Interrupted prepared upgrade changed anything outside the verified app-specific ACL, or left the legacy grant intact.'
        }
        Assert-PriorApp
        $priorBroker = Start-Process -FilePath $brokerExe -ArgumentList '--check-installed-runtime' -PassThru -Wait
        if ($priorBroker.ExitCode -ne 0) { throw 'Interrupted migration made previous broker unusable.' }
        Write-Host 'Interrupted-preflight fixture retained old registration, installer bytes, runtime and profiles.'
    } finally {
        # Disposable fixture only: replay the historical ACL for the full installer upgrade below.
        # The product deliberately never restores the old mutable grant.
        Set-FixtureRegistrationDacl $priorDacl
    }
    if ((Get-Acl -LiteralPath $reg).GetSecurityDescriptorSddlForm($access) -cne $priorDacl) {
        throw 'The subsequent end-to-end upgrade would not begin with the historical ACL.'
    }
    Invoke-Setup $nextSetup 'in-place-upgrade-no-uninstall' $true
    if ((Get-ItemPropertyValue -Path $reg -Name DisplayVersion) -cne $nextVersion -or
        (Get-FileHash -LiteralPath $desktop).Hash -cne $nextAppHash -or
        (Get-FileHash -LiteralPath $profileFile).Hash -cne $profileHash -or
        !(Test-Path -LiteralPath $uninstaller -PathType Leaf)) {
        throw 'The upgraded identity, new desktop, or exact encrypted profile data did not survive.'
    }
    dotnet run --project $testProject -c Release --no-build -- --review-upgrade-profile verify
    $brokerCheck = Start-Process -FilePath $brokerExe -ArgumentList '--check-installed-runtime' -PassThru -Wait
    if ($brokerCheck.ExitCode -ne 0) { throw 'The new installation did not retain the verified elevated broker.' }
    Invoke-Setup $nextSetup 'repeat-same-version-refused' $false
    if ((Get-ItemPropertyValue -Path $reg -Name DisplayVersion) -cne $nextVersion -or
        (Get-FileHash -LiteralPath $desktop).Hash -cne $nextAppHash -or
        (Get-FileHash -LiteralPath $profileFile).Hash -cne $profileHash) {
        throw 'Repeat install changed new registered version, content, or profile data.'
    }
} finally {
    if ($priorInstalled -and (Test-Path -LiteralPath $uninstaller -PathType Leaf)) {
        Invoke-Setup $uninstaller 'test-fixture-uninstall' $true
    }
    if ($profileCreated) {
        try {
            if ($profileHash -and (Get-FileHash -LiteralPath $profileFile).Hash -cne $profileHash) {
                throw 'Uninstall changed the Windows user profile ciphertext.'
            }
        } finally { Remove-Item -LiteralPath $profileFile }
    }
}
# Inno's launcher can return before the detached cleanup removes its protected executable.
# Match the bounded wait in the unchanged baseline installer smoke. Never clear the root
# or uninstall registration by hand; retained payloads remain a real test failure.
for ($i = 0; $i -lt 100 -and ((Test-Path -LiteralPath $root) -or (Test-Path -LiteralPath $reg)); $i++) {
    Start-Sleep -Milliseconds 250
}
$rootLeft = Test-Path -LiteralPath $root
$registrationLeft = Test-Path -LiteralPath $reg
if ($rootLeft -or $registrationLeft) {
    $leftoverFiles = if ($rootLeft) { @(Get-ChildItem -LiteralPath $root -Recurse -File -Force).Count } else { 0 }
    $leftoverDirs = if ($rootLeft) { @(Get-ChildItem -LiteralPath $root -Recurse -Directory -Force).Count } else { 0 }
    $trace = Join-Path $testDir 'test-fixture-uninstall.log'
    if (Test-Path -LiteralPath $trace) { Get-Content -LiteralPath $trace -Tail 35 | Out-Host }
    throw "Detached uninstall cleanup still incomplete: root=$rootLeft registration=$registrationLeft files=$leftoverFiles subdirectories=$leftoverDirs."
}
Write-Host 'Detached uninstall cleanup removed the prior/candidate shared root and machine registration.'


# A second clean candidate deliberately has an unrelated fixture file in its parent.
# Product uninstall must remove its own app/registration, but never that unrelated file.
Invoke-Setup $nextSetup 'fresh-candidate-for-nonempty-parent' $true
$foreignMarker = Join-Path $root 'unrelated-fixture-document.txt'
'not part of the installed product' | Set-Content -LiteralPath $foreignMarker
Invoke-Setup $uninstaller 'uninstall-with-foreign-file-present' $true
for ($i = 0; $i -lt 100 -and ((Test-Path -LiteralPath $desktop) -or
    (Test-Path -LiteralPath (Join-Path $root 'TunnelRuntime')) -or (Test-Path -LiteralPath $reg)); $i++) {
    Start-Sleep -Milliseconds 250
}
if ((Test-Path -LiteralPath $desktop) -or (Test-Path -LiteralPath (Join-Path $root 'TunnelRuntime')) -or
    (Test-Path -LiteralPath $reg) -or !(Test-Path -LiteralPath $foreignMarker -PathType Leaf) -or
    (Get-Content -LiteralPath $foreignMarker -Raw).Trim() -cne 'not part of the installed product') {
    throw 'The post-uninstall operation deleted unrelated content or retained product components.'
}
Write-Host 'Nonempty-parent test removed registered product only; the unrelated file remains intact.'
