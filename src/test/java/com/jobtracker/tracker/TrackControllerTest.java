package com.jobtracker.tracker;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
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
class TrackControllerTest {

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
    private long posting;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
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
    void trackCreatesAnApplicationAndReturnsToTheFilteredPage() throws Exception {
        mvc.perform(post("/applications/track").with(asAda()).with(csrf())
                        .param("jobId", String.valueOf(posting))
                        .param("returnTo", "/?level=ENTRY&remote=true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?level=ENTRY&remote=true"));

        assertThat(applications.trackedPostings(ada)).containsOnlyKeys(posting);
    }

    @Test
    void trackWithoutACsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/applications/track").with(asAda()).param("jobId", String.valueOf(posting)))
                .andExpect(status().isForbidden());

        assertThat(applications.trackedPostings(ada)).isEmpty();
    }

    @Test
    void anonymousVisitorsAreSentToSignIn() throws Exception {
        mvc.perform(post("/applications/track").with(csrf()).param("jobId", String.valueOf(posting)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
    }

    @Test
    void aSessionWhoseAccountIsGoneSignsInAgainInsteadOfFailing() throws Exception {
        jdbc.sql("DELETE FROM users").update();

        assertThat(page(get("/").with(asAda()))).contains("Backend Engineer", ">Track</button>");
        mvc.perform(post("/applications/track").with(asAda()).with(csrf()).param("jobId", String.valueOf(posting)))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
    }

    @Test
    void trackingAnUnknownPostingIsNotFound() throws Exception {
        mvc.perform(post("/applications/track").with(asAda()).with(csrf()).param("jobId", "999999"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example", "//evil.example", "/\\evil.example", "jobs"})
    void neverRedirectsOffSite(String returnTo) throws Exception {
        mvc.perform(post("/applications/track").with(asAda()).with(csrf())
                        .param("jobId", String.valueOf(posting))
                        .param("returnTo", returnTo))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void signedInUsersSeeATrackButtonUntilTheyTrackTheJob() throws Exception {
        String before = page(get("/?level=ENTRY").with(asAda()));
        assertThat(before)
                .contains("action=\"/applications/track\"", "name=\"jobId\" value=\"" + posting + "\"",
                        "name=\"returnTo\" value=\"/?level=ENTRY\"", "name=\"_csrf\"", ">Track</button>");

        long id = applications.track(ada, posting);
        String after = page(get("/").with(asAda()));
        assertThat(after).contains("/applications/" + id + "\">Tracked</a>").doesNotContain(">Track</button>");
    }

    @Test
    void anonymousVisitorsSeeNoTrackButton() throws Exception {
        assertThat(page(get("/"))).contains("Backend Engineer").doesNotContain("/applications/track");
    }

    private RequestPostProcessor asAda() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com"));
    }

    private String page(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
