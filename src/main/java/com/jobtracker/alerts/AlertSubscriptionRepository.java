package com.jobtracker.alerts;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

interface AlertSubscriptionRepository extends JpaRepository<AlertSubscription, Long> {

    List<AlertSubscription> findByUserIdOrderByCreatedAtAscIdAsc(long userId);

    Optional<AlertSubscription> findByIdAndUserId(long id, long userId);

    List<AlertSubscription> findByUnsubscribeTokenInOrderByCreatedAtAscIdAsc(Collection<String> tokens);

    @Query(value = "SELECT id FROM users WHERE unsubscribe_token = :token", nativeQuery = true)
    Optional<Long> findUserIdByUnsubscribeToken(String token);

    long countByUserId(long userId);

    @Modifying
    @Query("DELETE FROM AlertSubscription s WHERE s.userId = :userId")
    int deleteByUserId(long userId);

    @Modifying
    @Query("DELETE FROM AlertSubscription s WHERE s.unsubscribeToken IN :tokens")
    int deleteByUnsubscribeTokenIn(Collection<String> tokens);

    @Modifying
    @Query("DELETE FROM AlertSubscription s WHERE s.id = :id AND s.userId = :userId")
    int deleteByIdAndUserId(long id, long userId);
}
