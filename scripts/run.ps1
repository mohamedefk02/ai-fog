param(
    [ValidateSet('cloud', 'heuristic', 'ai')][string]$Strategy = 'heuristic',
    [ValidateSet('baseline', 'high-latency', 'scarce', 'untrusted-b', 'fog-a-down', 'congested', 'high-load', 'no-feasible')][string]$Scenario = 'baseline',
    [int]$Run = 1,
    [long]$Seed = 42,
    [string]$OutputDirectory = 'results',
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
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
java "-DaiFog.output=$output" -cp $classpath edu.ai_fog.simulation.AiFogSimulation $Strategy $Scenario $Run $Seed
if ($LASTEXITCODE -ne 0) { throw "Simulation exited with code $LASTEXITCODE" }
