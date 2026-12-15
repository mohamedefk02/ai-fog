param(
    [ValidateSet('cloud', 'heuristic', 'ai', 'oracle', 'local-search', 'ai-global')][string]$Strategy = 'heuristic',
    [ValidateSet('baseline', 'high-latency', 'scarce', 'untrusted-b', 'fog-a-down', 'congested', 'high-load', 'high-risk-b', 'no-feasible')][string]$Scenario = 'baseline',
    [int]$Run = 1,
    [long]$Seed = 42,
    [string]$OutputDirectory = 'results',
    [string]$SystemPrompt = '',
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$previousGatewayMode = $env:AI_FOG_SECURE_GATEWAY
$previousGatewayUrl = $env:AI_FOG_GATEWAY_URL
$previousGeminiKey = $env:GEMINI_API_KEY
$previousSystemPrompt = $env:AI_FOG_SYSTEM_PROMPT
$gatewayProcess = $null
$gatewayProcessId = $null
$gatewayJvmId = $null
$port = if ($env:AI_FOG_GATEWAY_PORT) { [int]$env:AI_FOG_GATEWAY_PORT } else { 9443 }
$dotenvPath = Join-Path $projectRoot '.env'
if (Test-Path -LiteralPath $dotenvPath) {
    foreach ($line in Get-Content -LiteralPath $dotenvPath) {
        if ($line -match '^\s*(GEMINI_API_KEY|GEMINI_MODEL)\s*=\s*(.*?)\s*$') {
            $variable = $Matches[1]
            $value = $Matches[2].Trim()
            if (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                ($value.StartsWith("'") -and $value.EndsWith("'"))) {
                $value = $value.Substring(1, $value.Length - 2)
            }
            if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($variable, 'Process'))) {
                [Environment]::SetEnvironmentVariable($variable, $value, 'Process')
            }
        }
    }
}
if ($Strategy -in @('ai', 'ai-global') -and [string]::IsNullOrWhiteSpace($env:GEMINI_API_KEY)) {
    throw 'The AI strategy requires GEMINI_API_KEY; no heuristic fallback is available.'
}
if (-not $SkipBuild) {
    & (Join-Path $PSScriptRoot 'build.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
}
$buildDir = Join-Path $projectRoot 'build\classes'
$jars = @(Get-ChildItem (Join-Path $projectRoot 'vendor\iFogSim2\jars') -Filter '*.jar' -File -Recurse |
    ForEach-Object { $_.FullName })
$classpath = (@($buildDir) + $jars) -join [System.IO.Path]::PathSeparator
$outputPath = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) { $OutputDirectory } else { Join-Path $projectRoot $OutputDirectory }
$output = [System.IO.Path]::GetFullPath($outputPath)
New-Item -ItemType Directory -Force -Path $output | Out-Null
$gatewayMode = $Strategy -in @('ai', 'ai-global') -and -not [string]::IsNullOrWhiteSpace($env:GEMINI_API_KEY)
if (-not [string]::IsNullOrWhiteSpace($SystemPrompt)) {
    $env:AI_FOG_SYSTEM_PROMPT = $SystemPrompt
}
try {
    if ($gatewayMode) {
        & (Join-Path $PSScriptRoot 'prepare-security.ps1')
        $env:AI_FOG_SECURE_GATEWAY = 'true'
        $portProbe = [System.Net.Sockets.TcpClient]::new()
        $portBusy = $false
        try { $portProbe.Connect('127.0.0.1', $port); $portBusy = $true }
        catch { }
        finally { $portProbe.Dispose() }
        if ($portBusy) { throw "Port $port is already in use; refusing to connect to an existing gateway." }
        $env:AI_FOG_GATEWAY_URL = "https://127.0.0.1:$port/v1/decision"
        $javaPath = (Get-Command java -ErrorAction Stop).Source
        $stdout = Join-Path $output 'security-gateway.stdout.log'
        $stderr = Join-Path $output 'security-gateway.stderr.log'
        $gatewayArgs = "-DaiFog.output=`"$output`" -cp `"$classpath`" edu.ai_fog.security.DecisionGatewayMain"
        $gatewayProcess = Start-Process -FilePath $javaPath -ArgumentList $gatewayArgs `
            -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput $stdout -RedirectStandardError $stderr
        $gatewayProcessId = $gatewayProcess.Id
        Write-Host "Started local mTLS gateway process $gatewayProcessId"
        $ready = $false
        for ($attempt = 0; $attempt -lt 40; $attempt++) {
            $gatewayProcess.Refresh()
            if ($gatewayProcess.HasExited) {
                $details = if (Test-Path $stderr) { Get-Content $stderr -Raw } else { 'No gateway diagnostic was written.' }
                throw "Secure decision gateway exited before startup. $details"
            }
            $tcp = [System.Net.Sockets.TcpClient]::new()
            try {
                $tcp.Connect('127.0.0.1', $port)
                $gatewayProcess.Refresh()
                if ($gatewayProcess.HasExited) { throw 'Gateway process exited while starting.' }
                $ready = $true
            }
            catch { Start-Sleep -Milliseconds 250 }
            finally { $tcp.Dispose() }
            if ($ready) { break }
        }
        if (-not $ready) { throw "Secure decision gateway did not listen on 127.0.0.1:$port" }
        $gatewayProcess.Refresh()
        if ($gatewayProcess.HasExited) { throw 'Secure decision gateway stopped before the simulator connected.' }
        for ($attempt = 0; $attempt -lt 20 -and -not $gatewayJvmId; $attempt++) {
            $gatewayBanner = Get-Content $stdout -Raw
            if ($gatewayBanner -match 'SECURE_GATEWAY listening=127\.0\.0\.1:\d+ mtls=required pid=(\d+)') {
                $gatewayJvmId = [int]$Matches[1]
            } else {
                Start-Sleep -Milliseconds 100
            }
        }
        if (-not $gatewayJvmId) { throw 'Could not identify the secure gateway JVM process.' }
        Write-Host "Secure gateway JVM process $gatewayJvmId is accepting mTLS requests."
        # The simulator uses the mTLS client identity. Keep the provider key only in the gateway process.
        $env:GEMINI_API_KEY = $null
    } else {
        $env:AI_FOG_SECURE_GATEWAY = 'false'
    }

    java "-DaiFog.output=$output" -cp $classpath edu.ai_fog.simulation.AiFogSimulation $Strategy $Scenario $Run $Seed
    if ($LASTEXITCODE -ne 0) { throw "Simulation exited with code $LASTEXITCODE" }
}
finally {
    if ($gatewayJvmId) {
        Stop-Process -Id $gatewayJvmId -Force -ErrorAction SilentlyContinue
    }
    if ($gatewayProcessId) {
        $processToStop = Get-Process -Id $gatewayProcessId -ErrorAction SilentlyContinue
        if ($processToStop) {
            try { $processToStop.Kill() } catch { Stop-Process -Id $gatewayProcessId -Force -ErrorAction SilentlyContinue }
        }
        for ($attempt = 0; $attempt -lt 20; $attempt++) {
            if (-not (Get-Process -Id $gatewayProcessId -ErrorAction SilentlyContinue)) { break }
            Start-Sleep -Milliseconds 100
        }
        if (Get-Process -Id $gatewayProcessId -ErrorAction SilentlyContinue) {
            Write-Warning "Secure gateway process $gatewayProcessId did not stop cleanly."
        } else {
            Write-Host "Stopped local mTLS gateway process $gatewayProcessId"
        }
        if ($gatewayProcess) { $gatewayProcess.Dispose() }
    }
    if ($gatewayMode -and ($gatewayProcessId -or $gatewayJvmId)) {
        $remainingListener = netstat -ano -p tcp | Select-String "127\.0\.0\.1:$port\s+\S+\s+LISTENING\s+(\d+)"
        foreach ($line in $remainingListener) {
            if ($line.Line -match "127\.0\.0\.1:$port\s+\S+\s+LISTENING\s+(\d+)") {
                $remainingPid = [int]$Matches[1]
                if ($remainingPid -eq $gatewayProcessId -or $remainingPid -eq $gatewayJvmId) {
                    Stop-Process -Id $remainingPid -Force -ErrorAction SilentlyContinue
                }
            }
        }
        $verify = [System.Net.Sockets.TcpClient]::new()
        try {
            $verify.Connect('127.0.0.1', $port)
            Write-Warning "Port $port remains open after gateway shutdown."
        } catch { }
        finally { $verify.Dispose() }
    }
    $env:AI_FOG_SECURE_GATEWAY = $previousGatewayMode
    $env:AI_FOG_GATEWAY_URL = $previousGatewayUrl
    $env:GEMINI_API_KEY = $previousGeminiKey
    $env:AI_FOG_SYSTEM_PROMPT = $previousSystemPrompt
}
