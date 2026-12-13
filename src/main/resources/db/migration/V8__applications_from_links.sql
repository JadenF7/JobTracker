CREATE UNIQUE INDEX uq_applications_user_unlinked_url ON applications (user_id, url) WHERE job_posting_id IS NULL;

ALTER TABLE applications
    ADD CONSTRAINT ck_applications_url_length CHECK (char_length(url) <= 2048),
    ADD CONSTRAINT ck_applications_company_length CHECK (char_length(company) BETWEEN 1 AND 300),
    ADD CONSTRAINT ck_applications_title_length CHECK (char_length(title) BETWEEN 1 AND 300);
