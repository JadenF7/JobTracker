package com.jobtracker.tracker.link;

import com.jobtracker.IntegrationTest;
import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.JobSearch;
import com.jobtracker.jobs.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class LinkResolverTest {

    private static final String LEVER_ID = "fe7921e2-83a4-45ea-a217-68958446d4b8";
    private static final String LEVER_LINK = "https://jobs.lever.co/veeva/" + LEVER_ID;

    @Autowired
    private JobSearch jobs;
    @Autowired
    private JdbcClient jdbc;

    private final FakeBoard lever = new FakeBoard(Source.LEVER);
    private final List<URI> fetchedPages = new ArrayList<>();
    private Function<URI, FetchedPage> pageAnswer = url -> {
        throw new PageFetchException("not stubbed");
    };
    private LinkResolver resolver;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        resolver = new LinkResolver(jobs, List.of(lever), url -> {
            fetchedPages.add(url);
            return pageAnswer.apply(url);
        });
    }

    @Test
    void aStoredPostingIsLinkedWithoutFetchingAnything() {
        long id = storedPosting(Source.LEVER, "veeva", "Veeva Systems", LEVER_ID, "Associate Consultant", LEVER_LINK);

        LinkDraft draft = resolver.resolve(LEVER_LINK + "/apply?lever-source=linkedin");

        assertThat(draft).isEqualTo(new LinkDraft(LEVER_LINK, "Veeva Systems", "Associate Consultant", id,
                LinkDraft.Origin.STORED));
        assertThat(lever.calls).isEmpty();
        assertThat(fetchedPages).isEmpty();
    }

    @Test
    void aStoredPostingIsFoundByItsExactLinkOnAnySite() {
        String link = "https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646";
        long id = storedPosting(Source.GREENHOUSE, "coinbase", "Coinbase", "8477646", "TPM", link);

        assertThat(resolver.resolve(link).jobPostingId()).isEqualTo(id);
        assertThat(fetchedPages).isEmpty();
    }

    @Test
    void aGreenhouseIdOnACompanySiteFindsTheStoredPosting() {
        long id = storedPosting(Source.GREENHOUSE, "coinbase", "Coinbase", "8477646", "TPM",
                "https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646");

        LinkDraft draft = resolver.resolve("https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646&src=x");

        assertThat(draft.jobPostingId()).isEqualTo(id);
        assertThat(fetchedPages).isEmpty();
    }

    @Test
    void aJobBoardLinkThatIsNotStoredIsFetchedFromThePlatform() {
        lever.jobs.put(LEVER_ID, new FetchedJob(LEVER_ID, "Associate Consultant", "London", false, LEVER_LINK, null));

        LinkDraft draft = resolver.resolve(LEVER_LINK);

        assertThat(draft).isEqualTo(new LinkDraft(LEVER_LINK, "Veeva", "Associate Consultant", null,
                LinkDraft.Origin.JOB_BOARD));
        assertThat(lever.calls).containsExactly("veeva/" + LEVER_ID);
        assertThat(fetchedPages).isEmpty();
    }

    @Test
    void aTrackedCompanyKeepsItsRealName() {
        jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Veeva Systems', 'LEVER', 'veeva')").update();
        lever.jobs.put(LEVER_ID, new FetchedJob(LEVER_ID, "Associate Consultant", "London", false, LEVER_LINK, null));

        assertThat(resolver.resolve(LEVER_LINK).company()).isEqualTo("Veeva Systems");
    }

    @Test
    void aBoardThatNoLongerHasTheJobFallsThroughToReadingThePage() {
        pageAnswer = url -> page(url, "<title>Associate Consultant</title>");

        LinkDraft draft = resolver.resolve(LEVER_LINK);

        assertThat(draft.origin()).isEqualTo(LinkDraft.Origin.PAGE_TITLE);
        assertThat(draft.title()).isEqualTo("Associate Consultant");
        assertThat(fetchedPages).containsExactly(URI.create(LEVER_LINK));
    }

    @Test
    void aPlatformErrorFallsThroughToReadingThePage() {
        lever.failure = new RestClientException("503");
        pageAnswer = url -> page(url, "<title>Associate Consultant</title>");

        assertThat(resolver.resolve(LEVER_LINK).origin()).isEqualTo(LinkDraft.Origin.PAGE_TITLE);
    }

    @Test
    void anyOtherPageIsReadForItsJobDetails() {
        pageAnswer = url -> page(url, """
                <script type="application/ld+json">
                {"@type": "JobPosting", "title": "Platform Engineer", "hiringOrganization": {"name": "Acme"}}
                </script>""");

        LinkDraft draft = resolver.resolve("careers.acme.com/jobs/42#apply");

        assertThat(draft).isEqualTo(new LinkDraft("https://careers.acme.com/jobs/42", "Acme", "Platform Engineer", null,
                LinkDraft.Origin.PAGE_DETAILS));
    }

    @Test
    void aBlockedAddressStillLetsTheUserFillTheFormIn() {
        pageAnswer = url -> {
            throw new BlockedAddressException("not public");
        };

        assertThat(resolver.resolve("http://169.254.169.254/latest/meta-data/"))
                .isEqualTo(new LinkDraft("http://169.254.169.254/latest/meta-data/", null, null, null,
                        LinkDraft.Origin.BLOCKED));
    }

    @Test
    void anUnreadablePageStillLetsTheUserFillTheFormIn() {
        pageAnswer = url -> {
            throw new PageFetchException("The page answered 403");
        };

        assertThat(resolver.resolve("https://careers.acme.com/jobs/42").origin())
                .isEqualTo(LinkDraft.Origin.UNREADABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not a link", "javascript:alert(1)", "file:///etc/passwd", "ftp://acme.com/job",
            "https://", "http://localhost/admin"})
    void rejectsThingsThatAreNotWebLinksWithoutFetching(String pasted) {
        assertThatThrownBy(() -> resolver.resolve(pasted)).isInstanceOf(InvalidLinkException.class);
        assertThat(fetchedPages).isEmpty();
    }

    @Test
    void rejectsLinksThatAreTooLong() {
        assertThatThrownBy(() -> resolver.resolve("https://acme.com/" + "a".repeat(LinkResolver.MAX_URL_LENGTH)))
                .isInstanceOf(InvalidLinkException.class);
    }

    @Test
    void turnsABoardNameIntoACompanyName() {
        assertThat(LinkResolver.humanize("acme-robotics_inc")).isEqualTo("Acme Robotics Inc");
    }

    private long storedPosting(Source source, String board, String company, String externalId, String title,
                               String url) {
        long companyId = jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES (?, ?, ?) RETURNING id")
                .params(company, source.name(), board).query(Long.class).single();
        return jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, ?, ?, ?, 'SOFTWARE', 'ENTRY', 1)
                        RETURNING id""")
                .params(companyId, externalId, title, url).query(Long.class).single();
    }

    private static FetchedPage page(URI url, String head) {
        return new FetchedPage(url, ("<html><head>" + head + "</head></html>").getBytes(StandardCharsets.UTF_8));
    }

    private static class FakeBoard implements JobSource {

        private final Source source;
        private final Map<String, FetchedJob> jobs = new HashMap<>();
        private final List<String> calls = new ArrayList<>();
        private RuntimeException failure;

        FakeBoard(Source source) {
            this.source = source;
        }

        @Override
        public Source source() {
            return source;
        }

        @Override
        public List<FetchedJob> fetchJobs(Company company) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
            calls.add(boardSlug + "/" + externalId);
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(jobs.get(externalId));
        }
    }
}
