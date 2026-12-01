ALTER TABLE sale_batch
    ADD COLUMN planned_quantity integer CHECK (planned_quantity BETWEEN 1 AND 9999),
    ADD COLUMN sales_start timestamptz CHECK (sales_start < order_deadline);
