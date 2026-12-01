ALTER TABLE payment ADD COLUMN reported_order_code bigint;
ALTER TABLE payment_request ADD COLUMN create_attempted boolean NOT NULL DEFAULT false;

-- A pending request may already have reached the provider before the upgrade.
UPDATE payment_request SET create_attempted = true WHERE status = 'PENDING';

-- V32 also flagged notes without a provider order code. There is no link to review for those rows.
UPDATE payment_request SET link_review = false, observed_paid = NULL
WHERE link_review AND NOT review_resolved AND provider_order_code IS NULL
    AND provider_request_id IS NULL AND reconcile_note LIKE 'MISSING_WEBHOOK:%';

-- Include missing-webhook notes recorded after V32 was applied. Keep any amount already observed.
UPDATE payment_request SET link_review = true, legacy_probe = false,
    observed_paid = coalesce(observed_paid, substring(reconcile_note from 'amountPaid=([0-9]+)')::bigint)
WHERE NOT review_resolved AND provider_request_id IS NULL AND provider_order_code IS NOT NULL
    AND reconcile_note LIKE 'MISSING_WEBHOOK:%';

-- Legacy duplicate recovery could adopt a checkout URL without ever receiving the original QR.
UPDATE payment_request SET link_review = true, legacy_probe = false
WHERE NOT review_resolved AND provider = 'PAYOS' AND status IN ('READY', 'EXPIRED')
    AND provider_order_code IS NOT NULL AND provider_request_id IS NOT NULL AND qr_code IS NULL;
