package com.jobtracker.tracker;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class ApplicationControllerTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserService users;
    @Autowired
    private ApplicationService applications;
    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private long ada;
    private long bob;
    private long acme;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        bob = users.recordSignIn("google-bob", "bob@example.com", "Bob").getId();
        acme = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') RETURNING id")
                .query(Long.class).single();
    }

    @Test
    void listShowsOnlyMyApplicationsNewestFirst() throws Exception {
        long older = applications.track(ada, posting("1", "Older Role"));
        jdbc.sql("UPDATE applications SET created_at = now() - interval '2 days' WHERE id = ?").params(older).update();
        long newer = applications.track(ada, posting("2", "Newer Role"));
        applications.changeStatus(ada, newer, ApplicationStatus.APPLIED);
        applications.track(bob, posting("3", "Bobs Role"));

        String html = page(get("/applications").with(as("google-ada")));

        assertThat(html).contains("Older Role", "Newer Role", "Acme", "Applied", "Not yet",
                        "href=\"/applications/" + newer + "\"")
                .doesNotContain("Bobs Role");
        assertThat(html.indexOf("Newer Role")).isLessThan(html.indexOf("Older Role"));
    }

    @Test
    void emptyListPointsToTheJobsPage() throws Exception {
        assertThat(page(get("/applications").with(as("google-ada")))).contains("No applications yet");
    }

    @Test
    void detailsShowTheApplicationHistoryAndForms() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));
        applications.changeStatus(ada, id, ApplicationStatus.APPLIED);
        applications.changeStatus(ada, id, ApplicationStatus.INTERVIEWING);

        String html = page(get("/applications/" + id).with(as("google-ada")));

        assertThat(html).contains("Backend Engineer", "Acme", "https://example.com/jobs/1",
                "<strong>Interviewing</strong>", "Tracked as Saved", "Saved → Applied", "Applied → Interviewing",
                "action=\"/applications/" + id + "/status\"", "action=\"/applications/" + id + "/notes\"",
                "name=\"_csrf\"", "maxlength=\"10000\"");
        assertThat(html.indexOf("Tracked as Saved")).isLessThan(html.indexOf("Saved → Applied"));
        assertThat(html.indexOf("Saved → Applied")).isLessThan(html.indexOf("Applied → Interviewing"));
        assertThat(html).doesNotContain("<option value=\"INTERVIEWING\"");
    }

    @Test
    void changingTheStatusRecordsItAndReturnsToTheDetails() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));

        mvc.perform(post("/applications/" + id + "/status").with(as("google-ada")).with(csrf()).param("status", "APPLIED"))
                .andExpect(redirectedUrl("/applications/" + id));

        ApplicationDetails details = applications.details(ada, id);
        assertThat(details.application().status()).isEqualTo(ApplicationStatus.APPLIED);
        assertThat(details.history()).hasSize(2);
    }

    @Test
    void savingNotesReturnsToTheDetailsAndEscapesThem() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));

        mvc.perform(post("/applications/" + id + "/notes").with(as("google-ada")).with(csrf())
                        .param("notes", "<script>alert(1)</script> Referred by Sam"))
                .andExpect(redirectedUrl("/applications/" + id));

        String html = page(get("/applications/" + id).with(as("google-ada")));
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt; Referred by Sam").doesNotContain("<script>alert");
    }

    @Test
    void anotherUsersApplicationIsNotFoundOnEveryEndpoint() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));

        mvc.perform(get("/applications/" + id).with(as("google-bob")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/applications/" + id + "/status").with(as("google-bob")).with(csrf()).param("status", "OFFER"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/applications/" + id + "/notes").with(as("google-bob")).with(csrf()).param("notes", "mine"))
                .andExpect(status().isNotFound());

        ApplicationView untouched = applications.get(ada, id);
        assertThat(untouched.status()).isEqualTo(ApplicationStatus.SAVED);
        assertThat(untouched.notes()).isNull();
    }

    @Test
    void changesWithoutACsrfTokenAreRejected() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));

        mvc.perform(post("/applications/" + id + "/status").with(as("google-ada")).param("status", "APPLIED"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/applications/" + id + "/notes").with(as("google-ada")).param("notes", "hi"))
                .andExpect(status().isForbidden());

        assertThat(applications.get(ada, id).status()).isEqualTo(ApplicationStatus.SAVED);
    }

    @Test
    void badInputIsRejected() throws Exception {
        long id = applications.track(ada, posting("1", "Backend Engineer"));

        mvc.perform(post("/applications/" + id + "/status").with(as("google-ada")).with(csrf()).param("status", "HIRED"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/applications/" + id + "/status").with(as("google-ada")).with(csrf()).param("status", "SAVED"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/applications/" + id + "/notes").with(as("google-ada")).with(csrf())
                        .param("notes", "x".repeat(ApplicationService.MAX_NOTES_LENGTH + 1)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anUnknownApplicationIsNotFound() throws Exception {
        mvc.perform(get("/applications/999999").with(as("google-ada"))).andExpect(status().isNotFound());
    }

    @Test
    void headerLinksToMyApplicationsOnlyWhenSignedIn() throws Exception {
        assertThat(page(get("/").with(as("google-ada")))).contains("href=\"/applications\"");
        assertThat(page(get("/"))).doesNotContain("href=\"/applications\"");
    }

    private long posting(String externalId, String title) {
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, ?, ?, ?, 'SOFTWARE', 'ENTRY', 1)
                        RETURNING id""")
                .params(acme, externalId, title, "https://example.com/jobs/" + externalId)
                .query(Long.class).single();
    }

    private RequestPostProcessor as(String googleSubject) {
        return oidcLogin().idToken(token -> token.subject(googleSubject).claim("email", googleSubject + "@example.com"));
    }

    private String page(RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
