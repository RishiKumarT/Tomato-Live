ALTER TABLE dispatch_queue ADD COLUMN queued_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp();
