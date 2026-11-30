param(
    [string]$Container = 'foodrescue_db_container',
    [string]$Database = 'foodrescue_db',
    [string]$User = 'foodrescue',
    [string]$FileStorageDir = "$HOME/.foodrescue/files"
)
$ErrorActionPreference = 'Stop'
# Copy real demo PDFs first; SQL records must never point at absent files.
$manifest = Get-Content -LiteralPath "$PSScriptRoot/manifest.json" -Raw -Encoding UTF8 | ConvertFrom-Json
foreach ($entry in $manifest.fileStorage) {
    $file = Join-Path $FileStorageDir $entry.relativePath
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $file) | Out-Null
    if (Test-Path -LiteralPath $file) {
        if ((Get-FileHash -LiteralPath $file).Hash -ne (Get-FileHash -LiteralPath "$PSScriptRoot/assets/demo-document.pdf").Hash) {
            throw "Existing file differs: $file. Refusing to overwrite."
        }
    } else { Copy-Item -LiteralPath "$PSScriptRoot/assets/demo-document.pdf" -Destination $file }
}
$sql = [IO.File]::ReadAllText("$PSScriptRoot/demo.sql", [Text.Encoding]::UTF8)
$prevEncoding = $OutputEncoding
try {
    $OutputEncoding = [Text.UTF8Encoding]::new($false)
    $sql | docker exec -i $Container psql -X -v ON_ERROR_STOP=1 -U $User -d $Database
    if ($LASTEXITCODE -ne 0) { throw 'Seed failed; PostgreSQL rolled back the transaction.' }
    [IO.File]::ReadAllText("$PSScriptRoot/verify.sql", [Text.Encoding]::UTF8) |
        docker exec -i $Container psql -X -v ON_ERROR_STOP=1 -U $User -d $Database
    if ($LASTEXITCODE -ne 0) { throw 'Verification failed.' }
} finally { $OutputEncoding = $prevEncoding }
Write-Host 'Demo data ready. Credentials and local encryption configuration: backend/dev/seed/README.md'
