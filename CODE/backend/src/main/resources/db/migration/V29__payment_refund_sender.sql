ALTER TABLE payment
    ADD COLUMN sender_key_id varchar(255),
    ADD COLUMN sender_ciphertext text,
    ADD CONSTRAINT payment_sender_key_and_ciphertext CHECK (
        (sender_key_id IS NULL) = (sender_ciphertext IS NULL)
    );
