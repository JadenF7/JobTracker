package com.jobtracker.jobs;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void showsActivePostingsNewestFirst() throws Exception {
        long acme = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
        insertPosting(acme, "1", "Older Role", "Remote - US", true, "2 hours", true);
        insertPosting(acme, "2", "Newest Role", null, false, "5 minutes", true);
        insertPosting(acme, "3", "Closed Role", "Austin, TX", false, "1 minute", false);

        String html = page();

        assertThat(html)
                .contains("Newest Role", "Older Role", "Acme", "Remote", "Not listed", "5 min ago", "2 h ago")
                .doesNotContain("Closed Role");
        assertThat(html.indexOf("Newest Role")).isLessThan(html.indexOf("Older Role"));
    }

    @Test
    void showsTheBoardsPostedDateAndSortsByIt() throws Exception {
        long acme = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
        insertPosting(acme, "1", "Old Role Seen Today", null, false, "1 minute", true);
        jdbc.sql("UPDATE job_postings SET posted_at = now() - interval '400 days' WHERE external_id = '1'").update();
        insertPosting(acme, "2", "Fresh Role", null, false, "2 hours", true);

        String html = page();

        assertThat(html).contains("400 d ago", "2 h ago");
        assertThat(html.indexOf("Fresh Role")).isLessThan(html.indexOf("Old Role Seen Today"));
    }

    @Test
    void explainsAnEmptyPageBeforeTheFirstSync() throws Exception {
        assertThat(page()).contains("No jobs yet");
    }

    private String page() throws Exception {
        return mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void insertPosting(long companyId, String externalId, String title, String location,
                               boolean remote, String age, boolean active) {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url,
                                                  first_seen_at, active, role_family, seniority, classifier_version)
                        VALUES (?, ?, ?, ?, ?, ?, now() - ?::interval, ?, 'SOFTWARE', 'NOT_STATED', 1)""")
                .params(companyId, externalId, title, location, remote,
                        "https://example.com/jobs/" + externalId, age, active)
                .update();
    }
}
