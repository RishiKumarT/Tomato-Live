CREATE TABLE orders (
    id              UUID PRIMARY KEY,
    customer_id     UUID             NOT NULL REFERENCES users (id),
    restaurant_id   UUID             NOT NULL REFERENCES restaurants (user_id),
    rider_id        UUID REFERENCES riders (user_id),
    status          VARCHAR(20)      NOT NULL
        CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    total           NUMERIC(12, 2)   NOT NULL CHECK (total > 0),
    delivery_lat    DOUBLE PRECISION NOT NULL CHECK (delivery_lat BETWEEN -90 AND 90),
    delivery_lng    DOUBLE PRECISION NOT NULL CHECK (delivery_lng BETWEEN -180 AND 180),
    idempotency_key VARCHAR(200)     NOT NULL,
    request_hash    CHAR(64)         NOT NULL,
    cancel_reason   VARCHAR(200),
    created_at      TIMESTAMPTZ      NOT NULL,
    accepted_at     TIMESTAMPTZ,
    ready_at        TIMESTAMPTZ,
    picked_up_at    TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    cancelled_at    TIMESTAMPTZ,
    CONSTRAINT orders_idempotency UNIQUE (customer_id, idempotency_key),
    CONSTRAINT orders_rider_before_pickup
        CHECK (status NOT IN ('PICKED_UP', 'DELIVERED') OR rider_id IS NOT NULL)
);

CREATE TABLE order_items (
    order_id UUID           NOT NULL REFERENCES orders (id),
    position INTEGER        NOT NULL,
    name     VARCHAR(100)   NOT NULL,
    quantity INTEGER        NOT NULL CHECK (quantity > 0),
    price    NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    PRIMARY KEY (order_id, position)
);

CREATE TABLE order_events (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    status     VARCHAR(20) NOT NULL,
    actor_id   UUID,
    actor_role VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX order_events_by_order ON order_events (order_id, id);
