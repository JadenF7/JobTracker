package com.jobtracker.accounts;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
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
class SecurityTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void jobsPageIsPublicAndOffersGoogleSignIn() throws Exception {
        String html = mvc.perform(get("/?level=ENTRY"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("href=\"/oauth2/authorization/google\"", "Sign in with Google")
                .doesNotContain("Sign out");
    }

    @Test
    void aFailedSignInOnTheOpenSiteDoesNotClaimItIsPrivate() throws Exception {
        String html = mvc.perform(get("/welcome?signInFailed")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("Signing in with Google didn", "Browse the newest jobs").doesNotContain("private testing");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/livez", "/readyz"})
    void theHealthChecksArePublic(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/applications", "/applications/1", "/account", "/account/delete", "/alerts", "/alerts/new", "/actuator/metrics"})
    void everythingElseSendsAnonymousVisitorsToGoogleSignIn(String url) throws Exception {
        mvc.perform(get(url))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
    }

    @Test
    void signedInUsersGetPastTheSignInCheck() throws Exception {
        mvc.perform(get("/no-such-page").with(oidcLogin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void signedInUserSeesTheirNameAndASignOutFormWithACsrfToken() throws Exception {
        String html = mvc.perform(get("/").with(oidcLogin().idToken(token -> token.claim("name", "Ada Lovelace"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html)
                .contains("Signed in as <strong>Ada Lovelace</strong>", "action=\"/logout\"", "name=\"_csrf\"")
                .doesNotContain("Sign in with Google");
    }

    @Test
    void filterFormDoesNotLeakTheCsrfTokenIntoUrls() throws Exception {
        String html = mvc.perform(get("/"))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).doesNotContain("_csrf");
    }

    @Test
    void signOutWithoutACsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/logout").with(oidcLogin()))
                .andExpect(status().isForbidden());
    }

    @Test
    void signOutReturnsToTheJobsPage() throws Exception {
        mvc.perform(post("/logout").with(oidcLogin()).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }
}
