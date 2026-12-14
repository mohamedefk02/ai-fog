param(
    [string]$OutputDirectory = 'results\experiment',
    [string[]]$Scenarios = @('baseline', 'congested', 'untrusted-b'),
    [int[]]$Seeds = @(42, 43, 44),
    [switch]$ForceAiFallback
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$outputPath = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) { $OutputDirectory } else { Join-Path $projectRoot $OutputDirectory }
$output = [System.IO.Path]::GetFullPath($outputPath)
New-Item -ItemType Directory -Force -Path $output | Out-Null
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }

$strategies = @('cloud', 'heuristic', 'ai')
$run = 0
foreach ($scenario in $Scenarios) {
    foreach ($seed in $Seeds) {
        foreach ($strategy in $strategies) {
            $run++
            Write-Host "Experiment $run : $strategy / $scenario / seed $seed"
            if ($ForceAiFallback -and $strategy -eq 'ai') {
                & (Join-Path $PSScriptRoot 'run.ps1') -Strategy $strategy -Scenario $scenario `
                    -Run $run -Seed $seed -OutputDirectory $output -SkipBuild -ForceAiFallback
            } else {
                & (Join-Path $PSScriptRoot 'run.ps1') -Strategy $strategy -Scenario $scenario `
                    -Run $run -Seed $seed -OutputDirectory $output -SkipBuild
            }
            if ($LASTEXITCODE -ne 0) { throw "Experiment failed: $strategy / $scenario / $seed" }
        }
    }
}
Write-Host "Completed $run simulations. Results: $output"
