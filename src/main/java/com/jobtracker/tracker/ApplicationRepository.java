package com.jobtracker.tracker;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface ApplicationRepository extends JpaRepository<Application, Long> {

    @Query(value = """
            INSERT INTO applications (user_id, job_posting_id, url, company, title, status)
            VALUES (:userId, :jobPostingId, :url, left(:company, 300), left(:title, 300), 'SAVED')
            ON CONFLICT (user_id, job_posting_id) DO NOTHING
            RETURNING id
            """, nativeQuery = true)
    Optional<Long> insertFromPosting(long userId, long jobPostingId, String url, String company, String title);

    @Query(value = """
            INSERT INTO applications (user_id, url, company, title, status)
            VALUES (:userId, :url, :company, :title, 'SAVED')
            ON CONFLICT (user_id, url) WHERE job_posting_id IS NULL DO NOTHING
            RETURNING id
            """, nativeQuery = true)
    Optional<Long> insertFromLink(long userId, String url, String company, String title);

    @Query("select a.id from Application a where a.userId = :userId and a.url = :url and a.jobPostingId is null")
    Optional<Long> findUnlinkedIdByUserIdAndUrl(long userId, String url);

    @Query("select a.id from Application a where a.userId = :userId and a.jobPostingId = :jobPostingId")
    Optional<Long> findIdByUserIdAndJobPostingId(long userId, long jobPostingId);

    Optional<Application> findByIdAndUserId(long id, long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Application a where a.id = :id and a.userId = :userId")
    Optional<Application> findByIdAndUserIdForUpdate(long id, long userId);

    @Query("select a.jobPostingId as jobPostingId, a.id as applicationId from Application a "
            + "where a.userId = :userId and a.jobPostingId is not null")
    List<TrackedPosting> findTrackedPostingsByUserId(long userId);

    @Query("""
            select new com.jobtracker.tracker.ApplicationSummary(a.id, a.company, a.title, a.status, a.appliedAt, a.createdAt)
            from Application a
            where a.userId = :userId
            order by a.createdAt desc, a.id desc
            """)
    List<ApplicationSummary> findSummariesByUserId(long userId);

    interface TrackedPosting {
        Long getJobPostingId();

        Long getApplicationId();
    }
}
