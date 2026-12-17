package com.jobtracker.jobs;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class JobControllerTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private long acme;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        acme = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
    }

    @Test
    void showsActivePostingsNewestFirst() throws Exception {
        insertPosting("1", "Older Role", "Remote - US", true, "2 hours", true);
        insertPosting("2", "Newest Role", null, false, "5 minutes", true);
        insertPosting("3", "Closed Role", "Austin, TX", false, "1 minute", false);

        String html = page("/");

        assertThat(html)
                .contains("Newest Role", "Older Role", "Acme", "Remote", "Not listed", "5 min ago", "2 h ago")
                .doesNotContain("Closed Role");
        assertThat(html.indexOf("Newest Role")).isLessThan(html.indexOf("Older Role"));
    }

    @Test
    void showsTheBoardsPostedDateAndSortsByIt() throws Exception {
        insertPosting("1", "Old Role Seen Today", null, false, "1 minute", true);
        jdbc.sql("UPDATE job_postings SET posted_at = now() - interval '400 days' WHERE external_id = '1'").update();
        insertPosting("2", "Fresh Role", null, false, "2 hours", true);

        String html = page("/");

        assertThat(html).contains("400 d ago", "2 h ago");
        assertThat(html.indexOf("Fresh Role")).isLessThan(html.indexOf("Old Role Seen Today"));
    }

    @Test
    void explainsAnEmptyPageBeforeTheFirstSync() throws Exception {
        assertThat(page("/")).contains("No jobs yet").doesNotContain("No jobs match");
    }

    @Test
    void neverShowsTheOtherRoleFamily() throws Exception {
        labelled("1", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);
        labelled("2", "Account Executive", "OTHER", "SENIOR", false);

        assertThat(page("/")).contains("Backend Engineer").doesNotContain("Account Executive");
        assertThat(page("/?level=SENIOR")).doesNotContain("Account Executive");
    }

    @Test
    void filtersByOneOrMoreRoles() throws Exception {
        labelled("1", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);
        labelled("2", "Data Scientist", "DATA", "NOT_STATED", false);
        labelled("3", "Site Reliability Engineer", "INFRASTRUCTURE", "NOT_STATED", false);

        assertThat(page("/?role=DATA"))
                .contains("Data Scientist")
                .doesNotContain("Backend Engineer", "Site Reliability Engineer");
        assertThat(page("/?role=DATA&role=SOFTWARE"))
                .contains("Data Scientist", "Backend Engineer")
                .doesNotContain("Site Reliability Engineer");
    }

    @Test
    void levelFilterIncludesUnstatedLevelsByDefault() throws Exception {
        labelled("1", "New Grad Engineer", "SOFTWARE", "ENTRY", false);
        labelled("2", "Senior Engineer", "SOFTWARE", "SENIOR", false);
        labelled("3", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?level=ENTRY"))
                .contains("New Grad Engineer", "Backend Engineer")
                .doesNotContain("Senior Engineer");
    }

    @Test
    void unstatedLevelsCanBeHidden() throws Exception {
        labelled("1", "New Grad Engineer", "SOFTWARE", "ENTRY", false);
        labelled("2", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?level=ENTRY&excludeUnstated=true"))
                .contains("New Grad Engineer")
                .doesNotContain("Backend Engineer");
        assertThat(page("/?excludeUnstated=true"))
                .contains("New Grad Engineer")
                .doesNotContain("Backend Engineer");
    }

    @Test
    void filtersByRemote() throws Exception {
        labelled("1", "Remote Engineer", "SOFTWARE", "NOT_STATED", true);
        labelled("2", "Office Engineer", "SOFTWARE", "NOT_STATED", false);

        assertThat(page("/?remote=true")).contains("Remote Engineer").doesNotContain("Office Engineer");
        assertThat(page("/?remote=false")).contains("Remote Engineer", "Office Engineer");
    }

    @Test
    void combinesFilters() throws Exception {
        labelled("1", "Match", "SOFTWARE", "ENTRY", true);
        labelled("2", "Wrong Role", "DATA", "ENTRY", true);
        labelled("3", "Wrong Level", "SOFTWARE", "SENIOR", true);
        labelled("4", "Not Remote", "SOFTWARE", "ENTRY", false);

        assertThat(page("/?role=SOFTWARE&level=ENTRY&remote=true&excludeUnstated=true"))
                .contains("Match")
                .doesNotContain("Wrong Role", "Wrong Level", "Not Remote");
    }

    @Test
    void keepsTheChosenFiltersCheckedOnThePage() throws Exception {
        String html = page("/?role=DATA&level=ENTRY&remote=true");

        assertThat(html)
                .containsPattern("value=\"DATA\"\\s+checked")
                .containsPattern("value=\"ENTRY\"\\s+checked")
                .doesNotContainPattern("value=\"SOFTWARE\"\\s+checked")
                .contains("Clear all", "No jobs match these filters");
    }

    @Test
    void filtersByAnyNumberOfDaysSincePosting() throws Exception {
        insertPosting("1", "Two Days Old", null, false, "2 days", true);
        insertPosting("2", "Ten Days Old", null, false, "10 days", true);
        insertPosting("3", "Forty Days Old", null, false, "40 days", true);

        assertThat(page("/?postedWithin=3"))
                .contains("Two Days Old")
                .doesNotContain("Ten Days Old", "Forty Days Old");
        assertThat(page("/?postedWithin=14"))
                .contains("Two Days Old", "Ten Days Old")
                .doesNotContain("Forty Days Old");
        assertThat(page("/?postedWithin=365")).contains("Two Days Old", "Ten Days Old", "Forty Days Old");
    }

    @Test
    void postedWithinUsesTheBoardsDateSoOldJobsFromNewCompaniesAreNotNew() throws Exception {
        insertPosting("1", "Old Job We Just Found", null, false, "1 hour", true);
        postedAgo("1", "200 days");
        insertPosting("2", "Genuinely New Job", null, false, "1 hour", true);
        postedAgo("2", "3 days");

        assertThat(page("/?postedWithin=7"))
                .contains("Genuinely New Job")
                .doesNotContain("Old Job We Just Found");
        assertThat(page("/")).contains("Old Job We Just Found");
    }

    @Test
    void emptyPostedWithinMeansAnyTime() throws Exception {
        insertPosting("1", "Forty Days Old", null, false, "40 days", true);

        assertThat(page("/?postedWithin=")).contains("Forty Days Old").doesNotContain("Clear filters");
    }

    @Test
    void earlyCareerLinkShowsEntryAndInternJobsPostedThisWeek() throws Exception {
        labelled("1", "New Grad Engineer", "SOFTWARE", "ENTRY", false);
        labelled("2", "Engineering Intern", "SOFTWARE", "INTERN", false);
        labelled("3", "Senior Engineer", "SOFTWARE", "SENIOR", false);
        labelled("4", "Backend Engineer", "SOFTWARE", "NOT_STATED", false);
        labelled("5", "Last Month's New Grad Role", "SOFTWARE", "ENTRY", false);
        postedAgo("5", "30 days");

        String link = "/?level=ENTRY&level=INTERN&excludeUnstated=true&postedWithin=7";
        assertThat(page("/")).contains("href=\"" + link.replace("&", "&amp;") + "\"");
        assertThat(page(link))
                .contains("New Grad Engineer", "Engineering Intern", "value=\"7\"")
                .doesNotContain("Senior Engineer", "Backend Engineer", "Last Month&#39;s New Grad Role");
    }

    @Test
    void pagesThroughEveryMatchingJobExactlyOnceEvenWhenTheyShareATimestamp() throws Exception {
        bulk("same", 120, "SOFTWARE", "2026-12-01T12:00:00Z");

        List<String> seen = new ArrayList<>();
        List<Integer> pageSizes = new ArrayList<>();
        String url = "/";
        while (url != null) {
            String html = page(url);
            assertThat(html).contains("120 matching jobs");
            List<String> titles = titles(html);
            pageSizes.add(titles.size());
            seen.addAll(titles);
            url = nextUrl(html);
        }

        assertThat(pageSizes).containsExactly(50, 50, 20);
        assertThat(seen).hasSize(120).doesNotHaveDuplicates();
    }

    @Test
    void jobsAddedWhileBrowsingDoNotShiftLaterPages() throws Exception {
        bulk("old", 60, "SOFTWARE", "2026-12-01T12:00:00Z");
        String first = page("/");

        bulk("new", 5, "SOFTWARE", "2026-12-02T12:00:00Z");
        String second = page(nextUrl(first));

        assertThat(titles(second)).hasSize(10).allMatch(title -> title.startsWith("old"));
        assertThat(nextUrl(second)).isNull();
        assertThat(second).contains("65 matching jobs", "Showing older jobs", "Back to the newest");
    }

    @Test
    void theNextPageKeepsTheFiltersAndTheCountFollowsThem() throws Exception {
        bulk("software", 70, "SOFTWARE", "2026-12-01T12:00:00Z");
        bulk("data", 60, "DATA", "2026-12-01T13:00:00Z");

        String first = page("/?role=DATA&excludeUnstated=false");
        String next = nextUrl(first);

        assertThat(first).contains("60 matching jobs", "<span id=\"loaded\">50</span> loaded");
        assertThat(next).contains("role=DATA", "excludeUnstated=false", "after=");
        assertThat(titles(page(next))).hasSize(10).allMatch(title -> title.startsWith("data"));
    }

    @Test
    void oneMatchIsCountedInTheSingular() throws Exception {
        insertPosting("1", "Only Role", null, false, "1 hour", true);

        assertThat(page("/")).contains("1 matching job<").doesNotContain("id=\"load-more\"");
    }

    @Test
    void aCursorPastTheLastJobSaysThereAreNoMore() throws Exception {
        insertPosting("1", "Only Role", null, false, "1 hour", true);

        assertThat(page("/?after=1_1")).contains("No more jobs match", "Back to the newest jobs",
                        "id=\"matching-count\">1 matching job<")
                .doesNotContain("Only Role", "No jobs yet");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/?after=abc", "/?after=1_", "/?after=_1", "/?after=-5_1", "/?after=1_2_3",
            "/?after=99999999999999999999_1", "/?after=9999999999999999999_1", "/?after=1_0", "/?after=0000_000"})
    void aBrokenPageLinkIsABadRequest(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isBadRequest());
    }

    @Test
    void exactlyOneFullPageHasNoLoadMore() throws Exception {
        bulk("job", 50, "SOFTWARE", "2026-12-01T12:00:00Z");

        String html = page("/");

        assertThat(titles(html)).hasSize(50);
        assertThat(nextUrl(html)).isNull();
    }

    @Test
    void oneJobPastAFullPageGetsItsOwnPage() throws Exception {
        bulk("job", 51, "SOFTWARE", "2026-12-01T12:00:00Z");

        String first = page("/");
        String second = page(nextUrl(first));

        assertThat(titles(first)).hasSize(50);
        assertThat(titles(second)).hasSize(1).doesNotContainAnyElementsOf(titles(first));
        assertThat(nextUrl(second)).isNull();
    }

    @Test
    void severalRolesAndLevelsSurviveEveryPage() throws Exception {
        bulk("software", 40, "SOFTWARE", "2026-12-01T12:00:00Z");
        bulk("data", 40, "DATA", "2026-12-01T13:00:00Z");
        bulk("security", 40, "SECURITY", "2026-12-01T14:00:00Z");

        String next = nextUrl(page("/?role=SOFTWARE&role=DATA&level=ENTRY&level=INTERN"));

        assertThat(next).contains("role=SOFTWARE", "role=DATA", "level=ENTRY", "level=INTERN");
        assertThat(titles(page(next))).hasSize(30).noneMatch(title -> title.startsWith("security"));
    }

    @Test
    void everyRowCarriesItsJobIdSoTheScriptCanSkipRepeats() throws Exception {
        bulk("job", 3, "SOFTWARE", "2026-12-01T12:00:00Z");

        assertThat(DATA_JOB_ID.matcher(page("/")).results().count()).isEqualTo(3);
    }

    @Test
    void laterPagesKeepTheTrackButtonsForSignedInUsers() throws Exception {
        bulk("job", 60, "SOFTWARE", "2026-12-01T12:00:00Z");
        String first = mvc.perform(get("/").with(signedIn())).andReturn().getResponse().getContentAsString();

        String second = mvc.perform(get(nextUrl(first)).with(signedIn())).andReturn().getResponse().getContentAsString();

        assertThat(second).contains("data-track");
        assertThat(TRACK_FORM.matcher(second).results().count()).isEqualTo(10);
        assertThat(second).contains("name=\"returnTo\" value=\"/?after=");
    }

    @Test
    void theJobsPageScriptIsPublic() throws Exception {
        mvc.perform(get("/js/jobs.js")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/?role=PIRATE", "/?role=software", "/?role=OTHER", "/?level=JUNIOR", "/?remote=maybe",
            "/?postedWithin=0", "/?postedWithin=-3", "/?postedWithin=366", "/?postedWithin=week",
            "/?postedWithin=1.5"})
    void unknownFilterValueIsABadRequest(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isBadRequest());
    }

    private static final Pattern TITLE = Pattern.compile("rel=\"noopener noreferrer\">([^<]+)</a>");
    private static final Pattern DATA_JOB_ID = Pattern.compile("<tr [^>]*data-job-id=\"\\d+\"");
    private static final Pattern TRACK_FORM = Pattern.compile("<form[^>]*data-track");
    private static final Pattern NEXT = Pattern.compile("id=\"load-more\"[^>]*href=\"([^\"]+)\"");

    private static RequestPostProcessor signedIn() {
        return oidcLogin().idToken(token -> token.subject("google-ada").claim("name", "Ada"));
    }

    private static List<String> titles(String html) {
        return TITLE.matcher(html).results().map(match -> match.group(1)).toList();
    }

    private static String nextUrl(String html) {
        Matcher matcher = NEXT.matcher(html);
        return matcher.find() ? matcher.group(1).replace("&amp;", "&") : null;
    }

    private void bulk(String prefix, int count, String roleFamily, String sortedAt) {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, first_seen_at, active,
                                                  role_family, seniority, classifier_version)
                        SELECT ?, ? || g, ? || ' ' || g, 'https://example.com/jobs/' || ? || g, ?::timestamptz, TRUE,
                               ?, 'NOT_STATED', 1
                        FROM generate_series(1, ?) g""")
                .params(acme, prefix, prefix, prefix, sortedAt, roleFamily, count)
                .update();
    }

    private String page(String url) throws Exception {
        return mvc.perform(get(url))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void insertPosting(String externalId, String title, String location, boolean remote, String age,
                               boolean active) {
        insert(externalId, title, location, remote, age, active, "SOFTWARE", "NOT_STATED");
    }

    private void labelled(String externalId, String title, String roleFamily, String seniority, boolean remote) {
        insert(externalId, title, null, remote, "1 hour", true, roleFamily, seniority);
    }

    private void postedAgo(String externalId, String age) {
        jdbc.sql("UPDATE job_postings SET posted_at = now() - ?::interval WHERE external_id = ?")
                .params(age, externalId)
                .update();
    }

    private void insert(String externalId, String title, String location, boolean remote, String age,
                        boolean active, String roleFamily, String seniority) {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, location, remote, url,
                                                  first_seen_at, active, role_family, seniority, classifier_version)
                        VALUES (?, ?, ?, ?, ?, ?, now() - ?::interval, ?, ?, ?, 1)""")
                .params(acme, externalId, title, location, remote, "https://example.com/jobs/" + externalId, age,
                        active, roleFamily, seniority)
                .update();
    }
}
