#requires -Version 7.3
[CmdletBinding()]
param(
    [string] $Sdk = $env:ANDROID_HOME,
    [string] $BuildTools = '35.0.0',
    [string] $KeyStore,
    [string] $KeyAlias
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!$Sdk) { throw 'Set ANDROID_HOME or pass -Sdk.' }
$tools = Join-Path $Sdk "build-tools/$BuildTools"
$platform = Join-Path $Sdk 'platforms/android-35/android.jar'
$src = Join-Path $PSScriptRoot 'app/src/main'
$out = Join-Path $PSScriptRoot 'build'
$stage = Join-Path $out ([guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force "$stage/classes" | Out-Null
$api = Join-Path $out 'api-82.jar'
if (!(Test-Path $api)) {
    Invoke-WebRequest 'https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar' -OutFile $api
}
if ((Get-FileHash $api).Hash -ne 'F48C635F1C7469FDEC0E00AD2EA0B7A6B2F5B55065784A35B7CA3A84615E8E25') {
    throw 'Unexpected Xposed API checksum.'
}
$variant = 'release'
if (!$KeyStore) {
    $variant = 'debug'
    $KeyStore = Join-Path $out 'debug.jks'
    $KeyAlias = 'androiddebugkey'
    if (!(Test-Path $KeyStore)) {
        keytool -genkeypair -keystore $KeyStore -alias $KeyAlias -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Android Debug' -storepass android -keypass android
    }
    $passArgs = @('--ks-pass','pass:android')
} else {
    if (!$KeyAlias) { throw 'Pass -KeyAlias for a release build.' }
    $KeyStore = (Resolve-Path $KeyStore).Path
    $passArgs = @()
    if ($env:NOTIFPAUSE_STORE_PASS) { $passArgs = @('--ks-pass','env:NOTIFPAUSE_STORE_PASS') }
}
Push-Location $stage
try {
    $sources = (Get-ChildItem "$src/java" -Filter '*.java' -Recurse).FullName
    $cp = $platform + [IO.Path]::PathSeparator + $api
    javac -source 8 -target 8 -encoding UTF-8 -cp $cp -d classes $sources
    jar cf code.jar -C classes .
    java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 28 --lib $platform --lib $api code.jar
    Copy-Item "$src/assets" assets -Recurse
    Copy-Item "$PSScriptRoot/LICENSE" assets
    & "$tools/aapt" package -f -I $platform -M "$src/AndroidManifest.xml" -S "$src/res" -A assets -F raw.apk
    & "$tools/aapt" add raw.apk classes.dex
    & "$tools/zipalign" -f 4 raw.apk aligned.apk
    $apk = Join-Path $out "NotifPause-$variant.apk"
    java -jar "$tools/lib/apksigner.jar" sign --ks $KeyStore --ks-key-alias $KeyAlias @passArgs --v4-signing-enabled false --out $apk aligned.apk
    java -jar "$tools/lib/apksigner.jar" verify --print-certs $apk
    Get-FileHash $apk
} finally {
    Pop-Location
}
