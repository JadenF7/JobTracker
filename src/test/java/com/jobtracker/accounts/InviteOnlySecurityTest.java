package com.jobtracker.accounts;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.test.context.TestPropertySource;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@TestPropertySource(properties = {
        "jobtracker.access.invite-only=true",
        "jobtracker.access.allowed-emails=ada@example.com"
})
class InviteOnlySecurityTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserService users;
    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        users.recordSignIn("google-ada", "ada@example.com", "Ada Lovelace");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/?role=DATA", "/applications", "/alerts", "/account"})
    void anonymousVisitorsAreSentToTheWelcomePage(String url) throws Exception {
        mvc.perform(get(url))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/welcome"));
    }

    @Test
    void theWelcomePageIsOpenAndOffersSignIn() throws Exception {
        String html = mvc.perform(get("/welcome")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("private testing", "href=\"/oauth2/authorization/google\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/livez", "/readyz", "/js/jobs.js", "/privacy", "/terms"})
    void healthChecksAndTheScriptStayOpen(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/unsubscribe?token=nope", "/unsubscribe/all?token=nope"})
    void unsubscribeLinksStayOpen(String url) throws Exception {
        MockHttpServletResponse response = mvc.perform(get(url)).andReturn().getResponse();

        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getContentAsString()).contains("Unsubscribe");
    }

    @Test
    void signedInTestersSeeTheJobs() throws Exception {
        mvc.perform(get("/").with(asAda())).andExpect(status().isOk());
    }

    @Test
    void signingOutLandsOnTheWelcomePage() throws Exception {
        mvc.perform(post("/logout").with(asAda()).with(csrf()))
                .andExpect(redirectedUrl("/welcome?signedOut"));
    }

    @Test
    void deletingAnAccountLandsOnTheWelcomePageWithTheMessage() throws Exception {
        mvc.perform(post("/account/delete").with(asAda()).with(csrf()).param("confirmEmail", "ada@example.com"))
                .andExpect(redirectedUrl("/welcome"))
                .andExpect(flash().attribute("accountDeleted", true));

        assertThat(mvc.perform(get("/welcome").flashAttr("accountDeleted", true))
                .andReturn().getResponse().getContentAsString())
                .contains("Your account and all your applications were deleted.");
    }

    @Test
    void aRefusedSignInExplainsWhy() throws Exception {
        assertThat(failureRedirect("not_invited")).isEqualTo("/welcome?notInvited");
        assertThat(failureRedirect("missing_email")).isEqualTo("/welcome?signInFailed");
        assertThat(mvc.perform(get("/welcome?notInvited")).andReturn().getResponse().getContentAsString())
                .contains("on the tester list");
    }

    private static String failureRedirect(String errorCode) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new SignInFailureHandler().onAuthenticationFailure(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationException(new OAuth2Error(errorCode)));
        return response.getRedirectedUrl();
    }

    private static RequestPostProcessor asAda() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com"));
    }
}
