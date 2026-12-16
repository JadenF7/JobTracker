package com.jobtracker.ingestion;

import com.jobtracker.IntegrationTest;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.Source;
import com.jobtracker.locations.LocationResolver;
import com.jobtracker.locations.ProviderData;
import com.jobtracker.locations.ProviderPlace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class JobPostingWriterLocationsTest {

    @Autowired
    private JobPostingWriter writer;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JdbcClient jdbc;

    private Long acmeId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        acmeId = companies.save(new Company("Acme", Source.ASHBY, "acme")).getId();
    }

    @Test
    void storesOneRowPerPlaceWithWorkplaceAndScope() {
        writer.write(acmeId, List.of(job("1", "Remote - US", ProviderData.ashby(List.of(
                new ProviderPlace("United States", "New York", "New York"),
                new ProviderPlace("United States", "Washington", "Seattle")), "Remote"))), Instant.now());

        assertThat(rows("1")).containsExactly("0|US|NY|New York|PROVIDER_ADDRESS", "1|US|WA|Seattle|PROVIDER_ADDRESS");
        assertThat(jdbc.sql("""
                        SELECT workplace_type || '|' || remote_scope || '|' || location_version
                        FROM job_postings WHERE external_id = '1'""").query(String.class).single())
                .isEqualTo("REMOTE|NATIONWIDE|" + LocationResolver.VERSION);
    }

    @Test
    void anUnchangedJobKeepsItsRows() {
        FetchedJob job = job("1", "Austin, TX", ProviderData.none());
        writer.write(acmeId, List.of(job), Instant.now());
        List<Long> before = rowIds("1");

        writer.write(acmeId, List.of(job), Instant.now());

        assertThat(rowIds("1")).isEqualTo(before);
    }

    @Test
    void aChangedLocationReplacesTheRows() {
        writer.write(acmeId, List.of(job("1", "Austin, TX", ProviderData.none())), Instant.now());

        writer.write(acmeId, List.of(job("1", "Denver, CO | Boston, MA", ProviderData.none())), Instant.now());

        assertThat(rows("1")).containsExactly("0|US|CO|Denver|TEXT", "1|US|MA|Boston|TEXT");
    }

    @Test
    void aJobWithNoKnownPlaceStoresNoRowsButStillHasAWorkplace() {
        writer.write(acmeId, List.of(job("1", "Remote", ProviderData.none())), Instant.now());

        assertThat(rows("1")).isEmpty();
        assertThat(jdbc.sql("SELECT workplace_type || '|' || remote_scope FROM job_postings WHERE external_id = '1'")
                .query(String.class).single()).isEqualTo("REMOTE|UNKNOWN");
    }

    @Test
    void aFailedOfficeRequestKeepsThePlacesTheOfficesGave() {
        writer.write(acmeId, List.of(job("1", "Remote", ProviderData.greenhouse(List.of("Toronto, Canada")))),
                Instant.now());

        writer.write(acmeId, List.of(job("1", "Remote", ProviderData.greenhouseWithoutOffices())), Instant.now());

        assertThat(rows("1")).containsExactly("0|CA|ON|Toronto|OFFICE");
    }

    @Test
    void aFailedOfficeRequestStillTakesNewTextThatNamesAPlace() {
        writer.write(acmeId, List.of(job("1", "Remote", ProviderData.greenhouse(List.of("Toronto, Canada")))),
                Instant.now());

        writer.write(acmeId, List.of(job("1", "Austin, TX", ProviderData.greenhouseWithoutOffices())), Instant.now());

        assertThat(rows("1")).containsExactly("0|US|TX|Austin|TEXT");
    }

    @Test
    void aJobListedTwiceKeepsItsLastEntry() {
        writer.write(acmeId, List.of(job("1", "Austin, TX", ProviderData.none()),
                job("1", "Denver, CO", ProviderData.none())), Instant.now());

        assertThat(rows("1")).containsExactly("0|US|CO|Denver|TEXT");
    }

    private FetchedJob job(String id, String location, ProviderData provider) {
        return new FetchedJob(id, "Engineer", location, false, "https://example.com/" + id, null, provider);
    }

    private List<String> rows(String externalId) {
        return jdbc.sql("""
                        SELECT l.position || '|' || l.country_code || '|' || coalesce(l.region_code, '') || '|'
                               || coalesce(l.city, '') || '|' || l.source
                        FROM job_posting_locations l JOIN job_postings p ON p.id = l.job_posting_id
                        WHERE p.external_id = ? ORDER BY l.position""")
                .param(externalId).query(String.class).list();
    }

    private List<Long> rowIds(String externalId) {
        return jdbc.sql("""
                        SELECT l.id FROM job_posting_locations l JOIN job_postings p ON p.id = l.job_posting_id
                        WHERE p.external_id = ? ORDER BY l.position""")
                .param(externalId).query(Long.class).list();
    }
}
