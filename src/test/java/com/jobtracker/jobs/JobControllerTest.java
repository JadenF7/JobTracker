package com.jobtracker.jobs;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class JobControllerTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private long acme;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        acme = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
    }

    @Test
    void showsActivePostingsNewestFirst() throws Exception {
        insertPosting("1", "Older Role", "Remote - US", true, "2 hours", true);
        insertPosting("2", "Newest Role", null, false, "5 minutes", true);
        insertPosting("3", "Closed Role", "Austin, TX", false, "1 minute", false);

        String html = page("/");

        assertThat(html)
                .contains("Newest Role", "Older Role", "Acme", "Remote", "Not listed", "5 min ago", "2 h ago")
                .doesNotContain("Closed Role");
        assertThat(html.indexOf("Newest Role")).isLessThan(html.indexOf("Older Role"));
    }

    @Test
    void showsTheBoardsPostedDateAndSortsByIt() throws Exception {
        insertPosting("1", "Old Role Seen Today", null, false, "1 minute", true);
        jdbc.sql("UPDATE job_postings SET posted_at = now() - interval '400 days' WHERE external_id = '1'").update();
        insertPosting("2", "Fresh Role", null, false, "2 hours", true);

        String html = page("/");

        assertThat(html).contains("400 d ago", "2 h ago");
        assertThat(html.indexOf("Fresh Role")).isLessThan(html.indexOf("Old Role Seen Today"));
    }

    @Test
    void explainsAnEmptyPageBeforeTheFirstSync() throws Exception {
        assertThat(page("/")).contains("No jobs yet").doesNotContain("No jobs match");
    }

    @Test
    void neverShowsTheOtherRoleFamily() throws Exception {
        labelled("1", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);
        labelled("2", "Account Executive", "OTHER", "SENIOR", false);

        assertThat(page("/")).contains("Backend Engineer").doesNotContain("Account Executive");
        assertThat(page("/?level=SENIOR")).doesNotContain("Account Executive");
    }

    @Test
    void filtersByOneOrMoreRoles() throws Exception {
        labelled("1", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);
        labelled("2", "Data Scientist", "DATA", "NOT_STATED", false);
        labelled("3", "Site Reliability Engineer", "INFRASTRUCTURE", "NOT_STATED", false);

        assertThat(page("/?role=DATA"))
                .contains("Data Scientist")
                .doesNotContain("Backend Engineer", "Site Reliability Engineer");
        assertThat(page("/?role=DATA&role=SOFTWARE"))
                .contains("Data Scientist", "Backend Engineer")
                .doesNotContain("Site Reliability Engineer");
    }

    @Test
    void levelFilterIncludesUnstatedLevelsByDefault() throws Exception {
        labelled("1", "New Grad Engineer", "SOFTWARE", "ENTRY", false);
        labelled("2", "Senior Engineer", "SOFTWARE", "SENIOR", false);
        labelled("3", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?level=ENTRY"))
                .contains("New Grad Engineer", "Backend Engineer")
                .doesNotContain("Senior Engineer");
    }

    @Test
    void unstatedLevelsCanBeHidden() throws Exception {
        labelled("1", "New Grad Engineer", "SOFTWARE", "ENTRY", false);
        labelled("2", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?level=ENTRY&excludeUnstated=true"))
                .contains("New Grad Engineer")
                .doesNotContain("Backend Engineer");
        assertThat(page("/?excludeUnstated=true"))
                .contains("New Grad Engineer")
                .doesNotContain("Backend Engineer");
    }

    @Test
    void filtersByRemote() throws Exception {
        labelled("1", "Remote Engineer", "SOFTWARE", "NOT_STATED", true);
        labelled("2", "Office Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?remote=true")).contains("Remote Engineer").doesNotContain("Office Engineer");
        assertThat(page("/?remote=false")).contains("Remote Engineer", "Office Engineer");
    }

    @Test
    void combinesFilters() throws Exception {
        labelled("1", "Match", "SOFTWARE", "ENTRY", true);
        labelled("2", "Wrong Role", "DATA", "ENTRY", true);
        labelled("3", "Wrong Level", "SOFTWARE", "SENIOR", true);
        labelled("4", "Not Remote", "SOFTWARE", "ENTRY", false);

        assertThat(page("/?role=SOFTWARE&level=ENTRY&remote=true&excludeUnstated=true"))
                .contains("Match")
                .doesNotContain("Wrong Role", "Wrong Level", "Not Remote");
    }

    @Test
    void keepsTheChosenFiltersCheckedOnThePage() throws Exception {
        String html = page("/?role=DATA&level=ENTRY&remote=true");

        assertThat(html)
                .containsPattern("value=\"DATA\"\\s+checked")
                .containsPattern("value=\"ENTRY\"\\s+checked")
                .doesNotContainPattern("value=\"SOFTWARE\"\\s+checked")
                .contains("Clear filters", "No jobs match these filters");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/?role=PIRATE", "/?role=software", "/?role=OTHER", "/?level=JUNIOR", "/?remote=maybe"})
    void unknownFilterValueIsABadRequest(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isBadRequest());
    }

    private String page(String url) throws Exception {
        return mvc.perform(get(url))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void insertPosting(String externalId, String title, String location, boolean remote, String age,
                               boolean active) {
        insert(externalId, title, location, remote, age, active, "SOFTWARE", "NOT_STATED");
    }

    private void labelled(String externalId, String title, String roleFamily, String seniority, boolean remote) {
        insert(externalId, title, null, remote, "1 hour", true, roleFamily, seniority);
    }

    private void insert(String externalId, String title, String location, boolean remote, String age,
                        boolean active, String roleFamily, String seniority) {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url,
                                                  first_seen_at, active, role_family, seniority, classifier_version)
                        VALUES (?, ?, ?, ?, ?, ?, now() - ?::interval, ?, ?, ?, 1)""")
                .params(acme, externalId, title, location, remote, "https://example.com/jobs/" + externalId, age,
                        active, roleFamily, seniority)
                .update();
    }
}
