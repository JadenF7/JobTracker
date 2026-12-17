ALTER TABLE alert_subscriptions
    ADD COLUMN company_ids BIGINT[] NOT NULL DEFAULT '{}',
    ADD COLUMN workplace_types TEXT[] NOT NULL DEFAULT '{}',
    ADD CONSTRAINT ck_alert_subscriptions_company_ids CHECK (cardinality(company_ids) <= 60),
    ADD CONSTRAINT ck_alert_subscriptions_workplace_types CHECK (cardinality(workplace_types) <= 3);
