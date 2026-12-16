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

function Start-Helper([string]$Id) {
    # Lab transport is VLESS on loopback only. This never relaxes app TLS policy.
    $profile = @{
        log = @{loglevel = 'none'}
        inbounds = @(@{port = 0; protocol = 'tun'; settings = @{
            name = $adapterName; gateway = @('169.254.82.1/30'); mtu = 1400
            autoSystemRoutingTable = @($prefix)
        }})
        outbounds = @(@{protocol = 'vless'; settings = @{vnext = @(@{
            address = '127.0.0.1'; port = $peerPort; users = @(@{id = $Id; encryption = 'none'})
        })}})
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
        Assert-TunRoute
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
    $client.Timeout = [TimeSpan]::FromSeconds(4)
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
        outbounds = @(@{protocol = 'freedom'; settings = @{redirect = "127.0.0.1:$originPort"}})
    } | ConvertTo-Json -Depth 15 -Compress
    $server = Open-Process $xray @('run', '-config', 'stdin:') (Split-Path $xray)
    $server.StandardInput.Write($peer)
    $server.StandardInput.Close()
    Wait-Port $peerPort

    $tunnel = Start-Helper $userId
    if ((Read-ThroughTunnel) -cne $marker) { throw 'Wrong HTTP response through the Nora TUN.' }
    Close-Helper $tunnel
    $tunnel.Dispose()
    $tunnel = $null

    $tunnel = Start-Helper ([Guid]::NewGuid().ToString('D'))
    $rejected = $false
    try { $null = Read-ThroughTunnel }
    catch [Net.Http.HttpRequestException] { $rejected = $true }
    catch [OperationCanceledException] { $rejected = $true }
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
