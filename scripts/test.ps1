$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Project build failed before tests.' }

$testSources = @(
    Get-Item (Join-Path $projectRoot 'src\test\java\edu\ai_fog\decision\DecisionPolicyTest.java')
    Get-Item (Join-Path $projectRoot 'src\test\java\edu\ai_fog\decision\GlobalPlannerTest.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\DecisionEngine.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\CandidateEligibility.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\AiDecisionException.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\PlacementAdvisor.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GlobalPlanner.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GlobalProblem.java')
)
if ($testSources.Count -eq 0) { throw 'No Java test sources were found.' }
$testBuildDir = Join-Path $projectRoot 'build\test-classes'
New-Item -ItemType Directory -Force -Path $testBuildDir | Out-Null
$argFile = Join-Path $projectRoot 'build\javac-test-sources.txt'
$lines = $testSources | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
[System.IO.File]::WriteAllLines($argFile, $lines, [System.Text.Encoding]::ASCII)
javac -encoding UTF-8 -d $testBuildDir "@$argFile"
if ($LASTEXITCODE -ne 0) { throw "Test compilation failed with code $LASTEXITCODE" }
java -ea -cp $testBuildDir edu.ai_fog.decision.DecisionPolicyTest
if ($LASTEXITCODE -ne 0) { throw "Tests failed with code $LASTEXITCODE" }
java -ea -cp $testBuildDir edu.ai_fog.decision.GlobalPlannerTest
if ($LASTEXITCODE -ne 0) { throw "Global planner tests failed with code $LASTEXITCODE" }

& (Join-Path $PSScriptRoot 'prepare-security.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Could not create local test certificates.' }
$jars = @(Get-ChildItem (Join-Path $projectRoot 'vendor\iFogSim2\jars') -Filter '*.jar' -File -Recurse |
    ForEach-Object { $_.FullName })
$jarClassPath = $jars -join [System.IO.Path]::PathSeparator
$securityTestDir = Join-Path $projectRoot 'build\security-test-classes'
New-Item -ItemType Directory -Force -Path $securityTestDir | Out-Null
$securitySources = @(
    Get-Item (Join-Path $projectRoot 'src\test\java\edu\ai_fog\security\SecurityBoundaryTest.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\DecisionEngine.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\CandidateEligibility.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GlobalProblem.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GlobalPlanner.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GlobalDecisionEngine.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\security\TlsSupport.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\security\SecureDecisionGateway.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\security\SecureDecisionEngineClient.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\security\SecureGlobalDecisionEngineClient.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GeminiDecisionEngine.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\GeminiGlobalDecisionEngine.java')
)
$securityArgFile = Join-Path $projectRoot 'build\javac-security-test-sources.txt'
$securityLines = $securitySources | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
[System.IO.File]::WriteAllLines($securityArgFile, $securityLines, [System.Text.Encoding]::ASCII)
javac -encoding UTF-8 -cp $jarClassPath -d $securityTestDir "@$securityArgFile"
if ($LASTEXITCODE -ne 0) { throw "Security test compilation failed with code $LASTEXITCODE" }
java -ea -cp "$securityTestDir$([System.IO.Path]::PathSeparator)$jarClassPath" edu.ai_fog.security.SecurityBoundaryTest
if ($LASTEXITCODE -ne 0) { throw "Security tests failed with code $LASTEXITCODE" }
