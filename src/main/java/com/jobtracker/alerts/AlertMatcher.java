package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;
import com.jobtracker.search.SearchCriteria;
import com.jobtracker.search.SearchSql;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AlertMatcher {

    private static final Logger log = LoggerFactory.getLogger(AlertMatcher.class);

    private static final String CANDIDATE = """
            SELECT CAST(:%1$ssubscription AS BIGINT) AS subscription_id, p.id AS job_posting_id
            FROM job_postings p
            JOIN companies c ON c.id = p.company_id
            WHERE p.first_seen_at > :since
              AND p.first_seen_at <= :until
              AND p.first_seen_at > :%1$screatedAt
              AND p.first_seen_at > c.first_synced_at
              AND %2$s""";

    private static final String QUEUE_MATCHES = """
            WITH candidates AS (
                SELECT * FROM unnest(CAST(:subscriptionIds AS BIGINT[]), CAST(:postingIds AS BIGINT[]))
                    AS c (subscription_id, job_posting_id)
            ),
            matches AS (
                SELECT s.user_id, a.job_posting_id, bool_or(s.frequency = 'INSTANT') AS wants_instant,
                       array_agg(s.id ORDER BY s.id) AS subscription_ids
                FROM candidates a
                JOIN alert_subscriptions s ON s.id = a.subscription_id
                GROUP BY s.user_id, a.job_posting_id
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

    static final int SEARCHES_PER_QUERY = 200;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final AlertMatchingProperties properties;
    private int searchesPerQuery = SEARCHES_PER_QUERY;

    AlertMatcher(JdbcClient jdbc, Clock clock, AlertMatchingProperties properties) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.properties = properties;
    }

    AlertMatcher searchesPerQuery(int size) {
        this.searchesPerQuery = size;
        return this;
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

        List<Long> subscriptionIds = new ArrayList<>();
        List<Long> postingIds = new ArrayList<>();
        long afterId = 0;
        List<StoredSearch> batch;
        do {
            batch = searches(afterId);
            if (!batch.isEmpty()) {
                collectCandidates(batch, since, until, subscriptionIds, postingIds);
                afterId = batch.getLast().id();
            }
        } while (batch.size() == searchesPerQuery);

        Instant now = Instant.now(clock);
        int queued = subscriptionIds.isEmpty() ? 0 : jdbc.sql(QUEUE_MATCHES)
                .param("subscriptionIds", subscriptionIds.toArray(Long[]::new))
                .param("postingIds", postingIds.toArray(Long[]::new))
                .param("now", Timestamp.from(now))
                .param("dayStart", Timestamp.from(properties.startOfDay(now)))
                .param("instantPerDay", properties.instantEmailsPerDay())
                .param("nextDigest", Timestamp.from(properties.nextDigest(now)))
                .update();
        jdbc.sql("UPDATE alert_watermark SET processed_up_to = :until").param("until", until).update();

        log.info("Alert matching queued {} notifications for postings first seen up to {}", queued, until.toInstant());
        return new MatchResult(queued, until.toInstant());
    }

    private void collectCandidates(List<StoredSearch> batch, Timestamp since, Timestamp until,
                                   List<Long> subscriptionIds, List<Long> postingIds) {
        List<String> branches = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (StoredSearch search : batch) {
            String prefix = "s" + search.id() + "_";
            SearchSql.Condition condition = SearchSql.where(search.criteria(), prefix);
            branches.add(CANDIDATE.formatted(prefix, condition.sql()));
            params.putAll(condition.params());
            params.put(prefix + "subscription", search.id());
            params.put(prefix + "createdAt", search.createdAt());
        }
        jdbc.sql(String.join("\nUNION ALL\n", branches))
                .params(params)
                .param("since", since)
                .param("until", until)
                .query((rs, n) -> {
                    subscriptionIds.add(rs.getLong("subscription_id"));
                    postingIds.add(rs.getLong("job_posting_id"));
                    return null;
                })
                .list();
    }

    private List<StoredSearch> searches(long afterId) {
        return jdbc.sql("""
                        SELECT id, created_at, role_families, seniorities, include_unstated_level, keywords, locations,
                               remote_only, countries, us_states, include_nationwide_remote, company_ids,
                               workplace_types
                        FROM alert_subscriptions
                        WHERE id > :afterId
                        ORDER BY id
                        LIMIT :limit""")
                .param("afterId", afterId)
                .param("limit", searchesPerQuery)
                .query((rs, n) -> new StoredSearch(rs.getLong("id"), rs.getTimestamp("created_at"),
                        SavedSearch.criteria(enums(rs.getArray("role_families"), RoleFamily.class),
                                enums(rs.getArray("seniorities"), Seniority.class),
                                rs.getBoolean("include_unstated_level"), strings(rs.getArray("keywords")),
                                strings(rs.getArray("locations")), rs.getBoolean("remote_only"))
                                .withPlaces(strings(rs.getArray("countries")), strings(rs.getArray("us_states")),
                                        rs.getBoolean("include_nationwide_remote"))
                                .withCompaniesAndWorkplaces(longs(rs.getArray("company_ids")),
                                        enums(rs.getArray("workplace_types"), WorkplaceType.class))))
                .list();
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    private static List<Long> longs(Array array) throws SQLException {
        return array == null ? List.of() : List.of((Long[]) array.getArray());
    }

    private static <E extends Enum<E>> Set<E> enums(Array array, Class<E> type) throws SQLException {
        return strings(array).stream().map(value -> Enum.valueOf(type, value)).collect(Collectors.toSet());
    }

    private record StoredSearch(long id, Timestamp createdAt, SearchCriteria criteria) {
    }

    public record MatchResult(int queued, Instant processedUpTo) {
    }
}
