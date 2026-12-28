# The lines of the signing file. It can be the text file itself, or the zip it is kept in
# (attendance-time.zip); from a zip it is read straight into memory, so no copy is left on disk.
function Read-SigningLines([string]$file) {
    if ($file -notlike "*.zip") { return Get-Content -LiteralPath $file -Encoding UTF8 }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead((Convert-Path -LiteralPath $file))
    try {
        $entry = $zip.Entries | Where-Object { $_.Name -eq "attendance-time-signing-secrets.txt" } | Select-Object -First 1
        if (-not $entry) { throw "attendance-time-signing-secrets.txt is not in $file" }
        $reader = New-Object IO.StreamReader($entry.Open(), [Text.Encoding]::UTF8)
        try { return $reader.ReadToEnd() -split "\r?\n" }
        finally { $reader.Dispose() }
    }
    finally { $zip.Dispose() }
}
