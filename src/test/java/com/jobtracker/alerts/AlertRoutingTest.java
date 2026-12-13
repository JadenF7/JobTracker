package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.labels.RoleFamily;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class AlertRoutingTest {

    private static final Instant MORNING = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant TODAYS_DIGEST = Instant.parse("2026-12-01T13:00:00Z");
    private static final Instant TOMORROWS_DIGEST = Instant.parse("2026-12-02T13:00:00Z");

    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;
    @Autowired
    private JdbcClient jdbc;

    private long ada;
    private long acme;
    private int nextExternalId;
    private Instant watermark;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        acme = jdbc.sql("INSERT INTO companies (name, source, board_slug, first_synced_at) VALUES ('Acme', 'GREENHOUSE', 'acme', '2026-01-01T00:00:00Z') RETURNING id")
                .query(Long.class).single();
        watermark = MORNING.minus(Duration.ofDays(1));
        resetWatermark();
    }

    @Test
    void anInstantSearchIsSentStraightAway() {
        subscribe(AlertFrequency.INSTANT);
        posting();

        matcherAt(MORNING, 10).match();

        assertThat(rows()).containsExactly("INSTANT@" + MORNING);
        assertThat(jdbc.sql("SELECT created_at FROM notification_log").query(Timestamp.class).single().toInstant())
                .isEqualTo(MORNING);
    }

    @Test
    void aDailySearchWaitsForTodaysDigest() {
        subscribe(AlertFrequency.DAILY);
        posting();

        matcherAt(MORNING, 10).match();

        assertThat(rows()).containsExactly("DIGEST@" + TODAYS_DIGEST);
    }

    @Test
    void afterTheDigestHourADailySearchWaitsForTomorrow() {
        subscribe(AlertFrequency.DAILY);
        posting();

        matcherAt(TODAYS_DIGEST, 10).match();

        assertThat(rows()).containsExactly("DIGEST@" + TOMORROWS_DIGEST);
    }

    @Test
    void aJobMatchingAnInstantAndADailySearchIsQueuedOnceAsInstant() {
        subscribe(AlertFrequency.DAILY);
        subscribe(AlertFrequency.INSTANT);
        posting();

        assertThat(matcherAt(MORNING, 10).match().queued()).isEqualTo(1);

        assertThat(rows()).containsExactly("INSTANT@" + MORNING);
    }

    @Test
    void theEleventhInstantEmailOfTheDayGoesToTheDigest() {
        subscribe(AlertFrequency.INSTANT);
        for (int i = 0; i < 10; i++) {
            earlierBatch("INSTANT", MORNING.minus(Duration.ofMinutes(15L * (i + 1))));
        }
        long fresh = posting();

        matcherAt(MORNING, 10).match();

        assertThat(rowFor(fresh)).isEqualTo("DIGEST@" + TODAYS_DIGEST);
    }

    @Test
    void theTenthInstantEmailOfTheDayIsStillInstant() {
        subscribe(AlertFrequency.INSTANT);
        for (int i = 0; i < 9; i++) {
            earlierBatch("INSTANT", MORNING.minus(Duration.ofMinutes(15L * (i + 1))));
        }
        long fresh = posting();

        matcherAt(MORNING, 10).match();

        assertThat(rowFor(fresh)).isEqualTo("INSTANT@" + MORNING);
    }

    @Test
    void yesterdaysEmailsDoNotCountTowardsTodaysCap() {
        subscribe(AlertFrequency.INSTANT);
        for (int i = 0; i < 10; i++) {
            earlierBatch("INSTANT", Instant.parse("2026-11-30T23:00:00Z").minus(Duration.ofMinutes(i)));
        }
        long fresh = posting();

        matcherAt(MORNING, 10).match();

        assertThat(rowFor(fresh)).isEqualTo("INSTANT@" + MORNING);
    }

    @Test
    void digestRowsDoNotCountTowardsTheCap() {
        subscribe(AlertFrequency.INSTANT);
        earlierBatch("DIGEST", MORNING.minus(Duration.ofMinutes(30)));
        long fresh = posting();

        matcherAt(MORNING, 1).match();

        assertThat(rowFor(fresh)).isEqualTo("INSTANT@" + MORNING);
    }

    @Test
    void theCapCountsEmailsNotJobs() {
        subscribe(AlertFrequency.INSTANT);
        long first = posting();
        long second = posting();
        long third = posting();
        matcherAt(MORNING, 2).match();

        long fourth = posting(MORNING.plusSeconds(60));
        matcherAt(MORNING.plus(Duration.ofMinutes(15)), 2).match();

        long fifth = posting(MORNING.plus(Duration.ofMinutes(16)));
        matcherAt(MORNING.plus(Duration.ofMinutes(30)), 2).match();

        assertThat(List.of(rowFor(first), rowFor(second), rowFor(third)))
                .containsOnly("INSTANT@" + MORNING);
        assertThat(rowFor(fourth)).isEqualTo("INSTANT@" + MORNING.plus(Duration.ofMinutes(15)));
        assertThat(rowFor(fifth)).isEqualTo("DIGEST@" + TODAYS_DIGEST);
    }

    @Test
    void theDayIsAUtcDay() {
        AlertMatchingProperties properties = new AlertMatchingProperties(10, LocalTime.of(13, 0));

        assertThat(properties.startOfDay(Instant.parse("2026-12-01T23:59:00Z"))).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
        assertThat(properties.nextDigest(Instant.parse("2026-12-01T12:59:59Z"))).isEqualTo(TODAYS_DIGEST);
        assertThat(properties.nextDigest(TODAYS_DIGEST)).isEqualTo(TOMORROWS_DIGEST);
    }

    private AlertMatcher matcherAt(Instant now, int instantPerDay) {
        return new AlertMatcher(jdbc, Clock.fixed(now, ZoneOffset.UTC),
                new AlertMatchingProperties(instantPerDay, LocalTime.of(13, 0)));
    }

    private void subscribe(AlertFrequency frequency) {
        long id = alerts.create(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(), List.of(),
                false, frequency));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = '2026-01-01T00:00:00Z' WHERE id = ?").param(id).update();
    }

    private long posting() {
        return posting(watermark.plusSeconds(60));
    }

    private long posting(Instant firstSeen) {
        String externalId = String.valueOf(++nextExternalId);
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version, first_seen_at)
                        VALUES (?, ?, 'Engineer', ?, 'SOFTWARE', 'MID', 1, ?)
                        RETURNING id""")
                .params(acme, externalId, "https://example.com/jobs/" + externalId, Timestamp.from(firstSeen))
                .query(Long.class).single();
    }

    private void earlierBatch(String delivery, Instant createdAt) {
        long posting = posting(watermark.minusSeconds(3600));
        jdbc.sql("""
                        INSERT INTO notification_log (user_id, job_posting_id, status, delivery, send_after, sent_at, created_at)
                        VALUES (?, ?, 'SENT', ?, ?, ?, ?)""")
                .params(ada, posting, delivery, Timestamp.from(createdAt), Timestamp.from(createdAt), Timestamp.from(createdAt))
                .update();
    }

    private void resetWatermark() {
        jdbc.sql("DELETE FROM alert_watermark").update();
        jdbc.sql("INSERT INTO alert_watermark (processed_up_to) VALUES (?)").param(Timestamp.from(watermark)).update();
    }

    private List<String> rows() {
        return jdbc.sql("SELECT delivery, send_after FROM notification_log WHERE status = 'PENDING' ORDER BY id")
                .query((rs, row) -> rs.getString("delivery") + "@" + rs.getTimestamp("send_after").toInstant())
                .list();
    }

    private String rowFor(long postingId) {
        return jdbc.sql("SELECT delivery, send_after FROM notification_log WHERE job_posting_id = ?")
                .param(postingId)
                .query((rs, row) -> rs.getString("delivery") + "@" + rs.getTimestamp("send_after").toInstant())
                .single();
    }
}
