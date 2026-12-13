ALTER TABLE companies ADD COLUMN first_synced_at TIMESTAMPTZ;

UPDATE companies c
SET first_synced_at = coalesce((SELECT min(p.first_seen_at) FROM job_postings p WHERE p.company_id = c.id),
                               c.last_success_at)
WHERE c.last_success_at IS NOT NULL
   OR EXISTS (SELECT 1 FROM job_postings p WHERE p.company_id = c.id);
