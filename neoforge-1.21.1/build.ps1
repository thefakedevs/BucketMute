param(
    [string] $Libraries = (Join-Path $env:APPDATA 'PrismLauncher\libraries'),
    [string] $VoiceChatJar = (Join-Path $env:APPDATA 'PrismLauncher\instances\1.21.1\minecraft\mods\voicechat-neoforge-1.21.1-2.6.28.jar'),
    [string] $GameSuite = (Join-Path $PSScriptRoot '..\game-suite'),
    [switch] $Test,
    [switch] $Probe
)
$ErrorActionPreference = 'Stop'
$paths = @(
    'net\neoforged\neoforge\21.1.268\neoforge-21.1.268-client.jar'
    'net\neoforged\neoforge\21.1.268\neoforge-21.1.268-universal.jar'
    'net\minecraft\client\1.21.1-20240808.144430\client-1.21.1-20240808.144430-srg.jar'
    'net\neoforged\bus\8.0.5\bus-8.0.5.jar'
    'net\neoforged\fancymodloader\loader\4.0.45\loader-4.0.45.jar'
    'net\neoforged\mergetool\2.0.0\mergetool-2.0.0-api.jar'
    'net\fabricmc\sponge-mixin\0.16.4+mixin.0.8.7\sponge-mixin-0.16.4+mixin.0.8.7.jar'
    'com\mojang\authlib\6.0.54\authlib-6.0.54.jar'
    'com\mojang\brigadier\1.3.10\brigadier-1.3.10.jar'
    'com\mojang\datafixerupper\8.0.16\datafixerupper-8.0.16.jar'
    'com\google\guava\guava\32.1.2-jre\guava-32.1.2-jre.jar'
    'io\netty\netty-common\4.1.97.Final\netty-common-4.1.97.Final.jar'
    'io\netty\netty-buffer\4.1.97.Final\netty-buffer-4.1.97.Final.jar'
    'org\joml\joml\1.10.5\joml-1.10.5.jar'
    'org\lwjgl\lwjgl-glfw\3.3.3\lwjgl-glfw-3.3.3.jar'
    'org\lwjgl\lwjgl\3.3.3\lwjgl-3.3.3.jar'
)
$classpath = foreach ($path in $paths) {
    (Get-Item -LiteralPath (Join-Path $Libraries $path)).FullName
}
$classpath += (Get-Item -LiteralPath $VoiceChatJar).FullName

$artifactScript = Join-Path $GameSuite 'mod_artifacts.py'
if (!(Test-Path -LiteralPath $artifactScript)) {
    throw 'Pass -GameSuite with the path to the built svo-game neoforge-1.21.1 directory.'
}
$artifacts = python $artifactScript | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Could not resolve the SvoCraft build artifacts.' }
$classpath += (Get-Item -LiteralPath $artifacts.svocraft).FullName
$classpath += (Get-Item -LiteralPath $artifacts.svoruntime).FullName

$metadata = Get-Content -Raw -LiteralPath "$PSScriptRoot\src\main\resources\META-INF\neoforge.mods.toml"
if ($metadata -notmatch '(?m)^version="([0-9A-Za-z.-]+)"') { throw 'Missing SvoVoice version' }
$target = Join-Path $PSScriptRoot "build\svovoice-$($Matches[1])-1.21.1-neoforge.jar"
$buildDir = Join-Path $PSScriptRoot ("build\classes-" + [guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path $buildDir -Force
try {
    foreach ($part in @('main','test')) {
        if ($part -eq 'test' -and !$Test) { break }
        $root = Join-Path $PSScriptRoot "src\$part"
        $sources = @((Get-ChildItem -LiteralPath "$root\java" -Recurse -File -Filter '*.java').FullName)
        & javac -proc:none --release 21 -encoding UTF-8 -classpath (($classpath + $buildDir) -join ';') -d $buildDir @sources
        if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
        if ($part -eq 'main') {
            & jar --create --file $target --date=2026-01-01T00:00:00Z -C $buildDir . -C "$root\resources" .
            if ($LASTEXITCODE -ne 0) { throw 'Packaging failed' }
            Get-FileHash -LiteralPath $target -Algorithm SHA256 | Format-List Path,Hash
            if ($Probe) {
                $probeRoot = Join-Path $PSScriptRoot 'src\probe'
                $probeDir = New-Item -ItemType Directory -Path "$buildDir\probe"
                $probeSources = @((Get-ChildItem "$probeRoot\java" -Recurse -Filter '*.java').FullName)
                $mods = Split-Path -Parent $VoiceChatJar
                $deps = $classpath + $target + (Get-ChildItem "$mods\PlayerRevive_NEO*.jar").FullName + (Get-ChildItem "$mods\CreativeCore_NEO*.jar").FullName
                & javac -proc:none --release 21 -encoding UTF-8 -classpath ($deps -join ';') -d $probeDir.FullName @probeSources
                if ($LASTEXITCODE -ne 0) { throw 'Probe compilation failed' }
                & jar --create --file "$PSScriptRoot\build\voice-probe.jar" --date=2026-01-01T00:00:00Z -C $probeDir.FullName . -C "$probeRoot\resources" .
                if ($LASTEXITCODE -ne 0) { throw 'Probe packaging failed' }
            }
        } else {
            & java -classpath $buildDir ru.lavafrai.svocraft.voice.VoiceRosterTest
            if ($LASTEXITCODE -ne 0) { throw 'Tests failed' }
        }
    }
} finally {
    $base = (Resolve-Path -LiteralPath "$PSScriptRoot\build").Path
    $path = (Resolve-Path -LiteralPath $buildDir).Path
    if ((Split-Path -Parent $path) -eq $base -and (Split-Path -Leaf $path) -match '^classes-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $path -Recurse -Force
    }
}
