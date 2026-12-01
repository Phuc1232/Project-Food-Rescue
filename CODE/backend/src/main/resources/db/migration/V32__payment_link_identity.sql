ALTER TABLE payment_request
    ADD COLUMN link_review boolean NOT NULL DEFAULT false,
    ADD COLUMN observed_paid bigint,
    ADD COLUMN review_resolved boolean NOT NULL DEFAULT false,
    ADD COLUMN create_lease_until timestamptz,
    ADD COLUMN legacy_probe boolean NOT NULL DEFAULT false;

-- The old job called any paid link without a local receipt a missing webhook, even for unbound codes.
UPDATE payment_request SET link_review = true,
    observed_paid = substring(reconcile_note from 'amountPaid=([0-9]+)')::bigint
WHERE provider_request_id IS NULL AND reconcile_note LIKE 'MISSING_WEBHOOK:%';

-- Expiry could previously overwrite that note. Recheck those old codes read-only at the provider.
UPDATE payment_request SET legacy_probe = true
WHERE provider = 'PAYOS' AND provider_request_id IS NULL AND provider_order_code IS NOT NULL
  AND status = 'EXPIRED' AND NOT link_review;
CREATE INDEX ix_payment_request_link_review ON payment_request (created_at) WHERE link_review AND NOT review_resolved;
