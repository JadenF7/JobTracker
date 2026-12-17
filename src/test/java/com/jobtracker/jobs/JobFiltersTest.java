package com.jobtracker.jobs;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.search.SearchOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class JobFiltersTest {

    private static final Pattern TITLE = Pattern.compile("rel=\"noopener noreferrer\">([^<]+)</a>");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private UserService users;
    @Autowired
    private SearchOptions options;

    private MockMvc mvc;
    private long acme;
    private long globex;
    private int nextId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        options.refresh();
        acme = company("Acme");
        globex = company("Globex");
    }

    @Test
    void titleKeywordsCompanyAndWorkplaceCombine() throws Exception {
        posting(acme, "Backend Engineer", "REMOTE", null);
        posting(acme, "Backend Engineer, Payments", "ON_SITE", null);
        posting(globex, "Backend Engineer", "REMOTE", null);
        posting(acme, "Frontend Engineer", "REMOTE", null);

        assertThat(titles(get("/").param("keywords", "backend, platform").param("company", String.valueOf(acme))
                .param("workplace", "REMOTE", "HYBRID"))).containsExactly("Backend Engineer");
        assertThat(titles(get("/").param("company", String.valueOf(acme), String.valueOf(globex))
                .param("workplace", "ON_SITE"))).containsExactly("Backend Engineer, Payments");
    }

    @Test
    void aStateShowsItsJobsAndCountryWideRemoteUnlessLeftOut() throws Exception {
        long austin = posting(acme, "Austin Engineer", "ON_SITE", null);
        place(austin, "US", "TX", "Austin");
        long denver = posting(acme, "Denver Engineer", "ON_SITE", null);
        place(denver, "US", "CO", "Denver");
        long remoteUs = posting(acme, "Remote US Engineer", "REMOTE", "NATIONWIDE");
        place(remoteUs, "US", null, null);
        jdbc.sql("UPDATE job_postings SET remote_countries = '{US}' WHERE id = ?").param(remoteUs).update();
        posting(acme, "Remote Somewhere Engineer", "REMOTE", "UNKNOWN");

        assertThat(titles(get("/").param("state", "TX"))).containsExactlyInAnyOrder("Austin Engineer",
                "Remote US Engineer");
        assertThat(titles(get("/").param("state", "TX").param("excludeNationwide", "true")))
                .containsExactly("Austin Engineer");
        assertThat(titles(get("/").param("country", "US").param("excludeNationwide", "false")))
                .containsExactlyInAnyOrder("Austin Engineer", "Denver Engineer", "Remote US Engineer");
    }

    @Test
    void signedInPeopleCanHideJobsTheyTrack() throws Exception {
        long ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        long tracked = posting(acme, "Tracked Engineer", null, null);
        posting(acme, "Untracked Engineer", null, null);
        jdbc.sql("INSERT INTO applications (user_id, job_posting_id, url, company, title) VALUES (?, ?, 'u', 'Acme', 't')")
                .params(ada, tracked).update();

        String hidden = html(get("/").param("hideTracked", "true").with(signedIn()));
        assertThat(TITLE.matcher(hidden).results().map(m -> m.group(1)).toList()).containsExactly("Untracked Engineer");
        assertThat(hidden).contains("1 matching job", "Hiding tracked jobs");
        assertThat(titles(get("/").with(signedIn()))).hasSize(2);
        assertThat(html(get("/").with(signedIn()))).contains("name=\"hideTracked\"");
        assertThat(titles(get("/").param("hideTracked", "true"))).hasSize(2);
        assertThat(html(get("/"))).doesNotContain("name=\"hideTracked\"");
    }

    @Test
    void eachActiveFilterIsAChipThatRemovesOnlyItself() throws Exception {
        String page = html(get("/").param("state", "TX", "CA").param("company", String.valueOf(globex))
                .param("workplace", "HYBRID").param("postedWithin", "7").param("keywords", "backend"));

        assertThat(page).contains(">Texas</span> ×", ">California</span> ×", ">Globex</span> ×", ">Hybrid</span> ×",
                ">Past 7 days</span> ×", ">Title has backend</span> ×", "Clear all");
        assertThat(page).contains("href=\"/?state=CA&amp;company=" + globex
                + "&amp;workplace=HYBRID&amp;postedWithin=7&amp;keywords=backend\"");
        assertThat(html(get("/"))).doesNotContain("Clear all");
    }

    @Test
    void savingFromResultsCarriesEveryFilterIntoTheAlertForm() throws Exception {
        users.recordSignIn("google-ada", "ada@example.com", "Ada");
        posting(globex, "Engineer", null, null);

        String page = html(get("/").param("state", "TX").param("company", String.valueOf(globex))
                .param("workplace", "REMOTE").param("keywords", "backend").param("postedWithin", "3")
                .param("hideTracked", "true").with(signedIn()));
        assertThat(page).contains("/alerts/new?state=TX&amp;company=" + globex
                + "&amp;workplace=REMOTE&amp;keywords=backend&amp;fromResults=true\"");

        String form = html(get("/alerts/new").param("state", "TX").param("company", String.valueOf(globex))
                .param("workplace", "REMOTE").param("keywords", "backend").with(signedIn()));
        assertThat(form).containsPattern("value=\"TX\"\\s+selected")
                .containsPattern("value=\"" + globex + "\"\\s+selected")
                .containsPattern("value=\"REMOTE\"\\s+checked")
                .contains("value=\"backend\"")
                .containsPattern("value=\"SOFTWARE\"\\s+checked");
    }

    @Test
    void postedPresetsAreOfferedAndAnOlderCustomValueIsKept() throws Exception {
        assertThat(html(get("/"))).contains(">Past 24 hours<", ">Past 3 days<", ">Past 30 days<", ">Any time<");
        assertThat(html(get("/").param("postedWithin", "10"))).containsPattern("value=\"10\"\\s+selected");
    }

    @Test
    void onlyCountriesAndCompaniesWithJobsAreOffered() throws Exception {
        long id = posting(acme, "Engineer", null, null);
        place(id, "CA", "ON", "Toronto");
        company("Initech");

        String page = html(get("/"));
        assertThat(page).contains(">Canada</option>", ">Acme</option>", ">Texas</option>")
                .doesNotContain(">Initech</option>", ">Globex</option>", ">Germany</option>");
    }

    @ParameterizedTest
    @ValueSource(strings = {"C++", "C#", "R&D", "Machine Learning", "Développeur", "50% remote", "a=b"})
    void keywordsWithSymbolsSurviveChipsLoadMoreAndSaving(String keyword) throws Exception {
        users.recordSignIn("google-ada", "ada@example.com", "Ada");
        for (int i = 0; i < 51; i++) {
            long id = posting(acme, keyword + " Engineer " + i, null, null);
            place(id, "US", "TX", "Austin");
        }
        posting(acme, "Plain Engineer", null, null);

        String first = html(get("/").param("keywords", keyword).param("state", "TX").param("level", "ENTRY")
                .with(signedIn()));
        assertThat(first).contains("51 matching jobs");

        String withoutEntry = follow(link(first, "Remove filter: Entry"));
        assertThat(withoutEntry).contains("51 matching jobs", ">Title has " + escaped(keyword) + "</span>");

        String second = follow(link(first, "id=\"load-more\""));
        assertThat(TITLE.matcher(second).results().map(m -> m.group(1)).toList()).hasSize(1).allMatch(title -> title.startsWith(escaped(keyword)));

        String form = follow(link(first, "Save this search as an alert"));
        assertThat(form).contains("value=\"" + escaped(keyword) + "\"");
    }

    @Test
    void savingAResultsPageWithOnlyBrowsingFiltersTicksEveryRole() throws Exception {
        users.recordSignIn("google-ada", "ada@example.com", "Ada");

        for (String filter : List.of("postedWithin=7", "hideTracked=true")) {
            String page = html(get("/?" + filter).with(signedIn()));
            assertThat(page).contains("href=\"/alerts/new?fromResults=true\"");
            String form = follow("/alerts/new?fromResults=true");
            assertThat(form).containsPattern("value=\"SOFTWARE\"\\s+checked")
                    .containsPattern("value=\"DATA\"\\s+checked")
                    .containsPattern("value=\"SECURITY\"\\s+checked")
                    .contains("only apply while browsing");
        }
        assertThat(follow("/alerts/new")).containsPattern("value=\"SOFTWARE\"\\s+checked")
                .doesNotContainPattern("value=\"DATA\"\\s+checked")
                .doesNotContain("only apply while browsing");
    }

    @Test
    void eachRowShowsTheResolvedWorkplaceNotTheBoardsRemoteFlag() throws Exception {
        long hybrid = posting(acme, "Hybrid Engineer", "HYBRID", null);
        jdbc.sql("UPDATE job_postings SET remote = TRUE WHERE id = ?").param(hybrid).update();
        posting(acme, "Office Engineer", "ON_SITE", null);
        long flagged = posting(acme, "Flagged Engineer", null, null);
        jdbc.sql("UPDATE job_postings SET remote = TRUE WHERE id = ?").param(flagged).update();
        posting(acme, "Unknown Engineer", null, null);

        String page = html(get("/").param("workplace", "HYBRID"));
        assertThat(page).contains("<span class=\"tag\">Hybrid</span>").doesNotContain("<span class=\"tag\">Remote</span>");
        String all = html(get("/"));
        assertThat(rowFor(all, "Office Engineer")).contains(">On-site<");
        assertThat(rowFor(all, "Flagged Engineer")).contains(">Remote<");
        assertThat(rowFor(all, "Unknown Engineer")).doesNotContain("class=\"tag\"");
    }

    @Test
    void aBoardsPostingDateSaysPostedAndADiscoveryDateSaysAdded() throws Exception {
        long dated = posting(acme, "Dated Engineer", null, null);
        jdbc.sql("UPDATE job_postings SET posted_at = now() - interval '2 days' WHERE id = ?").param(dated).update();
        posting(acme, "Undated Engineer", null, null);

        String page = html(get("/"));
        assertThat(rowFor(page, "Dated Engineer")).contains("Posted 2 d ago");
        assertThat(rowFor(page, "Undated Engineer")).contains("Added ");
        assertThat(page).contains("Posted or added");
    }

    @Test
    void theListTellsTheScriptToDropJobsAsTheyAreTracked() throws Exception {
        users.recordSignIn("google-ada", "ada@example.com", "Ada");
        posting(acme, "Engineer", null, null);

        assertThat(html(get("/").param("hideTracked", "true").with(signedIn()))).contains("data-hide-tracked=\"true\"");
        assertThat(html(get("/").with(signedIn()))).doesNotContain("data-hide-tracked");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/?workplace=UNKNOWN", "/?workplace=SPACE", "/?company=0", "/?company=abc",
            "/?country=ZZ", "/?state=ON", "/?excludeNationwide=maybe"})
    void unknownFilterValuesAreRejected(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isBadRequest());
    }

    private static String escaped(String text) {
        return text.replace("&", "&amp;");
    }

    private static String link(String html, String marker) {
        int at = html.indexOf(marker);
        assertThat(at).as("link marked %s", marker).isNotNegative();
        int tagStart = html.lastIndexOf('<', at);
        Matcher href = Pattern.compile("href=\"([^\"]*)\"").matcher(html.substring(tagStart));
        assertThat(href.find()).isTrue();
        return href.group(1).replace("&amp;", "&");
    }

    private String follow(String url) throws Exception {
        return mvc.perform(get(java.net.URI.create(url)).with(signedIn())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static String rowFor(String html, String title) {
        int at = html.indexOf(">" + title + "</a>");
        assertThat(at).isNotNegative();
        return html.substring(html.lastIndexOf("<tr", at), html.indexOf("</tr>", at));
    }

    private static RequestPostProcessor signedIn() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("name", "Ada"));
    }

    private List<String> titles(MockHttpServletRequestBuilder request) throws Exception {
        return TITLE.matcher(html(request)).results().map(m -> m.group(1)).toList();
    }

    private String html(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long company(String name) {
        return jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES (?, 'GREENHOUSE', ?) RETURNING id")
                .params(name, name.toLowerCase()).query(Long.class).single();
    }

    private long posting(long company, String title, String workplace, String remoteScope) {
        int n = ++nextId;
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, first_seen_at, active,
                                                  role_family, seniority, classifier_version, workplace_type,
                                                  remote_scope)
                        VALUES (?, ?, ?, ?, now() - (? * interval '1 minute'), TRUE, 'SOFTWARE', 'ENTRY', 1, coalesce(?, 'UNKNOWN'), ?)
                        RETURNING id""")
                .params(company, String.valueOf(n), title, "https://example.com/" + n, n, workplace, remoteScope)
                .query(Long.class).single();
    }

    private void place(long posting, String country, String region, String city) {
        jdbc.sql("""
                        INSERT INTO job_posting_locations (job_posting_id, position, country_code, region_code, city, source)
                        VALUES (?, (SELECT count(*) FROM job_posting_locations WHERE job_posting_id = ?), ?, ?, ?, 'TEXT')""")
                .params(posting, posting, country, region, city).update();
    }
}
