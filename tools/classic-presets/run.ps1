$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$src = "$repo/src/main/java/com/ae2addon/block/multiblock"
$property = Select-String -Path "$repo/gradle.properties" -Pattern '^org\.gradle\.java\.home=(.+)$'
$jdk = if ($property) { $property.Matches[0].Groups[1].Value.Trim() }
if (-not (Test-Path "$jdk/bin/javac.exe")) { $jdk = $env:JAVA_HOME }
if (-not (Test-Path "$jdk/bin/javac.exe")) { throw 'Set org.gradle.java.home or JAVA_HOME to JDK 17' }

$out = Join-Path ([IO.Path]::GetTempPath()) ("classic-presets-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $out | Out-Null
try {
    # Compile the pure layer before exposing any platform stubs.
    $sources = @("$src/city/Pos.java", "$src/city/Facing.java")
    $sources += (Get-ChildItem -LiteralPath "$src/preset" -Filter '*.java' -File).FullName
    & "$jdk/bin/javac.exe" -encoding UTF-8 --release 17 -classpath $out -d $out @sources
    if ($LASTEXITCODE) { throw "preset compilation failed ($LASTEXITCODE)" }

    $tests = @("$src/IntegratedCpuStructure.java", "$src/StructureMatcher.java")
    $tests += (Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java' -Recurse -File).FullName
    & "$jdk/bin/javac.exe" -encoding UTF-8 --release 17 -classpath $out -d $out @tests
    if ($LASTEXITCODE) { throw "fixture compilation failed ($LASTEXITCODE)" }

    & "$jdk/bin/java.exe" -cp "$out;$repo/src/main/resources" com.ae2addon.block.multiblock.preset.ClassicHarness
    if ($LASTEXITCODE) { throw "ClassicHarness failed ($LASTEXITCODE)" }
} finally {
    if ((Split-Path $out -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and
        (Split-Path $out -Leaf) -match '^classic-presets-[0-9a-f-]{36}$') {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
