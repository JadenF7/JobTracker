package com.jobtracker.labels.report;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.AlertService;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.labels.Labels;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import static com.jobtracker.labels.RoleFamily.AI_ML;
import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.ENTRY;
import static com.jobtracker.labels.Seniority.SENIOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class PostingSourceTest {

    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        long acme = jdbc.sql("""
                        INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme')
                        RETURNING id""").query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url, role_family,
                                                  seniority, classifier_version, active)
                        VALUES (?, '1', 'Senior Software Engineer', 'Remote', true, 'https://example.com/1',
                                'SOFTWARE', 'SENIOR', 1, true),
                               (?, '2', 'Old Job', 'Austin', false, 'https://example.com/2',
                                'SOFTWARE', 'SENIOR', 1, false)""")
                .params(acme, acme).update();
        long user = users.recordSignIn("g-1", "ada@example.com", "Ada").getId();
        alerts.create(user, new SavedSearch(Set.of(SOFTWARE, AI_ML), Set.of(ENTRY), false, List.of("backend"),
                List.of(), true, AlertFrequency.INSTANT));
    }

    @Test
    void loadsActivePostingsWithTheirStoredLabels() throws SQLException {
        try (Connection connection = readOnly()) {
            List<PostingRow> rows = PostingSource.activePostings(connection);

            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.company()).isEqualTo("Acme");
                assertThat(row.title()).isEqualTo("Senior Software Engineer");
                assertThat(row.remote()).isTrue();
                assertThat(row.stored()).isEqualTo(new Labels(SOFTWARE, SENIOR));
                assertThat(row.classifierVersion()).isEqualTo(1);
                assertThat(row.firstSeenAt()).isNotNull();
            });
        }
    }

    @Test
    void loadsSavedSearches() throws SQLException {
        try (Connection connection = readOnly()) {
            assertThat(PostingSource.savedSearches(connection)).singleElement().satisfies(named -> {
                assertThat(named.name()).startsWith("Saved search ");
                assertThat(named.search().roles()).containsExactlyInAnyOrder(SOFTWARE, AI_ML);
                assertThat(named.search().levels()).containsExactly(ENTRY);
                assertThat(named.search().keywords()).containsExactly("backend");
                assertThat(named.search().remoteOnly()).isTrue();
            });
        }
    }

    @Test
    void theReportConnectionCannotWrite() throws SQLException {
        try (Connection connection = readOnly()) {
            assertThatThrownBy(() -> connection.createStatement()
                    .executeUpdate("UPDATE job_postings SET seniority = 'ENTRY'"))
                    .isInstanceOfSatisfying(SQLException.class,
                            exception -> assertThat(exception.getSQLState()).isEqualTo("25006"));
            connection.rollback();
        }
        assertThat(jdbc.sql("SELECT count(*) FROM job_postings WHERE seniority = 'ENTRY'").query(Long.class).single())
                .isZero();
    }

    private Connection readOnly() throws SQLException {
        Connection connection = dataSource.getConnection();
        PostingSource.makeReadOnly(connection);
        return connection;
    }
}
