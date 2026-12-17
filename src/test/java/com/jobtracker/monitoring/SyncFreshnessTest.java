package com.jobtracker.monitoring;

import com.jobtracker.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@IntegrationTest
class SyncFreshnessTest {

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private HealthIndicator syncFreshness;
    @Autowired
    private WebApplicationContext context;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
    }

    @Test
    void beforeAnySyncTheHealthIsUnknown() {
        company("never", null, true);

        assertThat(syncFreshness.health().getStatus()).isEqualTo(Status.UNKNOWN);
        assertThat(gauge("sync.last.success.age")).isEqualTo(-1);
        assertThat(gauge("sync.boards.stale")).isEqualTo(1);
    }

    @Test
    void aRecentSyncIsHealthyAndOldBoardsCountAsStale() {
        company("fresh", "now() - interval '10 minutes'", true);
        company("stuck", "now() - interval '2 days'", true);
        company("closed", "now() - interval '2 days'", false);
        long acme = jdbc.sql("SELECT id FROM companies WHERE board_slug = 'fresh'").query(Long.class).single();
        posting(acme, "1", true);
        posting(acme, "2", false);

        assertThat(syncFreshness.health().getStatus()).isEqualTo(Status.UP);
        assertThat(syncFreshness.health().getDetails()).containsEntry("lastSuccessMinutesAgo", 10L);
        assertThat(gauge("sync.last.success.age")).isBetween(600.0, 660.0);
        assertThat(gauge("sync.boards.stale")).isEqualTo(1);
        assertThat(gauge("jobs.active")).isEqualTo(1);
    }

    @Test
    void noCleanSyncForMoreThanAnHourIsDown() {
        company("late", "now() - interval '61 minutes'", true);

        assertThat(syncFreshness.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void staleJobDataNeverMakesTheAppLookNotReady() throws Exception {
        company("late", "now() - interval '3 hours'", true);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        assertThat(syncFreshness.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(mvc.perform(get("/readyz")).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/livez")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void theJobsPageSaysWhenBoardsWereLastChecked() throws Exception {
        long acme = company("fresh", "now() - interval '4 minutes'", true);
        posting(acme, "1", true);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        assertThat(mvc.perform(get("/")).andReturn().getResponse().getContentAsString())
                .contains("Latest job board sync 4 min ago");
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    private long company(String slug, String lastSuccess, boolean active) {
        return jdbc.sql("INSERT INTO companies (name, source, board_slug, active, last_success_at) VALUES (?, 'GREENHOUSE', ?, ?, "
                        + (lastSuccess == null ? "NULL" : lastSuccess) + ") RETURNING id")
                .params(slug, slug, active).query(Long.class).single();
    }

    private void posting(long company, String externalId, boolean active) {
        jdbc.sql("""
                INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority, classifier_version, active)
                VALUES (?, ?, 'Engineer', ?, 'SOFTWARE', 'ENTRY', 1, ?)""")
                .params(company, externalId, "https://example.com/" + externalId, active).update();
    }
}
