-- Older orders retain only the address recorded when the customer placed them.
ALTER TABLE customer_order
    ADD COLUMN pickup_latitude_snapshot numeric(10,7),
    ADD COLUMN pickup_longitude_snapshot numeric(10,7),
    ADD CONSTRAINT ck_order_pickup_coordinates CHECK (
        (pickup_latitude_snapshot IS NULL AND pickup_longitude_snapshot IS NULL)
        OR (pickup_latitude_snapshot IS NOT NULL AND pickup_longitude_snapshot IS NOT NULL
            AND pickup_latitude_snapshot BETWEEN -90 AND 90
            AND pickup_longitude_snapshot BETWEEN -180 AND 180)
    );
