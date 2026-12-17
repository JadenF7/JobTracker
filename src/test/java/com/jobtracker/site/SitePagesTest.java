package com.jobtracker.site;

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
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class SitePagesTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void privacyNamesWhatIsKeptWhoHandlesItAndHowToDeleteIt() throws Exception {
        assertThat(page("/privacy")).contains("Google account ID", "notes", "Saved searches", "Resend", "Render",
                "One cookie", "href=\"/account\"", "mailto:help@example.com",
                "deletes the saved searches you pick");
    }

    @Test
    void termsCreditTheJobBoardsAndExplainFreshnessAndLabels() throws Exception {
        assertThat(page("/terms")).contains("Greenhouse", "Lever", "Ashby", "belong to the companies",
                "\"Posted\" means", "worked out automatically", "href=\"/privacy\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/privacy", "/terms", "/welcome"})
    void everyPageHasTheFooterWithPoliciesAndFeedback(String path) throws Exception {
        assertThat(page(path)).contains("<footer class=\"site\">", "href=\"/privacy\"", "href=\"/terms\"",
                "href=\"mailto:help@example.com?subject=JobTracker%20feedback\"");
    }

    private String page(String path) throws Exception {
        return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
