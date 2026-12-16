CREATE INDEX idx_job_postings_newest
    ON job_postings ((coalesce(posted_at, first_seen_at)) DESC, id DESC)
    WHERE active;
