<#
 The whole release in one go. Double-click Release.cmd in the repository folder.

 It updates main, tests and builds the signed APKs and the Windows installer (tools\release-windows.ps1), shows what
 will be published, and after you type YES creates the GitHub release with its tag, notes and the three files.
 No GitHub Actions are started.

   Release.cmd              the normal run
   Release.cmd -DryRun      everything except publishing
   Release.cmd -PickKey     choose another signing file (it is remembered)
#>
param([switch]$DryRun, [switch]$PickKey)
$ErrorActionPreference = "Stop"
$GitHubRepo = "Crescendo-BLYAT/attendance-time"
$ExpectedCert = "46104e932f2474975751de7aa9ddbd481fe7a97cf8ac795050c768e1509016db"
$repo = (Resolve-Path "$PSScriptRoot\..").Path
. "$PSScriptRoot\signing-file.ps1"
$settings = "$env:APPDATA\AttendanceTime-release\signing-file.txt"

function Step($text) { Write-Host "`n==> $text" -ForegroundColor Cyan }
function Stop-Release($text) { Write-Host "`nStopped: $text" -ForegroundColor Red; exit 1 }
function Test-Quietly([scriptblock]$command) {
    $ErrorActionPreference = "Continue"
    & $command 2>&1 | Out-Null
    return $LASTEXITCODE -eq 0
}

function Find-Git {
    $cmd = Get-Command git -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $desktop = Get-ChildItem "$env:LOCALAPPDATA\GitHubDesktop\app-*\resources\app\git\cmd\git.exe" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime | Select-Object -Last 1
    if ($desktop) { return $desktop.FullName }
    Stop-Release "Git was not found. Install GitHub Desktop or Git for Windows."
}

function Find-Tool($name, [string[]]$places) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($p in $places) { if (Test-Path $p) { return $p } }
}

# finds a tool, or offers to install it
function Install-Tool($name, $label, $id, [string[]]$places) {
    $found = Find-Tool $name $places
    if ($found) { return $found }
    if ((Read-Host "$label is needed. Install it now with winget? (y/n)") -ne "y") {
        Stop-Release "Install $label and run this again."
    }
    & winget install --id $id -e --accept-source-agreements --accept-package-agreements | Out-Host
    $found = Find-Tool $name $places
    if (-not $found) { Stop-Release "$label is still not found. Close this window and run Release.cmd again." }
    return $found
}

function Select-SigningFile {
    Add-Type -AssemblyName System.Windows.Forms
    $dialog = New-Object System.Windows.Forms.OpenFileDialog
    $dialog.Title = "Choose attendance-time.zip or attendance-time-signing-secrets.txt"
    $dialog.Filter = "Signing file (*.zip;*.txt)|*.zip;*.txt|All files|*.*"
    if ($dialog.ShowDialog() -ne "OK") { Stop-Release "No signing file chosen." }
    return $dialog.FileName
}

# the key is checked before the long build, not after it
function Test-SigningKey($file) {
    try { $lines = @(Read-SigningLines $file) } catch { return $false }
    $values = @{}
    for ($i = 0; $i -lt $lines.Count - 2; $i++) {
        if ($lines[$i] -match '^Name: (\S+)') { $values[$Matches[1]] = $lines[$i + 2].Trim() }
    }
    if (-not $values.SIGNING_KEY_BASE64 -or -not $values.SIGNING_STORE_PASSWORD -or
        -not $values.SIGNING_KEY_ALIAS -or -not $values.SIGNING_KEY_PASSWORD) { return $false }
    $keytool = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\keytool.exe")) { "$env:JAVA_HOME\bin\keytool.exe" }
               else { (Get-Command keytool -ErrorAction SilentlyContinue).Source }
    if (-not $keytool) { Stop-Release "keytool was not found. Install JDK 17 and set JAVA_HOME." }
    $jks = Join-Path ([IO.Path]::GetTempPath()) ("attendance-" + [guid]::NewGuid() + ".jks")
    $cer = "$jks.cer"
    try {
        [IO.File]::WriteAllBytes($jks, [Convert]::FromBase64String($values.SIGNING_KEY_BASE64))
        $env:ATTENDANCE_STOREPASS = $values.SIGNING_STORE_PASSWORD
        if (-not (Test-Quietly { & $keytool -exportcert -keystore $jks -alias $values.SIGNING_KEY_ALIAS -storepass:env ATTENDANCE_STOREPASS -file $cer })) {
            return $false
        }
        return (Get-FileHash -Algorithm SHA256 $cer).Hash -eq $ExpectedCert
    }
    finally {
        Remove-Item $jks, $cer -ErrorAction SilentlyContinue
        Remove-Item Env:ATTENDANCE_STOREPASS -ErrorAction SilentlyContinue
    }
}

Set-Location $repo
$git = Find-Git

Step "Tools"
$ghPlaces = "$env:ProgramFiles\GitHub CLI\gh.exe", "$env:LOCALAPPDATA\Programs\GitHub CLI\gh.exe",
            "$env:LOCALAPPDATA\Microsoft\WinGet\Links\gh.exe"
# a dry run publishes nothing, so it can do without the GitHub command line
$gh = if ($DryRun) { Find-Tool gh $ghPlaces } else { Install-Tool gh "The GitHub CLI" GitHub.cli $ghPlaces }
$go = Install-Tool go "Go" GoLang.Go @("$env:ProgramFiles\Go\bin\go.exe")
$env:PATH = "$(Split-Path $go);$env:PATH"
$null = Install-Tool makensis "NSIS (it makes the Windows installer)" NSIS.NSIS @("${env:ProgramFiles(x86)}\NSIS\makensis.exe")

