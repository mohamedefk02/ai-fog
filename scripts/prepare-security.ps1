$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$securityDir = Join-Path $projectRoot '.security'
$dotenvPath = Join-Path $projectRoot '.env'
if (-not (Test-Path -LiteralPath $dotenvPath)) {
    $examplePath = Join-Path $projectRoot '.env.example'
    if (Test-Path -LiteralPath $examplePath) {
        Copy-Item -LiteralPath $examplePath -Destination $dotenvPath
    } else {
        [System.IO.File]::WriteAllText($dotenvPath, '', [System.Text.Encoding]::UTF8)
    }
}

$storePassword = $null
foreach ($line in Get-Content -LiteralPath $dotenvPath) {
    if ($line -match '^\s*AI_FOG_TLS_STORE_PASSWORD\s*=\s*(.*?)\s*$') {
        $storePassword = $Matches[1].Trim().Trim('"').Trim("'")
        break
    }
}
if ([string]::IsNullOrWhiteSpace($storePassword)) {
    $randomBytes = New-Object byte[] 24
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($randomBytes)
    $storePassword = [Convert]::ToBase64String($randomBytes).Replace('+', 'A').Replace('/', 'B').TrimEnd('=')
    [System.IO.File]::AppendAllText($dotenvPath, "`r`nAI_FOG_TLS_STORE_PASSWORD=$storePassword`r`n", [System.Text.Encoding]::UTF8)
}
if ($storePassword.Length -lt 20) { throw 'AI_FOG_TLS_STORE_PASSWORD must be at least 20 characters.' }
$env:AI_FOG_TLS_STORE_PASSWORD = $storePassword

$keytool = (Get-Command keytool -ErrorAction Stop).Source
New-Item -ItemType Directory -Force -Path $securityDir | Out-Null
$gatewayKeyStore = Join-Path $securityDir 'gateway-identity.p12'
$clientKeyStore = Join-Path $securityDir 'simulator-identity.p12'
$gatewayTrustStore = Join-Path $securityDir 'gateway-trust.p12'
$clientTrustStore = Join-Path $securityDir 'simulator-trust.p12'
$gatewayCert = Join-Path $securityDir 'gateway-public.cer'
$clientCert = Join-Path $securityDir 'simulator-public.cer'
$allStores = @($gatewayKeyStore, $clientKeyStore, $gatewayTrustStore, $clientTrustStore)
if (($allStores | Where-Object { -not (Test-Path -LiteralPath $_) }).Count -eq 0) {
    & $keytool -list -keystore $gatewayKeyStore -storepass:env AI_FOG_TLS_STORE_PASSWORD | Out-Null
    if ($LASTEXITCODE -eq 0) {
        $env:AI_FOG_SERVER_KEYSTORE = $gatewayKeyStore
        $env:AI_FOG_SERVER_TRUSTSTORE = $gatewayTrustStore
        $env:AI_FOG_CLIENT_KEYSTORE = $clientKeyStore
        $env:AI_FOG_CLIENT_TRUSTSTORE = $clientTrustStore
        Write-Host 'Using existing local mTLS certificates under .security.'
        return
    }
}
foreach ($path in @($gatewayKeyStore, $clientKeyStore, $gatewayTrustStore, $clientTrustStore, $gatewayCert, $clientCert)) {
    if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path -Force }
}

& $keytool -genkeypair -alias ai-fog-gateway -keyalg RSA -keysize 3072 -validity 365 `
    -dname 'CN=AI-Fog Local Decision Gateway' -ext 'SAN=ip:127.0.0.1,dns:localhost' `
    -storetype PKCS12 -keystore $gatewayKeyStore -storepass:env AI_FOG_TLS_STORE_PASSWORD `
    -keypass:env AI_FOG_TLS_STORE_PASSWORD | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not create the gateway TLS identity.' }
& $keytool -genkeypair -alias ai-fog-simulator -keyalg RSA -keysize 3072 -validity 365 `
    -dname 'CN=AI-Fog Simulator Client' -storetype PKCS12 -keystore $clientKeyStore `
    -storepass:env AI_FOG_TLS_STORE_PASSWORD -keypass:env AI_FOG_TLS_STORE_PASSWORD | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not create the simulator TLS identity.' }
& $keytool -exportcert -rfc -alias ai-fog-gateway -keystore $gatewayKeyStore `
    -storepass:env AI_FOG_TLS_STORE_PASSWORD -file $gatewayCert | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not export the gateway certificate.' }
& $keytool -exportcert -rfc -alias ai-fog-simulator -keystore $clientKeyStore `
    -storepass:env AI_FOG_TLS_STORE_PASSWORD -file $clientCert | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not export the simulator certificate.' }
& $keytool -importcert -noprompt -alias ai-fog-simulator -file $clientCert `
    -storetype PKCS12 -keystore $gatewayTrustStore -storepass:env AI_FOG_TLS_STORE_PASSWORD | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not trust the simulator client certificate.' }
& $keytool -importcert -noprompt -alias ai-fog-gateway -file $gatewayCert `
    -storetype PKCS12 -keystore $clientTrustStore -storepass:env AI_FOG_TLS_STORE_PASSWORD | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not trust the gateway certificate.' }

$env:AI_FOG_SERVER_KEYSTORE = $gatewayKeyStore
$env:AI_FOG_SERVER_TRUSTSTORE = $gatewayTrustStore
$env:AI_FOG_CLIENT_KEYSTORE = $clientKeyStore
$env:AI_FOG_CLIENT_TRUSTSTORE = $clientTrustStore
Write-Host 'Created local mTLS certificates under .security (ignored by Git).'
