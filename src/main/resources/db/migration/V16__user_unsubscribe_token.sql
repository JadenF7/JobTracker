ALTER TABLE users
    ADD COLUMN unsubscribe_token TEXT NOT NULL DEFAULT translate(
        encode(decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex'), 'base64'),
        '+/=', '-_'),
    ADD CONSTRAINT uq_users_unsubscribe_token UNIQUE (unsubscribe_token);
