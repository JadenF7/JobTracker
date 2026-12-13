package com.jobtracker.tracker.link;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PageReaderTest {

    @Test
    void readsTheJobPostingFromASavedRealLeverPage() throws IOException {
        byte[] html = new ClassPathResource("pages/lever-job.html").getContentAsByteArray();

        PageReader.PageDetails details = PageReader.read(new FetchedPage(URI.create("https://jobs.lever.co/veeva/x"), html));

        assertThat(details).isEqualTo(new PageReader.PageDetails("Veeva Systems",
                "Associate Consultant - Agentic CRM Implementation (Entry-Level)", true));
    }

    @Test
    void findsAJobPostingInsideAGraphWithSeveralTypes() {
        PageReader.PageDetails details = read("""
                <script type="application/ld+json">
                {"@context": "https://schema.org", "@graph": [
                  {"@type": "WebSite", "name": "Careers"},
                  {"@type": ["JobPosting", "Thing"], "title": "R&amp;D   Engineer",
                   "hiringOrganization": "Acme Robotics"}
                ]}
                </script>""");

        assertThat(details).isEqualTo(new PageReader.PageDetails("Acme Robotics", "R&D Engineer", true));
    }

    @Test
    void skipsBrokenStructuredDataAndFallsBackToOpenGraph() {
        PageReader.PageDetails details = read("""
                <meta property="og:title" content="Platform Engineer">
                <meta property="og:site_name" content="Acme">
                <title>Ignored</title>
                <script type="application/ld+json">{ not json </script>""");

        assertThat(details).isEqualTo(new PageReader.PageDetails("Acme", "Platform Engineer", false));
    }

    @Test
    void fallsBackToThePageTitle() {
        assertThat(read("<title>  Data Engineer | Acme Careers </title>"))
                .isEqualTo(new PageReader.PageDetails(null, "Data Engineer | Acme Careers", false));
    }

    @Test
    void anEmptyPageHasNoDetails() {
        assertThat(read("<p>Loading…</p>")).isEqualTo(new PageReader.PageDetails(null, null, false));
    }

    @Test
    void capsVeryLongValues() {
        PageReader.PageDetails details = read("<title>" + "x".repeat(1_000) + "</title>");

        assertThat(details.title()).hasSize(PageReader.MAX_FIELD_LENGTH);
    }

    private static PageReader.PageDetails read(String head) {
        String html = "<!DOCTYPE html><html><head>" + head + "</head><body></body></html>";
        return PageReader.read(new FetchedPage(URI.create("https://careers.example.com/jobs/1"),
                html.getBytes(StandardCharsets.UTF_8)));
    }
}
