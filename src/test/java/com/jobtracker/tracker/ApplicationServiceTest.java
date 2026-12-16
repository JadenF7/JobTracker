package com.jobtracker.tracker;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class ApplicationServiceTest {

    @Autowired
    private ApplicationService service;
    @Autowired
    private ApplicationEventRepository events;
    @Autowired
    private UserService users;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private PlatformTransactionManager transactions;

    private long ada;
    private long bob;
    private long posting;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        bob = users.recordSignIn("google-bob", "bob@example.com", "Bob").getId();
        long acme = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') RETURNING id")
                .query(Long.class).single();
        posting = jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, '1', 'Backend Engineer', 'https://example.com/jobs/1', 'SOFTWARE', 'ENTRY', 1)
                        RETURNING id""")
                .params(acme).query(Long.class).single();
    }

    @Test
    void trackingCopiesThePostingAndStartsTheHistory() {
        long id = service.track(ada, posting);

        ApplicationView application = service.get(ada, id);
        assertThat(application.jobPostingId()).isEqualTo(posting);
        assertThat(application.company()).isEqualTo("Acme");
        assertThat(application.title()).isEqualTo("Backend Engineer");
        assertThat(application.url()).isEqualTo("https://example.com/jobs/1");
        assertThat(application.status()).isEqualTo(ApplicationStatus.SAVED);
        assertThat(application.appliedAt()).isNull();
        assertThat(history(id)).containsExactly("null -> SAVED");
    }

    @Test
    void trackingTheSamePostingTwiceKeepsOneApplication() {
        long first = service.track(ada, posting);
        long second = service.track(ada, posting);

        assertThat(second).isEqualTo(first);
        assertThat(count("applications")).isEqualTo(1);
        assertThat(history(first)).hasSize(1);
    }

    @Test
    void twoUsersTrackingOnePostingGetSeparateApplications() {
        assertThat(service.track(ada, posting)).isNotEqualTo(service.track(bob, posting));
        assertThat(count("applications")).isEqualTo(2);
    }

    @Test
    void trackingAPostingThatDoesNotExistIsNotFound() {
        assertThatThrownBy(() -> service.track(ada, 999_999)).isInstanceOf(PostingNotFoundException.class);
        assertThat(count("applications")).isZero();
    }

    @Test
    void theSnapshotKeepsTheTitleTheUserTracked() {
        long id = service.track(ada, posting);
        jdbc.sql("UPDATE job_postings SET title = 'Renamed Role' WHERE id = ?").params(posting).update();

        assertThat(service.get(ada, id).title()).isEqualTo("Backend Engineer");
    }

    @Test
    void aStatusChangeWritesExactlyOneEvent() {
        long id = service.track(ada, posting);

        service.changeStatus(ada, id, ApplicationStatus.APPLIED);

        assertThat(service.get(ada, id).status()).isEqualTo(ApplicationStatus.APPLIED);
        assertThat(history(id)).containsExactly("null -> SAVED", "SAVED -> APPLIED");
    }

    @Test
    void anyStatusCanMoveToAnyOther() {
        long id = service.track(ada, posting);

        service.changeStatus(ada, id, ApplicationStatus.REJECTED);
        service.changeStatus(ada, id, ApplicationStatus.INTERVIEWING);

        assertThat(history(id)).containsExactly("null -> SAVED", "SAVED -> REJECTED", "REJECTED -> INTERVIEWING");
    }

    @Test
    void settingTheSameStatusAgainIsRejectedAndRecordsNothing() {
        long id = service.track(ada, posting);

        assertThatThrownBy(() -> service.changeStatus(ada, id, ApplicationStatus.SAVED))
                .isInstanceOf(InvalidApplicationChangeException.class);
        assertThat(history(id)).hasSize(1);
    }

    @Test
    void appliedDateIsSetOnTheFirstMoveToAppliedAndKept() {
        long id = service.track(ada, posting);

        service.changeStatus(ada, id, ApplicationStatus.APPLIED);
        var firstApplied = service.get(ada, id).appliedAt();
        service.changeStatus(ada, id, ApplicationStatus.INTERVIEWING);
        service.changeStatus(ada, id, ApplicationStatus.APPLIED);

        assertThat(firstApplied).isNotNull();
        assertThat(service.get(ada, id).appliedAt()).isEqualTo(firstApplied);
    }

    @Test
    void anotherUsersApplicationIsNotFoundForEveryAction() {
        long id = service.track(ada, posting);

        assertThatThrownBy(() -> service.get(bob, id)).isInstanceOf(ApplicationNotFoundException.class);
        assertThatThrownBy(() -> service.changeStatus(bob, id, ApplicationStatus.OFFER))
                .isInstanceOf(ApplicationNotFoundException.class);
        assertThatThrownBy(() -> service.updateNotes(bob, id, "mine now"))
                .isInstanceOf(ApplicationNotFoundException.class);

        ApplicationView untouched = service.get(ada, id);
        assertThat(untouched.status()).isEqualTo(ApplicationStatus.SAVED);
        assertThat(untouched.notes()).isNull();
        assertThat(history(id)).hasSize(1);
    }

    @Test
    void notesAreSavedTrimmedAndClearedWhenBlank() {
        long id = service.track(ada, posting);

        service.updateNotes(ada, id, "  Referred by Sam  ");
        assertThat(service.get(ada, id).notes()).isEqualTo("Referred by Sam");

        service.updateNotes(ada, id, "   ");
        assertThat(service.get(ada, id).notes()).isNull();
    }

    @Test
    void savingNotesDuringAStatusChangeKeepsTheNewStatus() throws Exception {
        long id = service.track(ada, posting);
        CountDownLatch statusChanged = new CountDownLatch(1);
        CountDownLatch commitStatus = new CountDownLatch(1);

        CompletableFuture<Void> statusChange = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions)
                .executeWithoutResult(status -> {
                    service.changeStatus(ada, id, ApplicationStatus.APPLIED);
                    statusChanged.countDown();
                    await(commitStatus);
                }));
        CompletableFuture<Void> notes;
        try {
            await(statusChanged);
            notes = CompletableFuture.runAsync(() -> service.updateNotes(ada, id, "Applied online"));
            awaitASessionBlockedOnALock();
        } finally {
            commitStatus.countDown();
        }
        statusChange.get(10, TimeUnit.SECONDS);
        notes.get(10, TimeUnit.SECONDS);

        ApplicationView application = service.get(ada, id);
        assertThat(application.status()).isEqualTo(ApplicationStatus.APPLIED);
        assertThat(application.appliedAt()).isNotNull();
        assertThat(application.notes()).isEqualTo("Applied online");
        assertThat(history(id)).containsExactly("null -> SAVED", "SAVED -> APPLIED");
    }

    private void awaitASessionBlockedOnALock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            long blocked = jdbc.sql("""
                            SELECT count(*) FROM pg_stat_activity
                            WHERE datname = current_database() AND wait_event_type = 'Lock'""")
                    .query(Long.class).single();
            if (blocked > 0) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The notes update never waited for the status change's lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void notesOverTheLimitAreRejected() {
        long id = service.track(ada, posting);

        assertThatThrownBy(() -> service.updateNotes(ada, id, "x".repeat(ApplicationService.MAX_NOTES_LENGTH + 1)))
                .isInstanceOf(InvalidApplicationChangeException.class);
    }

    @Test
    void historyCannotBeRewritten() {
        long id = service.track(ada, posting);

        assertThatThrownBy(() -> jdbc.sql("UPDATE application_events SET to_status = 'OFFER' WHERE application_id = ?")
                .params(id).update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void deletingAUserDeletesTheirApplicationsAndHistory() {
        service.track(ada, posting);

        jdbc.sql("DELETE FROM users WHERE id = ?").params(ada).update();

        assertThat(count("applications")).isZero();
        assertThat(count("application_events")).isZero();
    }

    @Test
    void savingFromALinkCreatesAnUnlinkedApplicationAndStartsTheHistory() {
        long id = service.createFromLink(ada, " https://careers.acme.com/jobs/42 ", " Acme ", " Platform Engineer ");

        ApplicationView application = service.get(ada, id);
        assertThat(application.jobPostingId()).isNull();
        assertThat(application.url()).isEqualTo("https://careers.acme.com/jobs/42");
        assertThat(application.company()).isEqualTo("Acme");
        assertThat(application.title()).isEqualTo("Platform Engineer");
        assertThat(history(id)).containsExactly("null -> SAVED");
    }

    @Test
    void savingTheSameLinkTwiceKeepsOneApplication() {
        long first = service.createFromLink(ada, "https://careers.acme.com/jobs/42", "Acme", "Platform Engineer");
        long second = service.createFromLink(ada, "https://careers.acme.com/jobs/42", "Acme", "Edited title");

        assertThat(second).isEqualTo(first);
        assertThat(count("applications")).isEqualTo(1);
        assertThat(history(first)).hasSize(1);
        assertThat(service.createFromLink(bob, "https://careers.acme.com/jobs/42", "Acme", "Platform Engineer"))
                .isNotEqualTo(first);
    }

    @Test
    void aLinkedApplicationAndAnUnlinkedOneForTheSameLinkCanCoexist() {
        long tracked = service.track(ada, posting);

        long pasted = service.createFromLink(ada, "https://example.com/jobs/1", "Acme", "Backend Engineer");

        assertThat(pasted).isNotEqualTo(tracked);
    }

    @Test
    void savingFromALinkNeedsAWebLinkACompanyAndATitle() {
        assertThatThrownBy(() -> service.createFromLink(ada, "javascript:alert(1)", "Acme", "Engineer"))
                .isInstanceOf(InvalidApplicationChangeException.class);
        assertThatThrownBy(() -> service.createFromLink(ada, "https://acme.com/1", " ", "Engineer"))
                .isInstanceOf(InvalidApplicationChangeException.class);
        assertThatThrownBy(() -> service.createFromLink(ada, "https://acme.com/1", "Acme", null))
                .isInstanceOf(InvalidApplicationChangeException.class);
        assertThatThrownBy(() -> service.createFromLink(ada, "https://acme.com/1", "Acme",
                "x".repeat(ApplicationService.MAX_TEXT_LENGTH + 1)))
                .isInstanceOf(InvalidApplicationChangeException.class);
        assertThat(count("applications")).isZero();
    }

    @Test
    void trackingCapsAVeryLongPostingTitle() {
        jdbc.sql("UPDATE job_postings SET title = ? WHERE id = ?").params("x".repeat(400), posting).update();

        assertThat(service.get(ada, service.track(ada, posting)).title()).hasSize(ApplicationService.MAX_TEXT_LENGTH);
    }

    private List<String> history(long applicationId) {
        return events.findByApplicationIdOrderByIdAsc(applicationId).stream()
                .map(event -> event.getFromStatus() + " -> " + event.getToStatus())
                .toList();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
