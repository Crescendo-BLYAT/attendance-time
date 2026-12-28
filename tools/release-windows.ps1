<#
 Tests and builds the files for a release on your own Windows computer, without GitHub Actions.

   powershell -ExecutionPolicy Bypass -File tools\release-windows.ps1 -SigningFile "D:\keys\attendance-time.zip"

 Output: dist\release\<version>\
   AttendanceTime-<version>.apk              the phone app, signed with the permanent key
   AttendanceTabletServer-<version>.apk      the tablet server, signed with the same key
   AttendanceTabletClient-<version>.apk      the tablet client, signed with the same key
   AttendanceTime-Setup-<version>.exe        the Windows installer
   release-notes.md                          the CHANGELOG.md text for the GitHub release

 The version is the top numbered entry of CHANGELOG.md. The signing file is the one you keep outside this folder
 (never copy it into the repository). Instead of -SigningFile you can set ATTENDANCE_SIGNING_FILE.
 Needs: JDK 17+, the Android SDK with the NDK, Go and NSIS 3.
#>
param([string]$SigningFile = $env:ATTENDANCE_SIGNING_FILE)
$ErrorActionPreference = "Stop"
# SHA-256 of the permanent signing certificate (public). An APK signed with anything else can't update the app.
$ExpectedCert = "46104e932f2474975751de7aa9ddbd481fe7a97cf8ac795050c768e1509016db"
$repo = (Resolve-Path "$PSScriptRoot\..").Path
. "$PSScriptRoot\signing-file.ps1"

