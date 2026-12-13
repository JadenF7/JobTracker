package com.jobtracker.alerts;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface AlertSubscriptionRepository extends JpaRepository<AlertSubscription, Long> {

    List<AlertSubscription> findByUserIdOrderByCreatedAtAscIdAsc(long userId);

    Optional<AlertSubscription> findByIdAndUserId(long id, long userId);

    @Modifying
    @Query("DELETE FROM AlertSubscription s WHERE s.id = :id AND s.userId = :userId")
    int deleteByIdAndUserId(long id, long userId);
}
