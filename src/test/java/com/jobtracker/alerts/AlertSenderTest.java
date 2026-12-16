package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.email.EmailAlreadySentException;
import com.jobtracker.email.EmailMessage;
import com.jobtracker.email.EmailRateLimitedException;
import com.jobtracker.email.EmailSendException;
import com.jobtracker.email.EmailSender;
import com.jobtracker.labels.RoleFamily;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class AlertSenderTest {

    private static final Instant NOW = Instant.parse("2026-12-01T15:00:00Z");
    private static final AlertSenderProperties PROPERTIES =
            new AlertSenderProperties(Duration.ofMinutes(10), 3, Duration.ZERO);

    @Autowired
    private AlertOutbox outbox;
    @Autowired
    private AlertEmail emails;
    @Autowired
    private UserService users;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private AlertService alerts;

    private final FakeEmailSender inbox = new FakeEmailSender();
    private final MutableClock clock = new MutableClock(NOW);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private AlertSender sender;
    private long ada;
    private long grace;
    private long acme;
    private long adasSearch;
    private long gracesSearch;
    private int nextExternalId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace").getId();
        acme = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') RETURNING id")
                .query(Long.class).single();
        adasSearch = alerts.create(ada, search(Set.of(RoleFamily.SOFTWARE)));
        gracesSearch = alerts.create(grace, search(Set.of(RoleFamily.SOFTWARE)));
        sender = new AlertSender(outbox, emails, inbox, PROPERTIES, clock, meters);
    }

    @Test
    void oneUserWithThreeDueRowsGetsOneEmailNewestFirst() {
        queue(ada, posting("Backend Engineer", "ENTRY", "New York, NY", false, 3));
        queue(ada, posting("Platform Engineer", "MID", null, true, 1));
        queue(ada, posting("Data Engineer", "NOT_STATED", "Austin, TX", false, 2));

        sender.sendDue();

        assertThat(inbox.sent).hasSize(1);
        EmailMessage email = inbox.sent.getFirst();
        assertThat(email.to()).isEqualTo("ada@example.com");
        assertThat(email.subject()).isEqualTo("3 new jobs, including Platform Engineer at Acme");
        assertThat(email.text()).containsSubsequence("Platform Engineer", "Data Engineer", "Backend Engineer");
        assertThat(email.html()).containsSubsequence("Platform Engineer", "Data Engineer", "Backend Engineer");
        assertThat(statuses()).containsOnly("SENT");
        assertThat(jdbc.sql("SELECT count(*) FROM notification_log WHERE sent_at = ?").param(Timestamp.from(NOW))
                .query(Long.class).single()).isEqualTo(3);
        assertThat(sentCount()).isEqualTo(1);
    }

    @Test
    void theEmailShowsCompanyTitleLevelLocationAndLink() {
        queue(ada, posting("Backend Engineer", "ENTRY", "New York, NY", true, 1));

        sender.sendDue();

        EmailMessage email = inbox.sent.getFirst();
        assertThat(email.subject()).isEqualTo("New job: Backend Engineer at Acme");
        assertThat(email.text()).contains("Hi Ada,", "Backend Engineer at Acme",
                "Entry · New York, NY · Remote · Posted Dec 1", "https://example.com/jobs/1");
        assertThat(email.html()).contains("Hi Ada,", "href=\"https://example.com/jobs/1\"", "Acme",
                "Entry · New York, NY · Remote · Posted Dec 1");
    }

    @Test
    void remoteIsNotRepeatedWhenTheLocationAlreadySaysSo() {
        queue(ada, posting("Backend Engineer", "MID", "Remote - US", true, 1));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).contains("Mid · Remote - US · Posted Dec 1").doesNotContain("· Remote ·");
    }

    @Test
    void thePlainTextHasNoDoubleBlankLines() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(ada, posting("Platform Engineer", "MID", null, false, 2));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).doesNotContain("\n\n\n").contains("jobId=1\n\nPlatform Engineer");
    }

    @Test
    void notStatedLevelsAreLeftOutOfTheDetails() {
        queue(ada, posting("Engineer", "NOT_STATED", null, false, 1));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).contains("\nPosted Dec 1\n").doesNotContain("Not stated");
    }

    @Test
    void titlesAreEscapedInTheHtml() {
        queue(ada, posting("<script>alert(1)</script> Engineer", "MID", null, false, 1));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().html()).doesNotContain("<script>").contains("&lt;script&gt;");
    }

    @Test
    void eachUserGetsTheirOwnEmailWithOnlyTheirJobs() {
        long shared = posting("Backend Engineer", "MID", null, false, 1);
        queue(ada, shared);
        queue(grace, shared);
        queue(grace, posting("Security Engineer", "MID", null, false, 2));

        sender.sendDue();

        assertThat(inbox.sent).extracting(EmailMessage::to).containsExactlyInAnyOrder("ada@example.com", "grace@example.com");
        EmailMessage toAda = inbox.sent.stream().filter(e -> e.to().equals("ada@example.com")).findFirst().orElseThrow();
        assertThat(toAda.text()).contains("Backend Engineer").doesNotContain("Security Engineer");
    }

    @Test
    void rowsThatAreNotDueYetWait() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1), NOW.plusSeconds(60));

        sender.sendDue();
        assertThat(inbox.sent).isEmpty();

        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.sent).hasSize(1);
    }

    @Test
    void onlyTheDueRowsGoInTheEmail() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(ada, posting("Later Engineer", "MID", null, false, 2), NOW.plusSeconds(3600));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).contains("Backend Engineer").doesNotContain("Later Engineer");
        assertThat(jdbc.sql("SELECT status FROM notification_log ORDER BY id").query(String.class).list())
                .containsExactly("SENT", "PENDING");
    }

    @Test
    void markingSentNeverOverwritesARowThatIsNoLongerPending() {
        long skipped = posting("Closed Engineer", "MID", null, false, 1);
        queue(ada, skipped);
        jdbc.sql("UPDATE notification_log SET status = 'SKIPPED'").update();
        long id = jdbc.sql("SELECT id FROM notification_log").query(Long.class).single();

        assertThat(outbox.markSent(ada, List.of(id), NOW)).isZero();
        assertThat(statuses()).containsOnly("SKIPPED");
    }

    @Test
    void anUnexpectedErrorForOneUserDoesNotStopTheNext() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        AlertEmail breaksForAda = new AlertEmail("http://localhost:8080") {
            @Override
            EmailMessage render(DueAlerts due) {
                if (due.email().equals("ada@example.com")) {
                    throw new IllegalStateException("template bug");
                }
                return super.render(due);
            }
        };
        sender = new AlertSender(outbox, breaksForAda, inbox, PROPERTIES, clock, meters);

        sender.sendDue();

        assertThat(inbox.sent).extracting(EmailMessage::to).containsExactly("grace@example.com");
        assertThat(jdbc.sql("SELECT status FROM notification_log WHERE user_id = ?").param(ada).query(String.class).single())
                .isEqualTo("PENDING");
    }

    @Test
    void theSenderBeanIsNotTransactional() {
        assertThat(AopUtils.isAopProxy(context.getBean(AlertSender.class))).isFalse();
    }

    @Test
    void aDigestRowWaitsForTheDigestTimeAndSaysItIsADigest() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1), NOW.plus(Duration.ofHours(2)));
        jdbc.sql("UPDATE notification_log SET delivery = 'DIGEST'").update();

        sender.sendDue();
        assertThat(inbox.sent).isEmpty();

        clock.advance(Duration.ofHours(2));
        sender.sendDue();

        EmailMessage email = inbox.sent.getFirst();
        assertThat(email.subject()).isEqualTo("Your daily digest: 1 new job, including Backend Engineer at Acme");
        assertThat(email.text()).contains("Here are today's 1 new job matching your saved searches.");
    }

    @Test
    void aLargeEmailShowsTheNewestFiftyAndLinksToTheRest() {
        for (int i = 1; i <= 60; i++) {
            queue(ada, posting("Engineer " + i, "MID", null, false, i));
        }

        sender.sendDue();

        EmailMessage email = inbox.sent.getFirst();
        assertThat(email.subject()).startsWith("60 new jobs, including Engineer 1 at Acme");
        assertThat(email.text()).contains("Engineer 50 at Acme", "And 10 more on JobTracker: http://localhost:8080/?postedWithin=7")
                .doesNotContain("Engineer 51 at Acme");
        assertThat(email.html()).contains("And 10 more on JobTracker", "href=\"http://localhost:8080/?postedWithin=7\"")
                .doesNotContain("Engineer 51<");
        assertThat(statuses()).hasSize(60).containsOnly("SENT");
    }

    @Test
    void theMoreLinkOpensTheJobsPageSignedInOrOut() throws Exception {
        for (int i = 1; i <= 51; i++) {
            queue(ada, posting("Engineer " + i, "MID", null, false, i));
        }
        sender.sendDue();
        URI link = URI.create(linkAfter(inbox.sent.getFirst().text(), "And 1 more on JobTracker:"));
        MockMvc mvc = mvc();

        mvc.perform(get(link)).andExpect(status().isOk());
        mvc.perform(get(link).with(oidcLogin().idToken(token -> token.subject("google-ada"))))
                .andExpect(status().isOk());
    }

    @Test
    void everyJobHasATrackLinkAndTheFooterLinksToEditingAndUnsubscribing() {
        long posting = posting("Backend Engineer", "MID", null, false, 1);
        queue(ada, posting);

        sender.sendDue();

        EmailMessage email = inbox.sent.getFirst();
        String track = "http://localhost:8080/applications/track?jobId=" + posting;
        String unsubscribe = "http://localhost:8080/unsubscribe?token=" + token(adasSearch);
        String stopAll = "http://localhost:8080/unsubscribe/all?token=" + userToken(ada);
        assertThat(email.text()).contains("Track this job: " + track, "Edit your searches: http://localhost:8080/alerts",
                "Unsubscribe from these searches: " + unsubscribe, "Stop all alerts: " + stopAll);
        assertThat(email.html()).contains("href=\"" + track + "\"", "href=\"http://localhost:8080/alerts\"",
                "href=\"" + unsubscribe + "\"", "href=\"" + stopAll + "\"");
        assertThat(email.headers()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "List-Unsubscribe", "<" + stopAll + ">",
                "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"));
    }

    @Test
    void theUnsubscribeLinkCoversEverySearchInTheEmailAndNoOthers() {
        long second = alerts.create(ada, search(Set.of(RoleFamily.DATA)));
        long unused = alerts.create(ada, search(Set.of(RoleFamily.SECURITY)));
        queue(ada, posting("Backend Engineer", "MID", null, false, 1), NOW, adasSearch);
        queue(ada, posting("Data Engineer", "MID", null, false, 2), NOW, adasSearch, second);

        sender.sendDue();

        String link = linkAfter(inbox.sent.getFirst().text(), "Unsubscribe from these searches:");
        assertThat(link).contains(token(adasSearch), token(second)).doesNotContain(token(unused));
    }

    @Test
    void oneClickUnsubscribeFromTheHeaderStopsAllOfThatUsersSearchesAndNoOneElses() throws Exception {
        alerts.create(ada, search(Set.of(RoleFamily.DATA)));
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        sender.sendDue();
        String header = inbox.sent.getFirst().headers().get("List-Unsubscribe");
        URI url = URI.create(header.substring(1, header.length() - 1));

        mvc().perform(post(url).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk());
        mvc().perform(post(url).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk());

        assertThat(alerts.list(ada)).isEmpty();
        assertThat(alerts.list(grace)).extracting(SavedSearchView::id).containsExactly(gracesSearch);
    }

    @Test
    void theTrackLinkShowsAConfirmationPageAndTracksNothingUntilThePost() throws Exception {
        long posting = posting("Backend Engineer", "MID", null, false, 1);
        queue(ada, posting);
        sender.sendDue();
        URI link = URI.create(linkAfter(inbox.sent.getFirst().text(), "Track this job:"));

        String page = mvc().perform(get(link).with(oidcLogin().idToken(token -> token.subject("google-ada"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("Backend Engineer", "Track this job", "name=\"jobId\" value=\"" + posting + "\"");
        assertThat(jdbc.sql("SELECT count(*) FROM applications").query(Long.class).single()).isZero();
    }

    @Test
    void theEditLinkNeedsSignIn() throws Exception {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        sender.sendDue();
        URI link = URI.create(linkAfter(inbox.sent.getFirst().text(), "Edit your searches:"));

        mvc().perform(get(link)).andExpect(status().is3xxRedirection());
        mvc().perform(get(link).with(oidcLogin().idToken(token -> token.subject("google-ada")))).andExpect(status().isOk());
    }

    @Test
    void aRowWhoseSearchesWereAllDeletedIsSkipped() {
        long second = alerts.create(ada, search(Set.of(RoleFamily.DATA)));
        long orphan = posting("Backend Engineer", "MID", null, false, 1);
        long stillWanted = posting("Data Engineer", "MID", null, false, 2);
        queue(ada, orphan, NOW, adasSearch);
        queue(ada, stillWanted, NOW, adasSearch, second);
        alerts.delete(ada, adasSearch);

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).contains("Data Engineer").doesNotContain("Backend Engineer");
        assertThat(linkAfter(inbox.sent.getFirst().text(), "Unsubscribe from these searches:")).isEqualTo(
                "http://localhost:8080/unsubscribe?token=" + token(second));
        assertThat(jdbc.sql("SELECT status FROM notification_log WHERE job_posting_id = ?").param(orphan)
                .query(String.class).single()).isEqualTo("SKIPPED");
    }

    @Test
    void afterUnsubscribingFromEverySearchNothingMoreIsSent() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1), NOW.plus(Duration.ofHours(1)));
        alerts.unsubscribe(List.of(token(adasSearch)));

        clock.advance(Duration.ofHours(1));
        sender.sendDue();

        assertThat(inbox.sent).isEmpty();
        assertThat(statuses()).containsOnly("SKIPPED");
    }

    @Test
    void aSmallEmailHasNoMoreLink() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).doesNotContain("more on JobTracker");
        assertThat(inbox.sent.getFirst().html()).doesNotContain("more on JobTracker");
    }

    @Test
    void sentRowsAreNeverSentAgain() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));

        sender.sendDue();
        sender.sendDue();

        assertThat(inbox.sent).hasSize(1);
    }

    @Test
    void aClosedPostingIsLeftOutAndSkipped() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        long closed = posting("Closed Engineer", "MID", null, false, 2);
        queue(ada, closed);
        jdbc.sql("UPDATE job_postings SET active = FALSE WHERE id = ?").param(closed).update();

        sender.sendDue();

        assertThat(inbox.sent.getFirst().text()).contains("Backend Engineer").doesNotContain("Closed Engineer");
        assertThat(jdbc.sql("SELECT status FROM notification_log WHERE job_posting_id = ?").param(closed)
                .query(String.class).single()).isEqualTo("SKIPPED");
    }

    @Test
    void whenEveryPostingHasClosedNoEmailIsSent() {
        long closed = posting("Closed Engineer", "MID", null, false, 1);
        queue(ada, closed);
        jdbc.sql("UPDATE job_postings SET active = FALSE").update();

        sender.sendDue();

        assertThat(inbox.sent).isEmpty();
        assertThat(statuses()).containsOnly("SKIPPED");
    }

    @Test
    void aFailureIsRetriedTenMinutesLater() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.failNext(1);

        sender.sendDue();
        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).single())
                .isEqualTo("PENDING:1");
        assertThat(failedCount("retrying")).isEqualTo(1);
        assertThat(failedCount("gave_up")).isZero();
        assertThat(sentCount()).isZero();
        assertThat(jdbc.sql("SELECT send_after FROM notification_log").query(Timestamp.class).single().toInstant())
                .isEqualTo(NOW.plus(Duration.ofMinutes(10)));

        clock.advance(Duration.ofMinutes(9));
        sender.sendDue();
        assertThat(inbox.attempts).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.sent).hasSize(1);
        assertThat(statuses()).containsOnly("SENT");
        assertThat(sentCount()).isEqualTo(1);
        assertThat(failedCount("retrying")).isEqualTo(1);
    }

    @Test
    void theThirdFailureMarksTheRowsFailed() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(ada, posting("Platform Engineer", "MID", null, false, 2));
        inbox.failNext(10);

        for (int i = 0; i < 4; i++) {
            sender.sendDue();
            clock.advance(Duration.ofMinutes(10));
        }

        assertThat(inbox.attempts).isEqualTo(3);
        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).list())
                .containsOnly("FAILED:3");
        assertThat(failedCount("retrying")).isEqualTo(2);
        assertThat(failedCount("gave_up")).isEqualTo(1);
        assertThat(sentCount()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM notification_log WHERE sent_at IS NOT NULL").query(Long.class).single())
                .isZero();
    }

    @Test
    void oneUsersFailureDoesNotStopTheNext() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        inbox.failNext(1);

        sender.sendDue();

        assertThat(inbox.attempts).isEqualTo(2);
        assertThat(inbox.sent).extracting(EmailMessage::to).containsExactly("grace@example.com");
    }

    @Test
    void aRetryOfTheSameEmailReusesItsIdempotencyKey() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.failNext(1);

        sender.sendDue();
        clock.advance(Duration.ofMinutes(10));
        sender.sendDue();

        assertThat(inbox.keys).hasSize(2);
        assertThat(new HashSet<>(inbox.keys)).hasSize(1);
        assertThat(inbox.keys.getFirst()).startsWith("alerts/" + ada + "/");
    }

    @Test
    void aRetryOfAnIdenticalBatchIsDeliveredOnce() {
        inbox.dedupeByKeyLikeResend = true;
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.deliverThenTimeOutNext();

        sender.sendDue();
        clock.advance(Duration.ofMinutes(10));
        sender = new AlertSender(outbox, emails, inbox, PROPERTIES, clock, meters);
        sender.sendDue();

        assertThat(inbox.keys).hasSize(2);
        assertThat(new HashSet<>(inbox.keys)).hasSize(1);
        assertThat(inbox.sent).hasSize(1);
        assertThat(statuses()).containsOnly("SENT");
    }

    @Test
    void aPostingThatClosesBeforeTheRetryIsSkippedAndTheRestKeepTheirKey() {
        inbox.dedupeByKeyLikeResend = true;
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        long closing = posting("Platform Engineer", "MID", null, false, 2);
        queue(ada, closing);
        inbox.deliverThenTimeOutNext();

        sender.sendDue();
        jdbc.sql("UPDATE job_postings SET active = false WHERE id = ?").param(closing).update();
        clock.advance(Duration.ofMinutes(10));
        sender.sendDue();

        assertThat(new HashSet<>(inbox.keys)).hasSize(1);
        assertThat(inbox.sent).hasSize(1);
        assertThat(statuses()).containsExactlyInAnyOrder("SENT", "SKIPPED");
    }

    @Test
    void aRetryAfterMoreAlertsBecameDueNeverEmailsTheFirstOnesTwice() {
        inbox.dedupeByKeyLikeResend = true;
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.deliverThenTimeOutNext();

        sender.sendDue();
        clock.advance(Duration.ofMinutes(10));
        queue(ada, posting("Platform Engineer", "MID", null, false, 1), clock.instant());
        sender.sendDue();
        assertThat(statuses()).containsExactlyInAnyOrder("SENT", "PENDING");
        sender.sendDue();

        assertThat(inbox.sent.stream().filter(email -> email.text().contains("Backend Engineer"))).hasSize(1);
        assertThat(inbox.sent.stream().filter(email -> email.text().contains("Platform Engineer"))).hasSize(1);
        assertThat(statuses()).containsOnly("SENT");
    }

    @Test
    void theKeyStaysTheSameWhenTheEmailsContentChangesBetweenAttempts() {
        long posting = posting("Backend Engineer", "MID", null, false, 1);
        queue(ada, posting);
        inbox.failNext(1);

        sender.sendDue();
        jdbc.sql("UPDATE job_postings SET title = 'Backend Engineer II' WHERE id = ?").param(posting).update();
        jdbc.sql("UPDATE users SET name = 'Ada L.' WHERE id = ?").param(ada).update();
        clock.advance(Duration.ofMinutes(10));
        sender.sendDue();

        assertThat(inbox.sent.getFirst().subject()).contains("Backend Engineer II");
        assertThat(new HashSet<>(inbox.keys)).hasSize(1);
    }

    @Test
    void ifMarkingSentFailsTheNextRunResendsWithTheSameKey() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        AlertOutbox failsOnce = new AlertOutbox(jdbc) {
            private boolean failed;

            @Override
            public int markSent(long userId, List<Long> notificationIds, Instant now) {
                if (!failed) {
                    failed = true;
                    throw new IllegalStateException("database went away");
                }
                return super.markSent(userId, notificationIds, now);
            }
        };
        sender = new AlertSender(failsOnce, emails, inbox, PROPERTIES, clock, meters);

        sender.sendDue();
        assertThat(statuses()).containsOnly("PENDING");
        sender.sendDue();

        assertThat(inbox.sent).hasSize(2);
        assertThat(inbox.keys.get(0)).isEqualTo(inbox.keys.get(1));
        assertThat(statuses()).containsOnly("SENT");
    }

    @Test
    void aRateLimitStopsTheRunWithoutUsingAnAttempt() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        inbox.rateLimitNext(null);

        sender.sendDue();

        assertThat(inbox.attempts).isEqualTo(1);
        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).list())
                .containsOnly("PENDING:0");
        assertThat(failedCount("retrying") + failedCount("gave_up")).isZero();
        assertThat(pausedCount("REQUEST_RATE")).isEqualTo(1);

        sender.sendDue();
        assertThat(inbox.sent).hasSize(2);
    }

    @Test
    void repeatedRateLimitsNeverMarkRowsFailed() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));

        for (int i = 0; i < 5; i++) {
            inbox.rateLimitNext(null);
            sender.sendDue();
            clock.advance(Duration.ofMinutes(10));
        }

        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).single())
                .isEqualTo("PENDING:0");
    }

    @Test
    void retryAfterPausesTheSender() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.rateLimitNext(Duration.ofMinutes(2));

        sender.sendDue();
        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.attempts).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.sent).hasSize(1);
    }

    @Test
    void theDailyQuotaPausesSendingUntilMidnightUtc() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.rateLimitNext(EmailRateLimitedException.Limit.DAILY_QUOTA, null);

        sender.sendDue();
        clock.advance(Duration.ofHours(8).plusMinutes(59));
        sender.sendDue();
        assertThat(inbox.attempts).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.sent).hasSize(1);
        assertThat(jdbc.sql("SELECT attempts FROM notification_log").query(Integer.class).single()).isZero();
        assertThat(pausedCount("DAILY_QUOTA")).isEqualTo(1);
        assertThat(pausedCount("REQUEST_RATE")).isZero();
    }

    @Test
    void theMonthlyQuotaPausesSendingForAnHour() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.rateLimitNext(EmailRateLimitedException.Limit.MONTHLY_QUOTA, null);

        sender.sendDue();
        clock.advance(Duration.ofMinutes(59));
        sender.sendDue();
        assertThat(inbox.attempts).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        sender.sendDue();
        assertThat(inbox.sent).hasSize(1);
    }

    @Test
    void anEmailResendAlreadySentIsMarkedSentNotFailed() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        inbox.answerAlreadySentNext();

        sender.sendDue();
        sender.sendDue();

        assertThat(inbox.attempts).isEqualTo(1);
        assertThat(jdbc.sql("SELECT status || ':' || attempts FROM notification_log").query(String.class).single())
                .isEqualTo("SENT:0");
        assertThat(sentCount()).isEqualTo(1);
        assertThat(failedCount("retrying") + failedCount("gave_up")).isZero();
    }

    @Test
    void thePendingGaugeCountsDueRowsThatAreNotSentYet() {
        MeterRegistry appMeters = context.getBean(MeterRegistry.class);
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        queue(ada, posting("Data Engineer", "MID", null, false, 3), Instant.now().plus(Duration.ofDays(1)));

        assertThat(appMeters.get("alerts.pending").gauge().value()).isEqualTo(2);

        sender.sendDue();

        assertThat(appMeters.get("alerts.pending").gauge().value()).isZero();
    }

    @Test
    void theSenderBeanCountsIntoTheAppsRegistry() {
        context.getBean(AlertSender.class);
        MeterRegistry appMeters = context.getBean(MeterRegistry.class);

        assertThat(appMeters.find("alerts.sent").counter()).isNotNull();
        assertThat(appMeters.find("alerts.failed").tag("outcome", "retrying").counter()).isNotNull();
        assertThat(appMeters.find("alerts.failed").tag("outcome", "gave_up").counter()).isNotNull();
    }

    @Test
    void sendsArePacedSoABurstStaysUnderTheProvidersLimit() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        sender = new AlertSender(outbox, emails, inbox,
                new AlertSenderProperties(Duration.ofMinutes(10), 3, Duration.ofMillis(150)), clock, meters);

        sender.sendDue();

        assertThat(inbox.sent).hasSize(2);
        assertThat(Duration.ofNanos(inbox.sendTimes.get(1) - inbox.sendTimes.get(0)))
                .isGreaterThanOrEqualTo(Duration.ofMillis(150));
    }

    @Test
    void aUserDeletedMidRunIsSkippedQuietly() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        queue(grace, posting("Security Engineer", "MID", null, false, 2));
        AlertOutbox staleList = new AlertOutbox(jdbc) {
            @Override
            List<Long> usersWithDueAlerts(Instant now) {
                List<Long> users = super.usersWithDueAlerts(now);
                jdbc.sql("DELETE FROM users WHERE id = ?").param(ada).update();
                return users;
            }
        };

        assertThat(outbox.load(ada, NOW).alerts()).hasSize(1);
        new AlertSender(staleList, emails, inbox, PROPERTIES, clock, meters).sendDue();

        assertThat(outbox.load(ada, NOW).alerts()).isEmpty();
        assertThat(inbox.sent).extracting(EmailMessage::to).containsExactly("grace@example.com");
    }

    @Test
    void differentEmailsGetDifferentIdempotencyKeys() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        sender.sendDue();
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));
        sender.sendDue();

        assertThat(new HashSet<>(inbox.keys)).hasSize(2);
    }

    @Test
    void theEmailIsSentOutsideAnyTransaction() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));

        sender.sendDue();

        assertThat(inbox.sentInsideTransaction).isFalse();
    }

    @Test
    void testsNeverUseTheRealResendSender() {
        assertThat(context.getBean(EmailSender.class).getClass().getSimpleName()).isEqualTo("LoggingEmailSender");
    }

    @Test
    void theDatabaseRejectsUnknownStatuses() {
        queue(ada, posting("Backend Engineer", "MID", null, false, 1));

        assertThat(statuses()).containsOnly("PENDING");
        assertThatThrownBy(
                        () -> jdbc.sql("UPDATE notification_log SET status = 'BOUNCED'").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private long posting(String title, String level, String location, boolean remote, int minutesBeforeNow) {
        String externalId = String.valueOf(++nextExternalId);
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url, role_family,
                                                  seniority, classifier_version, first_seen_at)
                        VALUES (?, ?, ?, ?, ?, ?, 'SOFTWARE', ?, 1, ?)
                        RETURNING id""")
                .params(acme, externalId, title, location, remote, "https://example.com/jobs/" + externalId, level,
                        Timestamp.from(NOW.minus(Duration.ofMinutes(minutesBeforeNow))))
                .query(Long.class).single();
    }

    private void queue(long userId, long postingId) {
        queue(userId, postingId, NOW);
    }

    private void queue(long userId, long postingId, Instant sendAfter) {
        queue(userId, postingId, sendAfter, userId == ada ? adasSearch : gracesSearch);
    }

    private void queue(long userId, long postingId, Instant sendAfter, Long... searches) {
        jdbc.sql("INSERT INTO notification_log (user_id, job_posting_id, send_after, subscription_ids) VALUES (?, ?, ?, ?)")
                .params(userId, postingId, Timestamp.from(sendAfter), searches).update();
    }

    private String token(long searchId) {
        return jdbc.sql("SELECT unsubscribe_token FROM alert_subscriptions WHERE id = ?").param(searchId)
                .query(String.class).single();
    }

    private String userToken(long userId) {
        return jdbc.sql("SELECT unsubscribe_token FROM users WHERE id = ?").param(userId).query(String.class).single();
    }

    private MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).apply(springSecurity()).build();
    }

    private static String linkAfter(String text, String label) {
        int start = text.indexOf(label) + label.length();
        int end = text.indexOf('\n', start);
        return text.substring(start, end < 0 ? text.length() : end).strip();
    }

    private static SavedSearch search(Set<RoleFamily> roles) {
        return new SavedSearch(roles, Set.of(), true, List.of(), List.of(), false, AlertFrequency.INSTANT);
    }

    private double sentCount() {
        return meters.get("alerts.sent").counter().count();
    }

    private double pausedCount(String limit) {
        var counter = meters.find("alerts.paused").tag("limit", limit).counter();
        return counter == null ? 0 : counter.count();
    }

    private double failedCount(String outcome) {
        return meters.get("alerts.failed").tag("outcome", outcome).counter().count();
    }

    private List<String> statuses() {
        return jdbc.sql("SELECT status FROM notification_log").query(String.class).list();
    }

    private static class FakeEmailSender implements EmailSender {

        final List<EmailMessage> sent = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        final List<Long> sendTimes = new ArrayList<>();
        int attempts;
        int failuresLeft;
        boolean sentInsideTransaction;
        boolean rateLimited;
        EmailRateLimitedException.Limit limit;
        Duration retryAfter;
        boolean alreadySent;
        boolean deliverThenFail;
        boolean dedupeByKeyLikeResend;
        final Set<String> deliveredKeys = new HashSet<>();

        void deliverThenTimeOutNext() {
            deliverThenFail = true;
        }

        void rateLimitNext(Duration retryAfter) {
            rateLimitNext(EmailRateLimitedException.Limit.REQUEST_RATE, retryAfter);
        }

        void rateLimitNext(EmailRateLimitedException.Limit limit, Duration retryAfter) {
            this.rateLimited = true;
            this.limit = limit;
            this.retryAfter = retryAfter;
        }

        void answerAlreadySentNext() {
            alreadySent = true;
        }

        void failNext(int count) {
            failuresLeft = count;
        }

        @Override
        public void send(EmailMessage message) {
            attempts++;
            sendTimes.add(System.nanoTime());
            keys.add(message.idempotencyKey());
            sentInsideTransaction |= TransactionSynchronizationManager.isActualTransactionActive();
            if (alreadySent) {
                alreadySent = false;
                throw new EmailAlreadySentException("409 invalid_idempotent_request", null);
            }
            if (rateLimited) {
                rateLimited = false;
                throw new EmailRateLimitedException("429", limit, retryAfter, null);
            }
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new EmailSendException("Resend is down", null);
            }
            if (dedupeByKeyLikeResend && !deliveredKeys.add(message.idempotencyKey())) {
                return;
            }
            sent.add(message);
            if (deliverThenFail) {
                deliverThenFail = false;
                throw new EmailSendException("Timed out waiting for Resend's reply", null);
            }
        }
    }

    private static class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
