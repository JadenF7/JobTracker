package com.jobtracker.jobs;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CompanyRepository extends JpaRepository<Company, Long> {

    List<Company> findBySourceAndActiveTrueOrderByNameAsc(Source source);

    Optional<Company> findFirstBySourceAndBoardSlugIgnoreCase(Source source, String boardSlug);

    @Transactional
    @Modifying
    @Query("""
            update Company c
            set c.lastSuccessAt = :syncedAt, c.lastJobCount = :jobCount,
                c.firstSyncedAt = coalesce(c.firstSyncedAt, :syncedAt)
            where c.id = :id""")
    void markSynced(Long id, Instant syncedAt, int jobCount);

    @Transactional
    @Modifying
    @Query("update Company c set c.lastJobCount = :jobCount where c.id = :id")
    void updateLastJobCount(Long id, int jobCount);

    @Transactional
    @Modifying
    @Query("update Company c set c.active = false where c.id = :id")
    void deactivate(Long id);
}
