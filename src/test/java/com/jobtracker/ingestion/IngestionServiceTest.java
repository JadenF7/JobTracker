package com.jobtracker.ingestion;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.AlertMatcher;
import com.jobtracker.alerts.AlertService;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.Source;
import com.jobtracker.labels.RoleFamily;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class IngestionServiceTest {

    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JobPostingWriter writer;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private AlertMatcher matcher;
    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;

    private final FakeJobSource board = new FakeJobSource();
    private final List<Object> events = new ArrayList<>();
    private IngestionService service;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        service = new IngestionService(List.of(board), companies, writer,
                new IngestionProperties(Duration.ZERO, Duration.ofHours(24)), events::add);
    }

    @Test
    void aFinishedSyncAnnouncesItself() {
        company("Acme", "acme");
        board.lists("acme", job("1"));

        service.syncAll();

        assertThat(events).containsExactly(new SyncFinished(1, 0));
    }

    @Test
    void theFirstSuccessfulSyncIsRememberedAndNeverMoves() {
        Company acme = company("Acme", "acme");
        board.fails("acme", () -> new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE));
        service.syncAll();
        assertThat(reload(acme).getFirstSyncedAt()).isNull();

        board.lists("acme", job("1"));
        service.syncAll();
        Instant first = reload(acme).getFirstSyncedAt();
        assertThat(first).isNotNull().isEqualTo(reload(acme).getLastSuccessAt());

        service.syncAll();
        assertThat(reload(acme).getFirstSyncedAt()).isEqualTo(first);
        assertThat(reload(acme).getLastSuccessAt()).isAfter(first);
    }

    @Test
    void aNewlyAddedCompanysExistingJobsDoNotTriggerAlerts() {
        jdbc.sql("TRUNCATE users CASCADE").update();
        Instant hourAgo = Instant.now().minusSeconds(3600);
        jdbc.sql("UPDATE alert_watermark SET processed_up_to = ?").param(Timestamp.from(hourAgo)).update();
        long userId = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        long search = alerts.create(userId, new SavedSearch(EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER)), Set.of(),
                true, List.of(), List.of(), false, AlertFrequency.INSTANT));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?").params(Timestamp.from(hourAgo), search).update();

        company("Newco", "newco");
        board.lists("newco", softwareJob("1"), softwareJob("2"), softwareJob("3"));
        service.syncAll();
        assertThat(matcher.match().queued()).isZero();

        board.lists("newco", softwareJob("1"), softwareJob("2"), softwareJob("3"), softwareJob("4"));
        service.syncAll();
        assertThat(jdbc.sql("SELECT role_family FROM job_postings WHERE external_id = '4'").query(String.class).single())
                .isEqualTo("SOFTWARE");
        assertThat(matcher.match().queued()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT p.external_id FROM notification_log n JOIN job_postings p ON p.id = n.job_posting_id")
                .query(String.class).list()).containsExactly("4");
    }

    @Test
    void failedFetchClosesNothing() {
        Company acme = company("Acme", "acme");
        board.lists("acme", job("1"), job("2"));
        service.syncAll();

        board.fails("acme", () -> new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE));
        service.syncAll();

        assertThat(activeIds(acme)).containsExactlyInAnyOrder("1", "2");
    }

    @Test
    void oneCompanyFailingDoesNotStopTheOthers() {
        company("Acme", "acme"); // synced first, since companies sync in name order
        Company globex = company("Globex", "globex");
        board.fails("acme", () -> new IllegalStateException("not even an HTTP error"));
        board.lists("globex", job("1"));

        service.syncAll();

        assertThat(activeIds(globex)).containsExactly("1");
    }

    @Test
    void aHeldBackEmptyBoardIsReportedAsSkippedNotSynced() {
        Company acme = company("Acme", "acme");
        company("Beta", "beta");
        board.lists("acme", job("1"));
        board.fails("beta", () -> new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE));
        service.syncAll();
        Instant lastGood = reload(acme).getLastSuccessAt();
        events.clear();

        board.lists("acme");
        service.syncAll();

        assertThat(events).containsExactly(new SyncFinished(0, 1, 1));
        assertThat(reload(acme).getLastSuccessAt()).isEqualTo(lastGood);
    }

    @Test
    void oneEmptyFetchClosesNothingButASecondInARowClosesAll() {
        Company acme = company("Acme", "acme");
        board.lists("acme", job("1"), job("2"));
        service.syncAll();

        board.lists("acme");
        service.syncAll();
        assertThat(activeIds(acme)).containsExactlyInAnyOrder("1", "2");
        assertThat(reload(acme).getLastJobCount()).isZero();

        service.syncAll();
        assertThat(activeIds(acme)).isEmpty();
    }

    @Test
    void aBoardWhoseJobsAllBecameUnlistedClosesThemOnTheFirstRun() {
        Company acme = company("Acme", "acme");
        board.lists("acme", job("1"), job("2"));
        service.syncAll();

        board.listsOnlyUnlisted("acme", 2);
        service.syncAll();

        assertThat(activeIds(acme)).isEmpty();
    }

    @Test
    void boardMissingForOverADayDeactivatesTheCompany() {
        Company acme = company("Acme", "acme");
        jdbc.sql("UPDATE companies SET created_at = now() - interval '25 hours' WHERE id = ?")
                .param(acme.getId()).update();
        board.fails("acme", IngestionServiceTest::notFound);

        service.syncAll();

        assertThat(reload(acme).isActive()).isFalse();
    }

    @Test
    void deactivatingACompanyClosesItsPostings() {
        Company acme = company("Acme", "acme");
        Company globex = company("Globex", "globex");
        board.lists("acme", job("1"), job("2"));
        board.lists("globex", job("1"));
        service.syncAll();

        jdbc.sql("UPDATE companies SET last_success_at = now() - interval '25 hours' WHERE id = ?")
                .param(acme.getId()).update();
        board.fails("acme", IngestionServiceTest::notFound);
        service.syncAll();

        assertThat(reload(acme).isActive()).isFalse();
        assertThat(activeIds(acme)).isEmpty();
        assertThat(activeIds(globex)).containsExactly("1");
    }

    @Test
    void boardMissingSoonAfterASuccessfulSyncKeepsTheCompany() {
        Company acme = company("Acme", "acme");
        jdbc.sql("""
                        UPDATE companies
                        SET created_at = now() - interval '30 days', last_success_at = now() - interval '1 hour'
                        WHERE id = ?""")
                .param(acme.getId()).update();
        board.fails("acme", IngestionServiceTest::notFound);

        service.syncAll();

        assertThat(reload(acme).isActive()).isTrue();
    }

    @Test
    void schedulerIsOffInTests() {
        assertThat(context.getBeanNamesForType(IngestionScheduler.class)).isEmpty();
    }

    private Company company(String name, String slug) {
        return companies.save(new Company(name, Source.GREENHOUSE, slug));
    }

    private Company reload(Company company) {
        return companies.findById(company.getId()).orElseThrow();
    }

    private List<String> activeIds(Company company) {
        return jdbc.sql("SELECT external_id FROM job_postings WHERE company_id = ? AND active")
                .param(company.getId())
                .query(String.class)
                .list();
    }

    private static FetchedJob job(String id) {
        return new FetchedJob(id, "Engineer " + id, "New York, NY", false, "https://example.com/jobs/" + id, null);
    }

    private static FetchedJob softwareJob(String id) {
        return new FetchedJob(id, "Software Engineer " + id, "New York, NY", false, "https://example.com/jobs/" + id, null);
    }

    private static HttpClientErrorException notFound() {
        return HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", new HttpHeaders(), new byte[0], null);
    }

    private static class FakeJobSource implements JobSource {

        private final Map<String, Supplier<List<FetchedJob>>> answers = new HashMap<>();
        private final Map<String, Integer> unlisted = new HashMap<>();

        void listsOnlyUnlisted(String slug, int count) {
            answers.put(slug, List::of);
            unlisted.put(slug, count);
        }

        void lists(String slug, FetchedJob... jobs) {
            answers.put(slug, () -> List.of(jobs));
        }

        void fails(String slug, Supplier<RuntimeException> error) {
            answers.put(slug, () -> {
                throw error.get();
            });
        }

        @Override
        public Source source() {
            return Source.GREENHOUSE;
        }

        @Override
        public List<FetchedJob> fetchJobs(Company company) {
            return answers.get(company.getBoardSlug()).get();
        }

        @Override
        public FetchedBoard fetchBoard(Company company) {
            List<FetchedJob> jobs = fetchJobs(company);
            return new FetchedBoard(jobs, jobs.size() + unlisted.getOrDefault(company.getBoardSlug(), 0));
        }

        @Override
        public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
            return Optional.empty();
        }
    }
}
