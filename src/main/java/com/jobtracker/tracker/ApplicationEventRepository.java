package com.jobtracker.tracker;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

interface ApplicationEventRepository extends JpaRepository<ApplicationEvent, Long> {

    List<ApplicationEvent> findByApplicationIdOrderByIdAsc(Long applicationId);

    @Query("""
            select new com.jobtracker.tracker.StatusChange(e.fromStatus, e.toStatus, e.occurredAt)
            from ApplicationEvent e
            where e.applicationId = :applicationId
            order by e.id
            """)
    List<StatusChange> findHistory(Long applicationId);
}
