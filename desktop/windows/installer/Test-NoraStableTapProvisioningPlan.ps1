$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'NoraStableTapProvisioningPlan.psm1') -Force
function Assert-Plan([hashtable]$Changes, [string]$Expected) {
    $inputs = @{
        PinnedProductState = 'Absent'; TapFeatureState = 'Absent'; OpenVpnDriverPackageCount = 0
        TapDeviceCount = 0; VendorPackageAuthenticated = $true; InstalledRuntimeAuthenticated = $false
        OtherOpenVpnProductPresent = $false
    }
    foreach ($key in $Changes.Keys) { $inputs[$key] = $Changes[$key] }
    $plan = Resolve-NoraStableTapProvisioningPlan @inputs
    if ($plan.Action -cne $Expected -or $plan.MayRemoveExistingProductOrDriver -or
        $plan.RequiresOwnedRollbackJournal -ne ($Expected -eq 'ProvisionOnCleanHostOnly')) {
        throw 'TAP ownership policy did not fail closed.'
    }
}
Assert-Plan @{} ProvisionOnCleanHostOnly
Assert-Plan @{ OtherOpenVpnProductPresent = $true } Block
Assert-Plan @{ OpenVpnDriverPackageCount = 1 } Block
Assert-Plan @{ TapDeviceCount = 1 } Block
Assert-Plan @{ VendorPackageAuthenticated = $false } Block
Assert-Plan @{ InstalledRuntimeAuthenticated = $true } Block
Assert-Plan @{ PinnedProductState = 'Other' } Block
Assert-Plan @{ PinnedProductState = 'Local'; TapFeatureState = 'Unknown' } Block
Assert-Plan @{
    PinnedProductState = 'Local'; TapFeatureState = 'Local'; OpenVpnDriverPackageCount = 1
    TapDeviceCount = 1; InstalledRuntimeAuthenticated = $true
} ReuseWithoutInstallerMutation
Assert-Plan @{
    PinnedProductState = 'Local'; TapFeatureState = 'Local'; OpenVpnDriverPackageCount = 2
    TapDeviceCount = 1; InstalledRuntimeAuthenticated = $true
} Block
Assert-Plan @{
    PinnedProductState = 'Local'; TapFeatureState = 'Local'; OpenVpnDriverPackageCount = 1
    TapDeviceCount = 1; InstalledRuntimeAuthenticated = $false
} Block
Write-Host 'PASS: TAP clean provision, conservative reuse, foreign overlap and no inherited-driver removal.'
