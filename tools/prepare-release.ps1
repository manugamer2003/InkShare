param([string]$Notes = 'Mejoras y correcciones de InkShare.')
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$output = Join-Path $project 'app\build\outputs\apk\debug'
$metadata = Get-Content -LiteralPath (Join-Path $output 'output-metadata.json') -Raw | ConvertFrom-Json
if ($metadata.applicationId -ne 'com.manuelperez.inkshare' -or $metadata.elements.Count -ne 1) { throw 'APK de InkShare no encontrada' }
$entry = $metadata.elements[0]
$version = $entry.versionName
if ($version -notmatch '^[A-Za-z0-9._-]+$') { throw 'Nombre de versión no válido para GitHub' }
$folder = Join-Path $project "releases\v$version"
New-Item -ItemType Directory -Force -Path $folder | Out-Null
$filename = "InkShare-$version.apk"
$apk = Join-Path $folder $filename
Copy-Item -LiteralPath (Join-Path $output $entry.outputFile) -Destination $apk
$data = [ordered]@{
    schemaVersion = 1
    applicationId = 'com.manuelperez.inkshare'
    versionCode = [long]$entry.versionCode
    versionName = $version
    apkUrl = "https://github.com/manugamer2003/InkShare/releases/download/v$version/$filename"
    size = (Get-Item -LiteralPath $apk).Length
    sha256 = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
    notes = $Notes
}
[System.IO.File]::WriteAllText((Join-Path $folder 'inkshare-update.json'), ($data | ConvertTo-Json), [System.Text.UTF8Encoding]::new($false))
Write-Output "Sube los dos archivos de $folder a una release con etiqueta v$version y márcala como Latest."
