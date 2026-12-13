ALTER TABLE notification_log
    ADD COLUMN delivery TEXT NOT NULL DEFAULT 'INSTANT',
    ADD CONSTRAINT ck_notification_log_delivery CHECK (delivery IN ('INSTANT', 'DIGEST'));

CREATE INDEX idx_notification_log_instant_batches ON notification_log (user_id, created_at)
    WHERE delivery = 'INSTANT';
