CREATE TABLE pending_storage_cleanup (
    object_key VARCHAR(1024) PRIMARY KEY,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_pending_storage_cleanup_due
    ON pending_storage_cleanup (next_attempt_at, object_key);
