package com.jobtracker.tracker;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;

interface ApplicationRepository extends JpaRepository<Application, Long> {

    @Query(value = """
            INSERT INTO applications (user_id, job_posting_id, url, company, title, status)
            VALUES (:userId, :jobPostingId, :url, :company, :title, 'SAVED')
            ON CONFLICT (user_id, job_posting_id) DO NOTHING
            RETURNING id
            """, nativeQuery = true)
    Optional<Long> insertFromPosting(long userId, long jobPostingId, String url, String company, String title);

    @Query("select a.id from Application a where a.userId = :userId and a.jobPostingId = :jobPostingId")
    Optional<Long> findIdByUserIdAndJobPostingId(long userId, long jobPostingId);

    Optional<Application> findByIdAndUserId(long id, long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Application a where a.id = :id and a.userId = :userId")
    Optional<Application> findByIdAndUserIdForUpdate(long id, long userId);

    @Query("select a.jobPostingId from Application a where a.userId = :userId and a.jobPostingId is not null")
    Set<Long> findJobPostingIdsByUserId(long userId);
}
