param([Parameter(Mandatory)][string] $RuntimeDirectory)

$ErrorActionPreference = 'Stop'
$prefix = '198.18.7.2/32'
$adapterName = 'NoraProxyTrafficCi'
$runtime = (Resolve-Path $RuntimeDirectory).Path
$xray = Join-Path $runtime 'verified/xray.exe'
$helper = Join-Path $runtime 'nora-xray-helper.exe'
$utf8 = [System.Text.UTF8Encoding]::new($false)
$marker = 'nora-' + [Guid]::NewGuid().ToString('N')
$userId = [Guid]::NewGuid().ToString('D')

if (Get-NetRoute -DestinationPrefix $prefix -ErrorAction SilentlyContinue) { throw 'Traffic test route already exists.' }
if (Get-NetAdapter -Name $adapterName -ErrorAction SilentlyContinue) { throw 'Traffic test adapter already exists.' }

function Open-Process([string]$File, [string[]]$Arguments, [string]$Directory) {
    $si = [Diagnostics.ProcessStartInfo]::new()
    $si.FileName = $File
    $si.WorkingDirectory = $Directory
    $si.UseShellExecute = $false
    $si.RedirectStandardInput = $true
    $si.RedirectStandardOutput = $true
    $si.StandardInputEncoding = $utf8
    foreach ($arg in $Arguments) { $si.ArgumentList.Add($arg) }
    return [Diagnostics.Process]::Start($si)
}

function Wait-Port([int]$Port) {
    for ($i = 0; $i -lt 40; $i++) {
        if ($server.HasExited) { throw 'Synthetic VLESS peer exited before listening.' }
        $socket = [Net.Sockets.TcpClient]::new()
        try {
            $socket.Connect([Net.IPAddress]::Loopback, $Port)
            return
        } catch [Net.Sockets.SocketException] {
            Start-Sleep -Milliseconds 125
        } finally { $socket.Dispose() }
    }
    throw 'Synthetic VLESS peer did not listen.'
}

function Assert-TunRoute {
    $index = (Get-NetAdapter -Name $adapterName -ErrorAction Stop).ifIndex
    $routes = @(Get-NetRoute -DestinationPrefix $prefix -ErrorAction Stop)
    if ($routes.Count -ne 1 -or $routes[0].InterfaceIndex -ne $index) {
        throw 'The test destination is not exclusively on the Nora adapter.'
    }
}

function Wait-TunAddress {
    $index = (Get-NetAdapter -Name $adapterName -ErrorAction Stop).ifIndex
    for ($i = 0; $i -lt 40; $i++) {
        $address = Get-NetIPAddress -InterfaceIndex $index -AddressFamily IPv4 -IPAddress '198.18.6.1' -ErrorAction SilentlyContinue
        if ($address.AddressState -eq 'Preferred') { return }
        Start-Sleep -Milliseconds 125
    }
    throw 'The Windows adapter did not acquire its benchmark IPv4 source address.'
}

function New-VlessOutbound([string]$Id) {
    return @{tag = 'vpn'; protocol = 'vless'; settings = @{vnext = @(@{
        address = '127.0.0.1'; port = $peerPort; users = @(@{id = $Id; encryption = 'none'})
    })}}
}

function Start-Helper([string]$Id, [int]$ControlPort = 0) {
    # Lab transport is VLESS on loopback only. This never relaxes app TLS policy.
    $inbound = if ($ControlPort -ne 0) {
        @{listen = '127.0.0.1'; port = $ControlPort; protocol = 'socks'; settings = @{auth = 'noauth'; udp = $false}}
    } else {
        @{port = 0; protocol = 'tun'; settings = @{
            name = $adapterName; gateway = @('198.18.6.1/30'); mtu = 1400
            # The peer is loopback and this lab owns only one /32. Never use this setting for full routing.
            autoSystemRoutingTable = @($prefix); autoOutboundsInterface = ''
        }}
    }
    $profile = @{
        log = @{loglevel = 'none'}
        inbounds = @($inbound)
        outbounds = @((New-VlessOutbound $Id))
    } | ConvertTo-Json -Depth 15 -Compress
    $p = Open-Process $helper @() $runtime
    try {
        $data = $utf8.GetBytes($profile)
        $size = [BitConverter]::GetBytes([uint32]$data.Length)
        $pipe = $p.StandardInput.BaseStream
        $pipe.Write($size, 0, $size.Length)
        $pipe.Write($data, 0, $data.Length)
        $pipe.Flush()
        $line = $p.StandardOutput.ReadLineAsync()
        if (!$line.Wait(25000) -or $line.Result -ne 'ENGINE_STARTED') { throw 'Traffic-test helper failed to start.' }
        if ($ControlPort -eq 0) {
            Wait-TunAddress
            Assert-TunRoute
        }
        return $p
    } catch {
        Stop-OwnedProcess $p
        throw
    }
}

function Close-Helper($Process) {
    $Process.StandardInput.Close()
    if (!$Process.WaitForExit(15000) -or $Process.ExitCode -ne 0 -or $Process.StandardOutput.ReadLine() -ne 'ENGINE_STOPPED') {
        throw 'Traffic-test helper did not stop cleanly.'
    }
    if (Get-NetRoute -DestinationPrefix $prefix -ErrorAction SilentlyContinue) { throw 'Traffic-test route was not removed.' }
}

function Stop-OwnedProcess($Process) {
    if ($null -eq $Process) { return }
    if (!$Process.HasExited) {
        $Process.StandardInput.Close()
        if (!$Process.WaitForExit(3000)) {
            $Process.Kill($true)
            $null = $Process.WaitForExit(4000)
        }
    }
    $Process.Dispose()
}

