$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$src = "$repo/src/main/java/com/ae2addon/crafting"
$jdk = (Select-String -Path "$repo/gradle.properties" -Pattern '^org.gradle.java.home=(.+)$').Matches[0].Groups[1].Value
if (-not (Test-Path "$jdk/bin/javac.exe")) { $jdk = $env:JAVA_HOME }
$out = Join-Path ([IO.Path]::GetTempPath()) ("estimate-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $out | Out-Null
try {
    # Open cache fields in temporary copies only. No extra queries to observe the ledgers.
    $sources = @(Get-ChildItem "$PSScriptRoot/stubs/*.java" | ForEach-Object FullName)
    foreach ($path in "$PSScriptRoot/LegacyEstimator.java", "$src/RequirementCalculator.java") {
        $file = Join-Path $out (Split-Path $path -Leaf)
        $code = [IO.File]::ReadAllText($path) -replace 'private static final (class (GridCache|CachedNeeds)|WeakHashMap)', 'static final $1'
        [IO.File]::WriteAllText($file, $code, [Text.UTF8Encoding]::new($false))
        $sources += $file
    }
    $sources += "$src/RequirementEstimator.java"
    $sources += "$PSScriptRoot/EstimateHarness.java"
    & "$jdk/bin/javac.exe" -encoding UTF-8 --release 17 -d $out @sources
    if ($LASTEXITCODE) { throw "javac failed ($LASTEXITCODE)" }
    & "$jdk/bin/java.exe" -Xss32m -Xmx1g -cp $out com.ae2addon.crafting.EstimateHarness
    if ($LASTEXITCODE) { throw "harness failed ($LASTEXITCODE)" }
} finally {
    if ((Split-Path $out -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and
        (Split-Path $out -Leaf) -match '^estimate-[0-9a-f-]{36}$') {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
