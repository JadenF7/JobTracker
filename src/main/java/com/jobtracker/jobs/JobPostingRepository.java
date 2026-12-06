package com.jobtracker.jobs;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface JobPostingRepository extends JpaRepository<JobPosting, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO job_postings (company_id, external_id, title, location, remote, url,
                                      first_seen_at, active)
            VALUES (:companyId, :externalId, :title, :location, :remote, :url, :seenAt, TRUE)
            ON CONFLICT (company_id, external_id) DO UPDATE SET
              title    = EXCLUDED.title,
              location = EXCLUDED.location,
              remote   = EXCLUDED.remote,
              url      = EXCLUDED.url,
              active   = TRUE
            WHERE (job_postings.title, job_postings.location, job_postings.remote,
                   job_postings.url, job_postings.active)
                  IS DISTINCT FROM
                  (EXCLUDED.title, EXCLUDED.location, EXCLUDED.remote, EXCLUDED.url, TRUE)
            """, nativeQuery = true)
    int upsert(Long companyId, String externalId, String title, String location,
               boolean remote, String url, Instant seenAt);

    @Modifying
    @Query(value = """
            UPDATE job_postings SET active = FALSE
            WHERE company_id = :companyId AND active
              AND external_id NOT IN (:fetchedIds)
            """, nativeQuery = true)
    int closeMissing(Long companyId, Collection<String> fetchedIds);

    @Modifying
    @Query(value = "UPDATE job_postings SET active = FALSE WHERE company_id = :companyId AND active",
            nativeQuery = true)
    int closeAll(Long companyId);

    Optional<JobPosting> findByCompanyIdAndExternalId(Long companyId, String externalId);

    @Query("""
            select new com.jobtracker.jobs.JobListItem(
                     j.title, c.name, j.location, j.remote, j.url, j.firstSeenAt)
            from JobPosting j join j.company c
            where j.active = true
            order by j.firstSeenAt desc, j.id desc
            """)
    List<JobListItem> findNewest(Limit limit);
}
