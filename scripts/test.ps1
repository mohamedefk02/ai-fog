$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Project build failed before tests.' }

$testSources = @(
    Get-ChildItem (Join-Path $projectRoot 'src\test\java') -Filter '*.java' -File -Recurse
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\DecisionEngine.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\CandidateEligibility.java')
    Get-Item (Join-Path $projectRoot 'src\main\java\edu\ai_fog\decision\PlacementAdvisor.java')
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
