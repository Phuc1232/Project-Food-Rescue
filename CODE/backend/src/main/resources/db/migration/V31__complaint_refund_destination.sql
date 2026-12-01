ALTER TABLE refund_request
    ADD COLUMN recipient_status varchar(24),
    ADD COLUMN recipient_key_id varchar(255),
    ADD COLUMN recipient_ciphertext text,
    ADD COLUMN recipient_last_four varchar(4),
    ADD COLUMN recipient_note varchar(500),
    ADD CONSTRAINT refund_recipient_data CHECK (
        (recipient_status IS NULL AND recipient_ciphertext IS NULL AND recipient_key_id IS NULL AND recipient_last_four IS NULL)
        OR (recipient_status IS NOT NULL AND recipient_status IN ('SUBMITTED','NEEDS_EDIT','VERIFIED','ORIGINAL')
            AND recipient_ciphertext IS NOT NULL AND recipient_key_id IS NOT NULL AND recipient_last_four IS NOT NULL)
    );
