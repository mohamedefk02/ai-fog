param(
    [string]$OutputDirectory = 'results\experiment',
    [string[]]$Scenarios = @('baseline', 'congested', 'untrusted-b'),
    [int[]]$Seeds = @(42, 43, 44),
    [ValidateSet('cloud', 'heuristic', 'ai', 'oracle', 'local-search', 'ai-global')]
    [string[]]$Strategies = @('cloud', 'heuristic', 'local-search', 'oracle')
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$outputPath = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) { $OutputDirectory } else { Join-Path $projectRoot $OutputDirectory }
$output = [System.IO.Path]::GetFullPath($outputPath)
New-Item -ItemType Directory -Force -Path $output | Out-Null
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }

$run = 0
foreach ($scenario in $Scenarios) {
    foreach ($seed in $Seeds) {
        foreach ($strategy in $Strategies) {
            $run++
            Write-Host "Experiment $run : $strategy / $scenario / seed $seed"
            & (Join-Path $PSScriptRoot 'run.ps1') -Strategy $strategy -Scenario $scenario `
                -Run $run -Seed $seed -OutputDirectory $output -SkipBuild
            if ($LASTEXITCODE -ne 0) { throw "Experiment failed: $strategy / $scenario / $seed" }
        }
    }
}
Write-Host "Completed $run simulations. Results: $output"
