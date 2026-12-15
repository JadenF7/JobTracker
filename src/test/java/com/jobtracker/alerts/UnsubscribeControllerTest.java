package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.labels.RoleFamily;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class UnsubscribeControllerTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserService users;
    @Autowired
    private AlertService alerts;
    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private long ada;
    private long grace;
    private long adasSearch;
    private long gracesSearch;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace").getId();
        adasSearch = alerts.create(ada, search(RoleFamily.SOFTWARE));
        gracesSearch = alerts.create(grace, search(RoleFamily.DATA));
    }

    @Test
    void theGetShowsWhatWillStopAndChangesNothing() throws Exception {
        String page = mvc.perform(get("/unsubscribe").param("token", token(adasSearch)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("Stop emails for this saved search?", "<li>Software · Any level</li>",
                "name=\"token\" value=\"" + token(adasSearch) + "\"");
        assertThat(alerts.list(ada)).hasSize(1);
    }

    @Test
    void thePostUnsubscribesWithoutASessionOrCsrfToken() throws Exception {
        String page = mvc.perform(post("/unsubscribe").param("token", token(adasSearch)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("You're unsubscribed.");
        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void theOneClickPostFromAMailAppWorks() throws Exception {
        mvc.perform(post("/unsubscribe?token=" + token(adasSearch))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk());

        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void oneUsersTokenNeverTouchesAnotherUsersSearches() throws Exception {
        mvc.perform(post("/unsubscribe").param("token", token(adasSearch))
                        .with(oidcLogin().idToken(token -> token.subject("google-grace"))))
                .andExpect(status().isOk());

        assertThat(alerts.list(ada)).isEmpty();
        assertThat(alerts.list(grace)).extracting(SavedSearchView::id).containsExactly(gracesSearch);
    }

    @Test
    void aSignedInUserCannotUseTheirSessionInPlaceOfAToken() throws Exception {
        mvc.perform(post("/unsubscribe").with(oidcLogin().idToken(token -> token.subject("google-ada"))))
                .andExpect(status().isNotFound());

        assertThat(alerts.list(ada)).hasSize(1);
    }

    @Test
    void anUnknownTokenIsNotFound() throws Exception {
        String page = mvc.perform(get("/unsubscribe").param("token", "not-a-real-token"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/unsubscribe").param("token", "not-a-real-token")).andExpect(status().isNotFound());
        mvc.perform(get("/unsubscribe")).andExpect(status().isNotFound());

        assertThat(page).contains("doesn't match any saved search");
        assertThat(alerts.list(ada)).hasSize(1);
        assertThat(alerts.list(grace)).hasSize(1);
    }

    @Test
    void theSearchIdIsNotAToken() throws Exception {
        mvc.perform(post("/unsubscribe").param("token", String.valueOf(adasSearch))).andExpect(status().isNotFound());

        assertThat(alerts.list(ada)).hasSize(1);
    }

    @Test
    void aSearchLinkUsedTwiceIsNotFoundTheSecondTime() throws Exception {
        String token = token(adasSearch);
        mvc.perform(post("/unsubscribe").param("token", token)).andExpect(status().isOk());

        mvc.perform(post("/unsubscribe").param("token", token)).andExpect(status().isNotFound());
    }

    @Test
    void severalTokensStopEachOfThoseSearches() throws Exception {
        long second = alerts.create(ada, search(RoleFamily.DATA));
        long kept = alerts.create(ada, search(RoleFamily.SECURITY));

        String page = mvc.perform(get("/unsubscribe").param("token", token(adasSearch), token(second)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/unsubscribe").param("token", token(adasSearch), token(second))).andExpect(status().isOk());

        assertThat(page).contains("Stop emails for these 2 saved searches?");
        assertThat(alerts.list(ada)).extracting(SavedSearchView::id).containsExactly(kept);
    }

    @Test
    void tokensAre32RandomUrlSafeBytes() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            tokens.add(token(alerts.create(ada, search(RoleFamily.SOFTWARE))));
        }

        assertThat(tokens).hasSize(50).allMatch(t -> t.matches("[A-Za-z0-9_-]{43}"));
    }

    @Test
    void editingASearchKeepsItsToken() {
        String before = token(adasSearch);

        alerts.update(ada, adasSearch, search(RoleFamily.AI_ML));

        assertThat(token(adasSearch)).isEqualTo(before);
    }

    @Test
    void stopAllShowsHowManySearchesWillGoAndChangesNothing() throws Exception {
        alerts.create(ada, search(RoleFamily.DATA));

        String page = mvc.perform(get("/unsubscribe/all").param("token", userToken(ada)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("Stop all JobTracker alert emails?", "All 2 of your saved searches will be deleted.",
                "name=\"token\" value=\"" + userToken(ada) + "\"");
        assertThat(alerts.list(ada)).hasSize(2);
    }

    @Test
    void stopAllDeletesEveryOneOfThatUsersSearchesWithoutASession() throws Exception {
        alerts.create(ada, search(RoleFamily.DATA));

        mvc.perform(post("/unsubscribe/all?token=" + userToken(ada))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk());

        assertThat(alerts.list(ada)).isEmpty();
        assertThat(alerts.list(grace)).extracting(SavedSearchView::id).containsExactly(gracesSearch);
    }

    @Test
    void stopAllCanBeSentAgainAndStillSucceeds() throws Exception {
        mvc.perform(post("/unsubscribe/all").param("token", userToken(ada))).andExpect(status().isOk());

        String page = mvc.perform(post("/unsubscribe/all").param("token", userToken(ada)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("You're unsubscribed from all JobTracker alerts.");
        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void stopAllWithAnUnknownOrMissingTokenIsNotFound() throws Exception {
        mvc.perform(get("/unsubscribe/all").param("token", "not-a-real-token")).andExpect(status().isNotFound());
        mvc.perform(post("/unsubscribe/all").param("token", "not-a-real-token")).andExpect(status().isNotFound());
        mvc.perform(post("/unsubscribe/all").param("token", token(adasSearch))).andExpect(status().isNotFound());
        mvc.perform(post("/unsubscribe/all").with(oidcLogin().idToken(token -> token.subject("google-ada"))))
                .andExpect(status().isNotFound());

        assertThat(alerts.list(ada)).hasSize(1);
        assertThat(alerts.list(grace)).hasSize(1);
    }

    @Test
    void everyUserGetsTheirOwnStopAllToken() {
        assertThat(userToken(ada)).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(userToken(grace));
    }

    private String userToken(long userId) {
        return jdbc.sql("SELECT unsubscribe_token FROM users WHERE id = ?").param(userId).query(String.class).single();
    }

    private String token(long searchId) {
        return jdbc.sql("SELECT unsubscribe_token FROM alert_subscriptions WHERE id = ?").param(searchId)
                .query(String.class).single();
    }

    private static SavedSearch search(RoleFamily role) {
        return new SavedSearch(Set.of(role), Set.of(), true, List.of(), List.of(), false, AlertFrequency.INSTANT);
    }
}
