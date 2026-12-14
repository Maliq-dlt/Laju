# Run from repo root: powershell -NoProfile -File .\check.ps1 [-Android]
param([switch]$Android)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$homeDir = Join-Path $PSScriptRoot '.tmp/home-laju'
$env:TEMP = $env:TMP = $env:TMPDIR = Join-Path $homeDir 'tmp'
[void][IO.Directory]::CreateDirectory($env:TMP)
$env:DOCKER_CONFIG = Join-Path $PSScriptRoot '.tmp/docker'
$env:DENO_DIR = Join-Path $PSScriptRoot '.cache/deno'
$env:DENO_NO_UPDATE_CHECK = '1'
$env:DENO_AUTH_TOKENS = $null
$env:DENO_NO_PROMPT = '1'
# Clear proxy variables so local 127.0.0.1 Docker Auth/PostgREST calls never route through host proxy.
$env:http_proxy = ''
$env:https_proxy = ''
$env:HTTP_PROXY = ''
$env:HTTPS_PROXY = ''
$env:NO_PROXY = '127.0.0.1,localhost'

$deno = Join-Path $PSScriptRoot '.tmp/deno/deno.exe'
if (Test-Path -LiteralPath $deno) {
    if ((Get-FileHash -LiteralPath $deno).Hash -ne '0C4AF03C7512CD49FB3133539A75D4DF13359EA4DC60FBF0029C8303EC061B88') {
        throw 'Unexpected local Deno binary. Verify the Deno 2.9.9 Windows x64 release.'
    }
} else {
    $deno = (Get-Command deno -CommandType Application).Source
}

Set-Location -LiteralPath "$PSScriptRoot/supabase"
& $deno fmt --check
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $deno lint
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $deno check --frozen functions/api-v1/index.ts functions/_shared/owner.ts tests/isolation_test.ts tests/api_v1_test.ts
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $deno task test
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($Android) {
    if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath "$env:JAVA_HOME/bin/java.exe")) {
        $candidates = @(
            'C:\Program Files\Android\Android Studio\jbr',
            (Get-ChildItem -Path "$PSScriptRoot/.tmp" -Recurse -Filter 'javac.exe' -ErrorAction SilentlyContinue |
                Select-Object -First 1 | ForEach-Object { Split-Path (Split-Path $_.FullName -Parent) -Parent })
        ) | Where-Object { $_ -and (Test-Path -LiteralPath "$_/bin/java.exe") }
        $env:JAVA_HOME = $candidates | Select-Object -First 1
    }
    if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath "$env:JAVA_HOME/bin/java.exe")) {
        throw 'Set JAVA_HOME to a valid JDK 17+.'
    }
    if (Test-Path -LiteralPath "$PSScriptRoot/.tmp/sdk/platforms/android-37.0") {
        $env:ANDROID_HOME = Join-Path $PSScriptRoot '.tmp/sdk'
    }
    if (-not $env:ANDROID_HOME) { throw 'Set ANDROID_HOME to a local SDK with API 37.' }
    $env:GRADLE_USER_HOME = Join-Path $homeDir '.gradle'
    $env:ANDROID_USER_HOME = Join-Path $homeDir '.android'
    $env:JAVA_TOOL_OPTIONS = "-XX:-UsePerfData -Duser.home=`"$homeDir`" -Djava.io.tmpdir=`"$env:TMP`""
    Set-Location -LiteralPath "$PSScriptRoot/android"
    & .\gradlew.bat --no-daemon --dependency-verification=strict '-Pandroid.builder.sdkDownload=false' assembleDebug lintDebug testDebugUnitTest
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
