CREATE TABLE offers (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id   UUID        NOT NULL REFERENCES orders (id),
    rider_id   UUID        NOT NULL REFERENCES riders (user_id),
    status     VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'WITHDRAWN', 'RELEASED')),
    round      INTEGER     NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX offers_one_pending_per_order ON offers (order_id) WHERE status = 'PENDING';
CREATE UNIQUE INDEX offers_one_accepted_per_order ON offers (order_id) WHERE status = 'ACCEPTED';
CREATE INDEX offers_by_order ON offers (order_id, round);
CREATE INDEX offers_pending_by_rider ON offers (rider_id) WHERE status = 'PENDING';

CREATE TABLE dispatch_queue (
    order_id UUID PRIMARY KEY REFERENCES orders (id),
    ready_at TIMESTAMPTZ NOT NULL,
    run_at   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    round    INTEGER     NOT NULL DEFAULT 1
);

CREATE INDEX dispatch_queue_by_run_at ON dispatch_queue (run_at);
CREATE INDEX orders_assigned_waiting ON orders (id) WHERE status = 'READY' AND rider_id IS NOT NULL;
