package com.jobtracker.labels.report;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.AlertMatcher;
import com.jobtracker.alerts.AlertService;
import com.jobtracker.alerts.SavedSearch;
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

        matcher.match();

        Map<String, Set<Long>> sql = new HashMap<>();
        jdbc.sql("SELECT user_id, job_posting_id FROM notification_log")
                .query((rs, n) -> Map.entry(rs.getLong("user_id"), rs.getLong("job_posting_id")))
                .list()
                .forEach(row -> sql.computeIfAbsent(searchByUser.get(row.getKey()), k -> new TreeSet<>())
                        .add(row.getValue()));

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

        assertThat(sql).hasSize(8);
        assertThat(java).isEqualTo(sql);
    }

    private void posting(String title, String family, String seniority, String location, boolean remote) {
        int n = ++nextPosting;
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url, role_family,
                                                  seniority, classifier_version, first_seen_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?)""")
                .params(company, String.valueOf(n), title, location, remote, "https://example.com/" + n, family,
                        seniority, Timestamp.from(WATERMARK.plusSeconds(n)))
                .update();
    }

    private void subscribe(Set<RoleFamily> roles, Set<Seniority> levels, boolean unstated, List<String> keywords,
                           List<String> locations, boolean remoteOnly) {
        int n = searchByUser.size() + 1;
        long user = users.recordSignIn("google-" + n, "user" + n + "@example.com", "User " + n).getId();
        long id = alerts.create(user, new SavedSearch(roles, levels, unstated, keywords, locations, remoteOnly,
                AlertFrequency.INSTANT));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?")
                .params(Timestamp.from(WATERMARK.minusSeconds(3_600)), id).update();
        searchByUser.put(user, "Saved search " + id);
    }
}
