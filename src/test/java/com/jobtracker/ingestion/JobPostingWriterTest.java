package com.jobtracker.ingestion;

import com.jobtracker.IntegrationTest;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.JobPosting;
import com.jobtracker.jobs.JobPostingRepository;
import com.jobtracker.jobs.Source;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.labels.TitleClassifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class JobPostingWriterTest {

    // Fixed times, so stored values compare exactly (Postgres keeps microseconds).
    private static final Instant T1 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant T2 = T1.plus(Duration.ofMinutes(15));
    private static final Instant T3 = T2.plus(Duration.ofMinutes(15));
    private static final Instant POSTED = Instant.parse("2026-09-15T12:00:00Z");

    @Autowired
    private JobPostingWriter writer;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JobPostingRepository postings;
    @Autowired
    private JdbcClient jdbc;

    private Long acmeId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        acmeId = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
    }

    @Test
    void insertsANewPosting() {
        var result = writer.write(acmeId, List.of(job("1", "Backend Engineer")), T1);

        assertThat(result.written()).isEqualTo(1);
        JobPosting posting = posting("1");
        assertThat(posting.getTitle()).isEqualTo("Backend Engineer");
        assertThat(posting.isActive()).isTrue();
        assertThat(posting.getFirstSeenAt()).isEqualTo(T1);
    }

    @Test
    void unchangedPostingIsNotRewritten() {
        writer.write(acmeId, List.of(job("1", "Backend Engineer")), T1);

        var result = writer.write(acmeId, List.of(job("1", "Backend Engineer")), T2);

        assertThat(result.written()).isZero();
        assertThat(postings.count()).isEqualTo(1);
        assertThat(posting("1").getFirstSeenAt()).isEqualTo(T1);
    }

    @Test
    void unchangedPostingWithNoLocationIsNotRewritten() {
        FetchedJob noLocation = new FetchedJob("1", "Backend Engineer", null, false, "https://example.com/1", null);
        writer.write(acmeId, List.of(noLocation), T1);

        assertThat(writer.write(acmeId, List.of(noLocation), T2).written()).isZero();
    }

    @Test
    void changedPostingIsUpdatedAndKeepsFirstSeen() {
        writer.write(acmeId, List.of(job("1", "Backend Engineer")), T1);

        var result = writer.write(acmeId, List.of(job("1", "Senior Backend Engineer")), T2);

        assertThat(result.written()).isEqualTo(1);
        assertThat(posting("1").getTitle()).isEqualTo("Senior Backend Engineer");
        assertThat(posting("1").getFirstSeenAt()).isEqualTo(T1);
    }

    @Test
    void postingMissingFromTheFetchIsClosed() {
        writer.write(acmeId, List.of(job("1"), job("2")), T1);

        var result = writer.write(acmeId, List.of(job("1")), T2);

        assertThat(result.closed()).isEqualTo(1);
        assertThat(posting("1").isActive()).isTrue();
        assertThat(posting("2").isActive()).isFalse();
    }

    @Test
    void closedPostingThatReappearsIsReopenedNotRecreated() {
        writer.write(acmeId, List.of(job("1"), job("2")), T1);
        writer.write(acmeId, List.of(job("1")), T2);

        var result = writer.write(acmeId, List.of(job("1"), job("2")), T3);

        assertThat(result.written()).isEqualTo(1);
        assertThat(postings.count()).isEqualTo(2);
        assertThat(posting("2").isActive()).isTrue();
        assertThat(posting("2").getFirstSeenAt()).isEqualTo(T1);
    }

    @Test
    void trustedEmptyFetchClosesEverything() {
        writer.write(acmeId, List.of(job("1"), job("2")), T1);

        var result = writer.write(acmeId, List.of(), T2);

        assertThat(result.closed()).isEqualTo(2);
    }

    @Test
    void closingOnlyTouchesThatCompany() {
        Long globexId = companies.save(new Company("Globex", Source.GREENHOUSE, "globex")).getId();
        writer.write(acmeId, List.of(job("1")), T1);
        writer.write(globexId, List.of(job("1")), T1);

        writer.write(acmeId, List.of(), T2);

        assertThat(posting("1").isActive()).isFalse();
        assertThat(postings.findByCompanyIdAndExternalId(globexId, "1").orElseThrow().isActive()).isTrue();
    }

    @Test
    void recordsSyncTimeAndJobCount() {
        writer.write(acmeId, List.of(job("1"), job("2")), T1);

        Company acme = companies.findById(acmeId).orElseThrow();
        assertThat(acme.getLastSuccessAt()).isEqualTo(T1);
        assertThat(acme.getLastJobCount()).isEqualTo(2);
    }

    @Test
    void newPostingIsLabelledFromItsTitle() {
        writer.write(acmeId, List.of(job("1", "Software Engineer, New Grad")), T1);

        JobPosting posting = posting("1");
        assertThat(posting.getRoleFamily()).isEqualTo(RoleFamily.SOFTWARE);
        assertThat(posting.getSeniority()).isEqualTo(Seniority.ENTRY);
        assertThat(posting.getClassifierVersion()).isEqualTo(TitleClassifier.CLASSIFIER_VERSION);
    }

    @Test
    void changedTitleIsRelabelled() {
        writer.write(acmeId, List.of(job("1", "Software Engineer")), T1);

        writer.write(acmeId, List.of(job("1", "Senior Data Scientist")), T2);

        assertThat(posting("1").getRoleFamily()).isEqualTo(RoleFamily.DATA);
        assertThat(posting("1").getSeniority()).isEqualTo(Seniority.SENIOR);
    }

    @Test
    void storesTheBoardsPostedDate() {
        writer.write(acmeId, List.of(postedJob("1", POSTED)), T1);

        assertThat(posting("1").getPostedAt()).isEqualTo(POSTED);
    }

    @Test
    void unchangedPostedDateIsNotRewritten() {
        writer.write(acmeId, List.of(postedJob("1", POSTED)), T1);

        assertThat(writer.write(acmeId, List.of(postedJob("1", POSTED)), T2).written()).isZero();
    }

    @Test
    void laterPostedDateDoesNotMakeAPostingLookNewer() {
        writer.write(acmeId, List.of(postedJob("1", POSTED)), T1);

        var result = writer.write(acmeId, List.of(postedJob("1", POSTED.plus(Duration.ofDays(30)))), T2);

        assertThat(result.written()).isZero();
        assertThat(posting("1").getPostedAt()).isEqualTo(POSTED);
    }

    @Test
    void missingPostedDateIsFilledInWhenTheBoardProvidesOne() {
        writer.write(acmeId, List.of(job("1")), T1);

        var result = writer.write(acmeId, List.of(postedJob("1", POSTED)), T2);

        assertThat(result.written()).isEqualTo(1);
        assertThat(posting("1").getPostedAt()).isEqualTo(POSTED);
    }

    private JobPosting posting(String externalId) {
        return postings.findByCompanyIdAndExternalId(acmeId, externalId).orElseThrow();
    }

    private static FetchedJob job(String id) {
        return job(id, "Engineer " + id);
    }

    private static FetchedJob job(String id, String title) {
        return new FetchedJob(id, title, "New York, NY", false, "https://example.com/jobs/" + id, null);
    }

    private static FetchedJob postedJob(String id, Instant postedAt) {
        return new FetchedJob(id, "Engineer " + id, "New York, NY", false, "https://example.com/jobs/" + id, postedAt);
    }
}
