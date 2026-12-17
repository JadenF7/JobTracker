package com.jobtracker.labels.report;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.AlertMatcher;
import com.jobtracker.alerts.AlertService;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.locations.WorkplaceType;
import com.jobtracker.jobs.JobCursor;
import com.jobtracker.jobs.JobFilter;
import com.jobtracker.jobs.JobPage;
import com.jobtracker.jobs.JobSearch;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.jobtracker.labels.RoleFamily.AI_ML;
import static com.jobtracker.labels.RoleFamily.DATA;
import static com.jobtracker.labels.RoleFamily.SECURITY;
import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.ENTRY;
import static com.jobtracker.labels.Seniority.INTERN;
import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class SearchMatchingParityTest {

    private static final Instant WATERMARK = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private AlertMatcher matcher;
    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private JobSearch browse;

    private final Map<Long, String> searchByUser = new HashMap<>();
    private long company;
    private int nextPosting;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        searchByUser.clear();
        jdbc.sql("DELETE FROM alert_watermark").update();
        jdbc.sql("INSERT INTO alert_watermark (processed_up_to) VALUES (?)").param(Timestamp.from(WATERMARK)).update();
        company = jdbc.sql("""
                        INSERT INTO companies (name, source, board_slug, first_synced_at)
                        VALUES ('Acme', 'GREENHOUSE', 'acme', ?) RETURNING id""")
                .param(Timestamp.from(WATERMARK.minusSeconds(86_400))).query(Long.class).single();
    }

    @Test
    void browsingAlertsAndEvaluationAgreeOnPlaces() throws Exception {
        long austin = posting("Backend Engineer", "SOFTWARE", "ENTRY", "Austin, TX", false);
        place(austin, "US", "TX");
        long twoCities = posting("Platform Engineer", "SOFTWARE", "MID", "Denver, CO; Toronto, ON", false);
        place(twoCities, "US", "CO");
        place(twoCities, "CA", "ON");
        long nationwide = posting("Data Engineer", "DATA", "ENTRY", "Remote - US", true);
        place(nationwide, "US", null);
        scope(nationwide, "NATIONWIDE", "US");
        long mixed = posting("Software Engineer", "SOFTWARE", "SENIOR", "San Francisco, CA, US; Remote, US", true);
        place(mixed, "US", "CA");
        scope(mixed, "NATIONWIDE", "US");
        long canadaOnly = posting("ML Engineer", "AI_ML", "MID", "Remote - Canada", true);
        place(canadaOnly, "CA", null);
        scope(canadaOnly, "NATIONWIDE", "CA");
        long worldwide = posting("Security Engineer", "SECURITY", "MID", "Remote - Worldwide", true);
        scope(worldwide, "WORLDWIDE");
        long unknownRemote = posting("Frontend Engineer", "SOFTWARE", "ENTRY", "Remote", true);
        scope(unknownRemote, "UNKNOWN");
        long sfOfficeRemoteCanada = posting("Platform Engineer", "SOFTWARE", "MID",
                "San Francisco, CA; Remote, Canada", true);
        place(sfOfficeRemoteCanada, "US", "CA");
        place(sfOfficeRemoteCanada, "CA", null);
        scope(sfOfficeRemoteCanada, "NATIONWIDE", "CA");
        long worldwideWithUsMetadata = posting("Security Engineer", "SECURITY", "SENIOR", "Remote - Worldwide", true);
        place(worldwideWithUsMetadata, "US", null);
        scope(worldwideWithUsMetadata, "WORLDWIDE");
        long london = posting("Infrastructure Engineer", "INFRASTRUCTURE", "STAFF_PLUS", "London", false);
        place(london, "GB", null);
        posting("Account Executive", "OTHER", "ENTRY", "Austin, TX", false);

        Set<RoleFamily> tech = Set.of(SOFTWARE, AI_ML, DATA, SECURITY, RoleFamily.INFRASTRUCTURE,
                RoleFamily.ENGINEERING_MANAGEMENT);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of(), List.of("TX"), true);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of(), List.of("TX"), false);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of("US"), List.of(), true);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of("US"), List.of("CO"), false);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of("CA"), List.of(), true);
        subscribe(tech, Set.of(), true, List.of(), List.of(), false, List.of("GB", "CA"), List.of("CA"), false);
        subscribe(Set.of(SOFTWARE), Set.of(ENTRY), true, List.of("engineer"), List.of(), true, List.of(),
                List.of("TX", "CA"), true);
        subscribe(tech, Set.of(), true, List.of(), List.of("austin"), false, List.of("US"), List.of(), false);

        Map<String, Set<Long>> alerts = alertMatches();

        assertThat(alerts).hasSize(7).doesNotContainKey("Saved search 7");
        assertThat(alerts.get("Saved search 1")).containsExactlyInAnyOrder(austin, nationwide, mixed, worldwide,
                worldwideWithUsMetadata);
        assertThat(alerts.get("Saved search 2")).containsExactly(austin);
        assertThat(alerts.get("Saved search 4")).containsExactly(twoCities);
        assertThat(alerts.get("Saved search 5")).containsExactlyInAnyOrder(twoCities, canadaOnly, worldwide,
                sfOfficeRemoteCanada, worldwideWithUsMetadata);
        assertThat(alerts.get("Saved search 6")).containsExactlyInAnyOrder(twoCities, mixed, sfOfficeRemoteCanada,
                london);
        assertThat(evaluationMatches()).isEqualTo(alerts);
        assertThat(browseMatches()).isEqualTo(alerts);
    }

    @Test
    void companyAndWorkplaceFiltersAgreeEverywhere() throws Exception {
        long acme = company;
        long globex = jdbc.sql("""
                        INSERT INTO companies (name, source, board_slug, first_synced_at)
                        VALUES ('Globex', 'LEVER', 'globex', ?) RETURNING id""")
                .param(Timestamp.from(WATERMARK.minusSeconds(86_400))).query(Long.class).single();
        long acmeRemote = posting("Backend Engineer", "SOFTWARE", "ENTRY", "Remote - US", true);
        workplace(acmeRemote, "REMOTE");
        long acmeHybrid = posting("Data Engineer", "DATA", "MID", "Austin, TX", false);
        workplace(acmeHybrid, "HYBRID");
        long acmeUnknown = posting("Platform Engineer", "SOFTWARE", "SENIOR", "Somewhere", false);
        company = globex;
        long globexOnSite = posting("Backend Engineer", "SOFTWARE", "ENTRY", "Denver, CO", false);
        workplace(globexOnSite, "ON_SITE");
        long globexRemote = posting("ML Engineer", "AI_ML", "MID", "Remote", true);
        workplace(globexRemote, "REMOTE");

        Set<RoleFamily> tech = Set.of(SOFTWARE, AI_ML, DATA);
        subscribeTo(tech, List.of(acme), List.of());
        subscribeTo(tech, List.of(), List.of(WorkplaceType.REMOTE));
        subscribeTo(tech, List.of(acme, globex), List.of(WorkplaceType.HYBRID, WorkplaceType.ON_SITE));
        subscribeTo(Set.of(SOFTWARE), List.of(globex), List.of(WorkplaceType.REMOTE));

        Map<String, Set<Long>> alerts = alertMatches();

        assertThat(alerts.get("Saved search 1")).containsExactlyInAnyOrder(acmeRemote, acmeHybrid, acmeUnknown);
        assertThat(alerts.get("Saved search 2")).containsExactlyInAnyOrder(acmeRemote, globexRemote);
        assertThat(alerts.get("Saved search 3")).containsExactlyInAnyOrder(acmeHybrid, globexOnSite);
        assertThat(alerts).doesNotContainKey("Saved search 4");
        assertThat(evaluationMatches()).isEqualTo(alerts);
        assertThat(browseMatches()).isEqualTo(alerts);
    }

    @Test
    void placeFiltersAgreeAcrossManyBrowsePages() throws Exception {
        Set<Long> texas = new TreeSet<>();
        for (int i = 0; i < 130; i++) {
            long id = posting("Engineer " + i, "SOFTWARE", "ENTRY", i % 2 == 0 ? "Austin, TX" : "Denver, CO", false);
            place(id, "US", i % 2 == 0 ? "TX" : "CO");
            if (i % 2 == 0) {
                texas.add(id);
            }
        }
        subscribe(Set.of(SOFTWARE), Set.of(), true, List.of(), List.of(), false, List.of(), List.of("TX"), false);

        Map<String, Set<Long>> alerts = alertMatches();

        assertThat(alerts.get("Saved search 1")).isEqualTo(texas);
        assertThat(browseMatches()).isEqualTo(alerts);
        assertThat(evaluationMatches()).isEqualTo(alerts);
    }

    @Test
    void javaMatchingAgreesWithAlertMatcher() throws Exception {
        posting("Backend Engineer", "SOFTWARE", "ENTRY", "New York, NY", false);
        posting("Senior PLATFORM Engineer", "SOFTWARE", "SENIOR", "Seattle, WA; Remote", true);
        posting("Software Engineer", "SOFTWARE", "NOT_STATED", null, true);
        posting("Machine Learning Engineer", "AI_ML", "MID", "Zürich, Switzerland", false);
        posting("Security Engineer Intern", "SECURITY", "INTERN", "Remote", true);
        posting("Account Executive", "OTHER", "ENTRY", "Remote", true);
        posting("Data Engineer", "DATA", "STAFF_PLUS", "London", false);
        posting("Frontend Engineer", "SOFTWARE", "MID", "", true);

        subscribe(Set.of(SOFTWARE), Set.of(ENTRY), false, List.of(), List.of(), false);
        subscribe(Set.of(SOFTWARE), Set.of(ENTRY), true, List.of(), List.of(), false);
        subscribe(Set.of(SOFTWARE, AI_ML, DATA), Set.of(), false, List.of(), List.of(), false);
        subscribe(Set.of(SOFTWARE, AI_ML, DATA), Set.of(), true, List.of(), List.of(), false);
        subscribe(Set.of(SOFTWARE), Set.of(), true, List.of("backend", "platform"), List.of(), false);
        subscribe(Set.of(SOFTWARE, AI_ML, DATA), Set.of(), true, List.of(), List.of("new york", "ZÜRICH"), false);
        subscribe(Set.of(SOFTWARE, SECURITY), Set.of(INTERN, ENTRY), true, List.of(), List.of(), true);
        subscribe(Set.of(SOFTWARE, SECURITY, AI_ML, DATA, RoleFamily.INFRASTRUCTURE,
                RoleFamily.ENGINEERING_MANAGEMENT), Set.of(), true, List.of("engineer"), List.of("remote"), true);

        Map<String, Set<Long>> sql = alertMatches();

        assertThat(sql).hasSize(8);
        assertThat(evaluationMatches()).isEqualTo(sql);
        assertThat(browseMatches()).isEqualTo(sql);
    }

    private Map<String, Set<Long>> alertMatches() {
        matcher.match();
        Map<String, Set<Long>> sql = new HashMap<>();
        jdbc.sql("SELECT user_id, job_posting_id FROM notification_log")
                .query((rs, n) -> Map.entry(rs.getLong("user_id"), rs.getLong("job_posting_id")))
                .list()
                .forEach(row -> sql.computeIfAbsent(searchByUser.get(row.getKey()), k -> new TreeSet<>())
                        .add(row.getValue()));
        return sql;
    }

    private Map<String, Set<Long>> evaluationMatches() throws Exception {
        Map<String, Set<Long>> java = new HashMap<>();
        try (Connection connection = dataSource.getConnection()) {
            PostingSource.makeReadOnly(connection);
            List<PostingRow> postings = PostingSource.activePostings(connection);
            for (NamedSearch search : PostingSource.savedSearches(connection)) {
                for (PostingRow posting : postings) {
                    if (search.matches(posting, posting.stored())) {
                        java.computeIfAbsent(search.name(), k -> new TreeSet<>()).add(posting.id());
                    }
                }
            }
            connection.rollback();
        }
        return java;
    }

    private Map<String, Set<Long>> browseMatches() throws Exception {
        Map<String, Set<Long>> shown = new HashMap<>();
        try (Connection connection = dataSource.getConnection()) {
            PostingSource.makeReadOnly(connection);
            List<NamedSearch> searches = PostingSource.savedSearches(connection);
            connection.rollback();
            for (NamedSearch search : searches) {
                JobCursor after = null;
                do {
                    JobPage page = browse.search(new JobFilter(search.search().criteria(), null), after);
                    page.jobs().forEach(job -> shown.computeIfAbsent(search.name(), k -> new TreeSet<>())
                            .add(job.id()));
                    after = page.next();
                } while (after != null);
            }
        }
        return shown;
    }

    private long posting(String title, String family, String seniority, String location, boolean remote) {
        int n = ++nextPosting;
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url, role_family,
                                                  seniority, classifier_version, first_seen_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?) RETURNING id""")
                .params(company, String.valueOf(n), title, location, remote, "https://example.com/" + n, family,
                        seniority, Timestamp.from(WATERMARK.plusSeconds(n)))
                .query(Long.class).single();
    }

    private void place(long posting, String country, String region) {
        jdbc.sql("""
                        INSERT INTO job_posting_locations (job_posting_id, position, country_code, region_code, source)
                        VALUES (?, (SELECT count(*) FROM job_posting_locations WHERE job_posting_id = ?), ?, ?, 'TEXT')""")
                .params(posting, posting, country, region).update();
    }

    private void workplace(long posting, String workplaceType) {
        jdbc.sql("UPDATE job_postings SET workplace_type = ? WHERE id = ?").params(workplaceType, posting).update();
    }

    private void subscribeTo(Set<RoleFamily> roles, List<Long> companies, List<WorkplaceType> workplaces) {
        int n = searchByUser.size() + 1;
        long user = users.recordSignIn("google-" + n, "user" + n + "@example.com", "User " + n).getId();
        long id = alerts.create(user, new SavedSearch(roles, Set.of(), true, List.of(), List.of(), false,
                AlertFrequency.INSTANT).withCompaniesAndWorkplaces(companies, workplaces));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?")
                .params(Timestamp.from(WATERMARK.minusSeconds(3_600)), id).update();
        searchByUser.put(user, "Saved search " + id);
    }

    private void scope(long posting, String remoteScope, String... remoteCountries) {
        jdbc.sql("UPDATE job_postings SET workplace_type = 'REMOTE', remote_scope = ?, remote_countries = ? WHERE id = ?")
                .params(remoteScope, remoteCountries, posting).update();
    }

    private void subscribe(Set<RoleFamily> roles, Set<Seniority> levels, boolean unstated, List<String> keywords,
                           List<String> locations, boolean remoteOnly) {
        subscribe(roles, levels, unstated, keywords, locations, remoteOnly, List.of(), List.of(), true);
    }

    private void subscribe(Set<RoleFamily> roles, Set<Seniority> levels, boolean unstated, List<String> keywords,
                           List<String> locations, boolean remoteOnly, List<String> countries, List<String> states,
                           boolean nationwide) {
        int n = searchByUser.size() + 1;
        long user = users.recordSignIn("google-" + n, "user" + n + "@example.com", "User " + n).getId();
        long id = alerts.create(user, new SavedSearch(roles, levels, unstated, keywords, locations, remoteOnly,
                AlertFrequency.INSTANT).withPlaces(countries, states, nationwide));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?")
                .params(Timestamp.from(WATERMARK.minusSeconds(3_600)), id).update();
        searchByUser.put(user, "Saved search " + id);
    }
}
