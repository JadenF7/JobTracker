ALTER TABLE alert_subscriptions
    ADD COLUMN countries TEXT[] NOT NULL DEFAULT '{}',
    ADD COLUMN us_states TEXT[] NOT NULL DEFAULT '{}',
    ADD COLUMN include_nationwide_remote BOOLEAN NOT NULL DEFAULT TRUE,
    ADD CONSTRAINT ck_alert_subscriptions_countries CHECK (cardinality(countries) <= 60),
    ADD CONSTRAINT ck_alert_subscriptions_us_states CHECK (cardinality(us_states) <= 60);
