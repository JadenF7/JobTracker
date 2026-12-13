package com.jobtracker.accounts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.tracker.ApplicationService;
import com.jobtracker.tracker.ApplicationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class AccountControllerTest {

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
    private long grace;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada Lovelace").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace Hopper").getId();
    }

    @Test
    void accountPageShowsWhoIsSignedInAndLinksToDeletion() throws Exception {
        String html = page(get("/account").with(asAda()));

        assertThat(html).contains("Ada Lovelace", "ada@example.com", "Member since", "href=\"/account/delete\"")
                .doesNotContain("grace@example.com");
        assertThat(page(get("/").with(asAda()))).contains("href=\"/account\"");
    }

    @Test
    void confirmationPageAsksForTheEmailAndUsesCsrf() throws Exception {
        String html = page(get("/account/delete").with(asAda()));

        assertThat(html).contains("action=\"/account/delete\"", "name=\"confirmEmail\"", "name=\"_csrf\"",
                "can't be undone");
        assertThat(userCount()).isEqualTo(2);
    }

    @Test
    void deletingRemovesTheUserTheirApplicationsAndHistoryButNoOneElses() throws Exception {
        long adaApp = applications.createFromLink(ada, "https://acme.example/jobs/1", "Acme", "Engineer");
        applications.changeStatus(ada, adaApp, ApplicationStatus.APPLIED);
        long graceApp = applications.createFromLink(grace, "https://acme.example/jobs/1", "Acme", "Engineer");
        applications.changeStatus(grace, graceApp, ApplicationStatus.APPLIED);

        mvc.perform(post("/account/delete").with(asAda()).with(csrf()).param("confirmEmail", "ada@example.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("accountDeleted", true));

        assertThat(jdbc.sql("SELECT id FROM users").query(Long.class).list()).containsExactly(grace);
        assertThat(jdbc.sql("SELECT user_id FROM applications").query(Long.class).list()).containsExactly(grace);
        assertThat(jdbc.sql("SELECT application_id FROM application_events").query(Long.class).list())
                .containsOnly(graceApp).hasSize(2);
    }

    @Test
    void deletingSignsTheUserOut() throws Exception {
        MockHttpSession session = new MockHttpSession();

        mvc.perform(post("/account/delete").session(session).with(asAda()).with(csrf())
                        .param("confirmEmail", "ada@example.com"))
                .andExpect(status().is3xxRedirection());

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void confirmationIgnoresCaseAndSurroundingSpaces() throws Exception {
        mvc.perform(post("/account/delete").with(asAda()).with(csrf()).param("confirmEmail", "  ADA@Example.com "))
                .andExpect(redirectedUrl("/"));

        assertThat(userCount()).isEqualTo(1);
    }

    @Test
    void aWrongOrMissingEmailDeletesNothing() throws Exception {
        String html = mvc.perform(post("/account/delete").with(asAda()).with(csrf())
                        .param("confirmEmail", "grace@example.com"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/account/delete").with(asAda()).with(csrf()))
                .andExpect(status().isBadRequest());

        assertThat(html).contains("doesn't match your email", "Nothing was deleted");
        assertThat(userCount()).isEqualTo(2);
    }

    @Test
    void deletingWithoutACsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/account/delete").with(asAda()).param("confirmEmail", "ada@example.com"))
                .andExpect(status().isForbidden());

        assertThat(userCount()).isEqualTo(2);
    }

    @Test
    void jobsPageConfirmsTheDeletion() throws Exception {
        assertThat(page(get("/").flashAttr("accountDeleted", true)))
                .contains("Your account and all your applications were deleted.");
        assertThat(page(get("/"))).doesNotContain("were deleted");
    }

    @Test
    void aStaleSignInAfterDeletionIsSentBackToGoogle() throws Exception {
        users.delete(ada);

        mvc.perform(get("/account").with(asAda()))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
        mvc.perform(post("/account/delete").with(asAda()).with(csrf()).param("confirmEmail", "ada@example.com"))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
        assertThat(userCount()).isEqualTo(1);
    }

    private long userCount() {
        return jdbc.sql("SELECT count(*) FROM users").query(Long.class).single();
    }

    private RequestPostProcessor asAda() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com"));
    }

    private String page(RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
