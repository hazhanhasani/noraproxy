# Read-only policy for eventual stable TAP provisioning; never executes MSI or unloads a device.
function Resolve-NoraStableTapProvisioningPlan {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][ValidateSet('Absent','Local','Other')][string]$PinnedProductState,
        [Parameter(Mandatory)][ValidateSet('Absent','Local','Unknown')][string]$TapFeatureState,
        [Parameter(Mandatory)][ValidateRange(0,128)][int]$OpenVpnDriverPackageCount,
        [Parameter(Mandatory)][ValidateRange(0,256)][int]$TapDeviceCount,
        [Parameter(Mandatory)][bool]$VendorPackageAuthenticated,
        [Parameter(Mandatory)][bool]$InstalledRuntimeAuthenticated,
        [Parameter(Mandatory)][bool]$OtherOpenVpnProductPresent
    )

    $reason = 'foreign-or-incomplete'
    $action = 'Block'
    if (!$VendorPackageAuthenticated) {
        $reason = 'vendor-package-unverified'
    }
    elseif ($OtherOpenVpnProductPresent) {
        $reason = 'foreign-openvpn-product'
    }
    elseif ($PinnedProductState -eq 'Absent' -and $TapFeatureState -eq 'Absent' -and
            $OpenVpnDriverPackageCount -eq 0 -and $TapDeviceCount -eq 0 -and !$InstalledRuntimeAuthenticated) {
        $action = 'ProvisionOnCleanHostOnly'
        $reason = 'clean-baseline'
    }
    elseif ($PinnedProductState -eq 'Local' -and $TapFeatureState -eq 'Local' -and
            $OpenVpnDriverPackageCount -eq 1 -and $TapDeviceCount -gt 0 -and $InstalledRuntimeAuthenticated) {
        $action = 'ReuseWithoutInstallerMutation'
        $reason = 'verified-existing-tap'
    }
    [pscustomobject]@{
        Action = $action
        Reason = $reason
        # Even a matching vendor registration might belong to another application.
        MayRemoveExistingProductOrDriver = $false
        RequiresOwnedRollbackJournal = $action -eq 'ProvisionOnCleanHostOnly'
    }
}
Export-ModuleMember -Function Resolve-NoraStableTapProvisioningPlan