function Step($text) { Write-Host "`n==> $text" -ForegroundColor Cyan }
function Read-Secret([string[]]$lines, [string]$name) {
    for ($i = 0; $i -lt $lines.Count - 2; $i++) {
        if ($lines[$i].Trim() -eq "Name: $name") { return $lines[$i + 2].Trim() }
    }
    throw "$name is not in the signing file."
}
# a value as it has to be written in a Java .properties file
function ConvertTo-Property([string]$value) {
    $out = New-Object System.Text.StringBuilder
    foreach ($c in $value.ToCharArray()) {
        if ($c -eq '\') { [void]$out.Append('\\') }
        elseif ([int]$c -gt 126) { [void]$out.AppendFormat('\u{0:x4}', [int]$c) }
        else { [void]$out.Append($c) }
    }
    return $out.ToString()
}
# the lines under "## <version> - <date>" in CHANGELOG.md
function Get-Notes($version) {
    $found = $false
    $notes = foreach ($line in Get-Content "$repo\CHANGELOG.md" -Encoding UTF8) {
        if ($line -match '^## ') { $found = ($line -split ' ')[1] -eq $version; continue }
        if ($found) { $line }
    }
    return ($notes -join "`n").Trim()
}

$heading = Get-Content "$repo\CHANGELOG.md" -Encoding UTF8 | Where-Object { $_ -match '^## \d+\.\d+\.\d+ ' } | Select-Object -First 1
if (-not $heading) { throw "Could not read the version from CHANGELOG.md." }
$version = ($heading -split ' ')[1]
if ((Get-Content "$repo\android\app\build.gradle.kts" -Raw) -notmatch "versionName = `"$([regex]::Escape($version))`"") {
    throw "CHANGELOG.md says $version, but versionName in android\app\build.gradle.kts differs."
}
$notes = Get-Notes $version
if (-not $notes) { throw "CHANGELOG.md has no notes for $version." }
$out = "$repo\dist\release\$version"
Step "Attendance Time $version"

# check everything before spending time on a build
if (-not $SigningFile -or -not (Test-Path -LiteralPath $SigningFile)) {
    throw "Give the signing file: -SigningFile <path to attendance-time.zip or attendance-time-signing-secrets.txt>"
}
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") |
    Where-Object { $_ -and (Test-Path "$_\build-tools") } | Select-Object -First 1
if (-not $sdk) { throw "Android SDK not found. Set ANDROID_HOME." }
if (-not $env:ANDROID_NDK_HOME -and -not (Test-Path "$sdk\ndk\*")) {
    throw "The Android NDK is not installed. Add it with the SDK Manager (the tablet server needs it)."
}
$buildTools = Get-ChildItem "$sdk\build-tools" -Directory | Sort-Object { [version]($_.Name -replace '-.*') } |
    Select-Object -Last 1
if (-not (Get-Command go -ErrorAction SilentlyContinue)) { throw "Go was not found." }
$makensis = "${env:ProgramFiles(x86)}\NSIS\makensis.exe"
if (-not (Test-Path $makensis)) { throw "NSIS was not found. Install it with: winget install NSIS.NSIS" }

Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $out | Out-Null

$signingProperties = "$repo\android\signing.properties"
$syso = "$repo\server\rsrc_windows_amd64.syso"   # holds the file version; put back afterwards
$originalSyso = [IO.File]::ReadAllBytes($syso)
$originalProperties = if (Test-Path $signingProperties) { [IO.File]::ReadAllBytes($signingProperties) }
$keystore = $null
$here = Get-Location
$savedEnv = @{}
foreach ($n in "ANDROID_HOME", "CGO_ENABLED", "GOOS", "GOARCH") { $savedEnv[$n] = [Environment]::GetEnvironmentVariable($n) }
try {
    $env:ANDROID_HOME = $sdk

    Step "Server tests"
    Set-Location "$repo\server"
    & go test ./...
    if ($LASTEXITCODE -ne 0) { throw "The server tests failed (see above)." }

    Step "App tests"
    Set-Location "$repo\android"
    & .\gradlew.bat ":app:testDebugUnitTest" --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "The app tests failed (see above)." }

    Step "Phone and tablet APKs"
    $lines = @(Read-SigningLines $SigningFile)
    $keystore = Join-Path ([IO.Path]::GetTempPath()) ("attendance-" + [guid]::NewGuid() + ".jks")
    [IO.File]::WriteAllBytes($keystore, [Convert]::FromBase64String((Read-Secret $lines "SIGNING_KEY_BASE64")))
    [IO.File]::WriteAllLines($signingProperties, [string[]]@(
        "storeFile=$(ConvertTo-Property ($keystore -replace '\\', '/'))",
        "storePassword=$(ConvertTo-Property (Read-Secret $lines 'SIGNING_STORE_PASSWORD'))",
        "keyAlias=$(ConvertTo-Property (Read-Secret $lines 'SIGNING_KEY_ALIAS'))",
        "keyPassword=$(ConvertTo-Property (Read-Secret $lines 'SIGNING_KEY_PASSWORD'))"))
    $apks = @{
        "$repo\android\app\build\outputs\apk\release\app-release.apk" = "$out\AttendanceTime-$version.apk"
        "$repo\android\tablet\build\outputs\apk\server\release\tablet-server-release.apk" = "$out\AttendanceTabletServer-$version.apk"
        "$repo\android\tablet\build\outputs\apk\client\release\tablet-client-release.apk" = "$out\AttendanceTabletClient-$version.apk"
    }
    foreach ($apk in $apks.Keys) { Remove-Item $apk -ErrorAction SilentlyContinue }
    & .\gradlew.bat ":app:assembleRelease" ":tablet:assembleRelease" --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "The Android build failed (see above)." }
    foreach ($apk in $apks.Keys) {
        if (-not (Test-Path $apk)) { throw "The Android build did not make $apk" }
        $certs = (& "$($buildTools.FullName)\apksigner.bat" verify --print-certs $apk) -join "`n"
        if ($LASTEXITCODE -ne 0 -or $certs -notmatch $ExpectedCert) {
            throw "An APK is not signed with the permanent key, so it was not copied. Check the signing file."
        }
        Copy-Item $apk $apks[$apk] -Force
    }

    Step "Windows installer"
    Set-Location "$repo\server"
    & go run github.com/tc-hib/go-winres@v0.3.3 make --arch amd64 --file-version "$version.0" --product-version "$version.0"
    if ($LASTEXITCODE -ne 0) { throw "Could not set the version in the file properties." }
    $env:CGO_ENABLED = "0"; $env:GOOS = "windows"; $env:GOARCH = "amd64"
    & go build -trimpath -ldflags "-s -w -H windowsgui -X main.version=$version" -o "AttendanceServer-$version.exe" .
    if ($LASTEXITCODE -ne 0) { throw "The Windows build failed (see above)." }
    $setup = "$repo\server\AttendanceTime-Setup-$version.exe"
    Remove-Item $setup -ErrorAction SilentlyContinue
    & $makensis "-V2" "-DVERSION=$version" "installer\setup.nsi"
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $setup)) { throw "The installer build failed (see above)." }
    Move-Item $setup $out -Force

    [IO.File]::WriteAllText("$out\release-notes.md", $notes + "`n")
}
finally {
    Set-Location $here
    if ($keystore) { Remove-Item $keystore -ErrorAction SilentlyContinue }
    if ($originalProperties) { [IO.File]::WriteAllBytes($signingProperties, $originalProperties) }
    else { Remove-Item $signingProperties -ErrorAction SilentlyContinue }
    [IO.File]::WriteAllBytes($syso, $originalSyso)
    # the server program is only packed into the setup file, so it is not left behind
    Remove-Item "$repo\server\AttendanceServer-$version.exe" -ErrorAction SilentlyContinue
    foreach ($n in $savedEnv.Keys) { [Environment]::SetEnvironmentVariable($n, $savedEnv[$n]) }
}

Write-Host "`nDone. The files are in $out" -ForegroundColor Green
Get-ChildItem $out | Format-Table Name, Length
