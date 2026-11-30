# PUBLIC DEMO KEYS, exclusively for a disposable/local demo backend.
# Run by dot-sourcing before bootRun, in the same terminal as the backend.
# If existing data uses another key, PRESERVE that key in its keyring and append demo-v1.
$demoKey = 'demo-v1:AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8='
foreach ($name in 'PICKUP_CODE_KEYS','PAYOUT_ACCOUNT_KEYS') {
    $current = [Environment]::GetEnvironmentVariable($name, 'Process')
    $entries = @($current -split ',' | Where-Object { $_.Trim() })
    $existing = @($entries | Where-Object { $_.Trim().StartsWith('demo-v1:') })
    if ($existing.Count -gt 0 -and $existing[0].Trim() -ne $demoKey) { throw "Conflicting demo-v1 key in $name" }
    if ($existing.Count -eq 0) { $entries += $demoKey }
    [Environment]::SetEnvironmentVariable($name, ($entries -join ','), 'Process')
}
if (-not $env:PICKUP_CODE_ACTIVE_KEY_ID) { $env:PICKUP_CODE_ACTIVE_KEY_ID = 'demo-v1' }
if (-not $env:PAYOUT_ACCOUNT_ACTIVE_KEY_ID) { $env:PAYOUT_ACCOUNT_ACTIVE_KEY_ID = 'demo-v1' }
$env:PAYMENT_GATEWAY = 'fake'
$env:NOTIFICATIONS_EMAIL_ENABLED = 'false'
