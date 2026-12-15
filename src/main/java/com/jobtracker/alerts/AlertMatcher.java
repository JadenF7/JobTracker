package com.jobtracker.alerts;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;

@Component
public class AlertMatcher {

    private static final Logger log = LoggerFactory.getLogger(AlertMatcher.class);

    private static final String QUEUE_MATCHES = """
            WITH matches AS (
                SELECT s.user_id, p.id AS job_posting_id, bool_or(s.frequency = 'INSTANT') AS wants_instant,
                       array_agg(s.id ORDER BY s.id) AS subscription_ids
                FROM job_postings p
                JOIN companies c ON c.id = p.company_id
                JOIN alert_subscriptions s ON p.role_family = ANY (s.role_families)
                WHERE p.first_seen_at > :since
                  AND p.first_seen_at <= :until
                  AND p.active
                  AND p.role_family <> 'OTHER'
                  AND p.first_seen_at > s.created_at
                  AND p.first_seen_at > c.first_synced_at
                  AND (p.seniority = ANY (s.seniorities)
                       OR (cardinality(s.seniorities) = 0 AND p.seniority <> 'NOT_STATED')
                       OR (s.include_unstated_level AND p.seniority = 'NOT_STATED'))
                  AND (cardinality(s.keywords) = 0
                       OR EXISTS (SELECT 1 FROM unnest(s.keywords) k WHERE strpos(lower(p.title), lower(k)) > 0))
                  AND (cardinality(s.locations) = 0
                       OR EXISTS (SELECT 1 FROM unnest(s.locations) l
                                  WHERE strpos(lower(coalesce(p.location, '')), lower(l)) > 0))
                  AND (NOT s.remote_only OR p.remote)
                GROUP BY s.user_id, p.id
            ),
            routed AS (
                SELECT m.user_id, m.job_posting_id, m.subscription_ids,
                       m.wants_instant
                           AND (SELECT count(DISTINCT n.created_at)
                                FROM notification_log n
                                WHERE n.user_id = m.user_id
                                  AND n.delivery = 'INSTANT'
                                  AND n.created_at >= :dayStart) < :instantPerDay AS instant
                FROM matches m
            )
            INSERT INTO notification_log (user_id, job_posting_id, subscription_ids, status, delivery, send_after, created_at)
            SELECT user_id, job_posting_id, subscription_ids, 'PENDING',
                   CASE WHEN instant THEN 'INSTANT' ELSE 'DIGEST' END,
                   CASE WHEN instant THEN CAST(:now AS TIMESTAMPTZ) ELSE CAST(:nextDigest AS TIMESTAMPTZ) END,
                   CAST(:now AS TIMESTAMPTZ)
            FROM routed
            ON CONFLICT (user_id, job_posting_id) DO NOTHING
            """;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final AlertMatchingProperties properties;

    AlertMatcher(JdbcClient jdbc, Clock clock, AlertMatchingProperties properties) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.properties = properties;
    }

    @Transactional
    public MatchResult match() {
        Timestamp since = jdbc.sql("SELECT processed_up_to FROM alert_watermark FOR UPDATE")
                .query(Timestamp.class).single();
        Timestamp until = jdbc.sql("SELECT max(first_seen_at) FROM job_postings WHERE first_seen_at > :since")
                .param("since", since)
                .query(Timestamp.class).optional().orElse(null);
        if (until == null) {
            return new MatchResult(0, since.toInstant());
        }

        Instant now = Instant.now(clock);
        int queued = jdbc.sql(QUEUE_MATCHES)
                .param("since", since)
                .param("until", until)
                .param("now", Timestamp.from(now))
                .param("dayStart", Timestamp.from(properties.startOfDay(now)))
                .param("instantPerDay", properties.instantEmailsPerDay())
                .param("nextDigest", Timestamp.from(properties.nextDigest(now)))
                .update();
        jdbc.sql("UPDATE alert_watermark SET processed_up_to = :until").param("until", until).update();

        log.info("Alert matching queued {} notifications for postings first seen up to {}", queued, until.toInstant());
        return new MatchResult(queued, until.toInstant());
    }

    public record MatchResult(int queued, Instant processedUpTo) {
    }
}
