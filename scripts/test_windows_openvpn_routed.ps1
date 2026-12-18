# Disposable hosted Windows integration test. Never call from a production installer.
param(
    [Parameter(Mandatory)][switch] $DisposableGitHubRunner,
    [ValidateSet('tap-windows6', 'ovpn-dco')][string] $Driver = 'tap-windows6',
    [string] $MsiPath,
    [switch] $UsePackagedStableRuntime,
    [switch] $CheckProvisioningPlan
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$DisposableGitHubRunner -or !$IsWindows -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    $env:GITHUB_ACTIONS -ne 'true' -or $env:PROCESSOR_ARCHITECTURE -ne 'AMD64') {
    throw 'This test is restricted to a disposable GitHub-hosted Windows x64 runner.'
}
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
try {
    if (![Security.Principal.WindowsPrincipal]::new($identity).IsInRole(
        [Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Runner is not elevated.' }
} finally { $identity.Dispose() }

if ($CheckProvisioningPlan) {
    if ($Driver -ne 'tap-windows6') { throw 'The stable provisioning plan is for TAP only.' }
    Import-Module (Join-Path $PSScriptRoot '../desktop/windows/installer/NoraStableTapProvisioningPlan.psm1') -Force
}
function Assert-TapProvisioningPlan([string]$Expected, [hashtable]$Observed) {
    $plan = Resolve-NoraStableTapProvisioningPlan @Observed
    if ($plan.Action -cne $Expected -or $plan.MayRemoveExistingProductOrDriver -or
        $plan.RequiresOwnedRollbackJournal -ne ($Expected -eq 'ProvisionOnCleanHostOnly')) {
        throw 'Observed TAP lifecycle did not satisfy the planned ownership boundary.'
    }
}
$feature = if ($Driver -eq 'ovpn-dco') { 'Drivers.OvpnDco' } else { 'Drivers.TAPWindows6' }
$hardware = if ($Driver -eq 'ovpn-dco') { 'ovpn-dco' } else { 'root\tap0901' }
$testRoute = '198.18.217.41/32'
$adapterName = 'NoraOpenVpnCI-' + [Guid]::NewGuid().ToString('N')
$msiUrl = 'https://swupdate.openvpn.org/community/releases/OpenVPN-2.7.10-I001-amd64.msi'
$msiHash = '77B20C83628280422CA04D8979FF61E5871592283231B258EEC63AFD1E8F3BC3'
$programs = [Environment]::GetFolderPath([Environment+SpecialFolder]::ProgramFiles)
$system = [Environment]::GetFolderPath([Environment+SpecialFolder]::System)
$program = Join-Path $programs 'OpenVPN'
$msiexec = Join-Path $system 'msiexec.exe'
$tapctl = Join-Path $program 'bin/tapctl.exe'
$vendorOpenVpn = Join-Path $program 'bin/openvpn.exe'
$openvpn = $vendorOpenVpn
$fixture = Join-Path $env:RUNNER_TEMP ('nora-openvpn-routed-' + [Guid]::NewGuid().ToString('N'))

function Get-DefaultSnapshot {
    @(Get-NetRoute -PolicyStore ActiveStore | Where-Object { $_.DestinationPrefix -in @('0.0.0.0/0', '::/0') } |
        ForEach-Object { '{0}|{1}|{2}|{3}' -f $_.DestinationPrefix, $_.InterfaceIndex, $_.NextHop, $_.RouteMetric } |
        Sort-Object)
}
function Get-UnderlayAnchors {
    $defaultInterfaces = @(Get-NetRoute -PolicyStore ActiveStore | Where-Object {
        $_.DestinationPrefix -in @('0.0.0.0/0', '::/0')
    } | ForEach-Object InterfaceIndex)
    # Physical adapters plus default-route owners at baseline. Hosted runners may
    # expose their actual uplink virtually; MSI-created TAP adapters are not anchors.
    $initial = @(Get-NetAdapter -IncludeHidden | Where-Object {
        $_.Status -eq 'Up' -and ($_.HardwareInterface -or $_.ifIndex -in $defaultInterfaces)
    } | ForEach-Object {
        [pscustomobject]@{ Guid = [Guid]$_.InterfaceGuid; Index = [int]$_.ifIndex }
    })
    if (!$initial.Count -or @($initial.Guid | Sort-Object -Unique).Count -ne $initial.Count -or
        @($initial | Where-Object Guid -eq ([Guid]::Empty)).Count) {
        throw 'Could not establish unambiguous physical/default-route adapter identities on this runner.'
    }
    return $initial
}
function Get-UnderlayDns($Anchors) {
    $adapters = @(Get-NetAdapter -IncludeHidden)
    $dnsRows = @(Get-DnsClientServerAddress)
    for ($slot = 0; $slot -lt $Anchors.Count; $slot++) {
        $anchor = $Anchors[$slot]
        $same = @($adapters | Where-Object { [Guid]$_.InterfaceGuid -eq $anchor.Guid })
        if ($same.Count -ne 1 -or $same[0].Status -ne 'Up' -or $same[0].ifIndex -ne $anchor.Index) {
            throw "Anchored underlay adapter $($slot + 1) changed identity, index or link state."
        }
        foreach ($family in @('IPv4','IPv6')) {
            $familyId = if ($family -eq 'IPv4') { '2' } else { '23' }
            $match = @($dnsRows | Where-Object {
                $_.InterfaceIndex -eq $anchor.Index -and [string]$_.AddressFamily -in @($family,$familyId)
            })
            if ($match.Count -gt 1) { throw "Ambiguous $family DNS state on anchored underlay adapter $($slot + 1)." }
            # No configured servers and an empty adapter-family record are equivalent.
            $servers = if ($match.Count) { $match[0].ServerAddresses -join ',' } else { '' }
            [pscustomobject]@{ Slot = $slot + 1; Family = $family; Ordered = [string]$servers }
        }
    }
}
function Assert-UnderlayDns($Before, $After, [string] $Phase) {
    $changes = [Collections.Generic.List[string]]::new()
    if ($Before.Count -ne $After.Count) { throw "Underlay DNS adapter/family count changed $Phase." }
    for ($i = 0; $i -lt $Before.Count; $i++) {
        if ($Before[$i].Slot -ne $After[$i].Slot -or $Before[$i].Family -cne $After[$i].Family) {
            throw "Underlay DNS snapshot identity order changed $Phase."
        }
        if ($Before[$i].Ordered -cne $After[$i].Ordered) {
            $oldCount = if ($Before[$i].Ordered.Length) { ($Before[$i].Ordered -split ',').Count } else { 0 }
            $newCount = if ($After[$i].Ordered.Length) { ($After[$i].Ordered -split ',').Count } else { 0 }
            $changes.Add("adapter #$($Before[$i].Slot) $($Before[$i].Family) ($oldCount to $newCount servers)")
        }
    }
    if ($changes.Count) { throw ("Anchored underlay DNS changed " + $Phase + ": " + ($changes -join '; ') + '.') }
}
function Assert-Snapshot([string[]] $Before, [string[]] $After, [string] $What) {
    if (($Before -join "`n") -cne ($After -join "`n")) { throw "$What changed unexpectedly." }
}
function Get-DriverPackages {
    @(Get-WindowsDriver -Online | Where-Object {
        [IO.Path]::GetFileName($_.OriginalFileName) -match '^(ovpn[-_]?dco|tap0901|tap[-_]?windows6)\.inf$'
    } | ForEach-Object Driver | Sort-Object)
}
function New-FixtureProcess([string] $Executable, [string[]] $Arguments) {
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $Executable
    $info.WorkingDirectory = [IO.Path]::GetDirectoryName($Executable)
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
    $info.Environment['PATH'] = $system
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    return [Diagnostics.Process]::Start($info)
}
function Invoke-FixtureTool([string] $Executable, [string[]] $Arguments, [int] $TimeoutMs = 120000) {
    $process = New-FixtureProcess $Executable $Arguments
    try {
        $process.StandardInput.Close()
        $output = $process.StandardOutput.ReadToEndAsync()
        $errors = $process.StandardError.ReadToEndAsync()
        if (!$process.WaitForExit($TimeoutMs)) {
            $process.Kill($true)
            throw 'Fixture child process timed out.'
        }
        if (!$output.Wait(3000) -or !$errors.Wait(3000)) { throw 'Fixture child output did not close.' }
        if ($process.ExitCode -ne 0) { throw "Fixture tool failed: $([IO.Path]::GetFileName($Executable)) exit $($process.ExitCode)." }
        return $output.Result
    } finally { $process.Dispose() }
}
function Read-MsiRows($Installer, [string] $Path, [string] $Sql) {
    $db = $Installer.GetType().InvokeMember('OpenDatabase', 'InvokeMethod', $null, $Installer, @($Path, 0))
    try {
        $view = $db.GetType().InvokeMember('OpenView', 'InvokeMethod', $null, $db, @($Sql))
        try {
            [void]$view.GetType().InvokeMember('Execute', 'InvokeMethod', $null, $view, @($null))
            while ($record = $view.GetType().InvokeMember('Fetch', 'InvokeMethod', $null, $view, $null)) {
                try { $record.GetType().InvokeMember('StringData', 'GetProperty', $null, $record, @(1)) }
                finally { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($record) }
            }
        } finally { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($view) }
    } finally { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($db) }
}
function Get-MsiProductState($Installer, [string] $Product) {
    return $Installer.GetType().InvokeMember('ProductState', 'GetProperty', $null, $Installer, @($Product))
}
function Get-OwnedAdapter {
    $all = Invoke-FixtureTool $tapctl @('list', '--hwid', $hardware)
    $rows = @($all -split '\r?\n' | ForEach-Object {
        $cols = $_ -split "`t"
        if ($cols.Count -eq 3 -and $cols[1] -ceq $adapterName -and
            ($cols[2] -ieq $hardware -or ($Driver -eq 'tap-windows6' -and $cols[2] -ieq 'tap0901'))) {
            [Guid]$cols[0]
        }
    })
    if ($rows.Count -gt 1) { throw 'Fixture adapter identity is not unique.' }
    if ($rows.Count -eq 1) { return $rows[0] }
    return $null
}
function Add-OpenVpnCategories($Instance, [string] $Output) {
    # Only synthetic fixture categories are reported. Never print the native stdout/stderr text.
    $categories = [ordered]@{
        'option-validation' = '(?i)options error|unrecognized option|incorrect.*option|unknown option'
        'adapter-lookup' = "(?i)Adapter '[^']*' not found|There are no TAP-Windows or ovpn-dco adapters"
        'adapter-driver-mismatch' = "(?i)Adapter '[^']*' is using .* driver, .* expected"
        'driver-or-adapter' = '(?i)cannot open.*(tap|tun|dco)|no (tap|tun|ovpn-dco).*adapter|all (tap|ovpn-dco).*in use|device.*not found|driver rejected.*DeviceIoControl|failed to open.*adapter|wintun.*(unavailable|failed)'
        'adapter-address' = '(?i)(netsh|dhcp|ifconfig).*(error|failed)|failed to assign|ip address.*failed'
        'route-configuration' = '(?i)route.*(error|failed)|error.*route'
        'transport-bind' = '(?i)socket bind failed|address already in use|socket.*permission denied'
        'tls-verification' = '(?i)VERIFY ERROR|certificate verify failed|peer certificate'
        'tls-handshake' = '(?i)TLS Error|TLS handshake failed|AUTH_FAILED|no shared cipher|failed to negotiate cipher'
        'stop-signal' = '(?i)SIGTERM|process exiting|service event'
        'initialized' = '(?m)^Initialization Sequence Completed\s*$'
        'fatal' = '(?i)Exiting due to fatal error'
    }
    foreach ($name in $categories.Keys) {
        if ($Output -match $categories[$name]) { [void]$Instance.Categories.Add($name) }
    }
}
function Start-OpenVpn([string] $Profile, [ValidateSet('peer','client')][string] $Role, [switch] $ObserveOutput) {
    $name = 'Global\NoraOpenVpnFixture-' + [Guid]::NewGuid().ToString('N')
    $event = [Threading.EventWaitHandle]::new($false, [Threading.EventResetMode]::ManualReset, $name)
    $process = $null
    try {
        $process = New-FixtureProcess $openvpn @('--config','stdin','--service',$name,'0','--verb','3','--suppress-timestamps')
        $stderr = $process.StandardError.ReadToEndAsync()
        $stdout = if (!$ObserveOutput) { $process.StandardOutput.ReadToEndAsync() }
        $process.StandardInput.Write($Profile + "`n")
        $process.StandardInput.Close()
        return @{Process=$process; ExitEvent=$event; Role=$Role; ErrorDrain=$stderr; OutputDrain=$stdout
            PendingLine=$null; Categories=[Collections.Generic.HashSet[string]]::new()}
    } catch {
        if ($process -and !$process.HasExited) { $process.Kill($true) }
        if ($process) { $process.Dispose() }
        $event.Dispose()
        throw
    }
}
function Stop-OpenVpn($Instance) {
    if (!$Instance) { return }
    $didForceStop = $false
    try {
        [void]$Instance.ExitEvent.Set()
        if (!$Instance.Process.WaitForExit(12000)) {
            $didForceStop = $true
            $Instance.Process.Kill($true)
            if (!$Instance.Process.WaitForExit(5000)) {
                throw "OpenVPN fixture $($Instance.Role) did not stop after terminating its owned process."
            }
        }
        if ($Instance.PendingLine -and $Instance.PendingLine.Wait(2500)) {
            Add-OpenVpnCategories $Instance $Instance.PendingLine.Result
            $Instance.PendingLine = $null
        }
        if (!$Instance.OutputDrain -and !$Instance.PendingLine) {
            $Instance.OutputDrain = $Instance.Process.StandardOutput.ReadToEndAsync()
        }
        foreach ($task in @($Instance.OutputDrain,$Instance.ErrorDrain)) {
            if ($task -and $task.Wait(2500)) { Add-OpenVpnCategories $Instance $task.Result }
        }
        $details = if ($Instance.Categories.Count) { @($Instance.Categories | Sort-Object) -join ',' } else { 'none' }
        if ($didForceStop -or $Instance.Process.ExitCode -ne 0) {
            throw "OpenVPN fixture $($Instance.Role) exit $($Instance.Process.ExitCode); forced-stop=$didForceStop; categories=$details."
        }
        Write-Host "OpenVPN fixture $($Instance.Role) stopped; categories=$details."
    } finally { $Instance.Process.Dispose(); $Instance.ExitEvent.Dispose() }
}
function New-FixtureIdentity($Authority, [string] $CommonName, [string] $Eku) {
    $key = [Security.Cryptography.RSA]::Create(2048)
    try {
        $request = [Security.Cryptography.X509Certificates.CertificateRequest]::new("CN=$CommonName", $key,
            [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
        $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($false,$false,0,$true))
        $usage = [Security.Cryptography.X509Certificates.X509KeyUsageFlags]'DigitalSignature,KeyEncipherment'
        $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new($usage,$true))
        $oids = [Security.Cryptography.OidCollection]::new()
        [void]$oids.Add([Security.Cryptography.Oid]::new($Eku))
        $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509EnhancedKeyUsageExtension]::new($oids,$false))
        $now = [DateTimeOffset]::UtcNow
        $cert = $request.Create($Authority,$now.AddMinutes(-1),$now.AddMinutes(25),[Security.Cryptography.RandomNumberGenerator]::GetBytes(16))
        try {
            return ('<ca>' + "`n" + $Authority.ExportCertificatePem() + "`n</ca>`n<cert>`n" +
                $cert.ExportCertificatePem() + "`n</cert>`n<key>`n" + $key.ExportPkcs8PrivateKeyPem() + "`n</key>`n")
        } finally { $cert.Dispose() }
    } finally { $key.Dispose() }
}
function Wait-OwnedRoute([Guid] $Adapter, $Client) {
    $limit = [DateTime]::UtcNow.AddSeconds(45)
    $initialized = $false
    while (!$initialized -and [DateTime]::UtcNow -lt $limit) {
        $line = $Client.Process.StandardOutput.ReadLineAsync()
        $Client.PendingLine = $line
        $timeLeft = [Math]::Max(1, [int]($limit - [DateTime]::UtcNow).TotalMilliseconds)
        if (!$line.Wait($timeLeft)) { break }
        $Client.PendingLine = $null
        if ($null -eq $line.Result) { break }
        Add-OpenVpnCategories $Client $line.Result
        $initialized = $line.Result -ceq 'Initialization Sequence Completed'
    }
    if (!$initialized) { throw 'OpenVPN did not complete real mutual TLS and initialize the installed adapter.' }
    $Client.OutputDrain = $Client.Process.StandardOutput.ReadToEndAsync()
    $until = [DateTime]::UtcNow.AddSeconds(8)
    do {
        $found = @(Get-NetAdapter -IncludeHidden | Where-Object { [Guid]$_.InterfaceGuid -eq $Adapter })
        $routes = @(Get-NetRoute -PolicyStore ActiveStore -DestinationPrefix $testRoute -ErrorAction SilentlyContinue)
        if ($found.Count -eq 1 -and $found[0].Name -ceq $adapterName -and
            $routes.Count -eq 1 -and $routes[0].InterfaceIndex -eq $found[0].ifIndex) {
            $index = $found[0].ifIndex
            $address = @(Get-NetIPAddress -InterfaceIndex $index -AddressFamily IPv4 -IPAddress '198.18.216.2' -ErrorAction SilentlyContinue)
            if ($address.Count -eq 1 -and $address[0].AddressState -eq 'Preferred') {
                $dhcp = (Get-NetIPInterface -InterfaceIndex $index -AddressFamily IPv4).Dhcp
                $state = if ([string]$dhcp -in @('Enabled','Disabled')) { $dhcp } else { 'unconfirmed' }
                Write-Host "Owned TAP/DCO adapter IPv4 address is ready (DHCP=$state)."
                return
            }
        }
        Start-Sleep -Milliseconds 200
    } while ([DateTime]::UtcNow -lt $until)
    throw 'The fixture adapter did not own both the test /32 route and its preferred IPv4 address.'
}

# Refuse images on which a vendor MSI, driver or test route might belong to someone else.
if ((Test-Path -LiteralPath $program) -or (Get-DriverPackages) -or
    (Get-NetRoute -PolicyStore ActiveStore -DestinationPrefix $testRoute -ErrorAction SilentlyContinue)) {
    throw 'The image is not a fresh OpenVPN fixture target.'
}
if (Get-NetAdapter -IncludeHidden | Where-Object { $_.InterfaceDescription -match '(OpenVPN|TAP-Windows)' }) {
    throw 'The image already has a VPN adapter; refusing to modify it.'
}
$existingProducts = @(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
    'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*' -ErrorAction SilentlyContinue |
    Where-Object { $_.PSObject.Properties['DisplayName'] -and $_.DisplayName -match '^OpenVPN(\s|$)' })
if ($existingProducts.Count) { throw 'The image already has an OpenVPN product.' }

[void](New-Item -ItemType Directory -Path $fixture)
$defaults = @(Get-DefaultSnapshot)
$underlay = @(Get-UnderlayAnchors)
$dns = @(Get-UnderlayDns $underlay)
Write-Host "Anchored $($underlay.Count) underlay adapter(s) by GUID before MSI installation."
$installer = $null; $product = $null; $installAttempted = $false
$owned = $null; $adapterAttempted = $false; $peer = $null; $client = $null; $primary = $null
$cleanupErrors = [Collections.Generic.List[string]]::new()
try {
    if (!$MsiPath) {
        $MsiPath = Join-Path $fixture 'OpenVPN-2.7.10-I001-amd64.msi'
        Invoke-WebRequest $msiUrl -OutFile $MsiPath -TimeoutSec 90
    }
    $MsiPath = (Resolve-Path -LiteralPath $MsiPath).Path
    if ((Get-FileHash -LiteralPath $MsiPath -Algorithm SHA256).Hash -cne $msiHash -or
        (Get-AuthenticodeSignature -LiteralPath $MsiPath).Status -ne 'Valid') {
        throw 'OpenVPN MSI hash or Authenticode signature does not match the pinned vendor package.'
    }
    $installer = New-Object -ComObject WindowsInstaller.Installer
    $features = @(Read-MsiRows $installer $MsiPath 'SELECT `Feature` FROM `Feature`')
    foreach ($name in @('OpenVPN','Drivers','Drivers.OvpnDco','Drivers.TAPWindows6')) {
        if ($name -cnotin $features) { throw "Pinned OpenVPN MSI is missing expected feature $name." }
    }
    $codes = @(Read-MsiRows $installer $MsiPath ('SELECT `Value` FROM `Property` WHERE `Property` = ''ProductCode'''))
    if ($codes.Count -ne 1 -or $codes[0] -notmatch '^\{[0-9A-Fa-f-]{36}\}$') { throw 'Unexpected vendor product code.' }
    $product = $codes[0]
    if ((Get-MsiProductState $installer $product) -ne -1) {
        throw 'Pinned vendor product code is already known on this runner.'
    }
    if ($CheckProvisioningPlan) {
        $cleanProof = @{
            PinnedProductState = 'Absent'; TapFeatureState = 'Absent'
            OpenVpnDriverPackageCount = @(Get-DriverPackages).Count; TapDeviceCount = 0
            VendorPackageAuthenticated = $true; InstalledRuntimeAuthenticated = $false
            OtherOpenVpnProductPresent = $false
        }
        Assert-TapProvisioningPlan 'ProvisionOnCleanHostOnly' $cleanProof
    }
    $installAttempted = $true
    [void](Invoke-FixtureTool $msiexec @('/i',$MsiPath,'/qn','/norestart',"ADDLOCAL=OpenVPN,Drivers,$feature") 240000)
    foreach ($exe in @($openvpn,$tapctl)) {
        if (!(Test-Path -LiteralPath $exe -PathType Leaf) -or (Get-AuthenticodeSignature -LiteralPath $exe).Status -ne 'Valid') {
            throw 'Expected a signed vendor executable under Program Files.'
        }
    }
    $selected = $installer.GetType().InvokeMember('FeatureState', 'GetProperty', $null, $installer, @($product,$feature))
    if ($selected -ne 3) { throw 'The requested driver feature did not install locally.' }
    foreach ($excluded in @('OpenVPN.GUI', 'OpenVPN.Service', $(if ($Driver -eq 'ovpn-dco') { 'Drivers.TAPWindows6' } else { 'Drivers.OvpnDco' }))) {
        if ($excluded -cin $features -and $installer.GetType().InvokeMember('FeatureState', 'GetProperty', $null, $installer, @($product,$excluded)) -eq 3) {
            throw 'The MSI installed a fixture component that was not requested.'
        }
    }
    if ($UsePackagedStableRuntime) {
        $packaged = Join-Path $programs 'NoraProxy Stable/TunnelRuntime/OpenVPN'
        $bin = Join-Path $packaged 'bin'
        $manifest = Join-Path $packaged 'runtime.sha256'
        $expected = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
        foreach ($line in Get-Content -LiteralPath $manifest) {
            if ($line -cnotmatch '\A([a-f0-9]{64})  (bin/(?:openvpn\.exe|[A-Za-z0-9_.-]+\.dll))\z') {
                throw 'Unexpected packaged OpenVPN manifest row.'
            }
            $digest = $Matches[1]; $name = $Matches[2]
            $file = Get-Item -LiteralPath (Join-Path $packaged $name) -Force
            if (!$expected.Add($name) -or $file -isnot [IO.FileInfo] -or
                ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
                (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -ine $digest) {
                throw 'Packaged OpenVPN file does not match its manifest.'
            }
        }
        $openvpn = Join-Path $bin 'openvpn.exe'
        if (!$expected.Contains('bin/openvpn.exe') -or @(Get-ChildItem -LiteralPath $bin -Force).Count -ne $expected.Count -or
            (Get-AuthenticodeSignature -LiteralPath $openvpn).Status -ne 'Valid' -or
            (Get-FileHash -LiteralPath $openvpn -Algorithm SHA256).Hash -cne
            (Get-FileHash -LiteralPath $vendorOpenVpn -Algorithm SHA256).Hash) {
            throw 'Packaged OpenVPN is not the authenticated client from the pinned vendor MSI.'
        }
        Write-Host 'Routed fixture will use the authenticated engine extracted from the stable candidate cabinet.'
    }
    if (Get-OwnedAdapter) { throw 'Unexpected pre-existing adapter with newly generated fixture name.' }
    $adapterAttempted = $true
    [void](Invoke-FixtureTool $tapctl @('create','--name',$adapterName,'--hwid',$hardware))
    $owned = Get-OwnedAdapter
    if (!$owned) { throw 'The created adapter could not be attributed to this fixture.' }
    $visible = @()
    $adapterDeadline = [DateTime]::UtcNow.AddSeconds(8)
    do {
        $visible = @(Get-NetAdapter -IncludeHidden | Where-Object { $_.Name -ceq $adapterName })
        if (!$visible.Count) { Start-Sleep -Milliseconds 200 }
    } while (!$visible.Count -and [DateTime]::UtcNow -lt $adapterDeadline)
    if ($visible.Count -ne 1 -or [Guid]$visible[0].InterfaceGuid -ne $owned) {
        throw 'TAP control and Windows did not agree on the unique fixture adapter name and GUID.'
    }
    Write-Host 'Verified exact fixture adapter identity before launching OpenVPN.'
    if ($CheckProvisioningPlan) {
        if ((Get-MsiProductState $installer $product) -ne 5 -or $selected -ne 3) { throw 'Expected verified installed TAP feature.' }
        $adapters = Invoke-FixtureTool $tapctl @('list','--hwid',$hardware)
        $deviceCount = @($adapters -split '\r?\n' | Where-Object {
            $parts = $_ -split [char]9
            $parts.Count -eq 3 -and $parts[0] -match '^\{?[A-Fa-f0-9-]{36}\}?

    $rsa = [Security.Cryptography.RSA]::Create(2048)
    $ca = $null
    try {
        $req = [Security.Cryptography.X509Certificates.CertificateRequest]::new('CN=NoraOpenVpnFixtureCA', $rsa,
            [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
        $req.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($true,$false,0,$true))
        $req.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new(
            [Security.Cryptography.X509Certificates.X509KeyUsageFlags]'KeyCertSign,CrlSign',$true))
        $now = [DateTimeOffset]::UtcNow
        $ca = $req.CreateSelfSigned($now.AddMinutes(-5),$now.AddHours(1))
        $serverId = New-FixtureIdentity $ca 'NoraOpenVpnFixtureServer' '1.3.6.1.5.5.7.3.1'
        $clientId = New-FixtureIdentity $ca 'NoraOpenVpnFixtureClient' '1.3.6.1.5.5.7.3.2'
    } finally { if ($ca) { $ca.Dispose() }; $rsa.Dispose() }
    $socket = [Net.Sockets.Socket]::new([Net.Sockets.AddressFamily]::InterNetwork,
        [Net.Sockets.SocketType]::Dgram,[Net.Sockets.ProtocolType]::Udp)
    try { $socket.Bind([Net.IPEndPoint]::new([Net.IPAddress]::Loopback,0)); $port = $socket.LocalEndPoint.Port }
    finally { $socket.Dispose() }
    $common = "dev-type tun`ntopology subnet`nproto udp4`ndata-ciphers AES-256-GCM`ndata-ciphers-fallback AES-256-GCM`n"
    $serverConfig = $common + "dev null`ndisable-dco`nifconfig-noexec`nroute-noexec`nifconfig 198.18.216.1 255.255.255.252`n" +
        "tls-server`ndh none`nremote-cert-tls client`nlocal 127.0.0.1`nport $port`n" + $serverId
    # OpenVPN 2.7 compares an explicit registry GUID using case-sensitive strcmp.
    # Use the exact checked friendly name rather than reformatting that GUID; the
    # GUID remains the sole identity for routing assertions and adapter deletion.
    $clientConfig = $common + "dev tun`ndev-node $adapterName`n" +
        "ifconfig 198.18.216.2 255.255.255.252`nroute-gateway 198.18.216.1`nroute 198.18.217.41 255.255.255.255`n" +
        "tls-client`nremote-cert-tls server`nremote 127.0.0.1 $port`nnobind`n" + $clientId
    if ($Driver -eq 'tap-windows6') { $clientConfig = "disable-dco`n" + $clientConfig }
    $peer = Start-OpenVpn $serverConfig -Role peer
    Start-Sleep -Milliseconds 800
    $client = Start-OpenVpn $clientConfig -Role client -ObserveOutput
    Wait-OwnedRoute $owned $client
    Assert-Snapshot $defaults @(Get-DefaultSnapshot) 'Default routes during the fixture'
    Assert-UnderlayDns $dns @(Get-UnderlayDns $underlay) 'during the fixture'
    Write-Host "OpenVPN $Driver initialized with real loopback mutual TLS and its owned IPv4 /32 route."
} catch {
    $primary = $_
} finally {
    foreach ($instance in @($client,$peer)) {
        try { Stop-OpenVpn $instance } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($adapterAttempted) {
        try {
            $verified = Get-OwnedAdapter
            if ($verified -and $owned -and $verified -ne $owned) { throw 'Adapter identity changed; deletion refused.' }
            if ($verified) { [void](Invoke-FixtureTool $tapctl @('delete',$verified.ToString('B'))) }
            if (Get-OwnedAdapter) { throw 'Fixture adapter still exists after deletion.' }
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($installAttempted -and $product) {
        try {
            if ((Get-MsiProductState $installer $product) -ne -1) {
                [void](Invoke-FixtureTool $msiexec @('/x',$product,'/qn','/norestart') 180000)
            }
            if ((Get-MsiProductState $installer $product) -ne -1) { throw 'Fixture MSI is still registered after uninstall.' }
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($installer) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($installer) }
    try {
        if (Get-NetRoute -PolicyStore ActiveStore -DestinationPrefix $testRoute -ErrorAction SilentlyContinue) { throw 'Owned /32 route remains after fixture shutdown.' }
        if (Get-NetAdapter -IncludeHidden | Where-Object { $_.Name -ceq $adapterName }) { throw 'Owned adapter remains after fixture shutdown.' }
        if (Get-DriverPackages) { throw 'An OpenVPN driver package remains staged after MSI uninstall.' }
        if ($CheckProvisioningPlan -and $installAttempted -and !$cleanupErrors.Count) {
            Assert-TapProvisioningPlan 'ProvisionOnCleanHostOnly' @{
                PinnedProductState = 'Absent'; TapFeatureState = 'Absent'
                OpenVpnDriverPackageCount = @(Get-DriverPackages).Count; TapDeviceCount = 0
                VendorPackageAuthenticated = $true; InstalledRuntimeAuthenticated = $false
                OtherOpenVpnProductPresent = $false
            }
            Write-Host 'Verified clean TAP ownership state after this fixture’s witnessed vendor rollback.'
        }
        Assert-Snapshot $defaults @(Get-DefaultSnapshot) 'Default routes after fixture cleanup'
        Assert-UnderlayDns $dns @(Get-UnderlayDns $underlay) 'after fixture cleanup'
    } catch { $cleanupErrors.Add($_.Exception.Message) }
    try { Remove-Item -LiteralPath $fixture -Recurse -Force } catch { $cleanupErrors.Add('Could not remove the isolated fixture directory.') }
}
if ($primary) {
    if ($cleanupErrors.Count) { Write-Warning ('Additional fixture cleanup failure: ' + ($cleanupErrors -join '; ')) }
    throw $primary
}
if ($cleanupErrors.Count) { throw ('Windows fixture cleanup was not verified: ' + ($cleanupErrors -join '; ')) }
Write-Host 'OpenVPN fixture route, adapter and MSI removed; default routes and underlay DNS unchanged.'

        }).Count
        Assert-TapProvisioningPlan 'ReuseWithoutInstallerMutation' @{
            PinnedProductState = 'Local'; TapFeatureState = 'Local'
            OpenVpnDriverPackageCount = @(Get-DriverPackages).Count; TapDeviceCount = $deviceCount
            VendorPackageAuthenticated = $true; InstalledRuntimeAuthenticated = $true
            OtherOpenVpnProductPresent = $false
        }
        Write-Host 'Verified observed TAP reuse does not authorize changes to an existing driver or product.'
    }

    $rsa = [Security.Cryptography.RSA]::Create(2048)
    $ca = $null
    try {
        $req = [Security.Cryptography.X509Certificates.CertificateRequest]::new('CN=NoraOpenVpnFixtureCA', $rsa,
            [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
        $req.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($true,$false,0,$true))
        $req.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new(
            [Security.Cryptography.X509Certificates.X509KeyUsageFlags]'KeyCertSign,CrlSign',$true))
        $now = [DateTimeOffset]::UtcNow
        $ca = $req.CreateSelfSigned($now.AddMinutes(-5),$now.AddHours(1))
        $serverId = New-FixtureIdentity $ca 'NoraOpenVpnFixtureServer' '1.3.6.1.5.5.7.3.1'
        $clientId = New-FixtureIdentity $ca 'NoraOpenVpnFixtureClient' '1.3.6.1.5.5.7.3.2'
    } finally { if ($ca) { $ca.Dispose() }; $rsa.Dispose() }
    $socket = [Net.Sockets.Socket]::new([Net.Sockets.AddressFamily]::InterNetwork,
        [Net.Sockets.SocketType]::Dgram,[Net.Sockets.ProtocolType]::Udp)
    try { $socket.Bind([Net.IPEndPoint]::new([Net.IPAddress]::Loopback,0)); $port = $socket.LocalEndPoint.Port }
    finally { $socket.Dispose() }
    $common = "dev-type tun`ntopology subnet`nproto udp4`ndata-ciphers AES-256-GCM`ndata-ciphers-fallback AES-256-GCM`n"
    $serverConfig = $common + "dev null`ndisable-dco`nifconfig-noexec`nroute-noexec`nifconfig 198.18.216.1 255.255.255.252`n" +
        "tls-server`ndh none`nremote-cert-tls client`nlocal 127.0.0.1`nport $port`n" + $serverId
    # OpenVPN 2.7 compares an explicit registry GUID using case-sensitive strcmp.
    # Use the exact checked friendly name rather than reformatting that GUID; the
    # GUID remains the sole identity for routing assertions and adapter deletion.
    $clientConfig = $common + "dev tun`ndev-node $adapterName`n" +
        "ifconfig 198.18.216.2 255.255.255.252`nroute-gateway 198.18.216.1`nroute 198.18.217.41 255.255.255.255`n" +
        "tls-client`nremote-cert-tls server`nremote 127.0.0.1 $port`nnobind`n" + $clientId
    if ($Driver -eq 'tap-windows6') { $clientConfig = "disable-dco`n" + $clientConfig }
    $peer = Start-OpenVpn $serverConfig -Role peer
    Start-Sleep -Milliseconds 800
    $client = Start-OpenVpn $clientConfig -Role client -ObserveOutput
    Wait-OwnedRoute $owned $client
    Assert-Snapshot $defaults @(Get-DefaultSnapshot) 'Default routes during the fixture'
    Assert-UnderlayDns $dns @(Get-UnderlayDns $underlay) 'during the fixture'
    Write-Host "OpenVPN $Driver initialized with real loopback mutual TLS and its owned IPv4 /32 route."
} catch {
    $primary = $_
} finally {
    foreach ($instance in @($client,$peer)) {
        try { Stop-OpenVpn $instance } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($adapterAttempted) {
        try {
            $verified = Get-OwnedAdapter
            if ($verified -and $owned -and $verified -ne $owned) { throw 'Adapter identity changed; deletion refused.' }
            if ($verified) { [void](Invoke-FixtureTool $tapctl @('delete',$verified.ToString('B'))) }
            if (Get-OwnedAdapter) { throw 'Fixture adapter still exists after deletion.' }
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($installAttempted -and $product) {
        try {
            if ((Get-MsiProductState $installer $product) -ne -1) {
                [void](Invoke-FixtureTool $msiexec @('/x',$product,'/qn','/norestart') 180000)
            }
            if ((Get-MsiProductState $installer $product) -ne -1) { throw 'Fixture MSI is still registered after uninstall.' }
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($installer) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($installer) }
    try {
        if (Get-NetRoute -PolicyStore ActiveStore -DestinationPrefix $testRoute -ErrorAction SilentlyContinue) { throw 'Owned /32 route remains after fixture shutdown.' }
        if (Get-NetAdapter -IncludeHidden | Where-Object { $_.Name -ceq $adapterName }) { throw 'Owned adapter remains after fixture shutdown.' }
        if (Get-DriverPackages) { throw 'An OpenVPN driver package remains staged after MSI uninstall.' }
        Assert-Snapshot $defaults @(Get-DefaultSnapshot) 'Default routes after fixture cleanup'
        Assert-UnderlayDns $dns @(Get-UnderlayDns $underlay) 'after fixture cleanup'
    } catch { $cleanupErrors.Add($_.Exception.Message) }
    try { Remove-Item -LiteralPath $fixture -Recurse -Force } catch { $cleanupErrors.Add('Could not remove the isolated fixture directory.') }
}
if ($primary) {
    if ($cleanupErrors.Count) { Write-Warning ('Additional fixture cleanup failure: ' + ($cleanupErrors -join '; ')) }
    throw $primary
}
if ($cleanupErrors.Count) { throw ('Windows fixture cleanup was not verified: ' + ($cleanupErrors -join '; ')) }
Write-Host 'OpenVPN fixture route, adapter and MSI removed; default routes and underlay DNS unchanged.'
