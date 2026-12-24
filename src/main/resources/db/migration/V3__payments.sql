ALTER TABLE orders ADD COLUMN refund_due BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX orders_unpaid ON orders (created_at) WHERE status = 'PLACED';

CREATE TABLE payment_events (
    id          VARCHAR(200) PRIMARY KEY,
    order_id    UUID           NOT NULL REFERENCES orders (id),
    amount      NUMERIC(12, 2) NOT NULL,
    outcome     VARCHAR(20)    NOT NULL CHECK (outcome IN ('ACCEPTED', 'REFUND_DUE')),
    received_at TIMESTAMPTZ    NOT NULL
);
