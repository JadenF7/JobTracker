package com.jobtracker.tracker;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.tracker.link.FetchedPage;
import com.jobtracker.tracker.link.PageFetcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class LinkControllerTest {

    private static final String LINK = "https://careers.acme.com/jobs/42";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserService users;
    @Autowired
    private ApplicationService applications;
    @Autowired
    private JdbcClient jdbc;
    @MockitoBean
    private PageFetcher pages;
    @Autowired
    private LinkLookupLimiter limiter;

    private MockMvc mvc;
    private long ada;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        limiter.clear();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
    }

    @Test
    void thePasteFormNeedsSignInAndUsesCsrf() throws Exception {
        mvc.perform(get("/applications/new")).andExpect(redirectedUrl("/oauth2/authorization/google"));

        assertThat(page(get("/applications/new").with(asAda())))
                .contains("action=\"/applications/new\"", "name=\"url\"", "name=\"_csrf\"");
        assertThat(page(get("/applications").with(asAda()))).contains("href=\"/applications/new\"");
    }

    @Test
    void lookingUpALinkShowsAPrefilledFormAndSavesNothing() throws Exception {
        when(pages.fetch(any())).thenReturn(html(URI.create(LINK), """
                <script type="application/ld+json">
                {"@type": "JobPosting", "title": "Platform Engineer", "hiringOrganization": {"name": "Acme"}}
                </script>"""));

        String html = page(post("/applications/new").with(asAda()).with(csrf()).param("url", LINK));

        assertThat(html).contains("Filled in from the job details on the page",
                "action=\"/applications\"", "name=\"url\" value=\"" + LINK + "\"",
                "name=\"company\" value=\"Acme\"", "name=\"title\" value=\"Platform Engineer\"");
        assertThat(applications.list(ada)).isEmpty();
    }

    @Test
    void savingTheConfirmedFormCreatesTheApplication() throws Exception {
        mvc.perform(post("/applications").with(asAda()).with(csrf())
                        .param("url", LINK).param("company", "Acme").param("title", "Platform Engineer, edited"))
                .andExpect(redirectedUrlPattern("/applications/*"));

        assertThat(applications.list(ada)).singleElement()
                .satisfies(saved -> assertThat(saved.title()).isEqualTo("Platform Engineer, edited"));
    }

    @Test
    void aStoredPostingOffersTheTrackButtonInsteadOfAForm() throws Exception {
        long company = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') RETURNING id")
                .query(Long.class).single();
        long posting = jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, '1', 'Backend Engineer', ?, 'SOFTWARE', 'ENTRY', 1)
                        RETURNING id""")
                .params(company, LINK).query(Long.class).single();

        String html = page(post("/applications/new").with(asAda()).with(csrf()).param("url", LINK));

        assertThat(html).contains("already on JobTracker", "action=\"/applications/track\"",
                        "name=\"jobId\" value=\"" + posting + "\"")
                .doesNotContain("action=\"/applications\"");
        verify(pages, never()).fetch(any());
    }

    @Test
    void anInvalidLinkShowsAnErrorAndFetchesNothing() throws Exception {
        String html = page(post("/applications/new").with(asAda()).with(csrf()).param("url", "javascript:alert(1)"));

        assertThat(html).contains("Only http and https links are supported").doesNotContain("Save application");
        verify(pages, never()).fetch(any());
    }

    @Test
    void lookingUpWithoutCsrfIsRejectedSoOtherSitesCannotMakeUsFetch() throws Exception {
        mvc.perform(post("/applications/new").with(asAda()).param("url", LINK)).andExpect(status().isForbidden());
        mvc.perform(post("/applications").with(asAda())
                        .param("url", LINK).param("company", "Acme").param("title", "Engineer"))
                .andExpect(status().isForbidden());

        verify(pages, never()).fetch(any());
        assertThat(applications.list(ada)).isEmpty();
    }

    @Test
    void anonymousVisitorsCannotLookUpLinks() throws Exception {
        mvc.perform(post("/applications/new").with(csrf()).param("url", LINK))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));

        verify(pages, never()).fetch(any());
    }

    @Test
    void savingWithMissingDetailsIsABadRequest() throws Exception {
        mvc.perform(post("/applications").with(asAda()).with(csrf())
                        .param("url", LINK).param("company", " ").param("title", "Engineer"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tooManyLookupsAreRefusedWithoutFetchingAnything() throws Exception {
        for (int i = 0; i < LinkLookupLimiter.LOOKUPS; i++) {
            limiter.tryAcquire(ada);
        }

        String html = mvc.perform(post("/applications/new").with(asAda()).with(csrf()).param("url", LINK))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Try again in 10 minutes.", "value=\"" + LINK + "\"");
        verify(pages, never()).fetch(any());
    }

    private RequestPostProcessor asAda() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com"));
    }

    private String page(RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static FetchedPage html(URI url, String head) {
        return new FetchedPage(url, ("<html><head>" + head + "</head></html>").getBytes(StandardCharsets.UTF_8));
    }
}
