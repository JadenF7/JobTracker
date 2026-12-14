ALTER TABLE alert_subscriptions ADD COLUMN unsubscribe_token TEXT;

UPDATE alert_subscriptions
SET unsubscribe_token = translate(
        encode(decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex'), 'base64'),
        '+/=', '-_');

ALTER TABLE alert_subscriptions
    ALTER COLUMN unsubscribe_token SET NOT NULL,
    ADD CONSTRAINT uq_alert_subscriptions_unsubscribe_token UNIQUE (unsubscribe_token);

ALTER TABLE notification_log ADD COLUMN subscription_ids BIGINT[] NOT NULL DEFAULT '{}';

UPDATE notification_log n
SET subscription_ids = ARRAY(SELECT s.id FROM alert_subscriptions s WHERE s.user_id = n.user_id ORDER BY s.id)
WHERE n.status = 'PENDING';
