param(
    [string]$BuildDirectory = 'build\classes'
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$vendorRoot = Join-Path $projectRoot 'vendor\iFogSim2'
if (-not (Test-Path (Join-Path $vendorRoot 'src\org\fog\placement\ModulePlacement.java'))) {
    throw 'The vendored iFogSim2 source is missing.'
}

$resolvedBuild = [System.IO.Path]::GetFullPath((Join-Path $projectRoot $BuildDirectory))
New-Item -ItemType Directory -Force -Path $resolvedBuild | Out-Null
$jarFiles = @(Get-ChildItem (Join-Path $vendorRoot 'jars') -Filter '*.jar' -File -Recurse |
    ForEach-Object { $_.FullName })
if ($jarFiles.Count -eq 0) { throw 'No iFogSim2 dependency JARs were found.' }
$classpath = $jarFiles -join [System.IO.Path]::PathSeparator
$sources = @(
    Get-ChildItem (Join-Path $vendorRoot 'src') -Filter '*.java' -File -Recurse
    Get-ChildItem (Join-Path $projectRoot 'src\main\java') -Filter '*.java' -File -Recurse
)
$argFile = Join-Path $projectRoot 'build\javac-sources.txt'
New-Item -ItemType Directory -Force -Path (Split-Path $argFile) | Out-Null
$lines = $sources | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
[System.IO.File]::WriteAllLines($argFile, $lines, [System.Text.Encoding]::ASCII)

Write-Host "Compiling $($sources.Count) Java sources"
javac -encoding UTF-8 -cp "$classpath" -d $resolvedBuild "@$argFile"
if ($LASTEXITCODE -ne 0) { throw "javac exited with code $LASTEXITCODE" }
Write-Host "Compiled classes: $resolvedBuild"
