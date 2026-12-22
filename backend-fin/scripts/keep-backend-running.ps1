param(
    [int]$Port = 8091,
    [int]$RetrySeconds = 15
)

$ErrorActionPreference = 'Stop'
$backend = Split-Path -Parent $PSScriptRoot
$logDirectory = Join-Path $backend 'build/watchdog-logs'
New-Item -ItemType Directory -Force -Path $logDirectory | Out-Null
$log = Join-Path $logDirectory 'backend-watchdog.log'
$created = $false
$mutex = [System.Threading.Mutex]::new($true, "Local\RampWayBackendWatchdog-$Port", [ref]$created)
if (-not $created) { $mutex.Dispose(); exit 0 }

function Test-RampWayBackendPort {
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        $connection = $client.ConnectAsync('127.0.0.1', $Port)
        return $connection.Wait(1000) -and $client.Connected
    } catch { return $false }
    finally { $client.Dispose() }
}

try {
    Set-Location -LiteralPath $backend
    $env:SERVER_PORT = [string]$Port
    while ($true) {
        if (Test-RampWayBackendPort) {
            Start-Sleep -Seconds $RetrySeconds
            continue
        }
        try {
            Add-Content -LiteralPath $log -Value "$(Get-Date -Format o) Starting backend"
            & (Join-Path $backend 'gradlew.bat') bootRun --no-daemon *>> $log
            Add-Content -LiteralPath $log -Value "$(Get-Date -Format o) Backend exited: $LASTEXITCODE"
        } catch {
            Add-Content -LiteralPath $log -Value "$(Get-Date -Format o) Start failed: $_"
        }
        Start-Sleep -Seconds $RetrySeconds
    }
} finally {
    $mutex.ReleaseMutex()
    $mutex.Dispose()
}
