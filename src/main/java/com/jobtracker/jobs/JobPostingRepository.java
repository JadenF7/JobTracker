package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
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
            INSERT INTO job_postings (company_id, external_id, title, location, remote, url, posted_at,
                                      role_family, seniority, classifier_version, first_seen_at, active)
            VALUES (:companyId, :externalId, :title, :location, :remote, :url, :postedAt,
                    :roleFamily, :seniority, :classifierVersion, :seenAt, TRUE)
            ON CONFLICT (company_id, external_id) DO UPDATE SET
              title              = EXCLUDED.title,
              location           = EXCLUDED.location,
              remote             = EXCLUDED.remote,
              url                = EXCLUDED.url,
              posted_at          = LEAST(job_postings.posted_at, EXCLUDED.posted_at),
              role_family        = EXCLUDED.role_family,
              seniority          = EXCLUDED.seniority,
              classifier_version = EXCLUDED.classifier_version,
              active             = TRUE
            WHERE (job_postings.title, job_postings.location, job_postings.remote, job_postings.url,
                   job_postings.posted_at, job_postings.role_family, job_postings.seniority,
                   job_postings.classifier_version, job_postings.active)
                  IS DISTINCT FROM
                  (EXCLUDED.title, EXCLUDED.location, EXCLUDED.remote, EXCLUDED.url,
                   LEAST(job_postings.posted_at, EXCLUDED.posted_at), EXCLUDED.role_family, EXCLUDED.seniority,
                   EXCLUDED.classifier_version, TRUE)
            """, nativeQuery = true)
    int upsert(Long companyId, String externalId, String title, String location, boolean remote, String url,
               Instant postedAt, String roleFamily, String seniority, int classifierVersion, Instant seenAt);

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
                     j.id, j.title, c.name, j.location, j.remote, j.url, coalesce(j.postedAt, j.firstSeenAt),
                     j.roleFamily, j.seniority)
            from JobPosting j join j.company c
            where j.active = true
              and j.roleFamily in :roles
              and j.seniority in :levels
              and (:remoteOnly = false or j.remote = true)
              and (cast(:postedSince as Instant) is null or coalesce(j.postedAt, j.firstSeenAt) >= :postedSince)
              and (cast(:afterAt as Instant) is null
                   or coalesce(j.postedAt, j.firstSeenAt) < :afterAt
                   or (coalesce(j.postedAt, j.firstSeenAt) = :afterAt and j.id < :afterId))
            order by coalesce(j.postedAt, j.firstSeenAt) desc, j.id desc
            """)
    List<JobListItem> search(Collection<RoleFamily> roles, Collection<Seniority> levels, boolean remoteOnly,
                             Instant postedSince, Instant afterAt, long afterId, Limit limit);

    @Query("""
            select count(j)
            from JobPosting j
            where j.active = true
              and j.roleFamily in :roles
              and j.seniority in :levels
              and (:remoteOnly = false or j.remote = true)
              and (cast(:postedSince as Instant) is null or coalesce(j.postedAt, j.firstSeenAt) >= :postedSince)
            """)
    long countMatching(Collection<RoleFamily> roles, Collection<Seniority> levels, boolean remoteOnly,
                       Instant postedSince);

    @Query("""
            select new com.jobtracker.jobs.JobListItem(
                     j.id, j.title, c.name, j.location, j.remote, j.url, coalesce(j.postedAt, j.firstSeenAt),
                     j.roleFamily, j.seniority)
            from JobPosting j join j.company c
            where j.id = :id
            """)
    Optional<JobListItem> findItem(long id);

    @Query("""
            select new com.jobtracker.jobs.JobListItem(
                     j.id, j.title, c.name, j.location, j.remote, j.url, coalesce(j.postedAt, j.firstSeenAt),
                     j.roleFamily, j.seniority)
            from JobPosting j join j.company c
            where j.url = :url
            order by j.active desc, j.id desc
            """)
    List<JobListItem> findItemsByUrl(String url, Limit limit);

    @Query("""
            select new com.jobtracker.jobs.JobListItem(
                     j.id, j.title, c.name, j.location, j.remote, j.url, coalesce(j.postedAt, j.firstSeenAt),
                     j.roleFamily, j.seniority)
            from JobPosting j join j.company c
            where c.source = :source and lower(c.boardSlug) = lower(:boardSlug) and lower(j.externalId) = lower(:externalId)
            """)
    Optional<JobListItem> findItemOnBoard(Source source, String boardSlug, String externalId);

    @Query("""
            select new com.jobtracker.jobs.JobListItem(
                     j.id, j.title, c.name, j.location, j.remote, j.url, coalesce(j.postedAt, j.firstSeenAt),
                     j.roleFamily, j.seniority)
            from JobPosting j join j.company c
            where c.source = :source and j.externalId = :externalId
            order by j.active desc, j.id desc
            """)
    List<JobListItem> findItemsBySourceAndExternalId(Source source, String externalId, Limit limit);
}
