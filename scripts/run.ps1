param(
    [ValidateSet('cloud', 'heuristic', 'ai')][string]$Strategy = 'heuristic',
    [ValidateSet('baseline', 'high-latency', 'scarce', 'untrusted-b', 'fog-a-down', 'congested', 'high-load', 'no-feasible')][string]$Scenario = 'baseline',
    [int]$Run = 1,
    [long]$Seed = 42,
    [string]$OutputDirectory = 'results',
    [switch]$SkipBuild,
    [switch]$ForceAiFallback
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if ($ForceAiFallback) {
    [Environment]::SetEnvironmentVariable('GEMINI_API_KEY', $null, 'Process')
} else {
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
java "-DaiFog.output=$output" -cp $classpath edu.ai_fog.simulation.AiFogSimulation $Strategy $Scenario $Run $Seed
if ($LASTEXITCODE -ne 0) { throw "Simulation exited with code $LASTEXITCODE" }
