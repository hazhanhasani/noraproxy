$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or !$IsWindows) {
    throw 'Only a disposable hosted Windows runner may execute this fixture.'
}
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
try {
    if (![Security.Principal.WindowsPrincipal]::new($identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw 'This maintenance fixture requires an already elevated disposable runner.'
    }
} finally { $identity.Dispose() }

# No broker, installer, Program Files, routes, firewall, or production object is touched.
$name = 'Global\NoraProxy.CiOnly.RuntimeMaintenance.136cfa7d'
$admins = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')
$system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$policy = [Security.AccessControl.MutexSecurity]::new()
$policy.SetAccessRuleProtection($true, $false)
$policy.SetOwner($admins)
$rights = [Security.AccessControl.MutexRights]::FullControl
$allow = [Security.AccessControl.AccessControlType]::Allow
foreach ($sid in @($admins, $system)) {
    $policy.AddAccessRule([Security.AccessControl.MutexAccessRule]::new($sid, $rights, $allow))
}

function Invoke-Contender {
    $job = Start-Job -ArgumentList $name -ScriptBlock {
        param($fixtureName)
        $ErrorActionPreference = 'Stop'
        $mode = [Security.AccessControl.MutexRights]::Synchronize -bor [Security.AccessControl.MutexRights]::Modify
        $mutex = [Threading.MutexAcl]::OpenExisting($fixtureName, $mode)
        try {
            if (!$mutex.WaitOne(0)) { return 'BUSY' }
            $mutex.ReleaseMutex()
            return 'ACQUIRED'
        } finally { $mutex.Dispose() }
    }
    try {
        $done = Wait-Job -Job $job -Timeout 20
        if ($null -eq $done -or $job.State -ne 'Completed') { throw 'Maintenance contender did not complete successfully.' }
        $reply = @(Receive-Job -Job $job)
        if ($reply.Count -ne 1) { throw 'Unexpected maintenance contender output.' }
        return $reply[0]
    } finally { Remove-Job -Job $job -Force }
}

$created = $false
$owner = [Threading.MutexAcl]::Create($true, $name, [ref]$created, $policy)
$held = $created
try {
    if (!$created) { throw 'Unexpected pre-existing CI fixture; refusing to reuse it.' }
    $actual = [Threading.ThreadingAclExtensions]::GetAccessControl($owner)
    $sidType = [Security.Principal.SecurityIdentifier]
    $rules = @($actual.GetAccessRules($true, $true, $sidType))
    if (!$actual.AreAccessRulesProtected -or $actual.GetOwner($sidType).Value -cne $admins.Value -or
        $rules.Count -ne 2 -or @($rules | Where-Object {
            $_.IsInherited -or $_.AccessControlType -ne $allow -or $_.MutexRights -ne $rights -or
                $_.IdentityReference.Value -notin @($admins.Value, $system.Value)
        }).Count -ne 0 -or @($rules.IdentityReference.Value | Sort-Object -Unique).Count -ne 2) {
        throw 'Maintenance mutex ownership or access-control list is not the expected protected policy.'
    }
    if ((Invoke-Contender) -cne 'BUSY') { throw 'A second process entered while the barrier was held.' }
    $owner.ReleaseMutex()
    $held = $false
    if ((Invoke-Contender) -cne 'ACQUIRED') { throw 'A second process could not acquire the released barrier.' }
    Write-Host 'Global CI-only maintenance mutex: protected owner/DACL and cross-process exclusion/release verified.'
    if (!$owner.WaitOne(0)) { throw 'Maintenance barrier could not be reacquired for the transaction.' }
    $held = $true
    if ((Invoke-Contender) -cne 'BUSY') { throw 'Transaction barrier was not exclusive.' }
    & (Join-Path $PSScriptRoot 'test_runtime_filesystem_transaction_windows.ps1')
    if ((Invoke-Contender) -cne 'BUSY') { throw 'Transaction barrier was lost before completion.' }
} finally {
    if ($held) { $owner.ReleaseMutex() }
    $owner.Dispose()
}
