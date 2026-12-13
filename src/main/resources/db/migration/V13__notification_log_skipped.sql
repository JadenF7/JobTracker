ALTER TABLE notification_log DROP CONSTRAINT ck_notification_log_status;
ALTER TABLE notification_log
    ADD CONSTRAINT ck_notification_log_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SKIPPED'));
