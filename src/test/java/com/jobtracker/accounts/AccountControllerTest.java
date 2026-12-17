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

import java.util.List;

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
    void deletingLeavesNoRowOfTheUserInAnyTable() throws Exception {
        long company = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') "
                + "RETURNING id").query(Long.class).single();
        long posting = jdbc.sql("""
                INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority, classifier_version)
                VALUES (?, '1', 'Engineer', 'https://acme.example/jobs/1', 'SOFTWARE', 'ENTRY', 1) RETURNING id""")
                .params(company).query(Long.class).single();
        for (long user : List.of(ada, grace)) {
            long app = applications.track(user, posting);
            applications.changeStatus(user, app, ApplicationStatus.APPLIED);
            applications.updateNotes(user, app, "Recruiter is Sam");
            jdbc.sql("INSERT INTO alert_subscriptions (user_id, role_families, unsubscribe_token) VALUES (?, '{SOFTWARE}', gen_random_uuid()::text)")
                    .params(user).update();
            jdbc.sql("INSERT INTO notification_log (user_id, job_posting_id, send_after) VALUES (?, ?, now())")
                    .params(user, posting).update();
        }

        mvc.perform(post("/account/delete").with(asAda()).with(csrf()).param("confirmEmail", "ada@example.com"))
                .andExpect(redirectedUrl("/"));

        List<String> userTables = jdbc.sql("""
                SELECT table_name FROM information_schema.columns
                WHERE table_schema = 'public' AND column_name = 'user_id' ORDER BY table_name""")
                .query(String.class).list();
        assertThat(userTables).contains("alert_subscriptions", "applications", "notification_log");
        for (String table : userTables) {
            assertThat(jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = ?").params(ada)
                    .query(Long.class).single()).as(table).isZero();
            assertThat(jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = ?").params(grace)
                    .query(Long.class).single()).as(table).isEqualTo(1);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM application_events").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE email = 'ada@example.com'").query(Long.class).single())
                .isZero();
    }

    @Test
    void everyTableThatPointsAtAUserOrTheirApplicationsIsDeletedWithThem() {
        List<String> notCascading = jdbc.sql("""
                SELECT c.conrelid::regclass || '.' || c.conname FROM pg_constraint c
                WHERE c.contype = 'f' AND c.confrelid IN ('users'::regclass, 'applications'::regclass,
                                                          'alert_subscriptions'::regclass)
                  AND c.confdeltype <> 'c'""").query(String.class).list();

        assertThat(notCascading).as("foreign keys that would leave a deleted user's data behind").isEmpty();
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
