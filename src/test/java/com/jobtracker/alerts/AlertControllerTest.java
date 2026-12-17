package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class AlertControllerTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserService users;
    @Autowired
    private AlertService alerts;
    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private com.jobtracker.search.SearchOptions options;

    private MockMvc mvc;
    private long ada;
    private long grace;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        options.refresh();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace").getId();
    }

    @Test
    void creatingASearchSavesItAndListsIt() throws Exception {
        mvc.perform(post("/alerts").with(asAda()).with(csrf())
                        .param("role", "SOFTWARE").param("role", "AI_ML").param("level", "ENTRY")
                        .param("keywords", " backend, , platform ").param("locations", "New York")
                        .param("remote", "true").param("frequency", "DAILY"))
                .andExpect(redirectedUrl("/alerts"));

        assertThat(alerts.list(ada)).singleElement().extracting(SavedSearchView::search).isEqualTo(
                new SavedSearch(Set.of(RoleFamily.SOFTWARE, RoleFamily.AI_ML), Set.of(Seniority.ENTRY), true,
                        List.of("backend", "platform"), List.of("New York"), true, AlertFrequency.DAILY));
        assertThat(page(get("/alerts").with(asAda())))
                .contains("Software, AI / ML · Entry or not stated · Title has backend or platform", "Daily digest");
    }

    @Test
    void theNewSearchFormDefaultsToInstantAndIncludesNotStated() throws Exception {
        String html = page(get("/alerts/new").with(asAda()));

        assertThat(html).contains("action=\"/alerts\"", "name=\"_csrf\"",
                "value=\"INSTANT\" checked", "value=\"SOFTWARE\" checked")
                .doesNotContain("name=\"excludeUnstated\" value=\"true\" checked", "value=\"OTHER\"", "value=\"NOT_STATED\"");
    }

    @Test
    void anInvalidSearchIsShownAgainWithTheErrorAndNothingIsSaved() throws Exception {
        String html = mvc.perform(post("/alerts").with(asAda()).with(csrf()).param("keywords", "backend"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("Pick at least one role.", "value=\"backend\"");
        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void editingChangesTheSearch() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));

        assertThat(page(get("/alerts/{id}/edit", id).with(asAda())))
                .contains("action=\"/alerts/" + id + "\"", "value=\"SOFTWARE\" checked");
        mvc.perform(post("/alerts/{id}", id).with(asAda()).with(csrf()).param("role", "DATA").param("frequency", "DAILY"))
                .andExpect(redirectedUrl("/alerts"));

        assertThat(alerts.get(ada, id).roles()).containsExactly(RoleFamily.DATA);
        assertThat(alerts.get(ada, id).frequency()).isEqualTo(AlertFrequency.DAILY);
    }

    @Test
    void editingKeepsTheSearchsPlacesAndListsThem() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE).withPlaces(List.of("CA"), List.of("TX"), false));

        String html = page(get("/alerts/{id}/edit", id).with(asAda()));
        assertThat(html).containsPattern("value=\"CA\"\\s+selected").containsPattern("value=\"TX\"\\s+selected")
                .containsPattern("name=\"excludeNationwide\" value=\"true\"\\s+checked");
        mvc.perform(post("/alerts/{id}", id).with(asAda()).with(csrf()).param("role", "DATA")
                        .param("country", "CA").param("state", "TX").param("excludeNationwide", "true"))
                .andExpect(redirectedUrl("/alerts"));

        SavedSearch saved = alerts.get(ada, id);
        assertThat(saved.countries()).containsExactly("CA");
        assertThat(saved.usStates()).containsExactly("TX");
        assertThat(saved.includeNationwideRemote()).isFalse();
        assertThat(page(get("/alerts").with(asAda()))).contains("In Canada or the US (Texas)")
                .doesNotContain("including remote jobs");
    }

    @Test
    void companiesAndWorkplacesAreSavedAndListedByName() throws Exception {
        long globex = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Globex', 'LEVER', 'globex') RETURNING id")
                .query(Long.class).single();
        mvc.perform(post("/alerts").with(asAda()).with(csrf()).param("role", "SOFTWARE")
                        .param("company", String.valueOf(globex)).param("workplace", "REMOTE", "HYBRID"))
                .andExpect(redirectedUrl("/alerts"));

        SavedSearch saved = alerts.list(ada).getFirst().search();
        assertThat(saved.companies()).containsExactly(globex);
        assertThat(saved.workplaces()).containsExactlyInAnyOrder(WorkplaceType.REMOTE, WorkplaceType.HYBRID);
        assertThat(page(get("/alerts").with(asAda()))).contains("Remote or Hybrid · At Globex");
        assertThat(page(get("/alerts/{id}/edit", alerts.list(ada).getFirst().id()).with(asAda())))
                .containsPattern("value=\"" + globex + "\"\\s+selected");
    }

    @Test
    void anOlderLocationTextSearchStillShowsItsTextAndKeepsMatchingTheSameWay() throws Exception {
        long id = alerts.create(ada, new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(),
                List.of("New York"), true, AlertFrequency.INSTANT));

        String form = page(get("/alerts/{id}/edit", id).with(asAda()));
        assertThat(form).contains("name=\"locations\" value=\"New York\"")
                .containsPattern("name=\"remote\" value=\"true\"\\s+checked");
        mvc.perform(post("/alerts/{id}", id).with(asAda()).with(csrf()).param("role", "SOFTWARE")
                        .param("locations", "New York").param("remote", "true"))
                .andExpect(redirectedUrl("/alerts"));
        assertThat(alerts.get(ada, id).locations()).containsExactly("New York");
        assertThat(alerts.get(ada, id).remoteOnly()).isTrue();
    }

    @Test
    void anUnknownStateIsShownAsAFormError() throws Exception {
        mvc.perform(post("/alerts").with(asAda()).with(csrf()).param("role", "SOFTWARE").param("state", "ZZ"))
                .andExpect(status().isBadRequest());

        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void deletingRemovesTheSearch() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));

        mvc.perform(post("/alerts/{id}/delete", id).with(asAda()).with(csrf())).andExpect(redirectedUrl("/alerts"));

        assertThat(alerts.list(ada)).isEmpty();
    }

    @Test
    void anInstantSearchCanBeSwitchedToDailyInOneClick() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));
        assertThat(page(get("/alerts").with(asAda()))).contains("action=\"/alerts/" + id + "/daily\"", "Switch to daily");

        mvc.perform(post("/alerts/{id}/daily", id).with(asAda()).with(csrf())).andExpect(redirectedUrl("/alerts"));

        assertThat(alerts.get(ada, id).frequency()).isEqualTo(AlertFrequency.DAILY);
        assertThat(page(get("/alerts").with(asAda()))).doesNotContain("Switch to daily");
    }

    @Test
    void switchingToDailyLeavesAlreadyQueuedInstantAlertsAsTheyAre() throws Exception {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));
        long acme = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Acme', 'GREENHOUSE', 'acme') RETURNING id")
                .query(Long.class).single();
        long posting = jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority, classifier_version)
                        VALUES (?, '1', 'Engineer', 'https://example.com/1', 'SOFTWARE', 'MID', 1) RETURNING id""")
                .param(acme).query(Long.class).single();
        jdbc.sql("INSERT INTO notification_log (user_id, job_posting_id, send_after) VALUES (?, ?, '2026-12-01T10:00:00Z')")
                .params(ada, posting).update();

        mvc.perform(post("/alerts/{id}/daily", id).with(asAda()).with(csrf())).andExpect(redirectedUrl("/alerts"));

        assertThat(jdbc.sql("SELECT delivery || '@' || to_char(send_after AT TIME ZONE 'UTC', 'HH24:MI') FROM notification_log")
                .query(String.class).single()).isEqualTo("INSTANT@10:00");
    }

    @Test
    void switchingSomeoneElsesSearchIsNotFound() throws Exception {
        long graces = alerts.create(grace, search(RoleFamily.SOFTWARE));

        mvc.perform(post("/alerts/{id}/daily", graces).with(asAda()).with(csrf())).andExpect(status().isNotFound());

        assertThat(alerts.get(grace, graces).frequency()).isEqualTo(AlertFrequency.INSTANT);
    }

    @Test
    void switchingWithoutACsrfTokenIsRejected() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));

        mvc.perform(post("/alerts/{id}/daily", id).with(asAda())).andExpect(status().isForbidden());

        assertThat(alerts.get(ada, id).frequency()).isEqualTo(AlertFrequency.INSTANT);
    }

    @Test
    void theAlertsPageExplainsTheCapAndTheDigestTime() throws Exception {
        assertThat(page(get("/alerts").with(asAda()))).contains("up to 10 emails a day", "one digest at 13:00 UTC");
    }

    @Test
    void someoneElsesSearchIsNotFoundForViewingEditingAndDeleting() throws Exception {
        long graces = alerts.create(grace, search(RoleFamily.SECURITY));

        mvc.perform(get("/alerts/{id}/edit", graces).with(asAda())).andExpect(status().isNotFound());
        mvc.perform(post("/alerts/{id}", graces).with(asAda()).with(csrf()).param("role", "DATA"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/alerts/{id}", graces).with(asAda()).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/alerts/{id}/delete", graces).with(asAda()).with(csrf())).andExpect(status().isNotFound());

        assertThat(alerts.get(grace, graces)).isEqualTo(search(RoleFamily.SECURITY));
        assertThat(page(get("/alerts").with(asAda()))).doesNotContain("Security");
    }

    @Test
    void changesWithoutACsrfTokenAreRejected() throws Exception {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));

        mvc.perform(post("/alerts").with(asAda()).param("role", "DATA")).andExpect(status().isForbidden());
        mvc.perform(post("/alerts/{id}", id).with(asAda()).param("role", "DATA")).andExpect(status().isForbidden());
        mvc.perform(post("/alerts/{id}/delete", id).with(asAda())).andExpect(status().isForbidden());

        assertThat(alerts.list(ada)).extracting(SavedSearchView::search).containsExactly(search(RoleFamily.SOFTWARE));
    }

    @Test
    void theJobsPageOffersToSaveTheCurrentFiltersAndTheFormIsPrefilled() throws Exception {
        String jobs = page(get("/").param("role", "SOFTWARE").param("level", "ENTRY").param("excludeUnstated", "true")
                .with(asAda()));
        assertThat(jobs).contains("/alerts/new?role=SOFTWARE&amp;level=ENTRY&amp;excludeUnstated=true",
                "Save this search as an alert");
        assertThat(page(get("/"))).doesNotContain("Save this search as an alert");

        String form = page(get("/alerts/new").param("role", "SOFTWARE").param("level", "ENTRY")
                .param("excludeUnstated", "true").with(asAda()));
        assertThat(form).contains("value=\"SOFTWARE\" checked", "value=\"ENTRY\" checked",
                "name=\"excludeUnstated\" value=\"true\" checked").doesNotContain("value=\"DATA\" checked");
    }

    @Test
    void savingFromAnUnfilteredJobsPageTicksEveryShownRole() throws Exception {
        String form = page(get("/alerts/new").param("excludeUnstated", "false").param("remote", "true").with(asAda()));

        assertThat(form).contains("value=\"SOFTWARE\" checked", "value=\"DATA\" checked", "value=\"SECURITY\" checked",
                "name=\"remote\" value=\"true\" checked");
    }

    private RequestPostProcessor asAda() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("email", "ada@example.com"));
    }

    private String page(RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static SavedSearch search(RoleFamily role) {
        return new SavedSearch(Set.of(role), Set.of(), true, List.of(), List.of(), false, AlertFrequency.INSTANT);
    }
}
