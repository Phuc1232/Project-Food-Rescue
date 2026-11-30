param(
    [string]$Container = 'foodrescue_db_container',
    [string]$Database = 'foodrescue_db',
    [string]$User = 'foodrescue',
    [string]$FileStorageDir = "$HOME/.foodrescue/files",
    [switch]$RepairDemoFilesOnly
)
$ErrorActionPreference = 'Stop'
# Copy real demo PDFs first; SQL records must never point at absent files.
$manifest = Get-Content -LiteralPath "$PSScriptRoot/manifest.json" -Raw -Encoding UTF8 | ConvertFrom-Json
$source = "$PSScriptRoot/assets/demo-document.pdf"
# demo.sql records the size and SHA-256 of the exact PDF bytes.
$expectedHash = 'de40844235b928499a62aeac10b5d9d63c7fcf4289139bec68ea5e687eabc2e6'
$oldWindowsHash = 'd1e79d1e671888790b1019e8488c8d7d850e18c008e3a327a0fba0f103b33d84'
if ((Get-FileHash -LiteralPath $source).Hash -ne $expectedHash) {
    throw 'Demo PDF differs from demo.sql. Restore the binary asset before seeding.'
}
foreach ($entry in $manifest.fileStorage) {
    $file = Join-Path $FileStorageDir $entry.relativePath
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $file) | Out-Null
    if (Test-Path -LiteralPath $file) {
        $actualHash = (Get-FileHash -LiteralPath $file).Hash
        if ($actualHash -eq $expectedHash) { continue }
        if ($actualHash -ne $oldWindowsHash) {
            throw "Existing file differs: $file. Refusing to overwrite."
        }
        $temporary = "$file.$([Guid]::NewGuid()).tmp"
        try {
            [IO.File]::Copy($source, $temporary)
            [IO.File]::Replace($temporary, $file, [NullString]::Value)
        } finally { if ([IO.File]::Exists($temporary)) { [IO.File]::Delete($temporary) } }
    } else { Copy-Item -LiteralPath $source -Destination $file }
}
if ($RepairDemoFilesOnly) { Write-Host 'Demo documents verified.'; return }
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
