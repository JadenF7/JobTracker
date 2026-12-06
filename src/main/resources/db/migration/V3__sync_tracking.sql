-- Closing now compares fetched IDs, so postings no longer need a last-seen timestamp.
-- Dropping it also stops every sync from rewriting every row.
ALTER TABLE job_postings DROP COLUMN last_seen_at;

-- last_success_at: when the company last synced cleanly (drives the 24-hour 404 rule).
-- last_job_count:  jobs found on the last run (drives the empty-fetch guard).
ALTER TABLE companies
    ADD COLUMN last_success_at TIMESTAMPTZ,
    ADD COLUMN last_job_count  INTEGER;
