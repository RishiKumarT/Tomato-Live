CREATE TABLE users (
    id            UUID PRIMARY KEY,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(254) UNIQUE,
    password_hash VARCHAR(100),
    created_at    TIMESTAMPTZ  NOT NULL,
    CHECK ((email IS NULL) = (password_hash IS NULL))
);

CREATE TABLE restaurants (
    user_id UUID PRIMARY KEY REFERENCES users (id),
    lat     DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng     DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180)
);

CREATE TABLE riders (
    user_id     UUID PRIMARY KEY REFERENCES users (id),
    capacity    INTEGER NOT NULL CHECK (capacity > 0),
    active_load INTEGER NOT NULL DEFAULT 0,
    CHECK (active_load BETWEEN 0 AND capacity)
);
