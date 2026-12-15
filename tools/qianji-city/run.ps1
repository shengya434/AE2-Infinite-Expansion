$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$src = "$repo/src/main/java/com/ae2addon/block/multiblock/city"
$data = "$repo/docs/1.20.1/city-data"
$property = Select-String -Path "$repo/gradle.properties" -Pattern '^org\.gradle\.java\.home=(.+)$'
$jdk = if ($property) { $property.Matches[0].Groups[1].Value.Trim() }
if (-not (Test-Path "$jdk/bin/javac.exe")) { $jdk = $env:JAVA_HOME }
if (-not (Test-Path "$jdk/bin/javac.exe")) { throw 'Set org.gradle.java.home or JAVA_HOME to JDK 17' }

$out = Join-Path ([IO.Path]::GetTempPath()) ("qianji-city-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $out | Out-Null
try {
    $sources = @(Get-ChildItem -LiteralPath $src, $PSScriptRoot -Filter '*.java' -Recurse -File |
        ForEach-Object FullName)
    # Cases 24-28 compile the actual module counter with test-only platform stubs.
    foreach ($type in 'ModuleCluster','IMultiblockModule','ModuleKind','ModuleCapability',
                       'ModuleAttachResult','ModuleFootprint','DetachReason') {
        $sources += "$src/../module/$type.java"
    }
    & "$jdk/bin/javac.exe" -encoding UTF-8 --release 17 -d $out @sources
    if ($LASTEXITCODE) { throw "javac failed ($LASTEXITCODE)" }

    # Use the built-in JSON reader. Preserve the legend, preset flags and raw rows for Java.
    foreach ($name in 'tower', 'drive', 'assembler', 'cpu') {
        $grid = Get-Content -LiteralPath "$data/$name.json" -Raw -Encoding UTF8 | ConvertFrom-Json
        $lines = @(
            $grid.size_x_y_z -join "`t"
            foreach ($item in $grid.legend.PSObject.Properties) {
                'legend', $item.Name, $item.Value, ($grid.preset_codes -contains $item.Name) -join "`t"
            }
            foreach ($layer in $grid.layers) {
                'layer', $layer.y, $layer.blocks -join "`t"
                $layer.rows
            }
        )
        [IO.File]::WriteAllLines("$out/$name.grid", [string[]]$lines, [Text.UTF8Encoding]::new($false))
    }
    & "$jdk/bin/java.exe" -cp $out CityHarness $data $out
    if ($LASTEXITCODE) { throw "CityHarness failed ($LASTEXITCODE)" }
} finally {
    if ((Split-Path $out -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and
        (Split-Path $out -Leaf) -match '^qianji-city-[0-9a-f-]{36}$') {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
