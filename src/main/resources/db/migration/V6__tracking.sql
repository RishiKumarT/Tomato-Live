ALTER TABLE orders ADD COLUMN promised_at TIMESTAMPTZ;

CREATE INDEX orders_active_by_rider ON orders (rider_id) WHERE status IN ('READY', 'PICKED_UP');
