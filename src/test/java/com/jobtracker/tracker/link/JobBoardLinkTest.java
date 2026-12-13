package com.jobtracker.tracker.link;

import com.jobtracker.jobs.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class JobBoardLinkTest {

    private static final String LEVER_ID = "fe7921e2-83a4-45ea-a217-68958446d4b8";
    private static final String ASHBY_ID = "c6629143-1348-434e-9fb1-0c20b45f88e5";

    @ParameterizedTest
    @CsvSource({
            "https://boards.greenhouse.io/coinbase/jobs/8477646,                  GREENHOUSE, coinbase, 8477646",
            "https://job-boards.greenhouse.io/coinbase/jobs/8477646,              GREENHOUSE, coinbase, 8477646",
            "https://job-boards.greenhouse.io/coinbase/jobs/8477646/,             GREENHOUSE, coinbase, 8477646",
            "https://job-boards.greenhouse.io/coinbase/jobs/8477646?gh_src=abc,   GREENHOUSE, coinbase, 8477646",
            "http://BOARDS.GREENHOUSE.IO/coinbase/jobs/8477646,                   GREENHOUSE, coinbase, 8477646",
            "https://boards.greenhouse.io/embed/job_app?for=coinbase&token=8477646, GREENHOUSE, coinbase, 8477646",
            "https://jobs.lever.co/veeva/" + LEVER_ID + ",                        LEVER, veeva, " + LEVER_ID,
            "https://jobs.lever.co/veeva/" + LEVER_ID + "/,                       LEVER, veeva, " + LEVER_ID,
            "https://jobs.lever.co/veeva/" + LEVER_ID + "/apply?lever-source=x,   LEVER, veeva, " + LEVER_ID,
            "https://jobs.lever.co/veeva/FE7921E2-83A4-45EA-A217-68958446D4B8,    LEVER, veeva, " + LEVER_ID,
            "https://jobs.ashbyhq.com/cohere/" + ASHBY_ID + ",                    ASHBY, cohere, " + ASHBY_ID,
            "https://jobs.ashbyhq.com/cohere/" + ASHBY_ID + "/application,        ASHBY, cohere, " + ASHBY_ID,
            "https://jobs.ashbyhq.com/cohere/" + ASHBY_ID + "?utm_source=x,       ASHBY, cohere, " + ASHBY_ID,
    })
    void recognisesJobBoardLinks(String link, Source source, String board, String jobId) {
        assertThat(JobBoardLink.parse(URI.create(link))).contains(new JobBoardLink(source, board, jobId));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://boards.greenhouse.io/coinbase",
            "https://boards.greenhouse.io/coinbase/jobs/not-a-number",
            "https://jobs.lever.co/veeva",
            "https://jobs.lever.co/veeva/not-a-uuid",
            "https://jobs.ashbyhq.com/cohere",
            "https://evil.example/jobs.lever.co/veeva/" + LEVER_ID,
            "https://jobs.lever.co.evil.example/veeva/" + LEVER_ID,
            "https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646",
    })
    void ignoresEverythingElse(String link) {
        assertThat(JobBoardLink.parse(URI.create(link))).isEmpty();
    }

    @Test
    void findsAGreenhouseIdOnACompanysOwnSite() {
        assertThat(JobBoardLink.greenhouseJobIdInQuery(
                URI.create("https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646"))).contains("8477646");
        assertThat(JobBoardLink.greenhouseJobIdInQuery(URI.create("https://example.com/?gh_jid=abc"))).isEmpty();
    }
}
