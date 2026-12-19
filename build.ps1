param(
    [string]$GameJar = 'C:\Users\wato\Downloads\Mindustry.jar'
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$classes = Join-Path $root 'build\classes'
if (-not (Test-Path -LiteralPath $GameJar)) { throw "Mindustry JAR not found: $GameJar" }
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$sourceFiles = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\main\java') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($sourceFiles.Count -eq 0) { throw 'No Java source files found.' }
& javac --release 8 -encoding UTF-8 -cp $GameJar -d $classes @sourceFiles
if ($LASTEXITCODE -ne 0) { throw 'javac failed.' }
Copy-Item -LiteralPath (Join-Path $root 'mod.hjson') -Destination $classes -Force
$artifact = Join-Path $root 'build\chat-plus-plus.jar'
if (Test-Path -LiteralPath $artifact) { Remove-Item -LiteralPath $artifact -Force }
& jar --create --file $artifact -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'jar packaging failed.' }
Write-Output "Created $artifact"