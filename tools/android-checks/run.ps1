[CmdletBinding()]
param(
    [string]$SdkRoot = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { $env:ANDROID_HOME }),
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$Serial = $env:ANDROID_SERIAL,
    [string]$Apk,
    [string]$BuildToolsVersion = '35.0.0',
    [string]$Platform = 'android-35',
    [ValidateSet('all', 'save', 'liquify')]
    [string]$Suite = 'all',
    [string]$OutputDirectory,
    [switch]$CompileOnly,
    [switch]$KeepDeviceFiles
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$windowsHost = [IO.Path]::DirectorySeparatorChar -eq '\'
$exe = if ($windowsHost) { '.exe' } else { '' }
$scriptExtension = if ($windowsHost) { '.bat' } else { '' }

function Resolve-RequiredFile([string]$Path, [string]$Description) {
    if (-not $Path -or -not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "$Description was not found. Check the supplied paths and installed tools."
    }
    return (Get-Item -LiteralPath $Path).FullName
}

function Invoke-Checked {
    param([string]$Executable, [string[]]$Arguments, [switch]$Capture)
    # Native tools may write informational output to stderr, including JAVA_TOOL_OPTIONS.
    $ErrorActionPreference = 'Continue'
    $lines = @(& $Executable @Arguments 2>&1 | ForEach-Object { [string]$_ })
    $exitCode = $LASTEXITCODE
    $lines | Add-Content -LiteralPath $script:log -Encoding UTF8
    foreach ($line in $lines) { Write-Host $line }
    if ($exitCode -ne 0) { throw "$Executable failed with exit code $exitCode. See $script:log" }
    if ($Capture) { return $lines }
}

function Invoke-Adb {
    param([string[]]$Arguments, [switch]$Capture)
    Invoke-Checked -Executable $script:adb -Arguments (@('-s', $Serial) + $Arguments) -Capture:$Capture
}

function Assert-ProbeDirectory([string]$Path) {
    if ($Path -cnotmatch '^/data/local/tmp/vibetoon-checks-[0-9a-f]{32}$') {
        throw 'Refusing cleanup outside the unique device directory created by this runner.'
    }
}

if (-not $SdkRoot) { throw 'Pass -SdkRoot or set ANDROID_SDK_ROOT / ANDROID_HOME.' }
if (-not $CompileOnly -and -not $Serial) { throw 'Pass -Serial or set ANDROID_SERIAL to select the test device explicitly.' }
$androidJar = Resolve-RequiredFile (Join-Path $SdkRoot "platforms/$Platform/android.jar") 'Android platform android.jar'
$d8 = Resolve-RequiredFile (Join-Path $SdkRoot "build-tools/$BuildToolsVersion/d8$scriptExtension") 'D8'
$adb = Resolve-RequiredFile (Join-Path $SdkRoot "platform-tools/adb$exe") 'ADB'
if ($JavaHome) {
    $javac = Resolve-RequiredFile (Join-Path $JavaHome "bin/javac$exe") 'javac'
    $jar = Resolve-RequiredFile (Join-Path $JavaHome "bin/jar$exe") 'jar'
} else {
    $javac = (Get-Command javac -CommandType Application -ErrorAction Stop).Source
    $jar = (Get-Command jar -CommandType Application -ErrorAction Stop).Source
}
if (-not $Apk) { $Apk = Join-Path $repoRoot 'app/build/outputs/apk/debug/app-debug.apk' }
if (-not $CompileOnly) { $Apk = Resolve-RequiredFile $Apk 'Production APK' }
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repoRoot 'build/android-checks' }
$runId = [Guid]::NewGuid().ToString('N')
$local = Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) $runId
$classes = Join-Path $local 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$log = Join-Path $local 'results.log'
$archive = Join-Path $local 'probe-classes.jar'
$dex = Join-Path $local 'probe.zip'
$source = Join-Path $PSScriptRoot 'src'

Invoke-Checked $javac @('-source', '8', '-target', '8', '-encoding', 'UTF-8', '-classpath', $androidJar,
    '-d', $classes, (Join-Path $source 'SaveProbe.java'), (Join-Path $source 'LiquifyProbe.java'))
Invoke-Checked $jar @('cf', $archive, '-C', $classes, '.')
Invoke-Checked $d8 @('--lib', $androidJar, '--min-api', '26', '--output', $dex, $archive)
if ($CompileOnly) {
    Write-Host "Compiled probes in $local"
    return
}

$deviceUser = @(Invoke-Adb -Arguments @('shell', 'id', '-u') -Capture | Where-Object { $_ -match '^\d+$' })
if ($deviceUser.Count -ne 1 -or $deviceUser[0].Trim() -ne '2000') {
    throw 'Run these checks as the normal Android shell user (UID 2000). A root shell bypasses the permission failure test.'
}
Get-FileHash -LiteralPath $Apk -Algorithm SHA256 | Format-List | Out-String | Add-Content -LiteralPath $log -Encoding UTF8
$remote = '/data/local/tmp/vibetoon-checks-' + $runId
Assert-ProbeDirectory $remote
$created = $false
try {
    Invoke-Adb -Arguments @('shell', 'mkdir', $remote)
    $created = $true
    Invoke-Adb -Arguments @('push', $dex, "$remote/probe.zip")
    Invoke-Adb -Arguments @('push', $Apk, "$remote/production.apk")
    Invoke-Adb -Arguments @('shell', 'chmod', '444', "$remote/probe.zip", "$remote/production.apk")
    $suites = if ($Suite -eq 'all') { @('save', 'liquify') } else { @($Suite) }
    foreach ($name in $suites) {
        $mainClass = if ($name -eq 'save') { 'SaveProbe' } else { 'LiquifyProbe' }
        Invoke-Adb -Arguments @('shell', "CLASSPATH=$remote/probe.zip:$remote/production.apk",
            'app_process', '/system/bin', $mainClass, "$remote/$name")
    }
} finally {
    if ($created -and -not $KeepDeviceFiles) {
        Assert-ProbeDirectory $remote
        try {
            Invoke-Adb -Arguments @('shell', 'chmod', '-R', 'u+w', $remote)
            Invoke-Adb -Arguments @('shell', 'rm', '-rf', '--', $remote)
        } catch { Write-Warning "Could not remove $remote. $($_.Exception.Message)" }
    } elseif ($created) {
        Write-Host "Device files kept in $remote"
    }
    Write-Host "Local results kept in $local"
}
