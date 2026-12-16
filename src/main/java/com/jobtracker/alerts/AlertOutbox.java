package com.jobtracker.alerts;

import com.jobtracker.labels.Seniority;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class AlertOutbox {

    private final JdbcClient jdbc;

    AlertOutbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Long> usersWithDueAlerts(Instant now) {
        return jdbc.sql("""
                        SELECT DISTINCT user_id FROM notification_log
                        WHERE status = 'PENDING' AND send_after <= :now
                        ORDER BY user_id""")
                .param("now", Timestamp.from(now))
                .query(Long.class).list();
    }

    long countDue(Instant now) {
        return jdbc.sql("SELECT count(*) FROM notification_log WHERE status = 'PENDING' AND send_after <= :now")
                .param("now", Timestamp.from(now))
                .query(Long.class).single();
    }

    @Transactional
    public DueAlerts load(long userId, Instant now) {
        jdbc.sql("""
                        UPDATE notification_log n SET status = 'SKIPPED'
                        FROM job_postings p
                        WHERE p.id = n.job_posting_id
                          AND n.user_id = :userId AND n.status = 'PENDING' AND n.send_after <= :now
                          AND (NOT p.active
                               OR NOT EXISTS (SELECT 1 FROM alert_subscriptions s
                                              WHERE s.user_id = n.user_id AND s.id = ANY (n.subscription_ids)))""")
                .param("userId", userId)
                .param("now", Timestamp.from(now))
                .update();

        Optional<UUID> batch = batch(userId, now);
        if (batch.isEmpty()) {
            return new DueAlerts(userId, null, null, null, List.of(), List.of(), null);
        }

        List<DueRow> rows = jdbc.sql("""
                        SELECT n.id, p.id AS job_posting_id, p.title, c.name AS company, p.seniority, p.location, p.remote, p.url,
                               coalesce(p.posted_at, p.first_seen_at) AS posted_at, n.delivery, u.email, u.unsubscribe_token AS user_token,
                               u.name AS user_name
                        FROM notification_log n
                        JOIN users u ON u.id = n.user_id
                        JOIN job_postings p ON p.id = n.job_posting_id
                        JOIN companies c ON c.id = p.company_id
                        WHERE n.user_id = :userId AND n.status = 'PENDING' AND n.batch_key = :batch
                        ORDER BY coalesce(p.posted_at, p.first_seen_at) DESC, n.id""")
                .param("userId", userId)
                .param("batch", batch.get())
                .query((rs, row) -> new DueRow(rs.getString("email"), rs.getString("user_name"), rs.getString("user_token"),
                        new DueAlert(rs.getLong("id"), rs.getLong("job_posting_id"), rs.getString("title"), rs.getString("company"),
                                Seniority.valueOf(rs.getString("seniority")), rs.getString("location"),
                                rs.getBoolean("remote"), rs.getString("url"), rs.getTimestamp("posted_at").toInstant(),
                                "DIGEST".equals(rs.getString("delivery")))))
                .list();

        if (rows.isEmpty()) {
            return new DueAlerts(userId, null, null, null, List.of(), List.of(), null);
        }

        List<String> unsubscribeTokens = jdbc.sql("""
                        SELECT DISTINCT s.unsubscribe_token
                        FROM notification_log n
                        JOIN alert_subscriptions s ON s.user_id = n.user_id AND s.id = ANY (n.subscription_ids)
                        WHERE n.user_id = :userId AND n.status = 'PENDING' AND n.batch_key = :batch
                        ORDER BY s.unsubscribe_token""")
                .param("userId", userId)
                .param("batch", batch.get())
                .query(String.class).list();

        return new DueAlerts(userId, batch.get(), rows.getFirst().email(), rows.getFirst().name(),
                rows.stream().map(DueRow::alert).toList(), unsubscribeTokens, rows.getFirst().unsubscribeAllToken());
    }

    private Optional<UUID> batch(long userId, Instant now) {
        Optional<UUID> retry = jdbc.sql("""
                        SELECT batch_key FROM notification_log
                        WHERE user_id = :userId AND status = 'PENDING' AND send_after <= :now AND batch_key IS NOT NULL
                        ORDER BY id LIMIT 1""")
                .param("userId", userId)
                .param("now", Timestamp.from(now))
                .query(UUID.class).optional();
        if (retry.isPresent()) {
            return retry;
        }
        UUID fresh = UUID.randomUUID();
        int claimed = jdbc.sql("""
                        UPDATE notification_log SET batch_key = :batch
                        WHERE user_id = :userId AND status = 'PENDING' AND send_after <= :now AND batch_key IS NULL""")
                .param("batch", fresh)
                .param("userId", userId)
                .param("now", Timestamp.from(now))
                .update();
        return claimed == 0 ? Optional.empty() : Optional.of(fresh);
    }

    @Transactional
    public int markSent(long userId, List<Long> notificationIds, Instant now) {
        return jdbc.sql("""
                        UPDATE notification_log SET status = 'SENT', sent_at = :now
                        WHERE user_id = :userId AND id IN (:ids) AND status = 'PENDING'""")
                .param("userId", userId)
                .param("ids", notificationIds)
                .param("now", Timestamp.from(now))
                .update();
    }

    @Transactional
    public FailedAttempt markFailedAttempt(long userId, List<Long> notificationIds, Instant retryAt, int maxAttempts) {
        List<String> statuses = jdbc.sql("""
                        UPDATE notification_log
                        SET attempts   = attempts + 1,
                            send_after = :retryAt,
                            status     = CASE WHEN attempts + 1 >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END
                        WHERE user_id = :userId AND id IN (:ids) AND status = 'PENDING'
                        RETURNING status""")
                .param("userId", userId)
                .param("ids", notificationIds)
                .param("retryAt", Timestamp.from(retryAt))
                .param("maxAttempts", maxAttempts)
                .query(String.class).list();
        int failed = (int) statuses.stream().filter("FAILED"::equals).count();
        return new FailedAttempt(failed, statuses.size() - failed);
    }

    record FailedAttempt(int gaveUp, int willRetry) {
    }

    private record DueRow(String email, String name, String unsubscribeAllToken, DueAlert alert) {
    }
}
