ALTER TABLE job_postings
    ADD COLUMN role_family        TEXT        NOT NULL DEFAULT 'OTHER',
    ADD COLUMN seniority          TEXT        NOT NULL DEFAULT 'NOT_STATED',
    ADD COLUMN classifier_version INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN posted_at          TIMESTAMPTZ,
    ADD CONSTRAINT ck_job_postings_role_family CHECK (role_family IN
        ('SOFTWARE', 'AI_ML', 'DATA', 'INFRASTRUCTURE', 'SECURITY', 'ENGINEERING_MANAGEMENT', 'OTHER')),
    ADD CONSTRAINT ck_job_postings_seniority CHECK (seniority IN
        ('INTERN', 'ENTRY', 'MID', 'SENIOR', 'STAFF_PLUS', 'NOT_STATED'));

ALTER TABLE job_postings
    ALTER COLUMN role_family DROP DEFAULT,
    ALTER COLUMN seniority DROP DEFAULT,
    ALTER COLUMN classifier_version DROP DEFAULT;

CREATE INDEX idx_job_postings_labels
    ON job_postings (role_family, seniority, first_seen_at DESC)
    WHERE active;
