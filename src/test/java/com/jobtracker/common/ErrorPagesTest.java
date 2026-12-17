package com.jobtracker.common;

import com.jobtracker.IntegrationTest;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class ErrorPagesTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest
    @CsvSource({
            "400, We couldn't process that request",
            "403, That wasn't allowed",
            "404, We couldn't find that page",
            "429, Too many requests",
            "500, Something went wrong on our side",
            "503, Something went wrong on our side",
            "405, We can't open this page"})
    void eachStatusGetsAPlainExplanationAndAWayBack(int code, String heading) throws Exception {
        String html = errorPage(code, false);

        assertThat(html).contains(heading, "Go to the jobs page", "Error " + code)
                .doesNotContain("Whitelabel", "My applications</a></p>", "Exception", "trace");
    }

    @Test
    void aSignedInVisitorKeepsTheirNavigation() throws Exception {
        assertThat(errorPage(404, true)).contains("Signed in as", "href=\"/applications\"");
    }

    @Test
    void noExceptionDetailReachesThePage() throws Exception {
        String html = mvc.perform(get("/error").accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("db password is hunter2")))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("Something went wrong on our side").doesNotContain("hunter2", "IllegalStateException");
    }

    private String errorPage(int code, boolean signedIn) throws Exception {
        var request = get("/error").accept(MediaType.TEXT_HTML).requestAttr(RequestDispatcher.ERROR_STATUS_CODE, code);
        if (signedIn) {
            request = request.with(oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com")));
        }
        return mvc.perform(request).andExpect(status().is(code)).andReturn().getResponse().getContentAsString();
    }
}