function Read-ThroughTunnel {
    # Assert route before each probe. No proxy configuration or public server is involved.
    Assert-TunRoute
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(8)
    try { return $client.GetStringAsync('http://198.18.7.2:80/nora-tun-check').GetAwaiter().GetResult() }
    finally { $client.Dispose() }
}

$origin = $null
$server = $null
$tunnel = $null
$originSource = Join-Path $PSScriptRoot 'live_origin.py'
$portFile = Join-Path $runtime ($marker + '.port')
try {
    $python = Get-Command python -CommandType Application -ErrorAction Stop | Select-Object -First 1
    $origin = Open-Process $python.Source @('-u', $originSource, $portFile, $marker) $runtime
    for ($i = 0; !(Test-Path $portFile); $i++) {
        if ($origin.HasExited -or $i -ge 40) { throw 'Local HTTP origin did not listen.' }
        Start-Sleep -Milliseconds 125
    }
    $originPort = [int](Get-Content -Raw $portFile)
    if ($originPort -lt 1 -or $originPort -gt 65535) { throw 'Invalid test origin port.' }
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    try { $listener.Start(); $peerPort = $listener.LocalEndpoint.Port }
    finally { $listener.Stop() }

    $peer = @{
        log = @{loglevel = 'none'}
        inbounds = @(@{listen = '127.0.0.1'; port = $peerPort; protocol = 'vless'; settings = @{
            decryption = 'none'; clients = @(@{id = $userId})
        }})
        # Recent Xray builds block private destinations for VLESS peers by default.
        # This fixture may reach only the synthetic HTTP origin bound to loopback.
        # No shipped profile or production protection is changed.
        outbounds = @(@{protocol = 'freedom'; settings = @{
            redirect = "127.0.0.1:$originPort"
            finalRules = @(
                @{action = 'allow'; network = 'tcp'; ip = @('127.0.0.1/32'); port = "$originPort"}
                @{action = 'block'}
            )
        }})
    } | ConvertTo-Json -Depth 15 -Compress
    $server = Open-Process $xray @('run', '-config', 'stdin:') (Split-Path $xray)
    $server.StandardInput.Write($peer)
    $server.StandardInput.Close()
    Wait-Port $peerPort

    # Verify the same VLESS outbound works via local SOCKS before testing Windows routing.
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    try { $listener.Start(); $controlPort = $listener.LocalEndpoint.Port }
    finally { $listener.Stop() }
    $tunnel = Start-Helper $userId $controlPort
    $payload = & curl.exe --silent --show-error --fail --max-time 8 --noproxy "" --socks5 "127.0.0.1:$controlPort" "http://198.18.7.2:80/nora-tun-check"
    if ($LASTEXITCODE -ne 0 -or $payload -cne $marker) { throw 'Control HTTP request failed through the VLESS peer.' }
    Close-Helper $tunnel
    $tunnel.Dispose()
    $tunnel = $null
    Write-Host 'Synthetic VLESS peer and HTTP origin verified via local SOCKS.'

    $tunnel = Start-Helper $userId
    if ((Read-ThroughTunnel) -cne $marker) { throw 'Wrong HTTP response through the Nora TUN.' }
    $beforeTrial = (Get-NetAdapter -Name $adapterName).ifIndex
    # The deliberately wrong ID can only reach the local VLESS peer. A trial
    # must leave both the old peer and the original adapter in service.
    $bad = @{log = @{loglevel = 'none'}; outbounds = @((New-VlessOutbound ([Guid]::NewGuid().ToString('D'))))} | ConvertTo-Json -Depth 15 -Compress
    $trial = $utf8.GetBytes($bad)
    $stream = $tunnel.StandardInput.BaseStream
    $stream.WriteByte(83)
    $stream.Write([BitConverter]::GetBytes([uint32]$trial.Length), 0, 4)
    $stream.Write($trial, 0, $trial.Length)
    $stream.Flush()
    $decision = $tunnel.StandardOutput.ReadLineAsync()
    if (!$decision.Wait(14000) -or $decision.Result -ne 'KEPT') { throw 'Expected a failed trial.' }
    if ((Get-NetAdapter -Name $adapterName).ifIndex -ne $beforeTrial -or (Read-ThroughTunnel) -cne $marker) {
        throw 'Rejected trial disrupted the active tunnel.'
    }
    Write-Host 'Rejected live switch retained the adapter and the original HTTP path.'
    Close-Helper $tunnel
    $tunnel.Dispose()
    $tunnel = $null

    $tunnel = Start-Helper ([Guid]::NewGuid().ToString('D'))
    $rejected = $false
    try { $null = Read-ThroughTunnel }
    catch {
        $cause = $_.Exception.GetBaseException()
        if ($cause -is [Net.Http.HttpRequestException] -or $_.Exception.InnerException -is [Net.Http.HttpRequestException] -or $cause -is [OperationCanceledException] -or $cause -is [TimeoutException]) {
            $rejected = $true
        } else { throw }
    }
    if (!$rejected) { throw 'The VLESS peer accepted an unrecognized ID.' }
    Close-Helper $tunnel
    $tunnel.Dispose()
    $tunnel = $null
    Write-Host 'Routed HTTP payload, rejection with wrong VLESS ID, and route restoration verified.'
} finally {
    Stop-OwnedProcess $tunnel
    Stop-OwnedProcess $server
    Stop-OwnedProcess $origin
    if (Test-Path $portFile) { Remove-Item $portFile }
}
