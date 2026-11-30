-- Read-only checks. Run immediately after seed, before changing demo data through the app.
DO $verify$
BEGIN
 IF (SELECT count(*) FROM account WHERE login_identifier LIKE '%@demo.foodrescue.test') <> 14 THEN
   RAISE EXCEPTION 'Expected 14 demo accounts';
 END IF;
 IF (SELECT count(*) FROM customer_order WHERE order_code LIKE 'DEMO-ORD-%') <> 9 THEN
   RAISE EXCEPTION 'Expected 9 demo orders';
 END IF;
 IF EXISTS (SELECT 1 FROM customer_order WHERE order_code IN ('DEMO-ORD-002','DEMO-ORD-003')
            AND (pickup_code_hash IS NULL OR pickup_code_encrypted IS NULL OR pickup_code_key_id <> 'demo-v1')) THEN
   RAISE EXCEPTION 'Missing encrypted pickup credentials';
 END IF;
 IF EXISTS (SELECT 1 FROM settlement s WHERE settlement_code LIKE 'DEMO-SET-%'
    AND total_amount <> (SELECT coalesce(sum(amount),0) FROM settlement_line WHERE settlement_id=s.id)) THEN
   RAISE EXCEPTION 'Settlement does not match its lines';
 END IF;
 IF EXISTS (SELECT 1 FROM customer_order o WHERE order_code IN ('DEMO-ORD-004','DEMO-ORD-005','DEMO-ORD-006')
   AND (SELECT coalesce(sum(CASE WHEN l.type IN ('PAYMENT_RECEIPT','CUSTOMER_REFUND') THEN l.amount ELSE -l.amount END),0)
        FROM ledger_entry l JOIN financial_event e ON e.id=l.event_id WHERE e.order_id=o.id) <> 0) THEN
   RAISE EXCEPTION 'Finalized demo order ledger is unbalanced';
 END IF;
END $verify$;
SELECT o.order_code,o.status,o.total_amount,
 (SELECT coalesce(sum(p.received_amount),0) FROM payment p WHERE p.order_id=o.id AND p.status='VERIFIED') AS paid,
 (SELECT coalesce(sum(r.amount),0) FROM refund r WHERE r.order_id=o.id AND r.status='SUCCEEDED') AS refunded
FROM customer_order o WHERE order_code LIKE 'DEMO-ORD-%' ORDER BY order_code;