$auth = @()
if ($gh) {
    if (-not (Test-Quietly { & $gh auth status --hostname github.com })) {
        if ($DryRun) { $gh = $null }
        else {
            Write-Host "Sign in to GitHub once: a browser window opens; use the account that owns the repository."
            & $gh auth login --hostname github.com --git-protocol https --web
            if ($LASTEXITCODE -ne 0) { Stop-Release "Not signed in to GitHub." }
        }
    }
    if ($gh) {
        $helperPath = $gh -replace '\\', '/'
        $auth = "-c", "credential.helper=", "-c", "credential.helper=!'$helperPath' auth git-credential"
    }
}

Step "Updating main"
if (& $git status --porcelain) {
    & $git status --short
    Stop-Release "There are local changes (listed above). Commit or discard them in GitHub Desktop first."
}
$branch = & $git rev-parse --abbrev-ref HEAD
if ($branch -ne "main") { Stop-Release "You are on the branch '$branch'. Switch to main in GitHub Desktop first." }
& $git @auth fetch --quiet origin main
if ($LASTEXITCODE -ne 0) { Stop-Release "Could not fetch from GitHub." }
& $git merge --ff-only --quiet origin/main
if ($LASTEXITCODE -ne 0) { Stop-Release "main here and on GitHub have both changed. Sort that out in GitHub Desktop first." }
$commit = & $git rev-parse HEAD
if ($commit -ne (& $git rev-parse origin/main)) {
    Stop-Release "main has commits that are not on GitHub. Push them in GitHub Desktop first."
}

$heading = Get-Content "$repo\CHANGELOG.md" -Encoding UTF8 | Where-Object { $_ -match '^## \d+\.\d+\.\d+ ' } | Select-Object -First 1
if (-not $heading) { Stop-Release "Could not read the version from CHANGELOG.md." }
$version = ($heading -split ' ')[1]
$tag = "v$version"
$tagThere = & $git @auth ls-remote --tags origin "refs/tags/$tag"
if ($LASTEXITCODE -ne 0) { Stop-Release "Could not ask GitHub about the tag $tag." }
if ($tagThere -or ($gh -and (Test-Quietly { & $gh release view $tag --repo $GitHubRepo }))) {
    Stop-Release "$tag already exists. Add a newer version at the top of CHANGELOG.md."
}

Step "Signing key"
# only this one file is ever looked at: the folder holds keys for other projects
$keys = "X:\My Drive\CrescendoTime\GitHub signing keys"
$default = "$keys\attendance-time.zip"
if (-not (Test-Path -LiteralPath $default) -and (Test-Path -LiteralPath "$keys\attendance-time-signing-secrets.txt")) {
    $default = "$keys\attendance-time-signing-secrets.txt"
}
$signing = $null
if ($PickKey) {
    $signing = Select-SigningFile
} else {
    if (Test-Path -LiteralPath $settings) { $signing = (Get-Content -LiteralPath $settings -Encoding UTF8 | Select-Object -First 1) }
    # a remembered file that has since been moved gives way to the usual place
    if ($signing -and -not (Test-Path -LiteralPath $signing)) { $signing = $null }
    if (-not $signing) { $signing = $default }
}
if (-not (Test-Path -LiteralPath $signing)) {
    Stop-Release "The signing file is not there: $signing`nIf it is on Google Drive, check that Drive is running and X: is showing. Or run Release.cmd -PickKey."
}
try { [void][IO.File]::ReadAllBytes($signing) }
catch {
    Stop-Release "Could not open $signing`nCheck that Google Drive is running and online, so the file can be downloaded."
}
if (-not (Test-SigningKey $signing)) {
    Stop-Release "That file does not hold the permanent signing key: $signing`nRun Release.cmd -PickKey to choose another."
}
New-Item -ItemType Directory -Force (Split-Path $settings) | Out-Null
Set-Content -LiteralPath $settings -Value $signing -Encoding UTF8
Write-Host "OK: $signing"

& powershell -NoProfile -ExecutionPolicy Bypass -File "$repo\tools\release-windows.ps1" -SigningFile $signing
if ($LASTEXITCODE -ne 0) { Stop-Release "The build failed (see above). Nothing was published." }

$out = "$repo\dist\release\$version"
$files = "$out\AttendanceTime-$version.apk", "$out\AttendanceTabletServer-$version.apk", "$out\AttendanceTabletClient-$version.apk", "$out\AttendanceTime-Setup-$version.exe"
foreach ($f in $files) { if (-not (Test-Path $f)) { Stop-Release "Missing file: $f" } }

Step "This will be published"
Write-Host "Release : Attendance Time $version  (tag $tag, commit $($commit.Substring(0, 7)))"
Get-Item $files | ForEach-Object { Write-Host ("File    : {0}  ({1:N1} MB)" -f $_.Name, ($_.Length / 1MB)) }
Write-Host "Notes   :`n"
Get-Content "$out\release-notes.md" -Encoding UTF8 | ForEach-Object { Write-Host "  $_" }

if ($DryRun) { Write-Host "`nDry run: nothing was published. The files are in $out" -ForegroundColor Yellow; exit 0 }
if ((Read-Host "`nType YES to publish") -cne "YES") { Stop-Release "Not published. The files are in $out" }

& $gh release create $tag $files --repo $GitHubRepo --target $commit --title "Attendance Time $version" --notes-file "$out\release-notes.md"
if ($LASTEXITCODE -ne 0) { Stop-Release "Publishing failed (see above). Check the Releases page before running this again." }
Write-Host "`nPublished: https://github.com/$GitHubRepo/releases/tag/$tag" -ForegroundColor Green
