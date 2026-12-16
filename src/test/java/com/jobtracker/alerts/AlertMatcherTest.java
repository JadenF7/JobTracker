package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.ingestion.SyncFinished;
import com.jobtracker.jobs.JobPostingRepository;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalTime;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class AlertMatcherTest {

    private static final Instant WATERMARK = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private AlertMatcher matcher;
    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;
    @Autowired
    private JobPostingRepository postings;
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private JdbcClient jdbc;

    private long ada;
    private long grace;
    private long acme;
    private int nextExternalId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        jdbc.sql("DELETE FROM alert_watermark").update();
        jdbc.sql("INSERT INTO alert_watermark (processed_up_to) VALUES (?)").param(Timestamp.from(WATERMARK)).update();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace").getId();
        acme = jdbc.sql("""
                        INSERT INTO companies (name, source, board_slug, first_synced_at)
                        VALUES ('Acme', 'GREENHOUSE', 'acme', ?) RETURNING id""")
                .param(Timestamp.from(WATERMARK.minusSeconds(86400)))
                .query(Long.class).single();
    }

    @Test
    void matchesOnRoleFamily() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        long software = posting("Engineer", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        posting("Analyst", RoleFamily.DATA, Seniority.ENTRY, null, false, 2);

        matcher.match();

        assertThat(queued(ada)).containsExactly(software);
    }

    @Test
    void eachRowRemembersEverySearchThatMatchedIt() {
        long software = subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        long softwareOrData = subscribe(ada, search(Set.of(RoleFamily.SOFTWARE, RoleFamily.DATA)));
        subscribe(ada, search(Set.of(RoleFamily.SECURITY)));
        long gracesSearch = subscribe(grace, search(Set.of(RoleFamily.SOFTWARE)));
        long engineer = posting("Engineer", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        long analyst = posting("Analyst", RoleFamily.DATA, Seniority.ENTRY, null, false, 2);

        matcher.match();

        assertThat(searchesFor(ada, engineer)).containsExactly(software, softwareOrData);
        assertThat(searchesFor(ada, analyst)).containsExactly(softwareOrData);
        assertThat(searchesFor(grace, engineer)).containsExactly(gracesSearch);
    }

    @Test
    void searchesMatchedInDifferentBatchesStillShareOneRowAndInstantWins() {
        long daily = subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(), List.of(),
                false, AlertFrequency.DAILY));
        long gracesSearch = subscribe(grace, search(Set.of(RoleFamily.SOFTWARE)));
        long instant = subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        long engineer = posting("Engineer", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        AlertMatcher oneSearchAtATime = new AlertMatcher(jdbc, Clock.systemUTC(),
                new AlertMatchingProperties(10, LocalTime.of(13, 0))).searchesPerQuery(1);

        assertThat(oneSearchAtATime.match().queued()).isEqualTo(2);

        assertThat(searchesFor(ada, engineer)).containsExactly(daily, instant);
        assertThat(searchesFor(grace, engineer)).containsExactly(gracesSearch);
        assertThat(jdbc.sql("SELECT delivery FROM notification_log WHERE user_id = ?").param(ada)
                .query(String.class).single()).isEqualTo("INSTANT");
        assertThat(storedWatermark()).isEqualTo(WATERMARK.plusSeconds(60));
    }

    @Test
    void manySavedSearchesAreMatchedInBoundedQueries() {
        for (int i = 0; i < AlertMatcher.SEARCHES_PER_QUERY * 2 + 5; i++) {
            subscribe(i % 2 == 0 ? ada : grace, search(Set.of(i % 3 == 0 ? RoleFamily.DATA : RoleFamily.SOFTWARE)));
        }
        long engineer = posting("Engineer", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        long analyst = posting("Analyst", RoleFamily.DATA, Seniority.ENTRY, null, false, 2);

        assertThat(matcher.match().queued()).isEqualTo(4);

        assertThat(searchesFor(ada, engineer).size() + searchesFor(grace, engineer).size()
                + searchesFor(ada, analyst).size() + searchesFor(grace, analyst).size())
                .isEqualTo(AlertMatcher.SEARCHES_PER_QUERY * 2 + 5);
    }

    @Test
    void matchesOnlyTheChosenLevelsWhenNotStatedIsExcluded() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(Seniority.ENTRY), false,
                List.of(), List.of(), false, null));
        long entry = posting("Engineer I", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        posting("Senior Engineer", RoleFamily.SOFTWARE, Seniority.SENIOR, null, false, 2);
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.NOT_STATED, null, false, 3);

        matcher.match();

        assertThat(queued(ada)).containsExactly(entry);
    }

    @Test
    void notStatedMatchesWhenTheSearchIncludesIt() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(Seniority.ENTRY), true,
                List.of(), List.of(), false, null));
        long entry = posting("Engineer I", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        long unstated = posting("Engineer", RoleFamily.SOFTWARE, Seniority.NOT_STATED, null, false, 2);
        posting("Senior Engineer", RoleFamily.SOFTWARE, Seniority.SENIOR, null, false, 3);

        matcher.match();

        assertThat(queued(ada)).containsExactlyInAnyOrder(entry, unstated);
    }

    @Test
    void noLevelsMeansAnyStatedLevel() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), false, List.of(), List.of(), false, null));
        long entry = posting("Engineer I", RoleFamily.SOFTWARE, Seniority.ENTRY, null, false, 1);
        long staff = posting("Staff Engineer", RoleFamily.SOFTWARE, Seniority.STAFF_PLUS, null, false, 2);
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.NOT_STATED, null, false, 3);

        matcher.match();

        assertThat(queued(ada)).containsExactlyInAnyOrder(entry, staff);
    }

    @Test
    void keywordsMatchAnyPartOfTheTitleIgnoringCase() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of("backend", "PLATFORM"),
                List.of(), false, null));
        long backend = posting("Senior Backend Engineer", RoleFamily.SOFTWARE, Seniority.SENIOR, null, false, 1);
        long platform = posting("Platform Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 2);
        posting("Frontend Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 3);

        matcher.match();

        assertThat(queued(ada)).containsExactlyInAnyOrder(backend, platform);
    }

    @Test
    void locationsMatchAnyPartOfTheLocationIgnoringCase() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(),
                List.of("new york", "Seattle"), false, null));
        long newYork = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, "New York, NY", false, 1);
        long seattle = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, "Seattle, WA; Remote", true, 2);
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, "Austin, TX", false, 3);
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, true, 4);

        matcher.match();

        assertThat(queued(ada)).containsExactlyInAnyOrder(newYork, seattle);
    }

    @Test
    void remoteOnlyMatchesOnlyRemotePostings() {
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(), List.of(), true, null));
        long remote = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, "Remote", true, 1);
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, "Remote-friendly office", false, 2);

        matcher.match();

        assertThat(queued(ada)).containsExactly(remote);
    }

    @Test
    void otherAndClosedPostingsNeverMatch() {
        subscribe(ada, search(EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER))));
        posting("Sales Engineer", RoleFamily.OTHER, Seniority.MID, null, false, 1);
        long closed = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 2);
        jdbc.sql("UPDATE job_postings SET active = FALSE WHERE id = ?").param(closed).update();

        matcher.match();

        assertThat(queued(ada)).isEmpty();
    }

    @Test
    void eachUserGetsOneRowPerPostingHoweverManySearchesMatch() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        subscribe(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of("engineer"), List.of(), false, null));
        subscribe(grace, search(Set.of(RoleFamily.SOFTWARE)));
        long posting = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);

        assertThat(matcher.match().queued()).isEqualTo(2);

        assertThat(queued(ada)).containsExactly(posting);
        assertThat(queued(grace)).containsExactly(posting);
        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).list())
                .containsOnly("PENDING:0");
    }

    @Test
    void runningTwiceQueuesNothingTheSecondTime() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);

        assertThat(matcher.match().queued()).isEqualTo(1);
        assertThat(matcher.match().queued()).isZero();
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void theUniqueConstraintStopsRepeatsEvenIfTheWatermarkGoesBack() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);
        matcher.match();

        jdbc.sql("UPDATE alert_watermark SET processed_up_to = ?").param(Timestamp.from(WATERMARK)).update();

        assertThat(matcher.match().queued()).isZero();
        assertThat(rowCount()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO notification_log (user_id, job_posting_id, send_after) SELECT user_id, job_posting_id, now() FROM notification_log").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aPostingThatClosesAndReopensDoesNotAlertAgain() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);
        matcher.match();

        jdbc.sql("UPDATE job_postings SET active = FALSE").update();
        transaction.executeWithoutResult(status -> postings.upsert(acme, "1", "Engineer", null, false,
                "https://example.com/jobs/1", null, "SOFTWARE", "MID", 1, WATERMARK.plusSeconds(3600)));

        assertThat(jdbc.sql("SELECT active FROM job_postings").query(Boolean.class).single()).isTrue();
        assertThat(matcher.match().queued()).isZero();
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void postingsSeenBeforeTheWatermarkAreNeverQueued() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Old Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, -60);
        posting("Engineer at the watermark", RoleFamily.SOFTWARE, Seniority.MID, null, false, 0);

        assertThat(matcher.match().queued()).isZero();
    }

    @Test
    void theMigrationStartsTheWatermarkSoTheFirstRunDoesNotFlood() {
        assertThat(jdbc.sql("SELECT count(*) FROM alert_watermark").query(Long.class).single()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO alert_watermark (id, processed_up_to) VALUES (FALSE, now())").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aNewSearchIsNotFloodedWithPostingsSeenBeforeItWasCreated() {
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);
        long search = alerts.create(ada, search(Set.of(RoleFamily.SOFTWARE)));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?")
                .params(Timestamp.from(WATERMARK.plusSeconds(120)), search).update();
        long later = posting("Engineer II", RoleFamily.SOFTWARE, Seniority.MID, null, false, 3);

        matcher.match();

        assertThat(queued(ada)).containsExactly(later);
    }

    @Test
    void theWatermarkMovesToTheNewestPostingProcessedNotTheClock() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);
        posting("Other", RoleFamily.OTHER, Seniority.MID, null, false, 5);

        assertThat(matcher.match().processedUpTo()).isEqualTo(WATERMARK.plusSeconds(5 * 60));
        assertThat(storedWatermark()).isEqualTo(WATERMARK.plusSeconds(5 * 60));

        long next = posting("Engineer II", RoleFamily.SOFTWARE, Seniority.MID, null, false, 6);
        matcher.match();
        assertThat(queued(ada)).hasSize(2).contains(next);
    }

    @Test
    void nothingNewLeavesTheWatermarkAlone() {
        assertThat(matcher.match()).isEqualTo(new AlertMatcher.MatchResult(0, WATERMARK));
        assertThat(storedWatermark()).isEqualTo(WATERMARK);
    }

    @Test
    void postingsFromACompanysFirstSyncAreBacklogNotNewJobs() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        long newco = jdbc.sql("INSERT INTO companies (name, source, board_slug, first_synced_at) VALUES ('Newco', 'GREENHOUSE', 'newco', ?) RETURNING id")
                .param(Timestamp.from(WATERMARK.plusSeconds(60))).query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version, first_seen_at, posted_at)
                        VALUES (?, 'old', 'Engineer', 'https://example.com/old', 'SOFTWARE', 'MID', 1, ?, ?)""")
                .params(newco, Timestamp.from(WATERMARK.plusSeconds(60)), Timestamp.from(WATERMARK.minusSeconds(180L * 86400)))
                .update();

        assertThat(matcher.match().queued()).isZero();
    }

    @Test
    void aCompanyThatHasNeverSyncedNeverAlerts() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        jdbc.sql("UPDATE companies SET first_synced_at = NULL WHERE id = ?").param(acme).update();
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);

        assertThat(matcher.match().queued()).isZero();
    }

    @Test
    void aFinishedSyncTriggersMatching() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        long posting = posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);

        events.publishEvent(new SyncFinished(1, 0));

        assertThat(queued(ada)).containsExactly(posting);
    }

    @Test
    void aMatchingFailureDoesNotBreakTheSync() {
        jdbc.sql("DELETE FROM alert_watermark").update();

        assertThatCode(() -> events.publishEvent(new SyncFinished(1, 0))).doesNotThrowAnyException();
    }

    @Test
    void deletingAnAccountDeletesItsQueuedNotifications() {
        subscribe(ada, search(Set.of(RoleFamily.SOFTWARE)));
        subscribe(grace, search(Set.of(RoleFamily.SOFTWARE)));
        posting("Engineer", RoleFamily.SOFTWARE, Seniority.MID, null, false, 1);
        matcher.match();

        users.delete(ada);

        assertThat(jdbc.sql("SELECT user_id FROM notification_log").query(Long.class).list()).containsExactly(grace);
    }

    private List<Long> searchesFor(long userId, long postingId) {
        return jdbc.sql("SELECT unnest(subscription_ids) FROM notification_log WHERE user_id = ? AND job_posting_id = ?")
                .params(userId, postingId).query(Long.class).list();
    }

    private long subscribe(long userId, SavedSearch search) {
        long id = alerts.create(userId, search);
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?")
                .params(Timestamp.from(WATERMARK.minusSeconds(3600)), id).update();
        return id;
    }

    private long posting(String title, RoleFamily role, Seniority level, String location, boolean remote,
                         int minutesAfterWatermark) {
        String externalId = String.valueOf(++nextExternalId);
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url, role_family,
                                                  seniority, classifier_version, first_seen_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?)
                        RETURNING id""")
                .params(acme, externalId, title, location, remote, "https://example.com/jobs/" + externalId,
                        role.name(), level.name(), Timestamp.from(WATERMARK.plusSeconds(minutesAfterWatermark * 60L)))
                .query(Long.class).single();
    }

    private List<Long> queued(long userId) {
        return jdbc.sql("SELECT job_posting_id FROM notification_log WHERE user_id = ? ORDER BY job_posting_id")
                .param(userId).query(Long.class).list();
    }

    private Instant storedWatermark() {
        return jdbc.sql("SELECT processed_up_to FROM alert_watermark").query(Timestamp.class).single().toInstant();
    }

    private long rowCount() {
        return jdbc.sql("SELECT count(*) FROM notification_log").query(Long.class).single();
    }

    private static SavedSearch search(Set<RoleFamily> roles) {
        return new SavedSearch(roles, Set.of(), true, List.of(), List.of(), false, AlertFrequency.INSTANT);
    }
}
